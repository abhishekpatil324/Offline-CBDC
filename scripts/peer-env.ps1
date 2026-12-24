# Dot-source in the backend shell only. Windows DPAPI protects the local lab password.
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/local.ps1"
if (!$env:RELAY_DB_PASSWORD) { throw 'Initialize the project-local database first.' }
$env:RELAY_MODE = 'SIMULATION'
. "$PSScriptRoot/phone-tls.ps1"
$env:RELAY_PEER_STORE = [IO.Path]::GetFullPath((Join-Path $base 'peer-issuer.p12'))
$protected = Join-Path $base 'peer-password.dpapi'
if (!(Test-Path -LiteralPath $protected)) {
    if (Test-Path -LiteralPath $env:RELAY_PEER_STORE) { throw 'Missing issuer password. Restore the original local lab files.' }
    $bytes = New-Object byte[] 32
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $secured = ConvertTo-SecureString -String ([Convert]::ToBase64String($bytes)) -AsPlainText -Force
    ConvertFrom-SecureString -SecureString $secured | Set-Content -LiteralPath $protected -Encoding ascii
    $env:RELAY_PEER_PASSWORD = [System.Net.NetworkCredential]::new('', $secured).Password
    & "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -alias peer -keyalg EC -groupname secp256r1 -validity 1095 -dname 'CN=RELAY Local Simulation' -storetype PKCS12 -keystore $env:RELAY_PEER_STORE -storepass:env RELAY_PEER_PASSWORD
    if ($LASTEXITCODE -ne 0) { throw 'Failed to provision local simulation issuer.' }
} else {
    if (!(Test-Path -LiteralPath $env:RELAY_PEER_STORE)) { throw 'Missing issuer keystore. Restore the original local lab files.' }
    $secured = ConvertTo-SecureString -String ((Get-Content -LiteralPath $protected -Raw).Trim())
    $env:RELAY_PEER_PASSWORD = [System.Net.NetworkCredential]::new('', $secured).Password
}
