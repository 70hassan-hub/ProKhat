//! Single-line drop-in module aggregator for upstream `crates/procraft-android/src/lib.rs`.
//! Add `mod prokhat_mod;` to upstream's `lib.rs` to expose all 20 ProKhat JNI symbols.

pub mod calligraphy_jni;
pub mod engine_bridge;
pub mod export_jni;
pub mod input_jni;
pub mod logo_grid_jni;
pub mod procreate_jni;
