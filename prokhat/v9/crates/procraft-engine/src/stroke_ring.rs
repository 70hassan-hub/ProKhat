use std::sync::Mutex;
use rtrb::{Consumer, Producer, RingBuffer};

pub const STROKE_RECORD_BYTES: usize = 40;
pub const FLAG_PREDICTED: u32 = 1 << 0;
pub const FLAG_ERASER: u32 = 1 << 1;

#[repr(C)]
#[derive(Debug, Copy, Clone, Default)]
pub struct StrokeSample {
    pub timestamp_ns: i64,
    pub x: f32,
    pub y: f32,
    pub pressure: f32,
    pub tilt: f32,
    pub azimuth: f32,
    pub roll: f32,
    pub phase: u32,
    pub flags: u32,
}

const _: () = assert!(std::mem::size_of::<StrokeSample>() == STROKE_RECORD_BYTES);

impl StrokeSample {
    #[inline]
    pub fn from_ne_chunk(c: &[u8; STROKE_RECORD_BYTES]) -> Self {
        Self {
            timestamp_ns: i64::from_ne_bytes(c[0..8].try_into().unwrap()),
            x: f32::from_ne_bytes(c[8..12].try_into().unwrap()),
            y: f32::from_ne_bytes(c[12..16].try_into().unwrap()),
            pressure: f32::from_ne_bytes(c[16..20].try_into().unwrap()),
            tilt: f32::from_ne_bytes(c[20..24].try_into().unwrap()),
            azimuth: f32::from_ne_bytes(c[24..28].try_into().unwrap()),
            roll: f32::from_ne_bytes(c[28..32].try_into().unwrap()),
            phase: u32::from_ne_bytes(c[32..36].try_into().unwrap()),
            flags: u32::from_ne_bytes(c[36..40].try_into().unwrap()),
        }
    }

    #[inline]
    pub fn is_predicted(&self) -> bool {
        (self.flags & FLAG_PREDICTED) != 0
    }
}

pub struct StrokeProducer {
    committed: Mutex<Producer<StrokeSample>>,
    predicted: Mutex<Producer<StrokeSample>>,
}

pub struct StrokeConsumer {
    committed: Consumer<StrokeSample>,
    predicted: Consumer<StrokeSample>,
    predicted_tail: Vec<StrokeSample>,
    consecutive_slow_frames: u32,
}

pub fn create_stroke_channel() -> (StrokeProducer, StrokeConsumer) {
    let (c_tx, c_rx) = RingBuffer::new(4096);
    let (p_tx, p_rx) = RingBuffer::new(256);
    (
        StrokeProducer {
            committed: Mutex::new(c_tx),
            predicted: Mutex::new(p_tx),
        },
        StrokeConsumer {
            committed: c_rx,
            predicted: p_rx,
            predicted_tail: Vec::with_capacity(16),
            consecutive_slow_frames: 0,
        },
    )
}

impl StrokeProducer {
    pub fn push_raw_bytes(&self, bytes: &[u8]) -> usize {
        let mut pushed = 0;
        let mut c_tx = self.committed.lock().unwrap();
        let mut p_tx = self.predicted.lock().unwrap();

        for chunk in bytes.chunks_exact(STROKE_RECORD_BYTES) {
            let arr: &[u8; STROKE_RECORD_BYTES] = chunk.try_into().unwrap();
            let sample = StrokeSample::from_ne_chunk(arr);
            let target = if sample.is_predicted() { &mut *p_tx } else { &mut *c_tx };
            if target.push(sample).is_ok() {
                pushed += 1;
            }
        }
        pushed
    }
}

impl StrokeConsumer {
    pub fn drain_for_frame<FCommit, FPredict>(
        &mut self,
        mut on_commit: FCommit,
        mut on_predict: FPredict,
    ) where
        FCommit: FnMut(StrokeSample),
        FPredict: FnMut(&[StrokeSample]),
    {
        let mut saw_real_update = false;
        while let Ok(sample) = self.committed.pop() {
            saw_real_update = true;
            on_commit(sample);
        }

        if saw_real_update {
            self.predicted_tail.clear();
        }
        while let Ok(pred) = self.predicted.pop() {
            if self.predicted_tail.len() < 8 {
                self.predicted_tail.push(pred);
            }
        }
        if !self.predicted_tail.is_empty() {
            on_predict(&self.predicted_tail);
        }
    }

    pub fn record_frame_time_ms(&mut self, frame_ms: f32) -> bool {
        if frame_ms > 16.0 {
            self.consecutive_slow_frames += 1;
        } else {
            self.consecutive_slow_frames = 0;
        }
        self.consecutive_slow_frames >= 3
    }
}
