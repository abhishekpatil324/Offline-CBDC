# Dot-source from the repository root to use project-local tools in this shell.
$base = Join-Path $PSScriptRoot '../.tools'
$jdk = Get-ChildItem $base -Directory -Filter 'jdk-21*' | Select-Object -First 1
if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
$env:Path = "$env:JAVA_HOME\bin;$base\pg\bin;$base\apache-maven-3.9.11\bin;$env:Path"
$env:MAVEN_USER_HOME = "$base\maven"
$env:GRADLE_USER_HOME = "$base\gradle"
$env:ANDROID_HOME = "$base\android"
$localPgPort = 15432
$env:RELAY_DB_URL = "jdbc:postgresql://127.0.0.1:$localPgPort/postgres"
$env:RELAY_DB_USER = 'relay'
if (Test-Path "$base/db-password") {
    $env:RELAY_DB_PASSWORD = (Get-Content -Raw "$base/db-password").Trim()
}
