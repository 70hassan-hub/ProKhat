use std::io::{Cursor, Seek, Write};

use image::{imageops::FilterType, ImageFormat, RgbaImage};
use plist::{Dictionary, Uid, Value};
use procreate_import::{ColorSpace, ProKhatBlendMode};
use thiserror::Error;
use uuid::Uuid;
use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipWriter};

#[derive(Debug, Error)]
pub enum ExportError {
    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),
    #[error("ZIP write error: {0}")]
    Zip(#[from] zip::result::ZipError),
    #[error("plist serialization error: {0}")]
    Plist(#[from] plist::Error),
    #[error("thumbnail encode error: {0}")]
    Image(#[from] image::ImageError),
    #[error("invalid export parameters: {0}")]
    InvalidInput(String),
}

#[derive(Debug, Clone)]
pub struct ExportDocumentMeta {
    pub name: String,
    pub width: u32,
    pub height: u32,
    pub tile_size: u32,
    pub dpi: f32,
    pub color_profile: ColorSpace,
    pub background_color: [f32; 4],
    pub background_hidden: bool,
}

#[derive(Debug, Clone)]
pub enum ExportNode {
    Group {
        name: String,
        hidden: bool,
        children: Vec<ExportNode>,
    },
    Raster(ExportRasterLayer),
}

#[derive(Debug, Clone)]
pub struct ExportRasterLayer {
    pub name: String,
    pub opacity: f32,
    pub hidden: bool,
    pub blend_mode: ProKhatBlendMode,
    pub alpha_locked: bool,
    pub clipped: bool,
    pub is_reference: bool,
    pub rgba8: Vec<u8>,
    pub mask_rgba8: Option<Vec<u8>>,
}

pub fn to_silica_blend_id(mode: ProKhatBlendMode) -> i64 {
    use ProKhatBlendMode::*;
    match mode {
        Normal => 0,
        Multiply => 1,
        Screen => 2,
        LinearDodgeAdd => 3,
        Lighten => 4,
        Exclusion => 5,
        Difference => 6,
        Subtract => 7,
        LinearBurn => 8,
        ColorDodge => 9,
        ColorBurn => 10,
        Overlay => 11,
        HardLight => 12,
        Color => 13,
        Luminosity => 14,
        Hue => 15,
        Saturation => 16,
        SoftLight => 17,
        Darken => 19,
        HardMix => 20,
        VividLight => 21,
        LinearLight => 22,
        PinLight => 23,
        LighterColor => 24,
        DarkerColor => 25,
        Divide => 26,
    }
}

pub fn write_procreate_archive<W: Write + Seek>(
    writer: W,
    meta: &ExportDocumentMeta,
    layers: &[ExportNode],
    flattened_preview: Option<&RgbaImage>,
) -> Result<(), ExportError> {
    if meta.width == 0 || meta.height == 0 || meta.tile_size == 0 {
        return Err(ExportError::InvalidInput("canvas and tile sizes must be positive".into()));
    }

    let mut zip = ZipWriter::new(writer);
    let stored = SimpleFileOptions::default().compression_method(CompressionMethod::Stored);

    if let Some(preview) = flattened_preview {
        let thumb_png = encode_quicklook_thumbnail(preview)?;
        zip.start_file("QuickLook/Thumbnail.png", stored)?;
        zip.write_all(&thumb_png)?;
    }

    let mut builder = KeyedArchiveBuilder::new();
    let layer_uids = write_nodes_and_chunks(&mut zip, stored, meta, layers, &mut builder)?;

    let plist_bytes = builder.finish(meta, layer_uids)?;
    zip.start_file("Document.archive", stored)?;
    zip.write_all(&plist_bytes)?;

    zip.finish()?;
    Ok(())
}

fn encode_quicklook_thumbnail(src: &RgbaImage) -> Result<Vec<u8>, ExportError> {
    let max_edge = 1024u32;
    let (w, h) = src.dimensions();
    let resized = if w > max_edge || h > max_edge {
        let scale = max_edge as f32 / (w.max(h) as f32);
        let nw = ((w as f32 * scale).round() as u32).max(1);
        let nh = ((h as f32 * scale).round() as u32).max(1);
        image::imageops::resize(src, nw, nh, FilterType::Triangle)
    } else {
        src.clone()
    };

    let mut out = Vec::new();
    resized.write_to(&mut Cursor::new(&mut out), ImageFormat::Png)?;
    Ok(out)
}

fn write_nodes_and_chunks<W: Write + Seek>(
    zip: &mut ZipWriter<W>,
    opts: SimpleFileOptions,
    meta: &ExportDocumentMeta,
    nodes: &[ExportNode],
    builder: &mut KeyedArchiveBuilder,
) -> Result<Vec<Value>, ExportError> {
    let mut uids = Vec::with_capacity(nodes.len());

    for node in nodes {
        match node {
            ExportNode::Group { name, hidden, children } => {
                let child_uids = write_nodes_and_chunks(zip, opts, meta, children, builder)?;
                let group_uid = builder.push_group(name, *hidden, child_uids);
                uids.push(Value::Uid(group_uid));
            }
            ExportNode::Raster(layer) => {
                let expected = (meta.width as usize) * (meta.height as usize) * 4;
                if layer.rgba8.len() != expected {
                    return Err(ExportError::InvalidInput(format!(
                        "layer '{}' buffer length {} != expected {}",
                        layer.name,
                        layer.rgba8.len(),
                        expected
                    )));
                }

                let layer_uuid = Uuid::new_v4().to_string().to_uppercase();
                write_layer_tiles_lz4(zip, opts, meta, &layer_uuid, &layer.rgba8)?;

                let mask_uid = if let Some(mask_rgba) = &layer.mask_rgba8 {
                    if mask_rgba.len() != expected {
                        return Err(ExportError::InvalidInput(format!(
                            "mask for '{}' has invalid byte length",
                            layer.name
                        )));
                    }
                    let mask_uuid = Uuid::new_v4().to_string().to_uppercase();
                    write_layer_tiles_lz4(zip, opts, meta, &mask_uuid, mask_rgba)?;
                    Some(builder.push_mask_layer(&mask_uuid))
                } else {
                    None
                };

                let layer_uid = builder.push_raster_layer(&layer_uuid, layer, mask_uid);
                uids.push(Value::Uid(layer_uid));
            }
        }
    }

    Ok(uids)
}

fn write_layer_tiles_lz4<W: Write + Seek>(
    zip: &mut ZipWriter<W>,
    opts: SimpleFileOptions,
    meta: &ExportDocumentMeta,
    uuid: &str,
    rgba8: &[u8],
) -> Result<(), ExportError> {
    let ts = meta.tile_size;
    let cols = meta.width.div_ceil(ts);
    let rows = meta.height.div_ceil(ts);
    let mut tile_buf = Vec::new();

    for row in 0..rows {
        for col in 0..cols {
            let x0 = col * ts;
            let y0 = row * ts;
            let tw = ts.min(meta.width - x0);
            let th = ts.min(meta.height - y0);

            tile_buf.clear();
            tile_buf.reserve((tw * th * 4) as usize);

            let mut any_opaque = false;
            for ty in (0..th).rev() {
                let src_y = y0 + ty;
                let start = ((src_y * meta.width + x0) * 4) as usize;
                let end = start + (tw as usize) * 4;
                let row_slice = &rgba8[start..end];
                if !any_opaque && row_slice.chunks_exact(4).any(|px| px[3] != 0) {
                    any_opaque = true;
                }
                tile_buf.extend_from_slice(row_slice);
            }

            if !any_opaque {
                continue;
            }

            let compressed = lz4_flex::block::compress(&tile_buf);
            let entry_name = format!("{uuid}/{col}~{row}.lz4");
            zip.start_file(entry_name, opts)?;
            zip.write_all(&compressed)?;
        }
    }
    Ok(())
}

struct KeyedArchiveBuilder {
    objects: Vec<Value>,
    group_class_uid: Uid,
    layer_class_uid: Uid,
    array_class_uid: Uid,
    profile_class_uid: Uid,
}

impl KeyedArchiveBuilder {
    fn new() -> Self {
        let mut objects = vec![Value::String("$null".into())];
        let push_class = |objs: &mut Vec<Value>, name: &str| -> Uid {
            let mut d = Dictionary::new();
            d.insert("$classname".into(), Value::String(name.into()));
            d.insert(
                "$classes".into(),
                Value::Array(vec![Value::String(name.into()), Value::String("NSObject".into())]),
            );
            let idx = objs.len() as u64;
            objs.push(Value::Dictionary(d));
            Uid::new(idx)
        };

        let group_class_uid = push_class(&mut objects, "SilicaGroup");
        let layer_class_uid = push_class(&mut objects, "SilicaLayer");
        let array_class_uid = push_class(&mut objects, "NSMutableArray");
        let profile_class_uid = push_class(&mut objects, "SiColorProfile");

        Self {
            objects,
            group_class_uid,
            layer_class_uid,
            array_class_uid,
            profile_class_uid,
        }
    }

    fn push_val(&mut self, val: Value) -> Uid {
        let idx = self.objects.len() as u64;
        self.objects.push(val);
        Uid::new(idx)
    }

    fn push_ns_array(&mut self, items: Vec<Value>) -> Uid {
        let mut d = Dictionary::new();
        d.insert("$class".into(), Value::Uid(self.array_class_uid));
        d.insert("NS.objects".into(), Value::Array(items));
        self.push_val(Value::Dictionary(d))
    }

    fn push_group(&mut self, name: &str, hidden: bool, children: Vec<Value>) -> Uid {
        let name_uid = self.push_val(Value::String(name.into()));
        let children_uid = self.push_ns_array(children);
        let mut d = Dictionary::new();
        d.insert("$class".into(), Value::Uid(self.group_class_uid));
        d.insert("name".into(), Value::Uid(name_uid));
        d.insert("isHidden".into(), Value::Boolean(hidden));
        d.insert("children".into(), Value::Uid(children_uid));
        self.push_val(Value::Dictionary(d))
    }

    fn push_mask_layer(&mut self, mask_uuid: &str) -> Uid {
        let uuid_uid = self.push_val(Value::String(mask_uuid.into()));
        let name_uid = self.push_val(Value::String("Layer Mask".into()));
        let mut d = Dictionary::new();
        d.insert("$class".into(), Value::Uid(self.layer_class_uid));
        d.insert("UUID".into(), Value::Uid(uuid_uid));
        d.insert("name".into(), Value::Uid(name_uid));
        d.insert("opacity".into(), Value::Real(1.0));
        d.insert("hidden".into(), Value::Boolean(false));
        d.insert("extendedBlend".into(), Value::Integer(0i64.into()));
        self.push_val(Value::Dictionary(d))
    }

    fn push_raster_layer(
        &mut self,
        uuid: &str,
        layer: &ExportRasterLayer,
        mask_uid: Option<Uid>,
    ) -> Uid {
        let uuid_uid = self.push_val(Value::String(uuid.into()));
        let name_uid = self.push_val(Value::String(layer.name.clone()));
        let blend_id = to_silica_blend_id(layer.blend_mode);

        let mut d = Dictionary::new();
        d.insert("$class".into(), Value::Uid(self.layer_class_uid));
        d.insert("UUID".into(), Value::Uid(uuid_uid));
        d.insert("name".into(), Value::Uid(name_uid));
        d.insert("opacity".into(), Value::Real(layer.opacity.clamp(0.0, 1.0) as f64));
        d.insert("hidden".into(), Value::Boolean(layer.hidden));
        d.insert("blend".into(), Value::Integer(blend_id.into()));
        d.insert("extendedBlend".into(), Value::Integer(blend_id.into()));
        d.insert("alphaLocked".into(), Value::Boolean(layer.alpha_locked));
        d.insert("clipped".into(), Value::Boolean(layer.clipped));
        d.insert("isReference".into(), Value::Boolean(layer.is_reference));
        if let Some(m) = mask_uid {
            d.insert("mask".into(), Value::Uid(m));
        }
        self.push_val(Value::Dictionary(d))
    }

    fn finish(mut self, meta: &ExportDocumentMeta, layer_uids: Vec<Value>) -> Result<Vec<u8>, ExportError> {
        let name_uid = self.push_val(Value::String(meta.name.clone()));
        let size_uid = self.push_val(Value::String(format!("{{{}, {}}}", meta.width, meta.height)));
        let layers_arr_uid = self.push_ns_array(layer_uids);

        let icc_name = match &meta.color_profile {
            ColorSpace::DisplayP3 => "Display P3",
            ColorSpace::SRgb => "sRGB IEC61966-2.1",
            ColorSpace::UnknownFallbackSRgb(s) => s.as_str(),
        };
        let icc_uid = self.push_val(Value::String(icc_name.into()));
        let mut profile_dict = Dictionary::new();
        profile_dict.insert("$class".into(), Value::Uid(self.profile_class_uid));
        profile_dict.insert("SiColorProfileArchiveICCNameKey".into(), Value::Uid(icc_uid));
        let profile_uid = self.push_val(Value::Dictionary(profile_dict));

        let mut bg_bytes = Vec::with_capacity(16);
        for c in meta.background_color {
            bg_bytes.extend_from_slice(&c.to_le_bytes());
        }
        let bg_uid = self.push_val(Value::Data(bg_bytes));

        let mut doc = Dictionary::new();
        doc.insert("name".into(), Value::Uid(name_uid));
        doc.insert("size".into(), Value::Uid(size_uid));
        doc.insert("tileSize".into(), Value::Integer((meta.tile_size as u64).into()));
        doc.insert("dpi".into(), Value::Real(meta.dpi as f64));
        doc.insert("orientation".into(), Value::Integer(1u64.into()));
        doc.insert("flippedHorizontally".into(), Value::Boolean(false));
        doc.insert("flippedVertically".into(), Value::Boolean(false));
        doc.insert("backgroundHidden".into(), Value::Boolean(meta.background_hidden));
        doc.insert("backgroundColor".into(), Value::Uid(bg_uid));
        doc.insert("colorProfile".into(), Value::Uid(profile_uid));
        doc.insert("layers".into(), Value::Uid(layers_arr_uid));
        let doc_uid = self.push_val(Value::Dictionary(doc));

        let mut top = Dictionary::new();
        top.insert("root".into(), Value::Uid(doc_uid));

        let mut root = Dictionary::new();
        root.insert("$archiver".into(), Value::String("NSKeyedArchiver".into()));
        root.insert("$version".into(), Value::Integer(100_000u64.into()));
        root.insert("$top".into(), Value::Dictionary(top));
        root.insert("$objects".into(), Value::Array(self.objects));

        let mut bytes = Vec::new();
        plist::to_writer_binary(&mut bytes, &Value::Dictionary(root))?;
        Ok(bytes)
    }
}


/// Zero-copy streaming tile descriptor used by `write_procreate_archive_streaming`
/// so exporting 60+ layer 4K artworks keeps peak RAM under ~80 MB on HarmonyOS.
#[derive(Debug, Clone)]
pub enum StreamingExportNode {
    Group {
        name: String,
        hidden: bool,
        children: Vec<StreamingExportNode>,
    },
    Raster(StreamingRasterLayer),
}

#[derive(Debug, Clone)]
pub struct StreamingRasterLayer {
    /// Engine-local layer identifier passed back to `ExportTileSource`.
    pub source_id: String,
    pub name: String,
    pub opacity: f32,
    pub hidden: bool,
    pub blend_mode: ProKhatBlendMode,
    pub alpha_locked: bool,
    pub clipped: bool,
    pub is_reference: bool,
    pub has_mask: bool,
}

/// Callback trait supplying one top-to-bottom RGBA8 tile at a time during streaming export.
pub trait ExportTileSource {
    /// Visits every populated tile for `source_id` (`is_mask = false` for color, `true` for mask).
    /// `emit(col, row, tile_w, tile_h, rgba8_top_to_bottom)` writes the tile directly to the ZIP.
    fn for_each_tile<F>(
        &mut self,
        source_id: &str,
        is_mask: bool,
        emit: F,
    ) -> Result<(), ExportError>
    where
        F: FnMut(u32, u32, u32, u32, &[u8]) -> Result<(), ExportError>;
}

/// Streams a complete iPad-compatible `.procreate` archive directly from compressed tile storage
/// without allocating full-canvas layer buffers in memory.
/// Set `source_alpha = AlphaMode::Straight` if the engine stores straight RGBA8 pixels.
pub fn write_procreate_archive_streaming<W: Write + Seek, S: ExportTileSource>(
    writer: W,
    meta: &ExportDocumentMeta,
    layers: &[StreamingExportNode],
    source_alpha: procreate_import::AlphaMode,
    tile_source: &mut S,
    flattened_preview: Option<&RgbaImage>,
) -> Result<(), ExportError> {
    if meta.width == 0 || meta.height == 0 || meta.tile_size == 0 {
        return Err(ExportError::InvalidInput("canvas and tile sizes must be positive".into()));
    }

    let mut zip = ZipWriter::new(writer);
    let stored = SimpleFileOptions::default().compression_method(CompressionMethod::Stored);

    if let Some(preview) = flattened_preview {
        let thumb_png = encode_quicklook_thumbnail(preview)?;
        zip.start_file("QuickLook/Thumbnail.png", stored)?;
        zip.write_all(&thumb_png)?;
    }

    let mut builder = KeyedArchiveBuilder::new();
    let layer_uids = write_streaming_nodes(
        &mut zip,
        stored,
        layers,
        source_alpha,
        tile_source,
        &mut builder,
    )?;

    let plist_bytes = builder.finish(meta, layer_uids)?;
    zip.start_file("Document.archive", stored)?;
    zip.write_all(&plist_bytes)?;
    zip.finish()?;
    Ok(())
}

fn write_streaming_nodes<W: Write + Seek, S: ExportTileSource>(
    zip: &mut ZipWriter<W>,
    opts: SimpleFileOptions,
    nodes: &[StreamingExportNode],
    source_alpha: procreate_import::AlphaMode,
    tile_source: &mut S,
    builder: &mut KeyedArchiveBuilder,
) -> Result<Vec<Value>, ExportError> {
    let mut uids = Vec::with_capacity(nodes.len());
    let mut flip_buf = Vec::new();

    for node in nodes {
        match node {
            StreamingExportNode::Group { name, hidden, children } => {
                let child_uids = write_streaming_nodes(
                    zip,
                    opts,
                    children,
                    source_alpha,
                    tile_source,
                    builder,
                )?;
                uids.push(Value::Uid(builder.push_group(name, *hidden, child_uids)));
            }
            StreamingExportNode::Raster(layer) => {
                let layer_uuid = Uuid::new_v4().to_string().to_uppercase();
                tile_source.for_each_tile(&layer.source_id, false, |col, row, tw, th, rgba| {
                    write_single_streaming_tile(
                        zip,
                        opts,
                        &layer_uuid,
                        col,
                        row,
                        tw,
                        th,
                        rgba,
                        source_alpha,
                        &mut flip_buf,
                    )
                })?;

                let mask_uid = if layer.has_mask {
                    let mask_uuid = Uuid::new_v4().to_string().to_uppercase();
                    tile_source.for_each_tile(&layer.source_id, true, |col, row, tw, th, rgba| {
                        write_single_streaming_tile(
                            zip,
                            opts,
                            &mask_uuid,
                            col,
                            row,
                            tw,
                            th,
                            rgba,
                            source_alpha,
                            &mut flip_buf,
                        )
                    })?;
                    Some(builder.push_mask_layer(&mask_uuid))
                } else {
                    None
                };

                let stub = ExportRasterLayer {
                    name: layer.name.clone(),
                    opacity: layer.opacity,
                    hidden: layer.hidden,
                    blend_mode: layer.blend_mode,
                    alpha_locked: layer.alpha_locked,
                    clipped: layer.clipped,
                    is_reference: layer.is_reference,
                    rgba8: Vec::new(),
                    mask_rgba8: None,
                };
                uids.push(Value::Uid(builder.push_raster_layer(&layer_uuid, &stub, mask_uid)));
            }
        }
    }

    Ok(uids)
}

#[allow(clippy::too_many_arguments)]
fn write_single_streaming_tile<W: Write + Seek>(
    zip: &mut ZipWriter<W>,
    opts: SimpleFileOptions,
    uuid: &str,
    col: u32,
    row: u32,
    tw: u32,
    th: u32,
    rgba_top_to_bottom: &[u8],
    source_alpha: procreate_import::AlphaMode,
    flip_buf: &mut Vec<u8>,
) -> Result<(), ExportError> {
    let expected = (tw as usize) * (th as usize) * 4;
    if rgba_top_to_bottom.len() != expected {
        return Err(ExportError::InvalidInput(format!(
            "tile ({col},{row}) length {} != expected {expected}",
            rgba_top_to_bottom.len()
        )));
    }
    if rgba_top_to_bottom.chunks_exact(4).all(|px| px[3] == 0) {
        return Ok(());
    }

    flip_buf.clear();
    flip_buf.reserve(expected);
    let stride = (tw as usize) * 4;
    for y in (0..(th as usize)).rev() {
        let start = y * stride;
        flip_buf.extend_from_slice(&rgba_top_to_bottom[start..start + stride]);
    }
    if source_alpha == procreate_import::AlphaMode::Straight {
        procreate_import::premultiply_rgba8_in_place(flip_buf);
    }

    let compressed = lz4_flex::block::compress(flip_buf);
    zip.start_file(format!("{uuid}/{col}~{row}.lz4"), opts)?;
    zip.write_all(&compressed)?;
    Ok(())
}
