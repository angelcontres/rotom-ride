package storage

import (
	"context"
	"errors"
	"fmt"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgxpool"
)

// ProximityEvaluation represents a persisted gRPC proximity check in geo_schema.proximity_evaluations.
type ProximityEvaluation struct {
	ID             uuid.UUID
	CorrelationID  uuid.UUID
	RouteID        uuid.UUID
	DistanceMeters float64
	IsWithinRange  bool
	EvaluatedAt    time.Time
}

// RideLifecycleUpdate represents a confirmed or cancelled dropoff event from RabbitMQ.
type RideLifecycleUpdate struct {
	EventID       uuid.UUID
	EventType     string
	CorrelationID uuid.UUID
	RequestID     uuid.UUID
	RouteID       uuid.UUID
	PassengerID   string
	DropoffLat    float64
	DropoffLng    float64
	Status        string // CONFIRMED | CANCELLED
}

// Repository defines geo_schema persistence operations.
type Repository interface {
	SaveProximityEvaluation(ctx context.Context, eval ProximityEvaluation) error
	ProcessRideLifecycleEvent(ctx context.Context, update RideLifecycleUpdate) (duplicate bool, err error)
}

// PostgresRepository implements Repository using pgxpool.Pool scoped to geo_schema.
type PostgresRepository struct {
	pool *pgxpool.Pool
}

// NewPostgresRepository creates a PostgresRepository.
func NewPostgresRepository(pool *pgxpool.Pool) *PostgresRepository {
	return &PostgresRepository{pool: pool}
}

// EnsureSchema creates geo_schema tables idempotently on startup.
func (r *PostgresRepository) EnsureSchema(ctx context.Context) error {
	const ddl = `
CREATE TABLE IF NOT EXISTS geo_schema.proximity_evaluations (
    id UUID PRIMARY KEY,
    correlation_id UUID NOT NULL,
    route_id UUID NOT NULL,
    distance_meters DOUBLE PRECISION NOT NULL CHECK (distance_meters >= 0),
    is_within_range BOOLEAN NOT NULL,
    evaluated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS geo_schema.confirmed_dropoffs (
    request_id UUID PRIMARY KEY,
    correlation_id UUID NOT NULL,
    route_id UUID NOT NULL,
    passenger_id VARCHAR(64) NOT NULL,
    dropoff_lat DOUBLE PRECISION NOT NULL CHECK (dropoff_lat BETWEEN -90 AND 90),
    dropoff_lng DOUBLE PRECISION NOT NULL CHECK (dropoff_lng BETWEEN -180 AND 180),
    status VARCHAR(32) NOT NULL CHECK (status IN ('CONFIRMED', 'CANCELLED')),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS geo_schema.processed_events (
    event_id UUID PRIMARY KEY,
    event_type VARCHAR(64) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);`

	if _, err := r.pool.Exec(ctx, ddl); err != nil {
		return fmt.Errorf("ensure geo_schema tables: %w", err)
	}
	return nil
}

// SaveProximityEvaluation inserts a proximity evaluation row into geo_schema.proximity_evaluations.
func (r *PostgresRepository) SaveProximityEvaluation(ctx context.Context, eval ProximityEvaluation) error {
	const query = `
INSERT INTO geo_schema.proximity_evaluations
    (id, correlation_id, route_id, distance_meters, is_within_range, evaluated_at)
VALUES ($1, $2, $3, $4, $5, $6);`

	_, err := r.pool.Exec(
		ctx,
		query,
		eval.ID,
		eval.CorrelationID,
		eval.RouteID,
		eval.DistanceMeters,
		eval.IsWithinRange,
		eval.EvaluatedAt,
	)
	if err != nil {
		return fmt.Errorf("insert proximity_evaluation: %w", err)
	}
	return nil
}

// ProcessRideLifecycleEvent deduplicates by event_id and upserts confirmed_dropoffs in one ACID tx.
func (r *PostgresRepository) ProcessRideLifecycleEvent(
	ctx context.Context,
	update RideLifecycleUpdate,
) (bool, error) {
	tx, err := r.pool.Begin(ctx)
	if err != nil {
		return false, fmt.Errorf("begin tx: %w", err)
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	const insertProcessed = `
INSERT INTO geo_schema.processed_events (event_id, event_type)
VALUES ($1, $2)
ON CONFLICT (event_id) DO NOTHING;`

	tag, err := tx.Exec(ctx, insertProcessed, update.EventID, update.EventType)
	if err != nil {
		return false, fmt.Errorf("insert processed_events: %w", err)
	}
	if tag.RowsAffected() == 0 {
		if err := tx.Commit(ctx); err != nil && !errors.Is(err, context.Canceled) {
			return false, fmt.Errorf("commit duplicate check: %w", err)
		}
		return true, nil
	}

	const upsertDropoff = `
INSERT INTO geo_schema.confirmed_dropoffs
    (request_id, correlation_id, route_id, passenger_id, dropoff_lat, dropoff_lng, status, updated_at)
VALUES ($1, $2, $3, $4, $5, $6, $7, NOW())
ON CONFLICT (request_id) DO UPDATE SET
    status = EXCLUDED.status,
    updated_at = NOW();`

	_, err = tx.Exec(
		ctx,
		upsertDropoff,
		update.RequestID,
		update.CorrelationID,
		update.RouteID,
		update.PassengerID,
		update.DropoffLat,
		update.DropoffLng,
		update.Status,
	)
	if err != nil {
		return false, fmt.Errorf("upsert confirmed_dropoffs: %w", err)
	}

	if err := tx.Commit(ctx); err != nil {
		return false, fmt.Errorf("commit ride lifecycle tx: %w", err)
	}
	return false, nil
}
