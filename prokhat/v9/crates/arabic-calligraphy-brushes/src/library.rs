use std::fs;
use std::path::Path;

use serde::{Deserialize, Serialize};
use thiserror::Error;

use crate::defaults::{factory_arabic_calligraphy_set, lookup_factory_brush, DEFAULT_SET_ID};
use crate::model::{BrushSet, CalligraphyBrush};

#[derive(Debug, Error)]
pub enum BrushLibraryError {
    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),
    #[error("JSON serialization error: {0}")]
    Json(#[from] serde_json::Error),
    #[error("brush set not found: {0}")]
    SetNotFound(String),
    #[error("brush not found: {0}")]
    BrushNotFound(String),
    #[error("cannot delete the built-in default Arabic Calligraphy set")]
    CannotDeleteFactorySet,
    #[error("brush '{0}' is not a default brush and has no factory snapshot to reset to")]
    NotAFactoryBrush(String),
    #[error("set name cannot be empty")]
    EmptyName,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct BrushLibrary {
    pub schema_version: u32,
    pub sets: Vec<BrushSet>,
    next_custom_id: u64,
}

impl Default for BrushLibrary {
    fn default() -> Self {
        Self::with_factory_defaults()
    }
}

impl BrushLibrary {
    /// Initializes a fresh library with the default Arabic Calligraphy set pre-installed.
    pub fn with_factory_defaults() -> Self {
        Self {
            schema_version: 1,
            sets: vec![factory_arabic_calligraphy_set()],
            next_custom_id: 1,
        }
    }

    /// Loads library JSON from disk, falling back to factory defaults if missing,
    /// and ensures the built-in Arabic Calligraphy set is always present.
    pub fn load_or_init(path: impl AsRef<Path>) -> Result<Self, BrushLibraryError> {
        let p = path.as_ref();
        if !p.exists() {
            return Ok(Self::with_factory_defaults());
        }
        let raw = fs::read_to_string(p)?;
        let mut lib: Self = serde_json::from_str(&raw)?;
        lib.ensure_default_set_present();
        Ok(lib)
    }

    pub fn save_to_file(&self, path: impl AsRef<Path>) -> Result<(), BrushLibraryError> {
        if let Some(parent) = path.as_ref().parent() {
            fs::create_dir_all(parent)?;
        }
        let json = serde_json::to_string_pretty(self)?;
        fs::write(path, json)?;
        Ok(())
    }

    pub fn to_json(&self) -> Result<String, BrushLibraryError> {
        Ok(serde_json::to_string_pretty(self)?)
    }

    pub fn from_json(raw: &str) -> Result<Self, BrushLibraryError> {
        let mut lib: Self = serde_json::from_str(raw)?;
        lib.ensure_default_set_present();
        Ok(lib)
    }

    fn ensure_default_set_present(&mut self) {
        if !self.sets.iter().any(|s| s.id == DEFAULT_SET_ID) {
            self.sets.insert(0, factory_arabic_calligraphy_set());
        }
    }

    fn alloc_id(&mut self, prefix: &str) -> String {
        let n = self.next_custom_id;
        self.next_custom_id += 1;
        format!("{prefix}_{n}")
    }

    /// Creates and appends a new custom user brush set.
    pub fn create_custom_set(
        &mut self,
        name_en: impl Into<String>,
        name_ar: impl Into<String>,
    ) -> Result<&BrushSet, BrushLibraryError> {
        let en = name_en.into().trim().to_owned();
        let ar = name_ar.into().trim().to_owned();
        if en.is_empty() && ar.is_empty() {
            return Err(BrushLibraryError::EmptyName);
        }
        let id = self.alloc_id("custom_set");
        let display_en = if en.is_empty() { ar.clone() } else { en };
        let display_ar = if ar.is_empty() { display_en.clone() } else { ar };
        self.sets.push(BrushSet {
            id,
            name_en: display_en,
            name_ar: display_ar,
            is_factory_default: false,
            brushes: Vec::new(),
        });
        Ok(self.sets.last().unwrap())
    }

    pub fn rename_set(
        &mut self,
        set_id: &str,
        new_name_en: impl Into<String>,
        new_name_ar: impl Into<String>,
    ) -> Result<(), BrushLibraryError> {
        let en = new_name_en.into().trim().to_owned();
        let ar = new_name_ar.into().trim().to_owned();
        if en.is_empty() && ar.is_empty() {
            return Err(BrushLibraryError::EmptyName);
        }
        let set = self
            .sets
            .iter_mut()
            .find(|s| s.id == set_id)
            .ok_or_else(|| BrushLibraryError::SetNotFound(set_id.to_owned()))?;
        if !en.is_empty() {
            set.name_en = en;
        }
        if !ar.is_empty() {
            set.name_ar = ar;
        }
        Ok(())
    }

    pub fn delete_custom_set(&mut self, set_id: &str) -> Result<(), BrushLibraryError> {
        let idx = self
            .sets
            .iter()
            .position(|s| s.id == set_id)
            .ok_or_else(|| BrushLibraryError::SetNotFound(set_id.to_owned()))?;
        if self.sets[idx].is_factory_default {
            return Err(BrushLibraryError::CannotDeleteFactorySet);
        }
        self.sets.remove(idx);
        Ok(())
    }

    /// Duplicates any brush (default or custom) into the same set or into another custom set.
    /// The duplicated brush becomes an independent editable custom brush (`is_factory_default = false`).
    pub fn duplicate_brush(
        &mut self,
        source_set_id: &str,
        brush_id: &str,
        target_set_id: Option<&str>,
    ) -> Result<CalligraphyBrush, BrushLibraryError> {
        let source = self
            .sets
            .iter()
            .find(|s| s.id == source_set_id)
            .ok_or_else(|| BrushLibraryError::SetNotFound(source_set_id.to_owned()))?
            .brushes
            .iter()
            .find(|b| b.id == brush_id)
            .ok_or_else(|| BrushLibraryError::BrushNotFound(brush_id.to_owned()))?
            .clone();

        let dest_id = target_set_id.unwrap_or(source_set_id).to_owned();
        let new_id = self.alloc_id("custom_brush");

        let mut copy = source;
        copy.id = new_id;
        copy.name_en = format!("{} Copy", copy.name_en);
        copy.name_ar = format!("{} (نسخة)", copy.name_ar);
        copy.is_factory_default = false;
        copy.factory_id = None;

        let dest_set = self
            .sets
            .iter_mut()
            .find(|s| s.id == dest_id)
            .ok_or(BrushLibraryError::SetNotFound(dest_id))?;
        dest_set.brushes.push(copy.clone());
        Ok(copy)
    }

    /// Saves customized settings for any brush (default or custom), clamping values to safe ranges.
    pub fn customize_brush(
        &mut self,
        set_id: &str,
        mut updated: CalligraphyBrush,
    ) -> Result<CalligraphyBrush, BrushLibraryError> {
        updated.sanitize();
        let set = self
            .sets
            .iter_mut()
            .find(|s| s.id == set_id)
            .ok_or_else(|| BrushLibraryError::SetNotFound(set_id.to_owned()))?;
        let slot = set
            .brushes
            .iter_mut()
            .find(|b| b.id == updated.id)
            .ok_or_else(|| BrushLibraryError::BrushNotFound(updated.id.clone()))?;

        // Preserve factory identity metadata so default brushes can always be reset later.
        updated.is_factory_default = slot.is_factory_default;
        updated.factory_id = slot.factory_id.clone();
        *slot = updated.clone();
        Ok(updated)
    }

    /// Adds a brand-new custom brush to a set.
    pub fn add_custom_brush(
        &mut self,
        set_id: &str,
        mut brush: CalligraphyBrush,
    ) -> Result<CalligraphyBrush, BrushLibraryError> {
        brush.sanitize();
        brush.id = self.alloc_id("custom_brush");
        brush.is_factory_default = false;
        brush.factory_id = None;
        let set = self
            .sets
            .iter_mut()
            .find(|s| s.id == set_id)
            .ok_or_else(|| BrushLibraryError::SetNotFound(set_id.to_owned()))?;
        set.brushes.push(brush.clone());
        Ok(brush)
    }

    pub fn delete_brush(&mut self, set_id: &str, brush_id: &str) -> Result<(), BrushLibraryError> {
        let set = self
            .sets
            .iter_mut()
            .find(|s| s.id == set_id)
            .ok_or_else(|| BrushLibraryError::SetNotFound(set_id.to_owned()))?;
        let idx = set
            .brushes
            .iter()
            .position(|b| b.id == brush_id)
            .ok_or_else(|| BrushLibraryError::BrushNotFound(brush_id.to_owned()))?;
        set.brushes.remove(idx);
        Ok(())
    }

    /// Resets a single built-in default brush back to its exact original factory settings.
    pub fn reset_default_brush(&mut self, brush_id: &str) -> Result<CalligraphyBrush, BrushLibraryError> {
        let default_set = self
            .sets
            .iter_mut()
            .find(|s| s.id == DEFAULT_SET_ID)
            .ok_or_else(|| BrushLibraryError::SetNotFound(DEFAULT_SET_ID.to_owned()))?;

        let slot = default_set
            .brushes
            .iter_mut()
            .find(|b| b.id == brush_id)
            .ok_or_else(|| BrushLibraryError::BrushNotFound(brush_id.to_owned()))?;

        let factory_key = slot
            .factory_id
            .as_deref()
            .ok_or_else(|| BrushLibraryError::NotAFactoryBrush(brush_id.to_owned()))?;

        let pristine = lookup_factory_brush(factory_key)
            .ok_or_else(|| BrushLibraryError::NotAFactoryBrush(brush_id.to_owned()))?;

        *slot = pristine.clone();
        Ok(pristine)
    }

    /// Restores ALL built-in Arabic Calligraphy brushes to their original factory settings
    /// (reverting edits and restoring any deleted factory brushes) while preserving:
    ///   1. Any custom brushes the user duplicated into the default set, AND
    ///   2. All user-created custom brush sets.
    pub fn reset_all_default_brushes(&mut self) -> &BrushSet {
        let pristine_set = factory_arabic_calligraphy_set();
        if let Some(existing) = self.sets.iter_mut().find(|s| s.id == DEFAULT_SET_ID) {
            let user_extras: Vec<CalligraphyBrush> = existing
                .brushes
                .iter()
                .filter(|b| !b.is_factory_default)
                .cloned()
                .collect();

            existing.name_en = pristine_set.name_en;
            existing.name_ar = pristine_set.name_ar;
            existing.brushes = pristine_set.brushes;
            existing.brushes.extend(user_extras);
        } else {
            self.sets.insert(0, pristine_set);
        }
        self.sets.iter().find(|s| s.id == DEFAULT_SET_ID).unwrap()
    }

    /// Returns true if a factory default brush has been customized away from its original parameters.
    pub fn is_modified_from_default(brush: &CalligraphyBrush) -> bool {
        let Some(fid) = brush.factory_id.as_deref() else {
            return false;
        };
        match lookup_factory_brush(fid) {
            Some(pristine) => !brush.settings_equal(&pristine),
            None => false,
        }
    }

    /// Exports a single brush set as portable JSON for sharing or backup.
    pub fn export_set_json(&self, set_id: &str) -> Result<String, BrushLibraryError> {
        let set = self
            .sets
            .iter()
            .find(|s| s.id == set_id)
            .ok_or_else(|| BrushLibraryError::SetNotFound(set_id.to_owned()))?;
        Ok(serde_json::to_string_pretty(set)?)
    }

    /// Imports a portable JSON brush set as a new editable custom set.
    pub fn import_custom_set_json(&mut self, raw: &str) -> Result<&BrushSet, BrushLibraryError> {
        let mut imported: BrushSet = serde_json::from_str(raw)?;
        imported.id = self.alloc_id("custom_set");
        imported.is_factory_default = false;
        for b in &mut imported.brushes {
            b.sanitize();
            b.id = self.alloc_id("custom_brush");
            b.is_factory_default = false;
            b.factory_id = None;
        }
        self.sets.push(imported);
        Ok(self.sets.last().unwrap())
    }
}
