# ==============================================================================
# Knowledge Commons - Digital Knowledge Platform Status Check Script
# Displays listener identity and actual HTTP readiness for every component.
# ==============================================================================

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Definition
. (Join-Path $ScriptDir "platform-health.ps1")
. (Join-Path $ScriptDir "platform-process.ps1")

$PidFile = Join-Path $ScriptDir ".platform-pids.json"
$Services = @(
    @{ Name = "Eureka Discovery"; ServiceName = "discovery-server"; Port = 8761; Url = "http://localhost:8761/eureka/apps" },
    @{ Name = "API Gateway"; ServiceName = "api-gateway"; Port = 8000; Url = "http://localhost:8000/actuator/health" },
    @{ Name = "Auth Service"; ServiceName = "auth-service"; Port = 8081; Url = "http://localhost:8081/api/auth/validate" },
    @{ Name = "Content Service"; ServiceName = "content-service"; Port = 8082; Url = "http://localhost:8082/api/content/health" },
    @{ Name = "Access Service"; ServiceName = "access-service"; Port = 8083; Url = "http://localhost:8083/actuator/health" },
    @{ Name = "Usage Service"; ServiceName = "usage-service"; Port = 8084; Url = "http://localhost:8084/actuator/health" },
    @{ Name = "Frontend (Vite)"; ServiceName = "frontend"; Port = 5173; Url = "http://localhost:5173" }
)

$tracked = [ordered]@{}
if (Test-Path -LiteralPath $PidFile -PathType Leaf) {
    try {
        $tracked = Read-PlatformPidFile -Path $PidFile -ProjectRoot $ScriptDir
    } catch {
        Write-Warning "PID file could not be validated; it was not used: $($_.Exception.Message)"
    }
}

Write-Host ""
Write-Host "======================================================================" -ForegroundColor Cyan
Write-Host "  Digital Knowledge Platform - Process and HTTP Readiness" -ForegroundColor Cyan
Write-Host "======================================================================" -ForegroundColor Cyan

$results = @()
foreach ($service in $Services) {
    $listenerIds = @(Get-PlatformPortListenerIds -Port $service.Port)
    $verified = @(Get-VerifiedPlatformProcesses `
        -Candidates @($listenerIds | ForEach-Object {
            [PSCustomObject]@{
                ServiceName = $service.ServiceName
                ProcessId = [int]$_
            }
        }) `
        -ProjectRoot $ScriptDir)
    $probe = Invoke-PlatformHttpProbe -Uri $service.Url -TimeoutSeconds 2
    $httpStatus = if ($null -ne $probe.StatusCode) {
        "$($probe.StatusCode) $($probe.StatusDescription)"
    } else {
        "NO RESPONSE ($($probe.ErrorCategory))"
    }
    $isListening = $listenerIds.Count -gt 0
    $hasUnexpectedListener = $isListening -and $verified.Count -ne $listenerIds.Count
    $isHealthy = $probe.IsHealthy -and $verified.Count -gt 0 -and -not $hasUnexpectedListener
    if ($isHealthy) {
        $serviceStatus = "HEALTHY"
    } elseif ($hasUnexpectedListener) {
        $serviceStatus = "UNEXPECTED LISTENER"
    } elseif ($isListening) {
        $serviceStatus = "UNHEALTHY"
    } else {
        $serviceStatus = "DOWN"
    }

    $trackedPid = if ($tracked.Contains($service.ServiceName)) {
        "PID $($tracked[$service.ServiceName])"
    } else {
        "NONE"
    }
    $results += [PSCustomObject]@{
        Component = $service.Name
        Port = $service.Port
        Listening = if ($isListening) { "YES" } else { "NO" }
        ListenerPID = if ($listenerIds.Count -gt 0) { $listenerIds -join ", " } else { "-" }
        Identity = if ($hasUnexpectedListener) { "UNEXPECTED" } elseif ($verified.Count -gt 0) { "VERIFIED" } else { "UNVERIFIED" }
        TrackedPID = $trackedPid
        HTTP_Status = $httpStatus
        HTTP_Healthy = if ($probe.IsHealthy) { "YES" } else { "NO" }
        Status = $serviceStatus
        Latency = "$($probe.LatencyMs)ms"
        URL = $service.Url
    }
}

$results | Format-Table -AutoSize
Write-Host "======================================================================" -ForegroundColor Cyan

if (@($results | Where-Object { $_.Status -ne "HEALTHY" }).Count -gt 0) {
    exit 1
}
