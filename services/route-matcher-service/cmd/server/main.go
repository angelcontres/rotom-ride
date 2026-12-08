package main

import (
	"context"
	"fmt"
	"log"
	"net"
	"os/signal"
	"syscall"
	"time"

	routematcherv1 "carbook/route-matcher-service/gen/routematcher/v1"
	"carbook/route-matcher-service/internal/config"
	"carbook/route-matcher-service/internal/grpcserver"
	"carbook/route-matcher-service/internal/messaging"
	"carbook/route-matcher-service/internal/storage"
	"github.com/jackc/pgx/v5/pgxpool"
	"google.golang.org/grpc"
	"google.golang.org/grpc/reflection"
)

func main() {
	cfg := config.Load()
	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()

	pool, err := connectPostgresWithRetry(ctx, cfg.PostgresDSN(), 15, 2*time.Second)
	if err != nil {
		log.Fatalf("failed to connect to PostgreSQL: %v", err)
	}
	defer pool.Close()

	repo := storage.NewPostgresRepository(pool)
	if err := repo.EnsureSchema(ctx); err != nil {
		log.Fatalf("failed to initialize geo_schema: %v", err)
	}

	if cfg.ConsumerEnabled {
		consumer := messaging.NewConsumer(repo, cfg.RabbitMQURL(), cfg.RabbitMQExchange, cfg.ConsumerPrefetch)
		go consumer.Run(ctx)
	}

	addr := fmt.Sprintf(":%d", cfg.GRPCPort)
	lis, err := net.Listen("tcp", addr)
	if err != nil {
		log.Fatalf("failed to listen on %s: %v", addr, err)
	}

	grpcServer := grpc.NewServer()
	routematcherv1.RegisterRouteMatcherServiceServer(grpcServer, grpcserver.New(repo))
	reflection.Register(grpcServer)

	go func() {
		<-ctx.Done()
		log.Println("shutting down route-matcher-service gRPC server")
		grpcServer.GracefulStop()
	}()

	log.Printf("route-matcher-service gRPC listening on %s", addr)
	if err := grpcServer.Serve(lis); err != nil {
		log.Fatalf("gRPC serve failed: %v", err)
	}
}

func connectPostgresWithRetry(ctx context.Context, dsn string, attempts int, delay time.Duration) (*pgxpool.Pool, error) {
	var lastErr error
	for i := 1; i <= attempts; i++ {
		pool, err := pgxpool.New(ctx, dsn)
		if err == nil {
			pingCtx, cancel := context.WithTimeout(ctx, 3*time.Second)
			pingErr := pool.Ping(pingCtx)
			cancel()
			if pingErr == nil {
				return pool, nil
			}
			pool.Close()
			lastErr = pingErr
		} else {
			lastErr = err
		}
		log.Printf("waiting for PostgreSQL (%d/%d): %v", i, attempts, lastErr)
		select {
		case <-ctx.Done():
			return nil, ctx.Err()
		case <-time.After(delay):
		}
	}
	return nil, lastErr
}
