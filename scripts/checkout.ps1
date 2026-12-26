# Run after building the backend with Java 21. Never supply secrets as command-line arguments.
param([switch]$VerifyAccess)
$ErrorActionPreference = 'Stop'
$jar = Join-Path $PSScriptRoot '../backend/target/relay-0.1.0-SNAPSHOT.jar'
if (!(Test-Path -LiteralPath $jar)) { throw 'Build the backend with Maven verify first.' }
if (!$env:RELAY_DB_PASSWORD) { throw 'Load your loopback database environment first.' }
function Read-RelaySecret([string]$Label) {
    $value = Read-Host -Prompt $Label -AsSecureString
    return [System.Net.NetworkCredential]::new('', $value).Password
}

$original = @{}
foreach ($key in 'RELAY_MODE','RAZORPAY_KEY_ID','RAZORPAY_KEY_SECRET','RAZORPAY_WEBHOOK_SECRET') {
    $original[$key] = [Environment]::GetEnvironmentVariable($key)
}
Push-Location (Join-Path $PSScriptRoot '../backend')
try {
    $env:RELAY_MODE = 'RAZORPAY_TEST'
    if (!$env:RAZORPAY_KEY_ID) { $env:RAZORPAY_KEY_ID = Read-RelaySecret 'Razorpay test key ID' }
    if ($env:RAZORPAY_KEY_ID -cnotmatch '^rzp_test_[a-zA-Z0-9]+$') { throw 'Only a Razorpay test key ID is accepted.' }
    if (!$env:RAZORPAY_KEY_SECRET) { $env:RAZORPAY_KEY_SECRET = Read-RelaySecret 'Test key secret' }
    if (!$env:RAZORPAY_WEBHOOK_SECRET) {
        # No webhook subscription is needed for local refreshes.
        $env:RAZORPAY_WEBHOOK_SECRET = [guid]::NewGuid().ToString('N')
        Write-Host 'Using a temporary, local webhook secret for this session.'
    }
    if ([string]::IsNullOrWhiteSpace($env:RAZORPAY_KEY_SECRET)) { throw 'Test key secret required.' }
    $options = @()
    if ($VerifyAccess) { $options += '--relay.checkout.verify-access=true' }
    & java.exe -jar $jar @options
    if ($LASTEXITCODE -ne 0) { throw 'The RELAY test service stopped with an error.' }
} finally {
    Pop-Location
    foreach ($key in $original.Keys) { [Environment]::SetEnvironmentVariable($key,$original[$key]) }
}
