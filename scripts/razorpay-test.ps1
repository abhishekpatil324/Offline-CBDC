# Interactive Windows lab. No keys in command arguments, files or dashboard environment.
param([switch]$UseBuiltJar)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location $root
$Host.UI.RawUI.WindowTitle = 'RELAY - Razorpay Test Mode only'
if ($env:RAZORPAY_KEY_ID -or $env:RAZORPAY_KEY_SECRET -or $env:RAZORPAY_WEBHOOK_SECRET -or
    $env:RELAY_DB_PASSWORD -or $env:RELAY_PEER_PASSWORD -or $env:RELAY_PHONE_PASSWORD) {
    throw 'Open a fresh terminal without server secrets. Use checkout.ps1 for a custom environment.'
}
$vite = Join-Path $root 'node_modules/vite/bin/vite.js'
if (!(Test-Path -LiteralPath $vite)) { throw 'Run npm.cmd ci --ignore-scripts at the project root first.' }
$ports = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
if (8080 -in $ports -or 5174 -in $ports) { throw 'Close the existing API or dashboard on 8080 and 5174 first.' }
if (15434 -in $ports) { throw 'Port 15434 is occupied. Check the checkout database before restarting.' }

# Build before collecting keys. The dashboard never inherits backend variables.
if (!$UseBuiltJar) {
    try {
        . ./scripts/local.ps1
        Push-Location backend
        try {
            mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" -B -DskipTests package
            if ($LASTEXITCODE) { throw 'Backend package failed. Check the prepared Maven cache.' }
        } finally { Pop-Location }
    } finally {
        Remove-Item Env:RELAY_DB_PASSWORD -ErrorAction SilentlyContinue
    }
}
if (!(Test-Path -LiteralPath "$root/backend/target/relay-0.1.0-SNAPSHOT.jar")) {
    throw 'Re-run without -UseBuiltJar to package the backend first.'
}
$web = Start-Process -FilePath (Get-Command node.exe).Source -WorkingDirectory "$root/dashboard" -PassThru -WindowStyle Hidden -ArgumentList @(
    ('"{0}"' -f $vite),'--host','127.0.0.1','--port','5174','--strictPort'
)
$dbStarted = $false
try {
    . ./scripts/local.ps1
    ./scripts/database.ps1 -Checkout
    $dbStarted = $true
    if ($web.HasExited) { throw 'Could not start the local dashboard.' }
    $env:RELAY_DB_URL = 'jdbc:postgresql://127.0.0.1:15434/postgres'
    $env:RELAY_DB_USER = 'relay'
    $env:RELAY_DB_PASSWORD = (Get-Content -LiteralPath "$root/.tools/checkout-postgres/db-password" -Raw).Trim()
    Write-Host 'RELAY / Razorpay TEST ONLY. This will verify access by reading an unused receipt.'
    Write-Host 'Use an rzp_test_ key pair. Do not share your secret. No money moves.'
    Write-Host 'After verification and API startup open http://127.0.0.1:5174/ in Chrome.'
    Write-Host 'Keep this window open while testing. Press Ctrl+C when done.'
    ./scripts/checkout.ps1 -VerifyAccess
} finally {
    if (!$web.HasExited) { $web.Kill() }
    if ($dbStarted) { ./scripts/database.ps1 stop -Checkout }
    Remove-Item Env:RELAY_DB_PASSWORD -ErrorAction SilentlyContinue
}
