package geo

import (
	"fmt"
	"math"
	"strings"

	routematcherv1 "carbook/route-matcher-service/gen/routematcher/v1"
	"github.com/google/uuid"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"
)

const earthRadiusMeters = 6371000.0

// HaversineMeters calculates the great-circle distance in meters between two WGS84 coordinates.
func HaversineMeters(lat1, lng1, lat2, lng2 float64) float64 {
	toRad := math.Pi / 180.0
	phi1 := lat1 * toRad
	phi2 := lat2 * toRad
	dPhi := (lat2 - lat1) * toRad
	dLambda := (lng2 - lng1) * toRad

	sinDPhi := math.Sin(dPhi / 2.0)
	sinDLambda := math.Sin(dLambda / 2.0)

	a := sinDPhi*sinDPhi + math.Cos(phi1)*math.Cos(phi2)*sinDLambda*sinDLambda
	c := 2.0 * math.Atan2(math.Sqrt(a), math.Sqrt(1.0-a))
	return earthRadiusMeters * c
}

// ValidateProximityRequest validates all gRPC input fields per SAD-03 and data-validation skill.
func ValidateProximityRequest(req *routematcherv1.ProximityRequest) error {
	if req == nil {
		return status.Error(codes.InvalidArgument, "request body is required")
	}

	if _, err := uuid.Parse(strings.TrimSpace(req.GetCorrelationId())); err != nil {
		return status.Error(codes.InvalidArgument, "correlation_id must be a valid UUID")
	}
	if _, err := uuid.Parse(strings.TrimSpace(req.GetRouteId())); err != nil {
		return status.Error(codes.InvalidArgument, "route_id must be a valid UUID")
	}

	if err := validateCoord("route_end_lat", req.GetRouteEndLat(), -90.0, 90.0); err != nil {
		return err
	}
	if err := validateCoord("route_end_lng", req.GetRouteEndLng(), -180.0, 180.0); err != nil {
		return err
	}
	if err := validateCoord("dropoff_lat", req.GetDropoffLat(), -90.0, 90.0); err != nil {
		return err
	}
	if err := validateCoord("dropoff_lng", req.GetDropoffLng(), -180.0, 180.0); err != nil {
		return err
	}

	maxDetour := req.GetMaxDetourMeters()
	if math.IsNaN(maxDetour) || math.IsInf(maxDetour, 0) || maxDetour <= 0 {
		return status.Error(codes.InvalidArgument, "max_detour_meters must be a finite positive number")
	}

	return nil
}

func validateCoord(field string, value, minVal, maxVal float64) error {
	if math.IsNaN(value) || math.IsInf(value, 0) {
		return status.Errorf(codes.InvalidArgument, "%s must be a finite number", field)
	}
	if value < minVal || value > maxVal {
		return status.Errorf(codes.InvalidArgument, "%s must be between %.0f and %.0f", field, minVal, maxVal)
	}
	return nil
}

// FormatRangeReason builds a human-readable explanation for ProximityResponse.Reason.
func FormatRangeReason(distanceMeters, maxDetourMeters float64, withinRange bool) string {
	if withinRange {
		return fmt.Sprintf("Punto de bajada a %.1f m (dentro del desvío máximo de %.1f m)", distanceMeters, maxDetourMeters)
	}
	return fmt.Sprintf("Punto de bajada a %.1f m (supera el desvío máximo de %.1f m)", distanceMeters, maxDetourMeters)
}
