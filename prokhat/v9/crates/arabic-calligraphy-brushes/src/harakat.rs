use serde::{Deserialize, Serialize};

use crate::model::{AngleMode, CalligraphyBrush, CalligraphyScript, NibProfile};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum HarakatCategory {
    /// Core short vowels & sukoon: Fatha, Kasra, Damma, Sukun
    Primary,
    /// Nunation marks: Tanween Fath, Tanween Kasr, Tanween Damm
    Tanween,
    /// Gemination, elongation & glottal marks: Shadda, Madda, Dagger Alif, Hamza, Wasla
    CompoundsAndStops,
    /// Traditional calligraphic optical-balance fillers (Hilyah / Mizan)
    CalligraphicHilyah,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum HarakatPlacementZone {
    UpperBand,
    LowerBand,
    BalancedVoid,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct HarakatSpec {
    pub id: String,
    pub name_en: String,
    pub name_ar: String,
    pub symbol: String,
    pub category: HarakatCategory,
    pub zone: HarakatPlacementZone,
    /// Recommended Harakat Qalam width as a fraction of the main letter Qalam (e.g., 0.33 = 1/3).
    pub default_qalam_ratio: f32,
    /// Horizontal span in Harakat-Qalam nuqtas.
    pub width_nuqtas: f32,
    /// Vertical span in Harakat-Qalam nuqtas.
    pub height_nuqtas: f32,
    /// Typical stroke inclination in degrees (e.g., 35-45 deg for Fatha/Kasra).
    pub slant_deg: f32,
    pub placement_rule_en: String,
    pub placement_rule_ar: String,
    pub stroke_guide_en: String,
    pub stroke_guide_ar: String,
    /// Normalized vector guide strokes in `[-0.5..0.5]` coordinates (used for preview, ghost-trace & SVG).
    pub guide_strokes: Vec<Vec<[f32; 2]>>,
}

/// Returns the classical Harakat Qalam width ratio relative to the main letter Qalam for each script.
pub fn script_harakat_qalam_ratio(script: CalligraphyScript) -> f32 {
    match script {
        CalligraphyScript::JaliThuluth | CalligraphyScript::DiwaniJali => 0.33,
        CalligraphyScript::Thuluth => 0.38,
        CalligraphyScript::Diwani => 0.42,
        CalligraphyScript::Nastaliq => 0.45,
        CalligraphyScript::KuficMushafi | CalligraphyScript::KuficSquare => 0.50,
        CalligraphyScript::Naskh | CalligraphyScript::Ruqah | CalligraphyScript::Maghribi => 0.55,
        CalligraphyScript::Tashkeel => 1.0,
        CalligraphyScript::ArtisticReed | CalligraphyScript::Custom => 0.40,
    }
}

/// Derives a calibrated Harakat/Tashkeel Qalam brush automatically scaled to the active main brush.
pub fn derive_harakat_brush(main_brush: &CalligraphyBrush) -> CalligraphyBrush {
    let ratio = script_harakat_qalam_ratio(main_brush.script);
    let mut b = main_brush.clone();
    b.id = format!("{}_harakat", main_brush.id);
    b.name_en = format!("{} — Harakat ({:.0}%)", main_brush.name_en, ratio * 100.0);
    b.name_ar = format!("تشكيل {}", main_brush.name_ar);
    b.description = format!(
        "Auto-scaled Harakat Qalam ({:.0}% of main nib) with crisp spacing for diacritics & nuqta marks.",
        ratio * 100.0
    );
    b.script = CalligraphyScript::Tashkeel;
    b.is_factory_default = false;
    b.factory_id = None;
    b.size_min_px = (main_brush.size_min_px * ratio).max(2.0);
    b.size_max_px = (main_brush.size_max_px * ratio).max(16.0);
    b.default_size_px = (main_brush.default_size_px * ratio).clamp(b.size_min_px, b.size_max_px);
    b.nib.profile = NibProfile::PointedTashkeel;
    b.nib.edge_softness = (main_brush.nib.edge_softness * 0.85).clamp(0.01, 0.04);
    b.dynamics.spacing_pct = main_brush.dynamics.spacing_pct.min(1.2);
    b.dynamics.streamline = (main_brush.dynamics.streamline * 0.75).clamp(0.20, 0.45);
    b.dynamics.angle_mode = AngleMode::FixedQattah;
    b.dynamics.velocity_ink_depletion = 0.0;
    b.ink.bleed = (main_brush.ink.bleed * 0.5).clamp(0.0, 0.04);
    b.sanitize();
    b
}

/// Returns all 16 classical Arabic Harakat, Tanween, ضبط marks, and Calligraphic Hilyah fillers.
pub fn all_harakat_specs() -> Vec<HarakatSpec> {
    vec![
        HarakatSpec {
            id: "fatha".into(),
            name_en: "Fatha".into(),
            name_ar: "فتحة".into(),
            symbol: "َ".into(),
            category: HarakatCategory::Primary,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.40,
            width_nuqtas: 2.0,
            height_nuqtas: 1.0,
            slant_deg: 38.0,
            placement_rule_en: "Place in the Upper Harakat Band above the letter body at a consistent 35–42° downward-left slant.".into(),
            placement_rule_ar: "تُوضع في النطاق العلوي فوق الحرف بميلان ثابت (٣٥–٤٢°) نحو اليسار الأسفل.".into(),
            stroke_guide_en: "Start upper-right with full nib width; pull diagonally down-left with a subtle upward flick at the tail.".into(),
            stroke_guide_ar: "ابدأ من الأعلى يميناً بكامل عرض القلم واسحب بانسياب نحو الأسفل يساراً مع ترفيع خفيف في النهاية.".into(),
            guide_strokes: vec![vec![[0.36, -0.22], [0.05, -0.02], [-0.36, 0.22]]],
        },
        HarakatSpec {
            id: "kasra".into(),
            name_en: "Kasra".into(),
            name_ar: "كسرة".into(),
            symbol: "ِ".into(),
            category: HarakatCategory::Primary,
            zone: HarakatPlacementZone::LowerBand,
            default_qalam_ratio: 0.40,
            width_nuqtas: 2.0,
            height_nuqtas: 1.0,
            slant_deg: 38.0,
            placement_rule_en: "Place in the Lower Harakat Band beneath the baseline or letter bowl, mirroring the Fatha slant exactly.".into(),
            placement_rule_ar: "تُوضع في النطاق السفلي أسفل السطر أو كأس الحرف بنفس زاوية ميلان الفتحة تماماً.".into(),
            stroke_guide_en: "Identical stroke mechanics to Fatha; keep clear breathing room below lower nuqta dots.".into(),
            stroke_guide_ar: "تُكتب بنفس حركة الفتحة مع ترك فراغ بصري متوازن أسفل النقاط السفلية.".into(),
            guide_strokes: vec![vec![[0.36, -0.22], [0.05, -0.02], [-0.36, 0.22]]],
        },
        HarakatSpec {
            id: "damma".into(),
            name_en: "Damma".into(),
            name_ar: "ضمة".into(),
            symbol: "ُ".into(),
            category: HarakatCategory::Primary,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.40,
            width_nuqtas: 1.8,
            height_nuqtas: 2.0,
            slant_deg: 45.0,
            placement_rule_en: "Place in the Upper Band; shaped like a miniature Waw (واو) with a closed head (~1 nuqta) and curving neck.".into(),
            placement_rule_ar: "تُوضع في النطاق العلوي على هيئة واو صغيرة، رأسها بمقدار نقطة وعنقها منساب نحو اليسار.".into(),
            stroke_guide_en: "Step 1: Draw the small clockwise head loop using the nib corner. Step 2: Sweep smoothly down-left into a tapered tail.".into(),
            stroke_guide_ar: "أولاً: ارسم رأس الواو الدائري بسنّ القلم. ثانياً: انزل بانحناء رشيق نحو اليسار بذيل مدبب.".into(),
            guide_strokes: vec![vec![
                [0.08, -0.10], [0.24, -0.26], [0.06, -0.38], [-0.12, -0.24],
                [-0.02, -0.06], [0.16, -0.08], [0.10, 0.14], [-0.14, 0.32], [-0.34, 0.36],
            ]],
        },
        HarakatSpec {
            id: "sukun".into(),
            name_en: "Sukun (Jazm)".into(),
            name_ar: "سكون (جزم)".into(),
            symbol: "ْ".into(),
            category: HarakatCategory::Primary,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.38,
            width_nuqtas: 1.3,
            height_nuqtas: 1.3,
            slant_deg: 45.0,
            placement_rule_en: "Centered above vowelless consonants; in classical Thuluth/Naskh, can be an open teardrop or small open Dal/Kha head.".into(),
            placement_rule_ar: "يُوضع فوق الحرف الساكن؛ ويُكتب في الثلث والنسخ دائرةً صغيرة أو رأس خاء مقطوعة (رأس حاء).".into(),
            stroke_guide_en: "Draw a delicate, light loop using the upper corner of the Qalam so it never looks heavy like a dot.".into(),
            stroke_guide_ar: "ارسمه بخفة بسنّ القلم العلوي حتى لا يثقل بصرياً كالنقطة.".into(),
            guide_strokes: vec![vec![
                [0.02, -0.30], [0.24, -0.18], [0.26, 0.08], [0.06, 0.28],
                [-0.20, 0.22], [-0.26, -0.04], [-0.10, -0.26],
            ]],
        },
        HarakatSpec {
            id: "tanween_fath".into(),
            name_en: "Tanween Fath".into(),
            name_ar: "تنوين فتح".into(),
            symbol: "ً".into(),
            category: HarakatCategory::Tanween,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.38,
            width_nuqtas: 2.2,
            height_nuqtas: 1.8,
            slant_deg: 38.0,
            placement_rule_en: "Two parallel Fathas stacked ~0.7 nuqta apart in the Upper Band, slightly offset along the slant axis.".into(),
            placement_rule_ar: "فتحتان متوازيتان في النطاق العلوي تفصل بينهما مسافة ثلاثة أرباع نقطة تقريباً.".into(),
            stroke_guide_en: "Write the lower Fatha first to anchor against the letter, then stack the upper parallel stroke.".into(),
            stroke_guide_ar: "اكتب الفتحة السفلى أولاً لضبط موقعها فوق الحرف ثم ضع الفتحة العليا موازية لها تماماً.".into(),
            guide_strokes: vec![
                vec![[0.34, -0.34], [0.02, -0.14], [-0.34, 0.06]],
                vec![[0.34, -0.04], [0.02, 0.16], [-0.34, 0.36]],
            ],
        },
        HarakatSpec {
            id: "tanween_kasr".into(),
            name_en: "Tanween Kasr".into(),
            name_ar: "تنوين كسر".into(),
            symbol: "ٍ".into(),
            category: HarakatCategory::Tanween,
            zone: HarakatPlacementZone::LowerBand,
            default_qalam_ratio: 0.38,
            width_nuqtas: 2.2,
            height_nuqtas: 1.8,
            slant_deg: 38.0,
            placement_rule_en: "Two parallel Kasras stacked neatly in the Lower Band directly beneath the final letter.".into(),
            placement_rule_ar: "كسرتان متوازيتان في النطاق السفلي أسفل الحرف الأخير مع الحفاظ على زاوية الميلان.".into(),
            stroke_guide_en: "Keep spacing equal to Tanween Fath so top and bottom nunation feel optically uniform.".into(),
            stroke_guide_ar: "حافظ على نفس المسافة بين الشرطتين كما في تنوين الفتح لضمان التجانس البصري.".into(),
            guide_strokes: vec![
                vec![[0.34, -0.34], [0.02, -0.14], [-0.34, 0.06]],
                vec![[0.34, -0.04], [0.02, 0.16], [-0.34, 0.36]],
            ],
        },
        HarakatSpec {
            id: "tanween_damm".into(),
            name_en: "Tanween Damm".into(),
            name_ar: "تنوين ضم".into(),
            symbol: "ٌ".into(),
            category: HarakatCategory::Tanween,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.38,
            width_nuqtas: 2.2,
            height_nuqtas: 2.2,
            slant_deg: 45.0,
            placement_rule_en: "Drawn as a classic Damma crowned by a mirrored inverted crescent/hood (or paired Dammas in Naskh).".into(),
            placement_rule_ar: "يُكتب ضمةً يعلوها قوس معكوس متداخل في الثلث والنسخ الكلاسيكي، أو ضمتين متجاورتين.".into(),
            stroke_guide_en: "Draw the primary Damma first, then cap its upper-left shoulder with a delicate curved return arc.".into(),
            stroke_guide_ar: "ارسم الضمة الأساسية أولاً ثم توّجها بقوس معكوس رقيق يوازن الفراغ العلوي.".into(),
            guide_strokes: vec![
                vec![
                    [0.06, -0.02], [0.22, -0.16], [0.06, -0.28], [-0.10, -0.14],
                    [0.04, 0.04], [0.04, 0.22], [-0.22, 0.36],
                ],
                vec![[-0.24, -0.12], [-0.08, -0.36], [0.22, -0.36], [0.34, -0.18]],
            ],
        },
        HarakatSpec {
            id: "shadda".into(),
            name_en: "Shadda".into(),
            name_ar: "شدة".into(),
            symbol: "ّ".into(),
            category: HarakatCategory::CompoundsAndStops,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.38,
            width_nuqtas: 2.2,
            height_nuqtas: 1.4,
            slant_deg: 55.0,
            placement_rule_en: "Derived from a miniature headless Seen (ش); sits right above the letter with Fatha/Damma above it or Kasra directly under it.".into(),
            placement_rule_ar: "مأخوذة من رأس الشين؛ تُوضع فوق الحرف المشدد، وتأتي الفتحة والضمة فوقها والكسرة أسفلها.".into(),
            stroke_guide_en: "Three crisp rhythmic cups moving right-to-left; keep the third stroke sweeping slightly higher.".into(),
            stroke_guide_ar: "ثلاث سنون متناسقة من اليمين إلى اليسار مع ارتفاع طفيف في السن الأخير.".into(),
            guide_strokes: vec![vec![
                [0.36, -0.22], [0.26, 0.18], [0.12, 0.14], [0.08, -0.18],
                [0.00, 0.18], [-0.16, 0.16], [-0.24, -0.24], [-0.36, 0.12],
            ]],
        },
        HarakatSpec {
            id: "madda".into(),
            name_en: "Madda".into(),
            name_ar: "مدة".into(),
            symbol: "ٓ".into(),
            category: HarakatCategory::CompoundsAndStops,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.38,
            width_nuqtas: 3.8,
            height_nuqtas: 1.2,
            slant_deg: 25.0,
            placement_rule_en: "Spans 3–4 Harakat nuqtas horizontally above Alif or elongated letters; rises on the right and tapers cleanly on the left.".into(),
            placement_rule_ar: "تمتد أفقياً بمقدار ٣–٤ نقاط فوق الألف أو حرف المد، تبدأ برأس مرفوع يميناً وتنتهي بسحبة رفيعة يساراً.".into(),
            stroke_guide_en: "Lift onto nib corner at the right entry, press gently through the S-wave center, and release into a sharp tail.".into(),
            stroke_guide_ar: "ابدأ برفع خفيف بسن القلم ثم انساب بموجة متوازنة تنتهي بذيل مدبب نحو اليسار.".into(),
            guide_strokes: vec![vec![
                [0.42, 0.06], [0.30, -0.20], [0.12, -0.14], [-0.08, 0.14], [-0.30, 0.16], [-0.42, -0.06],
            ]],
        },
        HarakatSpec {
            id: "dagger_alif".into(),
            name_en: "Dagger Alif (Alif Khanjariyah)".into(),
            name_ar: "ألف خنجرية".into(),
            symbol: "ٰ".into(),
            category: HarakatCategory::CompoundsAndStops,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.36,
            width_nuqtas: 0.8,
            height_nuqtas: 2.5,
            slant_deg: 85.0,
            placement_rule_en: "Miniature vertical Alif (~2.5 Harakat nuqtas tall) placed upright above letters like هٰذا or الرَّحمٰن.".into(),
            placement_rule_ar: "ألف صغيرة قائمة بمقدار نقطتين ونصف تُوضع فوق الحرف في مثل (هٰذا، الرحمٰن).".into(),
            stroke_guide_en: "Pull straight downward with a 2–3° natural tilt left, tapering delicately at the foot.".into(),
            stroke_guide_ar: "اسحب عمودياً للأسفل بميلان طبيعي خفيف جداً مع ترفيع النهاية السفلية.".into(),
            guide_strokes: vec![vec![[0.04, -0.40], [0.00, 0.02], [-0.05, 0.40]]],
        },
        HarakatSpec {
            id: "hamza".into(),
            name_en: "Hamza".into(),
            name_ar: "همزة".into(),
            symbol: "ء".into(),
            category: HarakatCategory::CompoundsAndStops,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.42,
            width_nuqtas: 2.0,
            height_nuqtas: 2.0,
            slant_deg: 45.0,
            placement_rule_en: "Derived from the head of Ayn (ع); sits centered above/below Alif or on the baseline with a crisp flat base return.".into(),
            placement_rule_ar: "مأخوذة من رأس العين؛ تستقر فوق الألف أو أسفلها أو على السطر بقاعدة مائلة متزنة.".into(),
            stroke_guide_en: "Step 1: Form the compact curved eyebrow right-to-left. Step 2: Pivot back down-right then sweep left along the base.".into(),
            stroke_guide_ar: "أولاً: ارسم حاجب العين المقوّس من اليمين لليسار. ثانياً: ارجع بزاوية حادة ثم اسحب القاعدة نحو اليسار.".into(),
            guide_strokes: vec![vec![
                [0.24, -0.26], [0.04, -0.36], [-0.18, -0.24], [-0.16, -0.02],
                [0.14, 0.04], [-0.04, 0.22], [-0.34, 0.34],
            ]],
        },
        HarakatSpec {
            id: "hamzat_wasl".into(),
            name_en: "Hamzat Wasl (Sila)".into(),
            name_ar: "همزة وصل (صلة)".into(),
            symbol: "ٱ".into(),
            category: HarakatCategory::CompoundsAndStops,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.36,
            width_nuqtas: 2.4,
            height_nuqtas: 1.5,
            slant_deg: 40.0,
            placement_rule_en: "Miniature Sad head (ص) placed atop Alif al-Wasl to denote silent liaison in Quranic and classical texts.".into(),
            placement_rule_ar: "رأس صاد صغيرة توضع أعلى ألف الوصل للدلالة على وصل القراءة في النصوص الكلاسيكية والمصحفية.".into(),
            stroke_guide_en: "Draw a tight almond Sad eye rising right-to-left, then glide back across the base with a short flick.".into(),
            stroke_guide_ar: "ارسم عين الصاد اللوزية بصعود رشيق ثم ارجع بالقاعدة نحو اليسار.".into(),
            guide_strokes: vec![vec![
                [-0.14, 0.14], [0.08, -0.24], [0.34, -0.14], [0.22, 0.14], [-0.34, 0.22],
            ]],
        },
        HarakatSpec {
            id: "hilyah_mizan".into(),
            name_en: "Mizan Balance Mark".into(),
            name_ar: "علامة الميزان (تشكيل تزييني)".into(),
            symbol: "◊".into(),
            category: HarakatCategory::CalligraphicHilyah,
            zone: HarakatPlacementZone::BalancedVoid,
            default_qalam_ratio: 0.33,
            width_nuqtas: 1.5,
            height_nuqtas: 1.5,
            slant_deg: 45.0,
            placement_rule_en: "Used in Thuluth and Diwani Jali to balance empty negative space without colliding with real vowel marks.".into(),
            placement_rule_ar: "تُستخدم في الثلث والديواني الجلي لموازنة الفراغات البصرية دون أن تلتبس بالحركات الإعرابية.".into(),
            stroke_guide_en: "Draw a delicate hollow diamond or paired fine dots in open compositional voids.".into(),
            stroke_guide_ar: "ارسمها بخفة داخل الفراغات المفتوحة للحفاظ على كثافة السطر المتوازنة.".into(),
            guide_strokes: vec![vec![
                [0.0, -0.32], [0.32, 0.0], [0.0, 0.32], [-0.32, 0.0], [0.0, -0.32],
            ]],
        },
        HarakatSpec {
            id: "hilyah_small_ha".into(),
            name_en: "Muhmalah (Small Ha)".into(),
            name_ar: "حاء مهملة صغيرة".into(),
            symbol: "ح".into(),
            category: HarakatCategory::CalligraphicHilyah,
            zone: HarakatPlacementZone::LowerBand,
            default_qalam_ratio: 0.33,
            width_nuqtas: 1.8,
            height_nuqtas: 2.2,
            slant_deg: 50.0,
            placement_rule_en: "Placed beneath undotted Ha (ح) or Sin (س) in Thuluth/Naskh to confirm the letter carries no dots.".into(),
            placement_rule_ar: "تُوضع أسفل الحاء أو السين المهملة في الثلث والنسخ لتأكيد خلو الحرف من النقاط وتجميل الفراغ.".into(),
            stroke_guide_en: "Draw a crisp miniature Ha brow then tuck a tight semicircular belly underneath.".into(),
            stroke_guide_ar: "ارسم حاجب حاء صغيرة ثم أدر بطنها بنصف دائرة رشيقة أسفل الحرف.".into(),
            guide_strokes: vec![vec![
                [-0.18, -0.30], [0.22, -0.26], [-0.14, -0.02], [-0.24, 0.22], [0.04, 0.36], [0.26, 0.26],
            ]],
        },
        HarakatSpec {
            id: "hilyah_small_kaf".into(),
            name_en: "Small Kaf (Kafiyah)".into(),
            name_ar: "كاف صغيرة (تزيينية)".into(),
            symbol: "ك".into(),
            category: HarakatCategory::CalligraphicHilyah,
            zone: HarakatPlacementZone::UpperBand,
            default_qalam_ratio: 0.33,
            width_nuqtas: 1.6,
            height_nuqtas: 2.2,
            slant_deg: 55.0,
            placement_rule_en: "Placed inside the bowl of final Kaf (ك) to distinguish it from Lam (ل) in Naskh, Thuluth, and Diwani.".into(),
            placement_rule_ar: "تُوضع داخل صحن الكاف المفردة أو المتطرفة لتمييزها عن اللام (وليست همزة).".into(),
            stroke_guide_en: "An S-shaped miniature Kaf glyph (distinct from Hamza): upper diagonal hook, straight spine, curved return.".into(),
            stroke_guide_ar: "شكل كاف مصغّرة على هيئة (S) رشيقة تختلف عن الهمزة في الرأس والانحدار.".into(),
            guide_strokes: vec![vec![
                [0.24, -0.36], [-0.12, -0.22], [0.16, 0.02], [-0.22, 0.26], [0.18, 0.34],
            ]],
        },
        HarakatSpec {
            id: "hilyah_qaws".into(),
            name_en: "Qaws / Nail Crescent".into(),
            name_ar: "قوس / هلال تزييني (ظفر)".into(),
            symbol: "︶".into(),
            category: HarakatCategory::CalligraphicHilyah,
            zone: HarakatPlacementZone::BalancedVoid,
            default_qalam_ratio: 0.33,
            width_nuqtas: 2.6,
            height_nuqtas: 1.2,
            slant_deg: 20.0,
            placement_rule_en: "Subtle curved filler (Zifr / Qaws) tucked into elongated stretches (Kashida) in Thuluth and Diwani Jali.".into(),
            placement_rule_ar: "قوس رقيق يُوضع في المساحات الفارغة فوق المدّات (الكشيدة) في الثلث والديواني الجلي.".into(),
            stroke_guide_en: "Single sweeping downward-convex arc thicker at its belly and needle-sharp at both tips.".into(),
            stroke_guide_ar: "قوس واحد ناعم يزداد سمكه في المنتصف ويدقّ في طرفيه.".into(),
            guide_strokes: vec![vec![
                [0.40, -0.14], [0.18, 0.14], [-0.16, 0.16], [-0.40, -0.12],
            ]],
        },
    ]
}

pub fn lookup_harakat(id: &str) -> Option<HarakatSpec> {
    all_harakat_specs().into_iter().find(|h| h.id == id)
}

/// Exports a single Harakat/Hilyah mark as a scaled vector SVG guide ready for ProKhat or Figma.
pub fn export_harakat_svg(spec: &HarakatSpec, main_qalam_px: f32, stroke_hex: &str) -> String {
    let qalam = (main_qalam_px.clamp(8.0, 260.0) * spec.default_qalam_ratio).max(3.0);
    let box_w = (spec.width_nuqtas.max(1.5) * qalam * 2.2).ceil() as u32;
    let box_h = (spec.height_nuqtas.max(1.5) * qalam * 2.2).ceil() as u32;
    let cx = box_w as f32 * 0.5;
    let cy = box_h as f32 * 0.5;
    let scale = (box_w.min(box_h) as f32) * 0.78;
    let sw = (qalam * 0.52).max(1.5);

    let mut svg = String::with_capacity(1024);
    svg.push_str(&format!(
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n\
<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"{box_w}\" height=\"{box_h}\" viewBox=\"0 0 {box_w} {box_h}\">\n\
  <title>ProKhat Harakat Guide: {} ({})</title>\n\
  <g id=\"harakat-{}\" fill=\"none\" stroke=\"{stroke_hex}\" stroke-width=\"{sw:.2}\" stroke-linecap=\"round\" stroke-linejoin=\"round\">\n",
        spec.name_en, spec.name_ar, spec.id
    ));

    for stroke in &spec.guide_strokes {
        if stroke.len() < 2 {
            continue;
        }
        let pts: String = stroke
            .iter()
            .map(|p| format!("{:.2},{:.2}", cx + p[0] * scale, cy + p[1] * scale))
            .collect::<Vec<_>>()
            .join(" ");
        svg.push_str(&format!("    <polyline points=\"{pts}\" />\n"));
    }

    svg.push_str("  </g>\n</svg>\n");
    svg
}
