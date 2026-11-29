package services

// Per-account caps that prevent a single account from flooding the system
// with an unbounded number of reminders or "Don't Forget Me" items.
const (
	MaxRemindersPerAccount    = 100
	MaxDFMItemsPerNote        = 100
	MaxPlannerItemsPerAccount = 100
	MaxRoutinesPerAccount     = 50
	MaxSlotsPerRoutine        = 10
	// Exceptions are counted in days, not occurrences: a trip takes out every
	// routine of the day at once
	MaxRoutineExceptionDays    = 4
	RoutineExceptionWindowDays = 30
)
