package geo

import (
	"math"
	"testing"

	routematcherv1 "carbook/route-matcher-service/gen/routematcher/v1"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"
)

func TestHaversineMeters(t *testing.T) {
	// Same point -> 0 meters
	if d := HaversineMeters(-0.180653, -78.484863, -0.180653, -78.484863); d != 0 {
		t.Fatalf("expected 0m for identical points, got %f", d)
	}

	// Approx 111.19 km per degree of latitude
	d := HaversineMeters(0, -78.5, 0.001, -78.5)
	if d < 110 || d > 113 {
		t.Fatalf("expected ~111.2m for 0.001 deg lat, got %f", d)
	}
}

func validReq() *routematcherv1.ProximityRequest {
	return &routematcherv1.ProximityRequest{
		CorrelationId:   "11111111-1111-4111-8111-111111111111",
		RouteId:         "22222222-2222-4222-8222-222222222222",
		RouteEndLat:     -0.180653,
		RouteEndLng:     -78.484863,
		DropoffLat:      -0.181500,
		DropoffLng:      -78.485200,
		MaxDetourMeters: 500,
	}
}

func TestValidateProximityRequest_Valid(t *testing.T) {
	if err := ValidateProximityRequest(validReq()); err != nil {
		t.Fatalf("expected nil error, got %v", err)
	}
}

func TestValidateProximityRequest_InvalidCases(t *testing.T) {
	cases := []struct {
		name   string
		mutate func(r *routematcherv1.ProximityRequest)
	}{
		{"invalid correlation_id", func(r *routematcherv1.ProximityRequest) { r.CorrelationId = "not-a-uuid" }},
		{"invalid route_id", func(r *routematcherv1.ProximityRequest) { r.RouteId = "" }},
		{"route_end_lat out of range high", func(r *routematcherv1.ProximityRequest) { r.RouteEndLat = 90.1 }},
		{"route_end_lat out of range low", func(r *routematcherv1.ProximityRequest) { r.RouteEndLat = -90.1 }},
		{"route_end_lng out of range", func(r *routematcherv1.ProximityRequest) { r.RouteEndLng = 180.5 }},
		{"dropoff_lat NaN", func(r *routematcherv1.ProximityRequest) { r.DropoffLat = math.NaN() }},
		{"dropoff_lng Inf", func(r *routematcherv1.ProximityRequest) { r.DropoffLng = math.Inf(1) }},
		{"max_detour_meters zero", func(r *routematcherv1.ProximityRequest) { r.MaxDetourMeters = 0 }},
		{"max_detour_meters negative", func(r *routematcherv1.ProximityRequest) { r.MaxDetourMeters = -10 }},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			req := validReq()
			tc.mutate(req)
			err := ValidateProximityRequest(req)
			if err == nil {
				t.Fatalf("expected InvalidArgument error for %s, got nil", tc.name)
			}
			if st, ok := status.FromError(err); !ok || st.Code() != codes.InvalidArgument {
				t.Fatalf("expected codes.InvalidArgument, got %v", err)
			}
		})
	}
}
