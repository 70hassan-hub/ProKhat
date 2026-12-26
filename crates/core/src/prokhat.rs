// SPDX-License-Identifier: MIT OR Apache-2.0
//! The source kit is pinned under prokhat/v9. Expose its vector writers through
//! the same UniFFI library as the canvas. No second JVM loader or session.
mod builder;

#[uniffi::export]
pub fn prokhat_shape_mesh(json: String, width: u32, height: u32, gap: f32) -> Option<String> {
    builder::build(&json, width, height, gap)
}

use crate::{qalam_marks, studio_grid, CanvasSession};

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
        studio_grid::export_spec_sheet_svg(&stack, width, height, "ProKhat", sheet_paper(&stack), None)
    } else {
        studio_grid::export_stack_svg(&stack, width, height)
    })
}

/// The paper the faintest visible guide stands out on most: the studio's navy under its light lines,
/// ivory under ink, a slate where a stack has both.
fn sheet_paper(stack: &studio_grid::OverlayStack) -> &'static str {
    let light = |c: [u8; 3]| {
        let [r, g, b] = c.map(|v| (f32::from(v) / 255.).powf(2.2));
        0.2126 * r + 0.7152 * g + 0.0722 * b + 0.05
    };
    let papers = [("#191D35", [0x19, 0x1D, 0x35]), ("#F6EBD6", [0xF6, 0xEB, 0xD6]), ("#6B748B", [0x6B, 0x74, 0x8B])];
    let faintest = |paper: [u8; 3]| {
        stack.layers.iter().filter(|l| l.visible).map(|l| {
            let [r, g, b, _] = l.style.color_rgba;
            let ratio = light([r, g, b]) / light(paper);
            ratio.max(1. / ratio)
        }).fold(f32::INFINITY, f32::min)
    };
    let mut best = papers[0];
    for paper in papers {
        if faintest(paper.1) > faintest(best.1) { best = paper; }
    }
    best.0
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

use procraft_engine::geom::Vec2;

pub(crate) struct Guide {
    geometry: studio_grid::OverlayGeometry,
    radius: f32,
}

// Project against the cached document-space vector paths. No JSON, geometry
// construction or heap allocation inside the per-sample loop.
pub(crate) fn snap(guides: &[Guide], p: Vec2) -> Vec2 {
    if guides.is_empty() { return p; }
    let mut best = p;
    let mut distance = f32::INFINITY;
    for guide in guides {
        let g = &guide.geometry;
        let mut candidate = |x: f32, y: f32| {
            let d = (x-p.x).powi(2) + (y-p.y).powi(2);
            if d < distance && d <= guide.radius.powi(2) {
                distance = d;
                best = Vec2::new(x,y);
            }
        };
        let mut segment = |x: f32, y: f32, x2: f32, y2: f32| {
            let (dx,dy) = (x2-x,y2-y);
            let t = (((p.x-x)*dx+(p.y-y)*dy)/(dx*dx+dy*dy).max(1e-8)).clamp(0.,1.);
            candidate(x+t*dx,y+t*dy);
        };
        for l in g.lines() {
            segment(l.x1,l.y1,l.x2,l.y2);
        }
        for line in &g.polylines {
            for pair in line.points.windows(2) {
                segment(pair[0].0,pair[0].1,pair[1].0,pair[1].1);
            }
        }
        for r in &g.rounded_rects {
            let (x,y) = r.closest(p.x,p.y);
            candidate(x,y);
        }
        for c in &g.circles {
            let (dx,dy) = (p.x-c.cx,p.y-c.cy);
            let r = dx.hypot(dy);
            if r > 0.0001 {
                candidate(c.cx+dx*c.radius/r,c.cy+dy*c.radius/r);
            }
        }
    }
    best
}

#[uniffi::export]
impl CanvasSession {
    pub fn prokhat_set_guides(&self, json: String) {
        let mut guides = Vec::new();
        if !json.is_empty() && json.len() <= 1_048_576 {
            if let Ok(stack) = studio_grid::OverlayStack::from_json(&json) {
                for layer in stack.layers.iter().filter(|l| l.visible && l.snap_enabled).take(64) {
                    guides.push(Guide {
                        geometry: studio_grid::generate_layer_geometry(layer),
                        radius: layer.snap_radius_px.clamp(0., 32.),
                    });
                }
            }
        }
        self.shared.lock().studio_guides = guides;
    }
}

#[test]
fn near_segment_only() {
    let mut g = studio_grid::OverlayGeometry::default();
    g.primary_lines.push(studio_grid::LineSegment {x1:10., y1:4., x2:23., y2:4.});
    let grid = [Guide {geometry:g, radius:3.}];
    assert_eq!(snap(&grid,Vec2::new(15.,6.)).y,4.);
    assert_eq!(snap(&grid,Vec2::new(32.,6.)).y,6.);
    assert_eq!(snap(&[],Vec2::new(15.,6.)).y,6.);
}

#[test]
fn icon_keylines_are_magnetic() {
    let raw = r#"{"id":"k","name":"K","visible":true,"locked":true,"snap_enabled":true,"snap_radius_px":10,"transform":{"center_x":540,"center_y":540,"width_px":1080,"height_px":1080,"rotation_deg":0},"style":{"opacity":0.4,"stroke_width_px":1,"color_rgba":[255,240,220,255],"accent_rgba":[220,80,45,255]},"kind":{"type":"icon_keylines","show_subgrid":false,"show_safe_circle":false,"show_keyline_rects":false,"corner_radius_ratio":0.2}}"#;
    let layer: studio_grid::OverlayLayer = serde_json::from_str(raw).unwrap();
    let grid = [Guide {geometry:studio_grid::generate_layer_geometry(&layer), radius:10.}];
    // The 72/108 mask runs from 180 to 900. No line or circle passes near here.
    let p = snap(&grid,Vec2::new(650.,186.));
    assert!((p.x-650.).abs() < 0.01 && (p.y-180.).abs() < 0.01, "{p:?}");
    let far = Vec2::new(650.,192.);
    assert_eq!(snap(&grid,far),far);
}

#[test]
fn grouped_and_sheet_export() {
    let raw = r#"{"layers":[{"id":"one","name":"Ink & gold","visible":true,"locked":true,"snap_enabled":false,"snap_radius_px":10,"transform":{"center_x":160,"center_y":100,"width_px":160,"height_px":160,"rotation_deg":0},"style":{"opacity":0.4,"stroke_width_px":1,"color_rgba":[255,240,220,255],"accent_rgba":[220,80,45,255]},"kind":{"type":"logo_construction","divisions":12,"show_construction_circles":true,"show_golden_circle":false}}]}"#;
    for sheet in [true,false] {
        let svg = prokhat_grid_svg(raw.into(),320,200,sheet).unwrap();
        assert!(svg.contains("<svg") && !svg.contains("Ink & gold"));
    }
}

#[test]
fn a_spec_sheet_s_paper_is_never_its_lines_colour() {
    let layer = |id: &str, visible: bool, c: [u8; 3]| format!(r#"{{"id":"{id}","name":"L","visible":{visible},"locked":true,"snap_enabled":false,"snap_radius_px":10,"transform":{{"center_x":160,"center_y":100,"width_px":160,"height_px":160,"rotation_deg":0}},"style":{{"opacity":0.4,"stroke_width_px":1,"color_rgba":[{},{},{},255],"accent_rgba":[223,136,86,255]}},"kind":{{"type":"logo_construction","divisions":12,"show_construction_circles":true,"show_golden_circle":false}}}}"#, c[0], c[1], c[2]);
    let paper = |layers: &[String]| {
        let svg = prokhat_grid_svg(format!(r#"{{"layers":[{}]}}"#, layers.join(",")), 320, 200, true).unwrap();
        svg.split("fill=\"").nth(1).unwrap()[..7].to_owned()
    };
    // The studio's four swatches.
    let (ivory, ink, copper, blue) = ([246, 235, 214], [17, 19, 24], [223, 136, 86], [95, 168, 255]);
    for c in [ivory, copper, blue] {
        assert_eq!(paper(&[layer("a", true, c)]), "#191D35");
    }
    assert_eq!(paper(&[layer("a", true, ink)]), "#F6EBD6");
    // A hidden layer has no say; both kinds together are read on neither.
    assert_eq!(paper(&[layer("a", true, ivory), layer("b", false, ink)]), "#191D35");
    assert_eq!(paper(&[layer("a", true, ivory), layer("b", true, ink)]), "#6B748B");
}
