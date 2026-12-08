# CBK-23 · Verificación reproducible de P09 (Java -> Go gRPC) y P10 (Fallo Go y recuperación)
# Requisitos: stack corriendo (`docker compose --env-file .env.example --profile app up -d --build`)
[CmdletBinding()]
param(
    [string]$GatewayUrl = "http://localhost:8080",
    [string]$GrpcTarget = "localhost:9090"
)

$ErrorActionPreference = "Stop"

function Invoke-Api {
    param(
        [string]$Method,
        [string]$Url,
        [object]$Body = $null
    )
    $req = [System.Net.HttpWebRequest]::Create($Url)
    $req.Method = $Method
    $req.ContentType = "application/json"
    $req.Timeout = 10000
    if ($null -ne $Body) {
        $json = ($Body | ConvertTo-Json -Depth 10 -Compress)
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($json)
        $req.ContentLength = $bytes.Length
        $stream = $req.GetRequestStream()
        $stream.Write($bytes, 0, $bytes.Length)
        $stream.Close()
    }
    try {
        $resp = [System.Net.HttpWebResponse]$req.GetResponse()
        $code = [int]$resp.StatusCode
        $reader = New-Object System.IO.StreamReader($resp.GetResponseStream())
        $raw = $reader.ReadToEnd()
        $resp.Close()
    } catch [System.Net.WebException] {
        $resp = [System.Net.HttpWebResponse]$_.Exception.Response
        if ($null -eq $resp) { throw }
        $code = [int]$resp.StatusCode
        $reader = New-Object System.IO.StreamReader($resp.GetResponseStream())
        $raw = $reader.ReadToEnd()
        $resp.Close()
    }
    $parsed = $null
    if (-not [string]::IsNullOrWhiteSpace($raw)) {
        try { $parsed = $raw | ConvertFrom-Json } catch { $parsed = $raw }
    }
    return [pscustomobject]@{ StatusCode = $code; Body = $parsed; Raw = $raw }
}

function Invoke-Grpcurl {
    param([string]$PayloadJson)
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $localGrpcurl = Get-Command grpcurl -ErrorAction SilentlyContinue
        if ($localGrpcurl) {
            $out = $PayloadJson | & grpcurl -plaintext -d "@" $GrpcTarget routematcher.v1.RouteMatcherService/EvaluateDropoffProximity 2>&1
            if ($LASTEXITCODE -ne 0) { throw "grpcurl falló ($LASTEXITCODE): $out" }
            return $out
        }
        $targetInNet = $GrpcTarget -replace "^localhost:", "route-matcher-service:" -replace "^127\.0\.0\.1:", "route-matcher-service:"
        $out = $PayloadJson | & docker run --rm -i --network carbook_carbook-net fullstorydev/grpcurl:latest -plaintext -d "@" $targetInNet routematcher.v1.RouteMatcherService/EvaluateDropoffProximity 2>&1
        if ($LASTEXITCODE -ne 0) { throw "docker grpcurl falló ($LASTEXITCODE): $out" }
        return ($out | Where-Object { $_ -notmatch "^Unable to find image|^latest: Pulling|^Status: Downloaded|^[a-f0-9]+: (Pulling|Downloading|Extracting|Pull complete|Download complete|Waiting|Verifying)" })
    } finally {
        $ErrorActionPreference = $prevEap
    }
}

Write-Host "=== 0. Esperando disponibilidad de api-gateway ===" -ForegroundColor Cyan
$ready = $false
for ($i = 0; $i -lt 45; $i++) {
    try {
        $probe = Invoke-Api -Method "GET" -Url "$GatewayUrl/api/v1/routes"
        if ($probe.StatusCode -eq 200) { $ready = $true; break }
    } catch {}
    Start-Sleep -Seconds 2
}
if (-not $ready) { throw "api-gateway no respondió 200 en GET /api/v1/routes tras 90s" }

Write-Host "`n=== P09-A · Verificación directa gRPC (grpcurl) ===" -ForegroundColor Cyan
$corrDirect = [guid]::NewGuid().ToString()
$routeDirect = [guid]::NewGuid().ToString()

$grpcWithin = (@{
    correlation_id = $corrDirect
    route_id = $routeDirect
    route_end_lat = -0.180653
    route_end_lng = -78.484863
    dropoff_lat = -0.181500
    dropoff_lng = -78.484863
    max_detour_meters = 500
} | ConvertTo-Json -Compress)
Write-Host "-> Within range:"
Invoke-Grpcurl -PayloadJson $grpcWithin | Out-Host

$grpcOut = (@{
    correlation_id = $corrDirect
    route_id = $routeDirect
    route_end_lat = -0.180653
    route_end_lng = -78.484863
    dropoff_lat = -0.230653
    dropoff_lng = -78.484863
    max_detour_meters = 500
} | ConvertTo-Json -Compress)
Write-Host "-> Out of range:"
Invoke-Grpcurl -PayloadJson $grpcOut | Out-Host

Write-Host "`n=== P09-B · Flujo real Java -> Go vía Gateway ===" -ForegroundColor Cyan
$routeRes = Invoke-Api -Method "POST" -Url "$GatewayUrl/api/v1/routes" -Body @{
    driverId = "driver-mateo"
    driverName = "Mateo"
    vehicleLabel = "Kia Picanto Gris"
    originName = "Campus Central"
    destinationName = "Parque La Carolina"
    waypoints = @(
        @{ name = "Campus Central"; lat = -0.198; lng = -78.498 },
        @{ name = "Parque La Carolina"; lat = -0.180653; lng = -78.484863 }
    )
    endLat = -0.180653
    endLng = -78.484863
    maxDetourMeters = 500
    contributionCents = 100
    totalSeats = 3
    departureTime = "17:30"
}
if ($routeRes.StatusCode -ne 201) { throw "Error creando ruta: $($routeRes.StatusCode) $($routeRes.Raw)" }
$routeId = $routeRes.Body.id
Write-Host "Ruta creada: $routeId (availableSeats=$($routeRes.Body.availableSeats))"

$reqOk = Invoke-Api -Method "POST" -Url "$GatewayUrl/api/v1/ride-requests" -Body @{
    routeId = $routeId
    passengerId = "student-ana"
    dropoffLat = -0.181500
    dropoffLng = -78.484863
    simulateTransientError = $false
    simulatePermanentError = $false
}
Write-Host "Solicitud dentro de rango -> HTTP $($reqOk.StatusCode): $($reqOk.Raw)"
if ($reqOk.StatusCode -ne 202) { throw "Se esperaba 202 en P09 dentro de rango" }
$okReqId = $reqOk.Body.requestId

$finalStatus = ""
for ($i = 0; $i -lt 20; $i++) {
    Start-Sleep -Milliseconds 600
    $poll = Invoke-Api -Method "GET" -Url "$GatewayUrl/api/v1/ride-requests/$okReqId"
    $finalStatus = $poll.Body.status
    if ($finalStatus -eq "CONFIRMED") { break }
}
Write-Host "Estado final solicitud P09 ($okReqId): $finalStatus"
if ($finalStatus -ne "CONFIRMED") { throw "Se esperaba CONFIRMED, obtenido $finalStatus" }

$reqFar = Invoke-Api -Method "POST" -Url "$GatewayUrl/api/v1/ride-requests" -Body @{
    routeId = $routeId
    passengerId = "student-ana"
    dropoffLat = -0.230653
    dropoffLng = -78.484863
    simulateTransientError = $false
    simulatePermanentError = $false
}
Write-Host "Solicitud fuera de rango -> HTTP $($reqFar.StatusCode): $($reqFar.Raw)"
if ($reqFar.StatusCode -ne 422) { throw "Se esperaba 422 en P09 fuera de rango" }

Write-Host "`n=== P09-C · Persistencia en PostgreSQL (geo_schema) ===" -ForegroundColor Cyan
docker compose --env-file .env.example exec -T postgres psql -U postgres -d carbook -c "SELECT id, correlation_id, route_id, round(distance_meters::numeric, 2) AS distance_m, is_within_range FROM geo_schema.proximity_evaluations ORDER BY evaluated_at DESC LIMIT 5;"
docker compose --env-file .env.example exec -T postgres psql -U postgres -d carbook -c "SELECT request_id, correlation_id, passenger_id, status FROM geo_schema.confirmed_dropoffs ORDER BY updated_at DESC LIMIT 5;"

Write-Host "`n=== P10 · Caída de route-matcher-service (Go), 503 y recuperación ===" -ForegroundColor Cyan
$routesBefore = (Invoke-Api -Method "GET" -Url "$GatewayUrl/api/v1/routes").Body | Where-Object { $_.id -eq $routeId }
$seatsBefore = $routesBefore.availableSeats
Write-Host "Cupos antes de detener Go: $seatsBefore"

docker compose --env-file .env.example --profile app stop route-matcher-service | Out-Null

$reqDown = Invoke-Api -Method "POST" -Url "$GatewayUrl/api/v1/ride-requests" -Body @{
    routeId = $routeId
    passengerId = "student-ana"
    dropoffLat = -0.181500
    dropoffLng = -78.484863
    simulateTransientError = $false
    simulatePermanentError = $false
}
Write-Host "Solicitud con Go detenido -> HTTP $($reqDown.StatusCode): $($reqDown.Raw)"
if ($reqDown.StatusCode -ne 503) { throw "Se esperaba HTTP 503 cuando Go está detenido" }

$routesAfter = (Invoke-Api -Method "GET" -Url "$GatewayUrl/api/v1/routes").Body | Where-Object { $_.id -eq $routeId }
$seatsAfter = $routesAfter.availableSeats
Write-Host "Cupos después del fallo 503: $seatsAfter (intacto: $($seatsBefore -eq $seatsAfter))"
if ($seatsAfter -ne $seatsBefore) { throw "Los cupos cambiaron tras fallo de Go ($seatsBefore -> $seatsAfter)" }

docker compose --env-file .env.example exec -T postgres psql -U postgres -d carbook -c "SELECT id, correlation_id, status, failure_reason FROM rides_schema.ride_requests WHERE route_id = '$routeId' ORDER BY created_at DESC;"

Write-Host "`nReiniciando route-matcher-service..." -ForegroundColor Cyan
docker compose --env-file .env.example --profile app start route-matcher-service | Out-Null
Start-Sleep -Seconds 5

$reqRecovered = $null
for ($attempt = 1; $attempt -le 5; $attempt++) {
    $reqRecovered = Invoke-Api -Method "POST" -Url "$GatewayUrl/api/v1/ride-requests" -Body @{
        routeId = $routeId
        passengerId = "student-ana"
        dropoffLat = -0.181500
        dropoffLng = -78.484863
        simulateTransientError = $false
        simulatePermanentError = $false
    }
    if ($reqRecovered.StatusCode -eq 202) { break }
    Write-Host "Reintento $attempt esperando recuperación/CircuitBreaker ($($reqRecovered.StatusCode))..."
    Start-Sleep -Seconds 5
}
Write-Host "Solicitud tras reiniciar Go -> HTTP $($reqRecovered.StatusCode): $($reqRecovered.Raw)"
if ($reqRecovered.StatusCode -ne 202) { throw "No se recuperó tras reiniciar Go" }

$recReqId = $reqRecovered.Body.requestId
$recStatus = ""
for ($i = 0; $i -lt 20; $i++) {
    Start-Sleep -Milliseconds 600
    $poll = Invoke-Api -Method "GET" -Url "$GatewayUrl/api/v1/ride-requests/$recReqId"
    $recStatus = $poll.Body.status
    if ($recStatus -eq "CONFIRMED") { break }
}
Write-Host "Estado final tras recuperación ($recReqId): $recStatus"
if ($recStatus -ne "CONFIRMED") { throw "Se esperaba CONFIRMED tras recuperación, obtenido $recStatus" }

Write-Host "`n=== Logs relevantes (rides-service y route-matcher-service) ===" -ForegroundColor Cyan
docker compose --env-file .env.example --profile app logs --tail=25 route-matcher-service
docker compose --env-file .env.example --profile app logs --tail=25 rides-service
Write-Host "`nP09 y P10 completadas con éxito." -ForegroundColor Green
