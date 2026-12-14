@echo off
setlocal
cd /d "%~dp0"

rem Offline renderer: writes multitrack MIDI + production sheet (+ optional preview WAV) per track.
rem   render.bat all
rem   render.bat trance --variants 5
rem   render.bat acid-techno --seed 42 --preview

set "JAVA_BIN=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_BIN=%JAVA_HOME%\bin\java.exe"
if "%JAVA_BIN%"=="java" (
    where java >nul 2>nul
    if errorlevel 1 (
        echo [ERROR] Java 25 was not found. Set JAVA_HOME to a JDK 25 or add it to the PATH.
        exit /b 1
    )
)

rem Always recompile so edits to the genre code are picked up (takes a few seconds).
call "%~dp0build.bat" || exit /b 1

rem 3 GB heap: the studio preview holds a few minutes of 44.1 kHz stereo buses in memory.
"%JAVA_BIN%" -Xmx3g --add-exports java.desktop/com.sun.media.sound=ALL-UNNAMED -cp bin com.algorithmic.music.RenderMain %*
