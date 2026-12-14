param (
    [int]$Duration = 0
)

$javaBin = "java"
$javacBin = "javac"
if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $javaBin = "$env:JAVA_HOME\bin\java.exe"
    $javacBin = "$env:JAVA_HOME\bin\javac.exe"
} elseif (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    Write-Error "No se encontro Java 25: define JAVA_HOME o agrega el JDK al PATH."
    exit 1
}

$root = $PSScriptRoot
if (-not (Test-Path "$root\bin\com\algorithmic\music\Main.class")) {
    Write-Host "[INFO] Binarios no encontrados. Compilando primero..." -ForegroundColor Yellow
    $files = Get-ChildItem -Path "$root\src\main\java" -Filter "*.java" -Recurse | ForEach-Object { $_.FullName }
    & $javacBin --release 25 -d "$root\bin" $files
}

Write-Host "=====================================================================" -ForegroundColor Cyan
Write-Host " INICIANDO MOTOR DE MUSICA ESTOCASTICA (JAVA 25 LTS)" -ForegroundColor Green
Write-Host " Pulsa Ctrl + C para detener la reproduccion en cualquier momento." -ForegroundColor Yellow
Write-Host "=====================================================================" -ForegroundColor Cyan

if ($Duration -gt 0) {
    & $javaBin -cp "$root\bin" com.algorithmic.music.Main $Duration
} else {
    & $javaBin -cp "$root\bin" com.algorithmic.music.Main
}
