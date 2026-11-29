package services

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"sort"
	"strconv"
	"strings"
	"time"

	"github.com/ericp/chronos-bot-reminder/internal/database/models"
	"github.com/ericp/chronos-bot-reminder/internal/database/repositories"
	"github.com/google/uuid"
)

const (
	// RoutinePushGrace is how late a notification may still be sent, e.g.
	// after a restart. Anything older is stale and dropped.
	RoutinePushGrace = 30 * time.Minute

	// FCM limits a data message to 4 KB
	routinePushMaxItems     = 15
	routinePushMaxNameRunes = 60

	routinePushType        = "routine"
	routinePushDismissType = "routine_dismiss"
	routinePushSummaryType = "routine_summary"
	routineDismissTTL      = 12 * time.Hour
)

// ---- What is due ----

// RoutinePushItem is one occurrence announced by a notification
type RoutinePushItem struct {
	SlotID uuid.UUID `json:"slot_id"`
	Day    string    `json:"day"`
	Name   string    `json:"name"`
	Icon   string    `json:"icon"`
	// When this item became due: its slot time, or the end of its snooze
	DueAt time.Time `json:"-"`
}

// RoutinePushGroup is what one notification announces
type RoutinePushGroup struct {
	DueAt time.Time // truncated to the minute
	Items []RoutinePushItem
}

// DueRoutinePushes returns the notifications to send at now: slots whose time
// has come today and are still unanswered, and "later" answers that ran out.
// Occurrences due at the same minute share a notification. Routines must come
// with the account-wide pauses applied, and logs must cover the last 8 days.
func DueRoutinePushes(routines []models.Routine, logs []models.RoutineLog, loc *time.Location, now time.Time) []RoutinePushGroup {
	today := RoutineDay(now, loc)
	isDue := func(at time.Time) bool {
		return !at.After(now) && now.Sub(at) < RoutinePushGrace
	}

	active := []models.Routine{}
	changedAt := map[uuid.UUID]time.Time{}
	for _, r := range routines {
		if r.ArchivedAt != nil || IsRoutinePausedOn(r.Pauses, today) {
			continue
		}
		active = append(active, r)
		for _, s := range r.Slots {
			changedAt[s.ID] = s.UpdatedAt
		}
	}

	items := []RoutinePushItem{}
	add := func(o RoutineOccurrence, at time.Time) {
		items = append(items, newRoutinePushItem(o, at))
	}

	for _, o := range BuildOccurrences(active, logs, today, today, today) {
		if !o.Notify || o.Time == nil || o.Status != models.RoutinePending {
			continue
		}
		at, err := SlotInstant(o.Day, *o.Time, loc)
		// A slot created or edited after its time must not fire right away
		if err != nil || !isDue(at) || at.Before(changedAt[o.SlotID]) {
			continue
		}
		add(o, at)
	}

	// "Later" answers, which may belong to a day being caught up
	for _, l := range logs {
		if l.Status != models.RoutineSnoozed || l.SnoozedUntil == nil || !isDue(*l.SnoozedUntil) {
			continue
		}
		for _, o := range BuildOccurrences(active, logs, l.Day, l.Day, today) {
			if o.SlotID == l.SlotID {
				add(o, *l.SnoozedUntil)
			}
		}
	}

	sort.SliceStable(items, func(i, j int) bool { return items[i].DueAt.Before(items[j].DueAt) })
	return groupRoutinePushes(items)
}

func newRoutinePushItem(o RoutineOccurrence, at time.Time) RoutinePushItem {
	name := []rune(o.Name)
	if len(name) > routinePushMaxNameRunes {
		name = append(name[:routinePushMaxNameRunes-1], '…')
	}
	return RoutinePushItem{SlotID: o.SlotID, Day: o.Day, Name: string(name), Icon: o.Icon, DueAt: at}
}

func groupRoutinePushes(items []RoutinePushItem) []RoutinePushGroup {
	groups := []RoutinePushGroup{}
	for _, item := range items {
		minute := item.DueAt.Truncate(time.Minute)
		last := len(groups) - 1
		if last < 0 || !groups[last].DueAt.Equal(minute) || len(groups[last].Items) >= routinePushMaxItems {
			groups = append(groups, RoutinePushGroup{DueAt: minute})
			last++
		}
		groups[last].Items = append(groups[last].Items, item)
	}
	return groups
}

// RoutinePushData is the data payload of a notification. It carries the limits
// of the "later" choices so the phone can offer them even offline.
func RoutinePushData(group RoutinePushGroup, loc *time.Location, now time.Time) (map[string]string, time.Time, error) {
	items, err := json.Marshal(group.Items)
	if err != nil {
		return nil, time.Time{}, err
	}
	today := RoutineDay(now, loc)
	dayEnd, err := SlotInstant(AddRoutineDays(today, 1), fmt.Sprintf("%02d:00", RoutineDayStartHour), loc)
	if err != nil {
		return nil, time.Time{}, err
	}
	tonightCutoff, err := SlotInstant(today, fmt.Sprintf("%02d:00", routineTonightCutoffHour), loc)
	if err != nil {
		return nil, time.Time{}, err
	}
	return map[string]string{
		"type":           routinePushType,
		"due_at":         strconv.FormatInt(group.DueAt.UnixMilli(), 10),
		"items":          string(items),
		"tonight_before": strconv.FormatInt(tonightCutoff.UnixMilli(), 10),
		"day_end":        strconv.FormatInt(dayEnd.UnixMilli(), 10),
	}, dayEnd, nil
}

// RoutineSummaryData is the data payload of the daily recap
func RoutineSummaryData(summary RoutineSummary, loc *time.Location, now time.Time) (map[string]string, time.Time, error) {
	remaining := summary.Remaining
	if remaining == nil {
		remaining = []RoutinePushItem{}
	}
	data, dayEnd, err := RoutinePushData(RoutinePushGroup{DueAt: summary.DueAt, Items: remaining}, loc, now)
	if err != nil {
		return nil, time.Time{}, err
	}
	data["type"] = routinePushSummaryType
	data["total"] = strconv.Itoa(summary.Count.Total)
	data["validated"] = strconv.Itoa(summary.Count.Validated)
	data["more"] = strconv.Itoa(summary.More)
	return data, dayEnd, nil
}

// ---- Delivery ----

// RoutineOccurrenceKey identifies an occurrence on the devices
type RoutineOccurrenceKey struct {
	SlotID uuid.UUID
	Day    string
}

// RoutineSender sends a data-only push to one device
type RoutineSender interface {
	IsEnabled() bool
	SendData(ctx context.Context, token string, data map[string]string, ttl time.Duration) error
}

// RoutinePushService sends routine notifications and withdraws them
type RoutinePushService struct {
	routines repositories.RoutineRepository
	accounts repositories.AccountRepository
	tokens   repositories.FcmTokenRepository
	sender   RoutineSender
}

func NewRoutinePushService(
	routines repositories.RoutineRepository,
	accounts repositories.AccountRepository,
	tokens repositories.FcmTokenRepository,
	sender RoutineSender,
) *RoutinePushService {
	return &RoutinePushService{routines: routines, accounts: accounts, tokens: tokens, sender: sender}
}

// devices returns the account's devices that understand routine pushes and
// allow them. Older app versions never report in, so they are left alone.
func (s *RoutinePushService) devices(accountID uuid.UUID) ([]models.FcmToken, error) {
	all, err := s.tokens.GetByAccountID(accountID)
	if err != nil {
		return nil, err
	}
	capable := []models.FcmToken{}
	for _, t := range all {
		if t.RoutinesEnabled {
			capable = append(capable, t)
		}
	}
	return capable, nil
}

// HasDevice reports whether routine notifications can reach the account
func (s *RoutinePushService) HasDevice(accountID uuid.UUID) (bool, error) {
	devices, err := s.devices(accountID)
	return len(devices) > 0, err
}

// send pushes to every device, dropping dead tokens, and returns how many
// devices it reached
func (s *RoutinePushService) send(ctx context.Context, devices []models.FcmToken, data map[string]string, ttl time.Duration) (int, error) {
	reached := 0
	var failures []error
	for _, device := range devices {
		err := s.sender.SendData(ctx, device.Token, data, ttl)
		switch {
		case err == nil:
			reached++
		case errors.Is(err, ErrTokenUnregistered):
			if delErr := s.tokens.DeleteByToken(device.Token); delErr != nil {
				log.Printf("[ROUTINES] - Failed to delete unregistered token: %v", delErr)
			}
		default:
			failures = append(failures, err)
		}
	}
	return reached, errors.Join(failures...)
}

// Tick sends everything due at now
func (s *RoutinePushService) Tick(ctx context.Context, now time.Time) {
	if !s.sender.IsEnabled() {
		return
	}
	// Slots retired within the catch-up window may still have a pending "later"
	since := now.UTC().AddDate(0, 0, -10).Format(routineDayLayout)
	accountIDs, err := s.routines.GetNotifiableAccountIDs(since)
	if err != nil {
		log.Printf("[ROUTINES] - Error listing accounts to notify: %v", err)
		return
	}
	for _, accountID := range accountIDs {
		if err := s.notifyAccount(ctx, accountID, now); err != nil {
			log.Printf("[ROUTINES] - Error notifying account %s: %v", accountID, err)
		}
	}
}

func (s *RoutinePushService) notifyAccount(ctx context.Context, accountID uuid.UUID, now time.Time) error {
	account, err := s.accounts.GetWithTimezone(accountID)
	if err != nil || account == nil {
		return err
	}
	loc := time.UTC
	if account.Timezone != nil {
		if loc, err = time.LoadLocation(account.Timezone.IANALocation); err != nil {
			return err
		}
	}
	routines, err := s.routines.GetByAccountID(accountID)
	if err != nil {
		return err
	}
	pauses, err := s.routines.GetGlobalPauses(accountID)
	if err != nil {
		return err
	}
	today := RoutineDay(now, loc)
	logs, err := s.routines.GetLogs(accountID, AddRoutineDays(today, -(routineCorrectionDays+1)), today)
	if err != nil {
		return err
	}
	routines = WithGlobalPauses(routines, pauses)
	settings, err := s.routines.GetSettings(accountID)
	if err != nil {
		return err
	}
	groups := DueRoutinePushes(routines, logs, loc, now)
	summary := DueRoutineSummary(routines, logs, settings, loc, now)
	if len(groups) == 0 && summary == nil {
		return nil
	}
	devices, err := s.devices(accountID)
	if err != nil || len(devices) == 0 {
		return err
	}

	for _, group := range groups {
		// Claim each item first, so that a restart can't send it twice
		claimed := []RoutinePushItem{}
		for _, item := range group.Items {
			ok, err := s.routines.ClaimDelivery(&models.RoutineDelivery{
				AccountID: accountID, SlotID: item.SlotID, Day: item.Day, DueAt: item.DueAt,
			})
			if err != nil {
				return err
			}
			if ok {
				claimed = append(claimed, item)
			}
		}
		if len(claimed) == 0 {
			continue
		}

		data, dayEnd, err := RoutinePushData(RoutinePushGroup{DueAt: group.DueAt, Items: claimed}, loc, now)
		if err != nil {
			return err
		}
		// A phone that was off must not get it once it no longer makes sense
		ttl := min(time.Hour, dayEnd.Sub(now))
		reached, sendErr := s.send(ctx, devices, data, ttl)
		if reached == 0 && sendErr != nil {
			// Nothing went out: let a later tick retry within the grace period
			for _, item := range claimed {
				if err := s.routines.ReleaseDelivery(item.SlotID, item.Day, item.DueAt); err != nil {
					return err
				}
			}
		}
		if sendErr != nil {
			log.Printf("[ROUTINES] - Push failed for account %s: %v", accountID, sendErr)
		}
	}
	if summary == nil {
		return nil
	}
	return s.sendSummary(ctx, accountID, devices, *summary, loc, now)
}

func (s *RoutinePushService) sendSummary(ctx context.Context, accountID uuid.UUID, devices []models.FcmToken, summary RoutineSummary, loc *time.Location, now time.Time) error {
	claimed, err := s.routines.ClaimSummary(accountID, summary.Day)
	if err != nil || !claimed {
		return err
	}
	data, dayEnd, err := RoutineSummaryData(summary, loc, now)
	if err != nil {
		return err
	}
	reached, sendErr := s.send(ctx, devices, data, min(time.Hour, dayEnd.Sub(now)))
	if reached == 0 && sendErr != nil {
		if err := s.routines.ReleaseSummary(accountID, summary.Day); err != nil {
			return err
		}
	}
	return sendErr
}

// Dismiss withdraws the notifications of occurrences answered somewhere else.
// It does nothing for occurrences that were never notified.
func (s *RoutinePushService) Dismiss(ctx context.Context, accountID uuid.UUID, keys []RoutineOccurrenceKey) error {
	if !s.sender.IsEnabled() {
		return nil
	}
	// The recap lists occurrences that may never have been notified one by one
	settings, err := s.routines.GetSettings(accountID)
	if err != nil {
		return err
	}
	notified := []string{}
	for _, k := range keys {
		ok := k.Day == settings.LastSummaryDay
		if !ok {
			if ok, err = s.routines.HasDelivery(k.SlotID, k.Day); err != nil {
				return err
			}
		}
		if ok {
			notified = append(notified, k.SlotID.String()+"|"+k.Day)
		}
	}
	if len(notified) == 0 {
		return nil
	}
	devices, err := s.devices(accountID)
	if err != nil || len(devices) == 0 {
		return err
	}
	for start := 0; start < len(notified); start += routinePushMaxItems {
		chunk := notified[start:min(start+routinePushMaxItems, len(notified))]
		data := map[string]string{"type": routinePushDismissType, "keys": strings.Join(chunk, ",")}
		if _, err := s.send(ctx, devices, data, routineDismissTTL); err != nil {
			return err
		}
	}
	return nil
}
