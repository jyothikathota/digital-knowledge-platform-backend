function Get-PlatformServiceDefinitions {
    param([Parameter(Mandatory = $true)][string]$ProjectRoot)

    return @{
        "discovery-server" = @{
            Port = 8761
            Kind = "Java"
            JarPath = [System.IO.Path]::GetFullPath((Join-Path $ProjectRoot "discovery-server\target\discovery-server-1.0.0.jar"))
        }
        "api-gateway" = @{
            Port = 8000
            Kind = "Java"
            JarPath = [System.IO.Path]::GetFullPath((Join-Path $ProjectRoot "api-gateway\target\api-gateway-1.0.0.jar"))
        }
        "auth-service" = @{
            Port = 8081
            Kind = "Java"
            JarPath = [System.IO.Path]::GetFullPath((Join-Path $ProjectRoot "auth-service\target\auth-service-1.0.0.jar"))
        }
        "content-service" = @{
            Port = 8082
            Kind = "Java"
            JarPath = [System.IO.Path]::GetFullPath((Join-Path $ProjectRoot "content-service\target\content-service-1.0.0.jar"))
        }
        "access-service" = @{
            Port = 8083
            Kind = "Java"
            JarPath = [System.IO.Path]::GetFullPath((Join-Path $ProjectRoot "access-service\target\access-service-1.0.0.jar"))
        }
        "usage-service" = @{
            Port = 8084
            Kind = "Java"
            JarPath = [System.IO.Path]::GetFullPath((Join-Path $ProjectRoot "usage-service\target\usage-service-1.0.0.jar"))
        }
        "frontend" = @{
            Port = 5173
            Kind = "Vite"
            VitePath = [System.IO.Path]::GetFullPath((Join-Path $ProjectRoot "frontend\node_modules\vite\bin\vite.js"))
        }
    }
}

function Test-PlatformProcessDetails {
    param(
        [Parameter(Mandatory = $true)][string]$ServiceName,
        [Parameter(Mandatory = $true)][object]$ProcessInfo,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [string]$ExpectedExecutablePath
    )

    $definitions = Get-PlatformServiceDefinitions -ProjectRoot $ProjectRoot
    if (-not $definitions.ContainsKey($ServiceName)) {
        return [PSCustomObject]@{ Matches = $false; Reason = "unknown service" }
    }

    $executablePath = [string]$ProcessInfo.ExecutablePath
    $executableName = [System.IO.Path]::GetFileName($executablePath)
    $commandLine = [string]$ProcessInfo.CommandLine
    $definition = $definitions[$ServiceName]

    if ([string]::IsNullOrWhiteSpace($executablePath) -or
        -not [System.IO.Path]::IsPathRooted($executablePath)) {
        return [PSCustomObject]@{ Matches = $false; Reason = "executable path is unavailable or not absolute" }
    }
    if ($ExpectedExecutablePath) {
        try {
            $pathsMatch = [string]::Equals(
                [System.IO.Path]::GetFullPath($executablePath),
                [System.IO.Path]::GetFullPath($ExpectedExecutablePath),
                [System.StringComparison]::OrdinalIgnoreCase
            )
        } catch {
            $pathsMatch = $false
        }
        if (-not $pathsMatch) {
            return [PSCustomObject]@{ Matches = $false; Reason = "executable path mismatch" }
        }
    }

    if ($definition.Kind -eq "Java") {
        $jarArgument = [regex]::Match(
            $commandLine,
            '(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|([^\s]+))'
        )
        $actualJar = if ($jarArgument.Groups[1].Success) {
            $jarArgument.Groups[1].Value
        } elseif ($jarArgument.Groups[2].Success) {
            $jarArgument.Groups[2].Value
        } else {
            ""
        }
        $hasExpectedJar = $false
        if ($actualJar) {
            try {
                $hasExpectedJar = [string]::Equals(
                    [System.IO.Path]::GetFullPath($actualJar),
                    $definition.JarPath,
                    [System.StringComparison]::OrdinalIgnoreCase
                )
            } catch {
                $hasExpectedJar = $false
            }
        }

        if ($executableName -ine "java.exe") {
            return [PSCustomObject]@{ Matches = $false; Reason = "executable mismatch" }
        }
        if (-not $hasExpectedJar) {
            return [PSCustomObject]@{ Matches = $false; Reason = "service JAR mismatch" }
        }
        return [PSCustomObject]@{ Matches = $true; Reason = "verified Java service" }
    }

    $argumentTailMatch = [regex]::Match($commandLine, '^\s*(?:"[^"]+"|\S+)\s+(.*)$')
    $argumentTail = if ($argumentTailMatch.Success) { $argumentTailMatch.Groups[1].Value } else { "" }
    $firstArgument = [regex]::Match($argumentTail, '^\s*(?:"([^"]+)"|([^\s]+))')
    $actualVitePath = if ($firstArgument.Groups[1].Success) {
        $firstArgument.Groups[1].Value
    } elseif ($firstArgument.Groups[2].Success) {
        $firstArgument.Groups[2].Value
    } else {
        ""
    }
    $hasExpectedVite = $false
    if ($actualVitePath) {
        try {
            $hasExpectedVite = [string]::Equals(
                [System.IO.Path]::GetFullPath($actualVitePath),
                $definition.VitePath,
                [System.StringComparison]::OrdinalIgnoreCase
            )
        } catch {
            $hasExpectedVite = $false
        }
    }
    if ($executableName -ine "node.exe") {
        return [PSCustomObject]@{ Matches = $false; Reason = "executable mismatch" }
    }
    if (-not $hasExpectedVite) {
        return [PSCustomObject]@{ Matches = $false; Reason = "Vite entry-point mismatch" }
    }
    return [PSCustomObject]@{ Matches = $true; Reason = "verified Vite process" }
}

function Get-PlatformProcessIdentity {
    param(
        [Parameter(Mandatory = $true)][string]$ServiceName,
        [Parameter(Mandatory = $true)][int]$ProcessId,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [scriptblock]$ProcessLookup,
        [string]$ExpectedExecutablePath
    )

    try {
        if ($null -eq $ProcessLookup) {
            $processInfo = Get-CimInstance -ClassName Win32_Process `
                -Filter ("ProcessId = {0}" -f $ProcessId) -ErrorAction Stop
        } else {
            $processInfo = & $ProcessLookup $ProcessId
        }
    } catch {
        return [PSCustomObject]@{
            ServiceName = $ServiceName
            ProcessId = $ProcessId
            Matches = $false
            Reason = "process identity lookup failed"
            ProcessInfo = $null
            CreationDate = $null
        }
    }

    if ($null -eq $processInfo) {
        return [PSCustomObject]@{
            ServiceName = $ServiceName
            ProcessId = $ProcessId
            Matches = $false
            Reason = "process is not running"
            ProcessInfo = $null
            CreationDate = $null
        }
    }

    $details = Test-PlatformProcessDetails `
        -ServiceName $ServiceName `
        -ProcessInfo $processInfo `
        -ProjectRoot $ProjectRoot `
        -ExpectedExecutablePath $ExpectedExecutablePath
    [PSCustomObject]@{
        ServiceName = $ServiceName
        ProcessId = $ProcessId
        Matches = $details.Matches
        Reason = $details.Reason
        ProcessInfo = $processInfo
        CreationDate = $processInfo.CreationDate
    }
}

function Test-PlatformSameProcessInstance {
    param(
        [Parameter(Mandatory = $true)][object]$Identity,
        [Parameter(Mandatory = $true)][string]$ServiceName,
        [Parameter(Mandatory = $true)][int]$ProcessId,
        [AllowNull()]
        [Parameter(Mandatory = $true)][object]$CreationDate
    )

    return (
        $Identity.Matches -and
        $Identity.ServiceName -eq $ServiceName -and
        [int]$Identity.ProcessId -eq $ProcessId -and
        $null -ne $CreationDate -and
        [string]$Identity.CreationDate -eq [string]$CreationDate
    )
}

function Get-VerifiedPlatformProcesses {
    param(
        [Parameter(Mandatory = $true)]
        [AllowEmptyCollection()]
        [object[]]$Candidates,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [scriptblock]$ProcessLookup,
        [string]$ExpectedExecutablePath
    )

    foreach ($candidate in $Candidates) {
        $identity = Get-PlatformProcessIdentity `
            -ServiceName $candidate.ServiceName `
            -ProcessId ([int]$candidate.ProcessId) `
            -ProjectRoot $ProjectRoot `
            -ProcessLookup $ProcessLookup `
            -ExpectedExecutablePath $ExpectedExecutablePath
        if ($identity.Matches) {
            $identity
        } else {
            Write-Warning "Ignoring stale or reused PID $($identity.ProcessId) for $($identity.ServiceName): $($identity.Reason)."
        }
    }
}

function Write-PlatformReadinessDiagnostic {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$RunId,
        [Parameter(Mandatory = $true)][string]$ServiceName,
        [Parameter(Mandatory = $true)][int]$Port,
        [Parameter(Mandatory = $true)][int]$ExpectedProcessId,
        [Parameter(Mandatory = $true)]
        [AllowEmptyCollection()]
        [int[]]$ListenerProcessIds,
        [Parameter(Mandatory = $true)][bool]$ExpectedIsSoleListener,
        [Parameter(Mandatory = $true)][bool]$IdentityVerified,
        [Parameter(Mandatory = $true)]
        [AllowEmptyCollection()]
        [object[]]$IdentityResults,
        [Parameter(Mandatory = $true)][string]$IdentityReason,
        [AllowNull()][object]$HttpStatusCode,
        [Parameter(Mandatory = $true)][bool]$IsReady
    )

    $safeReasons = @(
        "unknown service",
        "executable path is unavailable or not absolute",
        "executable path mismatch",
        "executable mismatch",
        "service JAR mismatch",
        "verified Java service",
        "Vite entry-point mismatch",
        "verified Vite process",
        "process identity lookup failed",
        "process is not running",
        "no tracked PID",
        "no identity candidates",
        "unknown platform port",
        "port is free",
        "backend service is already listening",
        "port is owned by the expected Vite process",
        "listener identity does not match the expected service"
    )
    if ($ServiceName -notmatch '^[A-Za-z0-9-]+$' -or
        $RunId -notmatch '^[A-Fa-f0-9-]+$') {
        throw "Readiness diagnostic contains an invalid service name or run ID."
    }

    $identityDetails = @()
    foreach ($identity in $IdentityResults) {
        $reason = if ($safeReasons -contains [string]$identity.Reason) {
            [string]$identity.Reason
        } else {
            "unrecognized identity result"
        }
        $result = if ($identity.Matches) { "verified" } else { "rejected" }
        $identityDetails += "pid=$($identity.ProcessId):$($result):$($reason)"
    }
    if ($identityDetails.Count -eq 0) {
        $safeIdentityReason = if ($safeReasons -contains $IdentityReason) {
            $IdentityReason
        } else {
            "unrecognized identity result"
        }
        $identityDetails = @($safeIdentityReason)
    }

    $expectedPidText = if ($ExpectedProcessId -gt 0) {
        [string]$ExpectedProcessId
    } else {
        "none"
    }
    $listenerPidText = if ($ListenerProcessIds.Count -gt 0) {
        (@($ListenerProcessIds | ForEach-Object { [int]$_ }) -join ",")
    } else {
        "none"
    }
    $httpStatusText = if ($null -ne $HttpStatusCode) {
        [string]$HttpStatusCode
    } else {
        "none"
    }
    $line = "{0} run={1} service={2} port={3} expected_pid={4} listener_pids={5} expected_is_sole_listener={6} identity_verified={7} identity_result={8} http_status={9} ready={10}" -f @(
        [DateTime]::UtcNow.ToString("o", [Globalization.CultureInfo]::InvariantCulture),
        $RunId,
        $ServiceName,
        $Port,
        $expectedPidText,
        $listenerPidText,
        $ExpectedIsSoleListener.ToString().ToLowerInvariant(),
        $IdentityVerified.ToString().ToLowerInvariant(),
        ($identityDetails -join ";"),
        $httpStatusText,
        $IsReady.ToString().ToLowerInvariant()
    )
    $directory = Split-Path -Parent $Path
    if (-not (Test-Path -LiteralPath $directory -PathType Container)) {
        throw "Readiness diagnostic directory does not exist: $directory"
    }
    [System.IO.File]::AppendAllText(
        $Path,
        $line + [Environment]::NewLine,
        (New-Object System.Text.UTF8Encoding($false))
    )
    Write-Host "[READINESS] $line" -ForegroundColor DarkGray
}

function Read-PlatformPidFile {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [scriptblock]$ProcessLookup
    )

    $tracked = [ordered]@{}
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
        return $tracked
    }

    try {
        $raw = [System.IO.File]::ReadAllText($Path) | ConvertFrom-Json -ErrorAction Stop
    } catch {
        throw "PID tracking file is not valid JSON: $Path"
    }
    if ($null -eq $raw -or $raw -is [array] -or $raw -is [string] -or $raw -is [ValueType]) {
        throw "PID tracking file must contain a JSON object: $Path"
    }

    $definitions = Get-PlatformServiceDefinitions -ProjectRoot $ProjectRoot
    $candidates = @()
    foreach ($property in $raw.PSObject.Properties) {
        if (-not $definitions.ContainsKey($property.Name)) {
            Write-Warning "Ignoring unknown service entry in PID tracking file: $($property.Name)."
            continue
        }

        $processId = 0
        if (-not [int]::TryParse([string]$property.Value, [ref]$processId) -or $processId -le 0) {
            Write-Warning "Ignoring invalid PID entry for $($property.Name)."
            continue
        }
        $candidates += [PSCustomObject]@{
            ServiceName = $property.Name
            ProcessId = $processId
        }
    }

    foreach ($identity in @(Get-VerifiedPlatformProcesses `
            -Candidates $candidates `
            -ProjectRoot $ProjectRoot `
            -ProcessLookup $ProcessLookup)) {
        $tracked[$identity.ServiceName] = $identity.ProcessId
    }
    return $tracked
}

function Write-PlatformPidFile {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][System.Collections.IDictionary]$Processes
    )

    $directory = Split-Path -Parent $Path
    if (-not (Test-Path -LiteralPath $directory -PathType Container)) {
        throw "PID tracking directory does not exist: $directory"
    }

    $temporaryPath = Join-Path $directory (
        "." + [System.IO.Path]::GetFileName($Path) + "." +
        [guid]::NewGuid().ToString("N") + ".tmp"
    )
    $backupPath = $temporaryPath + ".bak"
    $json = ConvertTo-Json -InputObject $Processes -Depth 3
    try {
        [System.IO.File]::WriteAllText(
            $temporaryPath,
            $json,
            (New-Object System.Text.UTF8Encoding($false))
        )
        if (Test-Path -LiteralPath $Path -PathType Leaf) {
            [System.IO.File]::Replace($temporaryPath, $Path, $backupPath)
        } else {
            [System.IO.File]::Move($temporaryPath, $Path)
        }
    } finally {
        if (Test-Path -LiteralPath $temporaryPath -PathType Leaf) {
            Remove-Item -LiteralPath $temporaryPath -Force
        }
        if (Test-Path -LiteralPath $backupPath -PathType Leaf) {
            Remove-Item -LiteralPath $backupPath -Force
        }
    }
}

function Get-PlatformPortListenerIds {
    param([Parameter(Mandatory = $true)][int]$Port)

    $connections = @(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
    @($connections | Select-Object -ExpandProperty OwningProcess -Unique)
}

function Stop-PlatformVerifiedServicePortOwner {
    param(
        [Parameter(Mandatory = $true)][string]$ServiceName,
        [Parameter(Mandatory = $true)][int]$Port,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [scriptblock]$ProcessLookup,
        [scriptblock]$ListenerLookup,
        [string]$ExpectedExecutablePath,
        [scriptblock]$StopProcess
    )

    $definitions = Get-PlatformServiceDefinitions -ProjectRoot $ProjectRoot
    if (-not $definitions.ContainsKey($ServiceName) -or
        [int]$definitions[$ServiceName].Port -ne $Port) {
        return [PSCustomObject]@{
            Stopped = $false
            ProcessId = 0
            Reason = "service and port do not match"
        }
    }

    if ($null -eq $ListenerLookup) {
        $ListenerLookup = { param($ListenerPort) @(Get-PlatformPortListenerIds -Port $ListenerPort) }
    }
    $initialListeners = @(& $ListenerLookup $Port)
    if ($initialListeners.Count -ne 1) {
        return [PSCustomObject]@{
            Stopped = $false
            ProcessId = 0
            Reason = "port does not have exactly one listener"
        }
    }

    $processId = [int]$initialListeners[0]
    $identity = Get-PlatformProcessIdentity `
        -ServiceName $ServiceName `
        -ProcessId $processId `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $ProcessLookup `
        -ExpectedExecutablePath $ExpectedExecutablePath
    if (-not $identity.Matches -or $null -eq $identity.CreationDate) {
        return [PSCustomObject]@{
            Stopped = $false
            ProcessId = $processId
            Reason = $identity.Reason
        }
    }
    $verifiedExecutablePath = if ($ExpectedExecutablePath) {
        $ExpectedExecutablePath
    } else {
        [string]$identity.ProcessInfo.ExecutablePath
    }

    $processObject = $null
    if ($null -eq $StopProcess) {
        $processObject = Get-Process -Id $processId -ErrorAction Stop
    }

    $currentListeners = @(& $ListenerLookup $Port)
    $confirmedIdentity = Get-PlatformProcessIdentity `
        -ServiceName $ServiceName `
        -ProcessId $processId `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $ProcessLookup `
        -ExpectedExecutablePath $verifiedExecutablePath
    if ($currentListeners.Count -ne 1 -or
        [int]$currentListeners[0] -ne $processId -or
        -not (Test-PlatformSameProcessInstance `
            -Identity $confirmedIdentity `
            -ServiceName $ServiceName `
            -ProcessId $processId `
            -CreationDate $identity.CreationDate)) {
        return [PSCustomObject]@{
            Stopped = $false
            ProcessId = $processId
            Reason = "listener or process identity changed during validation"
        }
    }

    if ($null -ne $StopProcess) {
        $null = & $StopProcess $processId $confirmedIdentity.ProcessInfo
    } else {
        Stop-Process -InputObject $processObject -Force -ErrorAction Stop
    }
    [PSCustomObject]@{
        Stopped = $true
        ProcessId = $processId
        Reason = "verified service process stopped"
    }
}

function Test-PlatformHttpReadiness {
    param(
        [Parameter(Mandatory = $true)][object]$Probe,
        [Parameter(Mandatory = $true)][int]$ExpectedProcessId,
        [Parameter(Mandatory = $true)][bool]$ExpectedIdentityVerified,
        [Parameter(Mandatory = $true)]
        [AllowEmptyCollection()]
        [int[]]$ListenerProcessIds
    )

    $expectedListener = $ListenerProcessIds.Count -eq 1 -and
        $ListenerProcessIds -contains $ExpectedProcessId
    [PSCustomObject]@{
        IsReady = [int]$Probe.StatusCode -eq 200 -and
            $ExpectedIdentityVerified -and $expectedListener
        ExpectedListener = $expectedListener
    }
}

function ConvertTo-PlatformUtcDateTime {
    param([AllowNull()][object]$Value)

    if ($null -eq $Value) {
        return $null
    }
    if ($Value -is [DateTime]) {
        return ([DateTime]$Value).ToUniversalTime()
    }
    if ($Value -is [DateTimeOffset]) {
        return ([DateTimeOffset]$Value).UtcDateTime
    }

    $text = [string]$Value
    if ($text -match '^\d{14}\.\d{6}[+-]\d{3}$') {
        try {
            return [System.Management.ManagementDateTimeConverter]::ToDateTime($text).ToUniversalTime()
        } catch {
            return $null
        }
    }
    $parsed = [DateTime]::MinValue
    if ([DateTime]::TryParse(
            $text,
            [Globalization.CultureInfo]::InvariantCulture,
            [Globalization.DateTimeStyles]::AssumeUniversal,
            [ref]$parsed)) {
        return $parsed.ToUniversalTime()
    }
    return $null
}

function Test-PlatformLaunchRelationship {
    param(
        [Parameter(Mandatory = $true)][object]$ProcessInfo,
        [Parameter(Mandatory = $true)][int]$LauncherProcessId,
        [AllowNull()][object]$LauncherCreationDate
    )

    if ([int]$ProcessInfo.ProcessId -eq $LauncherProcessId) {
        $processCreated = ConvertTo-PlatformUtcDateTime $ProcessInfo.CreationDate
        $launcherCreated = ConvertTo-PlatformUtcDateTime $LauncherCreationDate
        return $null -ne $processCreated -and $null -ne $launcherCreated -and
            $processCreated -eq $launcherCreated
    }

    if ([int]$ProcessInfo.ParentProcessId -ne $LauncherProcessId) {
        return $false
    }
    $processCreated = ConvertTo-PlatformUtcDateTime $ProcessInfo.CreationDate
    $launcherCreated = ConvertTo-PlatformUtcDateTime $LauncherCreationDate
    return $null -ne $processCreated -and $null -ne $launcherCreated -and
        $processCreated -ge $launcherCreated
}

function Get-PlatformLaunchedServiceProcesses {
    param(
        [Parameter(Mandatory = $true)][string]$ServiceName,
        [Parameter(Mandatory = $true)][int]$Port,
        [Parameter(Mandatory = $true)][int]$LauncherProcessId,
        [AllowNull()][object]$LauncherCreationDate,
        [string]$ExpectedExecutablePath,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [AllowEmptyCollection()][int[]]$ListenerProcessIds,
        [scriptblock]$ProcessSnapshot
    )

    if (-not $PSBoundParameters.ContainsKey("ListenerProcessIds")) {
        $ListenerProcessIds = @(Get-PlatformPortListenerIds -Port $Port)
    }
    $processById = @{}
    if ($null -eq $ProcessSnapshot) {
        $children = @(Get-CimInstance -ClassName Win32_Process `
            -Filter ("ParentProcessId = {0}" -f $LauncherProcessId) `
            -ErrorAction Stop)
        foreach ($child in $children) {
            $processById[[int]$child.ProcessId] = $child
        }
    } else {
        foreach ($processInfo in @(& $ProcessSnapshot)) {
            $processById[[int]$processInfo.ProcessId] = $processInfo
        }
    }

    $candidateIds = @($ListenerProcessIds) + @($LauncherProcessId)
    $candidateIds += @($processById.Values |
        Where-Object { [int]$_.ParentProcessId -eq $LauncherProcessId } |
        ForEach-Object { [int]$_.ProcessId })
    $candidateIds = @($candidateIds | Select-Object -Unique)
    foreach ($processId in $candidateIds) {
        if (-not $processById.ContainsKey([int]$processId) -and $null -eq $ProcessSnapshot) {
            $processInfo = Get-CimInstance -ClassName Win32_Process `
                -Filter ("ProcessId = {0}" -f [int]$processId) `
                -ErrorAction Stop
            if ($null -ne $processInfo) {
                $processById[[int]$processId] = $processInfo
            }
        }
        $processInfo = $processById[[int]$processId]
        if ($null -eq $processInfo) {
            continue
        }
        if (-not (Test-PlatformLaunchRelationship `
                    -ProcessInfo $processInfo `
                    -LauncherProcessId $LauncherProcessId `
                    -LauncherCreationDate $LauncherCreationDate)) {
            continue
        }
        $details = Test-PlatformProcessDetails `
            -ServiceName $ServiceName `
            -ProcessInfo $processInfo `
            -ProjectRoot $ProjectRoot `
            -ExpectedExecutablePath $ExpectedExecutablePath
        if (-not $details.Matches) {
            continue
        }

        [PSCustomObject]@{
            ServiceName = $ServiceName
            ProcessId = [int]$processInfo.ProcessId
            ParentProcessId = [int]$processInfo.ParentProcessId
            CreationDate = $processInfo.CreationDate
            ProcessInfo = $processInfo
            IsPortOwner = $ListenerProcessIds -contains [int]$processInfo.ProcessId
            IsLauncher = [int]$processInfo.ProcessId -eq $LauncherProcessId
        }
    }
}

function Stop-PlatformLaunchedProcesses {
    param(
        [Parameter(Mandatory = $true)][string]$ServiceName,
        [Parameter(Mandatory = $true)][int]$Port,
        [Parameter(Mandatory = $true)][int]$LauncherProcessId,
        [AllowNull()][object]$LauncherCreationDate,
        [string]$ExpectedExecutablePath,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [scriptblock]$ProcessSnapshot,
        [scriptblock]$StopProcess
    )

    $initialProcesses = @(Get-PlatformLaunchedServiceProcesses `
        -ServiceName $ServiceName `
        -Port $Port `
        -LauncherProcessId $LauncherProcessId `
        -LauncherCreationDate $LauncherCreationDate `
        -ExpectedExecutablePath $ExpectedExecutablePath `
        -ProjectRoot $ProjectRoot `
        -ListenerProcessIds @() `
        -ProcessSnapshot $ProcessSnapshot)
    $stopOrder = @($initialProcesses | Sort-Object @{
            Expression = { if ($_.IsLauncher) { 1 } else { 0 } }
        })
    $stoppedProcessIds = @()
    $failedProcessIds = @()
    $skippedProcessIds = @()

    foreach ($launchedProcess in $stopOrder) {
        try {
            $currentProcesses = @(Get-PlatformLaunchedServiceProcesses `
                -ServiceName $ServiceName `
                -Port $Port `
                -LauncherProcessId $LauncherProcessId `
                -LauncherCreationDate $LauncherCreationDate `
                -ExpectedExecutablePath $ExpectedExecutablePath `
                -ProjectRoot $ProjectRoot `
                -ListenerProcessIds @() `
                -ProcessSnapshot $ProcessSnapshot)
            $sameProcess = @($currentProcesses | Where-Object {
                    [int]$_.ProcessId -eq [int]$launchedProcess.ProcessId -and
                    [string]$_.CreationDate -eq [string]$launchedProcess.CreationDate
                })
            if ($sameProcess.Count -ne 1) {
                Write-Warning "Skipping rollback of $ServiceName PID $($launchedProcess.ProcessId): process identity or launch relationship changed."
                $skippedProcessIds += [int]$launchedProcess.ProcessId
                continue
            }

            if ($null -ne $StopProcess) {
                $null = & $StopProcess ([int]$launchedProcess.ProcessId) $sameProcess[0].ProcessInfo
            } else {
                $processObject = Get-Process -Id $launchedProcess.ProcessId -ErrorAction Stop
                $identity = Get-PlatformProcessIdentity `
                    -ServiceName $ServiceName `
                    -ProcessId $launchedProcess.ProcessId `
                    -ProjectRoot $ProjectRoot `
                    -ExpectedExecutablePath $ExpectedExecutablePath
                if (-not $identity.Matches -or
                    [string]$identity.CreationDate -ne [string]$launchedProcess.CreationDate) {
                    Write-Warning "Skipping rollback of $ServiceName PID $($launchedProcess.ProcessId): process identity changed during validation."
                    $skippedProcessIds += [int]$launchedProcess.ProcessId
                    continue
                }
                Stop-Process -InputObject $processObject -Force -ErrorAction Stop
            }
            $stoppedProcessIds += [int]$launchedProcess.ProcessId
        } catch {
            $failedProcessIds += [int]$launchedProcess.ProcessId
            Write-Warning "Could not roll back verified $ServiceName PID $($launchedProcess.ProcessId): $($_.Exception.Message)"
        }
    }

    [PSCustomObject]@{
        StoppedProcessIds = $stoppedProcessIds
        FailedProcessIds = $failedProcessIds
        SkippedProcessIds = $skippedProcessIds
    }
}

function Test-PlatformPortPreflight {
    param(
        [Parameter(Mandatory = $true)][int]$Port,
        [AllowEmptyCollection()]
        [Parameter(Mandatory = $true)][int[]]$ListenerProcessIds,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [scriptblock]$ProcessLookup
    )

    $definitions = Get-PlatformServiceDefinitions -ProjectRoot $ProjectRoot
    $serviceName = ($definitions.GetEnumerator() |
        Where-Object { $_.Value.Port -eq $Port } |
        Select-Object -First 1).Key
    if (-not $serviceName) {
        return [PSCustomObject]@{ Allowed = $false; ExistingExpected = $false; Reason = "unknown platform port" }
    }
    if ($ListenerProcessIds.Count -eq 0) {
        return [PSCustomObject]@{ Allowed = $true; ExistingExpected = $false; Reason = "port is free" }
    }

    $candidates = @($ListenerProcessIds | ForEach-Object {
        [PSCustomObject]@{ ServiceName = $serviceName; ProcessId = [int]$_ }
    })
    $identities = @(Get-VerifiedPlatformProcesses `
        -Candidates $candidates `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $ProcessLookup 3>$null)
    $allExpected = $identities.Count -eq $ListenerProcessIds.Count
    if ($Port -eq 5173 -and $allExpected) {
        return [PSCustomObject]@{
            Allowed = $true
            ExistingExpected = $true
            Reason = "port is owned by the expected Vite process"
        }
    }

    $reason = if ($allExpected) { "backend service is already listening" } else { "listener identity does not match the expected service" }
    [PSCustomObject]@{ Allowed = $false; ExistingExpected = $false; Reason = $reason }
}
