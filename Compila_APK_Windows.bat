@echo off
setlocal EnableExtensions
cd /d "%~dp0"
title LolloPhoto Android - Compila APK con Gradle Wrapper
echo.
echo === LolloPhoto Android - compilazione APK ===
where java >nul 2>nul
if errorlevel 1 (
  echo [ERRORE] JDK 17 non trovato nel PATH. Installa JDK 17 o configura JAVA_HOME.
  pause
  exit /b 1
)
if not exist "gradle\wrapper\gradle-wrapper.jar" (
  echo [ERRORE] Wrapper incompleto. Riscarica il pacchetto aggiornato.
  pause
  exit /b 1
)
call gradlew.bat --no-daemon :app:assembleDebug
if errorlevel 1 (
  echo [ERRORE] Compilazione non riuscita. Controlla il messaggio sopra.
  pause
  exit /b 1
)
echo [OK] APK: app\build\outputs\apk\debug\app-debug.apk
start "" "app\build\outputs\apk\debug"
pause
endlocal
