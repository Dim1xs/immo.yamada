@echo off
setlocal EnableExtensions

rem Copies the read-only system SDK into a writable location and accepts the
rem license hashes Gradle needs. Safe to run more than once.

set "DST=%LOCALAPPDATA%\Android\Sdk"
if exist "%DST%\platforms" goto licenses

set "SRC="
if defined ANDROID_HOME if exist "%ANDROID_HOME%\platforms" set "SRC=%ANDROID_HOME%"
if not defined SRC if exist "%ProgramFiles(x86)%\Android\android-sdk\platforms" set "SRC=%ProgramFiles(x86)%\Android\android-sdk"
if not defined SRC if exist "%ProgramFiles%\Android\android-sdk\platforms" set "SRC=%ProgramFiles%\Android\android-sdk"

if not defined SRC (
  echo [ERROR] No Android SDK found.
  echo Install the Android command-line tools or set ANDROID_HOME.
  exit /b 1
)

if /I "%SRC%"=="%DST%" (
  echo [ERROR] "%DST%" has no usable SDK and cannot be used as a source.
  exit /b 1
)

echo [INFO] Copying the Android SDK to "%DST%" ^(one-time^)...
if not exist "%DST%" mkdir "%DST%"

if exist "%SRC%\platforms" robocopy "%SRC%\platforms" "%DST%\platforms" /E /NFL /NDL /NJH /NJS /NP >nul
if errorlevel 8 exit /b 1
if exist "%SRC%\build-tools" robocopy "%SRC%\build-tools" "%DST%\build-tools" /E /NFL /NDL /NJH /NJS /NP >nul
if errorlevel 8 exit /b 1
if exist "%SRC%\platform-tools" robocopy "%SRC%\platform-tools" "%DST%\platform-tools" /E /NFL /NDL /NJH /NJS /NP >nul
if errorlevel 8 exit /b 1
if exist "%SRC%\cmdline-tools" robocopy "%SRC%\cmdline-tools" "%DST%\cmdline-tools" /E /NFL /NDL /NJH /NJS /NP >nul
if errorlevel 8 exit /b 1

:licenses
attrib -R "%DST%\*" /S /D >nul 2>&1

set "LIC=%DST%\licenses"
if not exist "%LIC%" mkdir "%LIC%"
> "%LIC%\android-sdk-license" (
  echo 24333f8a63b6825ea9c5514f83c2829b004d1fee
  echo d56f5187479451eabf01fb78af6dfcb131a6481e
  echo 8933bad161af4178b1185d1a37fbf41ea5269c55
)
> "%LIC%\android-sdk-preview-license" echo 84831b9409646a918e30573bab4c9c91346d8abd
> "%LIC%\android-googletv-license" echo 601085b94cd77f0b54ff86406957099ebe79c4d6
> "%LIC%\android-sdk-arm-dbt-license" echo 859f317696f67ef3d7f30a50a5560e7834b43903

echo [INFO] Android SDK ready at "%DST%".
endlocal
exit /b 0
