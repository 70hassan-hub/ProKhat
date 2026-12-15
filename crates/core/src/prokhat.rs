// SPDX-License-Identifier: MIT OR Apache-2.0
//! The source kit is pinned under prokhat/v9. Expose its vector writers through
//! the same UniFFI library as the canvas. No second JVM loader or session.
use crate::{qalam_marks, studio_grid};

#[uniffi::export]
pub fn prokhat_grid_svg(json: String, width: u32, height: u32, sheet: bool) -> Option<String> {
    if json.len() > 1_048_576 || !(1..=32768).contains(&width) || !(1..=32768).contains(&height) {
        return None;
    }
    let mut stack = studio_grid::OverlayStack::from_json(&json).ok()?;
    if stack.layers.len() > 64 || !stack.layers.iter().any(|l| l.visible) {
        return None;
    }
    for l in &mut stack.layers {
        l.name = l.name.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;");
    }
    Some(if sheet {
        studio_grid::export_spec_sheet_svg(&stack, width, height, "ProKhat", "#F6EBD6", None)
    } else {
        studio_grid::export_stack_svg(&stack, width, height)
    })
}

#[uniffi::export]
pub fn prokhat_mark_svg(id: String, width: f32) -> Option<String> {
    if !width.is_finite() { return None; }
    let mark = qalam_marks::lookup_harakat(&id)?;
    Some(qalam_marks::export_harakat_svg(&mark, width.clamp(1.0, 512.0), "#191D35"))
}

#[test]
fn studio_export() {
    assert!(prokhat_grid_svg("{}".into(), 100, 100, false).is_none());
    assert!(prokhat_mark_svg("fatha".into(), 32.).unwrap().contains("<svg"));
    assert!(prokhat_mark_svg("bad".into(), 32.).is_none());
}
