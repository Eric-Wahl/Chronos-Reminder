package models

import (
	"encoding/json"
	"fmt"
	"time"

	"github.com/google/uuid"
	"gorm.io/gorm"
)

// Routine days are stored as "YYYY-MM-DD" strings: they are calendar days in
// the account's timezone (ending at 4 AM, see services.RoutineDay), not
// instants, so they must never be shifted by a timezone conversion.

type RoutineFrequency string

const (
	RoutineDaily   RoutineFrequency = "daily"
	RoutineWeekly  RoutineFrequency = "weekly"
	RoutineMonthly RoutineFrequency = "monthly"
)

type RoutineMoment string

const (
	RoutineMorning RoutineMoment = "morning"
	RoutineNoon    RoutineMoment = "noon"
	RoutineEvening RoutineMoment = "evening"
)

func (m RoutineMoment) IsValid() bool {
	return m == RoutineMorning || m == RoutineNoon || m == RoutineEvening
}

type RoutineStatus string

const (
	RoutinePending RoutineStatus = "pending" // never stored: it's the absence of a log
	RoutineDone    RoutineStatus = "done"
	RoutineSkipped RoutineStatus = "skipped"
	RoutineSnoozed RoutineStatus = "snoozed"
	// RoutineExcused validates an occurrence that couldn't be done for an
	// exceptional reason (emergency, travel). It is limited by a quota and is
	// never offered from a notification.
	RoutineExcused RoutineStatus = "excused"
)

// WeekdaySet is a bitmask of ISO weekdays (bit 0 = Monday ... bit 6 =
// Sunday), exposed in JSON as an array of ISO day numbers (1..7).
type WeekdaySet int16

// NewWeekdaySet builds a set from ISO day numbers (1 = Monday ... 7 = Sunday)
func NewWeekdaySet(days ...int) (WeekdaySet, error) {
	var set WeekdaySet
	for _, d := range days {
		if d < 1 || d > 7 {
			return 0, fmt.Errorf("invalid weekday %d: expected 1 (Monday) to 7 (Sunday)", d)
		}
		set |= 1 << (d - 1)
	}
	return set, nil
}

func (s WeekdaySet) Has(day time.Weekday) bool {
	return s&(1<<((int(day)+6)%7)) != 0
}

// IsEveryDay reports whether all seven days are selected
func (s WeekdaySet) IsEveryDay() bool {
	return s == 0x7F
}

func (s WeekdaySet) Days() []int {
	days := []int{}
	for d := 1; d <= 7; d++ {
		if s&(1<<(d-1)) != 0 {
			days = append(days, d)
		}
	}
	return days
}

func (s WeekdaySet) MarshalJSON() ([]byte, error) {
	return json.Marshal(s.Days())
}

func (s *WeekdaySet) UnmarshalJSON(data []byte) error {
	var days []int
	if err := json.Unmarshal(data, &days); err != nil {
		return err
	}
	set, err := NewWeekdaySet(days...)
	if err != nil {
		return err
	}
	*s = set
	return nil
}

func (Routine) TableName() string      { return "routines" }
func (RoutineSlot) TableName() string  { return "routine_slots" }
func (RoutinePause) TableName() string { return "routine_pauses" }
func (RoutineLog) TableName() string   { return "routine_logs" }

func (RoutineGlobalPause) TableName() string { return "routine_global_pauses" }

func (RoutineDelivery) TableName() string { return "routine_deliveries" }

func (RoutineSettings) TableName() string { return "routine_settings" }

// Routine is a small recurring habit ("charge my watch"). When it happens is
// defined by its slots.
type Routine struct {
	ID         uuid.UUID  `gorm:"type:uuid;primaryKey;default:gen_random_uuid()" json:"id"`
	AccountID  uuid.UUID  `gorm:"type:uuid;not null;index" json:"account_id"`
	Name       string     `gorm:"not null" json:"name"`
	Icon       string     `gorm:"type:varchar(32);not null;default:''" json:"icon"`
	ArchivedAt *time.Time `gorm:"default:null" json:"archived_at,omitempty"`
	CreatedAt  time.Time  `gorm:"not null;default:now()" json:"created_at"`
	UpdatedAt  time.Time  `gorm:"not null;default:now()" json:"updated_at"`

	// Relationships
	Account *Account       `gorm:"foreignKey:AccountID;constraint:OnDelete:CASCADE" json:"-"`
	Slots   []RoutineSlot  `gorm:"foreignKey:RoutineID;constraint:OnDelete:CASCADE" json:"slots"`
	Pauses  []RoutinePause `gorm:"foreignKey:RoutineID;constraint:OnDelete:CASCADE" json:"-"`
}

// RoutineSlot is one schedule of a routine. It is versioned so that history
// is never rewritten: changing when a slot happens closes it (EndDay) and
// opens a new one. Changing only its moment or notification is done in place.
type RoutineSlot struct {
	ID        uuid.UUID        `gorm:"type:uuid;primaryKey;default:gen_random_uuid()" json:"id"`
	RoutineID uuid.UUID        `gorm:"type:uuid;not null;index" json:"routine_id"`
	Frequency RoutineFrequency `gorm:"type:varchar(16);not null" json:"frequency"`
	Weekdays  WeekdaySet       `gorm:"type:smallint;not null;default:0" json:"weekdays"`
	MonthDay  int              `gorm:"type:smallint;not null;default:0" json:"month_day"`
	Moment    RoutineMoment    `gorm:"type:varchar(16);not null" json:"moment"`
	Time      *string          `gorm:"column:notify_time;type:varchar(5);default:null" json:"time"` // "HH:MM", only when notifying
	Notify    bool             `gorm:"not null;default:false" json:"notify"`
	StartDay  string           `gorm:"type:varchar(10);not null" json:"start_day"`
	EndDay    *string          `gorm:"type:varchar(10);default:null" json:"end_day,omitempty"` // inclusive
	// FirstDayOptional is set when the slot was added after its time had
	// already passed: StartDay then only counts if it gets an answer.
	FirstDayOptional bool      `gorm:"not null;default:false" json:"-"`
	CreatedAt        time.Time `gorm:"not null;default:now()" json:"created_at"`
	UpdatedAt        time.Time `gorm:"not null;default:now()" json:"updated_at"`
}

// RoutinePause excludes a routine from its schedule from StartDay up to, but
// not including, EndDay. A nil EndDay means it is still paused.
type RoutinePause struct {
	ID        uuid.UUID `gorm:"type:uuid;primaryKey;default:gen_random_uuid()" json:"id"`
	RoutineID uuid.UUID `gorm:"type:uuid;not null;index" json:"routine_id"`
	StartDay  string    `gorm:"type:varchar(10);not null" json:"start_day"`
	EndDay    *string   `gorm:"type:varchar(10);default:null" json:"end_day,omitempty"`
}

// RoutineGlobalPause suspends all of an account's routines (holidays...),
// from StartDay up to, but not including, EndDay: the day they resume. A nil
// EndDay means no resume date has been chosen.
type RoutineGlobalPause struct {
	ID        uuid.UUID `gorm:"type:uuid;primaryKey;default:gen_random_uuid()" json:"id"`
	AccountID uuid.UUID `gorm:"type:uuid;not null;index" json:"account_id"`
	StartDay  string    `gorm:"type:varchar(10);not null" json:"start_day"`
	EndDay    *string   `gorm:"type:varchar(10);default:null" json:"end_day,omitempty"`

	Account *Account `gorm:"foreignKey:AccountID;constraint:OnDelete:CASCADE" json:"-"`
}

func (p *RoutineGlobalPause) BeforeCreate(tx *gorm.DB) error {
	if p.ID == uuid.Nil {
		p.ID = uuid.New()
	}
	return nil
}

// RoutineDelivery records that an occurrence was notified for a given due
// time (its slot time, or the end of a "later"), so it is only sent once.
type RoutineDelivery struct {
	ID        uuid.UUID `gorm:"type:uuid;primaryKey;default:gen_random_uuid()" json:"id"`
	AccountID uuid.UUID `gorm:"type:uuid;not null;index" json:"account_id"`
	SlotID    uuid.UUID `gorm:"type:uuid;not null;uniqueIndex:idx_routine_deliveries_due,priority:1" json:"slot_id"`
	Day       string    `gorm:"type:varchar(10);not null;uniqueIndex:idx_routine_deliveries_due,priority:2" json:"day"`
	DueAt     time.Time `gorm:"type:timestamptz;not null;uniqueIndex:idx_routine_deliveries_due,priority:3" json:"due_at"`
	CreatedAt time.Time `gorm:"type:timestamptz;not null;default:now();index" json:"created_at"`

	Account *Account     `gorm:"foreignKey:AccountID;constraint:OnDelete:CASCADE" json:"-"`
	Slot    *RoutineSlot `gorm:"foreignKey:SlotID;constraint:OnDelete:CASCADE" json:"-"`
}

func (d *RoutineDelivery) BeforeCreate(tx *gorm.DB) error {
	if d.ID == uuid.Nil {
		d.ID = uuid.New()
	}
	return nil
}

// RoutineSettings holds an account's routine preferences. No row means the
// defaults. The booleans have no database default on purpose: GORM would then
// replace an explicit false with it.
type RoutineSettings struct {
	AccountID           uuid.UUID `gorm:"type:uuid;primaryKey" json:"-"`
	SummaryEnabled      bool      `gorm:"not null" json:"summary_enabled"`
	SummaryTime         string    `gorm:"type:varchar(5);not null" json:"summary_time"`
	SummaryWhenComplete bool      `gorm:"not null" json:"summary_when_complete"`
	GamificationEnabled bool      `gorm:"not null" json:"gamification_enabled"`

	SummaryChangedAt *time.Time `gorm:"type:timestamptz;default:null" json:"-"`
	LastSummaryDay   string     `gorm:"type:varchar(10);not null;default:''" json:"-"`
	BestStreak       int        `gorm:"not null;default:0" json:"-"` // definitive weeks only

	Account *Account `gorm:"foreignKey:AccountID;constraint:OnDelete:CASCADE" json:"-"`
}

// DefaultRoutineSettings is what an account has until it changes something
func DefaultRoutineSettings(accountID uuid.UUID) RoutineSettings {
	return RoutineSettings{
		AccountID:           accountID,
		SummaryEnabled:      true,
		SummaryTime:         "21:30",
		SummaryWhenComplete: true,
		GamificationEnabled: true,
	}
}

// RoutineLog is the user's answer for one slot on one routine day. Pending
// occurrences have no log: occurrences are computed from the slots.
type RoutineLog struct {
	ID           uuid.UUID     `gorm:"type:uuid;primaryKey;default:gen_random_uuid()" json:"id"`
	AccountID    uuid.UUID     `gorm:"type:uuid;not null;index:idx_routine_logs_account_day,priority:1" json:"account_id"`
	RoutineID    uuid.UUID     `gorm:"type:uuid;not null;index" json:"routine_id"`
	SlotID       uuid.UUID     `gorm:"type:uuid;not null;uniqueIndex:idx_routine_logs_slot_day,priority:1" json:"slot_id"`
	Day          string        `gorm:"type:varchar(10);not null;uniqueIndex:idx_routine_logs_slot_day,priority:2;index:idx_routine_logs_account_day,priority:2" json:"day"`
	Status       RoutineStatus `gorm:"type:varchar(16);not null" json:"status"`
	SnoozedUntil *time.Time    `gorm:"type:timestamptz;default:null" json:"snoozed_until,omitempty"`
	Reason       string        `gorm:"type:varchar(200);not null;default:''" json:"reason,omitempty"` // why it was excused
	RespondedAt  time.Time     `gorm:"type:timestamptz;not null;default:now()" json:"responded_at"`

	// Relationships
	Account *Account     `gorm:"foreignKey:AccountID;constraint:OnDelete:CASCADE" json:"-"`
	Routine *Routine     `gorm:"foreignKey:RoutineID;constraint:OnDelete:CASCADE" json:"-"`
	Slot    *RoutineSlot `gorm:"foreignKey:SlotID;constraint:OnDelete:CASCADE" json:"-"`
}

func (r *Routine) BeforeCreate(tx *gorm.DB) error {
	if r.ID == uuid.Nil {
		r.ID = uuid.New()
	}
	return nil
}

func (s *RoutineSlot) BeforeCreate(tx *gorm.DB) error {
	if s.ID == uuid.Nil {
		s.ID = uuid.New()
	}
	return nil
}

func (p *RoutinePause) BeforeCreate(tx *gorm.DB) error {
	if p.ID == uuid.Nil {
		p.ID = uuid.New()
	}
	return nil
}

func (l *RoutineLog) BeforeCreate(tx *gorm.DB) error {
	if l.ID == uuid.Nil {
		l.ID = uuid.New()
	}
	return nil
}
