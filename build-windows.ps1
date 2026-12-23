$ErrorActionPreference = "Stop"

if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    throw "Установи JDK 17 и добавь его в PATH."
}
if (-not (Get-Command gradle -ErrorAction SilentlyContinue)) {
    throw "Установи Gradle и добавь его в PATH."
}

gradle clean installDist
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed." }

$appDir = "build\install\finikiLAUNCHER\lib"
New-Item -ItemType Directory -Force -Path "build\installer" | Out-Null

jpackage `
  --type exe `
  --name "FINIKI Launcher" `
  --app-version "1.0.0" `
  --vendor "FINIKI" `
  --description "FINIKI Minecraft client launcher and updater" `
  --input $appDir `
  --main-jar "finikiLAUNCHER-1.0.0.jar" `
  --main-class "ru.finiki.launcher.LauncherApp" `
  --dest "build\installer" `
  --win-menu `
  --win-shortcut `
  --win-dir-chooser `
  --win-per-user-install `
  --install-dir "FINIKI Launcher"

if ($LASTEXITCODE -ne 0) { throw "jpackage failed." }
Write-Host "Installer created in build\installer"
