@echo off
setlocal
cd /d "%~dp0"

rem Offline renderer: writes multitrack MIDI + production sheet (+ optional preview WAV) per track.
rem   render.bat all
rem   render.bat trance --variants 5
rem   render.bat acid-techno --seed 42 --preview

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

rem Always recompile so edits to the genre code are picked up (takes a few seconds).
call "%~dp0build.bat" || exit /b 1

rem 3 GB heap: the studio preview holds a few minutes of 44.1 kHz stereo buses in memory.
"%JAVA_BIN%" -Xmx3g --add-exports java.desktop/com.sun.media.sound=ALL-UNNAMED -cp bin com.algorithmic.music.RenderMain %*
