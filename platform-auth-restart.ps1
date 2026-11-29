function Test-PlatformAuthEurekaRegistration {
    param(
        [AllowNull()][object]$StatusCode,
        [AllowNull()][string]$Content
    )

    if ($null -eq $StatusCode -or [int]$StatusCode -ne 200) {
        return [PSCustomObject]@{
            IsRegistered = $false
            StatusCode = $StatusCode
            Reason = "Eureka did not return HTTP 200"
        }
    }

    try {
        $payload = $Content | ConvertFrom-Json -ErrorAction Stop
    } catch {
        return [PSCustomObject]@{
            IsRegistered = $false
            StatusCode = [int]$StatusCode
            Reason = "Eureka response was not valid JSON"
        }
    }

    $application = $payload.application
    if ($null -eq $application -or [string]$application.name -ine "AUTH-SERVICE") {
        return [PSCustomObject]@{
            IsRegistered = $false
            StatusCode = [int]$StatusCode
            Reason = "Auth application was not present in Eureka"
        }
    }

    foreach ($instance in @($application.instance)) {
        if ([string]$instance.instanceId -ine "auth-service:8081" -or
            [string]$instance.app -ine "AUTH-SERVICE" -or
            [string]$instance.status -ine "UP") {
            continue
        }

        $instancePort = 0
        if ([int]::TryParse([string]$instance.port.'$', [ref]$instancePort) -and
            $instancePort -eq 8081 -and
            [string]$instance.port.'@enabled' -ine "false") {
            return [PSCustomObject]@{
                IsRegistered = $true
                StatusCode = [int]$StatusCode
                Reason = "Auth instance is UP in Eureka"
            }
        }
    }

    [PSCustomObject]@{
        IsRegistered = $false
        StatusCode = [int]$StatusCode
        Reason = "Eureka has no UP Auth instance on port 8081"
    }
}

function Invoke-PlatformAuthEurekaProbe {
    param(
        [string]$Uri = "http://localhost:8761/eureka/apps/AUTH-SERVICE",
        [ValidateRange(1, 60)][int]$TimeoutSeconds = 3
    )

    try {
        $response = Invoke-WebRequest `
            -Uri $Uri `
            -Method Get `
            -Headers @{ Accept = "application/json" } `
            -UseBasicParsing `
            -TimeoutSec $TimeoutSeconds `
            -ErrorAction Stop
    } catch {
        $statusCode = $null
        if ($null -ne $_.Exception.Response) {
            try {
                $statusCode = [int]$_.Exception.Response.StatusCode
            } catch {
                $statusCode = $null
            }
        }
        return [PSCustomObject]@{
            IsRegistered = $false
            StatusCode = $statusCode
            Reason = "Eureka request failed ($($_.Exception.GetType().Name))"
        }
    }

    Test-PlatformAuthEurekaRegistration `
        -StatusCode ([int]$response.StatusCode) `
        -Content ([string]$response.Content)
}

function Test-PlatformAuthServiceReadiness {
    param(
        [Parameter(Mandatory = $true)][object]$HealthProbe,
        [Parameter(Mandatory = $true)][int]$ExpectedProcessId,
        [Parameter(Mandatory = $true)][bool]$ExpectedIdentityVerified,
        [Parameter(Mandatory = $true)]
        [AllowEmptyCollection()]
        [int[]]$ListenerProcessIds,
        [Parameter(Mandatory = $true)][object]$EurekaRegistration
    )

    $httpReadiness = Test-PlatformHttpReadiness `
        -Probe $HealthProbe `
        -ExpectedProcessId $ExpectedProcessId `
        -ExpectedIdentityVerified $ExpectedIdentityVerified `
        -ListenerProcessIds $ListenerProcessIds
    [PSCustomObject]@{
        IsReady = $httpReadiness.IsReady -and $EurekaRegistration.IsRegistered
        HttpReady = $httpReadiness.IsReady
        EurekaRegistered = [bool]$EurekaRegistration.IsRegistered
        ExpectedListener = $httpReadiness.ExpectedListener
    }
}

function Remove-PlatformAuthPidTracking {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [scriptblock]$ProcessLookup
    )

    $tracked = Read-PlatformPidFile `
        -Path $Path `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $ProcessLookup
    if ($tracked.Contains("auth-service")) {
        $tracked.Remove("auth-service")
        Write-PlatformPidFile -Path $Path -Processes $tracked
    }
    $tracked
}

function Save-VerifiedPlatformAuthPidTracking {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [Parameter(Mandatory = $true)][int]$ProcessId,
        [scriptblock]$ProcessLookup
    )

    $initialIdentity = Get-PlatformProcessIdentity `
        -ServiceName "auth-service" `
        -ProcessId $ProcessId `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $ProcessLookup
    if (-not $initialIdentity.Matches -or $null -eq $initialIdentity.CreationDate) {
        throw "Refusing to track an unverified Auth PID."
    }

    $expectedExecutablePath = [string]$initialIdentity.ProcessInfo.ExecutablePath
    $confirmedIdentity = Get-PlatformProcessIdentity `
        -ServiceName "auth-service" `
        -ProcessId $ProcessId `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $ProcessLookup `
        -ExpectedExecutablePath $expectedExecutablePath
    if (-not (Test-PlatformSameProcessInstance `
            -Identity $confirmedIdentity `
            -ServiceName "auth-service" `
            -ProcessId $ProcessId `
            -CreationDate $initialIdentity.CreationDate)) {
        throw "Refusing to track an Auth PID whose identity changed during validation."
    }

    $tracked = Read-PlatformPidFile `
        -Path $Path `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $ProcessLookup
    $finalIdentity = Get-PlatformProcessIdentity `
        -ServiceName "auth-service" `
        -ProcessId $ProcessId `
        -ProjectRoot $ProjectRoot `
        -ProcessLookup $ProcessLookup `
        -ExpectedExecutablePath $expectedExecutablePath
    if (-not (Test-PlatformSameProcessInstance `
            -Identity $finalIdentity `
            -ServiceName "auth-service" `
            -ProcessId $ProcessId `
            -CreationDate $initialIdentity.CreationDate)) {
        throw "Refusing to write tracking after Auth process identity changed."
    }

    $tracked["auth-service"] = $ProcessId
    Write-PlatformPidFile -Path $Path -Processes $tracked
    [PSCustomObject]@{
        ProcessId = $ProcessId
        CreationDate = $finalIdentity.CreationDate
        ExecutablePath = $finalIdentity.ProcessInfo.ExecutablePath
    }
}

function Preserve-PlatformAuthProcessAfterRollback {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$ProjectRoot,
        [Parameter(Mandatory = $true)]
        [AllowEmptyCollection()]
        [object[]]$SurvivingProcesses,
        [Parameter(Mandatory = $true)]
        [AllowEmptyCollection()]
        [int[]]$ListenerProcessIds,
        [scriptblock]$ProcessLookup
    )

    $serviceProcesses = @($SurvivingProcesses | Where-Object {
            $_.ServiceName -eq "auth-service"
        })
    $portOwners = @($serviceProcesses | Where-Object { $_.IsPortOwner })
    $processToTrack = $null
    if ($portOwners.Count -eq 1) {
        $processToTrack = $portOwners[0]
    } elseif ($portOwners.Count -gt 1 -or $ListenerProcessIds.Count -gt 1) {
        return [PSCustomObject]@{
            Tracked = $false
            ProcessId = 0
            Reason = "multiple Auth candidates prevent unambiguous PID tracking"
        }
    } elseif ($ListenerProcessIds.Count -eq 1) {
        $listenerIdentity = Get-PlatformProcessIdentity `
            -ServiceName "auth-service" `
            -ProcessId ([int]$ListenerProcessIds[0]) `
            -ProjectRoot $ProjectRoot `
            -ProcessLookup $ProcessLookup
        if ($listenerIdentity.Matches -and $null -ne $listenerIdentity.CreationDate) {
            $processToTrack = [PSCustomObject]@{
                ProcessId = [int]$listenerIdentity.ProcessId
                CreationDate = $listenerIdentity.CreationDate
                ProcessInfo = $listenerIdentity.ProcessInfo
            }
        }
    } elseif ($serviceProcesses.Count -eq 1) {
        $processToTrack = $serviceProcesses[0]
    } elseif ($serviceProcesses.Count -gt 1) {
        return [PSCustomObject]@{
            Tracked = $false
            ProcessId = 0
            Reason = "multiple surviving Auth processes prevent unambiguous PID tracking"
        }
    }

    if ($null -eq $processToTrack) {
        return [PSCustomObject]@{
            Tracked = $false
            ProcessId = 0
            Reason = "no surviving verified Auth process"
        }
    }

    $trackedProcess = Save-VerifiedPlatformAuthPidTracking `
        -Path $Path `
        -ProjectRoot $ProjectRoot `
        -ProcessId ([int]$processToTrack.ProcessId) `
        -ProcessLookup $ProcessLookup
    [PSCustomObject]@{
        Tracked = $true
        ProcessId = [int]$trackedProcess.ProcessId
        Reason = "surviving verified Auth process tracked"
    }
}

function ConvertFrom-PlatformAuthLauncherMetadata {
    param([Parameter(Mandatory = $true)][string]$Content)

    try {
        $metadata = $Content | ConvertFrom-Json -ErrorAction Stop
    } catch {
        throw "Auth child launcher metadata is not valid JSON."
    }

    $processId = 0
    if (-not [int]::TryParse([string]$metadata.ProcessId, [ref]$processId) -or $processId -le 0) {
        throw "Auth child launcher metadata has an invalid process ID."
    }
    $creationDate = ConvertTo-PlatformUtcDateTime $metadata.CreationDate
    if ($null -eq $creationDate) {
        throw "Auth child launcher metadata has an invalid creation time."
    }

    [PSCustomObject]@{
        ProcessId = $processId
        CreationDate = $creationDate
    }
}
