#![cfg(target_os = "android")]

use jni::objects::{JByteBuffer, JClass};
use jni::sys::{jint, jlong};
use jni::JNIEnv;
use procraft_engine::stroke_ring::{StrokeProducer, STROKE_RECORD_BYTES};

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_input_MatePadStylusController_nativePushStrokeBuffer(
    env: JNIEnv,
    _class: JClass,
    producer_ptr: jlong,
    direct_buf: JByteBuffer,
    sample_count: jint,
) -> jint {
    if producer_ptr == 0 || sample_count <= 0 {
        return 0;
    }

    let Ok(raw_ptr) = env.get_direct_buffer_address(&direct_buf) else {
        return 0;
    };
    let Ok(capacity) = env.get_direct_buffer_capacity(&direct_buf) else {
        return 0;
    };

    let byte_len = (sample_count as usize).saturating_mul(STROKE_RECORD_BYTES);
    if byte_len > capacity {
        return 0;
    }

    let producer = unsafe { &*(producer_ptr as *const StrokeProducer) };
    let slice = unsafe { std::slice::from_raw_parts(raw_ptr, byte_len) };
    producer.push_raw_bytes(slice) as jint
}
