@echo off
setlocal enableextensions
cd /d "%~dp0"
set "T=%~dp0.tools"
set "SDK=%T%\sdk"
set "GRADLE=%T%\gradle-8.9\bin\gradle.bat"
set "SDKM=%SDK%\cmdline-tools\latest\bin\sdkmanager.bat"
set "PS=powershell -NoProfile -ExecutionPolicy Bypass -Command"
if not exist "%T%" mkdir "%T%"

echo [1/5] JDK 17
if not exist "%T%\jdk\bin\java.exe" (
  %PS% "$ProgressPreference='SilentlyContinue'; [Net.ServicePointManager]::SecurityProtocol='Tls12'; Invoke-WebRequest 'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse' -OutFile '%T%\jdk.zip'; Expand-Archive '%T%\jdk.zip' '%T%\jdkx' -Force; $d=Get-ChildItem '%T%\jdkx' | Select-Object -First 1; Move-Item $d.FullName '%T%\jdk'; Remove-Item '%T%\jdk.zip','%T%\jdkx' -Recurse -Force"
)
if not exist "%T%\jdk\bin\java.exe" goto fail
set "JAVA_HOME=%T%\jdk"
set "PATH=%JAVA_HOME%\bin;%PATH%"

echo [2/5] Gradle 8.9
if not exist "%GRADLE%" (
  %PS% "$ProgressPreference='SilentlyContinue'; [Net.ServicePointManager]::SecurityProtocol='Tls12'; Invoke-WebRequest 'https://services.gradle.org/distributions/gradle-8.9-bin.zip' -OutFile '%T%\g.zip'; Expand-Archive '%T%\g.zip' '%T%' -Force; Remove-Item '%T%\g.zip' -Force"
)
if not exist "%GRADLE%" goto fail

echo [3/5] Android SDK command-line tools
if not exist "%SDKM%" (
  %PS% "$ProgressPreference='SilentlyContinue'; [Net.ServicePointManager]::SecurityProtocol='Tls12'; Invoke-WebRequest 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' -OutFile '%T%\ct.zip'; Expand-Archive '%T%\ct.zip' '%T%\ctx' -Force; New-Item -ItemType Directory -Force '%SDK%\cmdline-tools' | Out-Null; Move-Item '%T%\ctx\cmdline-tools' '%SDK%\cmdline-tools\latest'; Remove-Item '%T%\ct.zip','%T%\ctx' -Recurse -Force"
)
if not exist "%SDKM%" goto fail

echo [4/5] Android SDK packages (first run only, ~1 GB)
if not exist "%SDK%\platforms\android-35" (
  (for /l %%i in (1,1,40) do @echo y) | call "%SDKM%" --sdk_root="%SDK%" --licenses >nul
  call "%SDKM%" --sdk_root="%SDK%" "platform-tools" "platforms;android-35" "build-tools;35.0.0"
)
if not exist "%SDK%\platforms\android-35" goto fail
set "ANDROID_HOME=%SDK%"
set "ANDROID_SDK_ROOT=%SDK%"
set "SDKF=%SDK:\=/%"
echo sdk.dir=%SDKF%> local.properties

echo [5/5] Building APK
call "%GRADLE%" --no-daemon --console=plain assembleRelease
if errorlevel 1 goto fail
copy /y "app\build\outputs\apk\release\app-release.apk" "%~dp0NFC-Unlock.apk" >nul
echo.
echo DONE: %~dp0NFC-Unlock.apk
if exist "%SDK%\platform-tools\adb.exe" (
  choice /c YN /m "Install to connected phone via adb (USB debugging)"
  if not errorlevel 2 "%SDK%\platform-tools\adb.exe" install -r "%~dp0NFC-Unlock.apk"
)
pause
exit /b 0

:fail
echo.
echo BUILD FAILED - see messages above.
pause
exit /b 1
