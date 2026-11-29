package engine

import (
	"context"
	"log"
	"time"

	"github.com/ericp/chronos-bot-reminder/internal/database/repositories"
	"github.com/ericp/chronos-bot-reminder/internal/services"
)

const (
	routineNotifierInterval = 30 * time.Second
	routineDeliveryHistory  = 14 * 24 * time.Hour
)

// RoutineNotifier periodically sends the routine notifications that are due
type RoutineNotifier struct {
	push     *services.RoutinePushService
	routines repositories.RoutineRepository
	stopChan chan struct{}
	running  bool
}

func NewRoutineNotifier(push *services.RoutinePushService, routines repositories.RoutineRepository) *RoutineNotifier {
	return &RoutineNotifier{push: push, routines: routines, stopChan: make(chan struct{})}
}

// Start begins the notification loop
func (n *RoutineNotifier) Start(ctx context.Context) {
	if n.running {
		log.Println("[ENGINE] - Routine notifier already running")
		return
	}
	n.running = true

	go func() {
		ticker := time.NewTicker(routineNotifierInterval)
		defer ticker.Stop()
		purge := time.NewTicker(24 * time.Hour)
		defer purge.Stop()

		n.push.Tick(ctx, time.Now())
		for {
			select {
			case <-ctx.Done():
				n.running = false
				return
			case <-n.stopChan:
				n.running = false
				return
			case now := <-ticker.C:
				n.push.Tick(ctx, now)
			case now := <-purge.C:
				if err := n.routines.PurgeDeliveries(now.Add(-routineDeliveryHistory)); err != nil {
					log.Printf("[ENGINE] - Error purging routine deliveries: %v", err)
				}
			}
		}
	}()

	log.Println("[ENGINE] - ✅ Routine notifier started")
}

// Stop gracefully stops the notifier
func (n *RoutineNotifier) Stop() {
	if !n.running {
		return
	}
	close(n.stopChan)
	n.running = false
}

// IsRunning returns whether the notifier is currently running
func (n *RoutineNotifier) IsRunning() bool {
	return n.running
}
