# kmpli launcher: runs a verified kmpli release, downloading it on first use.
#
#   kmpli --update                   install the latest release
#   $env:KMPLI_VERSION = "v1.8.0"    run that release instead of the installed one
#   $env:KMPLI_NO_UPDATE_CHECK = 1   skip the daily check for a newer release

$ErrorActionPreference = "Stop"
# The progress bar makes Invoke-WebRequest many times slower on Windows PowerShell.
$ProgressPreference = "SilentlyContinue"

$Repo = "chornge/kmpli"
$Asset = "kmpli-windows-x64.exe"
$KmpliHome = if ($env:KMPLI_HOME) { $env:KMPLI_HOME } else { Join-Path $env:USERPROFILE ".kmpli" }
$BinDir = Join-Path $KmpliHome "bin"
$VersionFile = Join-Path $KmpliHome "version"
$CheckStamp = Join-Path $KmpliHome "last-update-check"

function Stop-Launcher([string]$Message)
{
    [Console]::Error.WriteLine("kmpli: $Message")
    exit 1
}

function Test-Tag([string]$Tag)
{
    return [bool]($Tag -match '^v\d+\.\d+\.\d+$')
}

function Get-LatestTag([int]$TimeoutSec = 20)
{
    try
    {
        $tag = (Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases/latest" -TimeoutSec $TimeoutSec -UseBasicParsing).tag_name
    }
    catch
    {
        return $null
    }
    if (Test-Tag $tag) { return $tag }
    return $null
}

function Get-InstalledTag
{
    if (-not (Test-Path $VersionFile)) { return $null }
    $tag = (Get-Content $VersionFile -Raw).Trim()
    if (Test-Tag $tag) { return $tag }
    return $null
}

# Installs a release only after its binary matches the release's own SHA256SUMS.
function Install-Release([string]$Tag)
{
    $base = "https://github.com/$Repo/releases/download/$Tag"
    New-Item -ItemType Directory -Force -Path $BinDir | Out-Null
    $tmp = Join-Path $BinDir (".download." + [System.IO.Path]::GetRandomFileName())
    New-Item -ItemType Directory -Path $tmp | Out-Null
    try
    {
        [Console]::Error.WriteLine("Downloading kmpli $Tag ($Asset)...")
        try
        {
            Invoke-WebRequest -Uri "$base/SHA256SUMS" -OutFile (Join-Path $tmp "SHA256SUMS") -UseBasicParsing
        }
        catch
        {
            Stop-Launcher "$Tag publishes no SHA256SUMS, so it cannot be verified. Releases from v1.8.0 on can."
        }
        try
        {
            Invoke-WebRequest -Uri "$base/$Asset" -OutFile (Join-Path $tmp $Asset) -UseBasicParsing
        }
        catch
        {
            Stop-Launcher "could not download $base/$Asset"
        }

        $expected = Get-Content (Join-Path $tmp "SHA256SUMS") | ForEach-Object {
            $fields = $_ -split '\s+'
            if ($fields.Count -ge 2 -and ($fields[1] -eq $Asset -or $fields[1] -eq "*$Asset")) { $fields[0].ToLowerInvariant() }
        } | Select-Object -First 1
        $actual = (Get-FileHash -Algorithm SHA256 (Join-Path $tmp $Asset)).Hash.ToLowerInvariant()
        if (-not $expected -or $expected -ne $actual)
        {
            Stop-Launcher "$Asset from $Tag does not match SHA256SUMS (expected $expected, got $actual); not installed"
        }

        $destination = Join-Path $BinDir $Tag
        New-Item -ItemType Directory -Force -Path $destination | Out-Null
        Move-Item -Force (Join-Path $tmp $Asset) (Join-Path $destination $Asset)
        # Launchers before v1.8.0 cached an unverified binary here.
        Remove-Item -Force (Join-Path $BinDir $Asset) -ErrorAction SilentlyContinue
        [Console]::Error.WriteLine("Verified SHA-256 $actual")
    }
    finally
    {
        Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
    }
}

if ($args.Count -eq 1 -and $args[0] -eq "--update")
{
    $current = Get-InstalledTag
    $latest = Get-LatestTag
    if (-not $latest) { Stop-Launcher "could not reach GitHub to find the latest release" }
    if ($current -eq $latest -and (Test-Path (Join-Path (Join-Path $BinDir $latest) $Asset)))
    {
        Write-Output "kmpli $latest is up to date."
        exit 0
    }
    Install-Release $latest
    Set-Content -Path $VersionFile -Value $latest
    Get-ChildItem $BinDir -Force | Where-Object { $_.Name -ne $latest -and -not $_.Name.StartsWith(".download.") } |
        Remove-Item -Recurse -Force
    Write-Output "Updated kmpli $(if ($current) { $current } else { '(none)' }) -> $latest"
    exit 0
}

$record = $false
if ($env:KMPLI_VERSION)
{
    if (-not (Test-Tag $env:KMPLI_VERSION)) { Stop-Launcher "KMPLI_VERSION must look like v1.8.0, not '$env:KMPLI_VERSION'" }
    $tag = $env:KMPLI_VERSION
}
else
{
    $tag = Get-InstalledTag
    if (-not $tag)
    {
        $tag = Get-LatestTag
        if (-not $tag) { Stop-Launcher "could not reach GitHub to find the latest release" }
        $record = $true
    }
}

$binary = Join-Path (Join-Path $BinDir $tag) $Asset
if (-not (Test-Path $binary)) { Install-Release $tag }
if ($record) { Set-Content -Path $VersionFile -Value $tag }

# At most once a day, and only when someone is watching stderr, so scripts and CI never wait on it.
$checkDue = -not (Test-Path $CheckStamp) -or (Get-Item $CheckStamp).LastWriteTime -lt (Get-Date).AddDays(-1)
if (-not $env:KMPLI_VERSION -and -not $env:KMPLI_NO_UPDATE_CHECK -and -not [Console]::IsErrorRedirected `
    -and -not ($args -contains "--offline") -and $checkDue)
{
    Set-Content -Path $CheckStamp -Value "" -ErrorAction SilentlyContinue
    $latest = Get-LatestTag 3
    if ($latest -and $latest -ne $tag)
    {
        [Console]::Error.WriteLine("kmpli $latest is available (this is $tag). Run 'kmpli --update' to install it.")
    }
}

& $binary @args
exit $LASTEXITCODE
