$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$VenvDir = Join-Path $env:USERPROFILE ".wifilink\venv"

Write-Host "Installing WiFiLink Desktop Companion into $VenvDir..."
python -m venv $VenvDir
& "$VenvDir\Scripts\pip.exe" install --upgrade pip
& "$VenvDir\Scripts\pip.exe" install -e $ScriptDir

Write-Host "WiFiLink Desktop installed! Run: $VenvDir\Scripts\wifilink-desktop.exe"
