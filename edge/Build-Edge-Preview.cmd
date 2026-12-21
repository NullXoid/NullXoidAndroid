@echo off
setlocal EnableExtensions DisableDelayedExpansion
pushd "%~dp0" || exit /b 1
echo NullXoid Edge 0.7.0 ^| Isolated Android preview
echo This builds the separate .testbuild package using the included Gradle wrapper.
echo Use fictional data in the preview. Your normal Edge installation is left alone.
if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
if not defined JAVA_HOME (
  where java.exe >nul 2>&1
  if errorlevel 1 goto :java_missing
) else (
  if not exist "%JAVA_HOME%\bin\java.exe" goto :java_missing
)
if not defined ANDROID_HOME if defined ANDROID_SDK_ROOT set "ANDROID_HOME=%ANDROID_SDK_ROOT%"
if not defined ANDROID_HOME if exist "%LOCALAPPDATA%\Android\Sdk" set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
if not exist "local.properties" if not exist "%ANDROID_HOME%\platforms\android-36\android.jar" goto :sdk_missing
call gradlew.bat --no-daemon --console=plain :testDebugUnitTest :assembleDebug
if errorlevel 1 goto :failed
if not exist "build\outputs\apk\debug\*.apk" goto :failed
if not exist "build\preview" mkdir "build\preview"
set "SOURCE_APK="
for %%F in ("build\outputs\apk\debug\*.apk") do (
  if defined SOURCE_APK goto :failed
  set "SOURCE_APK=%%~fF"
)
if not defined SOURCE_APK goto :failed
copy /y "%SOURCE_APK%" "build\preview\Edge-Planner-Preview-0.7.0.apk" >nul || goto :failed
echo.
echo Tests passed. The ARM64 preview is in the folder that will open.
echo Copy Edge-Planner-Preview-0.7.0.apk to the phone and open it.
echo Only continue if Android shows Edge Planner Preview. Keep your regular Vault installed.
start "" explorer.exe "%CD%\build\preview"
popd
pause
exit /b 0

:java_missing
echo Set JAVA_HOME to a JDK 17 or 21 installation or use the JDK in Android Studio.
goto :failed
:sdk_missing
echo Install Android SDK Platform 36 and Build Tools with Android Studio's SDK Manager.
echo If needed, set ANDROID_HOME to the SDK folder.
:failed
echo The preview build is incomplete. Ignore any preview APK left from a past run.
echo Keep this window for the first build error. No installer was launched.
popd
pause
exit /b 1
