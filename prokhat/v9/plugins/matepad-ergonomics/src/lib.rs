#![no_std]

use core::sync::atomic::{AtomicBool, AtomicU32, Ordering};

const WINDOW_LEN: usize = 120;
const BUDGET_144HZ_MS: f32 = 6.94;
const MALEOON_STALL_MS: f32 = 16.0;

static HUD_VISIBLE: AtomicBool = AtomicBool::new(true);
static BACKEND_CODE: AtomicU32 = AtomicU32::new(0);

struct TelemetryRing {
    samples_ms: [f32; WINDOW_LEN],
    cursor: usize,
    filled: usize,
    consecutive_stalls: u32,
}

impl TelemetryRing {
    const fn new() -> Self {
        Self {
            samples_ms: [0.0; WINDOW_LEN],
            cursor: 0,
            filled: 0,
            consecutive_stalls: 0,
        }
    }

    fn push(&mut self, frame_ms: f32) {
        self.samples_ms[self.cursor] = frame_ms;
        self.cursor = (self.cursor + 1) % WINDOW_LEN;
        if self.filled < WINDOW_LEN {
            self.filled += 1;
        }
        if frame_ms > MALEOON_STALL_MS {
            self.consecutive_stalls = self.consecutive_stalls.saturating_add(1);
        } else {
            self.consecutive_stalls = 0;
        }
    }

    fn snapshot(&self) -> HudSnapshot {
        if self.filled == 0 {
            return HudSnapshot::default();
        }
        let mut sorted = [0.0f32; WINDOW_LEN];
        let mut sum = 0.0f32;
        for i in 0..self.filled {
            let v = self.samples_ms[i];
            sorted[i] = v;
            sum += v;
        }
        for i in 1..self.filled {
            let key = sorted[i];
            let mut j = i;
            while j > 0 && sorted[j - 1] > key {
                sorted[j] = sorted[j - 1];
                j -= 1;
            }
            sorted[j] = key;
        }

        let avg_ms = sum / (self.filled as f32);
        let p95_idx = ((self.filled * 95) / 100).min(self.filled - 1);
        let p95_ms = sorted[p95_idx];
        let fps = if avg_ms > 0.01 { 1000.0 / avg_ms } else { 0.0 };

        HudSnapshot {
            fps,
            avg_ms,
            p95_ms,
            meeting_144hz: p95_ms <= BUDGET_144HZ_MS * 1.15,
            suggest_gles_fallback: self.consecutive_stalls >= 3,
        }
    }
}

#[repr(C)]
#[derive(Copy, Clone, Default)]
pub struct HudSnapshot {
    pub fps: f32,
    pub avg_ms: f32,
    pub p95_ms: f32,
    pub meeting_144hz: bool,
    pub suggest_gles_fallback: bool,
}

#[repr(C)]
#[derive(Copy, Clone)]
pub struct MatePadLayoutPreset {
    pub sidebar_touch_dp: u32,
    pub top_cutout_clearance_dp: u32,
    pub palm_guard_ms: u32,
    pub target_refresh_hz: u32,
}

static mut RING: TelemetryRing = TelemetryRing::new();
static mut LAST_SNAPSHOT: HudSnapshot = HudSnapshot {
    fps: 0.0,
    avg_ms: 0.0,
    p95_ms: 0.0,
    meeting_144hz: true,
    suggest_gles_fallback: false,
};

#[unsafe(no_mangle)]
pub extern "C" fn on_frame_presented(frame_ms: f32, gpu_backend: u32) {
    BACKEND_CODE.store(gpu_backend, Ordering::Relaxed);
    unsafe {
        let ring = &mut *core::ptr::addr_of_mut!(RING);
        ring.push(frame_ms);
        LAST_SNAPSHOT = ring.snapshot();
    }
}

#[unsafe(no_mangle)]
pub extern "C" fn toggle_hud() -> u32 {
    let next = !HUD_VISIBLE.load(Ordering::Relaxed);
    HUD_VISIBLE.store(next, Ordering::Relaxed);
    u32::from(next)
}

#[unsafe(no_mangle)]
pub extern "C" fn get_hud_snapshot_ptr() -> *const HudSnapshot {
    core::ptr::addr_of!(LAST_SNAPSHOT)
}

#[unsafe(no_mangle)]
pub extern "C" fn get_matepad_3_2_preset() -> *const MatePadLayoutPreset {
    static PRESET: MatePadLayoutPreset = MatePadLayoutPreset {
        sidebar_touch_dp: 56,
        top_cutout_clearance_dp: 28,
        palm_guard_ms: 250,
        target_refresh_hz: 144,
    };
    &PRESET
}

#[panic_handler]
fn panic(_info: &core::panic::PanicInfo) -> ! {
    core::arch::wasm32::unreachable()
}
