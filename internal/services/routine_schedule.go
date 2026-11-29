package services

// Pure scheduling rules for routines: no database and no clock of its own, so
// every rule can be tested with a fixed "now" and timezone.

import (
	"errors"
	"fmt"
	"sort"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/ericp/chronos-bot-reminder/internal/database/models"
	"github.com/google/uuid"
)

const (
	// RoutineDayStartHour is when a new routine day begins: anything before it
	// still belongs to the previous day (teeth brushed at 00:30).
	RoutineDayStartHour = 4

	routineDayLayout = "2006-01-02"

	routineCorrectionDays      = 7
	routineMonthlyCatchUpDays  = 7
	routineMaxNameLength       = 100
	routineMaxIconLength       = 8
	routineTonightHour         = 20
	routineTonightCutoffHour   = 19
	routineTonightSnoozeOption = "tonight"
	routineMorningEndsAt       = "12:00"
	routineNoonEndsAt          = "14:00"

	routineMinReasonLength = 3
	routineMaxReasonLength = 200
)

// ---- Days ----

// RoutineDay returns the routine day an instant belongs to in the given
// timezone. It looks at the wall clock rather than subtracting four hours, so
// DST transitions can't move the boundary.
func RoutineDay(now time.Time, loc *time.Location) string {
	local := now.In(loc)
	date := time.Date(local.Year(), local.Month(), local.Day(), 12, 0, 0, 0, time.UTC)
	if local.Hour() < RoutineDayStartHour {
		date = date.AddDate(0, 0, -1)
	}
	return date.Format(routineDayLayout)
}

// ParseRoutineDay parses a "YYYY-MM-DD" day as a UTC calendar date
func ParseRoutineDay(day string) (time.Time, error) {
	return time.Parse(routineDayLayout, day)
}

// AddRoutineDays shifts a valid routine day by n calendar days
func AddRoutineDays(day string, n int) string {
	date, err := ParseRoutineDay(day)
	if err != nil {
		return day
	}
	return date.AddDate(0, 0, n).Format(routineDayLayout)
}

// SlotInstant returns when "HH:MM" of a routine day happens. Times before the
// day boundary fall on the next calendar date. A time skipped by a DST jump is
// pushed forward so it never fires early.
func SlotInstant(day, hhmm string, loc *time.Location) (time.Time, error) {
	date, err := ParseRoutineDay(day)
	if err != nil {
		return time.Time{}, err
	}
	clock, err := time.Parse("15:04", hhmm)
	if err != nil {
		return time.Time{}, err
	}
	if clock.Hour() < RoutineDayStartHour {
		date = date.AddDate(0, 0, 1)
	}
	instant := time.Date(date.Year(), date.Month(), date.Day(), clock.Hour(), clock.Minute(), 0, 0, loc)

	wanted := time.Date(date.Year(), date.Month(), date.Day(), clock.Hour(), clock.Minute(), 0, 0, time.UTC)
	got := time.Date(instant.Year(), instant.Month(), instant.Day(), instant.Hour(), instant.Minute(), 0, 0, time.UTC)
	if gap := wanted.Sub(got); gap > 0 {
		instant = instant.Add(gap)
	}
	return instant, nil
}

// IsRoutineDayEditable reports whether an answer can still be given or
// corrected: today or one of the 7 previous days, never the future.
func IsRoutineDayEditable(day, today string) bool {
	return day <= today && day >= AddRoutineDays(today, -routineCorrectionDays)
}

// ---- Schedule rules ----

// slotMatches reports whether the slot's schedule falls on the given date
func slotMatches(slot models.RoutineSlot, date time.Time) bool {
	switch slot.Frequency {
	case models.RoutineDaily:
		return true
	case models.RoutineWeekly:
		return slot.Weekdays.Has(date.Weekday())
	case models.RoutineMonthly:
		// The 29th-31st fall back to the last day of shorter months
		lastDay := time.Date(date.Year(), date.Month()+1, 0, 12, 0, 0, 0, time.UTC).Day()
		return date.Day() == min(slot.MonthDay, lastDay)
	}
	return false
}

// SlotOccursOn reports whether this version of the slot has an occurrence on
// the day, ignoring pauses.
func SlotOccursOn(slot models.RoutineSlot, day string) bool {
	if day < slot.StartDay || (slot.EndDay != nil && day > *slot.EndDay) {
		return false
	}
	date, err := ParseRoutineDay(day)
	return err == nil && slotMatches(slot, date)
}

// IsRoutinePausedOn reports whether one of the pauses covers the day
func IsRoutinePausedOn(pauses []models.RoutinePause, day string) bool {
	for _, p := range pauses {
		if day >= p.StartDay && (p.EndDay == nil || day < *p.EndDay) {
			return true
		}
	}
	return false
}

// CatchUpDeadline is the last routine day on which an unanswered occurrence is
// still offered as "to catch up":
//   - daily: no catch-up;
//   - weekly: the eve of the routine's next weekly occurrence or that week's
//     Sunday, whichever comes first;
//   - monthly: 7 days later.
func CatchUpDeadline(routine models.Routine, slot models.RoutineSlot, day string) string {
	switch slot.Frequency {
	case models.RoutineMonthly:
		return AddRoutineDays(day, routineMonthlyCatchUpDays)
	case models.RoutineWeekly:
		date, err := ParseRoutineDay(day)
		if err != nil {
			return day
		}
		deadline := day
		for date.Weekday() != time.Sunday {
			date = date.AddDate(0, 0, 1)
			next := date.Format(routineDayLayout)
			for _, other := range routine.Slots {
				if other.Frequency == models.RoutineWeekly && SlotOccursOn(other, next) {
					return deadline
				}
			}
			deadline = next
		}
		return deadline
	}
	return day
}

// ---- Global pause ----

// GlobalPauseState describes whether all routines are suspended today
type GlobalPauseState struct {
	Paused    bool    `json:"paused"`
	Since     *string `json:"since"`
	ResumeDay *string `json:"resume_day"` // nil while paused: until resumed by hand
}

// isGlobalPauseActive reports whether the pause covers today. A pause whose
// resume day has come is over, with nothing to run to end it.
func isGlobalPauseActive(p models.RoutineGlobalPause, today string) bool {
	return p.StartDay <= today && (p.EndDay == nil || today < *p.EndDay)
}

// GlobalPauseOn returns the global pause state for today
func GlobalPauseOn(pauses []models.RoutineGlobalPause, today string) GlobalPauseState {
	var state GlobalPauseState
	indefinite := false
	for _, p := range pauses {
		if !isGlobalPauseActive(p, today) {
			continue
		}
		state.Paused = true
		if start := p.StartDay; state.Since == nil || start < *state.Since {
			state.Since = &start
		}
		if p.EndDay == nil {
			indefinite = true
		} else if end := *p.EndDay; state.ResumeDay == nil || end > *state.ResumeDay {
			state.ResumeDay = &end
		}
	}
	if indefinite {
		state.ResumeDay = nil
	}
	return state
}

// ValidateResumeDay checks that a chosen resume day is a real future day
func ValidateResumeDay(resumeDay *string, today string) error {
	if resumeDay == nil {
		return nil
	}
	if _, err := ParseRoutineDay(*resumeDay); err != nil {
		return errors.New("resume_day must use the YYYY-MM-DD format")
	}
	if *resumeDay <= today {
		return errors.New("The resume date must be in the future")
	}
	return nil
}

// PlanGlobalPause pauses everything from today until resumeDay (nil: no end).
// While already paused, it only changes the resume day.
func PlanGlobalPause(pauses []models.RoutineGlobalPause, accountID uuid.UUID, today string, resumeDay *string) []models.RoutineGlobalPause {
	save := []models.RoutineGlobalPause{}
	for _, p := range pauses {
		if isGlobalPauseActive(p, today) {
			p.EndDay = resumeDay
			save = append(save, p)
		}
	}
	if len(save) == 0 {
		save = append(save, models.RoutineGlobalPause{
			ID: uuid.New(), AccountID: accountID, StartDay: today, EndDay: resumeDay,
		})
	}
	return save
}

// PlanGlobalResume ends the current pause today. A pause started today leaves
// no trace.
func PlanGlobalResume(pauses []models.RoutineGlobalPause, today string) (save []models.RoutineGlobalPause, remove []uuid.UUID) {
	for _, p := range pauses {
		if !isGlobalPauseActive(p, today) {
			continue
		}
		if p.StartDay >= today {
			remove = append(remove, p.ID)
			continue
		}
		end := today
		p.EndDay = &end
		save = append(save, p)
	}
	return save, remove
}

// WithGlobalPauses returns the routines with the account-wide pauses added to
// their own. Anything computing a schedule (calendar, notifications, scores)
// must go through it; editing a routine's own pause must not.
func WithGlobalPauses(routines []models.Routine, pauses []models.RoutineGlobalPause) []models.Routine {
	result := make([]models.Routine, len(routines))
	for i, r := range routines {
		combined := append([]models.RoutinePause{}, r.Pauses...)
		for _, p := range pauses {
			combined = append(combined, models.RoutinePause{RoutineID: r.ID, StartDay: p.StartDay, EndDay: p.EndDay})
		}
		r.Pauses = combined
		result[i] = r
	}
	return result
}

// ---- Occurrences ----

// RoutineOccurrence is one slot of a routine on one routine day
type RoutineOccurrence struct {
	RoutineID    uuid.UUID               `json:"routine_id"`
	SlotID       uuid.UUID               `json:"slot_id"`
	Day          string                  `json:"day"`
	Name         string                  `json:"name"`
	Icon         string                  `json:"icon"`
	Frequency    models.RoutineFrequency `json:"frequency"`
	Moment       models.RoutineMoment    `json:"moment"`
	Time         *string                 `json:"time"`
	Notify       bool                    `json:"notify"`
	Status       models.RoutineStatus    `json:"status"`
	SnoozedUntil *time.Time              `json:"snoozed_until,omitempty"`
	Editable     bool                    `json:"editable"`
	CatchUp      bool                    `json:"catch_up"`
	// Optional occurrences are shown and can be ticked, but must be left out
	// of any score as long as they have no answer
	Optional     bool   `json:"optional"`
	Reason       string `json:"reason,omitempty"`
	CatchUpUntil string `json:"catch_up_until"`
}

type routineLogKey struct {
	slotID uuid.UUID
	day    string
}

var momentOrder = map[models.RoutineMoment]int{
	models.RoutineMorning: 0,
	models.RoutineNoon:    1,
	models.RoutineEvening: 2,
}

// BuildOccurrences computes the occurrences between from and to (inclusive).
// An answered occurrence is always kept, even if a later pause covers it.
// Routines must come with their Slots and Pauses loaded.
func BuildOccurrences(routines []models.Routine, logs []models.RoutineLog, from, to, today string) []RoutineOccurrence {
	byKey := make(map[routineLogKey]models.RoutineLog, len(logs))
	for _, l := range logs {
		byKey[routineLogKey{l.SlotID, l.Day}] = l
	}

	occurrences := []RoutineOccurrence{}
	for day := from; day <= to; day = AddRoutineDays(day, 1) {
		for _, routine := range routines {
			paused := IsRoutinePausedOn(routine.Pauses, day)
			for _, slot := range routine.Slots {
				if !SlotOccursOn(slot, day) {
					continue
				}
				log, answered := byKey[routineLogKey{slot.ID, day}]
				if paused && !answered {
					continue
				}

				occurrence := RoutineOccurrence{
					RoutineID:    routine.ID,
					SlotID:       slot.ID,
					Day:          day,
					Name:         routine.Name,
					Icon:         routine.Icon,
					Frequency:    slot.Frequency,
					Moment:       slot.Moment,
					Time:         slot.Time,
					Notify:       slot.Notify,
					Status:       models.RoutinePending,
					Editable:     IsRoutineDayEditable(day, today),
					CatchUpUntil: CatchUpDeadline(routine, slot, day),
				}
				if answered {
					occurrence.Status = log.Status
					occurrence.SnoozedUntil = log.SnoozedUntil
					occurrence.Reason = log.Reason
				}
				open := occurrence.Status == models.RoutinePending || occurrence.Status == models.RoutineSnoozed
				occurrence.Optional = open && slot.FirstDayOptional && day == slot.StartDay
				occurrence.CatchUp = open && !occurrence.Optional && day < today && today <= occurrence.CatchUpUntil

				occurrences = append(occurrences, occurrence)
			}
		}
	}

	sort.SliceStable(occurrences, func(i, j int) bool {
		a, b := occurrences[i], occurrences[j]
		if a.Day != b.Day {
			return a.Day < b.Day
		}
		if a.Moment != b.Moment {
			return momentOrder[a.Moment] < momentOrder[b.Moment]
		}
		at, bt := sortableTime(a.Time), sortableTime(b.Time)
		if at != bt {
			return at < bt
		}
		return strings.ToLower(a.Name) < strings.ToLower(b.Name)
	})
	return occurrences
}

// sortableTime orders times within a routine day (00:30 comes after 23:00);
// untimed occurrences come last.
func sortableTime(t *string) string {
	if t == nil {
		return "99:99"
	}
	if *t < fmt.Sprintf("%02d:00", RoutineDayStartHour) {
		return "9" + *t
	}
	return *t
}

// OpenCatchUps returns the past occurrences still waiting for an answer.
// Archived routines are never offered. logs must cover the last 7 days.
func OpenCatchUps(routines []models.Routine, logs []models.RoutineLog, today string) []RoutineOccurrence {
	active := make([]models.Routine, 0, len(routines))
	for _, r := range routines {
		if r.ArchivedAt == nil {
			active = append(active, r)
		}
	}

	open := []RoutineOccurrence{}
	past := BuildOccurrences(active, logs,
		AddRoutineDays(today, -routineMonthlyCatchUpDays), AddRoutineDays(today, -1), today)
	for _, o := range past {
		if o.CatchUp {
			open = append(open, o)
		}
	}
	return open
}

// ---- Snooze ----

// SnoozeChoice is a "later" option currently on offer
type SnoozeChoice struct {
	Option string    `json:"option"`
	Until  time.Time `json:"until"`
}

// SnoozeChoices returns the "later" options available now. Nothing is offered
// past the end of the routine day, and "tonight" only before 19:00.
func SnoozeChoices(now time.Time, loc *time.Location) []SnoozeChoice {
	today := RoutineDay(now, loc)
	endOfDay, err := SlotInstant(AddRoutineDays(today, 1), fmt.Sprintf("%02d:00", RoutineDayStartHour), loc)
	if err != nil {
		return nil
	}

	candidates := []SnoozeChoice{
		{Option: "15m", Until: now.Add(15 * time.Minute)},
		{Option: "3h", Until: now.Add(3 * time.Hour)},
	}
	if hour := now.In(loc).Hour(); hour >= RoutineDayStartHour && hour < routineTonightCutoffHour {
		tonight, err := SlotInstant(today, fmt.Sprintf("%02d:00", routineTonightHour), loc)
		if err == nil {
			candidates = append(candidates, SnoozeChoice{Option: routineTonightSnoozeOption, Until: tonight})
		}
	}

	choices := []SnoozeChoice{}
	for _, c := range candidates {
		if c.Until.Before(endOfDay) {
			choices = append(choices, c)
		}
	}
	return choices
}

// ---- Late start ----

// LateStartCheck reports whether a slot is being added after its occurrence
// of today was already due: its time, or the end of its moment when it has no
// time. An untimed evening slot is never late.
func LateStartCheck(today string, now time.Time, loc *time.Location) func(models.RoutineSlot) bool {
	return func(slot models.RoutineSlot) bool {
		if slot.StartDay != today {
			return false
		}
		var due string
		switch {
		case slot.Time != nil:
			due = *slot.Time
		case slot.Moment == models.RoutineMorning:
			due = routineMorningEndsAt
		case slot.Moment == models.RoutineNoon:
			due = routineNoonEndsAt
		default:
			return false
		}
		instant, err := SlotInstant(today, due, loc)
		return err == nil && now.After(instant)
	}
}

// ---- Exceptions ----

// NormalizeExceptionReason trims and validates why something is excused
func NormalizeExceptionReason(reason string) (string, error) {
	reason = strings.TrimSpace(reason)
	length := utf8.RuneCountInString(reason)
	if length < routineMinReasonLength {
		return "", fmt.Errorf("A reason of at least %d characters is required", routineMinReasonLength)
	}
	if length > routineMaxReasonLength {
		return "", fmt.Errorf("The reason cannot exceed %d characters", routineMaxReasonLength)
	}
	return reason, nil
}

// CountExceptionDays counts the distinct excused days in the rolling window
// ending on end
func CountExceptionDays(excused map[string]bool, end string) int {
	start := AddRoutineDays(end, -(RoutineExceptionWindowDays - 1))
	count := 0
	for day := range excused {
		if day >= start && day <= end {
			count++
		}
	}
	return count
}

// CanExcuseDay reports whether excusing day keeps every rolling window within
// the quota. Windows ending after the day are checked too, so backdating an
// exception can't get around the limit. An already excused day costs nothing.
func CanExcuseDay(excused map[string]bool, day string) bool {
	if excused[day] {
		return true
	}
	with := map[string]bool{day: true}
	for d := range excused {
		with[d] = true
	}
	last := AddRoutineDays(day, RoutineExceptionWindowDays-1)
	for end := range with {
		if end >= day && end <= last && CountExceptionDays(with, end) > MaxRoutineExceptionDays {
			return false
		}
	}
	return true
}

// ExcusedDays returns the distinct days having at least one exception
func ExcusedDays(logs []models.RoutineLog) map[string]bool {
	days := map[string]bool{}
	for _, l := range logs {
		if l.Status == models.RoutineExcused {
			days[l.Day] = true
		}
	}
	return days
}

// ---- Input validation and slot versioning ----

// RoutineSlotInput is a slot as described by the client. ID is set to keep an
// existing slot and nil for a new one.
type RoutineSlotInput struct {
	ID        *uuid.UUID              `json:"id"`
	Frequency models.RoutineFrequency `json:"frequency"`
	Weekdays  models.WeekdaySet       `json:"weekdays"`
	MonthDay  int                     `json:"month_day"`
	Moment    models.RoutineMoment    `json:"moment"`
	Time      *string                 `json:"time"`
	Notify    bool                    `json:"notify"`
}

// NormalizeRoutineName trims and validates a routine's name and icon
func NormalizeRoutineName(name, icon string) (string, string, error) {
	name, icon = strings.TrimSpace(name), strings.TrimSpace(icon)
	if name == "" {
		return "", "", errors.New("Name is required")
	}
	if utf8.RuneCountInString(name) > routineMaxNameLength {
		return "", "", fmt.Errorf("Name cannot exceed %d characters", routineMaxNameLength)
	}
	if utf8.RuneCountInString(icon) > routineMaxIconLength {
		return "", "", errors.New("Icon is too long")
	}
	return name, icon, nil
}

// NormalizeRoutineSlots validates the slots and drops the fields that don't
// apply to their frequency, so equal schedules always compare equal.
func NormalizeRoutineSlots(inputs []RoutineSlotInput) ([]RoutineSlotInput, error) {
	if len(inputs) == 0 {
		return nil, errors.New("At least one slot is required")
	}
	if len(inputs) > MaxSlotsPerRoutine {
		return nil, fmt.Errorf("A routine cannot have more than %d slots", MaxSlotsPerRoutine)
	}

	seen := map[uuid.UUID]bool{}
	normalized := make([]RoutineSlotInput, len(inputs))
	for i, in := range inputs {
		if in.ID != nil {
			if seen[*in.ID] {
				return nil, errors.New("The same slot is listed twice")
			}
			seen[*in.ID] = true
		}

		switch in.Frequency {
		case models.RoutineDaily:
			in.Weekdays, in.MonthDay = 0, 0
		case models.RoutineWeekly:
			if in.Weekdays == 0 {
				return nil, errors.New("A weekly slot needs at least one weekday")
			}
			in.MonthDay = 0
			if in.Weekdays.IsEveryDay() {
				in.Frequency, in.Weekdays = models.RoutineDaily, 0
			}
		case models.RoutineMonthly:
			if in.MonthDay < 1 || in.MonthDay > 31 {
				return nil, errors.New("A monthly slot needs a day between 1 and 31")
			}
			in.Weekdays = 0
		default:
			return nil, errors.New("Frequency must be 'daily', 'weekly' or 'monthly'")
		}

		if !in.Moment.IsValid() {
			return nil, errors.New("Moment must be 'morning', 'noon' or 'evening'")
		}

		if !in.Notify {
			in.Time = nil
		} else {
			if in.Time == nil {
				return nil, errors.New("A time is required to be notified")
			}
			if _, err := time.Parse("15:04", *in.Time); err != nil || len(*in.Time) != 5 {
				return nil, errors.New("Time must use the HH:MM format")
			}
		}
		normalized[i] = in
	}
	return normalized, nil
}

// NewRoutineSlot creates a slot version starting on startDay
func NewRoutineSlot(routineID uuid.UUID, in RoutineSlotInput, startDay string) models.RoutineSlot {
	return models.RoutineSlot{
		ID:        uuid.New(),
		RoutineID: routineID,
		Frequency: in.Frequency,
		Weekdays:  in.Weekdays,
		MonthDay:  in.MonthDay,
		Moment:    in.Moment,
		Time:      in.Time,
		Notify:    in.Notify,
		StartDay:  startDay,
	}
}

// SlotChanges is what must be written to apply an edit of a routine's slots
type SlotChanges struct {
	Save   []models.RoutineSlot // updated or new slots
	Delete []uuid.UUID          // slots that never produced any history
}

// PlanSlotChanges applies an edit to a routine's current (open-ended) slots
// without rewriting history. answeredToday holds the slots already answered
// today: those keep today's occurrence and their replacement starts tomorrow.
func PlanSlotChanges(
	routineID uuid.UUID,
	current []models.RoutineSlot,
	desired []RoutineSlotInput,
	today string,
	answeredToday map[uuid.UUID]bool,
	isLate func(models.RoutineSlot) bool,
) (SlotChanges, error) {
	var changes SlotChanges
	currentByID := make(map[uuid.UUID]models.RoutineSlot, len(current))
	for _, s := range current {
		currentByID[s.ID] = s
	}

	// retire closes a slot and returns the day its replacement may start
	retire := func(slot models.RoutineSlot) string {
		end, replacementStart := AddRoutineDays(today, -1), today
		if answeredToday[slot.ID] {
			end, replacementStart = today, AddRoutineDays(today, 1)
		}
		// A version that only starts later already leaves today to its predecessor
		if slot.StartDay > replacementStart {
			replacementStart = slot.StartDay
		}
		if end < slot.StartDay {
			changes.Delete = append(changes.Delete, slot.ID)
		} else {
			slot.EndDay = &end
			changes.Save = append(changes.Save, slot)
		}
		return replacementStart
	}

	kept := map[uuid.UUID]bool{}
	for _, in := range desired {
		if in.ID == nil {
			added := NewRoutineSlot(routineID, in, today)
			added.FirstDayOptional = isLate(added)
			changes.Save = append(changes.Save, added)
			continue
		}
		slot, ok := currentByID[*in.ID]
		if !ok {
			return SlotChanges{}, errors.New("Unknown slot")
		}
		kept[slot.ID] = true

		if slot.Frequency == in.Frequency && slot.Weekdays == in.Weekdays && slot.MonthDay == in.MonthDay {
			slot.Moment, slot.Time, slot.Notify = in.Moment, in.Time, in.Notify
			changes.Save = append(changes.Save, slot)
			continue
		}
		replacement := NewRoutineSlot(routineID, in, retire(slot))
		// Rescheduling must not be a way to drop what was already due today
		owedToday := SlotOccursOn(slot, today) && !(slot.StartDay == today && slot.FirstDayOptional)
		replacement.FirstDayOptional = !owedToday && isLate(replacement)
		changes.Save = append(changes.Save, replacement)
	}

	for _, slot := range current {
		if !kept[slot.ID] {
			retire(slot)
		}
	}
	return changes, nil
}
