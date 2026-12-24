# Windows, AOSP API 31. Never select a physical phone or reuse a running Android guest.
param([string]$Issuer='')
$ErrorActionPreference='Stop'
. "$PSScriptRoot/local.ps1"
$env:ANDROID_HOME=(Resolve-Path "$base/android").Path
$env:ANDROID_SDK_ROOT=$env:ANDROID_HOME
$env:ANDROID_USER_HOME=(New-Item -ItemType Directory -Force -Path "$base/android-home").FullName
$env:ANDROID_AVD_HOME=(New-Item -ItemType Directory -Force -Path "$env:ANDROID_USER_HOME/avd").FullName
$adb="$env:ANDROID_HOME/platform-tools/adb.exe"
$emulator="$env:ANDROID_HOME/emulator/emulator.exe"
$avd="$env:ANDROID_HOME/cmdline-tools/19/bin/avdmanager.bat"
if(!$Issuer) {
    $line=Select-String -Path "$base/preview-api.log" -Pattern 'RELAY simulation issuer fingerprint' | Select-Object -Last 1
    if($line){$Issuer=($line.Line -split ' ')[-1]}
}
if($Issuer -cnotmatch '^[a-zA-Z0-9_-]{43}$'){throw 'Provide -Issuer with the public fingerprint printed by the running lab server'}
if((Invoke-RestMethod 'http://127.0.0.1:8080/api/mode').mode -ne 'SIMULATION'){throw 'A local simulation API is required'}
if(!(Test-Path "$base/phone-tls.der")){throw 'Provision the dedicated phone certificate before building the app'}
foreach($path in @('debug/app-debug.apk','androidTest/debug/app-debug-androidTest.apk')){
    if(!(Test-Path -LiteralPath "android/app/build/outputs/apk/$path")){throw 'Build both the wallet and test APKs first'}
}
& $emulator -accel-check
if($LASTEXITCODE){throw 'Emulator acceleration is unavailable'}
$started=@()
try {
    foreach($port in @(5560,5562)) {
        $name="RelayLab$port"
        if(Get-NetTCPConnection -LocalPort $port,($port+1) -State Listen -ErrorAction SilentlyContinue){throw 'A virtual lab port is in use'}
        if(!(Test-Path -LiteralPath "$env:ANDROID_AVD_HOME/$name.ini")) {
            'no' | & $avd create avd --name $name --package 'system-images;android-31;default;x86_64' --device pixel_2 -p "$env:ANDROID_AVD_HOME/$name.avd"
            if($LASTEXITCODE){throw 'Could not create the project-local AVD'}
        }
        $process=Start-Process -FilePath $emulator -WindowStyle Hidden -PassThru `
            -ArgumentList '-avd',$name,'-port',"$port",'-no-window','-no-boot-anim','-no-snapshot','-no-audio','-no-metrics','-read-only','-gpu','swiftshader','-cores','2','-memory','1536' `
            -RedirectStandardOutput "$base/avd-$port.log" -RedirectStandardError "$base/avd-$port.err"
        $started+=$port
    }
    foreach($port in $started){
        $id="emulator-$port"
        $end=[DateTime]::UtcNow.AddMinutes(5)
        do {
            Start-Sleep -Seconds 2
            $ready= & $adb -s $id shell getprop sys.boot_completed 2>$null
            if([DateTime]::UtcNow -gt $end){throw "Timed out starting $id"}
        } until($ready -eq '1')
        $guest=& $adb -s $id emu avd name | Select-Object -First 1
        if(!$guest -or $guest.Trim() -cne "RelayLab$port"){throw 'Unexpected emulator identity'}
    }
    & node.exe scripts/virtual-exchange.mjs $Issuer
    if($LASTEXITCODE){throw 'Virtual phone acceptance failed'}
} finally {
    foreach($port in $started) {
        $id="emulator-$port"
        $guest=& $adb -s $id emu avd name 2>$null | Select-Object -First 1
        if($guest -and $guest.Trim() -ceq "RelayLab$port"){ & $adb -s $id emu kill | Out-Null }
    }
}
