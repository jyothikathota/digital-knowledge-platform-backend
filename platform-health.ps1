function Invoke-PlatformHttpProbe {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)]
        [string]$Uri,
        [ValidateRange(1, 60)]
        [int]$TimeoutSeconds = 3
    )

    $stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
    $response = $null
    $statusCode = $null
    $statusDescription = $null
    $errorCategory = $null

    try {
        $request = [System.Net.HttpWebRequest]::Create($Uri)
        $request.Method = "GET"
        $request.Timeout = $TimeoutSeconds * 1000
        $request.ReadWriteTimeout = $TimeoutSeconds * 1000
        $request.Proxy = $null
        $response = $request.GetResponse()
    } catch [System.Net.WebException] {
        $errorCategory = $_.Exception.Status.ToString()
        if ($_.Exception.Response -is [System.Net.HttpWebResponse]) {
            $response = [System.Net.HttpWebResponse]$_.Exception.Response
        }
    } catch {
        $errorCategory = $_.Exception.GetType().Name
    }

    if ($null -ne $response) {
        $statusCode = [int]$response.StatusCode
        $statusDescription = $response.StatusDescription
        $response.Close()
    }

    $stopwatch.Stop()
    [PSCustomObject]@{
        StatusCode        = $statusCode
        StatusDescription = $statusDescription
        IsHealthy         = ($null -ne $statusCode -and $statusCode -ge 200 -and $statusCode -lt 300)
        ErrorCategory     = $errorCategory
        LatencyMs         = [math]::Round($stopwatch.Elapsed.TotalMilliseconds)
    }
}
