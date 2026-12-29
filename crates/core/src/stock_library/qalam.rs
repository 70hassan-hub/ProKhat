// SPDX-License-Identifier: MIT OR Apache-2.0
//! Original Arabic writing tools. The edge is fixed in canvas space. A reed
//! moving along its edge writes a hairline, across it a broad stroke.
//! Keep this list append-only: libraries store the set and brush indices.

use procraft_engine::brush::{Brush, Pixels, Rendering, SIZE_CURVE, Source, Taper};
use procraft_engine::curve::Curve;
use procraft_engine::geom::Vec2;
use procraft_engine::input::{Pointer, Sample};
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

#[derive(serde::Deserialize)]
#[serde(rename_all="camelCase")]
struct StudioPen {
    id: String, angle_deg: f32, aspect_ratio: f32, spacing_pct: f32,
    streamline: f32, azimuth: f32, pressure_size_amount: f32, pressure_gamma: f32,
    tilt_hairline_sensitivity: f32, velocity_ink_depletion: f32, flow: f32,
    wet_edge: f32, paper_grain: f32, width: f32,
    /// The main qalam's width, for the harakat nib that stands in for it.
    #[serde(default)]
    nib_of: Option<f32>,
}

use crate::CanvasSession;
const LIVE_SET: &str = "ProKhat Studio";
const LIVE: &str = "Live Qalam";
/// The live pen's stamp at the top of the size slider.
const LIVE_MOST: f32 = 320.;

/// A brush's own settings are read back from a file as 0 to 1, so the main pen's width is kept as a
/// share of this many pixels.
const NIB_OF_MOST: f32 = 4096.;

/// Where the library has the studio's own pen: the one in hand, where its set was copied. A copy of
/// the brush alone is the user's.
fn live_slot(st: &crate::State) -> Option<(usize, usize)> {
    let live = |s: usize, i: usize| st.library.get(s).is_some_and(|set| {
        set.name == LIVE_SET && set.plugin.is_none()
            && set.brushes.get(i).is_some_and(|b| b.name == LIVE && b.extra.contains_key("prokhat_live"))
    });
    let in_hand = st.brush_ref(crate::ToolKind::Paint);
    if live(in_hand.0, in_hand.1) { return Some(in_hand); }
    st.library.iter().enumerate()
        .find_map(|(s,set)| (0..set.brushes.len()).find(|&i| live(s,i)).map(|i|(s,i)))
}

/// The brush a studio pen makes, and the width it writes.
fn live_pen(json: &str) -> Option<(Brush, f32)> {
    if json.len() > 4096 { return None; }
    let p = serde_json::from_str::<StudioPen>(json).ok()?;
    let cut = match p.id.as_str() {
        "qalam_dry_bamboo" => Cut::Dry,
        "qalam_thuluth" | "qalam_jali_thuluth" => Cut::Monumental,
        "qalam_kufic_square" => Cut::Square,
        "qalam_ruqah" | "qalam_tashkeel" => Cut::Swift,
        "qalam_diwani" | "qalam_maghribi" => Cut::Flexible,
        "qalam_nastaliq" => Cut::Fine,
        _ => Cut::Reed,
    };
    let width = p.width.clamp(1., LIVE_MOST * FILL);
    let pen = Pen {name: LIVE, cut, angle:p.angle_deg.clamp(-180.,180.),
        thickness:p.aspect_ratio.clamp(0.035,1.), width,
        pressure:p.pressure_size_amount.clamp(0.,1.), smooth:p.streamline.clamp(0.,1.), tail:0.};
    let mut b = make(pen, cut.source());
    b.max_size = LIVE_MOST;
    b.spacing = (p.spacing_pct / 100.).clamp(0.005,0.12);
    b.flow = p.flow.clamp(0.01,1.);
    b.shape.follow_azimuth = p.azimuth > 0.;
    b.extra.insert("prokhat_turn".into(), p.azimuth.clamp(0.,1.));
    b.extra.insert("prokhat_live".into(),1.);
    if let Some(main) = p.nib_of.filter(|w| w.is_finite() && *w > 0.) {
        b.extra.insert("prokhat_nib_of".into(),(main / NIB_OF_MOST).min(1.));
    }
    b.set_setting("speed_opacity", p.velocity_ink_depletion.clamp(0.,1.));
    b.set_setting("tilt_roundness", p.tilt_hairline_sensitivity.clamp(0.,1.));
    b.set_setting("pressure_bleed", p.wet_edge.clamp(0.,1.));
    if p.paper_grain > 0. {
        b.grain.image = Some(grain::FIBRE);
        b.grain.scale = 86.;
    }
    b.grain.depth = p.paper_grain.clamp(0.,1.);
    let gamma = p.pressure_gamma.clamp(0.2,4.);
    b.size_curve = Curve::new(&(0..=8).map(|i| {
        let x=i as f32/8.; Vec2::new(x,x.powf(gamma))
    }).collect::<Vec<_>>());
    let value = slider(&b,width);
    b.sliders = [Some([value,1.]);3];
    Some((b, width))
}

/// A stroke written in the studio's test pad, in the pad's pixels.
#[derive(Clone, Debug, uniffi::Record)]
pub struct PadStroke {
    /// By a pen, whose pressure and lean count; else a finger.
    pub pen: bool,
    pub samples: Vec<crate::PenSample>,
}

/// The stroke an empty pad shows, across `from` to `to`: pressed lightly, then hard, then lightly
/// while the pen leans over and turns, quick in its middle, by a hand that shakes a little. So each
/// of the pen's settings shows.
fn pad_sample(from: Vec2, to: Vec2, swing: f32) -> Vec<Sample> {
    use std::f32::consts::{FRAC_PI_2, PI, TAU};
    const STEPS: u8 = 72;
    (0..=STEPS).map(|i| {
        let at = f32::from(i) / f32::from(STEPS);
        // slow at both ends
        let t = at - 0.8 * (TAU * at).sin() / TAU;
        let lean = ((t - 0.55) / 0.45).clamp(0., 1.);
        Sample {
            pos: Vec2::new(from.x + (to.x - from.x) * t,
                from.y + (to.y - from.y) * t - swing * ((t * TAU).sin() + 0.09 * (f32::from(i) * 1.9).sin())),
            pressure: 0.12 + 0.88 * (PI * t).sin().max(0.),
            tilt: lean * 1.05,
            azimuth: FRAC_PI_2 - 0.9 * lean,
            roll: 0.,
            time_ms: f64::from(i) * 3.,
        }
    }).collect()
}

/// A hairline about `middle`, `reach` each way along the edge of a nib held at `degrees`, the pen
/// leaning: what its thinness and its tilt set.
fn pad_hairline(middle: Vec2, reach: f32, degrees: f32) -> Vec<Sample> {
    let (sin, cos) = degrees.to_radians().sin_cos();
    let along = Vec2::new(cos * reach, sin * reach);
    (0..=16u8).map(|i| {
        let t = f32::from(i) / 8. - 1.;
        Sample {
            tilt: 1.05, azimuth: std::f32::consts::FRAC_PI_2,
            ..Sample::at(middle + along * t, 0.8, f64::from(i) * 8.)
        }
    }).collect()
}

#[uniffi::export]
impl CanvasSession {
    /// Work on a dedicated slot. Never edit the selected library brush or a stock pen.
    pub fn prokhat_apply_pen(&self, json: String) -> bool {
        let Some((b, width)) = live_pen(&json) else { return false };
        let value = slider(&b, width);
        self.set_tool(crate::ToolKind::Paint);
        let existing = live_slot(&self.shared.lock()).map(|(s,i)|(s as u32,i as u32));
        let (s,i) = existing.unwrap_or_else(|| {
            let s = self.new_brush_set();
            self.rename_brush_set(s,LIVE_SET.into());
            (s,self.new_brush(s).unwrap_or(0))
        });
        {
            let mut st = self.shared.lock();
            let Some(slot) = st.library.get_mut(s as usize).and_then(|l|l.brushes.get_mut(i as usize)) else {return false};
            *slot=b;
        }
        if !self.select_brush(s,i) {return false;}
        self.set_brush_size(value);
        self.set_brush_opacity(1.);
        true
    }

    /// The studio's test pad, `width` x `height`, drawn by the pen `json` gives as the canvas would
    /// draw it (white on transparent, `width` in it being the pad's pixels): its head, `head`
    /// across, in the left `aside` pixels, and beside it `strokes`, or a sample of the pen if there
    /// are none. Only the newest ask is drawn: one overtaken as it waits its turn gives none.
    pub fn prokhat_pad(
        &self, json: String, strokes: Vec<PadStroke>, width: u32, height: u32, aside: f32, head: f32,
    ) -> Option<crate::layers::ThumbnailImage> {
        use std::sync::atomic::Ordering::SeqCst;
        let (brush, nib) = live_pen(&json)?;
        let degrees = serde_json::from_str::<StudioPen>(&json).ok()?.angle_deg.clamp(-180., 180.);
        let (w, h) = (width.clamp(16, 2048), height.clamp(16, 1024));
        let ask = self.shared.studio_previews.fetch_add(1, SeqCst).wrapping_add(1);
        let _turn = crate::brushes::STUDIO_PREVIEW_TURN.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        if self.shared.studio_previews.load(SeqCst) != ask { return None; }
        // the pad as big as fits in the middle of the canvas the samples are drawn on
        let (cw, ch) = procraft_engine::preview::CANVAS;
        let k = (cw / w as f32).min(ch / h as f32);
        let corner = Vec2::new((cw - w as f32 * k) / 2., (ch - h as f32 * k) / 2.);
        let at = |x: f32, y: f32| Vec2::new(corner.x + x * k, corner.y + y * k);
        let (wide, tall, aside) = (w as f32, h as f32, aside.clamp(0., w as f32));
        let laid: Vec<(Pointer, Vec<Sample>)> = if strokes.is_empty() {
            let room = wide - aside;
            let line = [0.1, 0.9].map(|x| at(aside + room * x, tall * 0.56));
            // (under the wave's crest: the pad's buttons are above its trough)
            let hairline = pad_hairline(at(aside + room * 0.3, tall * 0.8), tall * 0.13 * k, degrees);
            vec![(Pointer::Stylus, pad_sample(line[0], line[1], tall * 0.13 * k)), (Pointer::Stylus, hairline)]
        } else {
            strokes.iter().filter(|s| !s.samples.is_empty()).map(|s| {
                let samples = s.samples.iter().map(|p| p.sane()).map(|p| Sample {
                    pos: at(p.x, p.y), pressure: p.pressure, tilt: p.tilt, azimuth: p.orientation, roll: p.roll,
                    time_ms: p.time_ms,
                }).filter(|p| p.pos.is_finite() && p.time_ms.is_finite()).collect();
                (if s.pen { Pointer::Stylus } else { Pointer::Finger }, samples)
            }).collect()
        };
        let head = (at(aside / 2., tall * 0.46), head.clamp(1., tall) / FILL * k);
        let rgba = self.pad_strokes(&brush, (nib / FILL * k).max(0.5), head, &laid, (!strokes.is_empty()).then_some(1. / k))?;
        // that part of the canvas, at the pad's size
        let (cw, ch) = (cw as usize, ch as usize);
        let (x0, y0) = (corner.x.round() as usize, corner.y.round() as usize);
        let (pw, ph) = ((cw - 2 * x0).max(1), (ch - 2 * y0).max(1));
        let part: Vec<u8> = (y0..y0 + ph).flat_map(|y| rgba[(y * cw + x0) * 4..(y * cw + x0 + pw) * 4].iter().copied()).collect();
        let rgba = procraft_engine::preview::fit_image(&part, (pw as u32, ph as u32), w, h);
        Some(crate::layers::ThumbnailImage { width: w, height: h, rgba })
    }

    /// The width the paint tool's brush draws, whichever tool is in hand.
    pub fn prokhat_width(&self) -> f32 {
        let st = self.shared.lock();
        let paint = crate::ToolKind::Paint;
        st.brush(paint).diameter(st.sliders(paint).size) * FILL
    }

    /// The width of the main qalam the paint tool's brush stands in for, none if it is no harakat nib.
    /// The brush itself says so, wherever its set is moved, renamed or copied to.
    pub fn prokhat_nib_of(&self) -> Option<f32> {
        self.shared.lock().brush(crate::ToolKind::Paint).extra.get("prokhat_nib_of").map(|w| w * NIB_OF_MOST)
    }

    /// The library's brush the paint tool holds, none while it holds the studio's own pen.
    pub fn prokhat_library_brush(&self) -> Option<crate::brushes::BrushInfo> {
        let st = self.shared.lock();
        let (set, index) = st.brush_ref(crate::ToolKind::Paint);
        if live_slot(&st) == Some((set, index)) { return None; }
        let name = st.brush_display_name((set, index))
            .unwrap_or_else(|| crate::i18n::stock_brush_name(&st.brush(crate::ToolKind::Paint).name, false));
        Some(crate::brushes::BrushInfo { set: set as u32, index: index as u32, name })
    }
}

#[test]
fn prokhat_slot_reuse() {
    let s=CanvasSession::new(128,128);
    let n=s.brush_library().len();
    let payload=r#"{"id":"qalam_thuluth","width":42,"angleDeg":65,"aspectRatio":0.09,"spacingPct":1.4,"streamline":0.42,"azimuth":0,"pressureSizeAmount":0.16,"pressureGamma":0.95,"tiltHairlineSensitivity":0.35,"velocityInkDepletion":0.06,"flow":0.96,"wetEdge":0.14,"paperGrain":0.08}"#;
    assert!(!s.prokhat_apply_pen("{}".into()));
    for _ in 0..2 { assert!(s.prokhat_apply_pen(payload.into())); }
    assert_eq!(s.brush_library().len(),n+1);
    assert_eq!(s.current_brush().name,LIVE);
    let saved=s.saved_brush_library();
    let next=CanvasSession::new(128,128);
    assert!(next.load_brush_library(saved));
    assert!(next.prokhat_apply_pen(payload.into()));
    assert_eq!(next.brush_library().len(),n+1);
}

#[test]
fn the_width_is_the_pen_s_whatever_tool_is_in_hand() {
    let s = CanvasSession::new(128, 128);
    let pen = |width: f32| format!(r#"{{"id":"qalam_thuluth","width":{width},"angleDeg":65,"aspectRatio":0.09,"spacingPct":1.4,"streamline":0.42,"azimuth":0,"pressureSizeAmount":0.16,"pressureGamma":0.95,"tiltHairlineSensitivity":0.35,"velocityInkDepletion":0.06,"flow":0.96,"wetEdge":0.14,"paperGrain":0.08}}"#);
    assert_eq!(s.prokhat_library_brush(), Some(s.current_brush()));
    for width in [42., 300.] {
        assert!(s.prokhat_apply_pen(pen(width)));
        for tool in [crate::ToolKind::Erase, crate::ToolKind::Smudge, crate::ToolKind::Paint] {
            s.set_tool(tool);
            if tool != crate::ToolKind::Paint { s.set_brush_size(0.9); }
            assert!((s.prokhat_width() - width).abs() < 0.5, "{tool:?}: {}", s.prokhat_width());
            assert_eq!(s.prokhat_library_brush(), None);
        }
    }
    // The widest the slider gives comes back as wide.
    s.set_brush_size(1.);
    let most = s.prokhat_width();
    assert!(s.prokhat_apply_pen(pen(most)));
    assert!((s.prokhat_width() - most).abs() < 0.5, "{most} came back {}", s.prokhat_width());
    // A copy kept of the pen is a brush of the user's.
    let live = s.current_brush();
    let copy = s.duplicate_brush(live.set, live.index).unwrap();
    assert_eq!(s.prokhat_library_brush(), None);
    assert!(s.select_brush(live.set, copy));
    assert_eq!(s.prokhat_library_brush(), Some(s.current_brush()));
    assert!(s.select_brush(1, 0));
    let chosen = s.current_brush();
    s.set_tool(crate::ToolKind::Erase);
    assert_eq!(s.prokhat_library_brush(), Some(chosen));
}

#[test]
fn a_harakat_nib_says_what_it_stands_in_for_wherever_its_set_goes() {
    let s = CanvasSession::new(128, 128);
    let pen = |width: f32, nib: &str| format!(r#"{{"id":"qalam_thuluth","width":{width},"angleDeg":65,"aspectRatio":0.09,"spacingPct":1.2,"streamline":0.42,"azimuth":0,"pressureSizeAmount":0.16,"pressureGamma":0.95,"tiltHairlineSensitivity":0.35,"velocityInkDepletion":0,"flow":0.96,"wetEdge":0.14,"paperGrain":0.08{nib}}}"#);
    let of = |s: &CanvasSession| s.prokhat_nib_of().map(|w| (w * 100.).round() / 100.);
    assert_eq!(s.prokhat_nib_of(), None);
    assert!(s.prokhat_apply_pen(pen(42.3, "")));
    assert_eq!(s.prokhat_nib_of(), None);
    let nib = || pen(16.1, r#","nibOf":42.3"#);
    assert!(s.prokhat_apply_pen(nib()));
    assert_eq!(of(&s), Some(42.3));
    // The set copied: the one in hand is still the studio's, and the next pen goes there.
    let sets = s.brush_library().len();
    s.duplicate_brush_set(s.current_brush().set).unwrap();
    assert_eq!((of(&s), s.prokhat_library_brush()), (Some(42.3), None));
    let held = s.current_brush();
    assert!(s.prokhat_apply_pen(pen(42.3, "")));
    assert_eq!((s.prokhat_nib_of(), s.current_brush()), (None, held));
    assert_eq!(s.brush_library().len(), sets + 1);
    // Renamed with the nib in hand, and saved and read again.
    assert!(s.prokhat_apply_pen(nib()));
    let at = s.current_brush();
    assert!(s.rename_brush_set(at.set, "Mine".into()));
    assert_eq!(of(&s), Some(42.3));
    let next = CanvasSession::new(128, 128);
    assert!(next.load_brush_library(s.saved_brush_library()));
    assert!(next.select_brush(at.set, at.index));
    assert_eq!(of(&next), Some(42.3));
}

/// The studio's preview and test pad draw the cut by hand, so what the canvas lays is pinned here:
/// 40 degrees reaches down to the right, clockwise from the horizontal.
#[test]
fn a_studio_pen_s_angle_turns_its_cut_clockwise() {
    let Some(s) = crate::tests::session(128, 128) else { return };
    let payload = r#"{"id":"qalam_naskh","width":60,"angleDeg":40,"aspectRatio":0.12,"spacingPct":1.4,"streamline":0,"azimuth":0,"pressureSizeAmount":0,"pressureGamma":1,"tiltHairlineSensitivity":0,"velocityInkDepletion":0,"flow":1,"wetEdge":0,"paperGrain":0}"#;
    assert!(s.prokhat_apply_pen(payload.into()));
    s.stroke_begin(crate::PointerKind::Stylus, vec![crate::tests::sample(64., 64., 0.)]);
    s.stroke_end(vec![crate::tests::sample(64., 64., 8.)]);
    crate::tests::pixel(&s, 0, 0);
    let mut held = s.shared.lock();
    let st = &mut *held;
    let px = st.canvas.as_mut().unwrap().read_composite(st.gpu.as_ref().unwrap()).unwrap();
    let marks: Vec<(f32, f32)> = px.chunks(4).enumerate().filter(|(_, c)| c[0] < 128)
        .map(|(i, _)| ((i % 128) as f32, (i / 128) as f32)).collect();
    assert!(marks.len() > 50, "{} pixels", marks.len());
    let n = marks.len() as f32;
    let (cx, cy) = marks.iter().fold((0., 0.), |a, m| (a.0 + m.0 / n, a.1 + m.1 / n));
    let (mut xx, mut yy, mut xy) = (0., 0., 0.);
    for (x, y) in marks {
        let (x, y) = (x - cx, y - cy);
        (xx, yy, xy) = (xx + x * x, yy + y * y, xy + x * y);
    }
    let turned = (0.5 * (2. * xy).atan2(xx - yy)).to_degrees();
    assert!((turned - 40.).abs() < 3., "{turned}");
}

/// The studio's test pad follows every one of the pen's settings, its head and its sample both held
/// where they are.
#[test]
fn every_setting_shows_in_the_test_pad() {
    let Some(s) = crate::tests::session(128, 128) else { return };
    let base = [("width", 24.), ("angleDeg", 60.), ("aspectRatio", 0.14), ("spacingPct", 1.4), ("streamline", 0.3),
        ("azimuth", 0.), ("pressureSizeAmount", 0.2), ("pressureGamma", 1.), ("tiltHairlineSensitivity", 0.2),
        ("velocityInkDepletion", 0.05), ("flow", 0.95), ("wetEdge", 0.05), ("paperGrain", 0.05)];
    let json = |key: &str, value: f64| {
        let mut pen = serde_json::json!({"id": "qalam_naskh"});
        for (k, v) in base { pen[k] = serde_json::json!(if k == key { value } else { v }); }
        pen.to_string()
    };
    let (w, h, aside) = (600u32, 300u32, 180.);
    let pad = |json: String, strokes: Vec<PadStroke>, head: f32| s.prokhat_pad(json, strokes, w, h, aside, head).unwrap().rgba;
    // how much of the ink (each pixel's, 0 to 1) between columns `a` and `b` is another
    let ink = |p: &[u8], a: u32, b: u32| (0..h).flat_map(|y| (a..b).map(move |x| ((y * w + x) * 4 + 3) as usize))
        .map(|i| f32::from(p[i]) / 255.).collect::<Vec<_>>();
    let apart = |p: &[u8], q: &[u8], a, b| {
        let (p, q) = (ink(p, a, b), ink(q, a, b));
        p.iter().zip(&q).map(|(p, q)| (p - q).abs()).sum::<f32>() / p.iter().sum::<f32>().max(1.)
    };
    let was = pad(json("", 0.), vec![], 110.);
    if let Ok(dir) = std::env::var("PROKHAT_PAD_OUT") {
        std::fs::write(format!("{dir}/base.png"), crate::project::rgba_png(w, h, &was)).unwrap();
    }
    assert!(ink(&was, 0, 170).iter().sum::<f32>() > 500. && ink(&was, 200, w).iter().sum::<f32>() > 500.);
    let mut shown = vec![];
    for (key, value) in [("width", 60.), ("angleDeg", 20.), ("aspectRatio", 0.4), ("spacingPct", 8.), ("streamline", 0.),
        ("azimuth", 1.), ("pressureSizeAmount", 0.75), ("tiltHairlineSensitivity", 1.),
        ("velocityInkDepletion", 0.75), ("flow", 0.4), ("wetEdge", 0.6), ("paperGrain", 0.75)] {
        let now = pad(json(key, value), vec![], 110.);
        if let Ok(dir) = std::env::var("PROKHAT_PAD_OUT") {
            std::fs::write(format!("{dir}/{key}.png"), crate::project::rgba_png(w, h, &now)).unwrap();
        }
        // (the marks of a reed overlap at any spacing it can have, so that shows least; a lean only thins the hairline)
        shown.push((key, apart(&was, &now, 190, w), if matches!(key, "spacingPct" | "tiltHairlineSensitivity") { 0.005 } else { 0.02 }));
    }
    println!("{shown:?}");
    assert!(shown.iter().all(|(_, moved, least)| moved > least), "{shown:?}");
    // the head turns and thickens with the pen, and stays once something is written
    assert!(apart(&was, &pad(json("angleDeg", 20.), vec![], 110.), 0, 170) > 0.3);
    let at = |x: f32, y: f32, ms: f64| crate::PenSample { x, y, pressure: 0.6, tilt: 0., orientation: 1.57, time_ms: ms, roll: 0. };
    let mine = PadStroke { pen: true, samples: (0..20u8).map(|i| at(250. + f32::from(i) * 10., 80., f64::from(i) * 8.)).collect() };
    let written = pad(json("", 0.), vec![mine.clone()], 110.);
    assert!(apart(&was, &written, 0, 170) < 0.01, "the head stays");
    let low: f32 = (150..h).flat_map(|y| (200..w).map(move |x| ((y * w + x) * 4 + 3) as usize)).map(|i| f32::from(written[i])).sum();
    assert_eq!(low, 0., "the sample gives way to what is written");
    assert!(ink(&written, 240, 460).iter().sum::<f32>() > 300.);
    // a stroke with nothing in it, or a pen that can't be read, breaks nothing
    pad(json("", 0.), vec![PadStroke { pen: false, samples: vec![] }, mine], 110.);
    assert!(s.prokhat_pad("{}".into(), vec![], w, h, aside, 110.).is_none());
}
