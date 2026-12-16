param([string]$DBeaver = "$env:LOCALAPPDATA\DBeaver")
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (!(Test-Path "$DBeaver\plugins\org.jkiss.dbeaver.ui.editors.sql_*.jar")) { throw 'SQL editor bundle missing' }
New-Item -ItemType Directory -Force build\classes,dist | Out-Null
$files = Get-ChildItem src\*.java
javac -proc:none -encoding UTF-8 --release 21 -cp "$DBeaver\plugins\*" -d build\classes $files.FullName
if ($LASTEXITCODE) { throw 'Compile failed' }
jar cfm dist\SQL-Screenshot_1.2.1.jar MANIFEST.MF plugin.xml -C build\classes capture
if ($LASTEXITCODE) { throw 'Packaging failed' }
