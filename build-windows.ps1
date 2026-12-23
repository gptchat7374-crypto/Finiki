$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$version = '1.0.3'
$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $projectRoot

if (-not (Get-Command gradle -ErrorAction SilentlyContinue)) {
    throw 'Gradle не найден. Установи Gradle 8.10.2 или запусти сборку через GitHub Actions.'
}

gradle clean installDist
if ($LASTEXITCODE -ne 0) { throw 'Gradle build failed.' }

$appDir = 'build\install\finikiLAUNCHER\lib'
if (!(Test-Path $appDir)) { throw "Папка приложения не найдена: $appDir" }
$mainJar = Get-ChildItem $appDir -Filter '*.jar' | Where-Object { $_.Name -like 'finikiLAUNCHER-*.jar' } | Select-Object -First 1
if (!$mainJar) { throw 'Главный JAR лаунчера не найден.' }

New-Item -ItemType Directory -Force -Path 'build\app-image' | Out-Null
jpackage --type app-image --name 'FINIKI Launcher' --app-version $version --vendor 'FINIKI' --description 'Клиентский лаунчер FINIKI' --input $appDir --main-jar $mainJar.Name --main-class 'ru.finiki.launcher.LauncherBootstrap' --dest 'build\app-image' --icon 'assets\finiki.ico' --add-modules 'java.desktop,java.net.http,jdk.crypto.ec' --java-options '-Dfile.encoding=UTF-8'
if ($LASTEXITCODE -ne 0) { throw 'jpackage app-image failed.' }
Copy-Item 'tools\FINIKI-Launcher-Diagnostika.bat' 'build\app-image\FINIKI Launcher\FINIKI Launcher - Диагностика.bat' -Force

$iscc = Get-Command ISCC.exe -ErrorAction SilentlyContinue
if ($iscc) {
    $compiler = $iscc.Source
} else {
    $compiler = "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe"
}
if (!(Test-Path $compiler)) { throw "Inno Setup compiler не найден: $compiler" }

& $compiler "/DAppVersion=$version" 'setup\finiki-setup.iss'
if ($LASTEXITCODE -ne 0) { throw 'Inno Setup compilation failed.' }

Write-Host "Готово: build\installer-output\FINIKI-Launcher-$version-Setup.exe" -ForegroundColor Green
