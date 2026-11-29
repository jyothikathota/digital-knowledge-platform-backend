# Restarts only the verified Auth Service. This script has not been run as part of this change.

$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Definition
Set-Location $ScriptDir
. (Join-Path $ScriptDir "platform-health.ps1")
. (Join-Path $ScriptDir "platform-process.ps1")
. (Join-Path $ScriptDir "platform-auth-restart.ps1")

$ServiceName = "auth-service"
$ServicePort = 8081
$ServiceJar = Join-Path $ScriptDir "auth-service\target\auth-service-1.0.0.jar"
$ServiceHealthUrl = "http://localhost:8081/api/auth/validate"
$EurekaRegistrationUrl = "http://localhost:8761/eureka/apps/AUTH-SERVICE"
$PidFile = Join-Path $ScriptDir ".platform-pids.json"
$LogsDir = Join-Path $ScriptDir "logs"
$TrackedProcesses = [ordered]@{}
$LaunchRecord = $null
$LaunchInfoPath = $null

function Wait-ForAuthServiceReadiness {
    param(
        [Parameter(Mandatory = $true)][int]$LauncherProcessId,
        [Parameter(Mandatory = $true)][object]$LauncherCreationDate,
        [ValidateRange(1, 180)][int]$TimeoutSeconds = 120
    )

    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    $expectedExecutablePath = $null
    $lastReason = "no verified Auth listener on port 8081"

    while ([DateTime]::UtcNow -lt $deadline) {
        $listenerIds = @(Get-PlatformPortListenerIds -Port $ServicePort)
        $launchedProcesses = @(Get-PlatformLaunchedServiceProcesses `
            -ServiceName $ServiceName `
            -Port $ServicePort `
            -LauncherProcessId $LauncherProcessId `
            -LauncherCreationDate $LauncherCreationDate `
            -ExpectedExecutablePath $expectedExecutablePath `
            -ProjectRoot $ScriptDir `
            -ListenerProcessIds $listenerIds)

        $portOwners = @($launchedProcesses | Where-Object { $_.IsPortOwner })
        if ($null -eq $expectedExecutablePath -and
            $listenerIds.Count -eq 1 -and
            $portOwners.Count -eq 1) {
            $expectedExecutablePath = [string]$portOwners[0].ProcessInfo.ExecutablePath
        }
        if ($listenerIds.Count -eq 1 -and $portOwners.Count -eq 1) {
            $owner = $portOwners[0]
            $identity = Get-PlatformProcessIdentity `
                -ServiceName $ServiceName `
                -ProcessId ([int]$owner.ProcessId) `
                -ProjectRoot $ScriptDir `
                -ExpectedExecutablePath $expectedExecutablePath
            $sameInstance = Test-PlatformSameProcessInstance `
                -Identity $identity `
                -ServiceName $ServiceName `
                -ProcessId ([int]$owner.ProcessId) `
                -CreationDate $owner.CreationDate

            if ($sameInstance) {
                $healthProbe = Invoke-PlatformHttpProbe -Uri $ServiceHealthUrl -TimeoutSeconds 3
                $eureka = Invoke-PlatformAuthEurekaProbe -Uri $EurekaRegistrationUrl -TimeoutSeconds 3
                $readiness = Test-PlatformAuthServiceReadiness `
                    -HealthProbe $healthProbe `
                    -ExpectedProcessId ([int]$owner.ProcessId) `
                    -ExpectedIdentityVerified $true `
                    -ListenerProcessIds $listenerIds `
                    -EurekaRegistration $eureka
                if ($readiness.IsReady) {
                    return [PSCustomObject]@{
                        ProcessId = [int]$owner.ProcessId
                        CreationDate = $identity.CreationDate
                        ExecutablePath = $identity.ProcessInfo.ExecutablePath
                    }
                }

                $healthStatus = if ($null -ne $healthProbe.StatusCode) {
                    "HTTP $($healthProbe.StatusCode)"
                } else {
                    "no HTTP response"
                }
                $lastReason = "$healthStatus; $($eureka.Reason)"
            } else {
                $lastReason = "Auth process identity changed during readiness verification"
            }
        } elseif ($listenerIds.Count -gt 0) {
            $lastReason = "port 8081 is not owned solely by the verified Auth process launched by this invocation"
        }

        Start-Sleep -Seconds 2
    }

    throw "Auth Service readiness timed out: $lastReason."
}

function Invoke-AuthLaunchRollback {
    if ($null -eq $LaunchRecord) {
        return
    }

    try {
        $rollback = Stop-PlatformLaunchedProcesses `
            -ServiceName $ServiceName `
            -Port $ServicePort `
            -LauncherProcessId $LaunchRecord.LauncherProcessId `
            -LauncherCreationDate $LaunchRecord.LauncherCreationDate `
            -ExpectedExecutablePath $LaunchRecord.ExpectedExecutablePath `
            -ProjectRoot $ScriptDir
        if ($rollback.FailedProcessIds.Count -gt 0 -or $rollback.SkippedProcessIds.Count -gt 0) {
            Write-Warning "A launched Auth process could not be safely rolled back; checking for a surviving verified process."
        } elseif ($rollback.StoppedProcessIds.Count -gt 0) {
            Write-Host "Rolled back the verified Auth process launched by this invocation."
        }
    } catch {
        Write-Warning "Auth rollback could not complete safely; checking for a surviving verified process."
    }

    if ($null -ne $LaunchRecord.LauncherProcess) {
        try {
            $null = $LaunchRecord.LauncherProcess.WaitForExit(5000)
        } catch {
            Write-Warning "Could not confirm Auth launcher exit before checking for surviving processes."
        }
    }

    try {
        $listenerIds = @(Get-PlatformPortListenerIds -Port $ServicePort)
        $survivingProcesses = @(Get-PlatformLaunchedServiceProcesses `
            -ServiceName $ServiceName `
            -Port $ServicePort `
            -LauncherProcessId $LaunchRecord.LauncherProcessId `
            -LauncherCreationDate $LaunchRecord.LauncherCreationDate `
            -ExpectedExecutablePath $LaunchRecord.ExpectedExecutablePath `
            -ProjectRoot $ScriptDir `
            -ListenerProcessIds $listenerIds)
        $preservation = Preserve-PlatformAuthProcessAfterRollback `
            -Path $PidFile `
            -ProjectRoot $ScriptDir `
            -SurvivingProcesses $survivingProcesses `
            -ListenerProcessIds $listenerIds
        if ($preservation.Tracked) {
            Write-Warning "Rollback left verified Auth PID $($preservation.ProcessId) running; its PID was recorded without changing other service entries."
        } elseif ($listenerIds.Count -gt 0 -or $survivingProcesses.Count -gt 0) {
            Write-Warning "An Auth-related process remains, but could not be safely recorded: $($preservation.Reason). Review port 8081 and the PID file."
        }
    } catch {
        Write-Warning "Could not verify or record a surviving Auth process after rollback. The PID file was not overwritten; inspect port 8081 before further action."
    }
}

try {
    if ([string]::IsNullOrWhiteSpace($env:JWT_SECRET) -or
        [System.Text.Encoding]::UTF8.GetByteCount($env:JWT_SECRET) -lt 32) {
        throw "JWT_SECRET must be configured with at least 32 UTF-8 bytes; its value is not displayed."
    }

    $demoCredentialNames = @(
        "DEMO_STUDENT_EMAIL",
        "DEMO_STUDENT_PASSWORD",
        "DEMO_INSTRUCTOR_EMAIL",
        "DEMO_INSTRUCTOR_PASSWORD",
        "DEMO_ADMIN_EMAIL",
        "DEMO_ADMIN_PASSWORD"
    )
    $hasAllDemoCredentials = $true
    foreach ($credentialName in $demoCredentialNames) {
        $credentialValue = [Environment]::GetEnvironmentVariable($credentialName, "Process")
        if ([string]::IsNullOrWhiteSpace($credentialValue)) {
            $hasAllDemoCredentials = $false
        }
    }
    if (-not $hasAllDemoCredentials) {
        throw "All configured demo credential variables must be present in this PowerShell session; values are not displayed."
    }

    $javaCommand = Get-Command java -ErrorAction SilentlyContinue
    if ($null -eq $javaCommand) {
        throw "Java is not available in PATH."
    }
    if (-not (Test-Path -LiteralPath $ServiceJar -PathType Leaf)) {
        throw "The Auth Service JAR does not exist: $ServiceJar"
    }
    if (-not (Test-Path -LiteralPath $LogsDir -PathType Container)) {
        New-Item -ItemType Directory -Path $LogsDir -Force | Out-Null
    }

    if (Test-Path -LiteralPath $PidFile -PathType Leaf) {
        $TrackedProcesses = Read-PlatformPidFile -Path $PidFile -ProjectRoot $ScriptDir
    }

    $existingListeners = @(Get-PlatformPortListenerIds -Port $ServicePort)
    if ($TrackedProcesses.Contains($ServiceName)) {
        if ($existingListeners.Count -ne 1 -or
            [int]$TrackedProcesses[$ServiceName] -ne [int]$existingListeners[0]) {
            throw "A verified Auth PID is tracked but is not the sole listener on port 8081; refusing to stop or replace it."
        }
    }
    if ($existingListeners.Count -gt 0) {
        if ($existingListeners.Count -ne 1) {
            throw "Port 8081 has multiple listeners; refusing to stop any process."
        }

        $stopResult = Stop-PlatformVerifiedServicePortOwner `
            -ServiceName $ServiceName `
            -Port $ServicePort `
            -ProjectRoot $ScriptDir
        if (-not $stopResult.Stopped) {
            throw "Refusing to stop the port 8081 listener: $($stopResult.Reason)."
        }
        Write-Host "Stopped verified Auth Service PID $($stopResult.ProcessId)."

        $releaseDeadline = [DateTime]::UtcNow.AddSeconds(15)
        do {
            $remainingListeners = @(Get-PlatformPortListenerIds -Port $ServicePort)
            if ($remainingListeners.Count -eq 0) {
                break
            }
            Start-Sleep -Seconds 1
        } while ([DateTime]::UtcNow -lt $releaseDeadline)
        if ($remainingListeners.Count -gt 0) {
            throw "Port 8081 did not become free after stopping the verified Auth process; no other listener was terminated."
        }

        if (Test-Path -LiteralPath $PidFile -PathType Leaf) {
            $TrackedProcesses = Remove-PlatformAuthPidTracking `
                -Path $PidFile `
                -ProjectRoot $ScriptDir
        }
    } elseif ($TrackedProcesses.Contains($ServiceName)) {
        throw "A verified Auth PID is tracked but port 8081 has no listener; refusing to start a duplicate."
    }

    if ((Get-PlatformPortListenerIds -Port $ServicePort).Count -ne 0) {
        throw "Port 8081 became occupied before Auth launch; no listener was terminated."
    }

    Write-Host "Launching only Auth Service with the dev profile; inherited credentials remain hidden."
    $childScriptPath = Join-Path $ScriptDir "run-auth-service-child.ps1"
    $powershellPath = Join-Path $PSHOME "powershell.exe"
    if (-not (Test-Path -LiteralPath $childScriptPath -PathType Leaf) -or
        -not (Test-Path -LiteralPath $powershellPath -PathType Leaf)) {
        throw "The isolated Auth child launcher or Windows PowerShell executable is unavailable."
    }
    $stdoutPath = Join-Path $LogsDir "auth-service.log"
    $stderrPath = Join-Path $LogsDir "auth-service.err.log"
    $launcherStdoutPath = Join-Path $LogsDir "auth-service-launcher.log"
    $launcherStderrPath = Join-Path $LogsDir "auth-service-launcher.err.log"
    $LaunchInfoPath = Join-Path $LogsDir (
        "auth-service-launcher-" + [guid]::NewGuid().ToString("N") + ".json"
    )
    $launcherArguments = @(
        "-NoProfile",
        "-NonInteractive",
        "-File",
        "`"$childScriptPath`"",
        "-JavaPath",
        "`"$($javaCommand.Source)`"",
        "-JarPath",
        "`"$ServiceJar`"",
        "-WorkingDirectory",
        "`"$ScriptDir`"",
        "-StandardOutputPath",
        "`"$stdoutPath`"",
        "-StandardErrorPath",
        "`"$stderrPath`"",
        "-LauncherInfoPath",
        "`"$LaunchInfoPath`""
    )
    $launcherProcess = Start-Process `
        -FilePath $powershellPath `
        -ArgumentList $launcherArguments `
        -WorkingDirectory $ScriptDir `
        -RedirectStandardOutput $launcherStdoutPath `
        -RedirectStandardError $launcherStderrPath `
        -NoNewWindow `
        -PassThru

    $wrapperIdentity = Get-PlatformProcessIdentity `
        -ServiceName $ServiceName `
        -ProcessId $launcherProcess.Id `
        -ProjectRoot $ScriptDir
    $wrapperCreationDate = $wrapperIdentity.CreationDate
    if ($null -eq $wrapperCreationDate) {
        try {
            $wrapperCreationDate = $launcherProcess.StartTime
        } catch {
            $wrapperCreationDate = $null
        }
    }
    $LaunchRecord = [PSCustomObject]@{
        LauncherProcessId = [int]$launcherProcess.Id
        LauncherCreationDate = $wrapperCreationDate
        ExpectedExecutablePath = $null
        LauncherProcess = $launcherProcess
    }
    if ($null -eq $wrapperCreationDate) {
        throw "Could not capture the isolated Auth launcher creation time."
    }

    $launcherMetadata = $null
    $metadataDeadline = [DateTime]::UtcNow.AddSeconds(15)
    while ([DateTime]::UtcNow -lt $metadataDeadline) {
        if (Test-Path -LiteralPath $LaunchInfoPath -PathType Leaf) {
            $metadataContent = [System.IO.File]::ReadAllText($LaunchInfoPath)
            $launcherMetadata = ConvertFrom-PlatformAuthLauncherMetadata -Content $metadataContent
            break
        }
        if ($launcherProcess.HasExited) {
            break
        }
        Start-Sleep -Milliseconds 200
    }
    if ($null -eq $launcherMetadata) {
        throw "The Auth child did not publish its Java process identity; no unverified process will be tracked."
    }

    $javaLauncherIdentity = Get-PlatformProcessIdentity `
        -ServiceName $ServiceName `
        -ProcessId $launcherMetadata.ProcessId `
        -ProjectRoot $ScriptDir
    if ($null -ne $javaLauncherIdentity.ProcessInfo -and
        (-not $javaLauncherIdentity.Matches -or
            (ConvertTo-PlatformUtcDateTime $javaLauncherIdentity.CreationDate) -ne
            $launcherMetadata.CreationDate)) {
        throw "The Auth child Java launcher PID was reused or failed identity verification."
    }
    $LaunchRecord.LauncherProcessId = [int]$launcherMetadata.ProcessId
    $LaunchRecord.LauncherCreationDate = $launcherMetadata.CreationDate
    Remove-Item -LiteralPath $LaunchInfoPath -Force -ErrorAction Stop
    $LaunchInfoPath = $null

    $readyProcess = Wait-ForAuthServiceReadiness `
        -LauncherProcessId ([int]$LaunchRecord.LauncherProcessId) `
        -LauncherCreationDate $LaunchRecord.LauncherCreationDate `
        -TimeoutSeconds 120
    $LaunchRecord.ExpectedExecutablePath = $readyProcess.ExecutablePath

    $finalListeners = @(Get-PlatformPortListenerIds -Port $ServicePort)
    $finalIdentity = Get-PlatformProcessIdentity `
        -ServiceName $ServiceName `
        -ProcessId $readyProcess.ProcessId `
        -ProjectRoot $ScriptDir `
        -ExpectedExecutablePath $readyProcess.ExecutablePath
    if ($finalListeners.Count -ne 1 -or
        [int]$finalListeners[0] -ne [int]$readyProcess.ProcessId -or
        -not (Test-PlatformSameProcessInstance `
            -Identity $finalIdentity `
            -ServiceName $ServiceName `
            -ProcessId $readyProcess.ProcessId `
            -CreationDate $readyProcess.CreationDate)) {
        throw "Auth process identity or sole port ownership changed before PID tracking."
    }

    $null = Save-VerifiedPlatformAuthPidTracking `
        -Path $PidFile `
        -ProjectRoot $ScriptDir `
        -ProcessId ([int]$readyProcess.ProcessId)
    Write-Host "Auth Service is HTTP healthy and registered with Eureka (PID $($readyProcess.ProcessId)); demo login is enabled for dev."
} catch {
    $failureMessage = $_.Exception.Message
    Invoke-AuthLaunchRollback
    if ($null -ne $LaunchInfoPath) {
        foreach ($metadataFile in @($LaunchInfoPath, ($LaunchInfoPath + ".tmp"))) {
            if (Test-Path -LiteralPath $metadataFile -PathType Leaf) {
                Remove-Item -LiteralPath $metadataFile -Force -ErrorAction SilentlyContinue
            }
        }
    }
    Write-Error "Auth-only restart failed: $failureMessage"
    exit 1
}
