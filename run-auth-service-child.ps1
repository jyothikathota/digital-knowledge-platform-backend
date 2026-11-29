[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$JavaPath,
    [Parameter(Mandatory = $true)][string]$JarPath,
    [Parameter(Mandatory = $true)][string]$WorkingDirectory,
    [Parameter(Mandatory = $true)][string]$StandardOutputPath,
    [Parameter(Mandatory = $true)][string]$StandardErrorPath,
    [Parameter(Mandatory = $true)][string]$LauncherInfoPath
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path -LiteralPath $JavaPath -PathType Leaf)) {
    throw "Java executable does not exist: $JavaPath"
}
if (-not (Test-Path -LiteralPath $JarPath -PathType Leaf)) {
    throw "Auth Service JAR does not exist: $JarPath"
}

$env:DEMO_LOGIN_ENABLED = "true"
$javaArguments = @(
    "-Xms64m",
    "-Xmx256m",
    "-Dfile.encoding=UTF-8",
    "-jar",
    "`"$JarPath`"",
    "--spring.profiles.active=dev"
)
$authProcess = Start-Process `
    -FilePath $JavaPath `
    -ArgumentList $javaArguments `
    -WorkingDirectory $WorkingDirectory `
    -RedirectStandardOutput $StandardOutputPath `
    -RedirectStandardError $StandardErrorPath `
    -NoNewWindow `
    -PassThru

$launcherInfo = Get-CimInstance -ClassName Win32_Process `
    -Filter ("ProcessId = {0}" -f $authProcess.Id) `
    -ErrorAction SilentlyContinue
$creationDate = if ($null -ne $launcherInfo) {
    $launcherInfo.CreationDate
} else {
    try { $authProcess.StartTime } catch { $null }
}
if ($null -eq $creationDate) {
    throw "Could not capture the Auth Java launcher creation time."
}
$metadataCreationDate = if ($creationDate -is [DateTime]) {
    $creationDate.ToUniversalTime().ToString("o", [Globalization.CultureInfo]::InvariantCulture)
} else {
    [string]$creationDate
}

$metadataPath = $LauncherInfoPath
$temporaryMetadataPath = $metadataPath + ".tmp"
$metadataJson = ConvertTo-Json -InputObject @{
    ProcessId = [int]$authProcess.Id
    CreationDate = $metadataCreationDate
} -Depth 2
[System.IO.File]::WriteAllText(
    $temporaryMetadataPath,
    $metadataJson,
    (New-Object System.Text.UTF8Encoding($false))
)
[System.IO.File]::Move($temporaryMetadataPath, $metadataPath)

$authProcess.WaitForExit()
exit $authProcess.ExitCode
