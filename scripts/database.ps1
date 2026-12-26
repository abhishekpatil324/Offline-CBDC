param([ValidateSet('start','stop','restart')]$Action = 'start',[switch]$Checkout)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/local.ps1"
if ($Checkout) {
    $base = (New-Item -ItemType Directory -Path "$base/checkout-postgres" -Force).FullName
    $localPgPort = 15434
}
$data = "$base/data"
if ($Action -eq 'stop' -or $Action -eq 'restart') {
    pg_ctl -D $data -w stop
    if ($LASTEXITCODE -ne 0) { throw 'Could not stop this cluster' }
    if ($Action -eq 'stop') { return }
}
if (!(Test-Path "$data/PG_VERSION")) {
    if (Test-Path $data) { throw 'Incomplete cluster, inspect .tools/data' }
    $bytes = New-Object byte[] 32
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    [Convert]::ToBase64String($bytes) | Set-Content "$base/db-password" -Encoding ascii
    initdb -D $data -U relay -A scram-sha-256 "--pwfile=$base/db-password" -E UTF8 --locale=C
    if ($LASTEXITCODE -ne 0) { throw 'initdb failed' }
}
pg_ctl -D $data -w -l "$base/postgres.log" -o "-p $localPgPort -h 127.0.0.1" start
if ($LASTEXITCODE -ne 0) { throw 'Check .tools/postgres.log' }
