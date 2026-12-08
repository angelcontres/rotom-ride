# Multi-stage Dockerfile para route-matcher-service (CBK-14..CBK-16)
FROM golang:1.26-alpine AS builder

WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download

COPY . .
RUN CGO_ENABLED=0 GOOS=linux go build -o /out/route-matcher-service ./cmd/server

FROM alpine:3.20
RUN adduser -D -u 10001 appuser
WORKDIR /app
COPY --from=builder /out/route-matcher-service /app/route-matcher-service
USER appuser

EXPOSE 9090
ENTRYPOINT ["/app/route-matcher-service"]
