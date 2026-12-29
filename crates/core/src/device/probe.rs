//! The graphics driver tried in a process of its own before the app's, where the platform gives one
//! (Android's `:gpuprobe` service, see the app's `GpuProbeService`).
//!
//! The record's try (see the parent module) learns from a driver that crashes the app, but only the
//! next start gains by it: the first start, and the first after each update, still closed in front
//! of the person. So while the app has made no device in this build ([`gpu_probe_needed`]), another
//! process of the app makes one first, with every pipeline, and draws a small canvas on it
//! ([`gpu_probe_run`]), keeping the same record in the same folder. A crash there ends that process
//! alone, its try left unfinished as ever, and the app's own start moves on by it; a try that went
//! well leaves the pipelines compiled for the app to load (see `procraft_gpu`'s `kept.rs`).
//!
//! Meanwhile whoever wants the app's device waits ([`wait_for_probe`]), so that the driver is tried
//! in no other process and the record has one writer at a time. A probe that can't run, or never
//! says how it went, holds nothing up for good ([`WAIT_MOST`]): the app then tries the driver itself.
//!
//! A try also stays unfinished where the person or the system ended its process, which says nothing
//! of the driver: told how the processes ended, it is taken back ([`gpu_processes_ended`]).

use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Condvar, Mutex, PoisonError};
use std::time::{Duration, Instant, UNIX_EPOCH};

use procraft_gpu::Gpu;

use super::{RECORD, Showing, Stage, after_build, built_by, read, record, without_making, write_record, writing};

/// The longest the app's device waits for the probe: past the app's own limits for its two tries
/// (see `GpuProbe.kt`), for an app that never says it is over.
const WAIT_MOST: Duration = Duration::from_secs(75);

/// The side of the canvas the probe draws, pixels.
const DRAWN_SIDE: u32 = 64;

/// The most of the time between two looks at a probe that counts towards its age: an app left for
/// another is frozen with its probe, and that time says nothing of the driver.
const LOOK: Duration = Duration::from_secs(1);

/// A probe under way, and who waits for it.
struct Probe {
    /// When it was last looked at, and how old it was then; none, none under way.
    age: Mutex<Option<(Instant, Duration)>>,
    over: Condvar,
}

static PROBE: Probe = Probe { age: Mutex::new(None), over: Condvar::new() };

impl Probe {
    fn set(&self, began: Option<Instant>) {
        *self.age.lock().unwrap_or_else(PoisonError::into_inner) = began.map(|at| (at, Duration::ZERO));
        self.over.notify_all();
    }

    /// Whether it is still under way after waiting `wait` for it at most; no longer once it is
    /// `most` old.
    fn under_way(&self, wait: Duration, most: Duration) -> bool {
        let asked = Instant::now();
        let mut under_way = self.age.lock().unwrap_or_else(PoisonError::into_inner);
        loop {
            let Some((seen, age)) = under_way.as_mut() else { return false };
            *age += seen.elapsed().min(LOOK);
            *seen = Instant::now();
            let left = most.saturating_sub(*age);
            if left.is_zero() {
                log::warn!("the GPU's probe never said it was over: the app tries the driver itself");
                *under_way = None;
                return false;
            }
            let wait = wait.saturating_sub(asked.elapsed());
            if wait.is_zero() {
                return true;
            }
            let wait = wait.min(left).min(LOOK);
            under_way = self.over.wait_timeout(under_way, wait).unwrap_or_else(PoisonError::into_inner).0;
        }
    }
}

/// Whether the last runs' crashes moved this start to another backend (see
/// [`super::driver_crashes`]), which the record then says was made without anyone having made it.
static MOVED: AtomicBool = AtomicBool::new(false);

/// The record's start was changed by how the last runs ended (see [`MOVED`]).
pub(super) fn start_moved() {
    MOVED.store(true, Ordering::Relaxed);
}

/// Whether the driver is to be tried in a process of its own first: no device made yet in this build
/// on the backend the record starts from. It asks the driver nothing. Call it after
/// [`super::set_gpu_record_folder`] (without a record there is nothing to tell the app by) and
/// [`super::driver_crashes::gpu_last_runs`].
#[uniffi::export]
pub fn gpu_probe_needed() -> bool {
    record().is_some_and(|(dir, build)| MOVED.load(Ordering::Relaxed) || needed_in(&dir, &build))
}

/// [`gpu_probe_needed`] by the record in `dir`, in the build `build`.
fn needed_in(dir: &Path, build: &str) -> bool {
    let saved = std::fs::read_to_string(dir.join(RECORD)).unwrap_or_default();
    let made = matches!(read(&saved), Some((_, Stage::Made | Stage::Drew)));
    !(made && built_by(&saved) == build.trim())
}

/// The app is about to try the driver in another process: its own device waits until
/// [`gpu_probe_ended`]. Call it before anything can ask for the device.
#[uniffi::export]
pub fn gpu_probe_began() {
    MOVED.store(false, Ordering::Relaxed);
    PROBE.set(Some(Instant::now()));
}

/// The probe is over, however it went: the app's device may be made.
#[uniffi::export]
pub fn gpu_probe_ended() {
    PROBE.set(None);
}

/// The app ended the probe itself, for taking too long (its process gone by now): with nothing but
/// OpenGL ES left, slow is no crash. Read as one, it sent the app back to Vulkan, whose driver had
/// just crashed the probe before, and closed the app after all.
#[uniffi::export]
pub fn gpu_probe_stuck() {
    if let Some((dir, build)) = record() {
        stuck_in(&dir, &build, &Gpu::backends());
    }
}

/// [`gpu_probe_stuck`] for the record in `dir`, in the build `build`, of the backends `order`. A
/// try of any other backend stays unfinished: the next is started from.
fn stuck_in(dir: &Path, build: &str, order: &[procraft_gpu::wgpu::Backends]) {
    let _writing = writing();
    let path = dir.join(RECORD);
    let saved = std::fs::read_to_string(&path).unwrap_or_default();
    if let Some((backend, Stage::Trying)) = read(&saved)
        && order.get(backend) == Some(&procraft_gpu::wgpu::Backends::GL)
    {
        log::info!("OpenGL ES was slow to answer its probe: started on all the same");
        let rest = without_making(after_build(&saved));
        write_record(&path, &format!("{backend} {}", Stage::Made.word()), build.trim(), &rest);
    }
}

/// Waits while the driver is being tried in another process; at once where none is.
pub(crate) fn wait_for_probe() {
    while PROBE.under_way(WAIT_MOST, WAIT_MOST) {}
}

/// Whether the driver is still being tried in another process, after waiting `wait` for it at most:
/// for a thread that has something else to look at meanwhile.
#[cfg_attr(not(any(target_os = "android", target_os = "ios")), allow(dead_code))]
pub(crate) fn probe_under_way(wait: Duration) -> bool {
    PROBE.under_way(wait, WAIT_MOST)
}

/// The probe itself, in its own process: the app's device and its canvases' pipelines made and a
/// small canvas drawn, with the app's own record in `dir` for `build` (word for word what the app
/// gives [`super::set_gpu_record_folder`], or neither the record nor the pipelines kept would be the
/// app's). Whether it drew; a driver that crashes never returns.
#[uniffi::export]
pub fn gpu_probe_run(dir: String, build: String) -> bool {
    super::set_gpu_record_folder(dir, build);
    super::warm_gpu();
    if super::kept().is_none() {
        return false;
    }
    // at risk again until it is read back, as a canvas's first frame is
    let _trying = Showing::begin();
    let drew = crate::CanvasSession::new(DRAWN_SIDE, DRAWN_SIDE).preview_png(DRAWN_SIDE).is_some();
    log::info!("the GPU's probe: a small canvas {}", if drew { "drawn" } else { "not drawn" });
    drew
}

/// How one of the app's processes ended (the probe's too), as the platform keeps it.
#[derive(uniffi::Record, Clone, Copy, Debug)]
pub struct EndedProcess {
    /// When it ended, milliseconds since 1970.
    pub ended: i64,
    /// Why, as Android numbers it (`ApplicationExitInfo`'s reasons).
    pub reason: i32,
}

/// Whether a process that ended for Android's `reason` may have been taken down by its driver:
/// unknown, ended by itself or a signal, crashed, not answering, or failed to start. Not the
/// system short of memory, the person closing or stopping the app, an update of it, and the like.
fn may_have_crashed(reason: i32) -> bool {
    matches!(reason, 0..=2 | 4..=7)
}

/// Hands the core how the app's processes ended lately (Android keeps them from Android 11 on): a
/// try left unfinished by one the person or the system ended isn't a crash of the driver's, and is
/// taken back. Call it before [`super::driver_crashes::gpu_last_runs`], and after a probe that died.
#[uniffi::export]
pub fn gpu_processes_ended(ended: Vec<EndedProcess>) {
    super::start_log();
    if let Some((dir, _)) = record() {
        take_back_in(&dir, &ended);
    }
}

/// Whether what the file at `path` says was under way was cut short by no crash: of the processes
/// `ended` since it was written, there is one, and none may have crashed.
fn cut_short(path: &Path, ended: &[EndedProcess]) -> bool {
    let written = std::fs::metadata(path).and_then(|m| m.modified()).ok();
    let Some(written) = written.and_then(|at| at.duration_since(UNIX_EPOCH).ok()) else { return false };
    let since = |p: &&EndedProcess| u128::try_from(p.ended).is_ok_and(|at| at >= written.as_millis());
    ended.iter().any(|p| since(&p)) && !ended.iter().filter(since).any(|p| may_have_crashed(p.reason))
}

/// [`gpu_processes_ended`] for the record in `dir`, and the mark left while Vulkan's GPUs are listed
/// beside it. The try taken back leaves the backend to start from as it was, made in no build (so
/// that it is probed still, see [`needed_in`]).
fn take_back_in(dir: &Path, ended: &[EndedProcess]) {
    let mark = dir.join(procraft_gpu::VULKAN_LISTING);
    if cut_short(&mark, ended) {
        log::info!("listing Vulkan's GPUs was cut short, by no crash: listed again");
        let _ = std::fs::remove_file(&mark);
    }
    let _writing = writing();
    let path = dir.join(RECORD);
    let saved = std::fs::read_to_string(&path).unwrap_or_default();
    if let Some((backend, Stage::Trying)) = read(&saved)
        && cut_short(&path, ended)
    {
        log::info!("graphics backend {backend} never finished its try, but the app didn't crash: tried again");
        write_record(&path, &format!("{backend} {}", Stage::Made.word()), "", &without_making(after_build(&saved)));
    }
}

#[cfg(test)]
mod tests {
    use super::super::start_crash::NOTE;
    use super::super::{making, making_in, note_in, noted_for, start_by_record};
    use super::*;
    use procraft_gpu::wgpu::Backends;

    /// Android's backends, Vulkan first.
    const TWO: [Backends; 2] = [Backends::VULKAN, Backends::GL];

    const SYSTEM: &str = "HUAWEI/PCE-W30/HWPCE:12/HUAWEIPCE-W30/104.0.0.1:user/release-keys";

    fn folder(name: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("procraft-gpu-probe-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn record_of(dir: &Path) -> String {
        std::fs::read_to_string(dir.join(RECORD)).unwrap_or_default()
    }

    /// A process of the app making its device with the record in `dir` (as `warm_gpu` goes), Vulkan's
    /// driver crashing it as it compiles if `crashes`: the backend it was on.
    fn warmed(dir: &Path, build: &str, commit: &str, crashes: bool) -> usize {
        let backend = start_by_record(Some(&(dir.to_path_buf(), build.to_owned())), commit, &TWO, None, false);
        noted_for(dir, build, commit, &TWO, backend, Stage::Trying);
        if crashes && backend == 0 {
            making_in(dir, "filter", "fs_liquified");
        } else {
            noted_for(dir, build, commit, &TWO, backend, Stage::Made);
        }
        backend
    }

    #[test]
    fn a_probe_is_needed_until_a_device_was_made_in_this_build() {
        let dir = folder("needed");
        assert!(needed_in(&dir, "b"), "a fresh install");
        for (stage, needed) in [(Stage::Trying, true), (Stage::Made, false), (Stage::Drew, false)] {
            let _ = std::fs::remove_file(dir.join(RECORD));
            note_in(&dir, "b", 0, stage);
            assert_eq!(needed_in(&dir, "b"), needed, "{stage:?}");
            assert_eq!(needed_in(&dir, " b "), needed, "{stage:?}");
            assert!(needed_in(&dir, "another"), "{stage:?} in another build");
        }
        std::fs::remove_dir_all(dir).unwrap();
    }

    /// The first start of each build on a tablet whose Vulkan driver crashes the process that tries
    /// it: only the probe's crashes, a second probe finds OpenGL ES makes its device, and the app's
    /// own start is on it. Where nothing crashes one probe is enough, and the app is on Vulkan.
    #[test]
    fn a_driver_that_crashes_does_it_in_the_probe_alone() {
        let dir = folder("crash");
        for (installed, commit) in [(100, "aaaaaaaa1"), (200, "bbbbbbbb2")] {
            let build = format!("{installed} {SYSTEM}");
            assert!(needed_in(&dir, &build));
            assert_eq!(warmed(&dir, &build, commit, true), 0, "the first probe tries Vulkan");
            assert!(needed_in(&dir, &build));
            assert_eq!(warmed(&dir, &build, commit, true), 1, "the second OpenGL ES");
            assert!(!needed_in(&dir, &build));
            assert_eq!(warmed(&dir, &build, commit, true), 1, "the app Vulkan never");
        }
        let dir = folder("fine");
        let build = format!("100 {SYSTEM}");
        assert_eq!(warmed(&dir, &build, "aaaaaaaa1", false), 0);
        assert!(!needed_in(&dir, &build));
        assert_eq!(warmed(&dir, &build, "aaaaaaaa1", false), 0);
        for name in ["crash", "fine"] {
            std::fs::remove_dir_all(folder(name)).unwrap();
        }
    }

    /// A try whose process the person or the system ended is taken back, whichever process it was: the
    /// same backend again, probed first, no crash noted. One that crashed (or a crash among those
    /// that ended since), or that no end is known of, stands.
    #[test]
    fn a_try_cut_short_by_no_crash_is_taken_back() {
        let dir = folder("cut");
        let build = format!("100 {SYSTEM}");
        let now = || i64::try_from(UNIX_EPOCH.elapsed().unwrap().as_millis()).unwrap() + 5_000;
        let ended = |reason: i32| EndedProcess { ended: now(), reason };
        let before = |reason: i32| EndedProcess { ended: now() - 3_600_000, reason };
        let crashes =
            "driver crashes: vulkan 1, gl 0, settled on none, left vulkan no, seen 1, by frames yes, system s";
        let try_on = |backend: usize| {
            let _ = std::fs::remove_file(dir.join(RECORD));
            std::fs::write(dir.join(RECORD), format!("1 drew\n{SYSTEM}\n{crashes}")).unwrap();
            note_in(&dir, &build, backend, Stage::Trying);
            making_in(&dir, "filter", "fs_liquified");
        };
        // short of memory; closed by the person; stopped; updated
        for reason in [3, 10, 11, 16] {
            try_on(0);
            take_back_in(&dir, &[ended(reason), before(5)]);
            let saved = record_of(&dir);
            assert_eq!(
                (read(&saved), built_by(&saved), making(&saved)),
                (Some((0, Stage::Made)), "", None),
                "{reason}"
            );
            assert!(saved.ends_with(crashes), "{saved}");
            assert!(needed_in(&dir, &build));
            assert_eq!(warmed(&dir, &build, "aaaaaaaa1", false), 0);
            assert!(!dir.join(NOTE).exists());
        }
        // a crash, a signal, not answering; a crash with the app closed since; an end before the try,
        // and none known
        let stands: [&[EndedProcess]; 6] =
            [&[ended(5)], &[ended(2)], &[ended(6)], &[ended(10), ended(5)], &[before(10)], &[]];
        for ends in stands {
            try_on(1);
            let saved = record_of(&dir);
            take_back_in(&dir, ends);
            assert_eq!(record_of(&dir), saved, "{ends:?}");
        }
        // nothing being tried: nothing to take back
        note_in(&dir, &build, 1, Stage::Made);
        let saved = record_of(&dir);
        take_back_in(&dir, &[ended(10)]);
        assert_eq!(record_of(&dir), saved);
        // the listing's mark, the same way
        let mark = dir.join(procraft_gpu::VULKAN_LISTING);
        std::fs::write(&mark, &build).unwrap();
        take_back_in(&dir, &[ended(5)]);
        assert!(mark.exists());
        take_back_in(&dir, &[ended(10)]);
        assert!(!mark.exists());
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn the_device_waits_for_the_probe_and_no_longer_than_its_limit() {
        let (long, short) = (Duration::from_secs(60), Duration::from_millis(30));
        let probe = std::sync::Arc::new(Probe { age: Mutex::new(None), over: Condvar::new() });
        // none under way: at once
        let asked = Instant::now();
        assert!(!probe.under_way(long, long));
        // under way: still, after a look; then released as it ends
        probe.set(Some(Instant::now()));
        assert!(probe.under_way(short, long));
        let waiting = std::sync::Arc::clone(&probe);
        let waiter = std::thread::spawn(move || waiting.under_way(long, long));
        std::thread::sleep(short);
        probe.set(None);
        assert!(!waiter.join().unwrap());
        // never ended: let go at its limit, and for good
        probe.set(Some(Instant::now()));
        assert!(!probe.under_way(long, short));
        assert!(!probe.under_way(Duration::ZERO, long));
        assert!(asked.elapsed() < long);
    }

    /// Vulkan's driver crashed the first probe and the app ended the second, slow on OpenGL ES: the
    /// app starts on OpenGL ES, not on the driver that crashed. A probe ended on Vulkan moves on.
    #[test]
    fn a_slow_probe_on_opengl_es_does_not_send_the_app_back_to_the_driver_that_crashed() {
        use super::super::{note_in, start_by_record};
        use procraft_gpu::wgpu::Backends;
        let order = [Backends::VULKAN, Backends::GL];
        let dir = std::env::temp_dir().join(format!("procraft-gpu-probe-stuck-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let build = "100 a/system".to_owned();
        let kept = (dir.clone(), build.clone());
        let start = || start_by_record(Some(&kept), "aaaaaaaa1", &order, None, false);
        assert_eq!(start(), 0);
        note_in(&dir, &build, 0, Stage::Trying);
        stuck_in(&dir, &build, &order);
        assert_eq!(start(), 1, "Vulkan's try unfinished: the next backend");
        note_in(&dir, &build, 1, Stage::Trying);
        assert_eq!(start(), 0, "as a crash on both would go");
        stuck_in(&dir, &build, &order);
        assert_eq!(start(), 1);
        assert!(!needed_in(&dir, &build), "not probed again in this build");
        procraft_gpu::vulkan_crashed(false);
        std::fs::remove_dir_all(dir).unwrap();
    }

    /// Time the app was frozen in the background, its probe with it, is no sign of a stuck driver.
    #[test]
    fn a_probe_frozen_with_the_app_is_still_waited_for() {
        let probe = Probe { age: Mutex::new(None), over: Condvar::new() };
        let Some(long_ago) = Instant::now().checked_sub(Duration::from_secs(600)) else {
            return eprintln!("skipped: the machine only just started");
        };
        probe.set(Some(long_ago));
        assert!(probe.under_way(Duration::ZERO, WAIT_MOST));
    }
}
