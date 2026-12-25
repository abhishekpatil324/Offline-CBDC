# Only send resolved public Maven coordinates to OSV. Never upload binaries, environment or reports.
param([string]$AndroidReport='.tools/phone-classpath.log',[string]$MavenRepo='.tools/m2',
    [ValidateSet('all','wallet','backend')][string]$Scope='all')
$ErrorActionPreference='Stop'
$backend=@()
$wallet=@()
if($Scope -ne 'wallet'){
    $test=Get-ChildItem backend/target/surefire-reports -Filter 'TEST-*.xml' | Select-Object -First 1
    if(!$test){throw 'Run backend verification before scanning'}
    $properties=([xml](Get-Content -LiteralPath $test.FullName -Raw)).testsuite.properties.property
    $classpath=($properties|Where-Object name -eq 'java.class.path').value
    $root=(Resolve-Path -LiteralPath $MavenRepo).Path
    $backend=foreach($file in $classpath.Split([IO.Path]::PathSeparator)){
        if(!$file.EndsWith('.jar')){continue}
        $components=[IO.Path]::GetRelativePath($root,[IO.Path]::GetFullPath($file)).Split([IO.Path]::DirectorySeparatorChar)
        if($components[0] -eq '..' -or $components.Length -lt 4){throw 'Dependency outside expected repository'}
        ($components[0..($components.Length-4)] -join '.')+':'+$components[-3]+':'+$components[-2]
    }
    if(!$backend){throw 'Missing backend dependency graph'}
}
if($Scope -ne 'backend'){
    $report=Get-Content -LiteralPath $AndroidReport
    if(!($report -match '^BUILD SUCCESSFUL') -or ($report -match ' FAILED$')){throw 'Incomplete Gradle report'}
    $wallet=foreach($line in $report){
        if($line -match '--- ([A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+)(?::([^\s]+))?(?: -> ([^\s]+))?'){
            $effective=if($Matches[3]){$Matches[3]}else{$Matches[2]}
            if(!$effective -or $effective.Contains(':')){throw 'Check dependency substitution manually'}
            $Matches[1]+':'+$effective
        }
    }
    if(!$wallet){throw 'Missing Android dependency graph'}
}
$all=@(($backend+$wallet)|Sort-Object -Unique)
$queries=foreach($coordinate in $all){
    if($coordinate -notmatch '^(?:(?:org|io|net|ch|jakarta|com|androidx|javax|tools)\.[A-Za-z0-9_.-]+|commons-logging):[A-Za-z0-9_.-]+:[A-Za-z0-9_.+-]+$'){
        throw "Review the public origin of $coordinate before querying"
    }
    $group,$artifact,$version=$coordinate.Split(':')
    @{package=@{ecosystem='Maven';name=($group+':'+$artifact)};version=$version}
}
$hits=0
for($i=0;$i -lt $queries.Count;$i+=50){
    $batch=@($queries[$i..([Math]::Min($i+49,$queries.Count-1))])
    $body=@{queries=$batch}|ConvertTo-Json -Depth 5 -Compress
    $answer=Invoke-RestMethod -Uri 'https://api.osv.dev/v1/querybatch' -Method Post -Body $body `
        -ContentType 'application/json' -MaximumRedirection 0 -TimeoutSec 30 -MaximumRetryCount 2 -RetryIntervalSec 2
    if($answer.results.Count -ne $batch.Count){throw 'Incomplete OSV result'}
    for($j=0;$j -lt $batch.Count;$j++){
        $result=$answer.results[$j]
        if($result.next_page_token){throw 'OSV returned a partial advisory list'}
        if($result.vulns){
            $hits++
            Write-Output ($all[$i+$j]+' '+($result.vulns.id -join ','))
        }
    }
}
Write-Output "OSV checked $($all.Count) distinct JVM coordinates. Flagged packages $hits."
if($hits){throw 'Review the reported dependency advisories'}
