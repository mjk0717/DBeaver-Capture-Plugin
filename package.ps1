param([string]$DBeaver = "$env:LOCALAPPDATA\DBeaver")
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
& .\build.ps1 -DBeaver $DBeaver
$work = Join-Path $PSScriptRoot "build\publisher-$([guid]::NewGuid())"
New-Item -ItemType Directory -Force "$work\source\features","$work\source\plugins","$work\config\org.eclipse.equinox.simpleconfigurator" | Out-Null
Copy-Item dist\SQL-Screenshot_1.1.1.jar "$work\source\plugins"
jar cf "$work\source\features\SQL-Screenshot_1.1.1.jar" feature.xml
if ($LASTEXITCODE) { throw 'Feature packaging failed' }
Copy-Item "$DBeaver\configuration\config.ini" "$work\config"
Copy-Item "$DBeaver\configuration\org.eclipse.equinox.simpleconfigurator\bundles.info" "$work\config\org.eclipse.equinox.simpleconfigurator"
$launcher = (Get-ChildItem "$DBeaver\plugins\org.eclipse.equinox.launcher_*.jar" | Select-Object -First 1).FullName
$repo = ([uri]"$work\site").AbsoluteUri
& "$DBeaver\jre\bin\java.exe" -jar $launcher -nosplash -configuration "$work\config" -data "$work\ws" -application org.eclipse.equinox.p2.publisher.FeaturesAndBundlesPublisher -metadataRepository $repo -artifactRepository $repo -source "$work\source" -publishArtifacts -compress
if ($LASTEXITCODE -or !(Test-Path "$work\site\content.jar")) {throw 'p2 publisher failed'}
$category = ([uri]"$PSScriptRoot\category.xml").AbsoluteUri
& "$DBeaver\jre\bin\java.exe" -jar $launcher -nosplash -configuration "$work\config" -data "$work\ws" -application org.eclipse.equinox.p2.publisher.CategoryPublisher -metadataRepository $repo -categoryDefinition $category -categoryQualifier SQL-Screenshot -compress
if ($LASTEXITCODE) {throw 'p2 category publishing failed'}
jar cfM dist\SQL-Screenshot-1.1.1.zip -C "$work\site" .
if ($LASTEXITCODE) {throw 'Archive creation failed'}
