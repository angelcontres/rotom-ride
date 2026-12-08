package grpcserver

import (
	"context"
	"errors"
	"testing"

	routematcherv1 "carbook/route-matcher-service/gen/routematcher/v1"
	"carbook/route-matcher-service/internal/storage"
	"github.com/google/uuid"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"
)

type fakeRepo struct {
	evals []storage.ProximityEvaluation
	err   error
}

func (f *fakeRepo) SaveProximityEvaluation(_ context.Context, eval storage.ProximityEvaluation) error {
	if f.err != nil {
		return f.err
	}
	f.evals = append(f.evals, eval)
	return nil
}

func (f *fakeRepo) ProcessRideLifecycleEvent(_ context.Context, _ storage.RideLifecycleUpdate) (bool, error) {
	return false, nil
}

func TestEvaluateDropoffProximity_WithinAndOutOfRange(t *testing.T) {
	repo := &fakeRepo{}
	srv := New(repo)

	// ~100m apart
	resp, err := srv.EvaluateDropoffProximity(context.Background(), &routematcherv1.ProximityRequest{
		CorrelationId:   "11111111-1111-4111-8111-111111111111",
		RouteId:         "22222222-2222-4222-8222-222222222222",
		RouteEndLat:     -0.180653,
		RouteEndLng:     -78.484863,
		DropoffLat:      -0.181500,
		DropoffLng:      -78.484863,
		MaxDetourMeters: 500,
	})
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if !resp.GetIsWithinRange() {
		t.Fatalf("expected IsWithinRange=true, got false (distance=%f)", resp.GetDistanceMeters())
	}
	if _, err := uuid.Parse(resp.GetEvaluationId()); err != nil {
		t.Fatalf("expected valid UUID evaluation_id, got %q", resp.GetEvaluationId())
	}
	if len(repo.evals) != 1 {
		t.Fatalf("expected 1 persisted evaluation, got %d", len(repo.evals))
	}

	// ~5.5km apart -> outside 500m radius
	respOut, err := srv.EvaluateDropoffProximity(context.Background(), &routematcherv1.ProximityRequest{
		CorrelationId:   "11111111-1111-4111-8111-111111111111",
		RouteId:         "22222222-2222-4222-8222-222222222222",
		RouteEndLat:     -0.180653,
		RouteEndLng:     -78.484863,
		DropoffLat:      -0.230653,
		DropoffLng:      -78.484863,
		MaxDetourMeters: 500,
	})
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if respOut.GetIsWithinRange() {
		t.Fatalf("expected IsWithinRange=false, got true (distance=%f)", respOut.GetDistanceMeters())
	}
	if len(repo.evals) != 2 {
		t.Fatalf("expected 2 persisted evaluations, got %d", len(repo.evals))
	}
}

func TestEvaluateDropoffProximity_InvalidInput(t *testing.T) {
	repo := &fakeRepo{}
	srv := New(repo)

	_, err := srv.EvaluateDropoffProximity(context.Background(), &routematcherv1.ProximityRequest{
		CorrelationId:   "bad",
		RouteId:         "22222222-2222-4222-8222-222222222222",
		RouteEndLat:     -0.18,
		RouteEndLng:     -78.48,
		DropoffLat:      -0.18,
		DropoffLng:      -78.48,
		MaxDetourMeters: 500,
	})
	if st, ok := status.FromError(err); !ok || st.Code() != codes.InvalidArgument {
		t.Fatalf("expected codes.InvalidArgument, got %v", err)
	}
	if len(repo.evals) != 0 {
		t.Fatalf("expected 0 evaluations persisted on invalid input, got %d", len(repo.evals))
	}
}

func TestEvaluateDropoffProximity_StorageError(t *testing.T) {
	repo := &fakeRepo{err: errors.New("db down")}
	srv := New(repo)

	_, err := srv.EvaluateDropoffProximity(context.Background(), &routematcherv1.ProximityRequest{
		CorrelationId:   "11111111-1111-4111-8111-111111111111",
		RouteId:         "22222222-2222-4222-8222-222222222222",
		RouteEndLat:     -0.18,
		RouteEndLng:     -78.48,
		DropoffLat:      -0.18,
		DropoffLng:      -78.48,
		MaxDetourMeters: 500,
	})
	if st, ok := status.FromError(err); !ok || st.Code() != codes.Internal {
		t.Fatalf("expected codes.Internal, got %v", err)
	}
}
