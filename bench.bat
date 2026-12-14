@echo off
setlocal
cd /d "%~dp0"

rem Clock jitter benchmark: runs PrecisionClock and prints p50 / p90 / p99 / p99.9 / max.
rem   bench.bat                                 133 BPM, PPQ 24, 10000 ticks (about 3.5 minutes)
rem   bench.bat --ppq 4 --ticks 2000            the grid of the generative stream (run.bat)
rem   bench.bat --load 4 --csv out\jitter.csv   4 busy threads, raw samples to a CSV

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

"%JAVA_BIN%" -cp bin com.algorithmic.music.bench.JitterBenchmark %*
