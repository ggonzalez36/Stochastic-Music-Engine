@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0"

set "JAVAC_BIN=javac"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" set "JAVAC_BIN=%JAVA_HOME%\bin\javac.exe"
if "%JAVAC_BIN%"=="javac" (
    where javac >nul 2>nul
    if errorlevel 1 (
        echo [ERROR] javac was not found. Set JAVA_HOME to a JDK 25 or add it to the PATH.
        exit /b 1
    )
)

if not exist "bin" mkdir "bin"

echo [COMPILING] Compiling Java classes with Java 25 LTS...

powershell -NoProfile -Command "$files = Get-ChildItem -Path src/main/java -Filter '*.java' -Recurse | ForEach-Object { $_.FullName }; & '%JAVAC_BIN%' --release 25 -d bin $files"

if %errorlevel% equ 0 (
    echo [SUCCESS] Compilation finished with zero errors in 'bin/'.
) else (
    echo [ERROR] Compilation failed.
    exit /b %errorlevel%
)
