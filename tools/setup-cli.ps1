<#
.SYNOPSIS
    Bootstraps PowerShell CLI build & sideload tools for LivePixel (Option A: JDK 21 + Gradle 8.11.1 + ADB).

.DESCRIPTION
    1. Adds Android SDK platform-tools (adb) and ANDROID_HOME to your User environment PATH.
    2. Locates an existing JDK 21 installation or installs Eclipse Temurin 21 via winget.
    3. Bootstraps the Gradle 8.11.1 wrapper (gradlew.bat + gradle-wrapper.jar) if missing.
    4. Runs unit tests and builds app-debug.apk using JDK 21.

.EXAMPLE
    .\tools\setup-cli.ps1
#>
[CmdletBinding()]
param(
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
$SdkDir = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$PlatformTools = Join-Path $SdkDir "platform-tools"

Write-Host "=== 1. Checking Android SDK & ADB ===" -ForegroundColor Cyan
if (-not (Test-Path (Join-Path $PlatformTools "adb.exe"))) {
    throw "adb.exe not found at $PlatformTools. Open Android Studio -> SDK Manager -> install Android SDK Platform-Tools."
}

# Persist ANDROID_HOME and platform-tools on User PATH (no admin required)
[Environment]::SetEnvironmentVariable("ANDROID_HOME", $SdkDir, "User")
$env:ANDROID_HOME = $SdkDir

$userPath = [Environment]::GetEnvironmentVariable("Path", "User")
$entries = ($userPath -split ";") | Where-Object { $_ -and $_.Trim() -ne "" }
if ($entries -notcontains $PlatformTools) {
    $newPath = ($entries + $PlatformTools) -join ";"
    [Environment]::SetEnvironmentVariable("Path", $newPath, "User")
    Write-Host "Added $PlatformTools to User PATH." -ForegroundColor Green
} else {
    Write-Host "platform-tools already in User PATH." -ForegroundColor Green
}
if (($env:Path -split ";") -notcontains $PlatformTools) {
    $env:Path = "$PlatformTools;$env:Path"
}

Write-Host "`n=== 2. Locating JDK 21 LTS (required for Gradle 8.11.1 + AGP 8.7.3) ===" -ForegroundColor Cyan
function Find-Jdk21 {
    $candidates = @()
    $searchRoots = @(
        "C:\Program Files\Eclipse Adoptium",
        "C:\Program Files\Java",
        "C:\Program Files\Microsoft",
        "C:\Program Files\Amazon Corretto",
        (Join-Path $env:USERPROFILE ".jdks")
    )
    foreach ($root in $searchRoots) {
        if (Test-Path $root) {
            Get-ChildItem $root -Directory -ErrorAction SilentlyContinue | Where-Object {
                $_.Name -match "21" -and (Test-Path (Join-Path $_.FullName "bin\java.exe"))
            } | ForEach-Object { $candidates += $_.FullName }
        }
    }
    return $candidates | Select-Object -First 1
}

$Jdk21Home = Find-Jdk21
if (-not $Jdk21Home) {
    Write-Host "JDK 21 not found locally. Installing Eclipse Temurin 21 via winget..." -ForegroundColor Yellow
    winget install -e --id EclipseAdoptium.Temurin.21.JDK --accept-package-agreements --accept-source-agreements
    $Jdk21Home = Find-Jdk21
}
if (-not $Jdk21Home) {
    throw "Could not locate JDK 21 after installation. Please install JDK 21 (e.g. via Android Studio -> Settings -> Gradle -> Download JDK -> 21) and re-run."
}
Write-Host "Using JDK 21: $Jdk21Home" -ForegroundColor Green
[Environment]::SetEnvironmentVariable("JAVA_HOME", $Jdk21Home, "User")
$env:JAVA_HOME = $Jdk21Home
$env:Path = "$(Join-Path $Jdk21Home 'bin');$env:Path"

Write-Host "`n=== 3. Bootstrapping Gradle 8.11.1 Wrapper (gradlew.bat) ===" -ForegroundColor Cyan
$GradlewBat = Join-Path $ProjectRoot "gradlew.bat"
$WrapperJar = Join-Path $ProjectRoot "gradle\wrapper\gradle-wrapper.jar"
if (-not (Test-Path $GradlewBat) -or -not (Test-Path $WrapperJar)) {
    $GradleVersion = "8.11.1"
    $TempDir = Join-Path $env:TEMP "gradle-$GradleVersion-bootstrap"
    $ZipPath = Join-Path $env:TEMP "gradle-$GradleVersion-bin.zip"
    $GradleBin = Join-Path $TempDir "gradle-$GradleVersion\bin\gradle.bat"

    if (-not (Test-Path $GradleBin)) {
        Write-Host "Downloading Gradle $GradleVersion..." -ForegroundColor Yellow
        Invoke-WebRequest -Uri "https://services.gradle.org/distributions/gradle-$GradleVersion-bin.zip" -OutFile $ZipPath
        if (Test-Path $TempDir) { Remove-Item $TempDir -Recurse -Force }
        Expand-Archive -Path $ZipPath -DestinationPath $TempDir -Force
    }

    Push-Location $ProjectRoot
    try {
        & $GradleBin wrapper --gradle-version $GradleVersion
        if ($LASTEXITCODE -ne 0) { throw "gradle wrapper generation failed (exit $LASTEXITCODE)." }
    } finally {
        Pop-Location
    }
    Write-Host "Generated gradlew.bat and gradle-wrapper.jar." -ForegroundColor Green
} else {
    Write-Host "Gradle wrapper already present." -ForegroundColor Green
}

# Ensure local.properties points to SDK
$LocalProps = Join-Path $ProjectRoot "local.properties"
if (-not (Test-Path $LocalProps)) {
    $escaped = $SdkDir.Replace("\", "\\").Replace(":", "\:")
    Set-Content -Path $LocalProps -Value "sdk.dir=$escaped" -Encoding ASCII
}

if (-not $SkipBuild) {
    Write-Host "`n=== 4. Running Unit Tests & Building Debug APK ===" -ForegroundColor Cyan
    Push-Location $ProjectRoot
    try {
        & $GradlewBat testDebugUnitTest assembleDebug
        if ($LASTEXITCODE -ne 0) { throw "Gradle build failed (exit $LASTEXITCODE)." }
    } finally {
        Pop-Location
    }

    $ApkPath = Join-Path $ProjectRoot "app\build\outputs\apk\debug\app-debug.apk"
    Write-Host "`nBuild succeeded! APK ready at:" -ForegroundColor Green
    Write-Host "  $ApkPath" -ForegroundColor White

    Write-Host "`n=== 5. Connected ADB Devices ===" -ForegroundColor Cyan
    & (Join-Path $PlatformTools "adb.exe") devices
    Write-Host "`nTo install on a connected USB device, run:" -ForegroundColor Cyan
    Write-Host "  adb install -r app\build\outputs\apk\debug\app-debug.apk" -ForegroundColor White
}
