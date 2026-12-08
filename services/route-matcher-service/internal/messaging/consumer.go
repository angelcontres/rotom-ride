package messaging

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"math"
	"regexp"
	"strconv"
	"strings"
	"time"

	"carbook/route-matcher-service/internal/storage"
	"carbook/route-matcher-service/internal/telemetry"
	"github.com/google/uuid"
	amqp "github.com/rabbitmq/amqp091-go"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/codes"
)

const (
	QueueName           = "geo.ride-lifecycle.q"
	RetryQueueName      = "geo.ride-lifecycle.retry.q"
	DLQName             = "geo.ride-lifecycle.dlq"
	DLXExchange         = "carpool.dlx"
	RoutingRideConfirm  = "ride.confirmed"
	RoutingRideCancel   = "ride.cancelled"
	DefaultMaxRetries   = 3
	RetryTTLMs          = int32(2000)
)

var passengerIDPattern = regexp.MustCompile(`^[A-Za-z0-9][A-Za-z0-9._-]*$`)

// RideLifecycleEnvelope represents the standard JSON event envelope from rides-service Outbox.
type RideLifecycleEnvelope struct {
	EventID       string                 `json:"eventId"`
	EventType     string                 `json:"eventType"`
	OccurredAt    string                 `json:"occurredAt"`
	CorrelationID string                 `json:"correlationId"`
	Traceparent   *string                `json:"traceparent"`
	Payload       RideLifecyclePayload   `json:"payload"`
}

// RideLifecyclePayload represents the payload of RideConfirmed / RideCancelled events.
type RideLifecyclePayload struct {
	RequestID   string  `json:"requestId"`
	RouteID     string  `json:"routeId"`
	PassengerID string  `json:"passengerId"`
	DropoffLat  float64 `json:"dropoffLat"`
	DropoffLng  float64 `json:"dropoffLng"`
	Status      string  `json:"status"`
	Reason      string  `json:"reason,omitempty"`
}

// PermanentError marks a malformed or contract-violating message that must go straight to DLQ.
type PermanentError struct {
	Reason string
}

func (e *PermanentError) Error() string {
	return e.Reason
}

// DeliveryOps abstracts AMQP message acknowledgment and retry republishing for unit testing.
type DeliveryOps interface {
	Ack(multiple bool) error
	Nack(multiple, requeue bool) error
	RepublishRetry(ctx context.Context, body []byte, headers amqp.Table, correlationID string) error
}

// Consumer consumes RideConfirmed and RideCancelled events with idempotency, retries, and DLQ.
type Consumer struct {
	repo       storage.Repository
	amqpURL    string
	exchange   string
	prefetch   int
	maxRetries int
}

// NewConsumer constructs a RabbitMQ consumer for geo.ride-lifecycle.q.
func NewConsumer(repo storage.Repository, amqpURL, exchange string, prefetch int) *Consumer {
	if prefetch <= 0 {
		prefetch = 10
	}
	return &Consumer{
		repo:       repo,
		amqpURL:    amqpURL,
		exchange:   exchange,
		prefetch:   prefetch,
		maxRetries: DefaultMaxRetries,
	}
}

// ParseAndValidate validates the event envelope and payload against SAD-03 and data-validation rules.
func ParseAndValidate(body []byte) (storage.RideLifecycleUpdate, error) {
	var env RideLifecycleEnvelope
	if err := json.Unmarshal(body, &env); err != nil {
		return storage.RideLifecycleUpdate{}, &PermanentError{Reason: fmt.Sprintf("invalid JSON: %v", err)}
	}

	eventID, err := uuid.Parse(strings.TrimSpace(env.EventID))
	if err != nil {
		return storage.RideLifecycleUpdate{}, &PermanentError{Reason: "invalid eventId UUID"}
	}
	correlationID, err := uuid.Parse(strings.TrimSpace(env.CorrelationID))
	if err != nil {
		return storage.RideLifecycleUpdate{}, &PermanentError{Reason: "invalid correlationId UUID"}
	}
	requestID, err := uuid.Parse(strings.TrimSpace(env.Payload.RequestID))
	if err != nil {
		return storage.RideLifecycleUpdate{}, &PermanentError{Reason: "invalid payload.requestId UUID"}
	}
	routeID, err := uuid.Parse(strings.TrimSpace(env.Payload.RouteID))
	if err != nil {
		return storage.RideLifecycleUpdate{}, &PermanentError{Reason: "invalid payload.routeId UUID"}
	}

	passengerID := strings.TrimSpace(env.Payload.PassengerID)
	if passengerID == "" || len(passengerID) > 64 || !passengerIDPattern.MatchString(passengerID) {
		return storage.RideLifecycleUpdate{}, &PermanentError{Reason: "invalid payload.passengerId"}
	}

	lat := env.Payload.DropoffLat
	lng := env.Payload.DropoffLng
	if math.IsNaN(lat) || math.IsInf(lat, 0) || lat < -90 || lat > 90 {
		return storage.RideLifecycleUpdate{}, &PermanentError{Reason: "invalid payload.dropoffLat"}
	}
	if math.IsNaN(lng) || math.IsInf(lng, 0) || lng < -180 || lng > 180 {
		return storage.RideLifecycleUpdate{}, &PermanentError{Reason: "invalid payload.dropoffLng"}
	}

	var status string
	switch env.EventType {
	case "RideConfirmed":
		status = "CONFIRMED"
	case "RideCancelled":
		status = "CANCELLED"
	default:
		return storage.RideLifecycleUpdate{}, &PermanentError{Reason: fmt.Sprintf("unsupported eventType: %s", env.EventType)}
	}

	return storage.RideLifecycleUpdate{
		EventID:       eventID,
		EventType:     env.EventType,
		CorrelationID: correlationID,
		RequestID:     requestID,
		RouteID:       routeID,
		PassengerID:   passengerID,
		DropoffLat:    lat,
		DropoffLng:    lng,
		Status:        status,
	}, nil
}

// HandleMessage processes a single delivery with manual ACK, bounded retries via TTL retry queue, and DLQ.
func (c *Consumer) HandleMessage(ctx context.Context, body []byte, headers amqp.Table, ops DeliveryOps) {
	ctx = telemetry.ExtractAMQPHeaders(ctx, headers)
	ctx, span := otel.Tracer("route-matcher-service").Start(ctx, "consume "+QueueName)
	defer span.End()

	attempt := retryCount(headers)

	update, err := ParseAndValidate(body)
	if err != nil {
		span.RecordError(err)
		span.SetStatus(codes.Error, err.Error())
		logEvent("ERROR", "", "", "INVALID_EVENT_TO_DLQ", err.Error())
		_ = ops.Nack(false, false)
		return
	}

	span.SetAttributes(
		attribute.String("carbook.correlation_id", update.CorrelationID.String()),
		attribute.String("carbook.event_id", update.EventID.String()),
		attribute.String("carbook.event_type", update.EventType),
	)

	duplicate, err := c.repo.ProcessRideLifecycleEvent(ctx, update)
	if err != nil {
		if attempt >= c.maxRetries {
			logEvent("ERROR", update.CorrelationID.String(), update.EventID.String(), "RETRIES_EXHAUSTED_TO_DLQ", err.Error())
			_ = ops.Nack(false, false)
			return
		}

		nextHeaders := cloneHeaders(headers)
		nextHeaders["x-retry-count"] = attempt + 1
		if pubErr := ops.RepublishRetry(ctx, body, nextHeaders, update.CorrelationID.String()); pubErr != nil {
			logEvent("ERROR", update.CorrelationID.String(), update.EventID.String(), "RETRY_REPUBLISH_FAILED_TO_DLQ", pubErr.Error())
			_ = ops.Nack(false, false)
			return
		}
		logEvent("WARN", update.CorrelationID.String(), update.EventID.String(), "RETRY_SCHEDULED", fmt.Sprintf("attempt=%d/%d", attempt+1, c.maxRetries))
		_ = ops.Ack(false)
		return
	}

	if duplicate {
		logEvent("INFO", update.CorrelationID.String(), update.EventID.String(), "DUPLICATE_EVENT_IGNORED", update.EventType)
	} else {
		logEvent("INFO", update.CorrelationID.String(), update.EventID.String(), "DROPOFF_STATUS_PERSISTED", update.Status)
	}
	_ = ops.Ack(false)
}

// Run connects to RabbitMQ with reconnect backoff until ctx is cancelled.
func (c *Consumer) Run(ctx context.Context) {
	for {
		if ctx.Err() != nil {
			return
		}
		if err := c.consumeLoop(ctx); err != nil && ctx.Err() == nil {
			logEvent("WARN", "", "", "RABBITMQ_CONSUMER_DISCONNECTED", err.Error())
		}
		select {
		case <-ctx.Done():
			return
		case <-time.After(2 * time.Second):
		}
	}
}

func (c *Consumer) consumeLoop(ctx context.Context) error {
	conn, err := amqp.Dial(c.amqpURL)
	if err != nil {
		return fmt.Errorf("amqp dial: %w", err)
	}
	defer func() { _ = conn.Close() }()

	ch, err := conn.Channel()
	if err != nil {
		return fmt.Errorf("amqp channel: %w", err)
	}
	defer func() { _ = ch.Close() }()

	if err := c.declareTopology(ch); err != nil {
		return fmt.Errorf("declare topology: %w", err)
	}
	if err := ch.Confirm(false); err != nil {
		return fmt.Errorf("enable publisher confirms: %w", err)
	}
	if err := ch.Qos(c.prefetch, 0, false); err != nil {
		return fmt.Errorf("set qos: %w", err)
	}

	deliveries, err := ch.Consume(QueueName, "route-matcher-service", false, false, false, false, nil)
	if err != nil {
		return fmt.Errorf("basic consume: %w", err)
	}

	logEvent("INFO", "", "", "RABBITMQ_CONSUMER_STARTED", QueueName)

	for {
		select {
		case <-ctx.Done():
			return nil
		case d, ok := <-deliveries:
			if !ok {
				return errors.New("deliveries channel closed")
			}
			ops := &amqpDeliveryOps{delivery: d, channel: ch}
			c.HandleMessage(ctx, d.Body, d.Headers, ops)
		}
	}
}

func (c *Consumer) declareTopology(ch *amqp.Channel) error {
	if err := ch.ExchangeDeclare(DLXExchange, "direct", true, false, false, false, nil); err != nil {
		return err
	}
	if err := ch.ExchangeDeclare(c.exchange, "topic", true, false, false, false, nil); err != nil {
		return err
	}
	if _, err := ch.QueueDeclare(QueueName, true, false, false, false, amqp.Table{
		"x-dead-letter-exchange":    DLXExchange,
		"x-dead-letter-routing-key": DLQName,
	}); err != nil {
		return err
	}
	if _, err := ch.QueueDeclare(RetryQueueName, true, false, false, false, amqp.Table{
		"x-message-ttl":          RetryTTLMs,
		"x-dead-letter-exchange": c.exchange,
	}); err != nil {
		return err
	}
	if _, err := ch.QueueDeclare(DLQName, true, false, false, false, nil); err != nil {
		return err
	}
	for _, rk := range []string{RoutingRideConfirm, RoutingRideCancel, RetryQueueName} {
		if err := ch.QueueBind(QueueName, rk, c.exchange, false, nil); err != nil {
			return err
		}
	}
	return ch.QueueBind(DLQName, DLQName, DLXExchange, false, nil)
}

type amqpDeliveryOps struct {
	delivery amqp.Delivery
	channel  *amqp.Channel
}

func (a *amqpDeliveryOps) Ack(multiple bool) error {
	return a.delivery.Ack(multiple)
}

func (a *amqpDeliveryOps) Nack(multiple, requeue bool) error {
	return a.delivery.Nack(multiple, requeue)
}

func (a *amqpDeliveryOps) RepublishRetry(ctx context.Context, body []byte, headers amqp.Table, correlationID string) error {
	dConf, err := a.channel.PublishWithDeferredConfirmWithContext(
		ctx,
		"",
		RetryQueueName,
		false,
		false,
		amqp.Publishing{
			ContentType:   "application/json",
			DeliveryMode:  amqp.Persistent,
			Headers:       headers,
			CorrelationId: correlationID,
			Body:          body,
		},
	)
	if err != nil {
		return err
	}
	acked, err := dConf.WaitContext(ctx)
	if err != nil {
		return err
	}
	if !acked {
		return errors.New("broker nacked retry republish")
	}
	return nil
}

func retryCount(headers amqp.Table) int {
	if headers == nil {
		return 0
	}
	raw, ok := headers["x-retry-count"]
	if !ok || raw == nil {
		return 0
	}
	switch v := raw.(type) {
	case int:
		return maxZero(v)
	case int32:
		return maxZero(int(v))
	case int64:
		return maxZero(int(v))
	case string:
		parsed, err := strconv.Atoi(strings.TrimSpace(v))
		if err != nil {
			return 0
		}
		return maxZero(parsed)
	default:
		return 0
	}
}

func maxZero(v int) int {
	if v < 0 {
		return 0
	}
	return v
}

func cloneHeaders(src amqp.Table) amqp.Table {
	dst := amqp.Table{}
	for k, v := range src {
		dst[k] = v
	}
	return dst
}

func logEvent(level, correlationID, eventID, action, message string) {
	entry, err := json.Marshal(map[string]any{
		"timestamp":     time.Now().UTC().Format(time.RFC3339Nano),
		"level":         level,
		"service":       "route-matcher-service",
		"correlationId": correlationID,
		"eventId":       eventID,
		"action":        action,
		"message":       message,
	})
	if err == nil {
		log.Println(string(entry))
	}
}
