use std::f32::consts::{FRAC_1_SQRT_2, FRAC_PI_2, SQRT_2};

use serde::{Deserialize, Serialize};

use crate::{
    generate_geometry, snap_point, CircleGuide, LineSegment, LogoGridConfig, MAX_DIVISIONS,
    MIN_DIVISIONS, PHI,
};

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct OverlayTransform {
    pub center_x: f32,
    pub center_y: f32,
    pub width_px: f32,
    pub height_px: f32,
    pub rotation_deg: f32,
}

impl OverlayTransform {
    pub fn to_local(&self, x: f32, y: f32) -> (f32, f32) {
        let dx = x - self.center_x;
        let dy = y - self.center_y;
        let rad = -self.rotation_deg.to_radians();
        let (sin, cos) = rad.sin_cos();
        (dx * cos - dy * sin, dx * sin + dy * cos)
    }

    pub fn to_canvas(&self, lx: f32, ly: f32) -> (f32, f32) {
        let rad = self.rotation_deg.to_radians();
        let (sin, cos) = rad.sin_cos();
        (
            self.center_x + lx * cos - ly * sin,
            self.center_y + lx * sin + ly * cos,
        )
    }

    pub fn line(&self, x1: f32, y1: f32, x2: f32, y2: f32) -> LineSegment {
        let (cx1, cy1) = self.to_canvas(x1, y1);
        let (cx2, cy2) = self.to_canvas(x2, y2);
        LineSegment {
            x1: cx1,
            y1: cy1,
            x2: cx2,
            y2: cy2,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct OverlayStyle {
    pub opacity: f32,
    pub stroke_width_px: f32,
    pub color_rgba: [u8; 4],
    pub accent_rgba: [u8; 4],
}

impl Default for OverlayStyle {
    fn default() -> Self {
        Self {
            opacity: 0.40,
            stroke_width_px: 2.0,
            color_rgba: [0xF6, 0xEB, 0xD6, 0xFF],  // Warm Ivory
            accent_rgba: [0xDF, 0x88, 0x56, 0xFF], // Brushed Copper
        }
    }
}

/// All 8 stackable layout, logo, typography, and composition overlays.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum OverlayKind {
    /// Stable one-based ID, independent of presentation order.
    ConstructionPlate { plate_id: u16 },
    /// Divided square (6..24), fixed diagonals/medians, 6:4:3 harmonic circles, optional 1/phi golden circle.
    LogoConstruction {
        divisions: u32,
        show_construction_circles: bool,
        show_golden_circle: bool,
    },
    /// Swiss editorial modular grid: columns, rows, horizontal/vertical gutters, and outer margins.
    Modular {
        columns: u32,
        rows: u32,
        gutter_x_px: f32,
        gutter_y_px: f32,
        margin_x_px: f32,
        margin_y_px: f32,
    },
    /// Typographic baseline rhythm with top offset, major accent interval, and optional column guides.
    Baseline {
        step_px: f32,
        offset_y_px: f32,
        major_every: u32,
        show_vertical_rhythm: bool,
    },
    /// True 30-degree isometric axes (vertical, +30 deg, -30 deg) with optional horizontal hex lines.
    Isometric {
        pitch_px: f32,
        show_verticals: bool,
        show_horizontals: bool,
    },
    /// Le Corbusier Modulor Red & Blue phi harmonic series across width and height.
    Modulor {
        steps: u32,
        show_red_series: bool,
        show_blue_series: bool,
    },
    /// Golden Ratio (Phi Grid 1 : 0.618 : 1) + optional Fibonacci spiral polyline.
    GoldenRatio {
        show_phi_grid: bool,
        show_spiral: bool,
        flip_horizontal: bool,
        flip_vertical: bool,
    },
    /// Rule of Thirds and/or Dynamic Symmetry (Baroque/Sinister diagonals + reciprocals).
    DynamicSymmetry {
        show_rule_of_thirds: bool,
        show_diagonals: bool,
        show_reciprocals: bool,
    },
    /// App Icon Keyline Grid (108-unit Adaptive/HarmonyOS squircle, safe-zone circle, portrait/landscape rects).
    IconKeylines {
        show_subgrid: bool,
        show_safe_circle: bool,
        show_keyline_rects: bool,
        corner_radius_ratio: f32, // e.g., 0.22 for HarmonyOS / Android squircle
    },
    /// Arabic Calligraphy Nuqta Diamond Proportional Grid (Ibn Muqla / al-Khatt al-Mansub):
    /// diagonal nuqta diamond lattice sized to Qalam nib width, baseline/Alif/descender bands,
    /// RTL stacked Alif diamond ruler, and optional Ibn Muqla Alif-diameter proportional circle.
    NuqtaProportional {
        /// Edge length of one square nuqta dot (= active Qalam nib width in canvas pixels).
        nuqta_px: f32,
        /// Diamond placing / Qattah tilt angle in degrees (45.0 = classical symmetric diamond; 30..=75).
        placing_angle_deg: f32,
        /// Alif height measured in stacked nuqta diamonds (e.g. Ruq'ah=3, Nastaliq=4, Naskh=5, Diwani=6, Thuluth=7).
        alif_nuqtas: u32,
        /// Descender depth below baseline in stacked nuqta diamonds (typically 2-3).
        descender_nuqtas: u32,
        /// Gap in nuqtas between repeated writing lines when `repeat_rows` is true.
        line_gap_nuqtas: u32,
        /// Draw full diagonal nuqta diamond lattice across the writing area.
        show_diamond_lattice: bool,
        /// Draw horizontal baseline (Khatt al-Asas), Alif ascender, and descender guide lines.
        show_script_lines: bool,
        /// Draw stacked reference diamond ruler column on the RTL right edge.
        show_alif_ruler: bool,
        /// Draw Ibn Muqla's proportional Alif-diameter circle centered on the writing band.
        show_alif_circle: bool,
        /// Repeat writing bands vertically across the overlay height (for Mashq / poetry sheets).
        repeat_rows: bool,
        /// Optional Nastaliq descending word-seat (Kursi / الكرسي) slope in degrees (0.0 = off, 12.0..=15.0 = Nastaliq).
        #[serde(default)]
        kursi_slope_deg: f32,
    },
    /// Arabic Calligraphy Harakat & Tashkeel Placement Guide (نطاق الحركات والتشكيل):
    /// Upper & Lower diacritic bands, parallel Fatha/Kasra slant guides, and RTL Main-vs-Harakat Qalam ratio ruler.
    HarakatGuide {
        /// Active main letter Qalam width in pixels.
        main_qalam_px: f32,
        /// Harakat Qalam ratio relative to main Qalam (e.g., 0.33 for Thuluth/Diwani Jali, 0.50 for Naskh).
        harakat_qalam_ratio: f32,
        /// Script Alif height in main nuqtas (aligns Upper Harakat band above letter tops).
        alif_nuqtas: u32,
        /// Script descender depth in main nuqtas (aligns Lower Harakat band below baseline).
        descender_nuqtas: u32,
        /// Height of Upper Harakat zone in main nuqtas (typically 2.0-3.0).
        upper_band_nuqtas: f32,
        /// Depth of Lower Harakat zone in main nuqtas (typically 1.5-2.5).
        lower_band_nuqtas: f32,
        /// Parallel slant guide angle for Fatha/Kasra/Tanween inclination (25..=60 deg, default 38 deg).
        fatha_slant_deg: f32,
        show_upper_band: bool,
        show_lower_band: bool,
        show_slant_guides: bool,
        /// Draws side-by-side Main Qalam diamond vs. scaled Harakat Qalam diamond on the RTL right margin.
        show_ratio_ruler: bool,
        repeat_rows: bool,
    },
    /// Classical Arabic Calligraphy Lawha (لوحة) Frame & Composition Guide:
    /// Outer margin ratio, double-line Jadwal (جدول) border, corner Tarsim marks, and centered Shamsa medallion.
    CalligraphyLawha {
        /// Outer margin as a fraction of the shorter edge (0..=0.42, default 0.12).
        outer_margin_ratio: f32,
        /// Spacing between outer and inner double Jadwal border lines in pixels.
        jadwal_gap_px: f32,
        /// Draw centered Shamsa (شمسة) circular composition medallion.
        show_shamsa_medallion: bool,
        /// Shamsa radius as a fraction of inner plate height (0.15..=0.48).
        shamsa_radius_ratio: f32,
        /// Draw optical corner balance ticks / medallions at the 4 Jadwal corners.
        show_corner_ticks: bool,
    },
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct OverlayLayer {
    pub id: String,
    pub name: String,
    pub visible: bool,
    pub locked: bool,
    pub snap_enabled: bool,
    pub snap_radius_px: f32,
    pub transform: OverlayTransform,
    pub style: OverlayStyle,
    pub kind: OverlayKind,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct OverlayStack {
    pub layers: Vec<OverlayLayer>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StackWorkspacePreset {
    pub name: String,
    pub stack: OverlayStack,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct RoundedRectGuide {
    pub cx: f32,
    pub cy: f32,
    pub width: f32,
    pub height: f32,
    pub corner_radius: f32,
    pub rotation_deg: f32,
    pub is_accent: bool,
}

impl RoundedRectGuide {
    /// The nearest point on the outline, on a side or on a corner arc.
    pub fn closest(&self, x: f32, y: f32) -> (f32, f32) {
        let (sin, cos) = self.rotation_deg.to_radians().sin_cos();
        let (dx, dy) = (x - self.cx, y - self.cy);
        let (lx, ly) = (dx * cos + dy * sin, dy * cos - dx * sin);
        let (hw, hh) = (self.width.abs() * 0.5, self.height.abs() * 0.5);
        let r = self.corner_radius.clamp(0.0, hw.min(hh));
        // One quadrant is enough: the outline is symmetric about both axes.
        let (ax, ay) = (lx.abs(), ly.abs());
        let (ix, iy) = (hw - r, hh - r);
        let (qx, qy) = if ax > ix && ay > iy {
            let (ox, oy) = (ax - ix, ay - iy);
            let d = ox.hypot(oy);
            (ix + ox * r / d, iy + oy * r / d)
        } else if ax - hw > ay - hh {
            (hw, ay.min(iy))
        } else {
            (ax.min(ix), hh)
        };
        let (qx, qy) = (qx.copysign(lx), qy.copysign(ly));
        (self.cx + qx * cos - qy * sin, self.cy + qx * sin + qy * cos)
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct PolylineGuide {
    pub points: Vec<(f32, f32)>,
    pub is_accent: bool,
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct OverlayGeometry {
    pub primary_lines: Vec<LineSegment>,
    /// Stronger lines, in the layer's line colour.
    pub accent_lines: Vec<LineSegment>,
    /// Stronger lines, in the layer's accent colour.
    pub accent_colored_lines: Vec<LineSegment>,
    /// The Modulor's blue series.
    pub blue_lines: Vec<LineSegment>,
    pub circles: Vec<CircleGuide>,
    pub rounded_rects: Vec<RoundedRectGuide>,
    pub polylines: Vec<PolylineGuide>,
}

impl OverlayGeometry {
    /// Every straight line, whatever its colour.
    pub fn lines(&self) -> impl Iterator<Item = &LineSegment> {
        self.primary_lines.iter().chain(&self.accent_lines)
            .chain(&self.accent_colored_lines).chain(&self.blue_lines)
    }
}

impl OverlayStack {
    pub fn built_in_presets(canvas_w: f32, canvas_h: f32) -> Vec<StackWorkspacePreset> {
        let cx = canvas_w * 0.5;
        let cy = canvas_h * 0.5;
        let side = canvas_w.min(canvas_h) * 0.72;

        vec![
            StackWorkspacePreset {
                name: "Logo Construction + 12-Col Modular".into(),
                stack: OverlayStack {
                    layers: vec![
                        OverlayLayer {
                            id: "modular-12".into(),
                            name: "Modular 12×8".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: false,
                            snap_radius_px: 10.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: canvas_w * 0.90,
                                height_px: canvas_h * 0.88,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle {
                                opacity: 0.25,
                                stroke_width_px: 1.5,
                                color_rgba: [0x5F, 0xA8, 0xFF, 0xFF],
                                accent_rgba: [0xDF, 0x88, 0x56, 0xFF],
                            },
                            kind: OverlayKind::Modular {
                                columns: 12,
                                rows: 8,
                                gutter_x_px: 24.0,
                                gutter_y_px: 24.0,
                                margin_x_px: 48.0,
                                margin_y_px: 48.0,
                            },
                        },
                        OverlayLayer {
                            id: "logo-643".into(),
                            name: "Logo Grid (12 div, 6:4:3)".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: true,
                            snap_radius_px: 10.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: side,
                                height_px: side,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle::default(),
                            kind: OverlayKind::LogoConstruction {
                                divisions: 12,
                                show_construction_circles: true,
                                show_golden_circle: true,
                            },
                        },
                    ],
                },
            },
            StackWorkspacePreset {
                name: "Adaptive App Icon + 6:4:3".into(),
                stack: OverlayStack {
                    layers: vec![
                        OverlayLayer {
                            id: "icon-keylines".into(),
                            name: "Icon Keylines (108dp)".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: true,
                            snap_radius_px: 10.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: side,
                                height_px: side,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle::default(),
                            kind: OverlayKind::IconKeylines {
                                show_subgrid: true,
                                show_safe_circle: true,
                                show_keyline_rects: true,
                                corner_radius_ratio: 0.22,
                            },
                        },
                        OverlayLayer {
                            id: "logo-sub".into(),
                            name: "6:4:3 Harmonic Overlay".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: false,
                            snap_radius_px: 10.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: side * (66.0 / 108.0),
                                height_px: side * (66.0 / 108.0),
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle {
                                opacity: 0.35,
                                stroke_width_px: 1.5,
                                color_rgba: [0xF6, 0xEB, 0xD6, 0xFF],
                                accent_rgba: [0xDF, 0x88, 0x56, 0xFF],
                            },
                            kind: OverlayKind::LogoConstruction {
                                divisions: 12,
                                show_construction_circles: true,
                                show_golden_circle: false,
                            },
                        },
                    ],
                },
            },
            StackWorkspacePreset {
                name: "Editorial Poster (Modular + Baseline + Modulor)".into(),
                stack: OverlayStack {
                    layers: vec![
                        OverlayLayer {
                            id: "baseline-24".into(),
                            name: "Baseline 24px".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: false,
                            snap_radius_px: 8.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: canvas_w * 0.90,
                                height_px: canvas_h * 0.88,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle {
                                opacity: 0.22,
                                stroke_width_px: 1.0,
                                color_rgba: [0x5F, 0xA8, 0xFF, 0xFF],
                                accent_rgba: [0xDF, 0x88, 0x56, 0xFF],
                            },
                            kind: OverlayKind::Baseline {
                                step_px: 24.0,
                                offset_y_px: 0.0,
                                major_every: 4,
                                show_vertical_rhythm: false,
                            },
                        },
                        OverlayLayer {
                            id: "modulor-rb".into(),
                            name: "Modulor Red/Blue".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: true,
                            snap_radius_px: 10.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: canvas_w * 0.90,
                                height_px: canvas_h * 0.88,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle::default(),
                            kind: OverlayKind::Modulor {
                                steps: 6,
                                show_red_series: true,
                                show_blue_series: true,
                            },
                        },
                    ],
                },
            },
            StackWorkspacePreset {
                name: "Isometric Technical Sheet".into(),
                stack: OverlayStack {
                    layers: vec![OverlayLayer {
                        id: "iso-64".into(),
                        name: "Isometric 30° (64px)".into(),
                        visible: true,
                        locked: true,
                        snap_enabled: true,
                        snap_radius_px: 10.0,
                        transform: OverlayTransform {
                            center_x: cx,
                            center_y: cy,
                            width_px: canvas_w * 0.92,
                            height_px: canvas_h * 0.90,
                            rotation_deg: 0.0,
                        },
                        style: OverlayStyle::default(),
                        kind: OverlayKind::Isometric {
                            pitch_px: 64.0,
                            show_verticals: true,
                            show_horizontals: false,
                        },
                    }],
                },
            },
            StackWorkspacePreset {
                name: "Arabic Mashq — Thuluth (7 Nuqta)".into(),
                stack: OverlayStack {
                    layers: vec![OverlayLayer {
                        id: "nuqta-thuluth".into(),
                        name: "Nuqta Grid — Thuluth (7ن)".into(),
                        visible: true,
                        locked: true,
                        snap_enabled: false,
                        snap_radius_px: 8.0,
                        transform: OverlayTransform {
                            center_x: cx,
                            center_y: cy,
                            width_px: canvas_w * 0.90,
                            height_px: canvas_h * 0.84,
                            rotation_deg: 0.0,
                        },
                        style: OverlayStyle::default(),
                        kind: OverlayKind::NuqtaProportional {
                            nuqta_px: 42.0,
                            placing_angle_deg: 45.0,
                            alif_nuqtas: 7,
                            descender_nuqtas: 3,
                            line_gap_nuqtas: 2,
                            show_diamond_lattice: true,
                            show_script_lines: true,
                            show_alif_ruler: true,
                            show_alif_circle: true,
                            repeat_rows: false,
                            kursi_slope_deg: 0.0,
                        },
                    }],
                },
            },
            StackWorkspacePreset {
                name: "Calligraphic Logo (Nuqta + 6:4:3 Grid)".into(),
                stack: OverlayStack {
                    layers: vec![
                        OverlayLayer {
                            id: "nuqta-naskh".into(),
                            name: "Nuqta Grid — Naskh (5ن)".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: false,
                            snap_radius_px: 8.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: side,
                                height_px: side,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle {
                                opacity: 0.30,
                                stroke_width_px: 1.5,
                                color_rgba: [0x5F, 0xA8, 0xFF, 0xFF],
                                accent_rgba: [0xDF, 0x88, 0x56, 0xFF],
                            },
                            kind: OverlayKind::NuqtaProportional {
                                nuqta_px: 28.0,
                                placing_angle_deg: 45.0,
                                alif_nuqtas: 5,
                                descender_nuqtas: 2,
                                line_gap_nuqtas: 2,
                                show_diamond_lattice: true,
                                show_script_lines: true,
                                show_alif_ruler: true,
                                show_alif_circle: false,
                                repeat_rows: false,
                                kursi_slope_deg: 0.0,
                            },
                        },
                        OverlayLayer {
                            id: "logo-over-nuqta".into(),
                            name: "Logo Grid (12 div, 6:4:3)".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: true,
                            snap_radius_px: 10.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: side,
                                height_px: side,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle::default(),
                            kind: OverlayKind::LogoConstruction {
                                divisions: 12,
                                show_construction_circles: true,
                                show_golden_circle: true,
                            },
                        },
                    ],
                },
            },
            StackWorkspacePreset {
                name: "Arabic Mashq + Harakat Guide (نطاق التشكيل)".into(),
                stack: OverlayStack {
                    layers: vec![
                        OverlayLayer {
                            id: "nuqta-base-7".into(),
                            name: "Nuqta Grid — Thuluth (7ن)".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: false,
                            snap_radius_px: 8.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: canvas_w * 0.90,
                                height_px: canvas_h * 0.84,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle {
                                opacity: 0.28,
                                stroke_width_px: 1.4,
                                color_rgba: [0xF6, 0xEB, 0xD6, 0xFF],
                                accent_rgba: [0xDF, 0x88, 0x56, 0xFF],
                            },
                            kind: OverlayKind::NuqtaProportional {
                                nuqta_px: 42.0,
                                placing_angle_deg: 45.0,
                                alif_nuqtas: 7,
                                descender_nuqtas: 3,
                                line_gap_nuqtas: 3,
                                show_diamond_lattice: true,
                                show_script_lines: true,
                                show_alif_ruler: true,
                                show_alif_circle: false,
                                repeat_rows: false,
                                kursi_slope_deg: 0.0,
                            },
                        },
                        OverlayLayer {
                            id: "harakat-zones".into(),
                            name: "Harakat Zones (1/3 Qalam • 38°)".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: true,
                            snap_radius_px: 8.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: canvas_w * 0.90,
                                height_px: canvas_h * 0.84,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle {
                                opacity: 0.45,
                                stroke_width_px: 1.6,
                                color_rgba: [0x5F, 0xA8, 0xFF, 0xFF],
                                accent_rgba: [0xDF, 0x88, 0x56, 0xFF],
                            },
                            kind: OverlayKind::HarakatGuide {
                                main_qalam_px: 42.0,
                                harakat_qalam_ratio: 0.38,
                                alif_nuqtas: 7,
                                descender_nuqtas: 3,
                                upper_band_nuqtas: 2.5,
                                lower_band_nuqtas: 2.0,
                                fatha_slant_deg: 38.0,
                                show_upper_band: true,
                                show_lower_band: true,
                                show_slant_guides: true,
                                show_ratio_ruler: true,
                                repeat_rows: false,
                            },
                        },
                    ],
                },
            },
            StackWorkspacePreset {
                name: "Calligraphy Lawha Plate (لوحة فنية + 7ن)".into(),
                stack: OverlayStack {
                    layers: vec![
                        OverlayLayer {
                            id: "lawha-frame".into(),
                            name: "Lawha Jadwal & Shamsa (لوحة)".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: true,
                            snap_radius_px: 10.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: canvas_w * 0.94,
                                height_px: canvas_h * 0.92,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle::default(),
                            kind: OverlayKind::CalligraphyLawha {
                                outer_margin_ratio: 0.12,
                                jadwal_gap_px: 18.0,
                                show_shamsa_medallion: true,
                                shamsa_radius_ratio: 0.36,
                                show_corner_ticks: true,
                            },
                        },
                        OverlayLayer {
                            id: "lawha-nuqta".into(),
                            name: "Nuqta Grid — Thuluth (7ن)".into(),
                            visible: true,
                            locked: true,
                            snap_enabled: false,
                            snap_radius_px: 8.0,
                            transform: OverlayTransform {
                                center_x: cx,
                                center_y: cy,
                                width_px: canvas_w * 0.72,
                                height_px: canvas_h * 0.68,
                                rotation_deg: 0.0,
                            },
                            style: OverlayStyle {
                                opacity: 0.28,
                                stroke_width_px: 1.4,
                                color_rgba: [0x5F, 0xA8, 0xFF, 0xFF],
                                accent_rgba: [0xDF, 0x88, 0x56, 0xFF],
                            },
                            kind: OverlayKind::NuqtaProportional {
                                nuqta_px: 38.0,
                                placing_angle_deg: 45.0,
                                alif_nuqtas: 7,
                                descender_nuqtas: 3,
                                line_gap_nuqtas: 2,
                                show_diamond_lattice: true,
                                show_script_lines: true,
                                show_alif_ruler: true,
                                show_alif_circle: false,
                                repeat_rows: false,
                                kursi_slope_deg: 0.0,
                            },
                        },
                    ],
                },
            },
            StackWorkspacePreset {
                name: "Nastaliq Mashq — 4ن • 13.5° Kursi (نستعليق)".into(),
                stack: OverlayStack {
                    layers: vec![OverlayLayer {
                        id: "nuqta-nastaliq-kursi".into(),
                        name: "Nuqta Grid — Nastaliq (4ن • 13.5°)".into(),
                        visible: true,
                        locked: true,
                        snap_enabled: false,
                        snap_radius_px: 8.0,
                        transform: OverlayTransform {
                            center_x: cx,
                            center_y: cy,
                            width_px: canvas_w * 0.90,
                            height_px: canvas_h * 0.84,
                            rotation_deg: 0.0,
                        },
                        style: OverlayStyle::default(),
                        kind: OverlayKind::NuqtaProportional {
                            nuqta_px: 36.0,
                            placing_angle_deg: 45.0,
                            alif_nuqtas: 4,
                            descender_nuqtas: 2,
                            line_gap_nuqtas: 2,
                            show_diamond_lattice: true,
                            show_script_lines: true,
                            show_alif_ruler: true,
                            show_alif_circle: false,
                            repeat_rows: true,
                            kursi_slope_deg: 13.5,
                        },
                    }],
                },
            },
        ]
    }

    pub fn to_json(&self) -> Result<String, serde_json::Error> {
        serde_json::to_string_pretty(self)
    }

    pub fn from_json(raw: &str) -> Result<Self, serde_json::Error> {
        serde_json::from_str(raw)
    }
}

#[derive(Deserialize)]
struct Plate {
    id: u16,
    lines: Vec<[i16; 4]>,
    circles: Vec<[i16; 3]>,
}

// Shared with Android. Coordinates are in 1/10000 of the longer dimension,
// relative to the centre. Never stretch a circle into an ellipse.
fn plates() -> &'static [Plate] {
    static DATA: std::sync::OnceLock<Vec<Plate>> = std::sync::OnceLock::new();
    DATA.get_or_init(|| {
        include_str!("catalog/prokhat_plates.jsonl").lines()
            .filter_map(|s| serde_json::from_str(s).ok()).collect()
    })
}

/// The studio's thinnest and widest pens (`LIVE_MOST` in qalam.rs, less its nib's margin). The app's
/// `QALAM_PX` is the same.
const QALAM_LEAST: f32 = 1.0;
const QALAM_MOST: f32 = 300.0;

// The most a guide draws, whatever the pen and the page: lattice lines each side of the middle, rows
// of writing, and slants across a row. The app draws by the same.
const LATTICE_LINES: f32 = 320.0;
const GUIDE_ROWS: f32 = 64.0;
const ROW_SLANTS: f32 = 200.0;

/// `step`, or as many whole steps as keep the lines across `span` to `most`: what is left of a guide
/// too fine to draw still falls on it.
fn thinned(step: f32, span: f32, most: f32) -> f32 {
    step * (span / (step * most)).ceil().max(1.0)
}

pub fn generate_layer_geometry(layer: &OverlayLayer) -> OverlayGeometry {
    let tf = &layer.transform;
    let w = tf.width_px.max(1.0);
    let h = tf.height_px.max(1.0);
    let hw = w * 0.5;
    let hh = h * 0.5;
    let mut geom = OverlayGeometry::default();

    match &layer.kind {
        OverlayKind::ConstructionPlate { plate_id } => {
            if let Some(plate) = plates().iter().find(|p| p.id == *plate_id) {
                let unit = w.min(h) / 10_000.;
                let px = |a: i16| f32::from(a) * unit;
                geom.primary_lines.extend(plate.lines.iter().map(|&[x, y, u, v]| {
                    tf.line(px(x), px(y), px(u), px(v))
                }));
                geom.circles.extend(plate.circles.iter().map(|&[x, y, r]| {
                    let (cx, cy) = tf.to_canvas(px(x), px(y));
                    CircleGuide { cx, cy, radius: px(r), is_golden: false }
                }));
            }
        }
        OverlayKind::LogoConstruction {
            divisions,
            show_construction_circles,
            show_golden_circle,
        } => {
            let side = w.min(h);
            let cfg = LogoGridConfig {
                divisions: (*divisions).clamp(MIN_DIVISIONS, MAX_DIVISIONS),
                show_construction_circles: *show_construction_circles,
                show_golden_circle: *show_golden_circle,
                center_x: tf.center_x,
                center_y: tf.center_y,
                side_px: side,
                rotation_deg: tf.rotation_deg,
                locked: layer.locked,
                snap_enabled: layer.snap_enabled,
                snap_radius_px: layer.snap_radius_px,
                opacity: layer.style.opacity,
                stroke_width_px: layer.style.stroke_width_px,
                color_rgba: layer.style.color_rgba,
                golden_color_rgba: layer.style.accent_rgba,
            };
            let lg = generate_geometry(&cfg);
            geom.primary_lines = lg.division_lines;
            geom.accent_lines = lg.symmetry_lines.to_vec();
            geom.circles = lg.circles;
        }

        OverlayKind::Modular {
            columns,
            rows,
            gutter_x_px,
            gutter_y_px,
            margin_x_px,
            margin_y_px,
        } => {
            let cols = (*columns).clamp(1, 32);
            let rows = (*rows).clamp(1, 32);
            let mx = margin_x_px.clamp(0.0, hw * 0.84);
            let my = margin_y_px.clamp(0.0, hh * 0.84);
            let inner_w = (w - 2.0 * mx).max(1.0);
            let inner_h = (h - 2.0 * my).max(1.0);
            let gx = gutter_x_px.clamp(0.0, inner_w / (cols as f32 * 2.0));
            let gy = gutter_y_px.clamp(0.0, inner_h / (rows as f32 * 2.0));

            // Outer frame (accent)
            geom.accent_lines.push(tf.line(-hw, -hh, hw, -hh));
            geom.accent_lines.push(tf.line(hw, -hh, hw, hh));
            geom.accent_lines.push(tf.line(hw, hh, -hw, hh));
            geom.accent_lines.push(tf.line(-hw, hh, -hw, -hh));

            // Margin frame
            let left = -hw + mx;
            let right = hw - mx;
            let top = -hh + my;
            let bottom = hh - my;
            geom.accent_colored_lines.push(tf.line(left, top, right, top));
            geom.accent_colored_lines.push(tf.line(right, top, right, bottom));
            geom.accent_colored_lines.push(tf.line(right, bottom, left, bottom));
            geom.accent_colored_lines.push(tf.line(left, bottom, left, top));

            // Column module edges
            let col_w = (inner_w - gx * (cols.saturating_sub(1) as f32)) / (cols as f32);
            for c in 0..cols {
                let x0 = left + (c as f32) * (col_w + gx);
                let x1 = x0 + col_w;
                if c > 0 {
                    geom.primary_lines.push(tf.line(x0, top, x0, bottom));
                }
                if c + 1 < cols {
                    geom.primary_lines.push(tf.line(x1, top, x1, bottom));
                }
            }

            // Row module edges
            let row_h = (inner_h - gy * (rows.saturating_sub(1) as f32)) / (rows as f32);
            for r in 0..rows {
                let y0 = top + (r as f32) * (row_h + gy);
                let y1 = y0 + row_h;
                if r > 0 {
                    geom.primary_lines.push(tf.line(left, y0, right, y0));
                }
                if r + 1 < rows {
                    geom.primary_lines.push(tf.line(left, y1, right, y1));
                }
            }
        }

        OverlayKind::Baseline {
            step_px,
            offset_y_px,
            major_every,
            show_vertical_rhythm,
        } => {
            let step = step_px.clamp(4.0, 256.0);
            let major = (*major_every).clamp(2, 16);
            let mut y = -hh + offset_y_px.rem_euclid(step);
            let mut idx = 0u32;
            while y <= hh + 0.01 {
                let seg = tf.line(-hw, y, hw, y);
                if idx % major == 0 {
                    geom.accent_colored_lines.push(seg);
                } else {
                    geom.primary_lines.push(seg);
                }
                y += step;
                idx += 1;
            }
            if *show_vertical_rhythm {
                let mut x = -hw;
                let mut v_idx = 0u32;
                while x <= hw + 0.01 {
                    let seg = tf.line(x, -hh, x, hh);
                    if v_idx % major == 0 {
                        geom.accent_lines.push(seg);
                    } else {
                        geom.primary_lines.push(seg);
                    }
                    x += step;
                    v_idx += 1;
                }
            }
        }

        OverlayKind::Isometric {
            pitch_px,
            show_verticals,
            show_horizontals,
        } => {
            let pitch = pitch_px.clamp(12.0, 256.0);
            // True isometric slope: tan(30 deg) = 1 / sqrt(3)
            let tan30 = 1.0 / 3.0_f32.sqrt();
            let dx_step = pitch * (3.0_f32.sqrt() * 0.5);
            let dy_intercept = pitch;

            // Vertical lines
            if *show_verticals {
                let mut x = 0.0;
                geom.accent_lines.push(tf.line(0.0, -hh, 0.0, hh));
                loop {
                    x += dx_step;
                    if x > hw {
                        break;
                    }
                    geom.primary_lines.push(tf.line(x, -hh, x, hh));
                    geom.primary_lines.push(tf.line(-x, -hh, -x, hh));
                }
            }

            // Optional horizontal lines (60-degree hex / triangle assist)
            if *show_horizontals {
                let mut y = 0.0;
                geom.accent_lines.push(tf.line(-hw, 0.0, hw, 0.0));
                loop {
                    y += pitch * 0.5;
                    if y > hh {
                        break;
                    }
                    geom.primary_lines.push(tf.line(-hw, y, hw, y));
                    geom.primary_lines.push(tf.line(-hw, -y, hw, -y));
                }
            }

            // +30 deg and -30 deg lines clipped cleanly to [-hw..hw] x [-hh..hh]
            let max_c = hh + hw * tan30;
            let count = (max_c / dy_intercept).ceil() as i32;
            for k in -count..=count {
                let c = (k as f32) * dy_intercept;
                if let Some((a, b)) = clip_line_to_rect(tan30, c, hw, hh) {
                    let seg = tf.line(a.0, a.1, b.0, b.1);
                    if k == 0 {
                        geom.accent_lines.push(seg);
                    } else {
                        geom.primary_lines.push(seg);
                    }
                }
                if let Some((a, b)) = clip_line_to_rect(-tan30, c, hw, hh) {
                    let seg = tf.line(a.0, a.1, b.0, b.1);
                    if k == 0 {
                        geom.accent_lines.push(seg);
                    } else {
                        geom.primary_lines.push(seg);
                    }
                }
            }
        }

        OverlayKind::Modulor {
            steps,
            show_red_series,
            show_blue_series,
        } => {
            let n = (*steps).clamp(2, 10);
            // Border
            geom.primary_lines.push(tf.line(-hw, -hh, hw, -hh));
            geom.primary_lines.push(tf.line(hw, -hh, hw, hh));
            geom.primary_lines.push(tf.line(hw, hh, -hw, hh));
            geom.primary_lines.push(tf.line(-hw, hh, -hw, -hh));

            // Red series: geometric progression dividing by phi from top/left
            if *show_red_series {
                let mut ratio = 1.0 / PHI;
                for _ in 0..n {
                    let x = -hw + w * ratio;
                    let y = -hh + h * ratio;
                    geom.accent_colored_lines.push(tf.line(x, -hh, x, hh));
                    geom.accent_colored_lines.push(tf.line(-hw, y, hw, y));
                    ratio /= PHI;
                }
            }

            // Blue series: double-unit mirrored phi harmonic progression from bottom/right
            if *show_blue_series {
                let mut ratio = 1.0 / (PHI * 1.131_37); // Blue series offset ratio (~2 / phi^2)
                for _ in 0..n {
                    let x = hw - w * ratio;
                    let y = hh - h * ratio;
                    geom.blue_lines.push(tf.line(x, -hh, x, hh));
                    geom.blue_lines.push(tf.line(-hw, y, hw, y));
                    ratio /= PHI;
                }
            }
        }

        OverlayKind::GoldenRatio {
            show_phi_grid,
            show_spiral,
            flip_horizontal,
            flip_vertical,
        } => {
            geom.primary_lines.push(tf.line(-hw, -hh, hw, -hh));
            geom.primary_lines.push(tf.line(hw, -hh, hw, hh));
            geom.primary_lines.push(tf.line(hw, hh, -hw, hh));
            geom.primary_lines.push(tf.line(-hw, hh, -hw, -hh));

            if *show_phi_grid {
                // Phi grid ratios: 1 / (2 + 1/phi) = 0.381966 from each edge
                let r = 1.0 - (1.0 / PHI);
                let x1 = -hw + w * r;
                let x2 = hw - w * r;
                let y1 = -hh + h * r;
                let y2 = hh - h * r;
                geom.primary_lines.push(tf.line(x1, -hh, x1, hh));
                geom.primary_lines.push(tf.line(x2, -hh, x2, hh));
                geom.primary_lines.push(tf.line(-hw, y1, hw, y1));
                geom.primary_lines.push(tf.line(-hw, y2, hw, y2));
            }

            if *show_spiral {
                let pts = build_golden_spiral_points(
                    tf,
                    w,
                    h,
                    *flip_horizontal,
                    *flip_vertical,
                    7,
                );
                geom.polylines.push(PolylineGuide {
                    points: pts,
                    is_accent: true,
                });
            }
        }

        OverlayKind::DynamicSymmetry {
            show_rule_of_thirds,
            show_diagonals,
            show_reciprocals,
        } => {
            geom.primary_lines.push(tf.line(-hw, -hh, hw, -hh));
            geom.primary_lines.push(tf.line(hw, -hh, hw, hh));
            geom.primary_lines.push(tf.line(hw, hh, -hw, hh));
            geom.primary_lines.push(tf.line(-hw, hh, -hw, -hh));

            if *show_rule_of_thirds {
                let tx = w / 3.0;
                let ty = h / 3.0;
                geom.primary_lines.push(tf.line(-hw + tx, -hh, -hw + tx, hh));
                geom.primary_lines.push(tf.line(hw - tx, -hh, hw - tx, hh));
                geom.primary_lines.push(tf.line(-hw, -hh + ty, hw, -hh + ty));
                geom.primary_lines.push(tf.line(-hw, hh - ty, hw, hh - ty));
            }

            if *show_diagonals {
                // Baroque (bottom-left to top-right) and Sinister (top-left to bottom-right)
                geom.accent_lines.push(tf.line(-hw, hh, hw, -hh));
                geom.accent_lines.push(tf.line(-hw, -hh, hw, hh));
            }

            if *show_reciprocals {
                // From each corner, perpendicular to the opposite main diagonal. It
                // leaves through the longer side: top or bottom, or left or right
                // on a portrait page.
                let (rx, ry) = if w >= h { (h * h / w, h) } else { (w, w * w / h) };
                geom.accent_colored_lines.push(tf.line(-hw, -hh, -hw + rx, -hh + ry));
                geom.accent_colored_lines.push(tf.line(hw, -hh, hw - rx, -hh + ry));
                geom.accent_colored_lines.push(tf.line(-hw, hh, -hw + rx, hh - ry));
                geom.accent_colored_lines.push(tf.line(hw, hh, hw - rx, hh - ry));
            }
        }

        OverlayKind::IconKeylines {
            show_subgrid,
            show_safe_circle,
            show_keyline_rects,
            corner_radius_ratio,
        } => {
            let side = w.min(h);
            let half = side * 0.5;

            // Optional 12-division fine subgrid
            if *show_subgrid {
                let divs = 12;
                let step = side / (divs as f32);
                for i in 0..=divs {
                    let p = -half + (i as f32) * step;
                    geom.primary_lines.push(tf.line(p, -half, p, half));
                    geom.primary_lines.push(tf.line(-half, p, half, p));
                }
            }

            // Diagonals & medians
            geom.accent_lines.push(tf.line(-half, 0.0, half, 0.0));
            geom.accent_lines.push(tf.line(0.0, -half, 0.0, half));
            geom.accent_lines.push(tf.line(-half, -half, half, half));
            geom.accent_lines.push(tf.line(-half, half, half, -half));

            // Outer squircle / adaptive icon mask boundary (72/108 of full 108dp canvas)
            let mask_side = side * (72.0 / 108.0);
            let r_corner = mask_side * corner_radius_ratio.clamp(0.0, 0.5);
            geom.rounded_rects.push(RoundedRectGuide {
                cx: tf.center_x,
                cy: tf.center_y,
                width: mask_side,
                height: mask_side,
                corner_radius: r_corner,
                rotation_deg: tf.rotation_deg,
                is_accent: true,
            });

            // 66dp safe-zone circle (never clipped by HarmonyOS squircle or Android circle masks)
            if *show_safe_circle {
                geom.circles.push(CircleGuide {
                    cx: tf.center_x,
                    cy: tf.center_y,
                    radius: side * (33.0 / 108.0),
                    is_golden: true,
                });
                geom.circles.push(CircleGuide {
                    cx: tf.center_x,
                    cy: tf.center_y,
                    radius: side * (22.0 / 108.0),
                    is_golden: false,
                });
            }

            // Keyline square, portrait, and landscape rectangles (Material / HarmonyOS optical balance)
            if *show_keyline_rects {
                let sq = side * (52.0 / 108.0);
                let rect_long = side * (60.0 / 108.0);
                let rect_short = side * (44.0 / 108.0);
                let kr = side * (4.0 / 108.0);
                geom.rounded_rects.push(RoundedRectGuide {
                    cx: tf.center_x,
                    cy: tf.center_y,
                    width: sq,
                    height: sq,
                    corner_radius: kr,
                    rotation_deg: tf.rotation_deg,
                    is_accent: false,
                });
                geom.rounded_rects.push(RoundedRectGuide {
                    cx: tf.center_x,
                    cy: tf.center_y,
                    width: rect_long,
                    height: rect_short,
                    corner_radius: kr,
                    rotation_deg: tf.rotation_deg,
                    is_accent: false,
                });
                geom.rounded_rects.push(RoundedRectGuide {
                    cx: tf.center_x,
                    cy: tf.center_y,
                    width: rect_short,
                    height: rect_long,
                    corner_radius: kr,
                    rotation_deg: tf.rotation_deg,
                    is_accent: false,
                });
            }
        }

        OverlayKind::NuqtaProportional {
            nuqta_px,
            placing_angle_deg,
            alif_nuqtas,
            descender_nuqtas,
            line_gap_nuqtas,
            show_diamond_lattice,
            show_script_lines,
            show_alif_ruler,
            show_alif_circle,
            repeat_rows,
            kursi_slope_deg,
        } => {
            let s = nuqta_px.clamp(QALAM_LEAST, QALAM_MOST);
            let alpha_deg = placing_angle_deg.clamp(30.0, 75.0);
            let alpha = alpha_deg.to_radians();
            let (sin_a, cos_a) = alpha.sin_cos();

            // Vertical apex-to-apex span of a square nuqta dot of edge length `s` rotated by `alpha`
            let dot_h = s * (sin_a + cos_a);
            let alif_n = (*alif_nuqtas).clamp(3, 12);
            let desc_n = (*descender_nuqtas).clamp(1, 6);
            let gap_n = (*line_gap_nuqtas).clamp(1, 8);

            let alif_h = (alif_n as f32) * dot_h;
            let desc_h = (desc_n as f32) * dot_h;
            let band_pitch = ((alif_n + desc_n + gap_n) as f32) * dot_h;

            // Outer frame
            geom.primary_lines.push(tf.line(-hw, -hh, hw, -hh));
            geom.primary_lines.push(tf.line(hw, -hh, hw, hh));
            geom.primary_lines.push(tf.line(hw, hh, -hw, hh));
            geom.primary_lines.push(tf.line(-hw, hh, -hw, -hh));

            // 1. Diagonal Nuqta Diamond Lattice: two orthogonal families at angle -alpha and +(90 - alpha)
            if *show_diamond_lattice {
                // one spacing for both families, or the diamonds would not be square
                let cell = thinned(s, hw.hypot(hh), LATTICE_LINES);
                let slope_a = -sin_a / cos_a.max(1e-4); // y = slope_a * x + c
                let step_c_a = cell / cos_a.max(1e-4);
                let max_ca = hh + hw * slope_a.abs();
                let count_a = (max_ca / step_c_a).ceil() as i32;
                for k in -count_a..=count_a {
                    let c = (k as f32) * step_c_a;
                    if let Some((a, b)) = clip_line_to_rect(slope_a, c, hw, hh) {
                        geom.primary_lines.push(tf.line(a.0, a.1, b.0, b.1));
                    }
                }

                let slope_b = cos_a / sin_a.max(1e-4); // perpendicular family
                let step_c_b = cell / sin_a.max(1e-4);
                let max_cb = hh + hw * slope_b.abs();
                let count_b = (max_cb / step_c_b).ceil() as i32;
                for k in -count_b..=count_b {
                    let c = (k as f32) * step_c_b;
                    if let Some((a, b)) = clip_line_to_rect(slope_b, c, hw, hh) {
                        geom.primary_lines.push(tf.line(a.0, a.1, b.0, b.1));
                    }
                }
            }

            // Compute baseline Y coordinates (single centered band or repeated Mashq rows)
            let mut baselines = Vec::new();
            if *repeat_rows && band_pitch > 1.0 {
                let first_base = -hh + alif_h + dot_h * 0.5;
                let row = thinned(band_pitch, h, GUIDE_ROWS);
                let mut y = first_base;
                while y + desc_h <= hh + 0.5 {
                    baselines.push(y);
                    y += row;
                }
                if baselines.is_empty() {
                    baselines.push((alif_h - desc_h) * 0.5);
                }
            } else {
                // Center the [alif_h above, desc_h below] band vertically in the overlay box
                baselines.push((alif_h - desc_h) * 0.5);
            }

            for base_y in baselines {
                let alif_top_y = base_y - alif_h;
                let desc_bot_y = base_y + desc_h;

                // 2. Writing Baseline (Khatt al-Asas), Ascender (Alif), & Descender lines
                if *show_script_lines {
                    if base_y >= -hh && base_y <= hh {
                        geom.accent_colored_lines.push(tf.line(-hw, base_y, hw, base_y));
                    }
                    if alif_top_y >= -hh && alif_top_y <= hh {
                        geom.accent_lines.push(tf.line(-hw, alif_top_y, hw, alif_top_y));
                    }
                    if desc_bot_y >= -hh && desc_bot_y <= hh {
                        geom.primary_lines.push(tf.line(-hw, desc_bot_y, hw, desc_bot_y));
                    }
                }

                // 3. RTL Stacked Nuqta Reference Ruler Column (Mizan al-Nuqat) on right edge
                if *show_alif_ruler {
                    let ruler_x = hw - dot_h * 1.15;
                    let half_s = s * 0.5;
                    // Draw alif_n diamonds upward from baseline, plus desc_n diamonds downward
                    for i in 0..alif_n {
                        let cy_local = base_y - ((i as f32) + 0.5) * dot_h;
                        if cy_local - dot_h * 0.5 >= -hh && cy_local + dot_h * 0.5 <= hh {
                            geom.polylines.push(build_nuqta_diamond_polyline(
                                tf, ruler_x, cy_local, half_s, alpha, true,
                            ));
                        }
                    }
                    for j in 0..desc_n {
                        let cy_local = base_y + ((j as f32) + 0.5) * dot_h;
                        if cy_local - dot_h * 0.5 >= -hh && cy_local + dot_h * 0.5 <= hh {
                            geom.polylines.push(build_nuqta_diamond_polyline(
                                tf, ruler_x, cy_local, half_s, alpha, false,
                            ));
                        }
                    }
                }

                // 4. Ibn Muqla Proportional Alif-Diameter Circle
                if *show_alif_circle {
                    let radius = alif_h * 0.5;
                    let circle_cy_local = base_y - radius;
                    let (ccx, ccy) = tf.to_canvas(0.0, circle_cy_local);
                    geom.circles.push(CircleGuide {
                        cx: ccx,
                        cy: ccy,
                        radius,
                        is_golden: true,
                    });
                }

                // 5. Optional Nastaliq Sloped Kursi (الكرسي) descending word-seat guides (RTL downward-left)
                if kursi_slope_deg.abs() >= 0.5 {
                    let slope_rad = kursi_slope_deg.clamp(0.5, 25.0).to_radians();
                    let tan_s = slope_rad.tan().max(0.05);
                    let band_top = alif_top_y.max(-hh);
                    let band_bot = desc_bot_y.min(hh);
                    if band_bot > band_top + 2.0 {
                        let run = (band_bot - band_top) / tan_s;
                        let pitch_x = thinned((alif_h * 0.95).max(s * 3.0), w + run, ROW_SLANTS);
                        let mut anchor_x = hw;
                        while anchor_x >= -hw - run {
                            let x1 = anchor_x.clamp(-hw, hw);
                            let y1 = band_top + (anchor_x - x1) * tan_s;
                            let x2 = (anchor_x - run).clamp(-hw, hw);
                            let y2 = band_top + (anchor_x - x2) * tan_s;
                            if y1 >= band_top - 0.5 && y1 <= band_bot + 0.5
                                && y2 >= band_top - 0.5 && y2 <= band_bot + 0.5
                                && (x1 - x2).abs() > 1.0
                            {
                                geom.accent_colored_lines.push(tf.line(x1, y1, x2, y2));
                            }
                            anchor_x -= pitch_x;
                        }
                    }
                }
            }
        }

        OverlayKind::HarakatGuide {
            main_qalam_px,
            harakat_qalam_ratio,
            alif_nuqtas,
            descender_nuqtas,
            upper_band_nuqtas,
            lower_band_nuqtas,
            fatha_slant_deg,
            show_upper_band,
            show_lower_band,
            show_slant_guides,
            show_ratio_ruler,
            repeat_rows,
        } => {
            let s_main = main_qalam_px.clamp(QALAM_LEAST, QALAM_MOST);
            let ratio = harakat_qalam_ratio.clamp(0.25, 0.75);
            let s_harakat = s_main * ratio;
            let dot_h = s_main * SQRT_2;
            let h_dot_h = s_harakat * SQRT_2;

            let alif_n = (*alif_nuqtas).clamp(3, 12);
            let desc_n = (*descender_nuqtas).clamp(1, 6);
            let up_h = upper_band_nuqtas.clamp(1.0, 4.0) * dot_h;
            let lo_h = lower_band_nuqtas.clamp(1.0, 4.0) * dot_h;
            let alif_h = (alif_n as f32) * dot_h;
            let desc_h = (desc_n as f32) * dot_h;
            let band_pitch = alif_h + desc_h + up_h + lo_h;

            let mut baselines = Vec::new();
            if *repeat_rows && band_pitch > 1.0 {
                let row = thinned(band_pitch, h, GUIDE_ROWS);
                let mut y = -hh + alif_h + up_h * 0.5;
                while y + desc_h <= hh + 0.5 {
                    baselines.push(y);
                    y += row;
                }
                if baselines.is_empty() {
                    baselines.push((alif_h - desc_h) * 0.5);
                }
            } else {
                baselines.push((alif_h - desc_h) * 0.5);
            }

            let slant_rad = fatha_slant_deg.clamp(25.0, 60.0).to_radians();
            let tan_slant = slant_rad.tan().max(0.2);
            let slant_step_x = thinned((s_main * 2.2).max(24.0), w, ROW_SLANTS);

            for base_y in baselines {
                let alif_top_y = base_y - alif_h;
                let upper_top = (alif_top_y - up_h * 0.40).max(-hh);
                let upper_mid = (alif_top_y + up_h * 0.25).clamp(-hh, hh);
                let upper_bot = (alif_top_y + up_h * 0.85).clamp(-hh, hh);
                let lower_top = (base_y + dot_h * 0.45).clamp(-hh, hh);
                let lower_bot = (base_y + desc_h + lo_h * 0.35).min(hh);

                // A band pushed off the guide is not drawn, so it has no lines either.
                if *show_upper_band && upper_bot > upper_top + 2.0 {
                    geom.accent_colored_lines.push(tf.line(-hw, upper_top, hw, upper_top));
                    geom.primary_lines.push(tf.line(-hw, upper_mid, hw, upper_mid));
                    geom.accent_colored_lines.push(tf.line(-hw, upper_bot, hw, upper_bot));

                    if *show_slant_guides {
                        let band_h = upper_bot - upper_top;
                        let dx = band_h / tan_slant;
                        let mut x = -hw;
                        while x <= hw + dx {
                            let x1 = x.clamp(-hw, hw);
                            let x2 = (x - dx).clamp(-hw, hw);
                            if (x1 - x2).abs() > 1.0 {
                                // Cut at a side edge, not bent towards it.
                                let y1 = upper_top + (x - x1) * tan_slant;
                                let y2 = upper_top + (x - x2) * tan_slant;
                                geom.primary_lines.push(tf.line(x1, y1, x2, y2));
                            }
                            x += slant_step_x;
                        }
                    }
                }

                if *show_lower_band && lower_bot > lower_top + 2.0 {
                    geom.accent_colored_lines.push(tf.line(-hw, lower_top, hw, lower_top));
                    geom.accent_colored_lines.push(tf.line(-hw, lower_bot, hw, lower_bot));

                    if *show_slant_guides {
                        let band_h = lower_bot - lower_top;
                        let dx = band_h / tan_slant;
                        let mut x = -hw;
                        while x <= hw + dx {
                            let x1 = x.clamp(-hw, hw);
                            let x2 = (x - dx).clamp(-hw, hw);
                            if (x1 - x2).abs() > 1.0 {
                                // Cut at a side edge, not bent towards it.
                                let y1 = lower_top + (x - x1) * tan_slant;
                                let y2 = lower_top + (x - x2) * tan_slant;
                                geom.primary_lines.push(tf.line(x1, y1, x2, y2));
                            }
                            x += slant_step_x;
                        }
                    }
                }

                if *show_ratio_ruler {
                    let alpha45 = std::f32::consts::FRAC_PI_4;
                    let main_x = hw - dot_h * 2.4;
                    let sub_x = hw - dot_h * 1.1;
                    let cy_ref = (upper_top + upper_bot) * 0.5;
                    geom.polylines.push(build_nuqta_diamond_polyline(
                        tf, main_x, cy_ref, s_main * 0.5, alpha45, false,
                    ));
                    geom.polylines.push(build_nuqta_diamond_polyline(
                        tf, sub_x, cy_ref - h_dot_h * 0.5, s_harakat * 0.5, alpha45, true,
                    ));
                    geom.polylines.push(build_nuqta_diamond_polyline(
                        tf, sub_x, cy_ref + h_dot_h * 0.5, s_harakat * 0.5, alpha45, true,
                    ));
                }
            }
        }

        OverlayKind::CalligraphyLawha {
            outer_margin_ratio,
            jadwal_gap_px,
            show_shamsa_medallion,
            shamsa_radius_ratio,
            show_corner_ticks,
        } => {
            let min_edge = w.min(h);
            let margin = min_edge * outer_margin_ratio.clamp(0.0, 0.42);
            let gap = jadwal_gap_px.clamp(4.0, 64.0);

            // Outer sheet edge
            geom.primary_lines.push(tf.line(-hw, -hh, hw, -hh));
            geom.primary_lines.push(tf.line(hw, -hh, hw, hh));
            geom.primary_lines.push(tf.line(hw, hh, -hw, hh));
            geom.primary_lines.push(tf.line(-hw, hh, -hw, -hh));

            // Double-line Jadwal border (outer + inner)
            let ox = (hw - margin).max(12.0);
            let oy = (hh - margin).max(12.0);
            geom.accent_colored_lines.push(tf.line(-ox, -oy, ox, -oy));
            geom.accent_colored_lines.push(tf.line(ox, -oy, ox, oy));
            geom.accent_colored_lines.push(tf.line(ox, oy, -ox, oy));
            geom.accent_colored_lines.push(tf.line(-ox, oy, -ox, -oy));

            let ix = (ox - gap).max(8.0);
            let iy = (oy - gap).max(8.0);
            geom.accent_colored_lines.push(tf.line(-ix, -iy, ix, -iy));
            geom.accent_colored_lines.push(tf.line(ix, -iy, ix, iy));
            geom.accent_colored_lines.push(tf.line(ix, iy, -ix, iy));
            geom.accent_colored_lines.push(tf.line(-ix, iy, -ix, -iy));

            // Center symmetry crosshairs inside the Lawha mat
            geom.primary_lines.push(tf.line(-ix, 0.0, ix, 0.0));
            geom.primary_lines.push(tf.line(0.0, -iy, 0.0, iy));

            if *show_corner_ticks {
                let tick = gap * 1.4;
                for (sx, sy) in [(-1.0f32, -1.0f32), (1.0, -1.0), (1.0, 1.0), (-1.0, 1.0)] {
                    geom.primary_lines.push(tf.line(sx * ox, sy * oy, sx * (ox - tick), sy * (oy - tick)));
                    geom.polylines.push(build_nuqta_diamond_polyline(
                        tf,
                        sx * (ox - gap * 0.5),
                        sy * (oy - gap * 0.5),
                        gap * 0.28,
                        std::f32::consts::FRAC_PI_4,
                        true,
                    ));
                }
            }

            if *show_shamsa_medallion {
                let r = (iy * 2.0) * shamsa_radius_ratio.clamp(0.15, 0.48);
                geom.circles.push(CircleGuide {
                    cx: tf.center_x,
                    cy: tf.center_y,
                    radius: r,
                    is_golden: true,
                });
                geom.circles.push(CircleGuide {
                    cx: tf.center_x,
                    cy: tf.center_y,
                    radius: r * (1.0 / PHI),
                    is_golden: false,
                });
            }
        }
    }

    geom
}

/// Snaps a stylus point against EVERY visible, snap-enabled layer in the overlay stack,
/// returning the closest snapped point across lines, circles, and construction guides.
pub fn snap_point_stack(stack: &OverlayStack, x: f32, y: f32) -> (f32, f32) {
    let mut best_dist = f32::INFINITY;
    let mut best_pt = (x, y);

    for layer in &stack.layers {
        if !layer.visible || !layer.snap_enabled || layer.snap_radius_px <= 0.0 {
            continue;
        }
        let candidate = snap_single_layer(layer, x, y);
        let d = (candidate.0 - x).hypot(candidate.1 - y);
        if d > 1e-6 && d <= layer.snap_radius_px && d < best_dist {
            best_dist = d;
            best_pt = candidate;
        }
    }

    best_pt
}

fn snap_single_layer(layer: &OverlayLayer, x: f32, y: f32) -> (f32, f32) {
    // Fast exact analytic snap for LogoConstruction
    if let OverlayKind::LogoConstruction {
        divisions,
        show_construction_circles,
        show_golden_circle,
    } = layer.kind
    {
        let cfg = LogoGridConfig {
            divisions,
            show_construction_circles,
            show_golden_circle,
            center_x: layer.transform.center_x,
            center_y: layer.transform.center_y,
            side_px: layer.transform.width_px.min(layer.transform.height_px),
            rotation_deg: layer.transform.rotation_deg,
            snap_enabled: true,
            snap_radius_px: layer.snap_radius_px,
            ..Default::default()
        };
        return snap_point(&cfg, x, y);
    }

    // Generic segment + circle snap for all other stackable overlays
    let geom = generate_layer_geometry(layer);
    let mut best_dist = layer.snap_radius_px;
    let mut best = (x, y);

    for seg in geom.lines() {
        let (px, py, dist) = project_point_to_segment(x, y, *seg);
        if dist < best_dist {
            best_dist = dist;
            best = (px, py);
        }
    }

    for r in &geom.rounded_rects {
        let (px, py) = r.closest(x, y);
        let dist = (px - x).hypot(py - y);
        if dist < best_dist {
            best_dist = dist;
            best = (px, py);
        }
    }

    for c in &geom.circles {
        let dx = x - c.cx;
        let dy = y - c.cy;
        let r = dx.hypot(dy);
        if r > 1e-4 {
            let d = (r - c.radius).abs();
            if d < best_dist {
                let s = c.radius / r;
                best_dist = d;
                best = (c.cx + dx * s, c.cy + dy * s);
            }
        }
    }

    best
}

/// The Modulor's blue series, as `GridOverlayStack.kt` draws it.
const MODULOR_BLUE: &str = "#5FA8FF";

/// How far the shown grids with a bleed reach past the page, whole px (none has one: 0).
fn bleed_past(stack: &OverlayStack, canvas_w: u32, canvas_h: u32) -> u32 {
    let (w, h) = (canvas_w as f32, canvas_h as f32);
    let past = |tf: &OverlayTransform, half_w: f32, half_h: f32| {
        ((tf.center_x - w / 2.0).abs() + half_w - w / 2.0).max((tf.center_y - h / 2.0).abs() + half_h - h / 2.0)
    };
    let shown = || stack.layers.iter().filter(|l| l.visible).map(|l| &l.transform);
    // (a grid past the page only for being turned has none: it ends at the page, as on the canvas)
    if !shown().any(|tf| past(tf, tf.width_px / 2.0, tf.height_px / 2.0) > 0.5) {
        return 0;
    }
    shown()
        .map(|tf| {
            let (sin, cos) = tf.rotation_deg.to_radians().sin_cos();
            let (half_w, half_h) = (tf.width_px / 2.0, tf.height_px / 2.0);
            past(tf, half_w * cos.abs() + half_h * sin.abs(), half_w * sin.abs() + half_h * cos.abs())
        })
        .fold(0.0, f32::max)
        .ceil() as u32
}

/// Exports all visible layers in the overlay stack into a single multi-group SVG file: the page,
/// and round it the grids' bleed where one has any (the page's corner stays at 0, 0).
pub fn export_stack_svg(stack: &OverlayStack, canvas_w: u32, canvas_h: u32) -> String {
    let mut svg = String::with_capacity(8192);
    let past = bleed_past(stack, canvas_w, canvas_h);
    let (wide, high) = (canvas_w + 2 * past, canvas_h + 2 * past);
    let corner = -i64::from(past);
    svg.push_str(&format!(
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n\
<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"{wide}\" height=\"{high}\" viewBox=\"{corner} {corner} {wide} {high}\">\n\
  <title>ProKhat Multi-Overlay Grid Stack ({} layers)</title>\n",
        stack.layers.iter().filter(|l| l.visible).count()
    ));

    for (idx, layer) in stack.layers.iter().enumerate() {
        if !layer.visible {
            continue;
        }
        let geom = generate_layer_geometry(layer);
        let main_hex = rgba_to_hex(layer.style.color_rgba);
        let accent_hex = rgba_to_hex(layer.style.accent_rgba);
        let sw = layer.style.stroke_width_px.clamp(0.5, 16.0);
        let op = layer.style.opacity.clamp(0.05, 1.0);
        let accent_op = (op * 1.45).min(1.0);
        let safe_id = sanitize_svg_id(&format!("overlay-{idx}-{}", layer.id));

        svg.push_str(&format!("  <g id=\"{safe_id}\" fill=\"none\">\n"));

        for (lines, col, opacity, width) in [
            (&geom.primary_lines, main_hex.as_str(), op, sw),
            (&geom.accent_lines, main_hex.as_str(), accent_op, sw * 1.25),
            (&geom.accent_colored_lines, accent_hex.as_str(), accent_op, sw * 1.25),
            (&geom.blue_lines, MODULOR_BLUE, accent_op, sw * 1.25),
        ] {
            if lines.is_empty() {
                continue;
            }
            svg.push_str(&format!(
                "    <g stroke=\"{col}\" stroke-opacity=\"{opacity:.3}\" stroke-width=\"{width:.2}\">\n"
            ));
            for l in lines {
                svg.push_str(&format!(
                    "      <line x1=\"{:.2}\" y1=\"{:.2}\" x2=\"{:.2}\" y2=\"{:.2}\" />\n",
                    l.x1, l.y1, l.x2, l.y2
                ));
            }
            svg.push_str("    </g>\n");
        }

        for c in &geom.circles {
            let (col, dash) = if c.is_golden {
                (&accent_hex, " stroke-dasharray=\"10 6\"")
            } else {
                (&main_hex, "")
            };
            svg.push_str(&format!(
                "    <circle cx=\"{:.2}\" cy=\"{:.2}\" r=\"{:.2}\" stroke=\"{col}\" stroke-opacity=\"{accent_op:.3}\" stroke-width=\"{:.2}\"{dash} />\n",
                c.cx,
                c.cy,
                c.radius,
                sw * 1.25
            ));
        }

        for rr in &geom.rounded_rects {
            let col = if rr.is_accent { &accent_hex } else { &main_hex };
            let x = -rr.width * 0.5;
            let y = -rr.height * 0.5;
            svg.push_str(&format!(
                "    <rect x=\"{x:.2}\" y=\"{y:.2}\" width=\"{:.2}\" height=\"{:.2}\" rx=\"{:.2}\" ry=\"{:.2}\" transform=\"translate({:.2} {:.2}) rotate({:.2})\" stroke=\"{col}\" stroke-opacity=\"{accent_op:.3}\" stroke-width=\"{:.2}\" />\n",
                rr.width, rr.height, rr.corner_radius, rr.corner_radius, rr.cx, rr.cy, rr.rotation_deg, sw * 1.2
            ));
        }

        for pl in &geom.polylines {
            if pl.points.len() < 2 {
                continue;
            }
            let col = if pl.is_accent { &accent_hex } else { &main_hex };
            let pts: String = pl
                .points
                .iter()
                .map(|(px, py)| format!("{px:.2},{py:.2}"))
                .collect::<Vec<_>>()
                .join(" ");
            svg.push_str(&format!(
                "    <polyline points=\"{pts}\" stroke=\"{col}\" stroke-opacity=\"{accent_op:.3}\" stroke-width=\"{:.2}\" />\n",
                sw * 1.3
            ));
        }

        svg.push_str("  </g>\n");
    }

    svg.push_str("</svg>\n");
    svg
}


/// Exports a client-ready Brand Guidelines / Calligraphy Specification Sheet SVG
/// pairing a deep studio header bar, optional embedded artwork data-URI, and the full vector grid stack.
pub fn export_spec_sheet_svg(
    stack: &OverlayStack,
    canvas_w: u32,
    canvas_h: u32,
    project_title: &str,
    background_hex: &str,
    artwork_png_base64: Option<&str>,
) -> String {
    let footer_h = 110u32;
    let total_h = canvas_h + footer_h;
    let active_names: Vec<&str> = stack
        .layers
        .iter()
        .filter(|l| l.visible)
        .map(|l| l.name.as_str())
        .collect();
    let summary = if active_names.is_empty() {
        "No active overlays".to_owned()
    } else {
        active_names.join("  •  ")
    };

    // Strip outer <svg> wrapper from export_stack_svg to nest cleanly inside spec sheet
    let inner_stack = export_stack_svg(stack, canvas_w, canvas_h);
    let inner_body = inner_stack
        .find('\n')
        .and_then(|_| inner_stack.find("<title>"))
        .and_then(|t_idx| inner_stack[t_idx..].find('\n').map(|nl| t_idx + nl + 1))
        .and_then(|start| inner_stack.rfind("</svg>").map(|end| &inner_stack[start..end]))
        .unwrap_or("");

    let mut out = String::with_capacity(inner_body.len() + 2048);
    out.push_str(&format!(
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n\
<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"{canvas_w}\" height=\"{total_h}\" viewBox=\"0 0 {canvas_w} {total_h}\">\n\
  <title>ProKhat Spec Sheet — {project_title}</title>\n\
  <rect x=\"0\" y=\"0\" width=\"{canvas_w}\" height=\"{canvas_h}\" fill=\"{background_hex}\" />\n"
    ));

    if let Some(b64) = artwork_png_base64 {
        if !b64.is_empty() {
            out.push_str(&format!(
                "  <image x=\"0\" y=\"0\" width=\"{canvas_w}\" height=\"{canvas_h}\" href=\"data:image/png;base64,{b64}\" preserveAspectRatio=\"xMidYMid meet\" />\n"
            ));
        }
    }

    out.push_str("  <g id=\"prokhat-overlay-stack\">\n");
    out.push_str(inner_body);
    out.push_str("  </g>\n");

    // Architectural Specification Footer Bar
    let fy = canvas_h;
    out.push_str(&format!(
        "  <g id=\"spec-footer\">\n\
    <rect x=\"0\" y=\"{fy}\" width=\"{canvas_w}\" height=\"{footer_h}\" fill=\"#191D35\" />\n\
    <line x1=\"0\" y1=\"{fy}\" x2=\"{canvas_w}\" y2=\"{fy}\" stroke=\"#DF8856\" stroke-width=\"3\" />\n\
    <text x=\"48\" y=\"{}\" fill=\"#F6EBD6\" font-family=\"sans-serif\" font-size=\"28\" font-weight=\"600\">{project_title}</text>\n\
    <text x=\"48\" y=\"{}\" fill=\"#DF8856\" font-family=\"sans-serif\" font-size=\"18\">ProKhat Studio Spec  •  {canvas_w} × {canvas_h} px  •  {summary}</text>\n\
  </g>\n\
</svg>\n",
        fy + 46,
        fy + 82
    ));
    out
}

/// Builds a closed 5-point diamond polyline representing one Qalam nuqta of edge `2 * half_s`
/// rotated by `alpha_rad` (placing angle) around local `(cx, cy)`.
fn build_nuqta_diamond_polyline(
    tf: &OverlayTransform,
    cx: f32,
    cy: f32,
    half_s: f32,
    alpha_rad: f32,
    is_accent: bool,
) -> PolylineGuide {
    let (sin_a, cos_a) = alpha_rad.sin_cos();
    let corners = [
        (-half_s, -half_s),
        (half_s, -half_s),
        (half_s, half_s),
        (-half_s, half_s),
        (-half_s, -half_s),
    ];
    let points = corners
        .into_iter()
        .map(|(px, py)| {
            let rx = cx + px * cos_a - py * sin_a;
            let ry = cy + px * sin_a + py * cos_a;
            tf.to_canvas(rx, ry)
        })
        .collect();
    PolylineGuide { points, is_accent }
}

/// Clips `y = slope * x + intercept` against `[-hw..hw] x [-hh..hh]`.
fn clip_line_to_rect(slope: f32, intercept: f32, hw: f32, hh: f32) -> Option<((f32, f32), (f32, f32))> {
    // Clipped along x, so a line through a corner is neither lost nor counted twice.
    let (mut from, mut to) = (-hw, hw);
    if slope.abs() > 1e-5 {
        let (a, b) = ((-hh - intercept) / slope, (hh - intercept) / slope);
        from = from.max(a.min(b));
        to = to.min(a.max(b));
    } else if intercept.abs() > hh {
        return None;
    }
    if to - from < 1e-3 {
        return None;
    }
    let at = |x: f32| (x, (slope * x + intercept).clamp(-hh, hh));
    Some((at(from), at(to)))
}

/// Approximates a classic quarter-circle Fibonacci Golden Spiral inside the rectangle.
fn build_golden_spiral_points(
    tf: &OverlayTransform,
    w: f32,
    h: f32,
    flip_h: bool,
    flip_v: bool,
    quarter_turns: usize,
) -> Vec<(f32, f32)> {
    // The first square is cut from the width. On a portrait page the spiral is
    // laid out on its side, then mirrored about the diagonal.
    let portrait = h > w;
    let (mut rw, mut rh) = if portrait { (h, w) } else { (w, h) };
    let mut x0 = -rw * 0.5;
    let mut y0 = -rh * 0.5;
    let mut end = None;
    let mut pts = Vec::with_capacity(quarter_turns * 16 + 1);

    let map_pt = |lx: f32, ly: f32| -> (f32, f32) {
        let (lx, ly) = if portrait { (ly, lx) } else { (lx, ly) };
        let fx = if flip_h { -lx } else { lx };
        let fy = if flip_v { -ly } else { ly };
        tf.to_canvas(fx, fy)
    };

    for step in 0..quarter_turns {
        let sq = rw.min(rh);
        if sq < 2.0 {
            break;
        }
        // Quarter-circle arc center and start angle for each clockwise turn
        let (cx, cy, start_angle) = match step % 4 {
            0 => {
                // Square on left
                let c = (x0 + sq, y0 + sq);
                x0 += sq;
                rw -= sq;
                (c.0, c.1, std::f32::consts::PI)
            }
            1 => {
                // Square on top
                let c = (x0, y0 + sq);
                y0 += sq;
                rh -= sq;
                (c.0, c.1, -FRAC_PI_2)
            }
            2 => {
                // Square on right
                let c = (x0 + rw - sq, y0);
                rw -= sq;
                (c.0, c.1, 0.0)
            }
            _ => {
                // Square on bottom
                let c = (x0 + sq, y0 + rh - sq);
                rh -= sq;
                (c.0, c.1, FRAC_PI_2)
            }
        };

        // Squares cut from a page of other proportions stop meeting: the spiral ends there.
        let at = |a: f32| (cx + sq * a.cos(), cy + sq * a.sin());
        let start = at(start_angle);
        if end.is_some_and(|e: (f32, f32)| (e.0 - start.0).hypot(e.1 - start.1) > 0.5) {
            break;
        }
        end = Some(at(start_angle + FRAC_PI_2));

        let segs = 16;
        for i in 0..=segs {
            if step > 0 && i == 0 {
                continue;
            }
            let a = start_angle + FRAC_PI_2 * (i as f32 / segs as f32);
            let (lx, ly) = at(a);
            pts.push(map_pt(lx, ly));
        }
    }

    // Fallback diagonal if box was degenerate
    if pts.is_empty() {
        pts.push(map_pt(x0, y0));
        pts.push(map_pt(-x0, -y0));
    }
    let _ = (FRAC_1_SQRT_2, SQRT_2);
    pts
}

fn project_point_to_segment(px: f32, py: f32, s: LineSegment) -> (f32, f32, f32) {
    let vx = s.x2 - s.x1;
    let vy = s.y2 - s.y1;
    let len_sq = vx * vx + vy * vy;
    if len_sq < 1e-6 {
        return (s.x1, s.y1, (px - s.x1).hypot(py - s.y1));
    }
    let t = (((px - s.x1) * vx + (py - s.y1) * vy) / len_sq).clamp(0.0, 1.0);
    let proj_x = s.x1 + t * vx;
    let proj_y = s.y1 + t * vy;
    (proj_x, proj_y, (px - proj_x).hypot(py - proj_y))
}

fn rgba_to_hex(c: [u8; 4]) -> String {
    format!("#{:02X}{:02X}{:02X}", c[0], c[1], c[2])
}

fn sanitize_svg_id(raw: &str) -> String {
    raw.chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '-' || c == '_' { c } else { '-' })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn construction_plates_keep_ids_proportions_and_bounds() {
        assert_eq!(plates().len(), 47);
        let lattice = &plates()[46];
        assert_eq!((lattice.lines.len(), lattice.circles.len()), (120, 50));
        // The EPS clipping rectangle applies to straight lines only.
        assert!(lattice.lines.iter().flatten().all(|n| n.abs() < 2820));
        assert!(lattice.circles.iter().any(|c| c[0].abs()+c[2] > 4980));
        for (i, plate) in plates().iter().enumerate() {
            assert_eq!(plate.id as usize, i + 1);
            assert!(!plate.lines.is_empty() || !plate.circles.is_empty());
            assert!(plate.lines.iter().flatten().all(|v| v.abs() <= 5000));
            assert!(plate.circles.iter().all(|c| c[2] > 0 && c[2] <= 5000));
        }
        let mut layer = OverlayLayer {
            id: "test".into(), name: "Test".into(), visible: true, locked: true,
            snap_enabled: true, snap_radius_px: 8., style: OverlayStyle::default(),
            transform: OverlayTransform { center_x: 500., center_y: 350., width_px: 1000.,
                height_px: 1000., rotation_deg: 90. },
            kind: serde_json::from_str(r#"{"type":"construction_plate","plate_id":1}"#).unwrap(),
        };
        let g = generate_layer_geometry(&layer);
        assert_eq!(g.circles.len(), 5);
        assert_eq!(g.primary_lines.len(), 6);
        assert!((g.circles[0].radius - 78.7).abs() < 0.01);
        assert!((g.primary_lines[0].x1 - g.primary_lines[0].x2).abs() < 0.01);
        layer.kind = OverlayKind::ConstructionPlate { plate_id: 0 };
        assert!(generate_layer_geometry(&layer).primary_lines.is_empty());
    }

    fn test_layer(w: f32, h: f32, kind: OverlayKind) -> OverlayLayer {
        OverlayLayer {
            id: "t".into(), name: "T".into(), visible: true, locked: true,
            snap_enabled: true, snap_radius_px: 8., style: OverlayStyle::default(),
            transform: OverlayTransform { center_x: 0., center_y: 0., width_px: w,
                height_px: h, rotation_deg: 0. },
            kind,
        }
    }

    #[test]
    fn harakat_slants_keep_their_angle_at_the_page_edges() {
        let harakat = |slants| OverlayKind::HarakatGuide {
            main_qalam_px: 42., harakat_qalam_ratio: 0.38, alif_nuqtas: 7, descender_nuqtas: 3,
            upper_band_nuqtas: 2.5, lower_band_nuqtas: 2., fatha_slant_deg: 38.,
            show_upper_band: true, show_lower_band: true, show_slant_guides: slants,
            show_ratio_ruler: false, repeat_rows: false,
        };
        let g = generate_layer_geometry(&test_layer(1000., 1400., harakat(true)));
        let slants: Vec<_> = g.primary_lines.iter().filter(|l| l.y1 != l.y2).collect();
        assert!(slants.len() > 20);
        // Some guides must still start or end on a side edge.
        assert!(slants.iter().any(|l| l.x1 == 500.));
        assert!(slants.iter().any(|l| l.x2 == -500.));
        for l in slants {
            let deg = (l.y2 - l.y1).atan2(l.x1 - l.x2).to_degrees();
            assert!((deg - 38.).abs() < 0.1, "{deg} in {l:?}");
        }
        let plain = generate_layer_geometry(&test_layer(1000., 1400., harakat(false)));
        assert!(plain.primary_lines.iter().all(|l| l.y1 == l.y2));
    }

    #[test]
    fn a_harakat_band_off_the_guide_has_no_lines() {
        let harakat = |main, alif| OverlayKind::HarakatGuide {
            main_qalam_px: main, harakat_qalam_ratio: 0.38, alif_nuqtas: alif, descender_nuqtas: 3,
            upper_band_nuqtas: 2.5, lower_band_nuqtas: 2., fatha_slant_deg: 38.,
            show_upper_band: true, show_lower_band: true, show_slant_guides: false,
            show_ratio_ruler: false, repeat_rows: false,
        };
        let bands = |main, alif| {
            generate_layer_geometry(&test_layer(907.2, 907.2, harakat(main, alif))).lines().count()
        };
        assert_eq!(bands(42., 7), 5);
        // The upper band is above the guide, then the lower one is below it too.
        assert_eq!(bands(120., 7), 2);
        assert_eq!(bands(120., 12), 0);
    }

    #[test]
    fn exported_lines_keep_the_colours_drawn() {
        let mut layer = test_layer(1000., 800., OverlayKind::Modulor {
            steps: 4, show_red_series: true, show_blue_series: true,
        });
        layer.style.color_rgba = [10, 20, 30, 255];
        layer.style.accent_rgba = [200, 100, 50, 255];
        let count = |layer: &OverlayLayer, col: &str| {
            let svg = export_stack_svg(&OverlayStack { layers: vec![layer.clone()] }, 1000, 800);
            svg.split("<g ").filter(|g| g.starts_with(&format!("stroke=\"{col}\"")))
                .map(|g| g.matches("<line ").count()).sum::<usize>()
        };
        let (line, accent) = ("#0A141E", "#C86432");
        assert_eq!([line, accent, MODULOR_BLUE].map(|c| count(&layer, c)), [4, 8, 8]);
        layer.kind = OverlayKind::CalligraphyLawha {
            outer_margin_ratio: 0.12, jadwal_gap_px: 18., show_shamsa_medallion: false,
            shamsa_radius_ratio: 0.36, show_corner_ticks: false,
        };
        assert_eq!([line, accent, MODULOR_BLUE].map(|c| count(&layer, c)), [6, 8, 0]);
        // Whatever its colour, a line is still magnetic: the first red one is at x = 118.
        layer.kind = OverlayKind::Modulor { steps: 2, show_red_series: true, show_blue_series: false };
        let (x, _) = snap_single_layer(&layer, 121., 20.);
        assert!((x - 118.03).abs() < 0.1, "{x}");
    }

    #[test]
    fn a_portrait_golden_spiral_is_the_landscape_one_on_its_side() {
        let spiral = |w, h| generate_layer_geometry(&test_layer(w, h, OverlayKind::GoldenRatio {
            show_phi_grid: false, show_spiral: true, flip_horizontal: false, flip_vertical: false,
        })).polylines.remove(0).points;
        let (wide, tall) = (spiral(1618., 1000.), spiral(1000., 1618.));
        assert_eq!(wide.len(), 7 * 16 + 1);
        assert_eq!(tall.len(), wide.len());
        for (a, b) in wide.iter().zip(&tall) {
            assert!((a.0 - b.1).abs() < 0.01 && (a.1 - b.0).abs() < 0.01, "{a:?} {b:?}");
        }
        assert!(tall.iter().all(|p| p.0.abs() <= 500.1 && p.1.abs() <= 809.1));
        // Of any proportions it is one line, its steps never longer than its largest arc's.
        for (w, h) in [(918., 1632.), (1632., 918.), (1000., 1500.), (1000., 1333.), (1000., 1990.), (1000., 1000.)] {
            let points = spiral(w, h);
            assert!(points.len() >= 17);
            for pair in points.windows(2) {
                let step = (pair[0].0 - pair[1].0).hypot(pair[0].1 - pair[1].1);
                assert!(step < 100., "{w}x{h}: {step} between {pair:?}");
            }
        }
        assert_eq!(spiral(1080., 1920.).len(), 3 * 16 + 1);
    }

    #[test]
    fn a_line_past_a_corner_is_whole() {
        // 2048 page, 24 px at 54 degrees, line 10.
        let (sin, cos) = 54f32.to_radians().sin_cos();
        let (hw, hh) = (2048. * 0.45, 2048. * 0.42);
        for k in [-10., 10.] {
            let (a, b) = clip_line_to_rect(-sin / cos, k * 24. / cos, hw, hh).unwrap();
            assert!((a.0 - b.0).hypot(a.1 - b.1) > 2100.);
        }
        assert!(clip_line_to_rect(1., 2001., 1000., 1000.).is_none());
        assert!(clip_line_to_rect(0., 1001., 1000., 1000.).is_none());
        assert_eq!(clip_line_to_rect(1., 0., 1000., 1000.), Some(((-1000., -1000.), (1000., 1000.))));
    }

    #[test]
    fn reciprocals_cross_the_main_diagonals_at_right_angles() {
        for (w, h) in [(1600., 900.), (900., 1600.), (1000., 1000.)] {
            let g = generate_layer_geometry(&test_layer(w, h, OverlayKind::DynamicSymmetry {
                show_rule_of_thirds: false, show_diagonals: true, show_reciprocals: true,
            }));
            let (main, cross) = (&g.accent_lines, &g.accent_colored_lines);
            assert_eq!(main.len(), 2);
            assert_eq!(cross.len(), 4);
            for l in cross {
                assert!([l.x1, l.x2].iter().all(|x| x.abs() <= w / 2. + 0.01));
                assert!([l.y1, l.y2].iter().all(|y| y.abs() <= h / 2. + 0.01));
                let (x, y) = (l.x2 - l.x1, l.y2 - l.y1);
                let square = main.iter().any(|m| {
                    let (u, v) = (m.x2 - m.x1, m.y2 - m.y1);
                    ((x * u + y * v) / (x.hypot(y) * u.hypot(v))).abs() < 0.001
                });
                assert!(square, "{w}x{h}: {l:?}");
            }
        }
    }

    #[test]
    fn rounded_rect_projection_follows_sides_corners_and_rotation() {
        let near = |a: (f32, f32), b: (f32, f32)| (a.0 - b.0).hypot(a.1 - b.1) < 0.01;
        let mut r = RoundedRectGuide { cx: 0., cy: 0., width: 200., height: 100.,
            corner_radius: 20., rotation_deg: 0., is_accent: false };
        assert!(near(r.closest(30., 55.), (30., 50.)));
        assert!(near(r.closest(30., 45.), (30., 50.)));
        assert!(near(r.closest(-93., 10.), (-100., 10.)));
        // The corner is an arc about (80, 30), from both sides.
        let c = 20. / 2f32.sqrt();
        assert!(near(r.closest(100., 50.), (80. + c, 30. + c)));
        assert!(near(r.closest(90., 40.), (80. + c, 30. + c)));
        r.rotation_deg = 90.;
        r.cx = 500.;
        assert!(near(r.closest(445., 30.), (450., 30.)));
        // The centre and a sharp corner still give a point on the outline.
        r = RoundedRectGuide { cx: 0., corner_radius: 0., rotation_deg: 0., ..r };
        assert!(near(r.closest(104., 53.), (100., 50.)));
        let (x, y) = r.closest(0., 0.);
        assert!(x.abs() < 0.01 && (y.abs() - 50.).abs() < 0.01);
    }

    #[test]
    fn generates_all_stackable_overlay_types() {
        let presets = OverlayStack::built_in_presets(2880.0, 1920.0);
        assert_eq!(presets.len(), 9);

        let all_kinds = [
            OverlayKind::ConstructionPlate { plate_id: 46 },
            OverlayKind::LogoConstruction {
                divisions: 12,
                show_construction_circles: true,
                show_golden_circle: true,
            },
            OverlayKind::Modular {
                columns: 12,
                rows: 6,
                gutter_x_px: 20.0,
                gutter_y_px: 20.0,
                margin_x_px: 40.0,
                margin_y_px: 40.0,
            },
            OverlayKind::Baseline {
                step_px: 24.0,
                offset_y_px: 0.0,
                major_every: 4,
                show_vertical_rhythm: true,
            },
            OverlayKind::Isometric {
                pitch_px: 64.0,
                show_verticals: true,
                show_horizontals: true,
            },
            OverlayKind::Modulor {
                steps: 6,
                show_red_series: true,
                show_blue_series: true,
            },
            OverlayKind::GoldenRatio {
                show_phi_grid: true,
                show_spiral: true,
                flip_horizontal: false,
                flip_vertical: false,
            },
            OverlayKind::DynamicSymmetry {
                show_rule_of_thirds: true,
                show_diagonals: true,
                show_reciprocals: true,
            },
            OverlayKind::IconKeylines {
                show_subgrid: true,
                show_safe_circle: true,
                show_keyline_rects: true,
                corner_radius_ratio: 0.22,
            },
            OverlayKind::NuqtaProportional {
                nuqta_px: 42.0,
                placing_angle_deg: 45.0,
                alif_nuqtas: 7,
                descender_nuqtas: 3,
                line_gap_nuqtas: 2,
                show_diamond_lattice: true,
                show_script_lines: true,
                show_alif_ruler: true,
                show_alif_circle: true,
                repeat_rows: false,
                kursi_slope_deg: 0.0,
            },
            OverlayKind::HarakatGuide {
                main_qalam_px: 42.0,
                harakat_qalam_ratio: 0.38,
                alif_nuqtas: 7,
                descender_nuqtas: 3,
                upper_band_nuqtas: 2.5,
                lower_band_nuqtas: 2.0,
                fatha_slant_deg: 38.0,
                show_upper_band: true,
                show_lower_band: true,
                show_slant_guides: true,
                show_ratio_ruler: true,
                repeat_rows: false,
            },
            OverlayKind::CalligraphyLawha {
                outer_margin_ratio: 0.12,
                jadwal_gap_px: 18.0,
                show_shamsa_medallion: true,
                shamsa_radius_ratio: 0.36,
                show_corner_ticks: true,
            },
        ];

        let tf = OverlayTransform {
            center_x: 1440.0,
            center_y: 960.0,
            width_px: 1400.0,
            height_px: 1000.0,
            rotation_deg: 0.0,
        };

        for (i, kind) in all_kinds.into_iter().enumerate() {
            let layer = OverlayLayer {
                id: format!("layer-{i}"),
                name: format!("Overlay {i}"),
                visible: true,
                locked: true,
                snap_enabled: true,
                snap_radius_px: 10.0,
                transform: tf.clone(),
                style: OverlayStyle::default(),
                kind,
            };
            let g = generate_layer_geometry(&layer);
            let total = g.lines().count()
                + g.circles.len()
                + g.rounded_rects.len()
                + g.polylines.len();
            assert!(total > 0, "overlay index {i} generated empty geometry");
        }
    }

    #[test]
    fn a_bleed_is_inside_the_exported_picture() {
        let sized = |w: f32, h: f32, rotation_deg: f32| {
            let mut layer = OverlayStack::built_in_presets(1000.0, 800.0).remove(0).stack.layers.remove(0);
            layer.transform = OverlayTransform { center_x: 500., center_y: 400., width_px: w, height_px: h, rotation_deg };
            let stack = OverlayStack { layers: vec![layer] };
            let svg = export_stack_svg(&stack, 1000, 800);
            svg.split_once("viewBox=\"").unwrap().1.split_once('"').unwrap().0.to_owned()
        };
        assert_eq!(sized(900., 700., 0.), "0 0 1000 800");
        // (turned past the page, as before)
        assert_eq!(sized(1000., 800., 45.), "0 0 1000 800");
        assert_eq!(sized(1200., 1000., 0.), "-100 -100 1200 1000");
        assert_eq!(sized(1200., 1000., 90.), "-200 -200 1400 1200");
    }

    #[test]
    fn stack_snapping_and_multi_group_svg_export_work_together() {
        let preset = OverlayStack::built_in_presets(2880.0, 1920.0).remove(0);
        let json = preset.stack.to_json().unwrap();
        let decoded = OverlayStack::from_json(&json).unwrap();
        assert_eq!(decoded.layers.len(), 2);

        let svg = export_stack_svg(&decoded, 2880, 1920);
        assert!(svg.contains("id=\"overlay-0-modular-12\""));
        assert!(svg.contains("id=\"overlay-1-logo-643\""));

        // Snap near the center median of the Logo Grid
        let (sx, _sy) = snap_point_stack(&decoded, 1444.0, 900.0);
        assert!((sx - 1440.0).abs() < 0.5, "expected snap to center x=1440, got {sx}");
    }

    #[test]
    fn nuqta_grid_produces_exact_alif_ruler_and_ibn_muqla_circle() {
        let layer = OverlayLayer {
            id: "nuqta-test".into(),
            name: "Thuluth 7-Nuqta".into(),
            visible: true,
            locked: true,
            snap_enabled: true,
            snap_radius_px: 10.0,
            transform: OverlayTransform {
                center_x: 1000.0,
                center_y: 800.0,
                width_px: 1600.0,
                height_px: 1000.0,
                rotation_deg: 0.0,
            },
            style: OverlayStyle::default(),
            kind: OverlayKind::NuqtaProportional {
                nuqta_px: 40.0,
                placing_angle_deg: 45.0,
                alif_nuqtas: 7,
                descender_nuqtas: 3,
                line_gap_nuqtas: 2,
                show_diamond_lattice: true,
                show_script_lines: true,
                show_alif_ruler: true,
                show_alif_circle: true,
                repeat_rows: false,
                kursi_slope_deg: 0.0,
            },
        };
        let geom = generate_layer_geometry(&layer);
        // 7 accent Alif ruler diamonds + 3 descender ruler diamonds = 10 polylines
        assert_eq!(geom.polylines.len(), 10);
        // 1 Ibn Muqla Alif circle whose diameter = 7 * (40 * sqrt(2))
        assert_eq!(geom.circles.len(), 1);
        let expected_radius = 0.5 * 7.0 * 40.0 * SQRT_2;
        assert!((geom.circles[0].radius - expected_radius).abs() < 0.2);

        let stack = OverlayStack { layers: vec![layer] };
        let svg = export_stack_svg(&stack, 2000, 1600);
        assert!(svg.contains(r#"id="overlay-0-nuqta-test""#));
        assert!(svg.contains("<polyline"));
        assert!(svg.contains("<circle"));
    }

    fn nuqta(px: f32, rows: bool, kursi: f32) -> OverlayKind {
        OverlayKind::NuqtaProportional {
            nuqta_px: px, placing_angle_deg: 45., alif_nuqtas: 7, descender_nuqtas: 3,
            line_gap_nuqtas: 2, show_diamond_lattice: true, show_script_lines: true,
            show_alif_ruler: true, show_alif_circle: true, repeat_rows: rows, kursi_slope_deg: kursi,
        }
    }

    #[test]
    fn guides_follow_the_pen_over_its_whole_range() {
        for px in [2., 7., 200., 300.] {
            let g = generate_layer_geometry(&test_layer(4000., 4000., nuqta(px, false, 0.)));
            assert!((g.circles[0].radius - 3.5 * px * SQRT_2).abs() < 0.2, "{px}: {}", g.circles[0].radius);
        }
        let harakat = OverlayKind::HarakatGuide {
            main_qalam_px: 200., harakat_qalam_ratio: 0.5, alif_nuqtas: 3, descender_nuqtas: 1,
            upper_band_nuqtas: 1., lower_band_nuqtas: 1., fatha_slant_deg: 38.,
            show_upper_band: false, show_lower_band: false, show_slant_guides: false,
            show_ratio_ruler: true, repeat_rows: false,
        };
        let g = generate_layer_geometry(&test_layer(4000., 4000., harakat));
        let main = &g.polylines[0].points;
        let side = (main[0].0 - main[1].0).hypot(main[0].1 - main[1].1);
        assert!((side - 200.).abs() < 0.2, "{side}");
    }

    #[test]
    fn a_fine_pen_on_a_big_page_draws_only_so_many_lines() {
        for page in [4096., 16384.] {
            let g = generate_layer_geometry(&test_layer(page, page, nuqta(1., true, 13.5)));
            let count = g.lines().count() + g.polylines.len();
            assert!((600..20_000).contains(&count), "{count} on {page}");
            // what is left lies on the pen's own lattice
            for l in g.primary_lines.iter().filter(|l| (l.y1 - l.y2).abs() > 1. && (l.x1 - l.x2).abs() > 1.) {
                let slope = (l.y2 - l.y1) / (l.x2 - l.x1);
                let off = (l.y1 - slope.signum() * l.x1) / SQRT_2;
                assert!((off - off.round()).abs() < 0.05, "{off}");
            }
            let harakat = OverlayKind::HarakatGuide {
                main_qalam_px: 1., harakat_qalam_ratio: 0.38, alif_nuqtas: 3, descender_nuqtas: 1,
                upper_band_nuqtas: 4., lower_band_nuqtas: 4., fatha_slant_deg: 38.,
                show_upper_band: true, show_lower_band: true, show_slant_guides: true,
                show_ratio_ruler: true, repeat_rows: true,
            };
            let count = generate_layer_geometry(&test_layer(page, page, harakat)).lines().count();
            assert!((100..30_000).contains(&count), "{count} on {page}");
        }
        // the pens in daily use keep every line
        assert_eq!(thinned(24., 2600., LATTICE_LINES), 24.);
    }

    #[test]
    fn nastaliq_kursi_slope_emits_sloped_seat_guides() {
        let presets = OverlayStack::built_in_presets(2880.0, 1920.0);
        let nastaliq = presets.last().expect("missing Nastaliq preset");
        assert!(nastaliq.name.contains("Nastaliq"));
        let layer = &nastaliq.stack.layers[0];
        let geom = generate_layer_geometry(layer);
        // Must have sloped accent lines beyond strictly horizontal baselines
        let sloped = geom
            .accent_colored_lines
            .iter()
            .filter(|l| (l.y1 - l.y2).abs() > 2.0 && (l.x1 - l.x2).abs() > 2.0)
            .count();
        assert!(sloped > 0, "expected sloped Nastaliq kursi guide lines");
    }
}
