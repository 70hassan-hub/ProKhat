[CmdletBinding()]
param(
    [string]$PackageName = "",
    [int]$IntervalSec = 2,
    [int]$DurationSec = 0,
    [string]$OutDir = ""
)

$ErrorActionPreference = "Stop"

$Budget144HzMs = 6.94
$WarnFrameMs   = 8.0
$StallFrameMs  = 16.0

function Assert-AdbReady {
    if (-not (Get-Command "adb" -ErrorAction SilentlyContinue)) {
        throw "adb not found in PATH. Add Android SDK platform-tools to your system PATH."
    }
    $connected = @(adb devices | Select-String -Pattern "\tdevice$")
    if ($connected.Count -eq 0) {
        throw "No authorized device found. Enable USB Debugging on the MatePad Pro 13.2."
    }
}

function Resolve-ProKhatPackage([string]$ExplicitPkg) {
    if ($ExplicitPkg) { return $ExplicitPkg }
    $matches = @(adb shell pm list packages | Select-String -Pattern "prokhat|procraft" -CaseSensitive:$false)
    if ($matches.Count -eq 0) {
        throw "Could not auto-detect a ProKhat (or ProCraft) package. Re-run with -PackageName <your.package.id>."
    }
    return ($matches[0].Line -replace "^package:", "").Trim()
}

function Get-ActiveRefreshHz {
    $disp = adb shell "dumpsys display | grep -E 'mActiveMode|refreshRate|renderFrameRate' | head -n 5" 2>$null
    $text = ($disp -join " ")
    if ($text -match "(\d{2,3}(?:\.\d+)?)\s*fps" -or $text -match "refreshRate=(\d{2,3}(?:\.\d+)?)") {
        return [math]::Round([double]$Matches[1], 1)
    }
    return 0.0
}

function Get-ProcessRssMb([string]$TargetPid) {
    $status = adb shell "cat /proc/$TargetPid/status 2>/dev/null" 2>$null
    $rssMb = 0.0
    $hwmMb = 0.0
    foreach ($line in $status) {
        if ($line -match "^VmRSS:\s+(\d+)\s+kB") { $rssMb = [math]::Round([double]$Matches[1] / 1024.0, 1) }
        if ($line -match "^VmHWM:\s+(\d+)\s+kB") { $hwmMb = [math]::Round([double]$Matches[1] / 1024.0, 1) }
    }
    return [PSCustomObject]@{ RssMb = $rssMb; PeakRssMb = $hwmMb }
}

function Get-GraphicsMemMb([string]$Pkg) {
    $mem = adb shell "dumpsys meminfo $Pkg" 2>$null
    $gfxMb = 0.0
    $totalPssMb = 0.0
    foreach ($line in $mem) {
        if ($line -match "^\s*Graphics:\s+(\d+)") { $gfxMb = [math]::Round([double]$Matches[1] / 1024.0, 1) }
        if ($line -match "^\s*TOTAL PSS:\s+(\d+)" -or $line -match "^\s*TOTAL\s+(\d+)") {
            $totalPssMb = [math]::Round([double]$Matches[1] / 1024.0, 1)
        }
    }
    return [PSCustomObject]@{ GraphicsMb = $gfxMb; TotalPssMb = $totalPssMb }
}

function Get-FrameTiming([string]$Pkg) {
    $gfx = adb shell "dumpsys gfxinfo $Pkg" 2>$null
    $p50 = 0.0; $p95 = 0.0; $p99 = 0.0; $jankPct = 0.0; $totalFrames = 0
    foreach ($line in $gfx) {
        if ($line -match "Total frames rendered:\s+(\d+)")     { $totalFrames = [int]$Matches[1] }
        if ($line -match "Janky frames:\s+\d+\s+\(([\d\.]+)%") { $jankPct = [double]$Matches[1] }
        if ($line -match "50th percentile:\s+(\d+)ms")         { $p50 = [double]$Matches[1] }
        if ($line -match "95th percentile:\s+(\d+)ms")         { $p95 = [double]$Matches[1] }
        if ($line -match "99th percentile:\s+(\d+)ms")         { $p99 = [double]$Matches[1] }
    }
    return [PSCustomObject]@{
        TotalFrames = $totalFrames
        JankPct     = $jankPct
        P50Ms       = $p50
        P95Ms       = $p95
        P99Ms       = $p99
    }
}

function Detect-GpuBackend([string]$LogFile) {
    if (-not (Test-Path $LogFile)) { return "Pending" }
    $hits = Select-String -Path $LogFile -Pattern "wgpu|Vulkan|OpenGL ES|Maleoon|Mali|backend" -CaseSensitive:$false | Select-Object -Last 8
    $joined = ($hits | ForEach-Object { $_.Line }) -join "`n"
    if ($joined -match "OpenGL ES|GLES|fallback.*gl") { return "OpenGL ES (Fallback)" }
    if ($joined -match "Vulkan|vkCreate")             { return "Vulkan" }
    return "Detecting..."
}

Assert-AdbReady
$Pkg = Resolve-ProKhatPackage $PackageName

$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
if (-not $OutDir) {
    $OutDir = Join-Path (Get-Location) "diagnostics\prokhat_$stamp"
}
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$gpuInfoFile     = Join-Path $OutDir "device_gpu_info.txt"
$telemetryCsv    = Join-Path $OutDir "telemetry.csv"
$filteredLogFile = Join-Path $OutDir "logcat_filtered.txt"
$crashLogFile    = Join-Path $OutDir "logcat_crash.txt"
$memSnapshotFile = Join-Path $OutDir "final_meminfo.txt"

$model   = (adb shell getprop ro.product.model).Trim()
$sdk     = (adb shell getprop ro.build.version.sdk).Trim()
$abi     = (adb shell getprop ro.product.cpu.abi).Trim()
$egl     = (adb shell getprop ro.hardware.egl).Trim()
$vulkan  = (adb shell getprop ro.hardware.vulkan).Trim()

@(
    "Timestamp:   $(Get-Date -Format o)"
    "Package:     $Pkg"
    "Model:       $model"
    "API Level:   $sdk"
    "ABI:         $abi"
    "EGL Driver:  $egl"
    "Vulkan Prop: $vulkan"
    ""
    "=== SurfaceFlinger GLES / Display ==="
    (adb shell "dumpsys SurfaceFlinger | head -n 45")
    ""
    "=== Vulkan Features ==="
    (adb shell "pm list features | grep -i vulkan")
) | Set-Content -Path $gpuInfoFile

adb logcat -c
adb shell "dumpsys gfxinfo $Pkg reset" | Out-Null

$logArgs = @(
    "logcat", "-v", "threadtime",
    "ProKhatEngine:V", "ProCraftEngine:V", "ProcreateImport:V", "wgpu_hal:I", "wgpu_core:I",
    "Vulkan:I", "OpenGLRenderer:W", "AndroidRuntime:E", "DEBUG:I",
    "libc:F", "tombstoned:I", "*:S"
)
$logProc = Start-Process -FilePath "adb" -ArgumentList $logArgs -RedirectStandardOutput $filteredLogFile -NoNewWindow -PassThru

"Timestamp,PID,RefreshHz,Backend,VmRSS_MB,PeakRSS_MB,Graphics_MB,TotalPSS_MB,Frames,P50_ms,P95_ms,P99_ms,JankPct,Status" |
    Set-Content -Path $telemetryCsv

Write-Host "==> Monitoring '$Pkg' on $model (API $sdk, $abi). Press Ctrl+C to stop." -ForegroundColor Green

$startTime = Get-Date
$maxRssSeen = 0.0; $worstP95Seen = 0.0; $stallCount = 0

try {
    while ($true) {
        if ($DurationSec -gt 0 -and ((Get-Date) - $startTime).TotalSeconds -ge $DurationSec) { break }
        $nowStr = Get-Date -Format "HH:mm:ss"
        $isoStr = Get-Date -Format "o"
        $pidRaw = (adb shell "pidof $Pkg" 2>$null).Trim()

        if (-not $pidRaw) {
            Write-Host "$nowStr  [Waiting for $Pkg to launch on tablet...]" -ForegroundColor Yellow
            Start-Sleep -Seconds $IntervalSec
            continue
        }

        $appPid  = ($pidRaw -split "\s+")[0]
        $hz      = Get-ActiveRefreshHz
        $rssInfo = Get-ProcessRssMb $appPid
        $memInfo = Get-GraphicsMemMb $Pkg
        $frames  = Get-FrameTiming $Pkg
        $backend = Detect-GpuBackend $filteredLogFile

        if ($rssInfo.PeakRssMb -gt $maxRssSeen) { $maxRssSeen = $rssInfo.PeakRssMb }
        if ($frames.P95Ms -gt $worstP95Seen)     { $worstP95Seen = $frames.P95Ms }

        $status = "OK (144Hz)"; $color = "Green"
        if ($frames.P95Ms -ge $StallFrameMs) { $status = "STALL (>16ms)"; $color = "Red"; $stallCount++ }
        elseif ($frames.P95Ms -gt $WarnFrameMs) { $status = "WARN (>8ms)"; $color = "Yellow" }
        elseif ($frames.TotalFrames -eq 0) { $status = "Canvas/SurfaceView (check logcat)"; $color = "Gray" }

        Write-Host ("{0,-9} {1,-6} {2,-7} {3,-10} {4,-10} {5,-9} {6,-9} {7,-9} {8}" -f `
            $nowStr, "$hz", "$($rssInfo.RssMb)M", "$($rssInfo.PeakRssMb)M", "$($memInfo.GraphicsMb)M", `
            "$($frames.P50Ms)/$($frames.P95Ms)ms", "$($frames.P99Ms)ms", $backend.Split(" ")[0], $status) -ForegroundColor $color

        "$isoStr,$appPid,$hz,$backend,$($rssInfo.RssMb),$($rssInfo.PeakRssMb),$($memInfo.GraphicsMb),$($memInfo.TotalPssMb),$($frames.TotalFrames),$($frames.P50Ms),$($frames.P95Ms),$($frames.P99Ms),$($frames.JankPct),$status" |
            Add-Content -Path $telemetryCsv

        adb shell "dumpsys gfxinfo $Pkg reset" | Out-Null
        Start-Sleep -Seconds $IntervalSec
    }
}
finally {
    if ($logProc -and -not $logProc.HasExited) {
        $logProc.Kill()
        $logProc.WaitForExit(3000) | Out-Null
    }
    adb logcat -d -b crash -v threadtime | Set-Content -Path $crashLogFile
    adb shell "dumpsys meminfo $Pkg" 2>$null | Set-Content -Path $memSnapshotFile
    Write-Host "`nDiagnostic bundle saved to: $OutDir" -ForegroundColor Cyan
}
