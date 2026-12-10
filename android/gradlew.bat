@echo off
setlocal EnableExtensions EnableDelayedExpansion
set "GRADLE_VERSION=8.9"
where gradle >nul 2>nul
if not errorlevel 1 (
  for /f "tokens=*" %%V in ('gradle --version 2^>nul ^| findstr /C:"Gradle 8.9"') do set "GRADLE_MATCH=%%V"
  if defined GRADLE_MATCH goto run_path_gradle
)
set "WRAPPER_ROOT=%USERPROFILE%\.gradle\smfta-wrapper"
set "GRADLE_HOME=%WRAPPER_ROOT%\gradle-%GRADLE_VERSION%"
if not exist "%GRADLE_HOME%\bin\gradle.bat" (
  set "TMP_DIR=%TEMP%\smfta-gradle-%RANDOM%"
  mkdir "!TMP_DIR!" >nul 2>nul
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-8.9-bin.zip' -OutFile '!TMP_DIR!\gradle.zip'; Expand-Archive -LiteralPath '!TMP_DIR!\gradle.zip' -DestinationPath '!TMP_DIR!' -Force"
  if errorlevel 1 (
    echo Could not download Gradle 8.9. Check your internet connection or install Gradle 8.9 manually.
    exit /b 1
  )
  if not exist "%WRAPPER_ROOT%" mkdir "%WRAPPER_ROOT%"
  move "!TMP_DIR!\gradle-%GRADLE_VERSION%" "%GRADLE_HOME%" >nul
  if errorlevel 1 exit /b 1
  rd /s /q "!TMP_DIR!" >nul 2>nul
)
call "%GRADLE_HOME%\bin\gradle.bat" %*
exit /b %ERRORLEVEL%

:run_path_gradle
gradle %*
exit /b %ERRORLEVEL%
