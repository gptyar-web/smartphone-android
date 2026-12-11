@echo off
cd /d "%~dp0"
call gradlew.bat clean assembleDebug
if errorlevel 1 (
  echo Build failed. Check Android SDK installation and internet access.
  pause
  exit /b 1
)
copy /Y "app\build\outputs\apk\debug\app-debug.apk" "TelefonHooshmand-v1.0.0.apk"
echo APK created: TelefonHooshmand-v1.0.0.apk
pause
