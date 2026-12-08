package messaging

import (
	"context"
	"encoding/json"
	"errors"
	"testing"

	"carbook/route-matcher-service/internal/storage"
	"github.com/google/uuid"
	amqp "github.com/rabbitmq/amqp091-go"
)

type fakeRepo struct {
	seen   map[uuid.UUID]bool
	stored []storage.RideLifecycleUpdate
	err    error
}

func newFakeRepo() *fakeRepo {
	return &fakeRepo{seen: map[uuid.UUID]bool{}}
}

func (f *fakeRepo) SaveProximityEvaluation(_ context.Context, _ storage.ProximityEvaluation) error {
	return nil
}

func (f *fakeRepo) ProcessRideLifecycleEvent(_ context.Context, update storage.RideLifecycleUpdate) (bool, error) {
	if f.err != nil {
		return false, f.err
	}
	if f.seen[update.EventID] {
		return true, nil
	}
	f.seen[update.EventID] = true
	f.stored = append(f.stored, update)
	return false, nil
}

type fakeDeliveryOps struct {
	acked       int
	nacked      []bool // requeue flags
	republished []amqp.Table
	repubErr    error
}

func (f *fakeDeliveryOps) Ack(_ bool) error {
	f.acked++
	return nil
}

func (f *fakeDeliveryOps) Nack(_ bool, requeue bool) error {
	f.nacked = append(f.nacked, requeue)
	return nil
}

func (f *fakeDeliveryOps) RepublishRetry(_ context.Context, _ []byte, headers amqp.Table, _ string) error {
	if f.repubErr != nil {
		return f.repubErr
	}
	f.republished = append(f.republished, headers)
	return nil
}

func sampleEventJSON(eventType string, eventID string) []byte {
	if eventID == "" {
		eventID = uuid.NewString()
	}
	env := map[string]any{
		"eventId":       eventID,
		"eventType":     eventType,
		"occurredAt":    "2026-12-08T04:00:00Z",
		"correlationId": uuid.NewString(),
		"traceparent":   nil,
		"payload": map[string]any{
			"requestId":   uuid.NewString(),
			"routeId":     uuid.NewString(),
			"passengerId": "student-ana",
			"dropoffLat":  -0.180653,
			"dropoffLng":  -78.484863,
			"status":      "CONFIRMED",
		},
	}
	b, _ := json.Marshal(env)
	return b
}

func TestHandleMessage_ConfirmedAndCancelledAndDuplicate(t *testing.T) {
	repo := newFakeRepo()
	consumer := NewConsumer(repo, "amqp://localhost", "carpool.events", 10)

	evtID := uuid.NewString()
	bodyConfirm := sampleEventJSON("RideConfirmed", evtID)
	ops1 := &fakeDeliveryOps{}
	consumer.HandleMessage(context.Background(), bodyConfirm, nil, ops1)

	if ops1.acked != 1 || len(ops1.nacked) != 0 {
		t.Fatalf("expected Ack=1 and no Nack, got ack=%d nack=%v", ops1.acked, ops1.nacked)
	}
	if len(repo.stored) != 1 || repo.stored[0].Status != "CONFIRMED" {
		t.Fatalf("expected 1 CONFIRMED update, got %+v", repo.stored)
	}

	// Duplicate eventId (P04) -> ignored without error, still Acked
	opsDup := &fakeDeliveryOps{}
	consumer.HandleMessage(context.Background(), bodyConfirm, nil, opsDup)
	if opsDup.acked != 1 || len(repo.stored) != 1 {
		t.Fatalf("expected duplicate ignored with Ack=1, stored=%d", len(repo.stored))
	}

	// RideCancelled -> CANCELLED
	bodyCancel := sampleEventJSON("RideCancelled", "")
	opsCancel := &fakeDeliveryOps{}
	consumer.HandleMessage(context.Background(), bodyCancel, nil, opsCancel)
	if opsCancel.acked != 1 || len(repo.stored) != 2 || repo.stored[1].Status != "CANCELLED" {
		t.Fatalf("expected CANCELLED persisted, got %+v", repo.stored)
	}
}

func TestHandleMessage_InvalidPayloadToDLQ(t *testing.T) {
	repo := newFakeRepo()
	consumer := NewConsumer(repo, "amqp://localhost", "carpool.events", 10)

	ops := &fakeDeliveryOps{}
	consumer.HandleMessage(context.Background(), []byte("not-json"), nil, ops)
	if len(ops.nacked) != 1 || ops.nacked[0] != false || ops.acked != 0 {
		t.Fatalf("expected Nack(requeue=false) to DLQ, got nack=%v ack=%d", ops.nacked, ops.acked)
	}

	// Out-of-range latitude -> DLQ
	badCoords := sampleEventJSON("RideConfirmed", "")
	var m map[string]any
	_ = json.Unmarshal(badCoords, &m)
	m["payload"].(map[string]any)["dropoffLat"] = 120.0
	badBytes, _ := json.Marshal(m)

	ops2 := &fakeDeliveryOps{}
	consumer.HandleMessage(context.Background(), badBytes, nil, ops2)
	if len(ops2.nacked) != 1 || ops2.nacked[0] != false {
		t.Fatalf("expected Nack(requeue=false) on invalid lat, got %v", ops2.nacked)
	}

	// Invalid passengerId pattern -> DLQ
	badPassenger := sampleEventJSON("RideConfirmed", "")
	var mp map[string]any
	_ = json.Unmarshal(badPassenger, &mp)
	mp["payload"].(map[string]any)["passengerId"] = "bad student!"
	badPassengerBytes, _ := json.Marshal(mp)

	ops3 := &fakeDeliveryOps{}
	consumer.HandleMessage(context.Background(), badPassengerBytes, nil, ops3)
	if len(ops3.nacked) != 1 || ops3.nacked[0] != false {
		t.Fatalf("expected Nack(requeue=false) on invalid passengerId, got %v", ops3.nacked)
	}
}

func TestHandleMessage_TransientErrorRetriesThenExhaustsToDLQ(t *testing.T) {
	repo := newFakeRepo()
	repo.err = errors.New("temporary pg error")
	consumer := NewConsumer(repo, "amqp://localhost", "carpool.events", 10)
	body := sampleEventJSON("RideConfirmed", "")

	// Attempt 0 -> republish retry with x-retry-count=1 and Ack original
	ops1 := &fakeDeliveryOps{}
	consumer.HandleMessage(context.Background(), body, amqp.Table{"x-retry-count": int32(0)}, ops1)
	if ops1.acked != 1 || len(ops1.republished) != 1 || ops1.republished[0]["x-retry-count"] != 1 {
		t.Fatalf("expected retry 1 scheduled with Ack, got ack=%d repub=%v", ops1.acked, ops1.republished)
	}

	// Attempt 3 (exhausted) -> Nack(requeue=false) to DLQ
	opsExhausted := &fakeDeliveryOps{}
	consumer.HandleMessage(context.Background(), body, amqp.Table{"x-retry-count": int32(3)}, opsExhausted)
	if len(opsExhausted.nacked) != 1 || opsExhausted.nacked[0] != false || len(opsExhausted.republished) != 0 {
		t.Fatalf("expected exhausted retries to Nack to DLQ, got nack=%v repub=%v", opsExhausted.nacked, opsExhausted.republished)
	}
}
