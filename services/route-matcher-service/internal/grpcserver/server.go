package grpcserver

import (
	"context"
	"encoding/json"
	"log"
	"time"

	routematcherv1 "carbook/route-matcher-service/gen/routematcher/v1"
	"carbook/route-matcher-service/internal/geo"
	"carbook/route-matcher-service/internal/storage"
	"github.com/google/uuid"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"
)

// Server implements routematcher.v1.RouteMatcherServiceServer.
type Server struct {
	routematcherv1.UnimplementedRouteMatcherServiceServer
	repo storage.Repository
}

// New constructs a gRPC RouteMatcherService server backed by repo.
func New(repo storage.Repository) *Server {
	return &Server{repo: repo}
}

// EvaluateDropoffProximity validates coordinates, computes Haversine distance, persists the evaluation, and returns range compliance.
func (s *Server) EvaluateDropoffProximity(
	ctx context.Context,
	req *routematcherv1.ProximityRequest,
) (*routematcherv1.ProximityResponse, error) {
	if err := geo.ValidateProximityRequest(req); err != nil {
		return nil, err
	}

	correlationID, _ := uuid.Parse(req.GetCorrelationId())
	routeID, _ := uuid.Parse(req.GetRouteId())
	evaluationID := uuid.New()

	distance := geo.HaversineMeters(
		req.GetRouteEndLat(),
		req.GetRouteEndLng(),
		req.GetDropoffLat(),
		req.GetDropoffLng(),
	)
	withinRange := distance <= req.GetMaxDetourMeters()
	reason := geo.FormatRangeReason(distance, req.GetMaxDetourMeters(), withinRange)

	eval := storage.ProximityEvaluation{
		ID:             evaluationID,
		CorrelationID:  correlationID,
		RouteID:        routeID,
		DistanceMeters: distance,
		IsWithinRange:  withinRange,
		EvaluatedAt:    time.Now().UTC(),
	}
	if err := s.repo.SaveProximityEvaluation(ctx, eval); err != nil {
		logJSON("ERROR", correlationID.String(), "PROXIMITY_EVALUATION_FAILED", err.Error())
		return nil, status.Error(codes.Internal, "failed to persist proximity evaluation")
	}

	logJSON("INFO", correlationID.String(), "PROXIMITY_EVALUATED", reason)

	return &routematcherv1.ProximityResponse{
		IsWithinRange:  withinRange,
		DistanceMeters: distance,
		EvaluationId:   evaluationID.String(),
		Reason:         reason,
	}, nil
}

func logJSON(level, correlationID, action, message string) {
	entry, err := json.Marshal(map[string]any{
		"timestamp":     time.Now().UTC().Format(time.RFC3339Nano),
		"level":         level,
		"service":       "route-matcher-service",
		"correlationId": correlationID,
		"action":        action,
		"message":       message,
	})
	if err == nil {
		log.Println(string(entry))
	}
}
