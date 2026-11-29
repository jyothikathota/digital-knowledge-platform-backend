# ==============================================================================
# Knowledge Commons - Digital Knowledge Platform Startup Script
# Starts Discovery Server, Microservices, API Gateway, and Frontend
# ==============================================================================

[CmdletBinding()]
param(
    [switch]$Build,
    [switch]$SkipFrontend,
    [switch]$Wait
)

$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Definition
Set-Location $ScriptDir
. (Join-Path $ScriptDir "platform-health.ps1")
. (Join-Path $ScriptDir "platform-process.ps1")

$LogsDir = Join-Path $ScriptDir "logs"
$PidFile = Join-Path $ScriptDir ".platform-pids.json"
$ReadinessDiagnosticPath = Join-Path $LogsDir "startup-readiness-diagnostics.log"
$StartupDiagnosticRunId = [guid]::NewGuid().ToString("N")

function Write-Header {
    param([string]$Text)
    Write-Host ""
    Write-Host "======================================================================" -ForegroundColor Cyan
    Write-Host "  $Text" -ForegroundColor Cyan
    Write-Host "======================================================================" -ForegroundColor Cyan
}

function Write-Success {
    param([string]$Text)
    Write-Host " [OK] $Text" -ForegroundColor Green
}

function Write-Warn {
    param([string]$Text)
    Write-Host " [WARN] $Text" -ForegroundColor Yellow
}

function Write-Failure {
    param([string]$Text)
    Write-Host " [FAIL] $Text" -ForegroundColor Red
}

function Write-Info {
    param([string]$Text)
    Write-Host " [INFO] $Text" -ForegroundColor Gray
}

Write-Header "Knowledge Commons - Digital Knowledge Platform Startup"

# 1. Service Definitions
$Services = @(
    @{ Name = "discovery-server"; Port = 8761; Jar = "discovery-server\target\discovery-server-1.0.0.jar"; HealthUrl = "http://localhost:8761/eureka/apps" },
    @{ Name = "auth-service";     Port = 8081; Jar = "auth-service\target\auth-service-1.0.0.jar";         HealthUrl = "http://localhost:8081/api/auth/validate" },
    @{ Name = "content-service";  Port = 8082; Jar = "content-service\target\content-service-1.0.0.jar";      HealthUrl = "http://localhost:8082/api/content/health" },
    @{ Name = "access-service";   Port = 8083; Jar = "access-service\target\access-service-1.0.0.jar";        HealthUrl = "http://localhost:8083/actuator/health" },
    @{ Name = "usage-service";    Port = 8084; Jar = "usage-service\target\usage-service-1.0.0.jar";         HealthUrl = "http://localhost:8084/actuator/health" },
    @{ Name = "api-gateway";      Port = 8000; Jar = "api-gateway\target\api-gateway-1.0.0.jar";           HealthUrl = "http://localhost:8000/actuator/health" }
)

# 2. Validate configuration and process prerequisites before launching anything
if ([string]::IsNullOrWhiteSpace($env:JWT_SECRET)) {
    Write-Failure "JWT_SECRET is required. Configure one shared key before starting the platform; no key was generated."
    exit 1
}

$jwtSecretLength = [System.Text.Encoding]::UTF8.GetByteCount($env:JWT_SECRET)
if ($jwtSecretLength -lt 32) {
    Write-Failure "JWT_SECRET must be at least 32 UTF-8 bytes. The value was not displayed."
    exit 1
}
Write-Success "JWT_SECRET is configured (value hidden)."

Write-Info "Checking prerequisites..."
$javaCmd = Get-Command java -ErrorAction SilentlyContinue
if ($null -eq $javaCmd) {
    Write-Failure "Java is not installed or not in PATH. Please install Java 21 or newer."
    exit 1
}

function Invoke-PrerequisiteCommand {
    param(
        [Parameter(Mandatory = $true)][string]$FilePath,
        [Parameter(Mandatory = $true)][string]$Arguments
    )

    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $FilePath
    $startInfo.Arguments = $Arguments
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true

    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $startInfo
    try {
        if (-not $process.Start()) {
            throw "Could not start executable: $FilePath"
        }
        $stdoutTask = $process.StandardOutput.ReadToEndAsync()
        $stderrTask = $process.StandardError.ReadToEndAsync()
        $process.WaitForExit()
        $output = @(
            $stdoutTask.GetAwaiter().GetResult()
            $stderrTask.GetAwaiter().GetResult()
        ) -join [Environment]::NewLine
        [PSCustomObject]@{
            ExitCode = $process.ExitCode
            Output = $output.Trim()
        }
    } finally {
        $process.Dispose()
    }
}

function ConvertFrom-JavaVersionOutput {
    param([Parameter(Mandatory = $true)][string]$Output)

    $match = [regex]::Match(
        $Output,
        '(?im)^\s*(?:openjdk|java)\s+(?:version\s+)?["'']?(?<version>\d+(?:\.\d+){1,3})'
    )
    if (-not $match.Success) {
        throw "Unrecognized output from java -version."
    }

    $versionText = $match.Groups["version"].Value
    try {
        $version = [Version]::Parse($versionText)
    } catch {
        throw "Could not parse Java version '$versionText'."
    }
    [PSCustomObject]@{
        Version = $version
        VersionText = $versionText
    }
}

try {
    $javaResult = Invoke-PrerequisiteCommand -FilePath $javaCmd.Source -Arguments "-version"
    if ($javaResult.ExitCode -ne 0) {
        throw "java -version exited with code $($javaResult.ExitCode)."
    }
    $javaVersion = ConvertFrom-JavaVersionOutput -Output $javaResult.Output
} catch {
    Write-Failure "Could not determine Java version. Install Java 21 or newer and ensure java is available in PATH. $($_.Exception.Message)"
    exit 1
}
if ($javaVersion.Version.Major -lt 21) {
    Write-Failure "Java 21 or newer is required because the project compiles for Java 21. Detected Java $($javaVersion.VersionText)."
    exit 1
}
Write-Success "Java $($javaVersion.VersionText) detected."

$FrontendAlreadyRunning = $false
$nodeCmd = $null
$viteEntry = Join-Path $ScriptDir "frontend\node_modules\vite\bin\vite.js"
if (-not $SkipFrontend) {
    $nodeCmd = Get-Command node -ErrorAction SilentlyContinue
    if ($null -eq $nodeCmd) {
        Write-Failure "Node.js is required when the frontend is included."
        exit 1
    }
    if (-not (Test-Path -LiteralPath $viteEntry -PathType Leaf)) {
        Write-Failure "Vite is not installed at the expected frontend path. Install frontend dependencies before startup."
        exit 1
    }
    try {
        $nodeResult = Invoke-PrerequisiteCommand -FilePath $nodeCmd.Source -Arguments "--version"
        if ($nodeResult.ExitCode -ne 0) {
            throw "node --version exited with code $($nodeResult.ExitCode)."
        }
        $nodeVersionMatch = [regex]::Match($nodeResult.Output, '(?m)^\s*v?(?<version>\d+\.\d+\.\d+)\s*$')
        if (-not $nodeVersionMatch.Success) {
            throw "Unrecognized output from node --version."
        }
        Write-Success "Node.js $($nodeVersionMatch.Groups["version"].Value) detected."
    } catch {
        Write-Failure "Could not determine Node.js version. Ensure Node.js is installed and available in PATH. $($_.Exception.Message)"
        exit 1
    }
}

$TrackedProcesses = [ordered]@{}
try {
    $TrackedProcesses = Read-PlatformPidFile -Path $PidFile -ProjectRoot $ScriptDir
} catch {
    Write-Failure "Cannot safely read PID tracking data: $($_.Exception.Message)"
    exit 1
}

$portConflicts = @()
foreach ($service in $Services) {
    $listenerIds = @(Get-PlatformPortListenerIds -Port $service.Port)
    $portCheck = Test-PlatformPortPreflight `
        -Port $service.Port `
        -ListenerProcessIds $listenerIds `
        -ProjectRoot $ScriptDir
    if (-not $portCheck.Allowed) {
        $portConflicts += "$($service.Name):$($service.Port) ($($portCheck.Reason))"
    }
}

if (-not $SkipFrontend) {
    $frontendListenerIds = @(Get-PlatformPortListenerIds -Port 5173)
    $frontendPortCheck = Test-PlatformPortPreflight `
        -Port 5173 `
        -ListenerProcessIds $frontendListenerIds `
        -ProjectRoot $ScriptDir
    if (-not $frontendPortCheck.Allowed) {
        $portConflicts += "frontend:5173 ($($frontendPortCheck.Reason))"
    } elseif ($frontendPortCheck.ExistingExpected) {
        $frontendProbe = Invoke-PlatformHttpProbe -Uri "http://localhost:5173" -TimeoutSeconds 3
        if (-not $frontendProbe.IsHealthy) {
            $httpResult = if ($null -ne $frontendProbe.StatusCode) {
                "HTTP $($frontendProbe.StatusCode) $($frontendProbe.StatusDescription)"
            } else {
                "no HTTP response ($($frontendProbe.ErrorCategory))"
            }
            $portConflicts += "frontend:5173 (verified Vite listener is not HTTP healthy: $httpResult)"
        } else {
            $FrontendAlreadyRunning = $true
            Write-Success "Existing Vite listener on port 5173 is verified and HTTP healthy."
        }
    }
}

if ($portConflicts.Count -gt 0) {
    Write-Failure ("Coordinated startup aborted before launching services: " + ($portConflicts -join "; "))
    Write-Host "Existing processes were not stopped." -ForegroundColor Yellow
    exit 1
}

try {
    Write-PlatformPidFile -Path $PidFile -Processes $TrackedProcesses
} catch {
    Write-Failure "Cannot safely update PID tracking data: $($_.Exception.Message)"
    exit 1
}

if (-not (Test-Path $LogsDir)) {
    New-Item -ItemType Directory -Path $LogsDir | Out-Null
}

# 3. Check artifacts before startup
$needsBuild = $Build
foreach ($s in $Services) {
    $jarCheckPath = Join-Path $ScriptDir $s.Jar
    if (-not (Test-Path $jarCheckPath)) {
        Write-Warn "JAR missing: $($s.Jar)"
        $needsBuild = $true
        continue
    }

    $moduleDir = Split-Path -Parent (Split-Path -Parent $jarCheckPath)
    $buildInputs = @(
        Get-Item (Join-Path $ScriptDir "pom.xml")
        Get-Item (Join-Path $moduleDir "pom.xml")
        Get-ChildItem (Join-Path $moduleDir "src") -File -Recurse
    )
    $newestInput = $buildInputs | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($newestInput.LastWriteTime -gt (Get-Item $jarCheckPath).LastWriteTime) {
        Write-Warn "Build inputs are newer than JAR: $($s.Jar)"
        $needsBuild = $true
    }
}

if ($needsBuild) {
    Write-Info "Compiling and packaging microservices using Maven wrapper..."
    & .\mvnw.cmd package -DskipTests
    if ($LASTEXITCODE -ne 0) {
        Write-Failure "Maven build failed! Please review build errors."
        exit 1
    }
    Write-Success "All microservices packaged successfully into JARs."
}

# 4. Helper Functions
function Test-PortListening {
    param([int]$Port)
    return (@(Get-PlatformPortListenerIds -Port $Port).Count -gt 0)
}

function Wait-ForHttp {
    param(
        [string]$Url,
        [int]$Port,
        [string]$ServiceName,
        [int]$LauncherProcessId,
        [object]$LauncherCreationDate,
        [string]$ExpectedExecutablePath,
        [int]$TimeoutSeconds = 45
    )
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $lastProbe = $null
    $listenerMismatch = $false
    while ($sw.Elapsed.TotalSeconds -lt $TimeoutSeconds) {
        $lastProbe = Invoke-PlatformHttpProbe -Uri $Url -TimeoutSeconds 3
        $listenerIds = @(Get-PlatformPortListenerIds -Port $Port)
        $launchedProcesses = @(Get-PlatformLaunchedServiceProcesses `
            -ServiceName $ServiceName `
            -Port $Port `
            -LauncherProcessId $LauncherProcessId `
            -LauncherCreationDate $LauncherCreationDate `
            -ExpectedExecutablePath $ExpectedExecutablePath `
            -ProjectRoot $ScriptDir `
            -ListenerProcessIds $listenerIds)
        $portOwners = @($launchedProcesses | Where-Object { $_.IsPortOwner })
        $expectedProcess = if ($portOwners.Count -eq 1) { $portOwners[0] } else { $null }
        $readiness = Test-PlatformHttpReadiness `
            -Probe $lastProbe `
            -ExpectedProcessId $(if ($null -ne $expectedProcess) { $expectedProcess.ProcessId } else { 0 }) `
            -ExpectedIdentityVerified ($null -ne $expectedProcess) `
            -ListenerProcessIds $listenerIds
        if ($readiness.IsReady) {
            $dur = [math]::Round($sw.Elapsed.TotalSeconds, 1)
            Write-Success "$ServiceName returned HTTP 200 from verified project PID $($expectedProcess.ProcessId) in ${dur}s."
            return $expectedProcess
        }
        if ($lastProbe.StatusCode -eq 200 -and -not $readiness.IsReady) {
            $listenerMismatch = $true
        }
        Start-Sleep -Milliseconds 900
    }

    if ($lastProbe -and $null -ne $lastProbe.StatusCode) {
        $lastResult = "HTTP $($lastProbe.StatusCode) $($lastProbe.StatusDescription)"
    } elseif ($lastProbe) {
        $lastResult = "no HTTP response ($($lastProbe.ErrorCategory))"
    } else {
        $lastResult = "no HTTP probe completed"
    }
    if ($listenerMismatch) {
        $lastResult += "; port $Port was not owned by a verified $ServiceName process launched from PID $LauncherProcessId"
    }
    Write-Failure "$ServiceName readiness timed out: $lastResult from $Url."
    return $null
}

$LaunchedByThisRun = [ordered]@{}
$CurrentServiceName = "preflight"

function Save-TrackedProcesses {
    Write-PlatformPidFile -Path $PidFile -Processes $TrackedProcesses
}

function Start-ServiceInstance {
    param([hashtable]$ServiceInfo)

    $name = $ServiceInfo.Name
    $port = $ServiceInfo.Port
    $jarFullPath = Join-Path $ScriptDir $ServiceInfo.Jar
    if (Test-PortListening -Port $port) {
        throw "Cannot start $name because port $port became occupied after preflight."
    }

    Write-Info "Launching $name on port $port..."
    $outLog = Join-Path $LogsDir "$name.log"
    $errLog = Join-Path $LogsDir "$name.err.log"
    $javaArguments = @(
        "-Xms64m",
        "-Xmx256m",
        "-Dfile.encoding=UTF-8",
        "-jar",
        "`"$jarFullPath`""
    )
    if ($name -eq "auth-service") {
        $javaArguments += "--spring.profiles.active=dev"
    }

    $proc = Start-Process -FilePath $javaCmd.Source `
        -ArgumentList $javaArguments `
        -RedirectStandardOutput $outLog `
        -RedirectStandardError $errLog `
        -NoNewWindow `
        -PassThru

    $identity = Get-PlatformProcessIdentity `
        -ServiceName $name `
        -ProcessId $proc.Id `
        -ProjectRoot $ScriptDir
    $launcherCreationDate = $identity.CreationDate
    if ($null -eq $launcherCreationDate) {
        try {
            $launcherCreationDate = $proc.StartTime
        } catch {
            $launcherCreationDate = $null
        }
    }
    $LaunchedByThisRun[$name] = [PSCustomObject]@{
        LauncherProcessId = $proc.Id
        LauncherCreationDate = $launcherCreationDate
        ExpectedExecutablePath = $null
        Port = $port
        ServiceProcessId = $null
        ServiceCreationDate = $null
    }

    $serviceProcess = Wait-ForHttp `
        -Url $ServiceInfo.HealthUrl `
        -Port $port `
        -ServiceName $name `
        -LauncherProcessId $proc.Id `
        -LauncherCreationDate $launcherCreationDate `
        -TimeoutSeconds 50
    if ($null -eq $serviceProcess) {
        Write-Failure "$name did not become ready (launcher PID $($proc.Id)). Check log: $outLog"
        return $null
    }

    $LaunchedByThisRun[$name].ServiceProcessId = $serviceProcess.ProcessId
    $LaunchedByThisRun[$name].ServiceCreationDate = $serviceProcess.CreationDate
    $LaunchedByThisRun[$name].ExpectedExecutablePath = $serviceProcess.ProcessInfo.ExecutablePath
    $TrackedProcesses[$name] = $serviceProcess.ProcessId
    Save-TrackedProcesses
    Write-Success "$name is HTTP healthy (PID $($serviceProcess.ProcessId))."
    return $serviceProcess
}

function Start-FrontendInstance {
    $frontendDir = Join-Path $ScriptDir "frontend"
    $frontendLog = Join-Path $LogsDir "frontend.log"
    $frontendErr = Join-Path $LogsDir "frontend.err.log"
    Write-Info "Launching Vite directly with Node.js on port 5173..."
    $proc = Start-Process -FilePath $nodeCmd.Source `
        -ArgumentList @("`"$viteEntry`"") `
        -WorkingDirectory $frontendDir `
        -RedirectStandardOutput $frontendLog `
        -RedirectStandardError $frontendErr `
        -NoNewWindow `
        -PassThru

    $identity = Get-PlatformProcessIdentity `
        -ServiceName "frontend" `
        -ProcessId $proc.Id `
        -ProjectRoot $ScriptDir `
        -ExpectedExecutablePath $nodeCmd.Source
    $launcherCreationDate = $identity.CreationDate
    if ($null -eq $launcherCreationDate) {
        try {
            $launcherCreationDate = $proc.StartTime
        } catch {
            $launcherCreationDate = $null
        }
    }
    $LaunchedByThisRun["frontend"] = [PSCustomObject]@{
        LauncherProcessId = $proc.Id
        LauncherCreationDate = $launcherCreationDate
        ExpectedExecutablePath = $nodeCmd.Source
        Port = 5173
        ServiceProcessId = $null
        ServiceCreationDate = $null
    }

    $serviceProcess = Wait-ForHttp `
        -Url "http://localhost:5173" `
        -Port 5173 `
        -ServiceName "frontend" `
        -LauncherProcessId $proc.Id `
        -LauncherCreationDate $launcherCreationDate `
        -ExpectedExecutablePath $nodeCmd.Source `
        -TimeoutSeconds 20
    if ($null -eq $serviceProcess) {
        Write-Failure "Frontend did not become ready (PID $($proc.Id)); check $frontendLog."
        return $null
    }
    $LaunchedByThisRun["frontend"].ServiceProcessId = $serviceProcess.ProcessId
    $LaunchedByThisRun["frontend"].ServiceCreationDate = $serviceProcess.CreationDate
    $TrackedProcesses["frontend"] = $serviceProcess.ProcessId
    Save-TrackedProcesses
    Write-Success "Frontend is HTTP healthy on http://localhost:5173 (PID $($serviceProcess.ProcessId))."
    return $serviceProcess
}

function Invoke-SafeRollback {
    if ($LaunchedByThisRun.Count -eq 0) {
        Write-Info "No services were launched by this invocation."
        return
    }

    $launchNames = @($LaunchedByThisRun.Keys)
    [array]::Reverse($launchNames)
    Write-Warn ("Startup launched this invocation: " + (($LaunchedByThisRun.GetEnumerator() |
        ForEach-Object { "$($_.Key) (launcher PID $($_.Value.LauncherProcessId))" }) -join ", "))

    foreach ($name in $launchNames) {
        $record = $LaunchedByThisRun[$name]
        $keepTrackedProcess = $false
        try {
            $rollbackResult = Stop-PlatformLaunchedProcesses `
                -ServiceName $name `
                -Port $record.Port `
                -LauncherProcessId $record.LauncherProcessId `
                -LauncherCreationDate $record.LauncherCreationDate `
                -ExpectedExecutablePath $record.ExpectedExecutablePath `
                -ProjectRoot $ScriptDir
            foreach ($stoppedProcessId in $rollbackResult.StoppedProcessIds) {
                Write-Info "Rolled back verified $name PID $stoppedProcessId, launched by this invocation."
            }
            if ($rollbackResult.FailedProcessIds.Count -gt 0) {
                $keepTrackedProcess = $true
            }
        } catch {
            $keepTrackedProcess = $true
            Write-Warn "Could not safely roll back ${name}: $($_.Exception.Message)"
        }

        if (-not $keepTrackedProcess -and $TrackedProcesses.Contains($name) -and
            $null -ne $record.ServiceProcessId -and
            [int]$TrackedProcesses[$name] -eq [int]$record.ServiceProcessId) {
            $TrackedProcesses.Remove($name)
        }
    }

    try {
        Save-TrackedProcesses
    } catch {
        Write-Warn "Could not update PID tracking after rollback: $($_.Exception.Message)"
    }
}

try {
    # 5. Step 1: Start Discovery Server (Port 8761)
    Write-Header "Step 1: Starting Eureka Discovery Server"
    $CurrentServiceName = "discovery-server"
    $discoveryService = $Services | Where-Object { $_.Name -eq "discovery-server" }
    if ($null -eq (Start-ServiceInstance -ServiceInfo $discoveryService)) {
        throw "discovery-server failed readiness."
    }

    # 6. Step 2: Start Domain Microservices
    Write-Header "Step 2: Starting Backend Microservices"
    $domainServices = $Services | Where-Object { $_.Name -in @("auth-service", "content-service", "access-service", "usage-service") }
    foreach ($s in $domainServices) {
        $CurrentServiceName = $s.Name
        if ($null -eq (Start-ServiceInstance -ServiceInfo $s)) {
            throw "$($s.Name) failed readiness."
        }
    }

    Write-Info "Allowing microservices to register with Eureka Discovery registry..."
    Start-Sleep -Seconds 3

    # 7. Step 3: Start API Gateway (Port 8000)
    Write-Header "Step 3: Starting API Gateway"
    $CurrentServiceName = "api-gateway"
    $gatewayService = $Services | Where-Object { $_.Name -eq "api-gateway" }
    if ($null -eq (Start-ServiceInstance -ServiceInfo $gatewayService)) {
        throw "api-gateway failed readiness."
    }

    # 8. Step 4: Start Frontend (Port 5173)
    if (-not $SkipFrontend) {
        $CurrentServiceName = "frontend"
        Write-Header "Step 4: Starting Frontend (Vite)"
        if ($FrontendAlreadyRunning) {
            Write-Success "Using the pre-existing verified Vite process on port 5173; it is not owned by this invocation."
        } elseif ($null -eq (Start-FrontendInstance)) {
            throw "frontend failed readiness."
        }
    }

    # 9. Final HTTP Health Summary
    Write-Header "System Health and Ready Status"
    $allChecks = @()
    foreach ($s in $Services) {
        $listenerIds = @(Get-PlatformPortListenerIds -Port $s.Port)
        $expectedPid = if ($TrackedProcesses.Contains($s.Name)) {
            [int]$TrackedProcesses[$s.Name]
        } else {
            0
        }
        $identityResults = @()
        $identityReason = "no tracked PID"
        if ($expectedPid -gt 0) {
            $identity = Get-PlatformProcessIdentity `
                -ServiceName $s.Name `
                -ProcessId $expectedPid `
                -ProjectRoot $ScriptDir
            $identityResults = @($identity)
            $identityReason = $identity.Reason
            if (-not $identity.Matches) {
                Write-Warning "Ignoring stale or reused PID $($identity.ProcessId) for $($identity.ServiceName): $($identity.Reason)."
            }
        }
        $identityVerified = $identityResults.Count -eq 1 -and $identityResults[0].Matches
        $expectedIsSoleListener = $expectedPid -gt 0 -and
            $listenerIds.Count -eq 1 -and
            $listenerIds -contains $expectedPid
        $ownsPort = $expectedIsSoleListener -and $identityVerified
        $probe = Invoke-PlatformHttpProbe -Uri $s.HealthUrl -TimeoutSeconds 3
        $isListening = $listenerIds.Count -gt 0
        $httpIsOk = $probe.StatusCode -eq 200
        $isHealthy = $httpIsOk -and $ownsPort
        Write-PlatformReadinessDiagnostic `
            -Path $ReadinessDiagnosticPath `
            -RunId $StartupDiagnosticRunId `
            -ServiceName $s.Name `
            -Port $s.Port `
            -ExpectedProcessId $expectedPid `
            -ListenerProcessIds $listenerIds `
            -ExpectedIsSoleListener $expectedIsSoleListener `
            -IdentityVerified $identityVerified `
            -IdentityResults $identityResults `
            -IdentityReason $identityReason `
            -HttpStatusCode $probe.StatusCode `
            -IsReady $isHealthy
        $httpStatus = if ($null -ne $probe.StatusCode) {
            "$($probe.StatusCode) $($probe.StatusDescription)"
        } else {
            "NO RESPONSE ($($probe.ErrorCategory))"
        }
        $statusText = if ($isHealthy) { "HEALTHY" } elseif ($isListening) { "UNHEALTHY" } else { "DOWN" }
        $allChecks += [PSCustomObject]@{
            Service = $s.Name
            Port = $s.Port
            Listening = if ($isListening) { "YES" } else { "NO" }
            ExpectedListener = if ($ownsPort) { "YES" } else { "NO" }
            HTTP = $httpStatus
            Status = $statusText
            HealthUrl = $s.HealthUrl
        }
    }

    if (-not $SkipFrontend) {
        $frontendListenerIds = @(Get-PlatformPortListenerIds -Port 5173)
        $frontendOwnsPort = $false
        $frontendExpectedPid = 0
        $frontendExpectedIsSoleListener = $false
        $frontendIdentityResults = @()
        $frontendIdentityReason = "no tracked PID"
        $frontendIdentityVerified = $false
        if ($TrackedProcesses.Contains("frontend")) {
            $frontendPid = [int]$TrackedProcesses["frontend"]
            $frontendExpectedPid = $frontendPid
            $frontendIdentity = Get-PlatformProcessIdentity `
                -ServiceName "frontend" `
                -ProcessId $frontendPid `
                -ProjectRoot $ScriptDir
            $frontendIdentityResults = @($frontendIdentity)
            $frontendIdentityReason = $frontendIdentity.Reason
            $frontendIdentityVerified = $frontendIdentity.Matches
            if (-not $frontendIdentity.Matches) {
                Write-Warning "Ignoring stale or reused PID $($frontendIdentity.ProcessId) for $($frontendIdentity.ServiceName): $($frontendIdentity.Reason)."
            }
            $frontendExpectedIsSoleListener = $frontendListenerIds.Count -eq 1 -and
                $frontendListenerIds -contains $frontendPid
            $frontendOwnsPort = $frontendListenerIds.Count -eq 1 -and
                $frontendListenerIds -contains $frontendPid -and
                $frontendIdentityVerified
        } else {
            $finalFrontendPreflight = Test-PlatformPortPreflight `
                -Port 5173 `
                -ListenerProcessIds $frontendListenerIds `
                -ProjectRoot $ScriptDir
            $frontendOwnsPort = $finalFrontendPreflight.Allowed -and $finalFrontendPreflight.ExistingExpected
            $frontendIdentityReason = $finalFrontendPreflight.Reason
            foreach ($listenerPid in $frontendListenerIds) {
                $frontendIdentityResults += Get-PlatformProcessIdentity `
                    -ServiceName "frontend" `
                    -ProcessId ([int]$listenerPid) `
                    -ProjectRoot $ScriptDir
            }
            $frontendIdentityVerified = $finalFrontendPreflight.Allowed -and
                $finalFrontendPreflight.ExistingExpected
        }
        $frontendProbe = Invoke-PlatformHttpProbe -Uri "http://localhost:5173" -TimeoutSeconds 3
        $frontendListening = $frontendListenerIds.Count -gt 0
        $frontendHttpIsOk = $frontendProbe.StatusCode -eq 200
        $frontendHealthy = $frontendHttpIsOk -and $frontendOwnsPort
        Write-PlatformReadinessDiagnostic `
            -Path $ReadinessDiagnosticPath `
            -RunId $StartupDiagnosticRunId `
            -ServiceName "frontend" `
            -Port 5173 `
            -ExpectedProcessId $frontendExpectedPid `
            -ListenerProcessIds $frontendListenerIds `
            -ExpectedIsSoleListener $frontendExpectedIsSoleListener `
            -IdentityVerified $frontendIdentityVerified `
            -IdentityResults $frontendIdentityResults `
            -IdentityReason $frontendIdentityReason `
            -HttpStatusCode $frontendProbe.StatusCode `
            -IsReady $frontendHealthy
        $frontendHttp = if ($null -ne $frontendProbe.StatusCode) {
            "$($frontendProbe.StatusCode) $($frontendProbe.StatusDescription)"
        } else {
            "NO RESPONSE ($($frontendProbe.ErrorCategory))"
        }
        $allChecks += [PSCustomObject]@{
            Service = "frontend"
            Port = 5173
            Listening = if ($frontendListening) { "YES" } else { "NO" }
            ExpectedListener = if ($frontendOwnsPort) { "YES" } else { "NO" }
            HTTP = $frontendHttp
            Status = if ($frontendHealthy) { "HEALTHY" } elseif ($frontendListening) { "UNHEALTHY" } else { "DOWN" }
            HealthUrl = "http://localhost:5173"
        }
    }

    $allChecks | Format-Table -AutoSize
    $failedChecks = @($allChecks | Where-Object { $_.Status -ne "HEALTHY" })
    if ($failedChecks.Count -gt 0) {
        $CurrentServiceName = ($failedChecks | ForEach-Object { $_.Service }) -join ", "
        throw "Final HTTP readiness failed for: $CurrentServiceName."
    }
} catch {
    Write-Failure "Startup failed while handling ${CurrentServiceName}: $($_.Exception.Message)"
    Invoke-SafeRollback
    exit 1
}

Write-Host "======================================================================" -ForegroundColor Green
Write-Host "  Platform is HTTP ready for review!" -ForegroundColor Green
Write-Host "======================================================================" -ForegroundColor Green
Write-Host "  Frontend URL:        http://localhost:5173" -ForegroundColor Cyan
Write-Host "  API Gateway:         http://localhost:8000" -ForegroundColor Cyan
Write-Host "  Eureka Dashboard:    http://localhost:8761" -ForegroundColor Cyan
Write-Host ""
Write-Host "  Auth demo accounts require all DEMO_* environment variables before startup." -ForegroundColor Yellow
Write-Host "  Demo account initialization is skipped when any required value is missing." -ForegroundColor Yellow
Write-Host ""
Write-Host "  To stop all services safely, run: .\stop-platform.ps1" -ForegroundColor Gray
Write-Host "  To check status at any time, run: .\status-platform.ps1" -ForegroundColor Gray
Write-Host "======================================================================" -ForegroundColor Green

if ($Wait) {
    Write-Host ""
    Write-Host "Platform is running in supervisor mode. Press Ctrl+C to stop all services." -ForegroundColor Cyan
    try {
        while ($true) {
            Start-Sleep -Seconds 10
        }
    } finally {
        Write-Host "Stopping platform services..." -ForegroundColor Yellow
        & (Join-Path $ScriptDir "stop-platform.ps1")
    }
}
