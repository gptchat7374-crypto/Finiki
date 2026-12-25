@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"
echo FINIKI Launcher 1.0.5 - диагностика запуска
echo --------------------------------------------
if not exist "runtime\bin\java.exe" (
  echo ОШИБКА: встроенная Java runtime не найдена в папке runtime.
  echo Переустанови FINIKI Launcher и приложи этот вывод.
  pause
  exit /b 2
)
"runtime\bin\java.exe" -Dfile.encoding=UTF-8 -Dprism.verbose=true -cp "app\*;app\lib\*" ru.finiki.launcher.LauncherBootstrap
echo.
echo Код завершения: %ERRORLEVEL%
echo Журнал: %APPDATA%\FINIKI\launcher.log
pause
