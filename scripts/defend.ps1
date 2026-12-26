# Start in a separate PowerShell process. Never pass issuer secrets to test clients.
param([switch]$Emulators,[switch]$RequireLowEnergy,[switch]$Serve)
if($RequireLowEnergy -and !$Emulators){throw 'Use -RequireLowEnergy with -Emulators.'}
if($Serve -and $Emulators){throw 'Run the emulator client in a separate terminal.'}
$ErrorActionPreference='Stop'
Set-Location (Join-Path $PSScriptRoot '..')
$env:RELAY_ENROLLMENT_OTP_DIR=[IO.Path]::GetFullPath((Join-Path $PWD '.tools/enrollment-inbox'))
if($Serve) {
    if(Get-NetTCPConnection -LocalPort 8080,8443 -State Listen -ErrorAction SilentlyContinue){throw 'A lab port is occupied.'}
    if(!(Get-NetTCPConnection -LocalPort 15432 -State Listen -ErrorAction SilentlyContinue)){./scripts/database.ps1}
    . ./scripts/local.ps1
    Push-Location backend
    try {
        mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" -B -DskipTests package
        if($LASTEXITCODE){throw 'Could not build the local API'}
    } finally { Pop-Location }
    . ./scripts/peer-env.ps1
    java.exe -jar backend/target/relay-0.1.0-SNAPSHOT.jar --relay.metrics=true 2>&1 | Tee-Object -FilePath .tools/preview-api.log
    if($LASTEXITCODE){throw 'The API process stopped with an error'}
    return
}
if($env:RELAY_PEER_PASSWORD){throw 'Run the client in a fresh terminal.'}
if((Invoke-RestMethod 'http://127.0.0.1:8080/api/mode' -MaximumRedirection 0).mode -ne 'SIMULATION'){
    throw 'Start the local simulation with ./scripts/defend.ps1 -Serve first.'
}
$env:RELAY_MOBILE_LAB='true'
node.exe scripts/check-api.mjs
if($LASTEXITCODE){throw 'API contract failed'}
node.exe scripts/exchange-drill.mjs
if($LASTEXITCODE){throw 'Signed replay check failed'}
if($Emulators){
    $env:RELAY_PAIR_LAB='true'
    $env:RELAY_GATT_LAB=if($RequireLowEnergy){'true'}else{'false'}
    & {
        . ./scripts/local.ps1
        $gradle='./.tools/gradle-8.11.1/bin/gradle.bat'
        & $gradle -p android :app:assembleDebug :app:assembleDebugAndroidTest --max-workers=2 --offline
        if($LASTEXITCODE){throw 'Build failed'}
        & $gradle -p android --stop
    }
    ./scripts/virtual-phones.ps1
}
. ./scripts/local.ps1
$driver=Get-ChildItem .tools/m2/org/postgresql/postgresql -Recurse -Filter 'postgresql-42.7.15.jar' | Select-Object -First 1
if(!$driver){throw 'Missing project-local JDBC driver'}
java.exe --class-path $driver.FullName scripts/AuditLedger.java
if($LASTEXITCODE){throw 'Ledger audit failed'}
java.exe --class-path backend/target/classes scripts/PolicyStudy.java
if($LASTEXITCODE){throw 'Policy checks failed'}
