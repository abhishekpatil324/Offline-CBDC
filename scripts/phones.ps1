param(
    [ValidateSet('status','preflight','connect','disconnect')][string]$Action = 'status',
    [string[]]$Serial = @(),
    [switch]$Install
)
$ErrorActionPreference = 'Stop'
$localAdb = Join-Path $PSScriptRoot '../.tools/android/platform-tools/adb.exe'
$adb = if (Test-Path -LiteralPath $localAdb) { $localAdb } else { (Get-Command adb).Source }
$apk = Join-Path $PSScriptRoot '../android/app/build/outputs/apk/debug/app-debug.apk'
$online = @(& $adb devices | ForEach-Object { if ($_ -match '^(\S+)\s+device\s*$') { $Matches[1] } })
if ($LASTEXITCODE -ne 0) { throw 'Unable to query Android Debug Bridge.' }
if($Action -eq 'preflight'){
    $physical=@($online | Where-Object {
        $_ -notmatch '^emulator-' -and (& $adb -s $_ shell getprop ro.kernel.qemu) -ne '1'
    })
    if($physical.Count -ne 2){throw "Two physical test phones required. Detected $($physical.Count). No device settings changed."}
    $index=0
    foreach($deviceId in $physical){
        $index++
        $api=& $adb -s $deviceId shell getprop ro.build.version.sdk
        $features=@(& $adb -s $deviceId shell pm list features)
        if($LASTEXITCODE -ne 0 -or [int]$api -lt 30){throw "Phone $index requires Android 11 or later."}
        $camera=$features -contains 'feature:android.hardware.camera.any'
        $classic=[int]$api -ge 31 -and $features -contains 'feature:android.hardware.bluetooth'
        $le=[int]$api -ge 31 -and $features -contains 'feature:android.hardware.bluetooth_le'
        $strong=$features -match '^feature:android.hardware.strongbox_keystore'
        Write-Output "Phone $index · API $api · camera $camera · Classic $classic · LE $le · reports StrongBox $([bool]$strong)"
    }
    Write-Output 'Capability check only. Require a successful attestation and an interrupted transfer to verify hardware behavior.'
    return
}
if ($Action -eq 'status') {
    Write-Output "Authorized devices connected · $($online.Count)"
    foreach ($deviceId in $online) {
        $sdk = & $adb -s $deviceId shell getprop ro.build.version.sdk
        Write-Output "$deviceId · Android API $sdk"
    }
    return
}
if ($Serial.Count -lt 1 -or $Serial.Count -gt 2 -or ($Serial | Select-Object -Unique | Measure-Object).Count -ne $Serial.Count) {
    throw 'Select one or two different test phones by serial number.'
}
if ($Install -and ($Action -ne 'connect' -or !(Test-Path -LiteralPath $apk))) {
    throw 'Install requires connect and the local Android debug APK.'
}
foreach ($deviceId in $Serial) {
    if ($online -cnotcontains $deviceId) { throw 'Selected test phone is offline or unauthorized.' }
    if ($Action -eq 'connect') {
        $level = & $adb -s $deviceId shell getprop ro.build.version.sdk
        if ([int]$level -lt 30) { throw 'Signed exchange requires Android 11 or newer.' }
    }
}
foreach ($deviceId in $Serial) {
    $mapped=@(& $adb -s $deviceId reverse --list | Where-Object { $_ -match '^\S+\s+tcp:8443\s+' })
    if ($LASTEXITCODE -ne 0) { throw 'Cannot check USB port mappings.' }
    if ($mapped.Count -gt 0 -and $mapped[0] -notmatch '\s+tcp:8443\s+tcp:8443\s*$') {
        throw 'The phone port already belongs to another service. No mapping was changed.'
    }
    if ($Action -eq 'disconnect') {
        if ($mapped.Count -eq 0) { continue }
        & $adb -s $deviceId reverse --remove tcp:8443
    } else {
        if ($Install) {
            & $adb -s $deviceId install -r $apk
            if ($LASTEXITCODE -ne 0) { throw 'APK installation failed. Existing app data must be retained.' }
        }
        if ($mapped.Count -eq 0) { & $adb -s $deviceId reverse --no-rebind tcp:8443 tcp:8443 }
    }
    if ($LASTEXITCODE -ne 0) { throw 'Could not update the selected USB reverse mapping.' }
}
