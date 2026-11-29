package tests

import (
	"testing"
	"time"

	"github.com/ericp/chronos-bot-reminder/internal/database/models"
	"github.com/ericp/chronos-bot-reminder/internal/services"
	"github.com/google/uuid"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

// A daily routine started on Monday 2026-06-01: 7 occurrences a week, so a
// week needs 6 (5/7 is only 71%)
func history(s models.RoutineSlot, validatedPerWeek ...int) []models.RoutineLog {
	logs := []models.RoutineLog{}
	for week, validated := range validatedPerWeek {
		for d := 0; d < validated; d++ {
			logs = append(logs, models.RoutineLog{SlotID: s.ID, Day: services.AddRoutineDays("2026-06-01", week*7+d), Status: models.RoutineDone})
		}
	}
	return logs
}

func progressSlot() models.RoutineSlot {
	s := slot(models.RoutineDaily, 0, 0)
	s.StartDay = "2026-06-01"
	return s
}

func compute(s models.RoutineSlot, logs []models.RoutineLog, today string, stored int) (services.RoutineProgress, int) {
	return services.ComputeRoutineProgress([]models.Routine{routine(s)}, logs, today, stored)
}

func states(p services.RoutineProgress) []services.RoutineBadgeState {
	result := []services.RoutineBadgeState{}
	for _, b := range p.Badges {
		result = append(result, b.State)
	}
	return result
}

func TestWeekGoalAndStreak(t *testing.T) {
	s := progressSlot()
	// Monday of week 3, nothing answered yet that week
	p, _ := compute(s, history(s, 6, 7), "2026-06-15", 0)
	assert.Equal(t, 2, p.Streak.Current, "6 of 7 is above 80%")
	assert.Equal(t, services.RoutineWeekProgress{RoutineCount: services.RoutineCount{Total: 7}, Needed: 6}, p.Week)

	p, _ = compute(s, history(s, 7, 5), "2026-06-15", 0)
	assert.Equal(t, 0, p.Streak.Current, "one failed week loses the streak")
	assert.Equal(t, 1, p.Streak.Best)
}

func TestRunningWeekCountsOnceSecuredAndNeverBreaks(t *testing.T) {
	s := progressSlot()
	// Friday of week 2: 4 of 7 can't secure it yet
	p, _ := compute(s, history(s, 7, 4), "2026-06-12", 0)
	assert.Equal(t, 1, p.Streak.Current, "still running: not lost")
	assert.False(t, p.Week.Secured)
	assert.Equal(t, 2, p.Week.Needed)

	p, _ = compute(s, history(s, 7, 6), "2026-06-13", 0)
	assert.True(t, p.Week.Secured)
	assert.Equal(t, 2, p.Streak.Current)
	assert.Zero(t, p.Week.Needed)
}

func TestBadgesAreGreyedNeverLockedAgain(t *testing.T) {
	s := progressSlot()
	fourWeeks := history(s, 7, 7, 7, 7)
	p, definitive := compute(s, fourWeeks, "2026-06-29", 0)
	assert.Equal(t, 4, p.Streak.Current)
	assert.Equal(t, []services.RoutineBadgeState{"active", "active", "locked", "locked", "locked"}, states(p))
	assert.Equal(t, 3, definitive, "last week can still be corrected")

	// Two weeks later, week 5 was missed
	p, definitive = compute(s, history(s, 7, 7, 7, 7, 0), "2026-07-13", 3)
	assert.Equal(t, 4, definitive)
	assert.Equal(t, []services.RoutineBadgeState{"greyed", "greyed", "locked", "locked", "locked"}, states(p))

	// Earning one again colours it again, while the other stays grey
	p, _ = compute(s, history(s, 7, 7, 7, 7, 0, 7), "2026-07-13", 4)
	assert.Equal(t, []services.RoutineBadgeState{"active", "greyed", "locked", "locked", "locked"}, states(p))

	// The stored best survives a history that disappeared
	p, _ = compute(s, nil, "2026-07-13", 12)
	assert.Equal(t, []services.RoutineBadgeState{"greyed", "greyed", "greyed", "locked", "locked"}, states(p))
}

func TestCorrectionRecomputesAndProvisionalBadgesAreNotStored(t *testing.T) {
	s := progressSlot()
	_, definitive := compute(s, history(s, 7), "2026-06-14", 0)
	assert.Zero(t, definitive, "Sunday 06-07 can be corrected until 06-14")
	_, definitive = compute(s, history(s, 7), "2026-06-15", 0)
	assert.Equal(t, 1, definitive)

	p, _ := compute(s, history(s, 5, 7), "2026-06-15", 0)
	assert.Equal(t, 1, p.Streak.Current)
	p, _ = compute(s, history(s, 6, 7), "2026-06-15", 0)
	assert.Equal(t, 2, p.Streak.Current, "a correction restores the streak")
}

func TestPausedWeeksAreNeutralAndExceptionsValidate(t *testing.T) {
	s := progressSlot()
	logs := history(s, 7, 0, 5)
	logs = append(logs, models.RoutineLog{SlotID: s.ID, Day: "2026-06-20", Status: models.RoutineExcused})
	r := routine(s)
	r.Pauses = []models.RoutinePause{{StartDay: "2026-06-08", EndDay: strPtr("2026-06-15")}}
	p, _ := services.ComputeRoutineProgress([]models.Routine{r}, logs, "2026-06-22", 0)
	assert.Equal(t, 2, p.Streak.Current, "paused week skipped, 5 done + 1 exception is 6 of 7")

	logs[len(logs)-1].Status = models.RoutineSkipped
	p, _ = services.ComputeRoutineProgress([]models.Routine{r}, logs, "2026-06-22", 0)
	assert.Zero(t, p.Streak.Current, "a skip is not validated")

	empty, _ := services.ComputeRoutineProgress(nil, nil, "2026-06-22", 0)
	assert.Zero(t, empty.Streak.Current)
	assert.False(t, empty.Week.Secured, "nothing expected is not a success")
}

func TestOnlyPositiveComparison(t *testing.T) {
	s := progressSlot()
	// Wednesday of week 2, compared with Monday to Wednesday of week 1
	better := append(history(s, 1), history(s, 0, 2)...)
	p, _ := compute(s, better, "2026-06-10", 0)
	assert.True(t, p.BetterThanLastWeek)
	p, _ = compute(s, history(s, 3, 3), "2026-06-10", 0)
	assert.False(t, p.BetterThanLastWeek, "equal is not better")
	p, _ = compute(s, history(s, 7), "2026-06-03", 0)
	assert.False(t, p.BetterThanLastWeek, "no previous week")
}

func TestHistoryIsBounded(t *testing.T) {
	s := progressSlot()
	s.StartDay = "2015-01-01"
	assert.Equal(t, services.AddRoutineDays("2026-06-15", -7*services.RoutineHistoryWeeks),
		services.RoutineHistoryStart([]models.Routine{routine(s)}, "2026-06-17"))
}

func TestDueRoutineSummary(t *testing.T) {
	paris := loadLoc(t, "Europe/Paris")
	at := func(hour, minute int) time.Time { return time.Date(2026, 6, 10, hour, minute, 0, 0, paris) }
	a, b := progressSlot(), progressSlot()
	routines := []models.Routine{routine(a), routine(b)}
	settings := models.DefaultRoutineSettings(uuid.New())
	done := func(slots ...models.RoutineSlot) []models.RoutineLog {
		logs := []models.RoutineLog{}
		for _, s := range slots {
			logs = append(logs, models.RoutineLog{SlotID: s.ID, Day: "2026-06-10", Status: models.RoutineDone})
		}
		return logs
	}
	due := func(logs []models.RoutineLog, st models.RoutineSettings, now time.Time) *services.RoutineSummary {
		return services.DueRoutineSummary(routines, logs, st, paris, now)
	}

	assert.Nil(t, due(nil, settings, at(21, 29)))
	assert.Nil(t, due(nil, settings, at(22, 0)), "too late")
	summary := due(done(a), settings, at(21, 30))
	require.NotNil(t, summary)
	assert.Equal(t, services.RoutineCount{Total: 2, Validated: 1}, summary.Count)
	require.Len(t, summary.Remaining, 1)
	assert.Equal(t, b.ID, summary.Remaining[0].SlotID)

	require.NotNil(t, due(done(a, b), settings, at(21, 30)), "sent even when complete by default")
	quiet := settings
	quiet.SummaryWhenComplete = false
	assert.Nil(t, due(done(a, b), quiet, at(21, 30)))
	assert.NotNil(t, due(done(a), quiet, at(21, 30)))

	off := settings
	off.SummaryEnabled = false
	assert.Nil(t, due(nil, off, at(21, 30)))

	changed := settings
	moment := at(21, 40)
	changed.SummaryChangedAt = &moment
	assert.Nil(t, due(nil, changed, at(21, 41)), "a time set after it passed waits for tomorrow")

	assert.Nil(t, services.DueRoutineSummary(
		services.WithGlobalPauses(routines, []models.RoutineGlobalPause{{StartDay: "2026-06-01"}}),
		nil, settings, paris, at(21, 30)), "silent while paused")
	assert.Nil(t, services.DueRoutineSummary(nil, nil, settings, paris, at(21, 30)), "nothing today")

	late := progressSlot()
	late.CreatedAt = at(21, 45)
	assert.Nil(t, services.DueRoutineSummary([]models.Routine{routine(late)}, nil, settings, paris, at(21, 46)))

	many := []models.Routine{}
	for i := 0; i < 20; i++ {
		many = append(many, routine(progressSlot()))
	}
	big := services.DueRoutineSummary(many, nil, settings, paris, at(21, 30))
	assert.Len(t, big.Remaining, 15)
	assert.Equal(t, 5, big.More)
	data, _, err := services.RoutineSummaryData(*big, paris, at(21, 30))
	require.NoError(t, err)
	assert.Equal(t, []string{"routine_summary", "20", "0", "5"}, []string{data["type"], data["total"], data["validated"], data["more"]})
	assert.NotContains(t, data, "message")

	complete, _, err := services.RoutineSummaryData(*due(done(a, b), settings, at(21, 30)), paris, at(21, 30))
	require.NoError(t, err)
	assert.Equal(t, "[]", complete["items"])
}
