#![cfg(target_os = "android")]

use std::fs::{self, File};
use std::io::BufWriter;
use std::path::{Path, PathBuf};

use image::{Rgba, RgbaImage};
use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use procreate_export::{
    write_procreate_archive_streaming, ExportDocumentMeta, ExportError, ExportTileSource,
    StreamingExportNode, StreamingRasterLayer,
};
use procreate_import::{AlphaMode, ColorSpace, ProKhatBlendMode};
use serde::Deserialize;

#[derive(Deserialize)]
struct StoredArtworkManifest {
    name: String,
    width: u32,
    height: u32,
    tile_size: u32,
    dpi: f32,
    color_space: String,
    background_color: [f32; 4],
    background_hidden: bool,
    nodes: Vec<StoredNode>,
}

#[derive(Deserialize)]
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
    },
}

struct DiskTileSource {
    tiles_root: PathBuf,
}

impl ExportTileSource for DiskTileSource {
    fn for_each_tile<F>(
        &mut self,
        source_id: &str,
        is_mask: bool,
        mut emit: F,
    ) -> Result<(), ExportError>
    where
        F: FnMut(u32, u32, u32, u32, &[u8]) -> Result<(), ExportError>,
    {
        let layer_dir = self.tiles_root.join(source_id);
        let Ok(entries) = fs::read_dir(&layer_dir) else {
            return Ok(());
        };
        let prefix = if is_mask { "m_" } else { "c_" };

        for entry in entries.flatten() {
            let fname = entry.file_name();
            let Some(name) = fname.to_str() else { continue };
            let Some(rest) = name.strip_prefix(prefix).and_then(|s| s.strip_suffix(".lz4")) else {
                continue;
            };
            let Some((col_s, row_s)) = rest.split_once('_') else { continue };
            let (Ok(col), Ok(row)) = (col_s.parse::<u32>(), row_s.parse::<u32>()) else { continue };

            let blob = fs::read(entry.path())?;
            if blob.len() < 4 {
                continue;
            }
            let tw = u16::from_le_bytes([blob[0], blob[1]]) as u32;
            let th = u16::from_le_bytes([blob[2], blob[3]]) as u32;
            let pixels = lz4_flex::block::decompress_size_prepended(&blob[4..])
                .map_err(|e| ExportError::InvalidInput(format!("tile decompress error: {e}")))?;

            emit(col, row, tw, th, &pixels)?;
        }
        Ok(())
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_io_ProcreateSafExporter_nativeExportProcreatePath<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    artwork_dir: JString<'local>,
    output_path: JString<'local>,
) -> jstring {
    let in_dir: String = match env.get_string(&artwork_dir) {
        Ok(s) => s.into(),
        Err(e) => return make_jstring(&env, &format!("ERR|Bad artworkDir: {e}")),
    };
    let out_file: String = match env.get_string(&output_path) {
        Ok(s) => s.into(),
        Err(e) => return make_jstring(&env, &format!("ERR|Bad outputPath: {e}")),
    };

    match run_streaming_export(Path::new(&in_dir), Path::new(&out_file)) {
        Ok(()) => make_jstring(&env, "OK"),
        Err(msg) => make_jstring(&env, &format!("ERR|{msg}")),
    }
}

fn run_streaming_export(artwork_dir: &Path, output_path: &Path) -> Result<(), String> {
    let raw_json = fs::read(artwork_dir.join("artwork.json"))
        .map_err(|e| format!("failed to read artwork.json: {e}"))?;
    let manifest: StoredArtworkManifest =
        serde_json::from_slice(&raw_json).map_err(|e| format!("invalid artwork.json: {e}"))?;

    let color_profile = match manifest.color_space.as_str() {
        "display_p3" => ColorSpace::DisplayP3,
        "srgb" => ColorSpace::SRgb,
        other => ColorSpace::UnknownFallbackSRgb(other.to_owned()),
    };

    let meta = ExportDocumentMeta {
        name: manifest.name,
        width: manifest.width,
        height: manifest.height,
        tile_size: manifest.tile_size,
        dpi: manifest.dpi,
        color_profile,
        background_color: manifest.background_color,
        background_hidden: manifest.background_hidden,
    };

    let tiles_root = artwork_dir.join("tiles");
    let nodes = map_nodes(&manifest.nodes);
    let mut tile_source = DiskTileSource {
        tiles_root: tiles_root.clone(),
    };

    // Build a bounded <= 512 px thumbnail by sampling tiles directly (uses < 1.5 MB RAM even for 8K canvases)
    let preview = build_low_ram_thumbnail(&meta, &nodes, &mut tile_source);

    let file = File::create(output_path)
        .map_err(|e| format!("failed to create {}: {e}", output_path.display()))?;
    write_procreate_archive_streaming(
        BufWriter::new(file),
        &meta,
        &nodes,
        AlphaMode::Premultiplied,
        &mut tile_source,
        Some(&preview),
    )
    .map_err(|e| e.to_string())
}

fn map_nodes(nodes: &[StoredNode]) -> Vec<StreamingExportNode> {
    nodes
        .iter()
        .map(|n| match n {
            StoredNode::Group { name, hidden, children } => StreamingExportNode::Group {
                name: name.clone(),
                hidden: *hidden,
                children: map_nodes(children),
            },
            StoredNode::Raster {
                id,
                name,
                opacity,
                hidden,
                blend_mode,
                alpha_locked,
                clipped,
                is_reference,
                has_mask,
            } => StreamingExportNode::Raster(StreamingRasterLayer {
                source_id: id.clone(),
                name: name.clone(),
                opacity: *opacity,
                hidden: *hidden,
                blend_mode: parse_blend_mode_key(blend_mode),
                alpha_locked: *alpha_locked,
                clipped: *clipped,
                is_reference: *is_reference,
                has_mask: *has_mask,
            }),
        })
        .collect()
}

fn build_low_ram_thumbnail(
    meta: &ExportDocumentMeta,
    nodes: &[StreamingExportNode],
    tile_source: &mut DiskTileSource,
) -> RgbaImage {
    let max_edge = 512.0f32;
    let scale = (max_edge / meta.width.max(meta.height).max(1) as f32).min(1.0);
    let thumb_w = ((meta.width as f32 * scale).round() as u32).max(1);
    let thumb_h = ((meta.height as f32 * scale).round() as u32).max(1);

    let bg = if meta.background_hidden {
        [0, 0, 0, 0]
    } else {
        [
            (meta.background_color[0].clamp(0.0, 1.0) * 255.0) as u8,
            (meta.background_color[1].clamp(0.0, 1.0) * 255.0) as u8,
            (meta.background_color[2].clamp(0.0, 1.0) * 255.0) as u8,
            (meta.background_color[3].clamp(0.0, 1.0) * 255.0) as u8,
        ]
    };

    let mut img = RgbaImage::from_pixel(thumb_w, thumb_h, Rgba(bg));
    let mut visible = Vec::new();
    collect_visible(nodes, &mut visible);
    visible.reverse();

    for layer in visible {
        let opacity = layer.opacity.clamp(0.0, 1.0);
        let _ = tile_source.for_each_tile(&layer.source_id, false, |col, row, tw, th, pixels| {
            let ox = col * meta.tile_size;
            let oy = row * meta.tile_size;
            let x_start = ((ox as f32 * scale).floor() as u32).min(thumb_w);
            let x_end = (((ox + tw) as f32 * scale).ceil() as u32).min(thumb_w);
            let y_start = ((oy as f32 * scale).floor() as u32).min(thumb_h);
            let y_end = (((oy + th) as f32 * scale).ceil() as u32).min(thumb_h);

            for ty in y_start..y_end {
                let src_y = ((ty as f32 / scale) as u32).saturating_sub(oy).min(th.saturating_sub(1));
                for tx in x_start..x_end {
                    let src_x = ((tx as f32 / scale) as u32).saturating_sub(ox).min(tw.saturating_sub(1));
                    let i = ((src_y * tw + src_x) * 4) as usize;
                    let sa = (pixels[i + 3] as f32 / 255.0) * opacity;
                    if sa <= 0.0 {
                        continue;
                    }
                    let inv = 1.0 - sa;
                    let dst = img.get_pixel_mut(tx, ty);
                    for c in 0..3 {
                        dst[c] = ((pixels[i + c] as f32 * opacity) + (dst[c] as f32 * inv))
                            .clamp(0.0, 255.0)
                            .round() as u8;
                    }
                    dst[3] = ((sa + (dst[3] as f32 / 255.0) * inv) * 255.0)
                        .clamp(0.0, 255.0)
                        .round() as u8;
                }
            }
            Ok(())
        });
    }

    img
}

fn collect_visible<'a>(nodes: &'a [StreamingExportNode], out: &mut Vec<&'a StreamingRasterLayer>) {
    for n in nodes {
        match n {
            StreamingExportNode::Group { hidden, children, .. } if !hidden => {
                collect_visible(children, out);
            }
            StreamingExportNode::Raster(r) if !r.hidden => out.push(r),
            _ => {}
        }
    }
}

fn parse_blend_mode_key(k: &str) -> ProKhatBlendMode {
    use ProKhatBlendMode::*;
    match k {
        "multiply" => Multiply,
        "screen" => Screen,
        "add" => LinearDodgeAdd,
        "lighten" => Lighten,
        "exclusion" => Exclusion,
        "difference" => Difference,
        "subtract" => Subtract,
        "linear_burn" => LinearBurn,
        "color_dodge" => ColorDodge,
        "color_burn" => ColorBurn,
        "overlay" => Overlay,
        "hard_light" => HardLight,
        "color" => Color,
        "luminosity" => Luminosity,
        "hue" => Hue,
        "saturation" => Saturation,
        "soft_light" => SoftLight,
        "darken" => Darken,
        "hard_mix" => HardMix,
        "vivid_light" => VividLight,
        "linear_light" => LinearLight,
        "pin_light" => PinLight,
        "lighter_color" => LighterColor,
        "darker_color" => DarkerColor,
        "divide" => Divide,
        _ => Normal,
    }
}

fn make_jstring(env: &JNIEnv, text: &str) -> jstring {
    env.new_string(text)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
