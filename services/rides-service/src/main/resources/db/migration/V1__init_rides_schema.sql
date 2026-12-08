CREATE TABLE IF NOT EXISTS routes (
    id UUID PRIMARY KEY,
    driver_id VARCHAR(100) NOT NULL,
    driver_name VARCHAR(120) NOT NULL,
    vehicle_label VARCHAR(120) NOT NULL,
    origin_name VARCHAR(160) NOT NULL,
    destination_name VARCHAR(160) NOT NULL,
    waypoints JSONB NOT NULL DEFAULT '[]',
    end_lat DOUBLE PRECISION NOT NULL CHECK (end_lat BETWEEN -90 AND 90),
    end_lng DOUBLE PRECISION NOT NULL CHECK (end_lng BETWEEN -180 AND 180),
    max_detour_meters INTEGER NOT NULL CHECK (max_detour_meters > 0),
    contribution_cents INTEGER NOT NULL CHECK (contribution_cents >= 0),
    total_seats INTEGER NOT NULL CHECK (total_seats >= 1),
    available_seats INTEGER NOT NULL CHECK (available_seats >= 0 AND available_seats <= total_seats),
    departure_time VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS ride_requests (
    id UUID PRIMARY KEY,
    correlation_id UUID NOT NULL,
    route_id UUID NOT NULL REFERENCES routes(id),
    passenger_id VARCHAR(100) NOT NULL,
    dropoff_lat DOUBLE PRECISION NOT NULL CHECK (dropoff_lat BETWEEN -90 AND 90),
    dropoff_lng DOUBLE PRECISION NOT NULL CHECK (dropoff_lng BETWEEN -180 AND 180),
    distance_meters DOUBLE PRECISION,
    quoted_amount_cents INTEGER,
    status VARCHAR(40) NOT NULL CHECK (
        status IN (
            'PENDING_VALIDATION',
            'FAILED_VALIDATION',
            'SEAT_RESERVED',
            'CONFIRMED',
            'CANCELLED_COMPENSATED'
        )
    ),
    failure_reason VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_routes_available_seats ON routes (available_seats, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ride_requests_correlation_id ON ride_requests (correlation_id);
CREATE INDEX IF NOT EXISTS idx_ride_requests_route_id ON ride_requests (route_id);
