[CmdletBinding()]
param(
    [string]$TargetDir = "prokhat-matepad",
    [string]$OriginUrl = "",
    [string]$UpstreamUrl = "https://github.com/bearcraft-studios/procraft.git",
    [switch]$SkipCargoCheck
)

$ErrorActionPreference = "Stop"

foreach ($cmd in @("git", "cargo")) {
    if (-not (Get-Command $cmd -ErrorAction SilentlyContinue)) {
        throw "Required tool '$cmd' is not installed or not in PATH."
    }
}

if (Test-Path $TargetDir) {
    throw "Directory '$TargetDir' already exists. Choose a new -TargetDir or remove it first."
}

$CloneUrl = if ($OriginUrl) { $OriginUrl } else { $UpstreamUrl }
Write-Host "==> Cloning $CloneUrl into $TargetDir..." -ForegroundColor Cyan
git clone $CloneUrl $TargetDir
if ($LASTEXITCODE -ne 0) { throw "git clone failed." }

Push-Location $TargetDir
try {
    if ($OriginUrl) {
        git remote add upstream $UpstreamUrl
    } else {
        git remote rename origin upstream
    }
    git fetch upstream --tags

    Write-Host "==> Creating prokhat-main branch from upstream/main..." -ForegroundColor Cyan
    git checkout -b prokhat-main upstream/main

    $dirs = @(
        "crates/procreate-import/src",
        "crates/procreate-import/examples",
        "crates/procreate-import/tests",
        "crates/procreate-export/src",
        "crates/procreate-export/tests",
        "crates/logo-grid/src",
        "crates/arabic-calligraphy-brushes/src",
        "plugins/matepad-ergonomics/src",
        "android/app/src/main/java/com/prokhat/input",
        "android/app/src/main/java/com/prokhat/io",
        "android/app/src/main/java/com/prokhat/store",
        "android/app/src/main/java/com/prokhat/ui",
        "android/app/src/main/res/xml",
        "android/app/src/main/res/values",
        "android/app/src/main/res/values-ar",
        "android/app/src/main/res/drawable",
        "android/app/src/main/res/mipmap-anydpi-v26",
        "design-assets",
        "tools",
        ".github/workflows"
    )
    foreach ($d in $dirs) {
        New-Item -ItemType Directory -Force -Path $d | Out-Null
    }

    $noticePath = Join-Path (Get-Location) "NOTICE"
    $forkLine = "ProKhat (برو خط) — MatePad Pro 13.2 Fork of ProCraft with .procreate I/O, 9-Grid Stack & Arabic Calligraphy Brushes - MIT OR Apache-2.0 (format notes inspired by NothingData/ProcreateViewer, MIT)."
    if (Test-Path $noticePath) {
        $existing = Get-Content $noticePath -Raw
        if ($existing -notmatch "NothingData/ProcreateViewer") {
            Add-Content -Path $noticePath -Value "`n$forkLine"
        }
    }

    $rootCargo = Join-Path (Get-Location) "Cargo.toml"
    $cargoText = Get-Content $rootCargo -Raw
    foreach ($member in @("crates/procreate-import", "crates/procreate-export", "crates/logo-grid", "crates/arabic-calligraphy-brushes")) {
        if ($cargoText -notmatch [regex]::Escape($member)) {
            $cargoText = $cargoText -replace '(members\s*=\s*\[)', "`$1`n    `"$member`","
        }
    }
    Set-Content -Path $rootCargo -Value $cargoText -NoNewline

    Write-Host "==> Workspace scaffold created on branch 'prokhat-main'." -ForegroundColor Green
    if (-not $SkipCargoCheck) {
        Write-Host "==> Running cargo check on upstream workspace..." -ForegroundColor Cyan
        cargo check --workspace
    }
}
finally {
    Pop-Location
}
