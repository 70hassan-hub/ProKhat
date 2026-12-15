// SPDX-License-Identifier: MIT OR Apache-2.0
//! Original Arabic writing tools. The edge is fixed in canvas space. A reed
//! moving along its edge writes a hairline, across it a broad stroke.
//! Keep this list append-only: libraries store the set and brush indices.

use procraft_engine::brush::{Brush, Pixels, Rendering, SIZE_CURVE, Source, Taper};
use procraft_engine::curve::Curve;
use procraft_engine::geom::Vec2;
use procraft_engine::library::BrushSet;
use procraft_engine::textures::grain;
use procraft_engine::variant::fnv;

pub(crate) const NAME: &str = "Arabic Calligraphy";

// The edge spans 15/16 of its square. Leave a clear rim for texture filtering.
const FILL: f32 = 0.9375;

#[derive(Clone, Copy, PartialEq, Eq)]
enum Cut {
    Reed,
    Fine,
    Monumental,
    Swift,
    Flexible,
    Square,
    Dry,
}

impl Cut {
    fn source(self) -> Source {
        // Reuse each cut across widths. Unlike measured stock stand-ins, these
        // are our own analytic masks, so they have no external image key.
        let key = match self {
            Self::Reed => "reed",
            Self::Fine => "fine",
            Self::Monumental => "monumental",
            Self::Swift => "swift",
            Self::Flexible => "flexible",
            Self::Square => "square",
            Self::Dry => "dry",
        };
        let id = fnv(&format!("procraft/qalam/v1/{key}"));
        Source::drawn_later(id, Pixels::later_at(512, move |side| Some(self.mask(side))))
    }

    fn mask(self, side: usize) -> Vec<u8> {
        // Signed distance to a cut with two differently eased shoulders.
        // In the brush, roundness compresses Y alone. Do not bake in the
        // writing angle, so it remains editable with Brush Studio's dial.
        let (left, right, bevel): (f32, f32, f32) = match self {
            Self::Reed => (0.10, 0.18, 0.035),
            Self::Fine => (0.14, 0.20, 0.018),
            Self::Monumental => (0.045, 0.085, 0.012),
            Self::Swift => (0.30, 0.17, 0.05),
            Self::Flexible => (0.48, 0.30, 0.06),
            Self::Square => (0.0, 0.0, 0.0),
            Self::Dry => (0.12, 0.21, 0.045),
        };
        let scale = side as f32 / 2.0;
        let mut mask = Vec::with_capacity(side * side);
        for y in 0..side {
            let v = (y as f32 + 0.5) / scale - 1.0;
            for x in 0..side {
                let u = (x as f32 + 0.5) / scale - 1.0;
                let r = if u < 0.0 { left } else { right };
                let dx = (u - v * bevel).abs() - (FILL - bevel) + r;
                let dy = v.abs() - FILL + r;
                let distance = dx.max(0.0).hypot(dy.max(0.0)) + dx.max(dy).min(0.0) - r;
                let mut coverage = (0.5 - scale * distance).clamp(0.0, 1.0);
                if self == Self::Dry {
                    // Narrow, off-centre channels leave fibre tracks on broad pulls.
                    for (centre, width) in [(-0.72, 0.019), (-0.29, 0.012), (0.18, 0.024), (0.67, 0.016)] {
                        coverage *= ((u - centre).abs() / width).clamp(0.0, 1.0);
                    }
                }
                mask.push((255.0 * coverage).round() as u8);
            }
        }
        mask
    }
}

#[derive(Clone, Copy)]
struct Pen {
    name: &'static str,
    cut: Cut,
    angle: f32,
    thickness: f32,
    width: f32,
    pressure: f32,
    smooth: f32,
    tail: f32,
}

// Clockwise edge angles from the horizontal, not physical pen tilt or a
// calligrapher's cutting angles. Widths are nominal canvas pixels at full pressure.
#[rustfmt::skip]
const PENS: &[Pen] = &[
    Pen { name: "Naskh",         cut: Cut::Reed,       angle: 35., thickness: 0.135, width: 24., pressure: 0.08, smooth: 0.065, tail: 0.0 },
    Pen { name: "Fine Naskh",    cut: Cut::Fine,       angle: 32., thickness: 0.180, width: 12., pressure: 0.06, smooth: 0.040, tail: 0.0 },
    Pen { name: "Thuluth",       cut: Cut::Monumental, angle: 52., thickness: 0.105, width: 36., pressure: 0.11, smooth: 0.110, tail: 0.0 },
    Pen { name: "Jali Thuluth",  cut: Cut::Monumental, angle: 57., thickness: 0.080, width: 48., pressure: 0.04, smooth: 0.145, tail: 0.0 },
    Pen { name: "Ruqah",         cut: Cut::Swift,      angle: 44., thickness: 0.235, width: 24., pressure: 0.15, smooth: 0.018, tail: 0.0 },
    Pen { name: "Diwani",        cut: Cut::Flexible,   angle: 38., thickness: 0.155, width: 24., pressure: 0.53, smooth: 0.115, tail: 0.68 },
    Pen { name: "Jali Diwani",   cut: Cut::Reed,       angle: 46., thickness: 0.195, width: 36., pressure: 0.24, smooth: 0.130, tail: 0.32 },
    Pen { name: "Nastaliq",      cut: Cut::Fine,       angle: 28., thickness: 0.100, width: 36., pressure: 0.36, smooth: 0.085, tail: 0.52 },
    Pen { name: "Square Kufi",   cut: Cut::Square,     angle:  0., thickness: 1.000, width: 24., pressure: 0.00, smooth: 0.000, tail: 0.0 },
    Pen { name: "Tashkil",       cut: Cut::Swift,      angle: 40., thickness: 0.280, width:  8., pressure: 0.42, smooth: 0.025, tail: 0.45 },
    Pen { name: "Nuqta",         cut: Cut::Square,     angle: 45., thickness: 1.000, width: 24., pressure: 0.00, smooth: 0.000, tail: 0.0 },
    Pen { name: "Dry Qalam",     cut: Cut::Dry,        angle: 40., thickness: 0.160, width: 36., pressure: 0.18, smooth: 0.045, tail: 0.0 },
];

fn slider(brush: &Brush, width: f32) -> f32 {
    let t = (width / FILL - brush.min_size) / (brush.biggest() - brush.min_size);
    t.clamp(0.0, 1.0).powf(1.0 / SIZE_CURVE)
}

fn make(pen: Pen, source: Source) -> Brush {
    let mut b = Brush::round_pen();
    let dot = pen.cut == Cut::Square && pen.angle != 0.0;
    let marks = pen.width < 10.0;
    b.name = pen.name.to_owned();
    b.shape.source = Some(source);
    b.shape.rotation = pen.angle.to_radians();
    b.shape.roundness = pen.thickness;
    b.spacing = if dot { 1.72 } else { (pen.thickness * 0.22).min(0.045) };
    b.hardness = 1.0;
    b.min_size = 1.0;
    b.max_size = if marks { 64.0 } else { 256.0 };
    b.streamline = pen.smooth;
    b.pressure_smoothing = if pen.pressure > 0.0 { 0.035 } else { 0.0 };
    b.pressure_size = pen.pressure;
    b.pressure_opacity = 0.0;
    b.size_curve = Curve::new(&[
        Vec2::new(0.0, 0.0),
        Vec2::new(0.22, 0.32),
        Vec2::new(0.62, 0.83),
        Vec2::new(1.0, 1.0),
    ]);
    b.pen_taper = if pen.tail == 0.0 {
        Taper::NONE
    } else {
        Taper { start: 0.03, end: 0.16, size: pen.tail, opacity: 0.0 }
    };
    b.touch_taper = b.pen_taper.clone();
    b.rendering = Rendering::Strongest;
    if pen.cut == Cut::Dry {
        b.grain.image = Some(grain::FIBRE);
        b.grain.scale = 86.0;
        b.grain.depth = 0.39;
        b.pressure_opacity = 0.24;
    }
    let at = slider(&b, pen.width);
    b.sliders = [Some([at, 1.0]); 3];
    b.set_setting("preview_size", if marks { 0.32 } else if dot { 0.15 } else { 0.21 });
    // Matching notches for the reed and the dot used to measure it. Vowel
    // marks use one third of the corresponding width.
    for width in [12.0, 24.0, 36.0, 48.0] {
        let position = slider(&b, if marks { width / 3.0 } else { width });
        b.notches.add(0, true, position);
    }
    b
}

pub(super) fn set() -> BrushSet {
    let mut sources: Vec<(Cut, Source)> = Vec::new();
    let mut brushes = Vec::with_capacity(PENS.len());
    for &pen in PENS {
        let tip = match sources.iter().find(|(cut, _)| *cut == pen.cut) {
            Some((_, source)) => source.clone(),
            None => {
                let source = pen.cut.source();
                sources.push((pen.cut, source.clone()));
                source
            }
        };
        brushes.push(make(pen, tip));
    }
    BrushSet { name: NAME, brushes }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::CanvasSession;
    use procraft_engine::input::{Pointer, Sample};
    use procraft_engine::stroke::StrokeBuilder;

    #[test]
    fn matched_widths_and_no_tip_allocations_until_first_use() {
        let tools = set();
        assert_eq!(tools.brushes.len(), 12);
        for (pen, b) in PENS.iter().zip(&tools.brushes) {
            let tip = b.shape.source.as_ref().unwrap();
            assert!(!tip.pixels.is_drawn());
            let positions = b.notches.list(0, true);
            assert_eq!(positions.len(), 4, "{}", b.name);
            let start = b.sliders[0].unwrap()[0];
            assert!(positions.contains(&start));
            assert!((b.diameter(start) * FILL - pen.width).abs() < 0.01);
            let mut last = 0.0;
            for p in 0..=100 {
                let (width, opacity) = b.pressure_factors(p as f32 / 100.0);
                assert!(width + 0.0001 >= last && width > 0.4);
                if pen.cut != Cut::Dry {
                    assert_eq!(opacity, 1.0);
                }
                last = width;
            }
        }
    }

    #[test]
    fn cut_masks_are_clear_at_the_rim_and_geometry_survives_a_turn() {
        for brush in set().brushes {
            let pixels = &brush.shape.source.as_ref().unwrap().pixels;
            let w = procraft_engine::textures::TEXTURE_SIZE;
            assert_eq!(pixels.len(), w * w);
            assert!(pixels[(w / 2) * w + w / 2] > 240);
            assert!(pixels.chunks_exact(w).all(|row| row[0] == 0 && row[w - 1] == 0));
            assert!(pixels[..w].iter().chain(&pixels[w * (w - 1)..]).all(|&p| p == 0));
            let mut stroke = StrokeBuilder::new(brush.clone(), 32.0, Pointer::Stylus);
            let path: Vec<_> = (0..=100)
                .map(|i| {
                    let t = i as f32 / 100.0;
                    let pos = Vec2::new(360.0 - 300.0 * t, 160.0 - 90.0 * (t * 6.0).sin());
                    let mut sample = Sample::at(pos, 0.2 + 0.8 * t, 4.0 * f64::from(i));
                    sample.azimuth = t * 3.0;
                    sample.tilt = t * 0.7;
                    sample
                })
                .collect();
            stroke.add_quietly(&path);
            let placed = stroke.finish();
            assert!(placed.len() > 3, "{}", brush.name);
            for stamp in placed {
                assert!((stamp.angle - brush.shape.rotation).sin().abs() < 0.0001, "{}", brush.name);
                assert!(stamp.radius.is_finite() && stamp.radius >= 0.0);
            }
        }
    }

    #[test]
    fn square_kufi_and_nuqta_do_not_change_with_pressure() {
        let tools = set();
        for pen in tools.brushes.iter().filter(|b| b.shape.roundness == 1.0) {
            assert_eq!(pen.pressure_factors(0.01), pen.pressure_factors(1.0));
            let mut stroke = StrokeBuilder::new(pen.clone(), 32.0, Pointer::Stylus);
            stroke.add_quietly(&[Sample::at(Vec2::new(50., 40.), 0.4, 0.0)]);
            let stamps = stroke.finish();
            assert_eq!(stamps.len(), 1);
            assert!(stamps[0].alpha > 0.99);
            assert!((stamps[0].radius - 16.).abs() < 0.01);
        }
    }

    #[test]
    fn new_upgrade_delete_and_restore_keep_user_sets() {
        let doc = CanvasSession::new(160, 160);
        let find = || doc.shared.lock().library.iter().position(|l| l.name == NAME);
        let index = find().unwrap();
        assert_eq!(index, 2);
        let mut seen = doc.shipped_brush_counts();
        assert_eq!(seen.pop(), Some(PENS.len() as u32));
        assert!(doc.delete_brush_set(index as u32));
        assert!(doc.rename_brush_set(0, "Personal pens".into()));
        let counts = doc.add_shipped_brushes(seen.clone());
        doc.add_shipped_brushes(seen);
        let i = find().unwrap();
        {
            let st = doc.shared.lock();
            assert_eq!(st.library[0].name, "Personal pens");
            assert_eq!(st.library.iter().filter(|l| l.name == NAME).count(), 1);
            assert_eq!(st.library[i].brushes.len(), PENS.len());
        }
        assert!(doc.delete_brush_set(i as u32));
        doc.add_shipped_brushes(counts);
        assert!(find().is_none());
        doc.restore_shipped_brushes();
        assert!(find().is_some());
    }

    // CI exports a second, optional pack for users of an earlier APK. A new
    // install always gets its brushes directly from the Rust library.
    #[test]
    fn export_and_reopen_qalam() {
        let doc = CanvasSession::new(512, 256);
        let output = std::env::var_os("QALAM_OUTPUT");
        if output.is_some() {
            assert!(doc.prepare_offscreen(), "offscreen preview renderer");
        }
        let at = doc.shared.lock().library.iter().position(|l| l.name == NAME).unwrap() as u32;
        let file = doc.brush_set_as_file(at).unwrap();
        let (name, brushes) = procraft_engine::brushfile::read_set(&file).unwrap();
        assert_eq!(name, NAME);
        assert_eq!(brushes.len(), PENS.len());
        for (f, pen) in brushes.iter().zip(PENS) {
            assert_eq!(f.name, pen.name);
            let back = crate::brush_files::brush_from(f);
            assert!((back.shape.rotation - pen.angle.to_radians()).abs() < 0.001);
            assert!((back.shape.roundness - pen.thickness).abs() < 0.001);
            assert!(back.shape.source.is_some());
            if output.is_some() {
                assert!(f.thumbnail.as_ref().is_some_and(|v| v.len() > 100));
            }
        }
        let other = CanvasSession::new(128, 128);
        let imported = other.import_brushes(file.clone()).unwrap() as usize;
        assert_eq!(other.shared.lock().library[imported].brushes.len(), PENS.len());
        if let Some(path) = output {
            std::fs::write(path, file).unwrap();
        }
    }
}
