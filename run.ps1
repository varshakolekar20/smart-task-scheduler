param(
    [switch]$TestOnly,
    [switch]$Parallel,
    [string]$File
)

$ErrorActionPreference = "Stop"

$OutDir = Join-Path $PSScriptRoot "out"
if (Test-Path $OutDir) {
    Remove-Item -Recurse -Force $OutDir
}
New-Item -ItemType Directory -Path $OutDir | Out-Null

$MainSources = Get-ChildItem -Path (Join-Path $PSScriptRoot "src\main\java") -Recurse -Filter "*.java" | ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' }
$TestSources = Get-ChildItem -Path (Join-Path $PSScriptRoot "src\test\java") -Recurse -Filter "*.java" | ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' }

$ArgFile = Join-Path $OutDir "sources.txt"
($MainSources + $TestSources) | Set-Content -Path $ArgFile -Encoding ASCII

Write-Host "Compiling Java 21 sources..."
& javac --release 21 -d $OutDir "@$ArgFile"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "`nRunning SchedulerTestSuite..."
& java -cp $OutDir com.scheduler.SchedulerTestSuite
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if ($TestOnly) {
    exit 0
}

Write-Host "`nRunning CLI..."
$CliArgs = @()
if ($File) {
    $CliArgs += @("--file", $File)
} else {
    $CliArgs += "--demo"
}
if ($Parallel) {
    $CliArgs += "--parallel"
}

& java -cp $OutDir com.scheduler.Main @CliArgs
exit $LASTEXITCODE
