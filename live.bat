@echo off
setlocal
cd /d "%~dp0"

rem Live-coding shell: plays a .live script and reloads it every time you save it.
rem   live.bat live\techno.live
rem   live.bat live\acid.live --port "loopMIDI Port 1"
rem   live.bat live\trance.live --log        (no MIDI, prints the notes)

set "JAVA_BIN=C:\Program Files\Java\jdk-25.0.4.1\bin\java.exe"
if not exist "%JAVA_BIN%" (
    where java >nul 2>nul
    if %errorlevel% equ 0 (
        set "JAVA_BIN=java"
    ) else (
        echo [ERROR] Java 25 was not found in %JAVA_BIN% or the system PATH.
        exit /b 1
    )
)

call "%~dp0build.bat" || exit /b 1

"%JAVA_BIN%" -cp bin com.algorithmic.music.live.LiveShell %*
