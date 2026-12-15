pub mod defaults;
pub mod engine;
pub mod harakat;
pub mod library;
pub mod model;

pub use defaults::{factory_arabic_calligraphy_set, lookup_factory_brush, DEFAULT_SET_ID};
pub use harakat::{
    all_harakat_specs, derive_harakat_brush, export_harakat_svg, lookup_harakat,
    script_harakat_qalam_ratio, HarakatCategory, HarakatPlacementZone, HarakatSpec,
};
pub use engine::{
    evaluate_qalam_stamp, generate_nib_mask_alpha8, QalamStampParams, StylusDynamicsInput,
};
pub use library::{BrushLibrary, BrushLibraryError};
pub use model::{
    AngleMode, BrushSet, CalligraphyBrush, CalligraphyScript, InkPhysics, NibGeometry, NibProfile,
    StrokeDynamics,
};

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn installs_twelve_calibrated_default_arabic_brushes() {
        let lib = BrushLibrary::with_factory_defaults();
        assert_eq!(lib.sets.len(), 1);
        let default_set = &lib.sets[0];
        assert_eq!(default_set.id, DEFAULT_SET_ID);
        assert!(default_set.is_factory_default);
        assert_eq!(default_set.brushes.len(), 12);

        for b in &default_set.brushes {
            assert!(b.is_factory_default);
            assert!(b.factory_id.is_some());
            assert!(!BrushLibrary::is_modified_from_default(b));
            assert!(b.dynamics.spacing_pct <= 2.5, "{} spacing too wide", b.id);
        }
    }

    #[test]
    fn duplicate_customize_custom_set_and_reset_defaults_workflow() {
        let mut lib = BrushLibrary::with_factory_defaults();

        // 1. Create a new custom set
        let custom_set_id = lib
            .create_custom_set("Diwani Gold Studio", "مجموعة الديواني المذهب")
            .unwrap()
            .id
            .clone();

        // 2. Duplicate Thuluth Qalam into the custom set and customize it
        let dup = lib
            .duplicate_brush(DEFAULT_SET_ID, "qalam_thuluth", Some(&custom_set_id))
            .unwrap();
        assert!(!dup.is_factory_default);
        assert!(dup.factory_id.is_none());

        // 3. Customize a built-in default brush (qalam_naskh)
        let mut edited_naskh = lib.sets[0]
            .brushes
            .iter()
            .find(|b| b.id == "qalam_naskh")
            .unwrap()
            .clone();
        edited_naskh.nib.angle_deg = 74.0;
        edited_naskh.dynamics.streamline = 0.85;
        let saved = lib.customize_brush(DEFAULT_SET_ID, edited_naskh).unwrap();
        assert!(BrushLibrary::is_modified_from_default(&saved));

        // 4. Reset that single default brush back to factory 63 deg
        let restored = lib.reset_default_brush("qalam_naskh").unwrap();
        assert!((restored.nib.angle_deg - 63.0).abs() < 1e-4);
        assert!(!BrushLibrary::is_modified_from_default(&restored));

        // 5. Delete a factory brush and edit another, then run full default-set restore
        lib.delete_brush(DEFAULT_SET_ID, "qalam_ruqah").unwrap();
        assert_eq!(lib.sets[0].brushes.len(), 11);

        lib.reset_all_default_brushes();
        assert_eq!(lib.sets[0].brushes.len(), 12);
        // Custom set remains completely untouched
        assert_eq!(lib.sets.len(), 2);
        assert_eq!(lib.sets[1].brushes.len(), 1);
    }

    #[test]
    fn evaluates_144hz_qalam_stamp_and_generates_crisp_nib_mask() {
        let nastaliq = lookup_factory_brush("qalam_nastaliq").unwrap();
        let normal_stamp = evaluate_qalam_stamp(
            &nastaliq,
            StylusDynamicsInput {
                brush_size_px: 40.0,
                pressure: 0.85,
                tilt_rad: 0.30,
                azimuth_rad: 1.2,
                velocity_px_per_sec: 300.0,
                stroke_progress: 0.5,
            },
        );
        let tilted_corner = evaluate_qalam_stamp(
            &nastaliq,
            StylusDynamicsInput {
                brush_size_px: 40.0,
                pressure: 0.85,
                tilt_rad: 1.15, // Tilting onto nib corner creates finer hairline
                azimuth_rad: 1.2,
                velocity_px_per_sec: 300.0,
                stroke_progress: 0.5,
            },
        );
        assert!(tilted_corner.width_px < normal_stamp.width_px);
        assert!(normal_stamp.height_px < normal_stamp.width_px * 0.15);

        let mask = generate_nib_mask_alpha8(&nastaliq, 64);
        assert_eq!(mask.len(), 64 * 64);
        assert!(mask.iter().any(|&v| v == 255));
        assert!(mask.iter().any(|&v| v == 0));
    }

    #[test]
    fn protects_factory_set_from_deletion_and_roundtrips_json_export() {
        let mut lib = BrushLibrary::with_factory_defaults();
        assert!(matches!(
            lib.delete_custom_set(DEFAULT_SET_ID),
            Err(BrushLibraryError::CannotDeleteFactorySet)
        ));

        let exported = lib.export_set_json(DEFAULT_SET_ID).unwrap();
        let imported_id = lib.import_custom_set_json(&exported).unwrap().id.clone();
        assert_eq!(lib.sets.len(), 2);
        assert!(!lib.sets[1].is_factory_default);
        lib.delete_custom_set(&imported_id).unwrap();
        assert_eq!(lib.sets.len(), 1);
    }

    #[test]
    fn harakat_catalog_derives_matched_qalam_and_exports_svg() {
        let specs = all_harakat_specs();
        assert_eq!(specs.len(), 16);
        let fatha = lookup_harakat("fatha").unwrap();
        assert_eq!(fatha.zone, HarakatPlacementZone::UpperBand);
        let kasra = lookup_harakat("kasra").unwrap();
        assert_eq!(kasra.zone, HarakatPlacementZone::LowerBand);

        let thuluth = lookup_factory_brush("qalam_thuluth").unwrap();
        let harakat_qalam = derive_harakat_brush(&thuluth);
        assert_eq!(harakat_qalam.script, CalligraphyScript::Tashkeel);
        assert!(harakat_qalam.default_size_px < thuluth.default_size_px * 0.5);
        assert!(!harakat_qalam.is_factory_default);

        let svg = export_harakat_svg(&fatha, 42.0, "#F6EBD6");
        assert!(svg.contains("id=\"harakat-fatha\""));
        assert!(svg.contains("<polyline"));
    }
}
