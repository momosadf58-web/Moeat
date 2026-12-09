param([ValidateSet('Debug','Release','Tests')][string]$Target='Debug',[string]$BuildName='Build')
$ErrorActionPreference='Stop'
$project=Join-Path (Split-Path $PSScriptRoot -Parent) 'Code\Android'
$localBuild=Join-Path $env:LOCALAPPDATA ('Moeat\'+$BuildName)
New-Item -ItemType Directory -Path $localBuild -Force | Out-Null
$env:MOEAT_BUILD_ROOT=Join-Path $localBuild 'outputs'
if(-not $env:JAVA_HOME) {
    # Lokaler JDK-Pfad: Umgebungsvariable MOEAT_JDK oder Werkzeuge\build.local.ps1 (nicht in Git).
    $candidate=$env:MOEAT_JDK
    $local=Join-Path $PSScriptRoot 'build.local.ps1'
    if(Test-Path -LiteralPath $local) {. $local}
    if($candidate -and (Test-Path -LiteralPath (Join-Path $candidate 'bin\java.exe'))) {$env:JAVA_HOME=$candidate}
}
$init=Join-Path $localBuild 'build-location.gradle'
# Ohne BOM: Gradle/Groovy lehnt ein UTF-8-BOM am Dateianfang ab (PowerShell 5.1 schreibt sonst eins).
[IO.File]::WriteAllText($init,@'
allprojects {
    layout.buildDirectory.set(new File(System.getenv('MOEAT_BUILD_ROOT'), project.name))
}
'@,(New-Object Text.UTF8Encoding $false))
$tasks=@(switch($Target) {'Debug'{'assembleDebug'} 'Release'{'assembleRelease'} 'Tests'{'testDebugUnitTest'}})
# Gradle schreibt Fortschritt nach stderr; mit 'Stop' würde PowerShell 5.1 daran abbrechen.
$ErrorActionPreference='Continue'
& (Join-Path $project 'gradlew.bat') -p $project --project-cache-dir (Join-Path $localBuild 'project-cache') --init-script $init --console=plain @tasks 2>&1 | ForEach-Object {"$_"}
if($LASTEXITCODE-ne 0){throw 'Build fehlgeschlagen. Keine Installation ausgeführt.'}
Write-Output ('Build-Ausgaben: '+$env:MOEAT_BUILD_ROOT)
Write-Output 'Keine Installation ausgeführt. Release wird nur signiert, wenn %LOCALAPPDATA%\Moeat\Schluessel\signing.properties existiert (vor Upload mit apksigner verify prüfen).'
