package repositories

import (
	"errors"
	"time"

	"github.com/ericp/chronos-bot-reminder/internal/database/models"
	"github.com/google/uuid"
	"gorm.io/gorm"
	"gorm.io/gorm/clause"
)

type routineRepository struct {
	db *gorm.DB
}

// NewRoutineRepository creates a new routine repository instance
func NewRoutineRepository(db *gorm.DB) RoutineRepository {
	return &routineRepository{db: db}
}

func (r *routineRepository) withSchedule() *gorm.DB {
	return r.db.
		Preload("Slots", func(db *gorm.DB) *gorm.DB { return db.Order("created_at ASC, id ASC") }).
		Preload("Pauses")
}

// Create stores a routine along with its slots
func (r *routineRepository) Create(routine *models.Routine) error {
	return r.db.Create(routine).Error
}

func (r *routineRepository) GetByID(id uuid.UUID) (*models.Routine, error) {
	var routine models.Routine
	if err := r.withSchedule().First(&routine, "id = ?", id).Error; err != nil {
		if errors.Is(err, gorm.ErrRecordNotFound) {
			return nil, nil
		}
		return nil, err
	}
	return &routine, nil
}

// GetByAccountID returns every routine of the account, archived ones
// included, since they are still part of the history.
func (r *routineRepository) GetByAccountID(accountID uuid.UUID) ([]models.Routine, error) {
	var routines []models.Routine
	err := r.withSchedule().
		Where("account_id = ?", accountID).
		Order("created_at ASC, id ASC").
		Find(&routines).Error
	return routines, err
}

// CountActiveByAccountID counts non-archived routines, for the per-account cap
func (r *routineRepository) CountActiveByAccountID(accountID uuid.UUID) (int64, error) {
	var count int64
	err := r.db.Model(&models.Routine{}).
		Where("account_id = ? AND archived_at IS NULL", accountID).
		Count(&count).Error
	return count, err
}

// SaveWithSlots atomically updates a routine and applies its slot changes
func (r *routineRepository) SaveWithSlots(routine *models.Routine, save []models.RoutineSlot, deleteIDs []uuid.UUID) error {
	return r.db.Transaction(func(tx *gorm.DB) error {
		if err := tx.Omit(clause.Associations).Save(routine).Error; err != nil {
			return err
		}
		if len(deleteIDs) > 0 {
			if err := tx.Delete(&models.RoutineSlot{}, "routine_id = ? AND id IN ?", routine.ID, deleteIDs).Error; err != nil {
				return err
			}
		}
		for i := range save {
			if err := tx.Save(&save[i]).Error; err != nil {
				return err
			}
		}
		return nil
	})
}

// SaveState atomically updates a routine and one of its pauses (either may be
// the only change). deletePause removes the pause instead of saving it.
func (r *routineRepository) SaveState(routine *models.Routine, pause *models.RoutinePause, deletePause bool) error {
	return r.db.Transaction(func(tx *gorm.DB) error {
		if err := tx.Omit(clause.Associations).Save(routine).Error; err != nil {
			return err
		}
		if pause == nil {
			return nil
		}
		if deletePause {
			return tx.Delete(&models.RoutinePause{}, "id = ?", pause.ID).Error
		}
		return tx.Save(pause).Error
	})
}

// Delete permanently removes a routine and, by cascade, its history
func (r *routineRepository) Delete(id uuid.UUID) error {
	return r.db.Delete(&models.Routine{}, "id = ?", id).Error
}

// GetLogs returns the account's answers between two routine days (inclusive)
func (r *routineRepository) GetLogs(accountID uuid.UUID, from, to string) ([]models.RoutineLog, error) {
	var logs []models.RoutineLog
	err := r.db.Where("account_id = ? AND day >= ? AND day <= ?", accountID, from, to).Find(&logs).Error
	return logs, err
}

// GetExcusedLogs returns the account's exceptions between two routine days
func (r *routineRepository) GetExcusedLogs(accountID uuid.UUID, from, to string) ([]models.RoutineLog, error) {
	var logs []models.RoutineLog
	err := r.db.Where("account_id = ? AND day >= ? AND day <= ? AND status = ?",
		accountID, from, to, models.RoutineExcused).Find(&logs).Error
	return logs, err
}

// UpsertLogs stores answers, one per slot and day, all or nothing. The last
// answer wins, which makes replaying a response queued offline harmless.
func (r *routineRepository) UpsertLogs(logs ...*models.RoutineLog) error {
	return r.db.Clauses(clause.OnConflict{
		Columns:   []clause.Column{{Name: "slot_id"}, {Name: "day"}},
		DoUpdates: clause.AssignmentColumns([]string{"status", "snoozed_until", "reason", "responded_at"}),
	}).Create(&logs).Error
}

func (r *routineRepository) DeleteLog(slotID uuid.UUID, day string) error {
	return r.db.Delete(&models.RoutineLog{}, "slot_id = ? AND day = ?", slotID, day).Error
}

// GetGlobalPauses returns the account-wide pauses, past ones included
func (r *routineRepository) GetGlobalPauses(accountID uuid.UUID) ([]models.RoutineGlobalPause, error) {
	var pauses []models.RoutineGlobalPause
	err := r.db.Where("account_id = ?", accountID).Order("start_day ASC").Find(&pauses).Error
	return pauses, err
}

// SaveGlobalPauses atomically writes and removes account-wide pauses
func (r *routineRepository) SaveGlobalPauses(save []models.RoutineGlobalPause, deleteIDs []uuid.UUID) error {
	return r.db.Transaction(func(tx *gorm.DB) error {
		if len(deleteIDs) > 0 {
			if err := tx.Delete(&models.RoutineGlobalPause{}, "id IN ?", deleteIDs).Error; err != nil {
				return err
			}
		}
		for i := range save {
			if err := tx.Omit(clause.Associations).Save(&save[i]).Error; err != nil {
				return err
			}
		}
		return nil
	})
}

// GetNotifiableAccountIDs returns the accounts having both current routines
// and a device able to receive routine pushes
func (r *routineRepository) GetNotifiableAccountIDs(sinceDay string) ([]uuid.UUID, error) {
	var ids []uuid.UUID
	err := r.db.Raw(`
		SELECT DISTINCT r.account_id
		FROM routines r
		JOIN routine_slots s ON s.routine_id = r.id
		WHERE r.archived_at IS NULL
			AND (s.end_day IS NULL OR s.end_day >= ?)
			AND EXISTS (
				SELECT 1 FROM fcm_tokens t
				WHERE t.account_id = r.account_id AND t.routines_enabled
			)
	`, sinceDay).Scan(&ids).Error
	return ids, err
}

// ClaimDelivery records a delivery and reports false if it already existed
func (r *routineRepository) ClaimDelivery(delivery *models.RoutineDelivery) (bool, error) {
	result := r.db.Omit(clause.Associations).Clauses(clause.OnConflict{DoNothing: true}).Create(delivery)
	return result.RowsAffected == 1, result.Error
}

// ReleaseDelivery forgets a delivery that could not be sent
func (r *routineRepository) ReleaseDelivery(slotID uuid.UUID, day string, dueAt time.Time) error {
	return r.db.Delete(&models.RoutineDelivery{}, "slot_id = ? AND day = ? AND due_at = ?", slotID, day, dueAt).Error
}

func (r *routineRepository) HasDelivery(slotID uuid.UUID, day string) (bool, error) {
	var count int64
	err := r.db.Model(&models.RoutineDelivery{}).Where("slot_id = ? AND day = ?", slotID, day).Count(&count).Error
	return count > 0, err
}

func (r *routineRepository) PurgeDeliveries(before time.Time) error {
	return r.db.Delete(&models.RoutineDelivery{}, "created_at < ?", before).Error
}

// GetSettings returns the account's preferences, or the defaults
func (r *routineRepository) GetSettings(accountID uuid.UUID) (models.RoutineSettings, error) {
	var settings models.RoutineSettings
	err := r.db.First(&settings, "account_id = ?", accountID).Error
	if errors.Is(err, gorm.ErrRecordNotFound) {
		return models.DefaultRoutineSettings(accountID), nil
	}
	return settings, err
}

// ensureSettings creates the default row so that single columns can be updated
func (r *routineRepository) ensureSettings(accountID uuid.UUID) error {
	settings := models.DefaultRoutineSettings(accountID)
	return r.db.Omit(clause.Associations).Clauses(clause.OnConflict{DoNothing: true}).Create(&settings).Error
}

// SavePreferences writes what the user chooses, never the bookkeeping columns
func (r *routineRepository) SavePreferences(settings models.RoutineSettings) error {
	if err := r.ensureSettings(settings.AccountID); err != nil {
		return err
	}
	return r.db.Model(&models.RoutineSettings{}).
		Where("account_id = ?", settings.AccountID).
		Updates(map[string]interface{}{
			"summary_enabled":       settings.SummaryEnabled,
			"summary_time":          settings.SummaryTime,
			"summary_when_complete": settings.SummaryWhenComplete,
			"gamification_enabled":  settings.GamificationEnabled,
			"summary_changed_at":    settings.SummaryChangedAt,
		}).Error
}

// ClaimSummary marks the day's recap as sent and reports false if it was
func (r *routineRepository) ClaimSummary(accountID uuid.UUID, day string) (bool, error) {
	if err := r.ensureSettings(accountID); err != nil {
		return false, err
	}
	result := r.db.Model(&models.RoutineSettings{}).
		Where("account_id = ? AND last_summary_day <> ?", accountID, day).
		Update("last_summary_day", day)
	return result.RowsAffected == 1, result.Error
}

// ReleaseSummary lets a recap that couldn't be sent be retried
func (r *routineRepository) ReleaseSummary(accountID uuid.UUID, day string) error {
	return r.db.Model(&models.RoutineSettings{}).
		Where("account_id = ? AND last_summary_day = ?", accountID, day).
		Update("last_summary_day", "").Error
}

// RaiseBestStreak stores a new definitive best streak; it never goes down
func (r *routineRepository) RaiseBestStreak(accountID uuid.UUID, best int) error {
	if err := r.ensureSettings(accountID); err != nil {
		return err
	}
	return r.db.Model(&models.RoutineSettings{}).
		Where("account_id = ? AND best_streak < ?", accountID, best).
		Update("best_streak", best).Error
}
