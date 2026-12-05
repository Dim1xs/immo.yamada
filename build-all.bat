@echo off
setlocal EnableExtensions
cd /d "%~dp0"

call "%~dp0scripts\build-env.bat"
if errorlevel 1 goto fail

echo [INFO] JAVA_HOME=%JAVA_HOME%
echo [INFO] ANDROID_HOME=%ANDROID_HOME%

if /I "%~1"=="--clean" (
  call gradlew.bat clean --console=plain
  if errorlevel 1 goto fail
)

call gradlew.bat :app:assembleDebug :sample:assembleDebug --console=plain
if errorlevel 1 goto fail

echo.
echo [OK] %CD%\app\build\outputs\apk\debug\app-debug.apk
echo [OK] %CD%\sample\build\outputs\apk\debug\sample-debug.apk
endlocal
pause
exit /b 0

:fail
echo.
echo [ERROR] Build failed.
endlocal
pause
exit /b 1
