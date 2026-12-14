@echo off
setlocal
cd /d "%~dp0"

rem Live-coding shell: plays a .live script and reloads it every time you save it.
rem   live.bat live\techno.live
rem   live.bat live\acid.live --port "loopMIDI Port 1"
rem   live.bat live\trance.live --log        (no MIDI, prints the notes)

set "JAVA_BIN=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_BIN=%JAVA_HOME%\bin\java.exe"
if "%JAVA_BIN%"=="java" (
    where java >nul 2>nul
    if errorlevel 1 (
        echo [ERROR] Java 25 was not found. Set JAVA_HOME to a JDK 25 or add it to the PATH.
        exit /b 1
    )
)

call "%~dp0build.bat" || exit /b 1

"%JAVA_BIN%" -cp bin com.algorithmic.music.live.LiveShell %*
