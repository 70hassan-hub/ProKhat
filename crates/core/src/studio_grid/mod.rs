pub mod stack;

use std::f32::consts::FRAC_1_SQRT_2;

use serde::{Deserialize, Serialize};

/// Golden ratio phi = (1 + sqrt(5)) / 2.
pub const PHI: f32 = 1.618_034;
pub const MIN_DIVISIONS: u32 = 6;
pub const MAX_DIVISIONS: u32 = 24;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LogoGridConfig {
    /// Square field subdivision count (6..=24, default 12).
    pub divisions: u32,
    /// Three concentric harmonic circles with radii side/2, side/3, side/4 (6:4:3 ratio).
    pub show_construction_circles: bool,
    /// Optional golden circle with radius side / (2 * phi), diameter = side / phi (~0.618).
    pub show_golden_circle: bool,
    /// Center X in canvas pixels.
    pub center_x: f32,
    /// Center Y in canvas pixels.
    pub center_y: f32,
    /// Square side length in canvas pixels.
    pub side_px: f32,
    /// Rotation angle in degrees clockwise.
    pub rotation_deg: f32,
    /// Lock overlay transform while painting.
    pub locked: bool,
    /// Enable optional magnetic stroke snapping to grid lines and circles.
    pub snap_enabled: bool,
    /// Snap capture threshold in canvas pixels.
    pub snap_radius_px: f32,
    /// Overlay opacity (0.05..=1.0, default 0.4).
    pub opacity: f32,
    /// Line stroke width in pixels (1.0..=8.0).
    pub stroke_width_px: f32,
    /// RGBA color bytes for grid lines and harmonic circles.
    pub color_rgba: [u8; 4],
    /// Accent RGBA color bytes for the optional golden circle.
    pub golden_color_rgba: [u8; 4],
}

impl Default for LogoGridConfig {
    fn default() -> Self {
        Self {
            divisions: 12,
            show_construction_circles: true,
            show_golden_circle: true,
            center_x: 1440.0,
            center_y: 960.0,
            side_px: 1440.0,
            rotation_deg: 0.0,
            locked: true,
            snap_enabled: false,
            snap_radius_px: 10.0,
            opacity: 0.4,
            stroke_width_px: 2.0,
            color_rgba: [0xF6, 0xEB, 0xD6, 0xFF],        // Warm Ivory
            golden_color_rgba: [0xDF, 0x88, 0x56, 0xFF], // Brushed Copper
        }
    }
}

impl LogoGridConfig {
    pub fn clamped_divisions(&self) -> u32 {
        self.divisions.clamp(MIN_DIVISIONS, MAX_DIVISIONS)
    }

    pub fn harmonic_radii(&self) -> [f32; 3] {
        let s = self.side_px.max(1.0);
        // Radii: 1/2, 1/3, 1/4 of the square's side (exact 6:4:3 harmonic ratio)
        [s / 2.0, s / 3.0, s / 4.0]
    }

    pub fn golden_radius(&self) -> f32 {
        // Diameter = side / phi => radius = side / (2 * phi)
        self.side_px.max(1.0) / (2.0 * PHI)
    }

    /// Converts canvas coordinates into grid-local coordinates centered at (0, 0).
    pub fn to_local(&self, x: f32, y: f32) -> (f32, f32) {
        let dx = x - self.center_x;
        let dy = y - self.center_y;
        let rad = -self.rotation_deg.to_radians();
        let (sin, cos) = rad.sin_cos();
        (dx * cos - dy * sin, dx * sin + dy * cos)
    }

    /// Converts grid-local coordinates back into canvas coordinates.
    pub fn to_canvas(&self, lx: f32, ly: f32) -> (f32, f32) {
        let rad = self.rotation_deg.to_radians();
        let (sin, cos) = rad.sin_cos();
        (
            self.center_x + lx * cos - ly * sin,
            self.center_y + lx * sin + ly * cos,
        )
    }
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct LineSegment {
    pub x1: f32,
    pub y1: f32,
    pub x2: f32,
    pub y2: f32,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct CircleGuide {
    pub cx: f32,
    pub cy: f32,
    pub radius: f32,
    pub is_golden: bool,
}

#[derive(Debug, Clone, PartialEq)]
pub struct LogoGridGeometry {
    /// Square border + internal vertical & horizontal subdivision lines.
    pub division_lines: Vec<LineSegment>,
    /// Always-present symmetry lines: both diagonals and both medians.
    pub symmetry_lines: [LineSegment; 4],
    /// Concentric 6:4:3 harmonic circles and optional 1/phi golden circle.
    pub circles: Vec<CircleGuide>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LogoGridPreset {
    pub name: String,
    pub config: LogoGridConfig,
}

/// Computes all rotated lines and concentric circles in canvas space.
pub fn generate_geometry(cfg: &LogoGridConfig) -> LogoGridGeometry {
    let n = cfg.clamped_divisions();
    let side = cfg.side_px.max(1.0);
    let half = side / 2.0;
    let step = side / (n as f32);

    let make_line = |x1: f32, y1: f32, x2: f32, y2: f32| -> LineSegment {
        let (cx1, cy1) = cfg.to_canvas(x1, y1);
        let (cx2, cy2) = cfg.to_canvas(x2, y2);
        LineSegment {
            x1: cx1,
            y1: cy1,
            x2: cx2,
            y2: cy2,
        }
    };

    let mut division_lines = Vec::with_capacity(((n + 1) * 2) as usize);
    for i in 0..=n {
        let offset = -half + (i as f32) * step;
        // Vertical line
        division_lines.push(make_line(offset, -half, offset, half));
        // Horizontal line
        division_lines.push(make_line(-half, offset, half, offset));
    }

    // Four fixed symmetry lines: horizontal median, vertical median, and both diagonals
    let symmetry_lines = [
        make_line(-half, 0.0, half, 0.0),
        make_line(0.0, -half, 0.0, half),
        make_line(-half, -half, half, half),
        make_line(-half, half, half, -half),
    ];

    let mut circles = Vec::with_capacity(4);
    if cfg.show_construction_circles {
        for r in cfg.harmonic_radii() {
            circles.push(CircleGuide {
                cx: cfg.center_x,
                cy: cfg.center_y,
                radius: r,
                is_golden: false,
            });
        }
    }
    if cfg.show_golden_circle {
        circles.push(CircleGuide {
            cx: cfg.center_x,
            cy: cfg.center_y,
            radius: cfg.golden_radius(),
            is_golden: true,
        });
    }

    LogoGridGeometry {
        division_lines,
        symmetry_lines,
        circles,
    }
}

/// Snaps a stylus point in canvas space to the nearest grid line, symmetry axis,
/// or enabled construction circle within `cfg.snap_radius_px`.
pub fn snap_point(cfg: &LogoGridConfig, x: f32, y: f32) -> (f32, f32) {
    if !cfg.snap_enabled || cfg.snap_radius_px <= 0.0 {
        return (x, y);
    }

    let (lx, ly) = cfg.to_local(x, y);
    let side = cfg.side_px.max(1.0);
    let half = side / 2.0;
    let margin = cfg.snap_radius_px;

    // Only snap when inside or near the logo construction square
    if lx.abs() > half + margin || ly.abs() > half + margin {
        return (x, y);
    }

    let mut best_dist = margin;
    let mut best_local = (lx, ly);

    // 1. Subdivision lines (vertical and horizontal)
    let n = cfg.clamped_divisions() as f32;
    let step = side / n;
    let nearest_x = (-half + ((lx + half) / step).round().clamp(0.0, n) * step);
    let nearest_y = (-half + ((ly + half) / step).round().clamp(0.0, n) * step);

    let dx_grid = (lx - nearest_x).abs();
    let dy_grid = (ly - nearest_y).abs();

    // Prefer grid intersection if both axes are within threshold
    if dx_grid <= best_dist && dy_grid <= best_dist {
        let inter_dist = dx_grid.hypot(dy_grid);
        if inter_dist <= best_dist {
            best_dist = inter_dist;
            best_local = (nearest_x, nearest_y);
        }
    }
    if dx_grid < best_dist {
        best_dist = dx_grid;
        best_local = (nearest_x, ly);
    }
    if dy_grid < best_dist {
        best_dist = dy_grid;
        best_local = (lx, nearest_y);
    }

    // 2. Medians (lx = 0, ly = 0)
    if lx.abs() < best_dist {
        best_dist = lx.abs();
        best_local = (0.0, ly);
    }
    if ly.abs() < best_dist {
        best_dist = ly.abs();
        best_local = (lx, 0.0);
    }

    // 3. Diagonals (y = x and y = -x)
    let d_diag1 = (lx - ly).abs() * FRAC_1_SQRT_2;
    if d_diag1 < best_dist {
        let proj = 0.5 * (lx + ly);
        best_dist = d_diag1;
        best_local = (proj, proj);
    }
    let d_diag2 = (lx + ly).abs() * FRAC_1_SQRT_2;
    if d_diag2 < best_dist {
        let proj = 0.5 * (lx - ly);
        best_dist = d_diag2;
        best_local = (proj, -proj);
    }

    // 4. Enabled concentric circles (6:4:3 harmonic + optional golden)
    let r_pt = lx.hypot(ly);
    if r_pt > 1e-4 {
        let mut radii = Vec::with_capacity(4);
        if cfg.show_construction_circles {
            radii.extend_from_slice(&cfg.harmonic_radii());
        }
        if cfg.show_golden_circle {
            radii.push(cfg.golden_radius());
        }
        for r in radii {
            let d_circle = (r_pt - r).abs();
            if d_circle < best_dist {
                let scale = r / r_pt;
                best_dist = d_circle;
                best_local = (lx * scale, ly * scale);
            }
        }
    }

    cfg.to_canvas(best_local.0, best_local.1)
}

/// Exports the Logo Construction Grid as clean, grouped vector SVG paths
/// ready to import into Figma, Illustrator, Affinity, or brand-guidelines docs.
pub fn export_svg(cfg: &LogoGridConfig, canvas_w: u32, canvas_h: u32) -> String {
    let geom = generate_geometry(cfg);
    let main_hex = rgba_to_hex(cfg.color_rgba);
    let gold_hex = rgba_to_hex(cfg.golden_color_rgba);
    let sw = cfg.stroke_width_px.clamp(0.5, 16.0);
    let op = cfg.opacity.clamp(0.05, 1.0);
    let sym_op = (op * 1.45).min(1.0);

    let mut svg = String::with_capacity(4096);
    svg.push_str(&format!(
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n\
<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"{canvas_w}\" height=\"{canvas_h}\" viewBox=\"0 0 {canvas_w} {canvas_h}\">\n\
  <title>Logo Construction Grid ({div} divisions, 6:4:3 harmonic)</title>\n",
        div = cfg.clamped_divisions()
    ));

    // Group 1: Square divisions
    svg.push_str(&format!(
        "  <g id=\"grid-divisions\" stroke=\"{main_hex}\" stroke-opacity=\"{op:.3}\" stroke-width=\"{sw:.2}\" fill=\"none\">\n"
    ));
    for l in &geom.division_lines {
        svg.push_str(&format!(
            "    <line x1=\"{:.2}\" y1=\"{:.2}\" x2=\"{:.2}\" y2=\"{:.2}\" />\n",
            l.x1, l.y1, l.x2, l.y2
        ));
    }
    svg.push_str("  </g>\n");

    // Group 2: Fixed diagonals & medians
    svg.push_str(&format!(
        "  <g id=\"symmetry-axes\" stroke=\"{main_hex}\" stroke-opacity=\"{sym_op:.3}\" stroke-width=\"{:.2}\" fill=\"none\">\n",
        sw * 1.25
    ));
    for l in &geom.symmetry_lines {
        svg.push_str(&format!(
            "    <line x1=\"{:.2}\" y1=\"{:.2}\" x2=\"{:.2}\" y2=\"{:.2}\" />\n",
            l.x1, l.y1, l.x2, l.y2
        ));
    }
    svg.push_str("  </g>\n");

    // Group 3: 6:4:3 Harmonic Construction Circles
    let harmonic: Vec<_> = geom.circles.iter().filter(|c| !c.is_golden).collect();
    if !harmonic.is_empty() {
        svg.push_str(&format!(
            "  <g id=\"harmonic-circles-6-4-3\" stroke=\"{main_hex}\" stroke-opacity=\"{sym_op:.3}\" stroke-width=\"{:.2}\" fill=\"none\">\n",
            sw * 1.2
        ));
        for c in harmonic {
            svg.push_str(&format!(
                "    <circle cx=\"{:.2}\" cy=\"{:.2}\" r=\"{:.2}\" />\n",
                c.cx, c.cy, c.radius
            ));
        }
        svg.push_str("  </g>\n");
    }

    // Group 4: Optional 1/phi Golden Circle
    if let Some(gold) = geom.circles.iter().find(|c| c.is_golden) {
        svg.push_str(&format!(
            "  <g id=\"golden-circle\" stroke=\"{gold_hex}\" stroke-opacity=\"{sym_op:.3}\" stroke-width=\"{:.2}\" stroke-dasharray=\"10 6\" fill=\"none\">\n",
            sw * 1.25
        ));
        svg.push_str(&format!(
            "    <circle cx=\"{:.2}\" cy=\"{:.2}\" r=\"{:.2}\" />\n",
            gold.cx, gold.cy, gold.radius
        ));
        svg.push_str("  </g>\n");
    }

    svg.push_str("</svg>\n");
    svg
}

fn rgba_to_hex(c: [u8; 4]) -> String {
    format!("#{:02X}{:02X}{:02X}", c[0], c[1], c[2])
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn harmonic_circles_follow_exact_6_4_3_ratio_and_golden_diameter() {
        let cfg = LogoGridConfig {
            side_px: 1200.0,
            ..Default::default()
        };
        let [r_outer, r_mid, r_inner] = cfg.harmonic_radii();
        assert!((r_outer - 600.0).abs() < 1e-4);
        assert!((r_mid - 400.0).abs() < 1e-4);
        assert!((r_inner - 300.0).abs() < 1e-4);
        assert!((r_outer / r_inner - 2.0).abs() < 1e-4); // 6:3
        assert!((r_outer / r_mid - 1.5).abs() < 1e-4); // 6:4

        let golden_diameter = cfg.golden_radius() * 2.0;
        assert!((golden_diameter / cfg.side_px - (1.0 / PHI)).abs() < 1e-5);
    }

    #[test]
    fn clamps_divisions_6_to_24_and_generates_expected_counts() {
        let cfg_low = LogoGridConfig { divisions: 2, ..Default::default() };
        let g_low = generate_geometry(&cfg_low);
        assert_eq!(g_low.division_lines.len(), (6 + 1) * 2);

        let cfg_high = LogoGridConfig { divisions: 40, ..Default::default() };
        let g_high = generate_geometry(&cfg_high);
        assert_eq!(g_high.division_lines.len(), (24 + 1) * 2);
        assert_eq!(g_high.symmetry_lines.len(), 4);
        assert_eq!(g_high.circles.len(), 4);
    }

    #[test]
    fn snaps_point_onto_outer_harmonic_circle() {
        let cfg = LogoGridConfig {
            center_x: 500.0,
            center_y: 500.0,
            side_px: 400.0, // outer radius = 200
            snap_enabled: true,
            snap_radius_px: 12.0,
            ..Default::default()
        };
        // Point slightly outside the 200px circle along 45 deg would hit diagonal, so test along ~25 deg
        let angle = 25.0f32.to_radians();
        let px = 500.0 + 205.0 * angle.cos();
        let py = 500.0 + 205.0 * angle.sin();
        let (sx, sy) = snap_point(&cfg, px, py);
        let snapped_r = (sx - 500.0).hypot(sy - 500.0);
        assert!((snapped_r - 200.0).abs() < 0.5, "got radius {snapped_r}");
    }

    #[test]
    fn exports_well_formed_grouped_svg() {
        let cfg = LogoGridConfig::default();
        let svg = export_svg(&cfg, 2880, 1920);
        assert!(svg.contains("id=\"grid-divisions\""));
        assert!(svg.contains("id=\"symmetry-axes\""));
        assert!(svg.contains("id=\"harmonic-circles-6-4-3\""));
        assert!(svg.contains("id=\"golden-circle\""));
        assert!(svg.contains("viewBox=\"0 0 2880 1920\""));
    }
}


pub use stack::{
    export_spec_sheet_svg, export_stack_svg, generate_layer_geometry, snap_point_stack, OverlayGeometry, OverlayKind,
    OverlayLayer, OverlayStack, OverlayStyle, OverlayTransform, PolylineGuide, RoundedRectGuide,
    StackWorkspacePreset,
};
