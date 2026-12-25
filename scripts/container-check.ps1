# Self-contained disposable deployment. No host ports, payment keys or production endpoints.
$ErrorActionPreference='Stop'
$project="relaycheck"+[guid]::NewGuid().ToString('N').Substring(0,10)
$lab=@('compose','-p',$project,'-f','infrastructure/lab.yaml')
$oldDatabase=$env:RELAY_DB_PASSWORD
$oldDashboard=$env:RELAY_GRAFANA_PASSWORD
try {
    $env:RELAY_DB_PASSWORD=[guid]::NewGuid().ToString('N')
    $env:RELAY_GRAFANA_PASSWORD=[guid]::NewGuid().ToString('N')
    if(!(Test-Path -LiteralPath 'backend/target/relay-0.1.0-SNAPSHOT.jar')){throw 'Run Maven verify first'}
    docker @lab config --quiet
    if($LASTEXITCODE){throw 'Compose validation failed'}
    docker @lab up -d --build --wait --wait-timeout 240
    if($LASTEXITCODE){throw 'Deployment failed'}
    $mode=docker @lab exec -T api wget -qO- http://127.0.0.1:8080/api/mode
    if($LASTEXITCODE -or ($mode|ConvertFrom-Json).mode -ne 'SIMULATION'){throw 'Unexpected mode'}
    $health=docker @lab exec -T api wget -qO- http://127.0.0.1:3000/api/health
    if($LASTEXITCODE -or ($health|ConvertFrom-Json).database -ne 'ok'){throw 'Grafana unavailable'}
    $dashboard=docker @lab exec -T grafana sh -c 'curl -fsS -u "admin:$GF_SECURITY_ADMIN_PASSWORD" http://127.0.0.1:3000/api/dashboards/uid/relay-health'
    if($LASTEXITCODE -or ($dashboard|ConvertFrom-Json).dashboard.panels.Count -ne 8){throw 'Dashboard was not provisioned'}
    for($attempt=0;$attempt -lt 12;$attempt++){
        $sample=docker @lab exec -T api wget -qO- 'http://127.0.0.1:9090/api/v1/query?query=relay_outbox_pending'
        if(!$LASTEXITCODE -and ($sample|ConvertFrom-Json).data.result.Count -eq 1){break}
        Start-Sleep -Seconds 2
    }
    if($attempt -eq 12){throw 'Missing scrape'}
    Write-Output 'Simulation healthy, eight Grafana panels provisioned and Prometheus sample received.'
} finally {
    try {
        docker @lab down -v
        if($LASTEXITCODE){Write-Warning "Inspect the disposable Compose project $project"}
    } finally {
        $env:RELAY_DB_PASSWORD=$oldDatabase
        $env:RELAY_GRAFANA_PASSWORD=$oldDashboard
    }
}
