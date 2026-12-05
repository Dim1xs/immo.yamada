@echo off
rem Shared Java/SDK discovery. Called by the root build scripts.
rem Do not add setlocal here: the variables must stay in the caller's environment.

rem --- JDK 17+ ---
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" goto java_ready
set "JAVA_HOME="

for %%R in (
  "%ProgramFiles%\Android\openjdk"
  "%ProgramFiles%\Eclipse Adoptium"
  "%ProgramFiles%\Java"
  "%ProgramFiles%\Microsoft"
  "%ProgramFiles(x86)%\Android\openjdk"
) do (
  for /d %%D in ("%%~R\jdk*") do (
    if not defined JAVA_HOME if exist "%%~D\bin\javac.exe" set "JAVA_HOME=%%~D"
  )
)

rem Last resort: a JDK that is already on PATH.
if not defined JAVA_HOME (
  for /f "delims=" %%I in ('where javac 2^>nul') do (
    if not defined JAVA_HOME for %%J in ("%%~dpI..") do set "JAVA_HOME=%%~fJ"
  )
)
:java_ready
if not defined JAVA_HOME (
  echo [ERROR] JDK 17+ not found. Install it or set JAVA_HOME.
  exit /b 1
)
set "PATH=%JAVA_HOME%\bin;%PATH%"

rem --- Android SDK (prefer a writable location) ---
set "SDK_CANDIDATE="
if defined ANDROID_HOME set "SDK_CANDIDATE=%ANDROID_HOME%"
if defined ANDROID_SDK_ROOT if not defined SDK_CANDIDATE set "SDK_CANDIDATE=%ANDROID_SDK_ROOT%"
if not defined SDK_CANDIDATE if exist "%LOCALAPPDATA%\Android\Sdk\platforms" set "SDK_CANDIDATE=%LOCALAPPDATA%\Android\Sdk"

if defined SDK_CANDIDATE call :writable "%SDK_CANDIDATE%"
if errorlevel 1 set "SDK_CANDIDATE="

if not defined SDK_CANDIDATE if exist "%LOCALAPPDATA%\Android\Sdk\platforms" set "SDK_CANDIDATE=%LOCALAPPDATA%\Android\Sdk"

if not defined SDK_CANDIDATE (
  echo [INFO] No writable Android SDK found. Preparing one...
  call "%~dp0..\setup-sdk.bat"
  if errorlevel 1 exit /b 1
  set "SDK_CANDIDATE=%LOCALAPPDATA%\Android\Sdk"
)

set "ANDROID_HOME=%SDK_CANDIDATE%"
set "ANDROID_SDK_ROOT=%SDK_CANDIDATE%"
set "PATH=%ANDROID_HOME%\platform-tools;%PATH%"
exit /b 0

:writable
if not exist "%~1\platforms" exit /b 1
echo.>"%~1\.yamada-write-test" 2>nul
if not exist "%~1\.yamada-write-test" exit /b 1
del "%~1\.yamada-write-test" >nul 2>&1
exit /b 0
