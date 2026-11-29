$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $ProjectRoot "platform-health.ps1")
. (Join-Path $ProjectRoot "platform-process.ps1")
. (Join-Path $ProjectRoot "platform-auth-restart.ps1")

function Assert-True {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) {
        throw "Assertion failed: $Message"
    }
}

$definitions = Get-PlatformServiceDefinitions -ProjectRoot $ProjectRoot
$mockAuthProcess = [PSCustomObject]@{
    ProcessId = 41001
    ParentProcessId = 41000
    ExecutablePath = "C:\Program Files\Java\bin\java.exe"
    CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["auth-service"].JarPath)`" --spring.profiles.active=dev"
    CreationDate = "2026-02-01T10:00:01Z"
}
$mockAuthLookup = {
    param($ProcessId)
    if ([int]$ProcessId -eq 41001) { $mockAuthProcess } else { $null }
}
$mockListenerLookup = { param($Port) @(41001) }
$stoppedProcessIds = New-Object System.Collections.ArrayList
$mockStopProcess = {
    param($ProcessId, $ProcessInfo)
    $stoppedProcessIds.Add([int]$ProcessId) | Out-Null
}

$verifiedStop = Stop-PlatformVerifiedServicePortOwner `
    -ServiceName "auth-service" `
    -Port 8081 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockAuthLookup `
    -ListenerLookup $mockListenerLookup `
    -StopProcess $mockStopProcess
Assert-True ($verifiedStop.Stopped -and $stoppedProcessIds.Count -eq 1 -and $stoppedProcessIds[0] -eq 41001) `
    "Only the verified Auth JAR that is the sole 8081 listener may be selected to stop."

$unrelatedProcess = [PSCustomObject]@{
    ProcessId = 41002
    ParentProcessId = 41000
    ExecutablePath = "C:\Program Files\Java\bin\java.exe"
    CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"C:\other\auth-service.jar`""
    CreationDate = "2026-02-01T10:00:02Z"
}
$unrelatedStop = Stop-PlatformVerifiedServicePortOwner `
    -ServiceName "auth-service" `
    -Port 8081 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup { param($ProcessId) $unrelatedProcess } `
    -ListenerLookup { param($Port) @(41002) } `
    -StopProcess $mockStopProcess
Assert-True (-not $unrelatedStop.Stopped -and $stoppedProcessIds.Count -eq 1) `
    "An unrelated Java listener must never be stopped."

$multipleListeners = Stop-PlatformVerifiedServicePortOwner `
    -ServiceName "auth-service" `
    -Port 8081 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockAuthLookup `
    -ListenerLookup { param($Port) @(41001, 41002) } `
    -StopProcess $mockStopProcess
Assert-True (-not $multipleListeners.Stopped -and $stoppedProcessIds.Count -eq 1) `
    "Multiple listeners on the Auth port must block stopping."

$lookupState = @{ Count = 0 }
$reusedPidLookup = {
    param($ProcessId)
    $lookupState.Count++
    if ($lookupState.Count -eq 1) {
        $mockAuthProcess
    } else {
        [PSCustomObject]@{
            ProcessId = 41001
            ParentProcessId = 41000
            ExecutablePath = $mockAuthProcess.ExecutablePath
            CommandLine = $mockAuthProcess.CommandLine
            CreationDate = "2026-02-01T10:05:01Z"
        }
    }
}
$reusedPidStop = Stop-PlatformVerifiedServicePortOwner `
    -ServiceName "auth-service" `
    -Port 8081 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $reusedPidLookup `
    -ListenerLookup $mockListenerLookup `
    -StopProcess $mockStopProcess
Assert-True (-not $reusedPidStop.Stopped -and $stoppedProcessIds.Count -eq 1) `
    "A reused PID with a changed creation time must not be stopped."

$pathChangeState = @{ Count = 0 }
$changedExecutableLookup = {
    param($ProcessId)
    $pathChangeState.Count++
    if ($pathChangeState.Count -eq 1) {
        $mockAuthProcess
    } else {
        [PSCustomObject]@{
            ProcessId = 41001
            ParentProcessId = 41000
            ExecutablePath = "C:\Other\java.exe"
            CommandLine = $mockAuthProcess.CommandLine
            CreationDate = $mockAuthProcess.CreationDate
        }
    }
}
$changedExecutableStop = Stop-PlatformVerifiedServicePortOwner `
    -ServiceName "auth-service" `
    -Port 8081 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $changedExecutableLookup `
    -ListenerLookup $mockListenerLookup `
    -StopProcess $mockStopProcess
Assert-True (-not $changedExecutableStop.Stopped -and $stoppedProcessIds.Count -eq 1) `
    "A changed Java executable path must be rejected during stop revalidation."

$wrongServicePort = Stop-PlatformVerifiedServicePortOwner `
    -ServiceName "auth-service" `
    -Port 8761 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockAuthLookup `
    -ListenerLookup $mockListenerLookup `
    -StopProcess $mockStopProcess
Assert-True (-not $wrongServicePort.Stopped -and $stoppedProcessIds.Count -eq 1) `
    "Auth process safety must reject any port other than 8081."

$validEurekaResponse = '{"application":{"name":"AUTH-SERVICE","instance":[{"instanceId":"auth-service:8081","app":"AUTH-SERVICE","status":"UP","port":{"$":8081,"@enabled":"true"}}]}}'
$validEureka = Test-PlatformAuthEurekaRegistration -StatusCode 200 -Content $validEurekaResponse
Assert-True $validEureka.IsRegistered "An UP Auth instance on port 8081 should satisfy Eureka registration."
$wrongPortEureka = Test-PlatformAuthEurekaRegistration `
    -StatusCode 200 `
    -Content '{"application":{"name":"AUTH-SERVICE","instance":[{"instanceId":"auth-service:8082","app":"AUTH-SERVICE","status":"UP","port":{"$":8082,"@enabled":"true"}}]}}'
Assert-True (-not $wrongPortEureka.IsRegistered) "A different Eureka instance or port must not satisfy registration."
$downEureka = Test-PlatformAuthEurekaRegistration `
    -StatusCode 200 `
    -Content '{"application":{"name":"AUTH-SERVICE","instance":[{"instanceId":"auth-service:8081","app":"AUTH-SERVICE","status":"DOWN","port":{"$":8081,"@enabled":"true"}}]}}'
Assert-True (-not $downEureka.IsRegistered) "A DOWN Auth instance must not satisfy registration."
$non200Eureka = Test-PlatformAuthEurekaRegistration -StatusCode 503 -Content $validEurekaResponse
Assert-True (-not $non200Eureka.IsRegistered) "Eureka registration requires HTTP 200."

$http200 = [PSCustomObject]@{ IsHealthy = $true; StatusCode = 200 }
$correctListener = Test-PlatformAuthServiceReadiness `
    -HealthProbe $http200 `
    -ExpectedProcessId 41001 `
    -ExpectedIdentityVerified $true `
    -ListenerProcessIds @(41001) `
    -EurekaRegistration $validEureka
Assert-True $correctListener.IsReady `
    "Auth readiness requires HTTP 200, verified sole listener ownership, and Eureka registration."
$missingEureka = Test-PlatformAuthServiceReadiness `
    -HealthProbe $http200 `
    -ExpectedProcessId 41001 `
    -ExpectedIdentityVerified $true `
    -ListenerProcessIds @(41001) `
    -EurekaRegistration $non200Eureka
Assert-True (-not $missingEureka.IsReady) `
    "HTTP health alone must not qualify when Auth is absent from Eureka."

$restartScriptPath = Join-Path $ProjectRoot "restart-auth-service.ps1"
$authChildScriptPath = Join-Path $ProjectRoot "run-auth-service-child.ps1"
$restartScriptText = [System.IO.File]::ReadAllText($restartScriptPath)
$authChildScriptText = [System.IO.File]::ReadAllText($authChildScriptPath)
Assert-True (-not ($restartScriptText -match '(?im)\$env:DEMO_LOGIN_ENABLED\s*=')) `
    "The caller restart script must not modify DEMO_LOGIN_ENABLED in its environment."
Assert-True ($authChildScriptText -match '(?im)\$env:DEMO_LOGIN_ENABLED\s*=\s*"true"') `
    "The isolated Auth child launcher must enable demo login in its own process environment."

$launcherMetadata = ConvertFrom-PlatformAuthLauncherMetadata `
    -Content '{"ProcessId":41010,"CreationDate":"2026-02-01T10:00:00Z"}'
Assert-True ($launcherMetadata.ProcessId -eq 41010) `
    "The isolated launcher metadata should identify the Java launcher PID."
$mockJavaLauncher = [PSCustomObject]@{
    ProcessId = 41010
    ParentProcessId = 41009
    ExecutablePath = "C:\Program Files\Java\bin\java.exe"
    CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["auth-service"].JarPath)`""
    CreationDate = $launcherMetadata.CreationDate
}
$mockAuthJvmChild = [PSCustomObject]@{
    ProcessId = 41011
    ParentProcessId = 41010
    ExecutablePath = "C:\Program Files\Java\bin\java.exe"
    CommandLine = $mockJavaLauncher.CommandLine
    CreationDate = [DateTime]"2026-02-01T10:00:01Z"
}
$authLaunchSnapshot = { @($mockJavaLauncher, $mockAuthJvmChild) }
$authLaunchCandidates = @(Get-PlatformLaunchedServiceProcesses `
    -ServiceName "auth-service" `
    -Port 8081 `
    -LauncherProcessId $launcherMetadata.ProcessId `
    -LauncherCreationDate $launcherMetadata.CreationDate `
    -ProjectRoot $ProjectRoot `
    -ListenerProcessIds @(41011) `
    -ProcessSnapshot $authLaunchSnapshot)
Assert-True (@($authLaunchCandidates | Where-Object { $_.IsPortOwner }).Count -eq 1 -and
    @($authLaunchCandidates | Where-Object { $_.IsPortOwner })[0].ProcessId -eq 41011) `
    "The actual Auth JVM child must remain verifiable through the recorded Java launcher PID."

$trackingPath = Join-Path ([System.IO.Path]::GetTempPath()) (
    "kc-auth-restart-pids-" + [guid]::NewGuid().ToString("N") + ".json"
)
$trackingProcesses = @{
    41001 = $mockAuthProcess
    41002 = [PSCustomObject]@{
        ProcessId = 41002
        ParentProcessId = 40000
        ExecutablePath = $mockAuthProcess.ExecutablePath
        CommandLine = $mockAuthProcess.CommandLine
        CreationDate = "2026-02-01T10:00:02Z"
    }
    42001 = [PSCustomObject]@{
        ProcessId = 42001
        ParentProcessId = 40000
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["discovery-server"].JarPath)`""
        CreationDate = "2026-02-01T10:00:03Z"
    }
    43001 = [PSCustomObject]@{
        ProcessId = 43001
        ParentProcessId = 40000
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["usage-service"].JarPath)`""
        CreationDate = "2026-02-01T10:00:04Z"
    }
}
$trackingLookup = {
    param($ProcessId)
    $trackingProcesses[[int]$ProcessId]
}
try {
    [System.IO.File]::WriteAllText(
        $trackingPath,
        '{"auth-service":41002,"discovery-server":42001,"usage-service":43001}',
        (New-Object System.Text.UTF8Encoding($false))
    )
    $afterAuthRemoval = Remove-PlatformAuthPidTracking `
        -Path $trackingPath `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $trackingLookup
    Assert-True (-not $afterAuthRemoval.Contains("auth-service") -and
        $afterAuthRemoval["discovery-server"] -eq 42001 -and
        $afterAuthRemoval["usage-service"] -eq 43001) `
        "Removing Auth tracking must preserve other verified service entries."

    $survivingAuth = [PSCustomObject]@{
        ServiceName = "auth-service"
        ProcessId = 41001
        CreationDate = $mockAuthProcess.CreationDate
        ProcessInfo = $mockAuthProcess
        IsPortOwner = $false
        IsLauncher = $false
    }
    $preservedRollbackProcess = Preserve-PlatformAuthProcessAfterRollback `
        -Path $trackingPath `
        -ProjectRoot $ProjectRoot `
        -SurvivingProcesses @($survivingAuth) `
        -ListenerProcessIds @() `
        -ProcessLookup $trackingLookup
    Assert-True ($preservedRollbackProcess.Tracked -and
        $preservedRollbackProcess.ProcessId -eq 41001) `
        "A verified Auth process surviving rollback must be recorded even if it is not listening yet."

    $survivingJavaLauncher = [PSCustomObject]@{
        ServiceName = "auth-service"
        ProcessId = 41001
        CreationDate = $mockAuthProcess.CreationDate
        ProcessInfo = $mockAuthProcess
        IsPortOwner = $false
        IsLauncher = $true
    }
    $preservedLauncher = Preserve-PlatformAuthProcessAfterRollback `
        -Path $trackingPath `
        -ProjectRoot $ProjectRoot `
        -SurvivingProcesses @($survivingJavaLauncher) `
        -ListenerProcessIds @() `
        -ProcessLookup $trackingLookup
    Assert-True ($preservedLauncher.Tracked -and $preservedLauncher.ProcessId -eq 41001) `
        "A sole verified Java launcher that survives rollback must not be left untracked."

    $roundTripTracking = Read-PlatformPidFile `
        -Path $trackingPath `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $trackingLookup
    Assert-True ($roundTripTracking["auth-service"] -eq 41001 -and
        $roundTripTracking["discovery-server"] -eq 42001 -and
        $roundTripTracking["usage-service"] -eq 43001) `
        "Rollback tracking must add the surviving Auth PID without overwriting other service PIDs."

    $beforeUnverifiedWrite = [System.IO.File]::ReadAllText($trackingPath)
    $unverifiedAuth = [PSCustomObject]@{
        ProcessId = 41004
        ParentProcessId = 40000
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"C:\unrelated\service.jar`""
        CreationDate = "2026-02-01T10:00:05Z"
    }
    $unverifiedSurvivor = [PSCustomObject]@{
        ServiceName = "auth-service"
        ProcessId = 41004
        CreationDate = $unverifiedAuth.CreationDate
        ProcessInfo = $unverifiedAuth
        IsPortOwner = $true
        IsLauncher = $false
    }
    $trackingProcesses[41004] = $unverifiedAuth
    $unverifiedPreservationFailed = $false
    try {
        Preserve-PlatformAuthProcessAfterRollback `
            -Path $trackingPath `
            -ProjectRoot $ProjectRoot `
            -SurvivingProcesses @($unverifiedSurvivor) `
            -ListenerProcessIds @(41004) `
            -ProcessLookup $trackingLookup | Out-Null
    } catch {
        $unverifiedPreservationFailed = $true
    }
    Assert-True ($unverifiedPreservationFailed -and
        [System.IO.File]::ReadAllText($trackingPath) -eq $beforeUnverifiedWrite) `
        "An unverified survivor must not alter PID tracking."
} finally {
    if (Test-Path -LiteralPath $trackingPath -PathType Leaf) {
        Remove-Item -LiteralPath $trackingPath -Force
    }
    $trackingDirectory = Split-Path -Parent $trackingPath
    $trackingPrefix = "." + [System.IO.Path]::GetFileName($trackingPath) + "."
    $trackingTemporaryFiles = @(Get-ChildItem -LiteralPath $trackingDirectory -File -ErrorAction SilentlyContinue |
        Where-Object {
            $_.Name.StartsWith($trackingPrefix, [System.StringComparison]::OrdinalIgnoreCase) -and
            ($_.Name.EndsWith(".tmp", [System.StringComparison]::OrdinalIgnoreCase) -or
                $_.Name.EndsWith(".tmp.bak", [System.StringComparison]::OrdinalIgnoreCase))
        })
    foreach ($trackingTemporaryFile in $trackingTemporaryFiles) {
        Remove-Item -LiteralPath $trackingTemporaryFile.FullName -Force
    }
}

Write-Host "PASS: Auth-only stop requires sole verified service listener and creation-time revalidation"
Write-Host "PASS: unrelated Java processes, multiple listeners, wrong ports, and reused PIDs are preserved"
Write-Host "PASS: Eureka registration requires the UP Auth instance on port 8081"
Write-Host "PASS: Auth readiness requires HTTP 200, verified ownership, and Eureka registration"
Write-Host "PASS: demo-login flag is isolated from caller environment"
Write-Host "PASS: surviving verified Auth PID is tracked without overwriting other services"
