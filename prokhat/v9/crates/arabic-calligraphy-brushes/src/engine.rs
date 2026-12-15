use std::f32::consts::PI;

use crate::model::{AngleMode, CalligraphyBrush, NibProfile};

/// Raw M-Pencil input sample passed at 144 Hz into the Qalam stamp evaluator.
#[derive(Debug, Clone, Copy)]
pub struct StylusDynamicsInput {
    /// Active brush size selected on the ProKhat sidebar (in canvas pixels).
    pub brush_size_px: f32,
    /// Normalized stylus pressure (0.0..=1.0).
    pub pressure: f32,
    /// Stylus tilt from vertical in radians (0.0 = upright, ~1.2 = steep tilt).
    pub tilt_rad: f32,
    /// Stylus azimuth / orientation in radians.
    pub azimuth_rad: f32,
    /// Instantaneous tip speed in canvas pixels per second.
    pub velocity_px_per_sec: f32,
    /// Normalized stroke distance from start/end for smooth entry/exit taper (0.0..=1.0).
    pub stroke_progress: f32,
}

/// Real-time evaluated GPU stamp parameters for one brush dab.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct QalamStampParams {
    pub width_px: f32,
    pub height_px: f32,
    pub angle_rad: f32,
    pub opacity: f32,
    pub spacing_px: f32,
    pub edge_softness: f32,
    pub grain_strength: f32,
    pub wet_edge: f32,
    pub split_nib_factor: f32,
}

/// Computes exact calligraphic nib geometry & ink flow per 144 Hz M-Pencil sample.
pub fn evaluate_qalam_stamp(
    brush: &CalligraphyBrush,
    input: StylusDynamicsInput,
) -> QalamStampParams {
    let base_size = input
        .brush_size_px
        .clamp(brush.size_min_px, brush.size_max_px);
    let p_shaped = input
        .pressure
        .clamp(0.0, 1.0)
        .powf(brush.dynamics.pressure_gamma.clamp(0.3, 3.0));

    // Pressure modulates nib width subtly for rigid reeds, more expressively for Diwani/Nastaliq
    let size_mult = 1.0 - brush.dynamics.pressure_size_amount * (1.0 - p_shaped);

    // High tilt (> 35 deg) lifts the nib onto its corner (wahshi/insi), narrowing stroke width for hairlines
    let tilt_norm = ((input.tilt_rad - 0.60) / 0.70).clamp(0.0, 1.0);
    let corner_narrowing = 1.0 - (brush.dynamics.tilt_hairline_sensitivity * 0.55 * tilt_norm);

    let width_px = (base_size * size_mult * corner_narrowing).max(1.0);
    let height_px = (width_px * brush.nib.aspect_ratio).max(0.8);

    // Qattah angle resolution: fixed, full azimuth, or smoothly blended
    let qattah_rad = brush.nib.angle_deg.to_radians();
    let angle_rad = match brush.dynamics.angle_mode {
        AngleMode::FixedQattah => qattah_rad,
        AngleMode::AzimuthFollow => normalize_angle(input.azimuth_rad),
        AngleMode::AzimuthBlended { weight } => {
            let delta = shortest_angle_delta(qattah_rad, input.azimuth_rad);
            normalize_angle(qattah_rad + delta * weight.clamp(0.0, 1.0))
        }
    };

    // Velocity-sensitive ink depletion on fast flourishes (> 900 px/s)
    let speed_norm = ((input.velocity_px_per_sec - 900.0) / 2600.0).clamp(0.0, 1.0);
    let depletion = 1.0 - (brush.dynamics.velocity_ink_depletion * speed_norm * 0.55);

    let opacity_pressure = 1.0 - brush.dynamics.pressure_opacity_amount * (1.0 - p_shaped);
    let opacity = (brush.ink.flow * brush.ink.pigment_density * opacity_pressure * depletion)
        .clamp(0.02, 1.0);

    let spacing_px = (width_px * (brush.dynamics.spacing_pct / 100.0)).max(0.45);
    let grain_strength =
        (brush.ink.paper_grain_amount + speed_norm * brush.dynamics.velocity_ink_depletion * 0.35)
            .clamp(0.0, 1.0);
    let split_nib_factor = match brush.nib.profile {
        NibProfile::SplitBamboo => (0.25 + speed_norm * 0.55).clamp(0.0, 1.0),
        _ => 0.0,
    };

    QalamStampParams {
        width_px,
        height_px,
        angle_rad,
        opacity,
        spacing_px,
        edge_softness: brush.nib.edge_softness,
        grain_strength,
        wet_edge: brush.ink.wet_edge,
        split_nib_factor,
    }
}

/// Procedurally generates a crisp, anti-aliased white-on-black alpha mask (size x size, 1 byte/px)
/// representing the brush's exact nib cut for `wgpu` shape textures or Compose previews.
pub fn generate_nib_mask_alpha8(brush: &CalligraphyBrush, mask_size: u32) -> Vec<u8> {
    let n = mask_size.clamp(16, 512) as usize;
    let mut out = vec![0u8; n * n];
    let half = (n as f32) * 0.5;
    let max_rx = half * 0.88;
    let max_ry = (max_rx * brush.nib.aspect_ratio).max(1.2);
    let soft = (brush.nib.edge_softness * max_rx).max(1.0);

    let angle = brush.nib.angle_deg.to_radians();
    let (sin_a, cos_a) = angle.sin_cos();

    for py in 0..n {
        for px in 0..n {
            let dx = (px as f32 + 0.5) - half;
            let dy = (py as f32 + 0.5) - half;

            // Rotate pixel into nib-local space
            let lx = dx * cos_a + dy * sin_a;
            let ly = -dx * sin_a + dy * cos_a;

            let dist = match brush.nib.profile {
                NibProfile::FlatReed => {
                    // Sharp rectangular reed with tiny chamfered corners
                    sd_rounded_box(lx, ly, max_rx, max_ry, max_ry * 0.25)
                }
                NibProfile::BeveledQalam | NibProfile::PointedTashkeel => {
                    // Slight parallelogram bevel matching a hand-cut bamboo qalam
                    let skewed_x = lx - ly * 0.22;
                    sd_rounded_box(skewed_x, ly, max_rx, max_ry, max_ry * 0.35)
                }
                NibProfile::RoundedMaghribi => {
                    // Smooth elliptical Maghribi nib
                    let ex = lx / max_rx;
                    let ey = ly / max_ry;
                    (ex.hypot(ey) - 1.0) * max_ry
                }
                NibProfile::SplitBamboo => {
                    // Flat bamboo with subtle natural micro-channels along the nib edge
                    let base = sd_rounded_box(lx, ly, max_rx, max_ry, max_ry * 0.25);
                    let ripple = ((lx / max_rx) * 19.0).sin().abs();
                    if base < 0.0 && ripple > 0.92 {
                        base + soft * 0.75
                    } else {
                        base
                    }
                }
            };

            let alpha = (0.5 - dist / soft).clamp(0.0, 1.0);
            out[py * n + px] = (alpha * 255.0).round() as u8;
        }
    }

    out
}

fn sd_rounded_box(px: f32, py: f32, bx: f32, by: f32, r: f32) -> f32 {
    let qx = px.abs() - (bx - r);
    let qy = py.abs() - (by - r);
    qx.max(0.0).hypot(qy.max(0.0)) + qx.max(qy).min(0.0) - r
}

fn normalize_angle(mut a: f32) -> f32 {
    while a > PI {
        a -= 2.0 * PI;
    }
    while a < -PI {
        a += 2.0 * PI;
    }
    a
}

fn shortest_angle_delta(from: f32, to: f32) -> f32 {
    normalize_angle(to - from)
}
