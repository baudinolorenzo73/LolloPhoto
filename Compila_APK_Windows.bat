@echo off
setlocal EnableExtensions
cd /d "%~dp0"
title LolloPhoto Optimizer Android - Compila APK
set "GRADLE_VERSION=8.11.1"
set "DIST=%~dp0.gradle-local"
set "GRADLE_BAT=%DIST%\gradle-%GRADLE_VERSION%\bin\gradle.bat"
echo.
echo ============================================================
echo  LolloPhoto Optimizer Android 0.1.0 - compilazione APK
 echo ============================================================
echo.
where java >nul 2>nul
if errorlevel 1 (
  echo [ERRORE] Java JDK 17 o 21 non trovato nel PATH.
  echo Installa Android Studio e usa il suo JDK, oppure JDK 17/21.
  pause
  exit /b 1
)
java -version
if not exist "%GRADLE_BAT%" (
  echo.
  echo [1/2] Scarico Gradle %GRADLE_VERSION% dalla fonte ufficiale...
  if not exist "%DIST%" mkdir "%DIST%"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'; $root='%DIST%'; $archive=Join-Path $root 'gradle-%GRADLE_VERSION%-bin.zip'; Invoke-WebRequest -UseBasicParsing -Uri 'https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip' -OutFile $archive; Expand-Archive -LiteralPath $archive -DestinationPath $root -Force; Remove-Item -LiteralPath $archive"
  if errorlevel 1 (
    echo [ERRORE] Impossibile scaricare o estrarre Gradle. Controlla Internet.
    pause
    exit /b 1
  )
)
if not exist "%GRADLE_BAT%" (
  echo [ERRORE] Gradle non trovato dopo l'estrazione.
  pause
  exit /b 1
)
echo.
echo [2/2] Compilo APK debug con Gradle e Android SDK...
call "%GRADLE_BAT%" --no-daemon assembleDebug
if errorlevel 1 (
  echo.
  echo [ERRORE] Compilazione non riuscita.
  echo Verifica Android SDK Platform 35 e Java 17/21 in Android Studio.
  pause
  exit /b 1
)
echo.
echo [OK] APK generato: 
echo %~dp0app\build\outputs\apk\debug\app-debug.apk
start "" "%~dp0app\build\outputs\apk\debug"
pause
endlocal
