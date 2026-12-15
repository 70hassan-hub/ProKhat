#![cfg(target_os = "android")]

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jfloat, jfloatArray, jint, jstring};
use jni::JNIEnv;
use logo_grid::{
    export_spec_sheet_svg, export_stack_svg, export_svg, snap_point, snap_point_stack, LogoGridConfig, OverlayStack,
};

#[allow(clippy::too_many_arguments)]
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_LogoGridNativeBridge_nativeExportSvg(
    env: JNIEnv,
    _class: JClass,
    canvas_w: jint,
    canvas_h: jint,
    divisions: jint,
    show_harmonic: jboolean,
    show_golden: jboolean,
    center_x: jfloat,
    center_y: jfloat,
    side_px: jfloat,
    rotation_deg: jfloat,
    opacity: jfloat,
    stroke_width_px: jfloat,
    color_argb: jint,
    golden_argb: jint,
) -> jstring {
    let cfg = LogoGridConfig {
        divisions: divisions.max(6) as u32,
        show_construction_circles: show_harmonic != 0,
        show_golden_circle: show_golden != 0,
        center_x,
        center_y,
        side_px,
        rotation_deg,
        opacity,
        stroke_width_px,
        color_rgba: argb_to_rgba(color_argb),
        golden_color_rgba: argb_to_rgba(golden_argb),
        ..Default::default()
    };

    let svg = export_svg(&cfg, canvas_w.max(1) as u32, canvas_h.max(1) as u32);
    env.new_string(svg)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[allow(clippy::too_many_arguments)]
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_LogoGridNativeBridge_nativeSnapPoint(
    env: JNIEnv,
    _class: JClass,
    x: jfloat,
    y: jfloat,
    divisions: jint,
    show_harmonic: jboolean,
    show_golden: jboolean,
    center_x: jfloat,
    center_y: jfloat,
    side_px: jfloat,
    rotation_deg: jfloat,
    snap_radius_px: jfloat,
) -> jfloatArray {
    let cfg = LogoGridConfig {
        divisions: divisions.max(6) as u32,
        show_construction_circles: show_harmonic != 0,
        show_golden_circle: show_golden != 0,
        center_x,
        center_y,
        side_px,
        rotation_deg,
        snap_enabled: true,
        snap_radius_px,
        ..Default::default()
    };
    let (sx, sy) = snap_point(&cfg, x, y);
    let out = env.new_float_array(2).unwrap();
    let _ = env.set_float_array_region(&out, 0, &[sx, sy]);
    out.into_raw()
}

/// Exports a multi-overlay JSON stack (Logo, Modular, Baseline, Isometric, Modulor, Golden, Symmetry, Icon)
/// into a single grouped vector SVG.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_LogoGridNativeBridge_nativeExportStackSvgJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    stack_json: JString<'local>,
    canvas_w: jint,
    canvas_h: jint,
) -> jstring {
    let raw: String = match env.get_string(&stack_json) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let Ok(stack) = OverlayStack::from_json(&raw) else {
        return std::ptr::null_mut();
    };
    let svg = export_stack_svg(&stack, canvas_w.max(1) as u32, canvas_h.max(1) as u32);
    env.new_string(svg)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

/// Snaps a stylus coordinate against every visible, snap-enabled overlay in the JSON stack.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_LogoGridNativeBridge_nativeSnapStackPointJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    stack_json: JString<'local>,
    x: jfloat,
    y: jfloat,
) -> jfloatArray {
    let raw: String = env
        .get_string(&stack_json)
        .map(Into::into)
        .unwrap_or_default();
    let (sx, sy) = OverlayStack::from_json(&raw)
        .map(|stack| snap_point_stack(&stack, x, y))
        .unwrap_or((x, y));

    let out = env.new_float_array(2).unwrap();
    let _ = env.set_float_array_region(&out, 0, &[sx, sy]);
    out.into_raw()
}

fn argb_to_rgba(argb: jint) -> [u8; 4] {
    let u = argb as u32;
    [
        ((u >> 16) & 0xFF) as u8,
        ((u >> 8) & 0xFF) as u8,
        (u & 0xFF) as u8,
        ((u >> 24) & 0xFF) as u8,
    ]
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_LogoGridNativeBridge_nativeExportSpecSheetSvgJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    stack_json: JString<'local>,
    canvas_w: jint,
    canvas_h: jint,
    project_title: JString<'local>,
    bg_hex: JString<'local>,
    artwork_b64: JString<'local>,
) -> jstring {
    let raw: String = match env.get_string(&stack_json) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let Ok(stack) = OverlayStack::from_json(&raw) else {
        return std::ptr::null_mut();
    };
    let title: String = env.get_string(&project_title).map(Into::into).unwrap_or_else(|_| "ProKhat Artwork".into());
    let bg: String = env.get_string(&bg_hex).map(Into::into).unwrap_or_else(|_| "#191D35".into());
    let b64: String = env.get_string(&artwork_b64).map(Into::into).unwrap_or_default();
    let b64_opt = if b64.is_empty() { None } else { Some(b64.as_str()) };

    let svg = export_spec_sheet_svg(&stack, canvas_w.max(1) as u32, canvas_h.max(1) as u32, &title, &bg, b64_opt);
    env.new_string(svg)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
