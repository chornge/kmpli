# Installs the kmpli launcher, which downloads the kmpli binary on first run and verifies it
# against the release's SHA256SUMS before running it.
#
#   irm https://raw.githubusercontent.com/chornge/kmpli/main/install.ps1 | iex

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$repo = "chornge/kmpli"
$installDir = Join-Path $env:USERPROFILE ".kmpli"
$launcher = Join-Path $installDir "kmpli.ps1"
$batchWrapper = Join-Path $installDir "kmpli.bat"

Write-Host "Installing the kmpli launcher..." -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path $installDir | Out-Null

# Always downloaded, never copied from the current directory, which under `irm | iex` is
# wherever the user happened to be.
try
{
    Invoke-WebRequest -Uri "https://raw.githubusercontent.com/$repo/main/kmpli.ps1" -OutFile $launcher -UseBasicParsing
}
catch
{
    Write-Host "Failed to download the launcher: $_" -ForegroundColor Red
    exit 1
}

Set-Content -Path $batchWrapper -Force -Value @"
@echo off
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$launcher" %*
"@

# Only the user's own PATH is read and written. $env:Path is that merged with the machine PATH,
# so writing it back would copy every machine entry into the user's.
$userPath = [Environment]::GetEnvironmentVariable("Path", [EnvironmentVariableTarget]::User)
$entries = @($userPath -split ";" | Where-Object { $_ })
if ($entries -notcontains $installDir)
{
    [Environment]::SetEnvironmentVariable("Path", (($entries + $installDir) -join ";"), [EnvironmentVariableTarget]::User)
    $env:Path = "$env:Path;$installDir"
    Write-Host "Added $installDir to your user PATH. Restart your terminal to pick it up." -ForegroundColor Yellow
}

Write-Host "Installed the kmpli launcher at $installDir" -ForegroundColor Green
Write-Host ""
Write-Host "   The binary is downloaded and checked against its release's SHA256SUMS on first run." -ForegroundColor Cyan
Write-Host "   Run 'kmpli --help' to get started, and 'kmpli --update' to upgrade later." -ForegroundColor Cyan
