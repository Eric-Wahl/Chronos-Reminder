package services

// Gamification: entirely derived from the history, so that corrections are
// always taken into account. Only the best definitive streak is stored.

import (
	"time"

	"github.com/ericp/chronos-bot-reminder/internal/database/models"
)

const (
	// RoutineWeekGoalPercent is what makes a week successful, over all routines
	RoutineWeekGoalPercent = 80

	// RoutineHistoryWeeks bounds how far back streaks are recomputed
	RoutineHistoryWeeks = 156
)

// RoutineBadgeWeeks are the streak lengths rewarded by a badge
var RoutineBadgeWeeks = []int{1, 4, 12, 26, 52}

type RoutineBadgeState string

const (
	BadgeLocked RoutineBadgeState = "locked" // never earned
	BadgeActive RoutineBadgeState = "active" // held by the current streak
	BadgeGreyed RoutineBadgeState = "greyed" // earned before, until earned again
)

type RoutineBadge struct {
	Weeks int               `json:"weeks"`
	State RoutineBadgeState `json:"state"`
}

// RoutineCount is how much of a set of occurrences is validated
type RoutineCount struct {
	Total     int `json:"total"`
	Validated int `json:"validated"`
}

func (c RoutineCount) reachesGoal() bool {
	return c.Total > 0 && c.Validated*100 >= c.Total*RoutineWeekGoalPercent
}

// add counts an occurrence. Optional ones don't count while unanswered, and
// exceptions are validated.
func (c *RoutineCount) add(o RoutineOccurrence) {
	if o.Optional {
		return
	}
	c.Total++
	if o.Status == models.RoutineDone || o.Status == models.RoutineExcused {
		c.Validated++
	}
}

type RoutineWeekProgress struct {
	RoutineCount      // over the whole week, days to come included
	Needed       int  `json:"needed"` // validations missing to reach the goal
	Secured      bool `json:"secured"`
}

type RoutineStreak struct {
	Current int `json:"current"`
	Best    int `json:"best"`
}

type RoutineProgress struct {
	Today  RoutineCount        `json:"today"`
	Week   RoutineWeekProgress `json:"week"`
	Streak RoutineStreak       `json:"streak"`
	Badges []RoutineBadge      `json:"badges"`
	// Only ever reported when positive: there is no "worse than last week"
	BetterThanLastWeek bool `json:"better_than_last_week"`
}

// RoutineWeekStart returns the Monday of the day's week
func RoutineWeekStart(day string) string {
	date, err := ParseRoutineDay(day)
	if err != nil {
		return day
	}
	return AddRoutineDays(day, -((int(date.Weekday()) + 6) % 7))
}

// RoutineHistoryStart is the first day progress has to be computed from
func RoutineHistoryStart(routines []models.Routine, today string) string {
	thisWeek := RoutineWeekStart(today)
	start := thisWeek
	for _, r := range routines {
		for _, s := range r.Slots {
			if s.StartDay < start {
				start = RoutineWeekStart(s.StartDay)
			}
		}
	}
	if oldest := AddRoutineDays(thisWeek, -7*RoutineHistoryWeeks); start < oldest {
		return oldest
	}
	return start
}

// ComputeRoutineProgress derives streaks and badges from the history.
// storedBest is the best streak already made definitive; the second result is
// its new value, which only includes weeks that can't be corrected anymore.
// Routines must come with the account-wide pauses applied, and logs must cover
// RoutineHistoryStart to the end of the current week.
func ComputeRoutineProgress(routines []models.Routine, logs []models.RoutineLog, today string, storedBest int) (RoutineProgress, int) {
	thisWeek := RoutineWeekStart(today)
	start := RoutineHistoryStart(routines, today)
	byDay := map[string][]RoutineOccurrence{}
	for _, o := range BuildOccurrences(routines, logs, start, AddRoutineDays(thisWeek, 6), today) {
		byDay[o.Day] = append(byDay[o.Day], o)
	}
	count := func(from, to string) RoutineCount {
		var c RoutineCount
		for day := from; day <= to; day = AddRoutineDays(day, 1) {
			for _, o := range byDay[day] {
				c.add(o)
			}
		}
		return c
	}

	var progress RoutineProgress
	current, best, definitive := 0, 0, storedBest
	for week := start; week < thisWeek; week = AddRoutineDays(week, 7) {
		c := count(week, AddRoutineDays(week, 6))
		if c.Total == 0 {
			continue // neutral: nothing was expected
		}
		if !c.reachesGoal() {
			current = 0
			continue
		}
		current++
		best = max(best, current)
		// Its Sunday can't be corrected anymore, and neither can older weeks
		if !IsRoutineDayEditable(AddRoutineDays(week, 6), today) {
			definitive = max(definitive, current)
		}
	}

	week := count(thisWeek, AddRoutineDays(thisWeek, 6))
	progress.Week = RoutineWeekProgress{RoutineCount: week, Secured: week.reachesGoal()}
	if week.Total > 0 {
		goal := (week.Total*RoutineWeekGoalPercent + 99) / 100
		progress.Week.Needed = max(goal-week.Validated, 0)
	}
	// The running week counts as soon as it can't be lost, and never breaks
	// the streak before it is over
	if progress.Week.Secured {
		current++
		best = max(best, current)
	}
	best = max(best, definitive)

	progress.Today = count(today, today)
	progress.Streak = RoutineStreak{Current: current, Best: best}
	for _, weeks := range RoutineBadgeWeeks {
		state := BadgeLocked
		switch {
		case current >= weeks:
			state = BadgeActive
		case best >= weeks:
			state = BadgeGreyed
		}
		progress.Badges = append(progress.Badges, RoutineBadge{Weeks: weeks, State: state})
	}

	// Same weekdays of both weeks, to compare like with like
	soFar := count(thisWeek, today)
	before := count(AddRoutineDays(thisWeek, -7), AddRoutineDays(today, -7))
	progress.BetterThanLastWeek = soFar.Total > 0 && before.Total > 0 &&
		soFar.Validated*before.Total > before.Validated*soFar.Total

	return progress, definitive
}

// ---- Daily summary ----

// RoutineSummary is the end-of-day recap
type RoutineSummary struct {
	Day       string
	DueAt     time.Time
	Count     RoutineCount
	Remaining []RoutinePushItem // still unanswered, at most what fits in a push
	More      int               // unanswered ones that didn't fit
}

// DueRoutineSummary returns the recap to send at now, or nil. There is one
// only if something was expected today, and, unless the user wants it anyway,
// only if something is left unanswered.
func DueRoutineSummary(routines []models.Routine, logs []models.RoutineLog, settings models.RoutineSettings, loc *time.Location, now time.Time) *RoutineSummary {
	if !settings.SummaryEnabled {
		return nil
	}
	today := RoutineDay(now, loc)
	due, err := SlotInstant(today, settings.SummaryTime, loc)
	if err != nil || due.After(now) || now.Sub(due) >= RoutinePushGrace {
		return nil
	}
	// A time chosen after it had passed starts tomorrow
	if settings.SummaryChangedAt != nil && due.Before(*settings.SummaryChangedAt) {
		return nil
	}

	active := []models.Routine{}
	createdAt := map[string]time.Time{}
	for _, r := range routines {
		if r.ArchivedAt != nil || IsRoutinePausedOn(r.Pauses, today) {
			continue
		}
		active = append(active, r)
		for _, s := range r.Slots {
			createdAt[s.ID.String()] = s.CreatedAt
		}
	}

	summary := &RoutineSummary{Day: today, DueAt: due}
	existed := false
	for _, o := range BuildOccurrences(active, logs, today, today, today) {
		if o.Optional {
			continue
		}
		summary.Count.add(o)
		existed = existed || createdAt[o.SlotID.String()].Before(due)
		if o.Status != models.RoutinePending && o.Status != models.RoutineSnoozed {
			continue
		}
		if len(summary.Remaining) >= routinePushMaxItems {
			summary.More++
			continue
		}
		summary.Remaining = append(summary.Remaining, newRoutinePushItem(o, due))
	}
	// Routines created after the recap time don't trigger one on the spot
	if summary.Count.Total == 0 || !existed {
		return nil
	}
	if len(summary.Remaining) == 0 && !settings.SummaryWhenComplete {
		return nil
	}
	return summary
}
