[CmdletBinding()]
param(
    [string]$GradleTask = "assembleTabletRelease",
    [string]$FixturesDir = "",
    [switch]$SkipTests,
    [switch]$NoInstall,
    [switch]$TailLogs
)

$ErrorActionPreference = "Stop"

function Assert-Command([string]$Name, [string]$Hint) {
    if (-not (Get-Command $Name -ErrorAction SilentlyContinue)) {
        throw "Required tool '$Name' not found in PATH. $Hint"
    }
}

$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
Push-Location $RepoRoot

try {
    Write-Host "==> Checking toolchain..." -ForegroundColor Cyan
    Assert-Command "cargo" "Install Rust via https://rustup.rs"
    Assert-Command "rustup" "Install Rust via https://rustup.rs"
    Assert-Command "cargo-ndk" "Run: cargo install cargo-ndk"
    if (-not $env:ANDROID_NDK_HOME) {
        throw "ANDROID_NDK_HOME is not set. Point it to your Android NDK r26d or r27 directory."
    }

    $targets = rustup target list --installed
    if ($targets -notcontains "aarch64-linux-android") {
        Write-Host "==> Adding Rust target aarch64-linux-android..." -ForegroundColor Yellow
        rustup target add aarch64-linux-android
    }

    Write-Host "==> Checking Zero-GMS compliance..." -ForegroundColor Cyan
    $gradleFiles = Get-ChildItem -Path (Join-Path $RepoRoot "android") -Include *.gradle,*.gradle.kts -Recurse
    $gmsMatches = $gradleFiles | Select-String -Pattern "com\.google\.gms|com\.google\.firebase|play-services"
    if ($gmsMatches) {
        $gmsMatches | ForEach-Object { Write-Warning "$($_.Path):$($_.LineNumber): $($_.Line.Trim())" }
        throw "Found GMS/Firebase dependency in Android Gradle scripts."
    }

    if (-not $SkipTests) {
        Write-Host "==> Running procreate-import & procreate-export tests..." -ForegroundColor Cyan
        cargo test -p procreate-import -p procreate-export -p logo-grid -p arabic-calligraphy-brushes
        if ($LASTEXITCODE -ne 0) { throw "Rust tests failed." }
    }

    Write-Host "==> Building Rust arm64-v8a JNI library..." -ForegroundColor Cyan
    $jniOut = Join-Path $RepoRoot "android\app\src\main\jniLibs"
    cargo ndk -t arm64-v8a -o $jniOut --platform 26 build --release -p procraft-android
    if ($LASTEXITCODE -ne 0) { throw "cargo-ndk build failed." }

    Write-Host "==> Building Android APK ($GradleTask)..." -ForegroundColor Cyan
    Push-Location (Join-Path $RepoRoot "android")
    try {
        .\gradlew.bat $GradleTask
        if ($LASTEXITCODE -ne 0) { throw "Gradle build failed." }
    } finally {
        Pop-Location
    }

    $apkDir = Join-Path $RepoRoot "android\app\build\outputs\apk"
    $apk = Get-ChildItem -Path $apkDir -Filter "*.apk" -Recurse |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1

    if (-not $apk) {
        throw "No APK found under $apkDir."
    }
    Write-Host "==> Built APK: $($apk.FullName) ($([math]::Round($apk.Length / 1MB, 1)) MB)" -ForegroundColor Green

    if ($NoInstall) { return }

    Assert-Command "adb" "Add Android platform-tools to PATH."
    $devices = (adb devices) | Select-String -Pattern "\tdevice$"
    if (-not $devices) {
        throw "No authorized Android/HarmonyOS device detected."
    }

    Write-Host "==> Installing APK on device..." -ForegroundColor Cyan
    adb install -r $apk.FullName
    if ($LASTEXITCODE -ne 0) { throw "adb install failed." }

    if ($FixturesDir -and (Test-Path $FixturesDir)) {
        Write-Host "==> Pushing .procreate test fixtures to /sdcard/Download/..." -ForegroundColor Cyan
        Get-ChildItem -Path $FixturesDir -Filter "*.procreate" | ForEach-Object {
            adb push $_.FullName "/sdcard/Download/$($_.Name)"
        }
    }

    Write-Host "==> Done! Ready to test on MatePad Pro 13.2 (ProKhat)." -ForegroundColor Green

    if ($TailLogs) {
        adb logcat -c
        adb logcat -s ProKhatEngine:I ProCraftEngine:I ProcreateImport:I AndroidRuntime:E
    }
}
finally {
    Pop-Location
}
