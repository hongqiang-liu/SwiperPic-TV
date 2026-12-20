[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$pythonDependencies = Join-Path $repositoryRoot 'test-output\python-deps'
$controllerRoot = Join-Path $repositoryRoot 'apps\controller'
$protocolRoot = Join-Path $repositoryRoot 'packages\swiper_protocol'
$tvRoot = Join-Path $repositoryRoot 'apps\tv-android'

function Assert-LastExitCode {
    param([Parameter(Mandatory = $true)][string]$Step)
    if ($LASTEXITCODE -ne 0) {
        throw "$Step failed with exit code $LASTEXITCODE"
    }
}

function Write-Step {
    param([Parameter(Mandatory = $true)][string]$Name)
    Write-Host "`n==> $Name" -ForegroundColor Cyan
}

Write-Step 'Resolve contract validator dependencies'
if (
    -not (Test-Path -LiteralPath (Join-Path $pythonDependencies 'jsonschema')) -or
    -not (Test-Path -LiteralPath (Join-Path $pythonDependencies 'PIL'))
) {
    python -m pip install --disable-pip-version-check --quiet --target $pythonDependencies -r (Join-Path $PSScriptRoot 'requirements.txt')
    Assert-LastExitCode 'Python dependency installation'
}
$env:PYTHONPATH = $pythonDependencies

Write-Step 'Validate OpenAPI, schemas, fixtures, and signature vectors'
python (Join-Path $PSScriptRoot 'verify_contracts.py')
Assert-LastExitCode 'Contract validation'

Write-Step 'Generate and verify deterministic image test assets'
python (Join-Path $PSScriptRoot 'generate_test_assets.py') --verify
Assert-LastExitCode 'Test asset generation'

Write-Step 'Check Dart protocol package'
Push-Location $protocolRoot
try {
    dart pub get
    Assert-LastExitCode 'Protocol pub get'
    dart format --output=none --set-exit-if-changed lib test tool
    Assert-LastExitCode 'Protocol format'
    dart analyze
    Assert-LastExitCode 'Protocol analyze'
    dart test
    Assert-LastExitCode 'Protocol tests'
} finally {
    Pop-Location
}

Write-Step 'Check Flutter controller'
Push-Location $controllerRoot
try {
    flutter pub get
    Assert-LastExitCode 'Controller pub get'
    dart format --output=none --set-exit-if-changed lib test integration_test
    Assert-LastExitCode 'Controller format'
    flutter analyze
    Assert-LastExitCode 'Controller analyze'
    flutter test
    Assert-LastExitCode 'Controller tests'
    flutter build apk --debug --target-platform android-arm,android-arm64
    Assert-LastExitCode 'Controller Android Debug build'
    flutter build windows --debug
    Assert-LastExitCode 'Controller Windows Debug build'
} finally {
    Pop-Location
}

Write-Step 'Check native Android TV app'
$doctorOutput = flutter doctor -v | Out-String
$javaMatch = [regex]::Match($doctorOutput, 'Java binary at:\s*(.+?)\\bin\\java(?:\.exe)?\s*$',[System.Text.RegularExpressions.RegexOptions]::Multiline)
if ($javaMatch.Success) {
    $env:JAVA_HOME = $javaMatch.Groups[1].Value.Trim()
    $env:Path = "$env:JAVA_HOME\bin;$env:Path"
}
Push-Location $tvRoot
try {
    .\gradlew.bat testDebugUnitTest lintDebug assembleDebug
    Assert-LastExitCode 'TV checks and Debug build'
} finally {
    Pop-Location
}

Write-Step 'Check Git whitespace'
Push-Location $repositoryRoot
try {
    git diff --check
    Assert-LastExitCode 'Git whitespace check'
} finally {
    Pop-Location
}

Write-Host "`nAll automated checks passed." -ForegroundColor Green
