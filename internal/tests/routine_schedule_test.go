package tests

import (
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/ericp/chronos-bot-reminder/internal/database/models"
	"github.com/ericp/chronos-bot-reminder/internal/services"
	"github.com/google/uuid"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

// Reference week: Monday 2026-06-01 to Sunday 2026-06-07

func loadLoc(t *testing.T, name string) *time.Location {
	t.Helper()
	loc, err := time.LoadLocation(name)
	require.NoError(t, err)
	return loc
}

func weekdays(t *testing.T, days ...int) models.WeekdaySet {
	t.Helper()
	set, err := models.NewWeekdaySet(days...)
	require.NoError(t, err)
	return set
}

func strPtr(s string) *string { return &s }

func slot(freq models.RoutineFrequency, days models.WeekdaySet, monthDay int) models.RoutineSlot {
	return models.RoutineSlot{
		ID: uuid.New(), Frequency: freq, Weekdays: days, MonthDay: monthDay,
		Moment: models.RoutineEvening, StartDay: "2026-01-01",
	}
}

func routine(slots ...models.RoutineSlot) models.Routine {
	return models.Routine{ID: uuid.New(), Name: "Routine", Slots: slots}
}

func days(occurrences []services.RoutineOccurrence) []string {
	result := []string{}
	for _, o := range occurrences {
		result = append(result, o.Day)
	}
	return result
}

func TestRoutineDayBoundary(t *testing.T) {
	paris := loadLoc(t, "Europe/Paris")
	cases := []struct {
		name     string
		now      time.Time
		loc      *time.Location
		expected string
	}{
		{"half past midnight is still yesterday", time.Date(2026, 6, 2, 0, 30, 0, 0, paris), paris, "2026-06-01"},
		{"03:59 is still yesterday", time.Date(2026, 6, 2, 3, 59, 0, 0, paris), paris, "2026-06-01"},
		{"04:00 starts the new day", time.Date(2026, 6, 2, 4, 0, 0, 0, paris), paris, "2026-06-02"},
		{"across a month", time.Date(2026, 7, 1, 2, 0, 0, 0, paris), paris, "2026-06-30"},
		{"across a year", time.Date(2027, 1, 1, 1, 0, 0, 0, paris), paris, "2026-12-31"},
		// 22:30 UTC is already 00:30 in Paris but still 18:30 in New York
		{"uses the account timezone (Paris)", time.Date(2026, 6, 1, 22, 30, 0, 0, time.UTC), paris, "2026-06-01"},
		{"uses the account timezone (Tokyo)", time.Date(2026, 6, 1, 22, 30, 0, 0, time.UTC), loadLoc(t, "Asia/Tokyo"), "2026-06-02"},
		// Spring forward: 02:00 -> 03:00. 04:00 local must still be the boundary
		{"DST spring forward, 04:00", time.Date(2026, 3, 29, 4, 0, 0, 0, paris), paris, "2026-03-29"},
		{"DST spring forward, 03:30", time.Date(2026, 3, 29, 3, 30, 0, 0, paris), paris, "2026-03-28"},
		// Fall back: 03:00 -> 02:00
		{"DST fall back, 04:00", time.Date(2026, 10, 25, 4, 0, 0, 0, paris), paris, "2026-10-25"},
		{"DST fall back, 03:59", time.Date(2026, 10, 25, 3, 59, 0, 0, paris), paris, "2026-10-24"},
	}
	for _, c := range cases {
		assert.Equal(t, c.expected, services.RoutineDay(c.now, c.loc), c.name)
	}
}

func TestSlotInstant(t *testing.T) {
	paris := loadLoc(t, "Europe/Paris")
	at := func(day, clock string) string {
		instant, err := services.SlotInstant(day, clock, paris)
		require.NoError(t, err)
		return instant.UTC().Format("2006-01-02 15:04")
	}

	assert.Equal(t, "2026-06-01 18:00", at("2026-06-01", "20:00"))
	assert.Equal(t, "2026-06-01 22:30", at("2026-06-01", "00:30"), "00:30 happens on the next calendar day")
	// Same wall clock time, different UTC offsets around the change
	assert.Equal(t, "2026-03-28 19:00", at("2026-03-28", "20:00"))
	assert.Equal(t, "2026-03-29 18:00", at("2026-03-29", "20:00"))
	// 02:30 does not exist on 2026-03-29: pushed to 03:30 CEST, never earlier
	assert.Equal(t, "2026-03-29 01:30", at("2026-03-28", "02:30"))
	// 02:30 happens twice on 2026-10-25 but yields a single instant
	assert.Contains(t, []string{"2026-10-25 00:30", "2026-10-25 01:30"}, at("2026-10-24", "02:30"))
}

func TestOccurrencesByFrequency(t *testing.T) {
	daily := routine(slot(models.RoutineDaily, 0, 0))
	assert.Len(t, services.BuildOccurrences([]models.Routine{daily}, nil, "2026-06-01", "2026-06-07", "2026-06-01"), 7)

	vacuum := routine(slot(models.RoutineWeekly, weekdays(t, 1, 4), 0))
	assert.Equal(t, []string{"2026-06-01", "2026-06-04"},
		days(services.BuildOccurrences([]models.Routine{vacuum}, nil, "2026-06-01", "2026-06-07", "2026-06-01")))

	fifteenth := routine(slot(models.RoutineMonthly, 0, 15))
	assert.Equal(t, []string{"2026-06-15", "2026-07-15"},
		days(services.BuildOccurrences([]models.Routine{fifteenth}, nil, "2026-06-01", "2026-07-31", "2026-06-01")))

	endOfMonth := routine(slot(models.RoutineMonthly, 0, 31))
	assert.Equal(t, []string{"2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30"},
		days(services.BuildOccurrences([]models.Routine{endOfMonth}, nil, "2026-01-01", "2026-04-30", "2026-01-01")))
	assert.Equal(t, []string{"2028-02-29"},
		days(services.BuildOccurrences([]models.Routine{endOfMonth}, nil, "2028-02-01", "2028-02-29", "2028-02-01")))
}

// A watch charged on two different days and times is one routine, two slots
func TestRoutineWithTwoSlots(t *testing.T) {
	sunday := slot(models.RoutineWeekly, weekdays(t, 7), 0)
	sunday.Time = strPtr("20:00")
	wednesday := slot(models.RoutineWeekly, weekdays(t, 3), 0)
	wednesday.Time = strPtr("21:00")
	watch := routine(sunday, wednesday)

	occurrences := services.BuildOccurrences([]models.Routine{watch}, nil, "2026-06-01", "2026-06-07", "2026-06-01")
	require.Len(t, occurrences, 2)
	assert.Equal(t, wednesday.ID, occurrences[0].SlotID)
	assert.Equal(t, sunday.ID, occurrences[1].SlotID)
}

func TestOccurrenceOrderWithinDay(t *testing.T) {
	make := func(name string, moment models.RoutineMoment, clock *string) models.Routine {
		s := slot(models.RoutineDaily, 0, 0)
		s.Moment, s.Time = moment, clock
		r := routine(s)
		r.Name = name
		return r
	}
	routines := []models.Routine{
		make("untimed evening", models.RoutineEvening, nil),
		make("after midnight", models.RoutineEvening, strPtr("00:30")),
		make("late", models.RoutineEvening, strPtr("23:00")),
		make("morning", models.RoutineMorning, nil),
	}
	names := []string{}
	for _, o := range services.BuildOccurrences(routines, nil, "2026-06-01", "2026-06-01", "2026-06-01") {
		names = append(names, o.Name)
	}
	assert.Equal(t, []string{"morning", "late", "after midnight", "untimed evening"}, names)
}

func TestCatchUpDeadline(t *testing.T) {
	cases := []struct {
		name     string
		slot     models.RoutineSlot
		day      string
		expected string
	}{
		{"daily has none", slot(models.RoutineDaily, 0, 0), "2026-06-01", "2026-06-01"},
		{"weekly: eve of the next occurrence", slot(models.RoutineWeekly, weekdays(t, 1, 4), 0), "2026-06-01", "2026-06-03"},
		{"weekly: otherwise that Sunday", slot(models.RoutineWeekly, weekdays(t, 1, 4), 0), "2026-06-04", "2026-06-07"},
		{"weekly on consecutive days", slot(models.RoutineWeekly, weekdays(t, 1, 2), 0), "2026-06-01", "2026-06-01"},
		{"weekly on Sunday has no extra day", slot(models.RoutineWeekly, weekdays(t, 7), 0), "2026-06-07", "2026-06-07"},
		{"monthly: 7 days", slot(models.RoutineMonthly, 0, 28), "2026-06-28", "2026-07-05"},
	}
	for _, c := range cases {
		assert.Equal(t, c.expected, services.CatchUpDeadline(routine(c.slot), c.slot, c.day), c.name)
	}

	// The next occurrence may come from another weekly slot of the routine
	sunday, wednesday := slot(models.RoutineWeekly, weekdays(t, 7), 0), slot(models.RoutineWeekly, weekdays(t, 3), 0)
	monday := slot(models.RoutineWeekly, weekdays(t, 1), 0)
	assert.Equal(t, "2026-06-02", services.CatchUpDeadline(routine(monday, wednesday, sunday), monday, "2026-06-01"))
}

func TestOpenCatchUps(t *testing.T) {
	monday := slot(models.RoutineWeekly, weekdays(t, 1), 0)
	monthly := slot(models.RoutineMonthly, 0, 28) // 2026-05-28
	daily := slot(models.RoutineDaily, 0, 0)
	routines := []models.Routine{routine(monday), routine(monthly), routine(daily)}

	open := services.OpenCatchUps(routines, nil, "2026-06-02")
	assert.Equal(t, []string{"2026-05-28", "2026-06-01"}, days(open), "yesterday's daily is not offered")

	// Day 7 after a monthly occurrence is the last one
	assert.Contains(t, days(services.OpenCatchUps(routines, nil, "2026-06-04")), "2026-05-28")
	assert.NotContains(t, days(services.OpenCatchUps(routines, nil, "2026-06-05")), "2026-05-28")

	// Answering closes it, skipping included; a snoozed one stays open
	for status, stillOpen := range map[models.RoutineStatus]bool{
		models.RoutineDone: false, models.RoutineSkipped: false, models.RoutineSnoozed: true,
	} {
		logs := []models.RoutineLog{{SlotID: monday.ID, Day: "2026-06-01", Status: status}}
		got := days(services.OpenCatchUps([]models.Routine{routine(monday)}, logs, "2026-06-02"))
		assert.Equal(t, stillOpen, len(got) == 1, string(status))
	}

	archived := routine(monday)
	now := time.Now()
	archived.ArchivedAt = &now
	assert.Empty(t, services.OpenCatchUps([]models.Routine{archived}, nil, "2026-06-02"))
}

func TestEditableWindow(t *testing.T) {
	today := "2026-06-10"
	assert.True(t, services.IsRoutineDayEditable("2026-06-10", today))
	assert.True(t, services.IsRoutineDayEditable("2026-06-03", today), "7 days back")
	assert.False(t, services.IsRoutineDayEditable("2026-06-02", today), "8 days back")
	assert.False(t, services.IsRoutineDayEditable("2026-06-11", today), "never in advance")
}

func TestPausedPeriodIsExcludedButAnswersAreKept(t *testing.T) {
	s := slot(models.RoutineDaily, 0, 0)
	r := routine(s)
	r.Pauses = []models.RoutinePause{{StartDay: "2026-06-02", EndDay: strPtr("2026-06-05")}}
	logs := []models.RoutineLog{{SlotID: s.ID, Day: "2026-06-03", Status: models.RoutineDone}}

	occurrences := services.BuildOccurrences([]models.Routine{r}, logs, "2026-06-01", "2026-06-06", "2026-06-06")
	assert.Equal(t, []string{"2026-06-01", "2026-06-03", "2026-06-05", "2026-06-06"}, days(occurrences),
		"end day is exclusive, answered occurrence survives")

	r.Pauses = []models.RoutinePause{{StartDay: "2026-06-02"}}
	assert.Equal(t, []string{"2026-06-01"},
		days(services.BuildOccurrences([]models.Routine{r}, nil, "2026-06-01", "2026-06-06", "2026-06-06")))
}

func TestSnoozeChoices(t *testing.T) {
	paris := loadLoc(t, "Europe/Paris")
	options := func(hour, minute int) []string {
		result := []string{}
		for _, c := range services.SnoozeChoices(time.Date(2026, 6, 2, hour, minute, 0, 0, paris), paris) {
			result = append(result, c.Option)
		}
		return result
	}

	assert.Equal(t, []string{"15m", "3h", "tonight"}, options(8, 0))
	assert.Equal(t, []string{"15m", "3h", "tonight"}, options(18, 59))
	assert.Equal(t, []string{"15m", "3h"}, options(19, 0))
	assert.Equal(t, []string{"15m", "3h"}, options(23, 0))
	assert.Equal(t, []string{"15m"}, options(1, 30), "3h would cross the end of the day")
	assert.Empty(t, options(3, 50), "even 15 minutes would cross it")

	choices := services.SnoozeChoices(time.Date(2026, 6, 2, 8, 0, 0, 0, paris), paris)
	assert.Equal(t, time.Date(2026, 6, 2, 20, 0, 0, 0, paris), choices[2].Until)
}

func TestNormalizeRoutineSlots(t *testing.T) {
	valid := services.RoutineSlotInput{Frequency: models.RoutineDaily, Moment: models.RoutineMorning}

	out, err := services.NormalizeRoutineSlots([]services.RoutineSlotInput{{
		Frequency: models.RoutineWeekly, Weekdays: weekdays(t, 1, 2, 3, 4, 5, 6, 7),
		Moment: models.RoutineMorning, Time: strPtr("08:00"), Notify: false, MonthDay: 4,
	}})
	require.NoError(t, err)
	assert.Equal(t, models.RoutineDaily, out[0].Frequency, "all week is daily")
	assert.Nil(t, out[0].Time, "no time without a notification")
	assert.Zero(t, out[0].MonthDay)

	invalid := map[string]services.RoutineSlotInput{
		"weekly without days":   {Frequency: models.RoutineWeekly, Moment: models.RoutineMorning},
		"monthly day 0":         {Frequency: models.RoutineMonthly, Moment: models.RoutineMorning},
		"monthly day 32":        {Frequency: models.RoutineMonthly, MonthDay: 32, Moment: models.RoutineMorning},
		"unknown frequency":     {Frequency: "yearly", Moment: models.RoutineMorning},
		"unknown moment":        {Frequency: models.RoutineDaily, Moment: "night"},
		"notify without a time": {Frequency: models.RoutineDaily, Moment: models.RoutineMorning, Notify: true},
		"badly formatted time":  {Frequency: models.RoutineDaily, Moment: models.RoutineMorning, Notify: true, Time: strPtr("8:00")},
		"out of range time":     {Frequency: models.RoutineDaily, Moment: models.RoutineMorning, Notify: true, Time: strPtr("25:00")},
	}
	for name, in := range invalid {
		_, err := services.NormalizeRoutineSlots([]services.RoutineSlotInput{in})
		assert.Error(t, err, name)
	}

	_, err = services.NormalizeRoutineSlots(nil)
	assert.Error(t, err)
	tooMany := make([]services.RoutineSlotInput, services.MaxSlotsPerRoutine+1)
	for i := range tooMany {
		tooMany[i] = valid
	}
	_, err = services.NormalizeRoutineSlots(tooMany)
	assert.Error(t, err)
}

// applySlotChanges mimics what the repository writes
func applySlotChanges(slots []models.RoutineSlot, changes services.SlotChanges) []models.RoutineSlot {
	byID := map[uuid.UUID]models.RoutineSlot{}
	for _, s := range slots {
		byID[s.ID] = s
	}
	for _, id := range changes.Delete {
		delete(byID, id)
	}
	for _, s := range changes.Save {
		byID[s.ID] = s
	}
	result := []models.RoutineSlot{}
	for _, s := range byID {
		result = append(result, s)
	}
	return result
}

func openSlots(slots []models.RoutineSlot) []models.RoutineSlot {
	result := []models.RoutineSlot{}
	for _, s := range slots {
		if s.EndDay == nil {
			result = append(result, s)
		}
	}
	return result
}

func TestEditingScheduleDoesNotRewriteHistory(t *testing.T) {
	today := "2026-06-10" // Wednesday
	original := slot(models.RoutineDaily, 0, 0)
	original.StartDay = "2026-06-01"
	toThursdays := services.RoutineSlotInput{
		ID: &original.ID, Frequency: models.RoutineWeekly, Weekdays: weekdays(t, 4), Moment: models.RoutineEvening,
	}
	occurrencesAfter := func(answered map[uuid.UUID]bool) []string {
		changes, err := services.PlanSlotChanges(uuid.New(), []models.RoutineSlot{original},
			[]services.RoutineSlotInput{toThursdays}, today, answered, never)
		require.NoError(t, err)
		r := routine(applySlotChanges([]models.RoutineSlot{original}, changes)...)
		return days(services.BuildOccurrences([]models.Routine{r}, nil, "2026-06-08", "2026-06-18", today))
	}

	assert.Equal(t, []string{"2026-06-08", "2026-06-09", "2026-06-11", "2026-06-18"}, occurrencesAfter(nil))
	assert.Equal(t, []string{"2026-06-08", "2026-06-09", "2026-06-10", "2026-06-11", "2026-06-18"},
		occurrencesAfter(map[uuid.UUID]bool{original.ID: true}), "an answered today stays")
}

func TestEditingOnlyNotificationKeepsTheSlot(t *testing.T) {
	original := slot(models.RoutineDaily, 0, 0)
	changes, err := services.PlanSlotChanges(uuid.New(), []models.RoutineSlot{original},
		[]services.RoutineSlotInput{{
			ID: &original.ID, Frequency: models.RoutineDaily, Moment: models.RoutineMorning,
			Time: strPtr("07:30"), Notify: true,
		}}, "2026-06-10", nil, never)
	require.NoError(t, err)
	require.Len(t, changes.Save, 1)
	assert.Empty(t, changes.Delete)
	assert.Equal(t, original.ID, changes.Save[0].ID)
	assert.Nil(t, changes.Save[0].EndDay)
	assert.Equal(t, "07:30", *changes.Save[0].Time)
}

func TestRemovingAndRepeatedEdits(t *testing.T) {
	today := "2026-06-10"

	old := slot(models.RoutineDaily, 0, 0)
	old.StartDay = "2026-06-01"
	createdToday := slot(models.RoutineDaily, 0, 0)
	createdToday.StartDay = today
	changes, err := services.PlanSlotChanges(uuid.New(), []models.RoutineSlot{old, createdToday}, nil, today, nil, never)
	require.NoError(t, err)
	assert.Equal(t, []uuid.UUID{createdToday.ID}, changes.Delete, "no history, no leftover")
	require.Len(t, changes.Save, 1)
	assert.Equal(t, "2026-06-09", *changes.Save[0].EndDay)

	// Editing twice on a day already answered must not add a second occurrence
	slots := []models.RoutineSlot{old}
	answered := map[uuid.UUID]bool{old.ID: true}
	for _, day := range []int{4, 5} {
		open := openSlots(slots)
		require.Len(t, open, 1)
		changes, err := services.PlanSlotChanges(uuid.New(), open, []services.RoutineSlotInput{{
			ID: &open[0].ID, Frequency: models.RoutineWeekly, Weekdays: weekdays(t, 3, day), Moment: models.RoutineEvening,
		}}, today, answered, never)
		require.NoError(t, err)
		slots = applySlotChanges(slots, changes)
	}
	assert.Equal(t, []string{"2026-06-10", "2026-06-12"},
		days(services.BuildOccurrences([]models.Routine{routine(slots...)}, nil, today, "2026-06-12", today)))

	unknown := uuid.New()
	_, err = services.PlanSlotChanges(uuid.New(), []models.RoutineSlot{old},
		[]services.RoutineSlotInput{{ID: &unknown, Frequency: models.RoutineDaily}}, today, nil, never)
	assert.Error(t, err, "another routine's slot cannot be hijacked")
}

func never(models.RoutineSlot) bool { return false }

func TestLateStartCheck(t *testing.T) {
	paris := loadLoc(t, "Europe/Paris")
	today := "2026-06-01"
	late := func(moment models.RoutineMoment, clock *string, hour, minute int) bool {
		s := models.RoutineSlot{Moment: moment, Time: clock, StartDay: today}
		return services.LateStartCheck(today, time.Date(2026, 6, 1, hour, minute, 0, 0, paris), paris)(s)
	}

	assert.True(t, late(models.RoutineMorning, strPtr("08:00"), 22, 0))
	assert.False(t, late(models.RoutineEvening, strPtr("21:00"), 20, 59))
	assert.False(t, late(models.RoutineEvening, strPtr("00:30"), 22, 0), "00:30 is still ahead")
	assert.False(t, late(models.RoutineMorning, nil, 11, 59))
	assert.True(t, late(models.RoutineMorning, nil, 12, 1))
	assert.True(t, late(models.RoutineNoon, nil, 14, 1))
	assert.False(t, late(models.RoutineEvening, nil, 23, 59))

	tomorrow := models.RoutineSlot{Moment: models.RoutineMorning, StartDay: "2026-06-02"}
	assert.False(t, services.LateStartCheck(today, time.Date(2026, 6, 1, 22, 0, 0, 0, paris), paris)(tomorrow))
}

func TestOptionalFirstDay(t *testing.T) {
	s := slot(models.RoutineWeekly, weekdays(t, 1, 4), 0)
	s.StartDay, s.FirstDayOptional = "2026-06-01", true
	r := routine(s)

	occurrences := services.BuildOccurrences([]models.Routine{r}, nil, "2026-06-01", "2026-06-04", "2026-06-02")
	require.Len(t, occurrences, 2)
	assert.True(t, occurrences[0].Optional)
	assert.True(t, occurrences[0].Editable, "can still be ticked")
	assert.False(t, occurrences[0].CatchUp, "never chased")
	assert.False(t, occurrences[1].Optional, "only the first day")

	logs := []models.RoutineLog{{SlotID: s.ID, Day: "2026-06-01", Status: models.RoutineDone}}
	assert.False(t, services.BuildOccurrences([]models.Routine{r}, logs, "2026-06-01", "2026-06-01", "2026-06-02")[0].Optional,
		"once answered it counts")
}

func TestReschedulingCannotDropWhatWasDueToday(t *testing.T) {
	today := "2026-06-10" // Wednesday
	alwaysLate := func(models.RoutineSlot) bool { return true }
	replacementFor := func(old models.RoutineSlot) models.RoutineSlot {
		changes, err := services.PlanSlotChanges(uuid.New(), []models.RoutineSlot{old}, []services.RoutineSlotInput{{
			ID: &old.ID, Frequency: models.RoutineWeekly, Weekdays: weekdays(t, 3, 5), Moment: models.RoutineMorning,
		}}, today, nil, alwaysLate)
		require.NoError(t, err)
		open := openSlots(changes.Save)
		require.Len(t, open, 1)
		return open[0]
	}

	assert.False(t, replacementFor(slot(models.RoutineDaily, 0, 0)).FirstDayOptional, "was due today")
	assert.True(t, replacementFor(slot(models.RoutineWeekly, weekdays(t, 1), 0)).FirstDayOptional, "wasn't due today")

	changes, err := services.PlanSlotChanges(uuid.New(), nil, []services.RoutineSlotInput{{
		Frequency: models.RoutineDaily, Moment: models.RoutineMorning,
	}}, today, nil, alwaysLate)
	require.NoError(t, err)
	assert.True(t, changes.Save[0].FirstDayOptional)
}

func TestExceptionQuota(t *testing.T) {
	excused := map[string]bool{"2026-06-01": true, "2026-06-02": true, "2026-06-03": true}
	assert.True(t, services.CanExcuseDay(excused, "2026-06-10"), "4th day")
	excused["2026-06-10"] = true
	assert.False(t, services.CanExcuseDay(excused, "2026-06-20"), "5th day")
	assert.True(t, services.CanExcuseDay(excused, "2026-06-10"), "an excused day costs nothing more")

	// The window rolls: 06-01 leaves it on 07-01
	assert.False(t, services.CanExcuseDay(excused, "2026-06-30"))
	assert.True(t, services.CanExcuseDay(excused, "2026-07-01"))

	// Backdating can't squeeze a 5th day into a later window
	assert.False(t, services.CanExcuseDay(excused, "2026-05-31"))
	assert.True(t, services.CanExcuseDay(excused, "2026-05-01"))

	assert.Equal(t, 4, services.CountExceptionDays(excused, "2026-06-30"))
	assert.Equal(t, 3, services.CountExceptionDays(excused, "2026-07-01"))
}

func TestExceptionReasonAndCatchUp(t *testing.T) {
	_, err := services.NormalizeExceptionReason("  a ")
	assert.Error(t, err)
	reason, err := services.NormalizeExceptionReason("  Déplacement ")
	require.NoError(t, err)
	assert.Equal(t, "Déplacement", reason)

	s := slot(models.RoutineWeekly, weekdays(t, 1), 0)
	logs := []models.RoutineLog{{SlotID: s.ID, Day: "2026-06-01", Status: models.RoutineExcused, Reason: reason}}
	assert.Empty(t, services.OpenCatchUps([]models.Routine{routine(s)}, logs, "2026-06-02"))
	assert.Equal(t, reason,
		services.BuildOccurrences([]models.Routine{routine(s)}, logs, "2026-06-01", "2026-06-01", "2026-06-02")[0].Reason)
}

func TestGlobalPause(t *testing.T) {
	account := uuid.New()
	daily := routine(slot(models.RoutineDaily, 0, 0))
	visible := func(pauses []models.RoutineGlobalPause, from, to, today string) []string {
		return days(services.BuildOccurrences(
			services.WithGlobalPauses([]models.Routine{daily}, pauses), nil, from, to, today))
	}

	// Without a resume date: nothing from today on, history untouched
	pauses := services.PlanGlobalPause(nil, account, "2026-06-03", nil)
	assert.Equal(t, []string{"2026-06-01", "2026-06-02"}, visible(pauses, "2026-06-01", "2026-06-30", "2026-06-03"))
	state := services.GlobalPauseOn(pauses, "2027-01-01")
	assert.True(t, state.Paused)
	assert.Nil(t, state.ResumeDay)

	// Adding a resume date edits the same pause; that day is active again
	updated := services.PlanGlobalPause(pauses, account, "2026-06-05", strPtr("2026-06-08"))
	require.Len(t, updated, 1)
	assert.Equal(t, pauses[0].ID, updated[0].ID)
	assert.Equal(t, "2026-06-03", *services.GlobalPauseOn(updated, "2026-06-05").Since)
	assert.Equal(t, []string{"2026-06-01", "2026-06-02", "2026-06-08", "2026-06-09"},
		visible(updated, "2026-06-01", "2026-06-09", "2026-06-05"))
	assert.True(t, services.GlobalPauseOn(updated, "2026-06-07").Paused)
	assert.False(t, services.GlobalPauseOn(updated, "2026-06-08").Paused, "resumes by itself")

	// Resuming by hand ends it today and keeps the past excluded
	save, remove := services.PlanGlobalResume(pauses, "2026-06-05")
	assert.Empty(t, remove)
	require.Len(t, save, 1)
	assert.Equal(t, "2026-06-05", *save[0].EndDay)

	// Paused and resumed the same day: no trace
	save, remove = services.PlanGlobalResume(pauses, "2026-06-03")
	assert.Empty(t, save)
	assert.Equal(t, []uuid.UUID{pauses[0].ID}, remove)

	// A new pause after one has ended doesn't reopen the old one
	again := services.PlanGlobalPause(updated, account, "2026-07-01", nil)
	require.Len(t, again, 1)
	assert.NotEqual(t, updated[0].ID, again[0].ID)

	assert.Empty(t, daily.Pauses, "the routine's own pauses are not modified")
}

func TestValidateResumeDay(t *testing.T) {
	assert.NoError(t, services.ValidateResumeDay(nil, "2026-06-03"))
	assert.NoError(t, services.ValidateResumeDay(strPtr("2026-06-04"), "2026-06-03"))
	assert.Error(t, services.ValidateResumeDay(strPtr("2026-06-03"), "2026-06-03"))
	assert.Error(t, services.ValidateResumeDay(strPtr("2026-06-01"), "2026-06-03"))
	assert.Error(t, services.ValidateResumeDay(strPtr("soon"), "2026-06-03"))
}

func notifying(clock string) models.RoutineSlot {
	s := slot(models.RoutineDaily, 0, 0)
	s.Time, s.Notify = strPtr(clock), true
	return s
}

func TestDueRoutinePushes(t *testing.T) {
	paris := loadLoc(t, "Europe/Paris")
	at := func(hour, minute, second int) time.Time {
		return time.Date(2026, 6, 10, hour, minute, second, 0, paris)
	}

	teeth, shower, silent, later := notifying("21:00"), notifying("21:00"), notifying("21:00"), notifying("21:05")
	silent.Notify, silent.Time = false, nil
	routines := []models.Routine{routine(teeth), routine(shower), routine(silent), routine(later)}
	count := func(rs []models.Routine, logs []models.RoutineLog, now time.Time) []int {
		sizes := []int{}
		for _, g := range services.DueRoutinePushes(rs, logs, paris, now) {
			sizes = append(sizes, len(g.Items))
		}
		return sizes
	}

	assert.Empty(t, count(routines, nil, at(20, 59, 59)), "never early")
	assert.Equal(t, []int{2}, count(routines, nil, at(21, 0, 10)), "same time, one notification")
	assert.Equal(t, []int{2, 1}, count(routines, nil, at(21, 5, 30)), "different times stay apart")
	assert.Equal(t, []int{1}, count(routines, nil, at(21, 30, 0)), "30 minutes late is stale")

	for _, status := range []models.RoutineStatus{models.RoutineDone, models.RoutineSkipped, models.RoutineExcused} {
		logs := []models.RoutineLog{{SlotID: teeth.ID, Day: "2026-06-10", Status: status}}
		assert.Equal(t, []int{1}, count(routines, logs, at(21, 0, 10)), string(status))
	}

	// Paused, globally paused and archived routines are silent
	paused := routine(teeth)
	paused.Pauses = []models.RoutinePause{{StartDay: "2026-06-10"}}
	assert.Empty(t, count([]models.Routine{paused}, nil, at(21, 0, 10)))
	global := services.WithGlobalPauses(routines, []models.RoutineGlobalPause{{StartDay: "2026-06-01"}})
	assert.Empty(t, count(global, nil, at(21, 0, 10)))
	archived := routine(teeth)
	archivedAt := at(12, 0, 0)
	archived.ArchivedAt = &archivedAt
	assert.Empty(t, count([]models.Routine{archived}, nil, at(21, 0, 10)))

	// A slot saved after its time must not fire immediately
	edited := notifying("21:00")
	edited.UpdatedAt = at(21, 10, 0)
	assert.Empty(t, count([]models.Routine{routine(edited)}, nil, at(21, 10, 20)))
}

func TestDueSnoozes(t *testing.T) {
	paris := loadLoc(t, "Europe/Paris")
	s := notifying("08:00")
	r := routine(s)
	until := time.Date(2026, 6, 10, 20, 0, 0, 0, paris)
	logs := []models.RoutineLog{{SlotID: s.ID, Day: "2026-06-10", Status: models.RoutineSnoozed, SnoozedUntil: &until}}
	due := func(rs []models.Routine, now time.Time) []services.RoutinePushGroup {
		return services.DueRoutinePushes(rs, logs, paris, now)
	}

	assert.Empty(t, due([]models.Routine{r}, until.Add(-time.Minute)))
	groups := due([]models.Routine{r}, until.Add(20*time.Second))
	require.Len(t, groups, 1)
	assert.Equal(t, until, groups[0].Items[0].DueAt)
	assert.Empty(t, due([]models.Routine{r}, until.Add(time.Hour)), "never chased afterwards")

	// A pause silences a pending "later" too, even though the answer is kept
	r.Pauses = []models.RoutinePause{{StartDay: "2026-06-10"}}
	assert.Empty(t, due([]models.Routine{r}, until.Add(20*time.Second)))

	// A weekly occurrence being caught up keeps its original day
	monday := slot(models.RoutineWeekly, weekdays(t, 1), 0)
	monday.Notify, monday.Time = true, strPtr("20:00")
	next := time.Date(2026, 6, 9, 10, 0, 0, 0, paris)
	logs = []models.RoutineLog{{SlotID: monday.ID, Day: "2026-06-08", Status: models.RoutineSnoozed, SnoozedUntil: &next}}
	groups = due([]models.Routine{routine(monday)}, next.Add(time.Second))
	require.Len(t, groups, 1)
	assert.Equal(t, "2026-06-08", groups[0].Items[0].Day)
}

func TestRoutinePushPayload(t *testing.T) {
	paris := loadLoc(t, "Europe/Paris")
	now := time.Date(2026, 6, 10, 21, 0, 5, 0, paris)
	routines := []models.Routine{}
	for i := 0; i < 40; i++ {
		r := routine(notifying("21:00"))
		r.Name, r.Icon = strings.Repeat("é", 100), "🦷"
		routines = append(routines, r)
	}
	groups := services.DueRoutinePushes(routines, nil, paris, now)
	require.Len(t, groups, 3, "split to fit in a push")
	for _, g := range groups {
		data, dayEnd, err := services.RoutinePushData(g, paris, now)
		require.NoError(t, err)
		size := 0
		for k, v := range data {
			size += len(k) + len(v)
		}
		assert.Less(t, size, 4000)
		assert.Equal(t, "routine", data["type"])
		assert.NotContains(t, data, "message", "older apps would show it as a reminder")
		assert.Equal(t, time.Date(2026, 6, 11, 4, 0, 0, 0, paris), dayEnd)
		assert.Equal(t, strconv.FormatInt(time.Date(2026, 6, 10, 19, 0, 0, 0, paris).UnixMilli(), 10), data["tonight_before"])
	}
}
