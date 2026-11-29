# ==============================================================================
# Knowledge Commons - Digital Knowledge Platform Shutdown Script
# Stops only verified Knowledge Commons service processes.
# ==============================================================================

[CmdletBinding()]
param(
    [switch]$IncludeFrontend
)

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Definition
Set-Location $ScriptDir
. (Join-Path $ScriptDir "platform-process.ps1")

$PidFile = Join-Path $ScriptDir ".platform-pids.json"
$BackendPorts = @(8761, 8000, 8081, 8082, 8083, 8084)
$PortsToCheck = if ($IncludeFrontend) { $BackendPorts + 5173 } else { $BackendPorts }
$Definitions = Get-PlatformServiceDefinitions -ProjectRoot $ScriptDir
$tracked = [ordered]@{}
$pidFileReadable = $false

Write-Host ""
Write-Host "======================================================================" -ForegroundColor Yellow
Write-Host "  Stopping Digital Knowledge Platform Services" -ForegroundColor Yellow
Write-Host "======================================================================" -ForegroundColor Yellow

if (Test-Path -LiteralPath $PidFile -PathType Leaf) {
    try {
        $tracked = Read-PlatformPidFile -Path $PidFile -ProjectRoot $ScriptDir
        $pidFileReadable = $true
    } catch {
        Write-Warning "PID file could not be validated and will not be modified: $($_.Exception.Message)"
    }
}

$candidates = @()
foreach ($serviceName in $Definitions.Keys) {
    if ($serviceName -eq "frontend" -and -not $IncludeFrontend) {
        continue
    }

    if ($tracked.Contains($serviceName)) {
        $candidates += [PSCustomObject]@{
            ServiceName = $serviceName
            ProcessId = [int]$tracked[$serviceName]
            Source = "PID file"
        }
    }

    $port = [int]$Definitions[$serviceName].Port
    if ($PortsToCheck -contains $port) {
        foreach ($listenerId in @(Get-PlatformPortListenerIds -Port $port)) {
            $candidates += [PSCustomObject]@{
                ServiceName = $serviceName
                ProcessId = [int]$listenerId
                Source = "port $port"
            }
        }
    }
}

$seen = @{}
$verifiedCandidates = @(Get-VerifiedPlatformProcesses `
    -Candidates $candidates `
    -ProjectRoot $ScriptDir)
foreach ($verifiedCandidate in $verifiedCandidates) {
    $key = "$($verifiedCandidate.ServiceName):$($verifiedCandidate.ProcessId)"
    if ($seen.ContainsKey($key)) {
        continue
    }
    $seen[$key] = $true

    $candidate = $candidates |
        Where-Object {
            $_.ServiceName -eq $verifiedCandidate.ServiceName -and
            [int]$_.ProcessId -eq [int]$verifiedCandidate.ProcessId
        } |
        Select-Object -First 1
    $identity = Get-PlatformProcessIdentity `
        -ServiceName $verifiedCandidate.ServiceName `
        -ProcessId $verifiedCandidate.ProcessId `
        -ProjectRoot $ScriptDir
    try {
        if (-not $identity.Matches) {
            Write-Warning "Ignoring $($candidate.Source) PID $($candidate.ProcessId) for $($candidate.ServiceName): $($identity.Reason)."
            continue
        }
        $processObject = Get-Process -Id $verifiedCandidate.ProcessId -ErrorAction Stop
        $confirmedIdentity = Get-PlatformProcessIdentity `
            -ServiceName $verifiedCandidate.ServiceName `
            -ProcessId $verifiedCandidate.ProcessId `
            -ProjectRoot $ScriptDir
        if (-not $confirmedIdentity.Matches -or
            [string]$confirmedIdentity.CreationDate -ne [string]$identity.CreationDate) {
            Write-Warning "Ignoring PID $($verifiedCandidate.ProcessId) for $($verifiedCandidate.ServiceName): process identity changed during validation."
            continue
        }

        Write-Host " Stopping verified $($verifiedCandidate.ServiceName) (PID $($verifiedCandidate.ProcessId), found via $($candidate.Source))..." -ForegroundColor Yellow
        Stop-Process -InputObject $processObject -Force -ErrorAction Stop
        Write-Host " [STOPPED] $($verifiedCandidate.ServiceName) (PID $($verifiedCandidate.ProcessId))" -ForegroundColor Green
    } catch {
        Write-Warning "Could not stop verified $($verifiedCandidate.ServiceName) PID $($verifiedCandidate.ProcessId): $($_.Exception.Message)"
    }
}

if ($pidFileReadable) {
    $remaining = [ordered]@{}
    if (-not $IncludeFrontend -and $tracked.Contains("frontend")) {
        $remaining["frontend"] = [int]$tracked["frontend"]
    }
    try {
        Write-PlatformPidFile -Path $PidFile -Processes $remaining
    } catch {
        Write-Warning "Could not safely update PID tracking file: $($_.Exception.Message)"
    }
}

Start-Sleep -Seconds 1
Write-Host ""
Write-Host "Verifying selected platform ports:" -ForegroundColor Cyan
$allReleased = $true
foreach ($port in $PortsToCheck) {
    $listenerIds = @(Get-PlatformPortListenerIds -Port $port)
    if ($listenerIds.Count -gt 0) {
        $serviceName = ($Definitions.GetEnumerator() |
            Where-Object { $_.Value.Port -eq $port } |
            Select-Object -First 1).Key
        $verifiedListeners = @(Get-VerifiedPlatformProcesses `
            -Candidates @($listenerIds | ForEach-Object {
                [PSCustomObject]@{ ServiceName = $serviceName; ProcessId = [int]$_ }
            }) `
            -ProjectRoot $ScriptDir)
        if ($verifiedListeners.Count -gt 0) {
            Write-Host " [STILL LISTENING] Port $port (verified Knowledge Commons PID(s): $($verifiedListeners.ProcessId -join ', '))" -ForegroundColor Red
        } else {
            Write-Host " [PRESERVED] Port $port has unrelated listener(s): $($listenerIds -join ', ')" -ForegroundColor Gray
        }
        $allReleased = $false
    } else {
        Write-Host " [RELEASED] Port $port" -ForegroundColor Green
    }
}

Write-Host "======================================================================" -ForegroundColor Yellow
if ($allReleased) {
    Write-Host "  Selected ports are no longer listening." -ForegroundColor Green
} else {
    Write-Host "  Some selected ports remain occupied; unrelated processes were preserved." -ForegroundColor Yellow
}
Write-Host "======================================================================" -ForegroundColor Yellow
