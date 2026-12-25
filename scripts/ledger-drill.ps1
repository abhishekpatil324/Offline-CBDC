param([ValidateRange(1000,100000)][int]$Transfers=100000,[switch]$Recovery)
$ErrorActionPreference='Stop'
if($Transfers % 1000 -ne 0){throw 'Select whole batches of 1000'}
. "$PSScriptRoot/local.ps1"
$driver=Get-ChildItem "$base/m2/org/postgresql/postgresql" -Recurse -Filter 'postgresql-42.7.15.jar' | Select-Object -First 1
if(!$driver){throw 'Build the backend first'}
$root=(New-Item -ItemType Directory -Path (Join-Path $base ('drill-'+[guid]::NewGuid()))).FullName
$source=Join-Path $root 'cluster'
$copy=Join-Path $root 'restored'
$target=Join-Path $root 'target'
$standby=Join-Path $root 'standby'
$wal=Join-Path $root 'wal'
$auth=Join-Path $root 'init-password'
$env:DRILL_PASS=[guid]::NewGuid().ToString()
$env:DRILL_PASS | Set-Content -Encoding ascii -LiteralPath $auth
$env:DRILL_DATA=$source
$socket=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
$socket.Start()
$env:DRILL_PORT=[string]$socket.LocalEndpoint.Port
$socket.Stop()
$script:running=$false
function Start-DrillCluster {
    if($env:DRILL_DATA -notin @($source,$copy,$target,$standby)){throw 'Unknown cluster'}
    # Avoid inheriting PowerShell's redirected output pipes in the postmaster.
    $options="-h 127.0.0.1 -p $env:DRILL_PORT -c shared_buffers=32MB -c wal_keep_size=128MB"
    $launch=Start-Process -FilePath "$base/pg/bin/pg_ctl.exe" -WindowStyle Hidden -PassThru `
        -ArgumentList '-D',('"{0}"' -f $env:DRILL_DATA),'-w','-l',('"{0}/drill.log"' -f $root),'-o',('"{0}"' -f $options),'start'
    if(!$launch.WaitForExit(90000) -or $launch.ExitCode){throw 'Drill startup failed'}
    $script:running=$true
}
function Stop-DrillCluster([string]$Mode) {
    if(!$script:running -or $env:DRILL_DATA -notin @($source,$copy,$target,$standby)){throw 'Unknown cluster'}
    & pg_ctl.exe -D $env:DRILL_DATA -m $Mode -w stop
    if($LASTEXITCODE){throw 'Drill shutdown failed'}
    $script:running=$false
}
function Invoke-DrillCheck([string]$Action) {
    & java.exe --class-path "$root;$($driver.FullName)" LedgerDrill $Action $Transfers
    if($LASTEXITCODE){throw "Ledger drill $Action failed"}
}
try {
    & javac.exe -d $root scripts/LedgerDrill.java
    if($LASTEXITCODE){throw 'Compilation failed'}
    & initdb.exe -D $source -U drill -A scram-sha-256 "--pwfile=$auth" -E UTF8 --locale=C | Out-Null
    if($LASTEXITCODE){throw 'Drill init failed'}
    Start-DrillCluster
    Invoke-DrillCheck create
    Stop-DrillCluster immediate
    Start-DrillCluster
    Invoke-DrillCheck verify
    Stop-DrillCluster fast
    Copy-Item -LiteralPath $source -Destination $copy -Recurse
    $env:DRILL_DATA=$copy
    Start-DrillCluster
    Invoke-DrillCheck verify
    Stop-DrillCluster fast
    Write-Output 'WAL recovery and offline copy restore passed on the disposable cluster.'
    if($Recovery){
        # A cold base, a bounded set of WAL segments and two independent recoveries.
        # Both replicas use the same port, so the old primary must be down before either can start.
        if($root -notmatch '^[A-Za-z]:[\\/a-zA-Z0-9_.-]+$'){throw 'Use a simple local lab path'}
        # The independent verification boot of $copy advanced its checkpoint.
        # Both recovery bases must be exact copies of the source before it advances.
        foreach($dir in @($target,$standby)){ Copy-Item -LiteralPath $source -Destination $dir -Recurse }
        $env:DRILL_DATA=$source
        Start-DrillCluster
        Invoke-DrillCheck advance
        Stop-DrillCluster fast
        if(Test-Path "$source/postmaster.pid"){throw 'Primary must be stopped'}
        New-Item -ItemType Directory -Path $wal | Out-Null
        Get-ChildItem "$source/pg_wal" -File | Where-Object Name -Match '^[0-9A-F]{24}$' |
            Copy-Item -Destination $wal
        $walPath=$wal.Replace('\','/')
        foreach($dir in @($target,$standby)){
            # A clean cold copy can already contain the checkpoint segment, ending
            # before our restore point. Stage the complete segments before replay.
            Get-ChildItem -LiteralPath $wal -File | Copy-Item -Destination "$dir/pg_wal" -Force
            "restore_command = 'copy /Y `"$walPath/%f`" `"%p`" > NUL'" |
                Add-Content -LiteralPath "$dir/postgresql.auto.conf" -Encoding ascii
        }
        "recovery_target_name = 'relay_one'`nrecovery_target_action = 'promote'" |
            Add-Content -LiteralPath "$target/postgresql.auto.conf" -Encoding ascii
        New-Item -ItemType File -Path "$target/recovery.signal","$standby/standby.signal" | Out-Null
        $env:DRILL_DATA=$target
        Start-DrillCluster
        Invoke-DrillCheck target
        Stop-DrillCluster fast
        $env:DRILL_DATA=$standby
        Start-DrillCluster
        Invoke-DrillCheck standby
        & pg_ctl.exe -D $standby -w promote
        if($LASTEXITCODE){throw 'Standby promotion failed'}
        Invoke-DrillCheck promoted
        Stop-DrillCluster fast
    }
} finally {
    if($script:running -and (Test-Path -LiteralPath "$env:DRILL_DATA/postmaster.pid")){Stop-DrillCluster fast}
    Remove-Item -LiteralPath $auth -ErrorAction SilentlyContinue
    Remove-Item Env:DRILL_PASS,Env:DRILL_DATA,Env:DRILL_PORT -ErrorAction SilentlyContinue
}
