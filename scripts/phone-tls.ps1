# Run from peer-env.ps1 in the backend shell. Only the public certificate goes into the wallet.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/local.ps1"
$env:RELAY_PHONE_STORE=[IO.Path]::GetFullPath((Join-Path $base 'phone-tls.p12'))
$secretFile=Join-Path $base 'phone-password.dpapi'
$publicFile=Join-Path $base 'phone-tls.der'
if(!(Test-Path -LiteralPath $secretFile)) {
    if((Test-Path -LiteralPath $env:RELAY_PHONE_STORE) -or (Test-Path -LiteralPath $publicFile)){
        throw 'Restore the phone TLS credentials. Do not replace existing trust silently.'
    }
    $random=New-Object byte[] 32
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($random)
    $secret=ConvertTo-SecureString -String ([Convert]::ToBase64String($random)) -AsPlainText -Force
    ConvertFrom-SecureString -SecureString $secret | Set-Content -LiteralPath $secretFile -Encoding ascii
    $env:RELAY_PHONE_PASSWORD=[System.Net.NetworkCredential]::new('', $secret).Password
    & "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -alias phone -keyalg EC -groupname secp256r1 -validity 365 -dname 'CN=RELAY USB Lab' -ext 'SAN=IP:127.0.0.1' -ext 'EKU=serverAuth' -ext 'KU=digitalSignature' -storetype PKCS12 -keystore $env:RELAY_PHONE_STORE -storepass:env RELAY_PHONE_PASSWORD
    if($LASTEXITCODE -ne 0){throw 'Phone TLS provisioning failed'}
} else {
    if(!(Test-Path -LiteralPath $env:RELAY_PHONE_STORE)){throw 'Restore the original phone TLS keystore'}
    $secret=ConvertTo-SecureString -String ((Get-Content -LiteralPath $secretFile -Raw).Trim())
    $env:RELAY_PHONE_PASSWORD=[System.Net.NetworkCredential]::new('', $secret).Password
}
& "$env:JAVA_HOME/bin/keytool.exe" -exportcert -alias phone -file $publicFile -keystore $env:RELAY_PHONE_STORE -storepass:env RELAY_PHONE_PASSWORD
if($LASTEXITCODE -ne 0){throw 'Phone TLS certificate export failed'}
