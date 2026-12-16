param([Parameter(Mandatory)][string]$H2Jar,[string]$DBeaver="$env:LOCALAPPDATA\DBeaver")
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$run = Join-Path $root "build\test-$([guid]::NewGuid())"
New-Item -ItemType Directory -Path "$run\classes" -Force | Out-Null
Copy-Item -LiteralPath $H2Jar -Destination "$run\h2.jar"
Copy-Item -LiteralPath $DBeaver -Destination "$run\ce" -Recurse
$info = "$run\ce\configuration\org.eclipse.equinox.simpleconfigurator\bundles.info"
if (Select-String -Path $info -Pattern '^SQL-Screenshot,') {throw 'Use a clean DBeaver CE installation'}
javac -proc:none --release 21 -encoding UTF-8 -cp "$run\ce\plugins\*" -d "$run\classes" "$root\src\*.java" "$PSScriptRoot\Smoke.java"
if ($LASTEXITCODE) {throw 'Smoke compile failed'}
(Get-Content "$root\MANIFEST.MF" -Raw).Replace(' org.jkiss.utils,',(" org.jkiss.dbeaver.registry,"+[Environment]::NewLine+" org.jkiss.utils,")) | Set-Content "$run\mf" -Encoding ascii
(Get-Content "$root\plugin.xml" -Raw).Replace('</plugin>','<extension point="org.eclipse.ui.startup"><startup class="capture.Smoke"/></extension></plugin>') | Set-Content "$run\plugin.xml" -Encoding ascii
jar cfm "$run\ce\plugins\SQL-Screenshot_1.1.1.jar" "$run\mf" -C $run plugin.xml -C "$run\classes" capture
if ($LASTEXITCODE) {throw 'Smoke package failed'}
Add-Content -Path $info -Encoding ascii -Value "SQL-Screenshot,1.1.1,plugins/SQL-Screenshot_1.1.1.jar,4,false"
$roaming=$env:APPDATA
$local=$env:LOCALAPPDATA
try {
    $env:APPDATA="$run\profile"
    $env:LOCALAPPDATA="$run\local"
    $arguments='-clean -nosplash -data "{0}\ws" -vmargs -Dproduct.config.disable=true "-Duser.home={0}\profile" "-Dcapture.test={0}"' -f $run
    $app=Start-Process -FilePath "$run\ce\dbeaver.exe" -ArgumentList $arguments -WorkingDirectory "$run\ce" -WindowStyle Hidden -PassThru
    for ($i=0;$i -lt 90;$i++){
        Start-Sleep 1
        if ((Test-Path "$run\out.log") -and (Select-String -Path "$run\out.log" -Pattern '^DONE$|Exception|AssertionError')) {break}
        if ($app.HasExited) {break}
    }
    Write-Output $run
    Get-Content "$run\out.log" -Encoding UTF8
    if (!(Select-String -Path "$run\out.log" -Pattern '^DONE$')) {throw 'Check test log'}
} finally {
    $env:APPDATA=$roaming
    $env:LOCALAPPDATA=$local
    if ($app -and !$app.HasExited -and $app.Path -eq "$run\ce\dbeaver.exe"){Stop-Process -InputObject $app}
}
