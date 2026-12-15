use std::fs::{self, File};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

use procreate_import::{ColorSpace, DecodedTile, ProKhatBlendMode, ProcreateDocument, SilicaLayer};
use serde::Serialize;

use crate::procreate_jni::ProKhatLayerSink;

#[derive(Debug, Serialize)]
struct StoredArtworkManifest {
    artwork_id: String,
    name: String,
    width: u32,
    height: u32,
    tile_size: u32,
    dpi: f32,
    orientation: u8,
    flipped_horizontally: bool,
    flipped_vertically: bool,
    color_space: String,
    background_color: [f32; 4],
    background_hidden: bool,
    nodes: Vec<StoredNode>,
}

#[derive(Debug, Serialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
enum StoredNode {
    Group {
        name: String,
        hidden: bool,
        children: Vec<StoredNode>,
    },
    Raster {
        id: String,
        name: String,
        opacity: f32,
        hidden: bool,
        blend_mode: String,
        alpha_locked: bool,
        clipped: bool,
        is_reference: bool,
        has_mask: bool,
        tile_count: usize,
        mask_tile_count: usize,
    },
}

struct ActiveLayerState {
    id: String,
    layer_dir: PathBuf,
    tile_count: usize,
    mask_tile_count: usize,
}

pub struct CompressedGallerySink {
    gallery_root: PathBuf,
    artwork_id: String,
    staging_dir: PathBuf,
    final_dir: PathBuf,
    manifest: Option<StoredArtworkManifest>,
    node_stack: Vec<Vec<StoredNode>>,
    group_headers: Vec<(String, bool)>,
    active_layer: Option<ActiveLayerState>,
    next_layer_index: usize,
}

impl CompressedGallerySink {
    pub fn new(gallery_dir: impl AsRef<Path>) -> Self {
        Self {
            gallery_root: gallery_dir.as_ref().to_path_buf(),
            artwork_id: String::new(),
            staging_dir: PathBuf::new(),
            final_dir: PathBuf::new(),
            manifest: None,
            node_stack: vec![Vec::new()],
            group_headers: Vec::new(),
            active_layer: None,
            next_layer_index: 0,
        }
    }

    fn flush_active_layer_counts(&mut self) {
        let Some(active) = self.active_layer.take() else {
            return;
        };
        if let Some(current_list) = self.node_stack.last_mut() {
            if let Some(StoredNode::Raster {
                tile_count,
                mask_tile_count,
                ..
            }) = current_list.last_mut()
            {
                *tile_count = active.tile_count;
                *mask_tile_count = active.mask_tile_count;
            }
        }
    }
}

impl Drop for CompressedGallerySink {
    fn drop(&mut self) {
        if !self.staging_dir.as_os_str().is_empty() && self.staging_dir.exists() {
            let _ = fs::remove_dir_all(&self.staging_dir);
        }
    }
}

impl ProKhatLayerSink for CompressedGallerySink {
    fn begin_artwork(&mut self, doc: &ProcreateDocument) -> Result<String, String> {
        let stamp = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis())
            .unwrap_or(0);

        self.artwork_id = format!("procreate_{stamp}");
        self.staging_dir = self.gallery_root.join(format!(".{}.staging", self.artwork_id));
        self.final_dir = self.gallery_root.join(&self.artwork_id);

        fs::create_dir_all(self.staging_dir.join("tiles"))
            .map_err(|e| format!("failed to create staging dir: {e}"))?;

        let color_space = match &doc.color_profile {
            ColorSpace::DisplayP3 => "display_p3".to_owned(),
            ColorSpace::SRgb => "srgb".to_owned(),
            ColorSpace::UnknownFallbackSRgb(raw) => format!("srgb_fallback:{raw}"),
        };

        self.manifest = Some(StoredArtworkManifest {
            artwork_id: self.artwork_id.clone(),
            name: doc.name.clone(),
            width: doc.width,
            height: doc.height,
            tile_size: doc.tile_size,
            dpi: doc.dpi,
            orientation: doc.orientation,
            flipped_horizontally: doc.flipped_horizontally,
            flipped_vertically: doc.flipped_vertically,
            color_space,
            background_color: doc.background_color,
            background_hidden: doc.background_hidden,
            nodes: Vec::new(),
        });

        Ok(self.artwork_id.clone())
    }

    fn begin_group(&mut self, name: &str, hidden: bool) -> Result<(), String> {
        self.flush_active_layer_counts();
        self.group_headers.push((name.to_owned(), hidden));
        self.node_stack.push(Vec::new());
        Ok(())
    }

    fn end_group(&mut self) -> Result<(), String> {
        self.flush_active_layer_counts();
        let children = self
            .node_stack
            .pop()
            .ok_or_else(|| "unbalanced end_group call".to_owned())?;
        let (name, hidden) = self
            .group_headers
            .pop()
            .ok_or_else(|| "missing group header".to_owned())?;

        if let Some(parent) = self.node_stack.last_mut() {
            parent.push(StoredNode::Group {
                name,
                hidden,
                children,
            });
        }
        Ok(())
    }

    fn begin_raster_layer(&mut self, layer: &SilicaLayer) -> Result<(), String> {
        self.flush_active_layer_counts();

        let id = format!("layer_{:04}", self.next_layer_index);
        self.next_layer_index += 1;

        let layer_dir = self.staging_dir.join("tiles").join(&id);
        fs::create_dir_all(&layer_dir)
            .map_err(|e| format!("failed to create tile dir for {id}: {e}"))?;

        let node = StoredNode::Raster {
            id: id.clone(),
            name: layer.name.clone(),
            opacity: layer.opacity,
            hidden: layer.hidden,
            blend_mode: blend_mode_key(layer.blend_mode).to_owned(),
            alpha_locked: layer.alpha_locked,
            clipped: layer.clipped,
            is_reference: layer.is_reference,
            has_mask: layer.mask_uuid.is_some(),
            tile_count: 0,
            mask_tile_count: 0,
        };

        self.node_stack
            .last_mut()
            .ok_or_else(|| "missing root node list".to_owned())?
            .push(node);

        self.active_layer = Some(ActiveLayerState {
            id,
            layer_dir,
            tile_count: 0,
            mask_tile_count: 0,
        });
        Ok(())
    }

    fn write_tile(&mut self, tile: DecodedTile, is_mask: bool) -> Result<(), String> {
        if tile.rgba8.chunks_exact(4).all(|px| px[3] == 0) {
            return Ok(());
        }

        let active = self
            .active_layer
            .as_mut()
            .ok_or_else(|| "write_tile called without an active raster layer".to_owned())?;

        let prefix = if is_mask { "m" } else { "c" };
        let filename = format!("{prefix}_{}_{}.lz4", tile.coord.col, tile.coord.row);
        let tile_path = active.layer_dir.join(filename);

        let compressed = lz4_flex::block::compress_prepend_size(&tile.rgba8);
        let mut file =
            File::create(&tile_path).map_err(|e| format!("failed to write {}: {e}", active.id))?;
        file.write_all(&(tile.width as u16).to_le_bytes())
            .and_then(|_| file.write_all(&(tile.height as u16).to_le_bytes()))
            .and_then(|_| file.write_all(&compressed))
            .map_err(|e| format!("tile flush error: {e}"))?;

        if is_mask {
            active.mask_tile_count += 1;
        } else {
            active.tile_count += 1;
        }
        Ok(())
    }

    fn finish_artwork(&mut self) -> Result<(), String> {
        self.flush_active_layer_counts();
        let mut manifest = self
            .manifest
            .take()
            .ok_or_else(|| "finish_artwork called before begin_artwork".to_owned())?;

        manifest.nodes = self.node_stack.pop().unwrap_or_default();

        let manifest_json = serde_json::to_vec_pretty(&manifest)
            .map_err(|e| format!("manifest serialization error: {e}"))?;
        fs::write(self.staging_dir.join("artwork.json"), manifest_json)
            .map_err(|e| format!("failed to write artwork.json: {e}"))?;

        fs::rename(&self.staging_dir, &self.final_dir)
            .map_err(|e| format!("failed to commit gallery artwork: {e}"))?;
        self.staging_dir.clear();
        Ok(())
    }
}

fn blend_mode_key(mode: ProKhatBlendMode) -> &'static str {
    use ProKhatBlendMode::*;
    match mode {
        Normal => "normal",
        Multiply => "multiply",
        Screen => "screen",
        LinearDodgeAdd => "add",
        Lighten => "lighten",
        Exclusion => "exclusion",
        Difference => "difference",
        Subtract => "subtract",
        LinearBurn => "linear_burn",
        ColorDodge => "color_dodge",
        ColorBurn => "color_burn",
        Overlay => "overlay",
        HardLight => "hard_light",
        Color => "color",
        Luminosity => "luminosity",
        Hue => "hue",
        Saturation => "saturation",
        SoftLight => "soft_light",
        Darken => "darken",
        HardMix => "hard_mix",
        VividLight => "vivid_light",
        LinearLight => "linear_light",
        PinLight => "pin_light",
        LighterColor => "lighter_color",
        DarkerColor => "darker_color",
        Divide => "divide",
    }
}
