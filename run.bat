@echo off
setlocal
cd /d "%~dp0"

set "JAVA_BIN=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_BIN=%JAVA_HOME%\bin\java.exe"
if "%JAVA_BIN%"=="java" (
    where java >nul 2>nul
    if errorlevel 1 (
        echo [ERROR] Java 25 was not found. Set JAVA_HOME to a JDK 25 or add it to the PATH.
        exit /b 1
    )
)

if not exist "bin\com\algorithmic\music\Main.class" (
    echo [INFO] Binaries not found. Compiling project first...
    call "%~dp0build.bat"
)

echo =====================================================================
echo  STARTING STOCHASTIC TECHNO ENGINE (JAVA 25 LTS)
echo  Press Ctrl + C to stop playback at any time.
echo =====================================================================
echo.

"%JAVA_BIN%" -cp bin com.algorithmic.music.Main %*
