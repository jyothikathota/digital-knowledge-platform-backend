$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $ProjectRoot "platform-process.ps1")

function Assert-True {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) {
        throw "Assertion failed: $Message"
    }
}

$definitions = Get-PlatformServiceDefinitions -ProjectRoot $ProjectRoot
$mockProcesses = @{
    29224 = [PSCustomObject]@{
        ExecutablePath = "C:\Windows\System32\ctfmon.exe"
        CommandLine = "C:\Windows\System32\ctfmon.exe"
        CreationDate = "2026-01-01T10:00:00"
    }
    31001 = [PSCustomObject]@{
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["access-service"].JarPath)`""
        CreationDate = "2026-01-01T10:01:00"
    }
    31002 = [PSCustomObject]@{
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["usage-service"].JarPath)`""
        CreationDate = "2026-01-01T10:02:00"
    }
    31003 = [PSCustomObject]@{
        ExecutablePath = "C:\Program Files\nodejs\node.exe"
        CommandLine = "`"C:\Program Files\nodejs\node.exe`" `"$($definitions["frontend"].VitePath)`""
        CreationDate = "2026-01-01T10:03:00"
    }
    31004 = [PSCustomObject]@{
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"C:\other\service.jar`" `"$($definitions["access-service"].JarPath)`""
        CreationDate = "2026-01-01T10:04:00"
    }
    31005 = [PSCustomObject]@{
        ExecutablePath = "C:\Program Files\nodejs\node.exe"
        CommandLine = "`"C:\Program Files\nodejs\node.exe`" -e `"$($definitions["frontend"].VitePath)`""
        CreationDate = "2026-01-01T10:05:00"
    }
    32000 = [PSCustomObject]@{
        ProcessId = 32000
        ParentProcessId = 100
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["discovery-server"].JarPath)`""
        CreationDate = [DateTime]"2026-01-02T10:00:00Z"
    }
    32001 = [PSCustomObject]@{
        ProcessId = 32001
        ParentProcessId = 32000
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["discovery-server"].JarPath)`""
        CreationDate = [DateTime]"2026-01-02T10:00:01Z"
    }
    32002 = [PSCustomObject]@{
        ProcessId = 32002
        ParentProcessId = 99999
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["discovery-server"].JarPath)`""
        CreationDate = [DateTime]"2026-01-02T10:00:02Z"
    }
    32003 = [PSCustomObject]@{
        ProcessId = 32003
        ParentProcessId = 100
        ExecutablePath = "C:\Program Files\Java\bin\java.exe"
        CommandLine = "`"C:\Program Files\Java\bin\java.exe`" -jar `"$($definitions["discovery-server"].JarPath)`""
        CreationDate = [DateTime]"2026-01-02T10:02:00Z"
    }
}
$mockLookup = {
    param($ProcessId)
    $mockProcesses[[int]$ProcessId]
}

$staleIdentity = Get-PlatformProcessIdentity `
    -ServiceName "access-service" `
    -ProcessId 29224 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup
Assert-True (-not $staleIdentity.Matches) "ctfmon must not match the tracked Access PID."

$validIdentity = Get-PlatformProcessIdentity `
    -ServiceName "access-service" `
    -ProcessId 31001 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup
Assert-True $validIdentity.Matches "Expected Access JAR process should be verified."
Assert-True (Test-PlatformSameProcessInstance `
        -Identity $validIdentity `
        -ServiceName "access-service" `
        -ProcessId 31001 `
        -CreationDate $validIdentity.CreationDate) `
    "The process instance launched by this run should match its creation time."
Assert-True (-not (Test-PlatformSameProcessInstance `
        -Identity $validIdentity `
        -ServiceName "access-service" `
        -ProcessId 31001 `
        -CreationDate "2026-01-01T09:00:00")) `
    "A reused PID with a different creation time must not qualify for rollback."
$wrongJarIdentity = Get-PlatformProcessIdentity `
    -ServiceName "access-service" `
    -ProcessId 31004 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup
Assert-True (-not $wrongJarIdentity.Matches) "Expected JAR must be the actual -jar target, not a trailing argument."
$wrongViteIdentity = Get-PlatformProcessIdentity `
    -ServiceName "frontend" `
    -ProcessId 31005 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup
Assert-True (-not $wrongViteIdentity.Matches) "Expected Vite CLI must be Node's first script argument."
Assert-True (-not (Test-PlatformProcessDetails `
            -ServiceName "access-service" `
            -ProcessInfo $mockProcesses[31001] `
            -ProjectRoot $ProjectRoot `
            -ExpectedExecutablePath "C:\Other\java.exe").Matches) `
    "A Java executable path different from the launcher executable must not match."

$stopCandidates = @(
    [PSCustomObject]@{ ServiceName = "access-service"; ProcessId = 29224 },
    [PSCustomObject]@{ ServiceName = "access-service"; ProcessId = 31001 }
)
$selectedForStop = @(Get-VerifiedPlatformProcesses `
    -Candidates $stopCandidates `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup 3>$null)
Assert-True ($selectedForStop.Count -eq 1 -and $selectedForStop[0].ProcessId -eq 31001) `
    "Unrelated ctfmon must never be selected as a stop candidate."

$freePort = Test-PlatformPortPreflight `
    -Port 5173 `
    -ListenerProcessIds @() `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup
Assert-True ($freePort.Allowed -and -not $freePort.ExistingExpected) `
    "Free frontend port 5173 should pass preflight."

$expectedVitePort = Test-PlatformPortPreflight `
    -Port 5173 `
    -ListenerProcessIds @(31003) `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup
Assert-True ($expectedVitePort.Allowed -and $expectedVitePort.ExistingExpected) `
    "An identified Vite process may be reused on port 5173."

$unrelatedFrontendPort = Test-PlatformPortPreflight `
    -Port 5173 `
    -ListenerProcessIds @(29224) `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup
Assert-True (-not $unrelatedFrontendPort.Allowed) `
    "An unrelated process on port 5173 must block frontend startup."

$existingBackendPort = Test-PlatformPortPreflight `
    -Port 8083 `
    -ListenerProcessIds @(31001) `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup
Assert-True (-not $existingBackendPort.Allowed) `
    "An already-running backend service must block duplicate startup."

$http200 = [PSCustomObject]@{ IsHealthy = $true; StatusCode = 200 }
$http401 = [PSCustomObject]@{ IsHealthy = $false; StatusCode = 401 }
$successfulReadiness = Test-PlatformHttpReadiness `
    -Probe $http200 `
    -ExpectedProcessId 31001 `
    -ExpectedIdentityVerified $true `
    -ListenerProcessIds @(31001)
Assert-True $successfulReadiness.IsReady "HTTP 200 from the expected verified process should be ready."
$unauthorizedReadiness = Test-PlatformHttpReadiness `
    -Probe $http401 `
    -ExpectedProcessId 31001 `
    -ExpectedIdentityVerified $true `
    -ListenerProcessIds @(31001)
Assert-True (-not $unauthorizedReadiness.IsReady) "HTTP 401 must not be ready."
$unownedListenerReadiness = Test-PlatformHttpReadiness `
    -Probe $http200 `
    -ExpectedProcessId 31001 `
    -ExpectedIdentityVerified $false `
    -ListenerProcessIds @(29224)
Assert-True (-not $unownedListenerReadiness.IsReady) `
    "HTTP success from a port-only/unexpected listener must not be ready."
$unrelatedHttp200 = Test-PlatformHttpReadiness `
    -Probe $http200 `
    -ExpectedProcessId 32001 `
    -ExpectedIdentityVerified $false `
    -ListenerProcessIds @(32002)
Assert-True (-not $unrelatedHttp200.IsReady) `
    "HTTP 200 from an unrelated process must not satisfy startup readiness."
$verifiedHttp200 = Test-PlatformHttpReadiness `
    -Probe $http200 `
    -ExpectedProcessId 32001 `
    -ExpectedIdentityVerified $true `
    -ListenerProcessIds @(32001)
Assert-True $verifiedHttp200.IsReady `
    "HTTP 200 from the verified service JAR owning its port must be ready."
$non200Probe = [PSCustomObject]@{ IsHealthy = $true; StatusCode = 204 }
$non200Readiness = Test-PlatformHttpReadiness `
    -Probe $non200Probe `
    -ExpectedProcessId 32001 `
    -ExpectedIdentityVerified $true `
    -ListenerProcessIds @(32001)
Assert-True (-not $non200Readiness.IsReady) "Only HTTP 200 qualifies as startup readiness."

$diagnosticPath = Join-Path ([System.IO.Path]::GetTempPath()) (
    "kc-readiness-diagnostics-" + [guid]::NewGuid().ToString("N") + ".log"
)
$diagnosticIdentity = Get-PlatformProcessIdentity `
    -ServiceName "discovery-server" `
    -ProcessId 32001 `
    -ProjectRoot $ProjectRoot `
    -ProcessLookup $mockLookup
try {
    Write-PlatformReadinessDiagnostic `
        -Path $diagnosticPath `
        -RunId "a001-b002" `
        -ServiceName "discovery-server" `
        -Port 8761 `
        -ExpectedProcessId 32001 `
        -ListenerProcessIds @(32001) `
        -ExpectedIsSoleListener $true `
        -IdentityVerified $true `
        -IdentityResults @($diagnosticIdentity) `
        -IdentityReason "verified Java service" `
        -HttpStatusCode 200 `
        -IsReady $true
    Write-PlatformReadinessDiagnostic `
        -Path $diagnosticPath `
        -RunId "a001-b002" `
        -ServiceName "discovery-server" `
        -Port 8761 `
        -ExpectedProcessId 32001 `
        -ListenerProcessIds @(32001, 32002) `
        -ExpectedIsSoleListener $false `
        -IdentityVerified $false `
        -IdentityResults @([PSCustomObject]@{
            ProcessId = 32001
            Matches = $false
            Reason = "service JAR mismatch"
            ProcessInfo = [PSCustomObject]@{
                CommandLine = "java.exe -DprivateArg=sample-value"
            }
        }) `
        -IdentityReason "service JAR mismatch" `
        -HttpStatusCode 200 `
        -IsReady $false
    Write-PlatformReadinessDiagnostic `
        -Path $diagnosticPath `
        -RunId "a001-b002" `
        -ServiceName "usage-service" `
        -Port 8084 `
        -ExpectedProcessId 0 `
        -ListenerProcessIds @() `
        -ExpectedIsSoleListener $false `
        -IdentityVerified $false `
        -IdentityResults @() `
        -IdentityReason "no tracked PID" `
        -HttpStatusCode $null `
        -IsReady $false

    $diagnosticLines = @(Get-Content -LiteralPath $diagnosticPath)
    Assert-True ($diagnosticLines.Count -eq 3) `
        "Each final readiness decision should append one diagnostic record."
    Assert-True ($diagnosticLines[0] -match 'service=discovery-server port=8761 expected_pid=32001 listener_pids=32001 expected_is_sole_listener=true identity_verified=true .*http_status=200 ready=true') `
        "Successful readiness diagnostics must include ownership, identity, HTTP, and final decision."
    Assert-True ($diagnosticLines[1] -match 'listener_pids=32001,32002 expected_is_sole_listener=false identity_verified=false identity_result=pid=32001:rejected:service JAR mismatch http_status=200 ready=false') `
        "Rejected readiness diagnostics must include all listener PIDs and the exact identity reason."
    Assert-True ($diagnosticLines[2] -match 'expected_pid=none listener_pids=none expected_is_sole_listener=false identity_verified=false identity_result=no tracked PID http_status=none ready=false') `
        "Missing tracked PID diagnostics must be explicit without inventing an identity result."
    Assert-True (-not (($diagnosticLines -join "`n") -match 'sample-value|CommandLine|privateArg')) `
        "Diagnostics must not include command lines or token-like process arguments."
} finally {
    if (Test-Path -LiteralPath $diagnosticPath -PathType Leaf) {
        Remove-Item -LiteralPath $diagnosticPath -Force
    }
}

$processSnapshot = { @($mockProcesses.Values | Where-Object { $null -ne $_.ProcessId }) }
$portOwnerCandidates = @(Get-PlatformLaunchedServiceProcesses `
    -ServiceName "discovery-server" `
    -Port 8761 `
    -LauncherProcessId 32000 `
    -LauncherCreationDate $mockProcesses[32000].CreationDate `
    -ExpectedExecutablePath "C:\Program Files\Java\bin\java.exe" `
    -ProjectRoot $ProjectRoot `
    -ListenerProcessIds @(32001) `
    -ProcessSnapshot $processSnapshot)
$verifiedPortOwners = @($portOwnerCandidates | Where-Object { $_.IsPortOwner })
Assert-True ($verifiedPortOwners.Count -eq 1 -and $verifiedPortOwners[0].ProcessId -eq 32001) `
    "The Java child, not its launcher PID, must be identified as the port owner."
$rollbackCandidates = @(Get-PlatformLaunchedServiceProcesses `
    -ServiceName "discovery-server" `
    -Port 8761 `
    -LauncherProcessId 32000 `
    -LauncherCreationDate $mockProcesses[32000].CreationDate `
    -ExpectedExecutablePath "C:\Program Files\Java\bin\java.exe" `
    -ProjectRoot $ProjectRoot `
    -ListenerProcessIds @() `
    -ProcessSnapshot $processSnapshot)
Assert-True (@($rollbackCandidates | Where-Object { $_.ProcessId -eq 32001 }).Count -eq 1) `
    "Rollback discovery must include a verified Java child even before/without a listener."
Assert-True (@($rollbackCandidates | Where-Object { $_.ProcessId -eq 32002 }).Count -eq 0) `
    "Rollback discovery must exclude an unrelated Java process with the same project JAR."
$snapshotWithoutLauncher = {
    @($mockProcesses.Values | Where-Object {
        $null -ne $_.ProcessId -and $_.ProcessId -ne 32000
    })
}
$recordedStopIds = New-Object System.Collections.ArrayList
$mockStopProcess = {
    param($ProcessId, $ProcessInfo)
    $recordedStopIds.Add([int]$ProcessId) | Out-Null
}
$rollbackResult = Stop-PlatformLaunchedProcesses `
    -ServiceName "discovery-server" `
    -Port 8761 `
    -LauncherProcessId 32000 `
    -LauncherCreationDate $mockProcesses[32000].CreationDate `
    -ExpectedExecutablePath "C:\Program Files\Java\bin\java.exe" `
    -ProjectRoot $ProjectRoot `
    -ProcessSnapshot $snapshotWithoutLauncher `
    -StopProcess $mockStopProcess
Assert-True ($recordedStopIds.Count -eq 1 -and $recordedStopIds[0] -eq 32001) `
    "Rollback must stop the verified Java child when its launcher has exited."
Assert-True ($rollbackResult.FailedProcessIds.Count -eq 0 -and
    $rollbackResult.SkippedProcessIds.Count -eq 0) `
    "A valid launched Java child should complete rollback without failure or skip."
$orphanLauncherCreationDate = [DateTime]"2026-01-03T10:00:00Z"
$orphanJavaProcess = [PSCustomObject]@{
    ProcessId = 24736
    ParentProcessId = 24948
    ExecutablePath = "C:\Program Files\Java\jdk-25.0.4\bin\java.exe"
    CommandLine = "`"C:\Program Files\Java\jdk-25.0.4\bin\java.exe`" -jar `"$($definitions["discovery-server"].JarPath)`""
    CreationDate = [DateTime]"2026-01-03T10:00:01Z"
}
$orphanProcessSnapshot = { @($orphanJavaProcess) }
$oracleJavaAlias = "C:\Program Files\Common Files\Oracle\Java\javapath\java.exe"
Assert-True (-not (Test-PlatformProcessDetails `
            -ServiceName "discovery-server" `
            -ProcessInfo $orphanJavaProcess `
            -ProjectRoot $ProjectRoot `
            -ExpectedExecutablePath $oracleJavaAlias).Matches) `
    "The PATH alias must not be mistaken for the actual JDK executable path."
$orphanOwnerCandidates = @(Get-PlatformLaunchedServiceProcesses `
    -ServiceName "discovery-server" `
    -Port 8761 `
    -LauncherProcessId 24948 `
    -LauncherCreationDate $orphanLauncherCreationDate `
    -ProjectRoot $ProjectRoot `
    -ListenerProcessIds @(24736) `
    -ProcessSnapshot $orphanProcessSnapshot)
Assert-True ($orphanOwnerCandidates.Count -eq 1 -and
    $orphanOwnerCandidates[0].ProcessId -eq 24736 -and
    $orphanOwnerCandidates[0].IsPortOwner -and
    $orphanOwnerCandidates[0].ProcessInfo.ExecutablePath -eq "C:\Program Files\Java\jdk-25.0.4\bin\java.exe") `
    "An orphaned Java child matching the recorded launcher PID, executable, JAR, and port must pass readiness ownership."
$orphanRollbackResult = Stop-PlatformLaunchedProcesses `
    -ServiceName "discovery-server" `
    -Port 8761 `
    -LauncherProcessId 24948 `
    -LauncherCreationDate $orphanLauncherCreationDate `
    -ProjectRoot $ProjectRoot `
    -ProcessSnapshot $orphanProcessSnapshot `
    -StopProcess $mockStopProcess
Assert-True ($recordedStopIds.Count -eq 2 -and $recordedStopIds[1] -eq 24736) `
    "Rollback must safely select the orphaned Java child after its launcher exits."
$staleOrphanProcess = [PSCustomObject]@{
    ProcessId = 24737
    ParentProcessId = 24948
    ExecutablePath = "C:\Program Files\Java\jdk-25.0.4\bin\java.exe"
    CommandLine = $orphanJavaProcess.CommandLine
    CreationDate = [DateTime]"2026-01-03T09:59:59Z"
}
$staleOrphanCandidates = @(Get-PlatformLaunchedServiceProcesses `
    -ServiceName "discovery-server" `
    -Port 8761 `
    -LauncherProcessId 24948 `
    -LauncherCreationDate $orphanLauncherCreationDate `
    -ExpectedExecutablePath "C:\Program Files\Java\jdk-25.0.4\bin\java.exe" `
    -ProjectRoot $ProjectRoot `
    -ListenerProcessIds @(24737) `
    -ProcessSnapshot { @($staleOrphanProcess) })
Assert-True ($staleOrphanCandidates.Count -eq 0) `
    "A matching Java child created before the launcher instance must be rejected as stale/reused."
$reusedLauncherCandidates = @(Get-PlatformLaunchedServiceProcesses `
    -ServiceName "discovery-server" `
    -Port 8761 `
    -LauncherProcessId 32003 `
    -LauncherCreationDate $mockProcesses[32000].CreationDate `
    -ExpectedExecutablePath "C:\Program Files\Java\bin\java.exe" `
    -ProjectRoot $ProjectRoot `
    -ListenerProcessIds @(32003) `
    -ProcessSnapshot $processSnapshot)
Assert-True ($reusedLauncherCandidates.Count -eq 0) `
    "A reused launcher PID with a different creation time must be rejected."

$tempPidFile = Join-Path ([System.IO.Path]::GetTempPath()) (
    "kc-platform-pids-" + [guid]::NewGuid().ToString("N") + ".json"
)
try {
    [System.IO.File]::WriteAllText(
        $tempPidFile,
        '{"access-service":29224,"usage-service":31002,"discovery-server":32001}',
        [System.Text.Encoding]::UTF8
    )
    $validatedPids = Read-PlatformPidFile `
        -Path $tempPidFile `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $mockLookup 3>$null
    Assert-True (-not $validatedPids.Contains("access-service")) `
        "Stale PID-file entry must be excluded."
    Assert-True ($validatedPids["usage-service"] -eq 31002) `
        "Valid service entry should remain tracked."
    Assert-True ($validatedPids["discovery-server"] -eq 32001) `
        "The verified Java child PID, rather than its launcher, must be tracked."

    Write-PlatformPidFile -Path $tempPidFile -Processes $validatedPids
    $roundTripPids = Read-PlatformPidFile `
        -Path $tempPidFile `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $mockLookup
    Assert-True ($roundTripPids["usage-service"] -eq 31002) `
        "Atomic PID-file write should preserve validated entries."
    Assert-True ($roundTripPids["discovery-server"] -eq 32001) `
        "Atomic PID-file tracking must preserve the port-owning Java child PID."
} finally {
    if (Test-Path -LiteralPath $tempPidFile -PathType Leaf) {
        Remove-Item -LiteralPath $tempPidFile -Force
    }
    $tempDirectory = Split-Path -Parent $tempPidFile
    $temporaryPrefix = "." + [System.IO.Path]::GetFileName($tempPidFile) + "."
    $temporaryFiles = @(Get-ChildItem -LiteralPath $tempDirectory -File -ErrorAction SilentlyContinue |
        Where-Object {
            $_.Name.StartsWith($temporaryPrefix, [System.StringComparison]::OrdinalIgnoreCase) -and
            ($_.Name.EndsWith(".tmp", [System.StringComparison]::OrdinalIgnoreCase) -or
                $_.Name.EndsWith(".tmp.bak", [System.StringComparison]::OrdinalIgnoreCase))
        })
    foreach ($temporaryFile in $temporaryFiles) {
        Remove-Item -LiteralPath $temporaryFile.FullName -Force
    }
}

Write-Host "PASS: stale/reused PID rejection"
Write-Host "PASS: unrelated process excluded from stop candidates"
Write-Host "PASS: port 5173 free/Vite/unrelated preflight"
Write-Host "PASS: HTTP readiness requires success and expected listener"
Write-Host "PASS: launcher/Java-child ownership and scoped rollback discovery"
Write-Host "PASS: rollback stops only the verified launched Java child"
Write-Host "PASS: orphaned Eureka Java child remains verifiable after parent exit"
Write-Host "PASS: exact HTTP 200 and verified project process required"
Write-Host "PASS: PID file validation and atomic round-trip"
Write-Host "PASS: safe final readiness diagnostics include identity rejection details"
