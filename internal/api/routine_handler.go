package api

import (
	"context"
	"encoding/json"
	"fmt"
	"log"
	"net/http"
	"time"

	"github.com/ericp/chronos-bot-reminder/internal/database/models"
	"github.com/ericp/chronos-bot-reminder/internal/database/repositories"
	"github.com/ericp/chronos-bot-reminder/internal/services"
	"github.com/google/uuid"
)

// maxOccurrenceRangeDays fits a month view including its surrounding weeks
const maxOccurrenceRangeDays = 62

// RoutineHandler handles "Routines" HTTP requests (web and mobile only)
type RoutineHandler struct {
	repo        repositories.RoutineRepository
	accountRepo repositories.AccountRepository
	now         func() time.Time
	push        *services.RoutinePushService // nil: no notifications
}

// SetPushService lets answers withdraw notifications on the user's devices
func (h *RoutineHandler) SetPushService(push *services.RoutinePushService) {
	h.push = push
}

// dismiss withdraws notifications in the background: it must never slow down
// or fail an answer
func (h *RoutineHandler) dismiss(accountID uuid.UUID, keys ...services.RoutineOccurrenceKey) {
	if h.push == nil {
		return
	}
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
		defer cancel()
		if err := h.push.Dismiss(ctx, accountID, keys); err != nil {
			log.Printf("[ROUTINES] - Failed to dismiss notifications for %s: %v", accountID, err)
		}
	}()
}

// NewRoutineHandler creates a new routine handler
func NewRoutineHandler(repo repositories.RoutineRepository, accountRepo repositories.AccountRepository) *RoutineHandler {
	return &RoutineHandler{repo: repo, accountRepo: accountRepo, now: time.Now}
}

type routineRequest struct {
	Name  string                      `json:"name"`
	Icon  string                      `json:"icon"`
	Slots []services.RoutineSlotInput `json:"slots"`
}

// routineResponse exposes a routine with only its current slots: retired slot
// versions are history, not something to edit.
type routineResponse struct {
	models.Routine
	Paused bool `json:"paused"`
}

func toRoutineResponse(routine models.Routine, today string) routineResponse {
	current := []models.RoutineSlot{}
	for _, s := range routine.Slots {
		if s.EndDay == nil {
			current = append(current, s)
		}
	}
	paused := services.IsRoutinePausedOn(routine.Pauses, today)
	routine.Slots = current
	return routineResponse{Routine: routine, Paused: paused}
}

// accountClock returns the account's timezone and current routine day
func (h *RoutineHandler) accountClock(accountID uuid.UUID) (*time.Location, string, error) {
	account, err := h.accountRepo.GetWithTimezone(accountID)
	if err != nil {
		return nil, "", err
	}
	if account == nil {
		return nil, "", fmt.Errorf("account %s not found", accountID)
	}
	loc := time.UTC
	if account.Timezone != nil {
		if loc, err = time.LoadLocation(account.Timezone.IANALocation); err != nil {
			return nil, "", err
		}
	}
	return loc, services.RoutineDay(h.now(), loc), nil
}

// owned fetches the routine in the path and checks it belongs to the account.
// It writes the error response itself and returns nil on failure.
func (h *RoutineHandler) owned(w http.ResponseWriter, r *http.Request) *models.Routine {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	id, err := uuid.Parse(r.PathValue("id"))
	if err != nil {
		WriteError(w, http.StatusBadRequest, "Invalid routine ID")
		return nil
	}
	routine, err := h.repo.GetByID(id)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch routine")
		return nil
	}
	if routine == nil || routine.AccountID != accountID {
		WriteError(w, http.StatusNotFound, "Routine not found")
		return nil
	}
	return routine
}

// respondRoutine reloads a routine and writes it
func (h *RoutineHandler) respondRoutine(w http.ResponseWriter, status int, id uuid.UUID, today string) {
	routine, err := h.repo.GetByID(id)
	if err != nil || routine == nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch routine")
		return
	}
	WriteJSON(w, status, toRoutineResponse(*routine, today))
}

// checkLimit writes an error and returns false when the account is full
func (h *RoutineHandler) checkLimit(w http.ResponseWriter, accountID uuid.UUID) bool {
	count, err := h.repo.CountActiveByAccountID(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to check routine count")
		return false
	}
	if count >= services.MaxRoutinesPerAccount {
		WriteError(w, http.StatusBadRequest, fmt.Sprintf("You have reached the maximum of %d routines", services.MaxRoutinesPerAccount))
		return false
	}
	return true
}

func decodeRoutineRequest(w http.ResponseWriter, r *http.Request) (*routineRequest, bool) {
	var req routineRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteError(w, http.StatusBadRequest, "Invalid request body")
		return nil, false
	}
	var err error
	if req.Name, req.Icon, err = services.NormalizeRoutineName(req.Name, req.Icon); err != nil {
		WriteError(w, http.StatusBadRequest, err.Error())
		return nil, false
	}
	if req.Slots, err = services.NormalizeRoutineSlots(req.Slots); err != nil {
		WriteError(w, http.StatusBadRequest, err.Error())
		return nil, false
	}
	return &req, true
}

// List returns the account's routines; ?archived=true returns the archived ones
func (h *RoutineHandler) List(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	_, today, err := h.accountClock(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}
	routines, err := h.repo.GetByAccountID(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch routines")
		return
	}

	archived := r.URL.Query().Get("archived") == "true"
	result := []routineResponse{}
	for _, routine := range routines {
		if (routine.ArchivedAt != nil) == archived {
			result = append(result, toRoutineResponse(routine, today))
		}
	}
	WriteJSON(w, http.StatusOK, map[string]interface{}{"routines": result})
}

// Get returns a single routine
func (h *RoutineHandler) Get(w http.ResponseWriter, r *http.Request) {
	routine := h.owned(w, r)
	if routine == nil {
		return
	}
	_, today, err := h.accountClock(routine.AccountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}
	WriteJSON(w, http.StatusOK, toRoutineResponse(*routine, today))
}

// Create adds a routine; its schedule starts on the current routine day
func (h *RoutineHandler) Create(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	req, ok := decodeRoutineRequest(w, r)
	if !ok || !h.checkLimit(w, accountID) {
		return
	}
	loc, today, err := h.accountClock(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}

	routine := &models.Routine{ID: uuid.New(), AccountID: accountID, Name: req.Name, Icon: req.Icon}
	isLate := services.LateStartCheck(today, h.now(), loc)
	for _, in := range req.Slots {
		if in.ID != nil {
			WriteError(w, http.StatusBadRequest, "New routines cannot reference existing slots")
			return
		}
		slot := services.NewRoutineSlot(routine.ID, in, today)
		slot.FirstDayOptional = isLate(slot)
		routine.Slots = append(routine.Slots, slot)
	}
	if err := h.repo.Create(routine); err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to create routine")
		return
	}
	h.respondRoutine(w, http.StatusCreated, routine.ID, today)
}

// Update replaces a routine's name, icon and slots without rewriting history
func (h *RoutineHandler) Update(w http.ResponseWriter, r *http.Request) {
	routine := h.owned(w, r)
	if routine == nil {
		return
	}
	req, ok := decodeRoutineRequest(w, r)
	if !ok {
		return
	}
	loc, today, err := h.accountClock(routine.AccountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}
	logs, err := h.repo.GetLogs(routine.AccountID, today, today)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch history")
		return
	}
	answeredToday := map[uuid.UUID]bool{}
	for _, l := range logs {
		answeredToday[l.SlotID] = true
	}

	current := toRoutineResponse(*routine, today).Slots
	changes, err := services.PlanSlotChanges(routine.ID, current, req.Slots, today, answeredToday,
		services.LateStartCheck(today, h.now(), loc))
	if err != nil {
		WriteError(w, http.StatusBadRequest, err.Error())
		return
	}

	routine.Name, routine.Icon = req.Name, req.Icon
	if err := h.repo.SaveWithSlots(routine, changes.Save, changes.Delete); err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to update routine")
		return
	}
	h.respondRoutine(w, http.StatusOK, routine.ID, today)
}

// pauseChange returns the pause to write so that the routine is (or stops
// being) paused from today, or nil when nothing needs to change.
func pauseChange(routine *models.Routine, today string, paused bool) (pause *models.RoutinePause, remove bool) {
	var open *models.RoutinePause
	for i := range routine.Pauses {
		if end := routine.Pauses[i].EndDay; end == nil || *end > today {
			open = &routine.Pauses[i]
		}
	}
	switch {
	case paused && open == nil:
		return &models.RoutinePause{ID: uuid.New(), RoutineID: routine.ID, StartDay: today}, false
	case !paused && open != nil:
		if open.StartDay >= today {
			return open, true
		}
		open.EndDay = &today
		return open, false
	}
	return nil, false
}

// setState handles pause, resume, archive and unarchive. Archiving is a pause
// that also hides the routine, so the time spent archived never counts.
func (h *RoutineHandler) setState(w http.ResponseWriter, r *http.Request, paused bool, archive *bool) {
	routine := h.owned(w, r)
	if routine == nil {
		return
	}
	_, today, err := h.accountClock(routine.AccountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}

	switch {
	case archive == nil && routine.ArchivedAt != nil:
		WriteError(w, http.StatusBadRequest, "This routine is archived")
		return
	case archive != nil && *archive:
		if routine.ArchivedAt == nil {
			now := h.now()
			routine.ArchivedAt = &now
		}
	case archive != nil:
		if routine.ArchivedAt == nil {
			WriteError(w, http.StatusBadRequest, "This routine is not archived")
			return
		}
		if !h.checkLimit(w, routine.AccountID) {
			return
		}
		routine.ArchivedAt = nil
	}

	pause, remove := pauseChange(routine, today, paused)
	if err := h.repo.SaveState(routine, pause, remove); err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to update routine")
		return
	}
	h.respondRoutine(w, http.StatusOK, routine.ID, today)
}

func (h *RoutineHandler) Pause(w http.ResponseWriter, r *http.Request) {
	h.setState(w, r, true, nil)
}

func (h *RoutineHandler) Resume(w http.ResponseWriter, r *http.Request) {
	h.setState(w, r, false, nil)
}

func (h *RoutineHandler) Archive(w http.ResponseWriter, r *http.Request) {
	archive := true
	h.setState(w, r, true, &archive)
}

func (h *RoutineHandler) Unarchive(w http.ResponseWriter, r *http.Request) {
	archive := false
	h.setState(w, r, false, &archive)
}

// Delete permanently removes a routine and its history
func (h *RoutineHandler) Delete(w http.ResponseWriter, r *http.Request) {
	routine := h.owned(w, r)
	if routine == nil {
		return
	}
	if err := h.repo.Delete(routine.ID); err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to delete routine")
		return
	}
	WriteJSON(w, http.StatusOK, map[string]string{"message": "Routine deleted successfully"})
}

// Occurrences returns the occurrences between ?from and ?to (default: today),
// the open catch-ups and the "later" options currently available.
func (h *RoutineHandler) Occurrences(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	loc, today, err := h.accountClock(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}

	from, to := r.URL.Query().Get("from"), r.URL.Query().Get("to")
	if from == "" {
		from = today
	}
	if to == "" {
		to = from
	}
	fromDate, errFrom := services.ParseRoutineDay(from)
	toDate, errTo := services.ParseRoutineDay(to)
	if errFrom != nil || errTo != nil {
		WriteError(w, http.StatusBadRequest, "from and to must use the YYYY-MM-DD format")
		return
	}
	if toDate.Before(fromDate) || toDate.Sub(fromDate) >= maxOccurrenceRangeDays*24*time.Hour {
		WriteError(w, http.StatusBadRequest, fmt.Sprintf("The range must cover 1 to %d days", maxOccurrenceRangeDays))
		return
	}

	routines, globalPauses, err := h.schedule(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch routines")
		return
	}
	logs, err := h.repo.GetLogs(accountID, from, to)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch history")
		return
	}
	recentLogs, err := h.repo.GetLogs(accountID, services.AddRoutineDays(today, -7), today)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch history")
		return
	}

	excused, err := h.excusedDaysAround(accountID, today)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch history")
		return
	}

	globalPause := services.GlobalPauseOn(globalPauses, today)
	catchUps := []services.RoutineOccurrence{}
	if !globalPause.Paused {
		// Nothing is chased while everything is on hold
		catchUps = services.OpenCatchUps(routines, recentLogs, today)
	}

	pushReady := false
	if h.push != nil {
		if pushReady, err = h.push.HasDevice(accountID); err != nil {
			WriteError(w, http.StatusInternalServerError, "Failed to check devices")
			return
		}
	}

	WriteJSON(w, http.StatusOK, map[string]interface{}{
		"push_ready":     pushReady,
		"global_pause":   globalPause,
		"exceptions":     exceptionQuota(excused, today),
		"today":          today,
		"occurrences":    services.BuildOccurrences(routines, logs, from, to, today),
		"catch_ups":      catchUps,
		"snooze_choices": services.SnoozeChoices(h.now(), loc),
	})
}

type occurrenceRef struct {
	SlotID uuid.UUID `json:"slot_id"`
	Day    string    `json:"day"`
}

// findOccurrence loads an occurrence the account may still answer. It writes
// the error response itself and returns nil on failure.
func (h *RoutineHandler) findOccurrence(w http.ResponseWriter, accountID uuid.UUID, ref occurrenceRef, today string) *services.RoutineOccurrence {
	if _, err := services.ParseRoutineDay(ref.Day); err != nil {
		WriteError(w, http.StatusBadRequest, "day must use the YYYY-MM-DD format")
		return nil
	}
	if !services.IsRoutineDayEditable(ref.Day, today) {
		WriteError(w, http.StatusBadRequest, "Only today and the last 7 days can be edited")
		return nil
	}
	routines, _, err := h.schedule(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch routines")
		return nil
	}
	logs, err := h.repo.GetLogs(accountID, ref.Day, ref.Day)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch history")
		return nil
	}
	// Searching only the account's own routines doubles as the ownership check
	for _, o := range services.BuildOccurrences(routines, logs, ref.Day, ref.Day, today) {
		if o.SlotID == ref.SlotID {
			return &o
		}
	}
	WriteError(w, http.StatusNotFound, "Occurrence not found")
	return nil
}

// SetOccurrence answers an occurrence: done, skipped, or pending to undo
func (h *RoutineHandler) SetOccurrence(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	var req struct {
		occurrenceRef
		Status models.RoutineStatus `json:"status"`
		// When the user answered, for answers synced after being queued offline
		AnsweredAt *time.Time `json:"answered_at"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteError(w, http.StatusBadRequest, "Invalid request body")
		return
	}
	if req.Status != models.RoutineDone && req.Status != models.RoutineSkipped && req.Status != models.RoutinePending {
		WriteError(w, http.StatusBadRequest, "Status must be 'done', 'skipped' or 'pending'")
		return
	}
	_, today, err := h.accountClock(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}
	occurrence := h.findOccurrence(w, accountID, req.occurrenceRef, today)
	if occurrence == nil {
		return
	}

	answeredAt := h.now()
	if req.AnsweredAt != nil && req.AnsweredAt.Before(answeredAt) {
		answeredAt = *req.AnsweredAt
		logs, err := h.repo.GetLogs(accountID, req.Day, req.Day)
		if err != nil {
			WriteError(w, http.StatusInternalServerError, "Failed to fetch history")
			return
		}
		for _, l := range logs {
			if l.SlotID == req.SlotID && l.RespondedAt.After(answeredAt) {
				// Something newer was said since: keep it
				WriteJSON(w, http.StatusOK, map[string]interface{}{"slot_id": req.SlotID, "day": req.Day, "status": l.Status})
				return
			}
		}
	}

	if req.Status == models.RoutinePending {
		err = h.repo.DeleteLog(req.SlotID, req.Day)
	} else {
		err = h.repo.UpsertLogs(&models.RoutineLog{
			AccountID:   accountID,
			RoutineID:   occurrence.RoutineID,
			SlotID:      req.SlotID,
			Day:         req.Day,
			Status:      req.Status,
			RespondedAt: answeredAt,
		})
	}
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to save answer")
		return
	}
	if req.Status != models.RoutinePending {
		h.dismiss(accountID, services.RoutineOccurrenceKey{SlotID: req.SlotID, Day: req.Day})
	}
	WriteJSON(w, http.StatusOK, map[string]interface{}{"slot_id": req.SlotID, "day": req.Day, "status": req.Status})
}

// SnoozeOccurrence is the "later" answer, for today or an open catch-up
func (h *RoutineHandler) SnoozeOccurrence(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	var req struct {
		occurrenceRef
		Option string `json:"option"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteError(w, http.StatusBadRequest, "Invalid request body")
		return
	}
	loc, today, err := h.accountClock(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}
	occurrence := h.findOccurrence(w, accountID, req.occurrenceRef, today)
	if occurrence == nil {
		return
	}
	if req.Day != today && !occurrence.CatchUp {
		WriteError(w, http.StatusBadRequest, "This occurrence can no longer be postponed")
		return
	}
	if occurrence.Status != models.RoutinePending && occurrence.Status != models.RoutineSnoozed {
		WriteError(w, http.StatusBadRequest, "This occurrence is already answered")
		return
	}

	for _, choice := range services.SnoozeChoices(h.now(), loc) {
		if choice.Option != req.Option {
			continue
		}
		until := choice.Until
		err := h.repo.UpsertLogs(&models.RoutineLog{
			AccountID:    accountID,
			RoutineID:    occurrence.RoutineID,
			SlotID:       req.SlotID,
			Day:          req.Day,
			Status:       models.RoutineSnoozed,
			SnoozedUntil: &until,
			RespondedAt:  h.now(),
		})
		if err != nil {
			WriteError(w, http.StatusInternalServerError, "Failed to postpone")
			return
		}
		h.dismiss(accountID, services.RoutineOccurrenceKey{SlotID: req.SlotID, Day: req.Day})
		WriteJSON(w, http.StatusOK, map[string]interface{}{
			"slot_id": req.SlotID, "day": req.Day, "status": models.RoutineSnoozed, "snoozed_until": until,
		})
		return
	}
	WriteError(w, http.StatusBadRequest, "This delay is not available right now")
}

// excusedDaysAround returns the excused days of every quota window that can
// include the day
func (h *RoutineHandler) excusedDaysAround(accountID uuid.UUID, day string) (map[string]bool, error) {
	span := services.RoutineExceptionWindowDays - 1
	logs, err := h.repo.GetExcusedLogs(accountID,
		services.AddRoutineDays(day, -span), services.AddRoutineDays(day, span))
	if err != nil {
		return nil, err
	}
	return services.ExcusedDays(logs), nil
}

func exceptionQuota(excused map[string]bool, today string) map[string]interface{} {
	used := services.CountExceptionDays(excused, today)
	return map[string]interface{}{
		"limit":       services.MaxRoutineExceptionDays,
		"window_days": services.RoutineExceptionWindowDays,
		"used":        used,
		"remaining":   max(services.MaxRoutineExceptionDays-used, 0),
		// today is free to use again when it already holds an exception
		"today_excused": excused[today],
	}
}

// ExcuseOccurrences is the "exceptional skip": it validates occurrences of one
// day without them being done. It has its own endpoint, a mandatory reason and
// a quota, and is deliberately not an answer a notification can send. Undo it
// by answering the occurrence normally.
func (h *RoutineHandler) ExcuseOccurrences(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	var req struct {
		Day     string      `json:"day"`
		SlotIDs []uuid.UUID `json:"slot_ids"`
		Reason  string      `json:"reason"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteError(w, http.StatusBadRequest, "Invalid request body")
		return
	}
	reason, err := services.NormalizeExceptionReason(req.Reason)
	if err != nil {
		WriteError(w, http.StatusBadRequest, err.Error())
		return
	}
	if len(req.SlotIDs) == 0 {
		WriteError(w, http.StatusBadRequest, "No occurrences provided")
		return
	}
	_, today, err := h.accountClock(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}

	logs := make([]*models.RoutineLog, 0, len(req.SlotIDs))
	seen := map[uuid.UUID]bool{}
	for _, slotID := range req.SlotIDs {
		if seen[slotID] {
			continue
		}
		seen[slotID] = true
		occurrence := h.findOccurrence(w, accountID, occurrenceRef{SlotID: slotID, Day: req.Day}, today)
		if occurrence == nil {
			return
		}
		if occurrence.Status == models.RoutineDone {
			WriteError(w, http.StatusBadRequest, "A completed occurrence doesn't need an exception")
			return
		}
		logs = append(logs, &models.RoutineLog{
			AccountID:   accountID,
			RoutineID:   occurrence.RoutineID,
			SlotID:      slotID,
			Day:         req.Day,
			Status:      models.RoutineExcused,
			Reason:      reason,
			RespondedAt: h.now(),
		})
	}

	excused, err := h.excusedDaysAround(accountID, req.Day)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch history")
		return
	}
	if !services.CanExcuseDay(excused, req.Day) {
		WriteError(w, http.StatusBadRequest, fmt.Sprintf(
			"You can only use exceptions on %d days per %d days",
			services.MaxRoutineExceptionDays, services.RoutineExceptionWindowDays))
		return
	}
	if err := h.repo.UpsertLogs(logs...); err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to save the exception")
		return
	}
	keys := make([]services.RoutineOccurrenceKey, 0, len(logs))
	for _, l := range logs {
		keys = append(keys, services.RoutineOccurrenceKey{SlotID: l.SlotID, Day: l.Day})
	}
	h.dismiss(accountID, keys...)
	WriteJSON(w, http.StatusOK, map[string]interface{}{"day": req.Day, "status": models.RoutineExcused, "count": len(logs)})
}

// schedule loads the routines as they must be scheduled, account-wide pauses
// included, along with those pauses
func (h *RoutineHandler) schedule(accountID uuid.UUID) ([]models.Routine, []models.RoutineGlobalPause, error) {
	routines, err := h.repo.GetByAccountID(accountID)
	if err != nil {
		return nil, nil, err
	}
	pauses, err := h.repo.GetGlobalPauses(accountID)
	if err != nil {
		return nil, nil, err
	}
	return services.WithGlobalPauses(routines, pauses), pauses, nil
}

// globalPauseContext loads what the global pause endpoints need. It writes the
// error response itself.
func (h *RoutineHandler) globalPauseContext(w http.ResponseWriter, accountID uuid.UUID) ([]models.RoutineGlobalPause, string, bool) {
	_, today, err := h.accountClock(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return nil, "", false
	}
	pauses, err := h.repo.GetGlobalPauses(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch the pause")
		return nil, "", false
	}
	return pauses, today, true
}

func (h *RoutineHandler) respondGlobalPause(w http.ResponseWriter, accountID uuid.UUID) {
	pauses, today, ok := h.globalPauseContext(w, accountID)
	if ok {
		WriteJSON(w, http.StatusOK, services.GlobalPauseOn(pauses, today))
	}
}

// GetGlobalPause tells whether all routines are on hold
func (h *RoutineHandler) GetGlobalPause(w http.ResponseWriter, r *http.Request) {
	h.respondGlobalPause(w, r.Context().Value(AccountIDKey).(uuid.UUID))
}

// SetGlobalPause puts all routines on hold, or changes the resume date while
// they are. A null or missing resume_day means no end.
func (h *RoutineHandler) SetGlobalPause(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	var req struct {
		ResumeDay *string `json:"resume_day"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteError(w, http.StatusBadRequest, "Invalid request body")
		return
	}
	pauses, today, ok := h.globalPauseContext(w, accountID)
	if !ok {
		return
	}
	if err := services.ValidateResumeDay(req.ResumeDay, today); err != nil {
		WriteError(w, http.StatusBadRequest, err.Error())
		return
	}
	if err := h.repo.SaveGlobalPauses(services.PlanGlobalPause(pauses, accountID, today, req.ResumeDay), nil); err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to pause routines")
		return
	}
	h.respondGlobalPause(w, accountID)
}

// ResumeGlobalPause resumes all routines now. Routines paused one by one stay
// paused.
func (h *RoutineHandler) ResumeGlobalPause(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	pauses, today, ok := h.globalPauseContext(w, accountID)
	if !ok {
		return
	}
	save, remove := services.PlanGlobalResume(pauses, today)
	if err := h.repo.SaveGlobalPauses(save, remove); err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to resume routines")
		return
	}
	h.respondGlobalPause(w, accountID)
}

// GetSettings returns the routine preferences
func (h *RoutineHandler) GetSettings(w http.ResponseWriter, r *http.Request) {
	settings, err := h.repo.GetSettings(r.Context().Value(AccountIDKey).(uuid.UUID))
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch settings")
		return
	}
	WriteJSON(w, http.StatusOK, settings)
}

// UpdateSettings changes the daily recap and gamification preferences. Fields
// left out keep their value.
func (h *RoutineHandler) UpdateSettings(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	var req struct {
		SummaryEnabled      *bool   `json:"summary_enabled"`
		SummaryTime         *string `json:"summary_time"`
		SummaryWhenComplete *bool   `json:"summary_when_complete"`
		GamificationEnabled *bool   `json:"gamification_enabled"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		WriteError(w, http.StatusBadRequest, "Invalid request body")
		return
	}
	settings, err := h.repo.GetSettings(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch settings")
		return
	}

	before := settings
	if req.SummaryTime != nil {
		if _, err := time.Parse("15:04", *req.SummaryTime); err != nil || len(*req.SummaryTime) != 5 {
			WriteError(w, http.StatusBadRequest, "Time must use the HH:MM format")
			return
		}
		settings.SummaryTime = *req.SummaryTime
	}
	if req.SummaryEnabled != nil {
		settings.SummaryEnabled = *req.SummaryEnabled
	}
	if req.SummaryWhenComplete != nil {
		settings.SummaryWhenComplete = *req.SummaryWhenComplete
	}
	if req.GamificationEnabled != nil {
		settings.GamificationEnabled = *req.GamificationEnabled
	}
	if settings.SummaryTime != before.SummaryTime || settings.SummaryEnabled != before.SummaryEnabled {
		now := h.now()
		settings.SummaryChangedAt = &now
	}

	if err := h.repo.SavePreferences(settings); err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to save settings")
		return
	}
	WriteJSON(w, http.StatusOK, settings)
}

// Progress returns the streak, badges and rings, or only "enabled": false
func (h *RoutineHandler) Progress(w http.ResponseWriter, r *http.Request) {
	accountID := r.Context().Value(AccountIDKey).(uuid.UUID)
	settings, err := h.repo.GetSettings(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch settings")
		return
	}
	if !settings.GamificationEnabled {
		WriteJSON(w, http.StatusOK, map[string]bool{"enabled": false})
		return
	}
	_, today, err := h.accountClock(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to load account")
		return
	}
	routines, _, err := h.schedule(accountID)
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch routines")
		return
	}
	logs, err := h.repo.GetLogs(accountID,
		services.RoutineHistoryStart(routines, today),
		services.AddRoutineDays(services.RoutineWeekStart(today), 6))
	if err != nil {
		WriteError(w, http.StatusInternalServerError, "Failed to fetch history")
		return
	}

	progress, definitive := services.ComputeRoutineProgress(routines, logs, today, settings.BestStreak)
	if definitive > settings.BestStreak {
		if err := h.repo.RaiseBestStreak(accountID, definitive); err != nil {
			WriteError(w, http.StatusInternalServerError, "Failed to save progress")
			return
		}
	}
	WriteJSON(w, http.StatusOK, struct {
		Enabled bool `json:"enabled"`
		services.RoutineProgress
	}{true, progress})
}
