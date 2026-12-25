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

call gradlew.bat :app:assembleDebug --console=plain
if errorlevel 1 goto fail

set "APK=%CD%\app\build\outputs\apk\debug\app-debug.apk"
if not exist "%APK%" (
  echo [ERROR] APK not found: %APK%
  goto fail
)

where adb >nul 2>nul
if errorlevel 1 (
  echo [ERROR] adb not found. Install Android platform-tools or set ANDROID_HOME.
  goto fail
)

set "DEVICE="
set "UNAUTHORIZED="
for /f "skip=1 tokens=1,2" %%A in ('adb devices 2^>nul') do (
  if "%%B"=="device" if not defined DEVICE set "DEVICE=%%A"
  if "%%B"=="unauthorized" set "UNAUTHORIZED=1"
)

if not defined DEVICE (
  if defined UNAUTHORIZED (
    echo [ERROR] No authorized device. Unlock the device and accept the USB debugging prompt.
  ) else (
    echo [ERROR] No connected Android device found.
  )
  goto fail
)

echo [INFO] Installing on %DEVICE%...
adb -s %DEVICE% install -r "%APK%"
if errorlevel 1 goto fail

echo.
echo [OK] Built and installed: %APK%
endlocal
exit /b 0

:fail
echo.
echo [ERROR] Build or install failed.
endlocal
exit /b 1
