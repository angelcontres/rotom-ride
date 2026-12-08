#!/usr/bin/env bash
# CBK-04 · Regenera los stubs gRPC desde proto/route_matcher.proto.
# Requiere: protoc en PATH (o $PROTOC) y Go. Java se genera con Maven.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PROTOC="${PROTOC:-protoc}"

go install google.golang.org/protobuf/cmd/protoc-gen-go@v1.36.6
go install google.golang.org/grpc/cmd/protoc-gen-go-grpc@v1.6.2
PLUGIN_DIR="$(go env GOPATH)/bin"

cd "$ROOT/services/route-matcher-service"
"$PROTOC" -I "$ROOT/proto" \
    --plugin=protoc-gen-go="$PLUGIN_DIR/protoc-gen-go" \
    --go_out=. \
    --go_opt=module=carbook/route-matcher-service \
    --plugin=protoc-gen-go-grpc="$PLUGIN_DIR/protoc-gen-go-grpc" \
    --go-grpc_out=. \
    --go-grpc_opt=module=carbook/route-matcher-service \
    route_matcher.proto
go mod tidy

# Java: el protobuf-maven-plugin de rides-service genera y compila los stubs.
mvn -f "$ROOT/services/rides-service/pom.xml" test
