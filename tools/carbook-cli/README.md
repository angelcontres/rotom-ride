# carbook-cli (Rust · Clap + Reqwest + Lapin)

Herramienta CLI voluntaria (`CBK-18` / `ADR-005`) para automatizar y verificar las pruebas `P01`–`P10`.

## Subcomandos

```bash
# P01 · Flujo exitoso completo (student-ana -> CONFIRMED)
cargo run -- run-happy-path

# P07 · Compensación real (student-luis -> CANCELLED_COMPENSATED)
cargo run -- run-compensation

# P04 · Entrega duplicada (mismo eventId x2)
cargo run -- inject-duplicate --passenger-id student-ana --amount-cents 100

# P06 · Mensaje permanente a DLQ
cargo run -- inject-dlq --malformed

# P09 · Verificación directa gRPC con grpcurl
cargo run -- check-grpc
```

## Pruebas unitarias

```bash
cargo test
```
