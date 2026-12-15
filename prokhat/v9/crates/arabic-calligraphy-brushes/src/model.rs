use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum CalligraphyScript {
    Thuluth,
    JaliThuluth,
    Naskh,
    Ruqah,
    Diwani,
    DiwaniJali,
    Nastaliq,
    KuficMushafi,
    KuficSquare,
    Maghribi,
    Tashkeel,
    ArtisticReed,
    Custom,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum NibProfile {
    /// Crisp flat reed edge with micro-beveled corners (Naskh, Ruq'ah, Kufic)
    FlatReed,
    /// Traditional obliquely cut bamboo Qalam (Thuluth, Diwani, Nastaliq)
    BeveledQalam,
    /// Textured split-fiber bamboo for expressive dry flourishes
    SplitBamboo,
    /// Rounded-tip Andalusi/Maghribi reed nib
    RoundedMaghribi,
    /// Precision fine-bevel nib scaled for Tashkeel & Nuqta dots
    PointedTashkeel,
}

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
#[serde(tag = "mode", rename_all = "snake_case")]
pub enum AngleMode {
    /// Classic locked Qattah angle (authentic Arabic calligraphy consistency)
    FixedQattah,
    /// Full stylus azimuth tracking (follows M-Pencil rotation around the canvas)
    AzimuthFollow,
    /// Blends fixed Qattah angle with subtle stylus azimuth responsiveness (0.0..=1.0)
    AzimuthBlended { weight: f32 },
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct NibGeometry {
    /// Cut bevel angle (Qattah) in degrees (0.0..=90.0). Classic Arabic scripts sit at 60-72 deg.
    pub angle_deg: f32,
    /// Thickness-to-width ratio (0.05 = razor-sharp reed, 0.50 = rounded Maghribi).
    pub aspect_ratio: f32,
    /// Anti-aliased edge falloff (0.01 = razor ink on ahar paper, 0.25 = soft dry edge).
    pub edge_softness: f32,
    pub profile: NibProfile,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StrokeDynamics {
    /// Stamp spacing as a percentage of brush width (0.8..=15.0; keep <= 2.5 for crisp ink).
    pub spacing_pct: f32,
    /// StreamLine path stabilization (0.0 = raw, 1.0 = heavy curve smoothing).
    pub streamline: f32,
    /// Rolling sample window for 144 Hz M-Pencil smoothing (1..=16).
    pub stabilization_window: u32,
    pub angle_mode: AngleMode,
    /// How strongly pressure scales nib width (0.0 = rigid wood/Kufic, 0.65 = expressive flex).
    pub pressure_size_amount: f32,
    /// How strongly pressure scales ink opacity (0.0 = solid flat black ink).
    pub pressure_opacity_amount: f32,
    /// Per-brush pressure gamma curve (< 1.0 lighter touch, > 1.0 firmer press).
    pub pressure_gamma: f32,
    /// Simulates lifting the Qalam onto its corner (wahshi/insi) when tilting M-Pencil to draw hairlines.
    pub tilt_hairline_sensitivity: f32,
    /// Velocity-driven dry-ink break on fast flourishes (0.0 = continuous flow, 0.5 = dry bamboo).
    pub velocity_ink_depletion: f32,
    /// Entry/exit taper length in pixels.
    pub taper_start_px: f32,
    pub taper_end_px: f32,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct InkPhysics {
    /// Pigment deposit per stamp (0.1..=1.0).
    pub flow: f32,
    /// Subtle darker pooling rim along ink stroke boundary (0.0..=1.0).
    pub wet_edge: f32,
    /// Micro-bleed on fibrous paper (0.0..=1.0).
    pub bleed: f32,
    /// Ahar-coated paper grain texture modulation (0.0..=1.0).
    pub paper_grain_amount: f32,
    /// Grain tiling scale (0.25..=4.0).
    pub grain_scale: f32,
    /// Base ink saturation/density (0.5..=1.0).
    pub pigment_density: f32,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct CalligraphyBrush {
    pub id: String,
    pub name_en: String,
    pub name_ar: String,
    pub description: String,
    pub script: CalligraphyScript,
    /// True only for entries in the built-in default Arabic Calligraphy set.
    pub is_factory_default: bool,
    /// Immutable factory blueprint ID used for single-brush and full-set resets.
    pub factory_id: Option<String>,
    pub size_min_px: f32,
    pub size_max_px: f32,
    pub default_size_px: f32,
    pub nib: NibGeometry,
    pub dynamics: StrokeDynamics,
    pub ink: InkPhysics,
}

impl CalligraphyBrush {
    /// Clamps all user-edited parameters into safe, artifact-free engine bounds.
    pub fn sanitize(&mut self) {
        self.size_min_px = self.size_min_px.clamp(1.0, 200.0);
        self.size_max_px = self.size_max_px.clamp(self.size_min_px, 600.0);
        self.default_size_px = self.default_size_px.clamp(self.size_min_px, self.size_max_px);

        self.nib.angle_deg = self.nib.angle_deg.clamp(0.0, 90.0);
        self.nib.aspect_ratio = self.nib.aspect_ratio.clamp(0.04, 1.0);
        self.nib.edge_softness = self.nib.edge_softness.clamp(0.005, 0.5);

        self.dynamics.spacing_pct = self.dynamics.spacing_pct.clamp(0.5, 25.0);
        self.dynamics.streamline = self.dynamics.streamline.clamp(0.0, 1.0);
        self.dynamics.stabilization_window = self.dynamics.stabilization_window.clamp(1, 16);
        if let AngleMode::AzimuthBlended { weight } = &mut self.dynamics.angle_mode {
            *weight = weight.clamp(0.0, 1.0);
        }
        self.dynamics.pressure_size_amount = self.dynamics.pressure_size_amount.clamp(0.0, 1.0);
        self.dynamics.pressure_opacity_amount = self.dynamics.pressure_opacity_amount.clamp(0.0, 1.0);
        self.dynamics.pressure_gamma = self.dynamics.pressure_gamma.clamp(0.3, 3.0);
        self.dynamics.tilt_hairline_sensitivity =
            self.dynamics.tilt_hairline_sensitivity.clamp(0.0, 1.0);
        self.dynamics.velocity_ink_depletion = self.dynamics.velocity_ink_depletion.clamp(0.0, 1.0);
        self.dynamics.taper_start_px = self.dynamics.taper_start_px.clamp(0.0, 120.0);
        self.dynamics.taper_end_px = self.dynamics.taper_end_px.clamp(0.0, 120.0);

        self.ink.flow = self.ink.flow.clamp(0.05, 1.0);
        self.ink.wet_edge = self.ink.wet_edge.clamp(0.0, 1.0);
        self.ink.bleed = self.ink.bleed.clamp(0.0, 1.0);
        self.ink.paper_grain_amount = self.ink.paper_grain_amount.clamp(0.0, 1.0);
        self.ink.grain_scale = self.ink.grain_scale.clamp(0.25, 4.0);
        self.ink.pigment_density = self.ink.pigment_density.clamp(0.2, 1.0);
    }

    /// Compares customizable engineering fields (ignoring `id` / display metadata) to detect edits.
    pub fn settings_equal(&self, other: &Self) -> bool {
        self.size_min_px == other.size_min_px
            && self.size_max_px == other.size_max_px
            && self.default_size_px == other.default_size_px
            && self.nib == other.nib
            && self.dynamics == other.dynamics
            && self.ink == other.ink
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct BrushSet {
    pub id: String,
    pub name_en: String,
    pub name_ar: String,
    pub is_factory_default: bool,
    pub brushes: Vec<CalligraphyBrush>,
}
