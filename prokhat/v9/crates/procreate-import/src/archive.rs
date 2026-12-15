use std::collections::HashSet;
use std::io::Cursor;

use plist::{Dictionary, Uid, Value};

use crate::blend::{self, ProKhatBlendMode};
use crate::error::{ImportError, ImportWarning};

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ColorSpace {
    DisplayP3,
    SRgb,
    UnknownFallbackSRgb(String),
}

#[derive(Debug, Clone)]
pub struct ProcreateDocument {
    pub name: String,
    pub width: u32,
    pub height: u32,
    pub tile_size: u32,
    pub dpi: f32,
    pub orientation: u8,
    pub flipped_horizontally: bool,
    pub flipped_vertically: bool,
    pub color_profile: ColorSpace,
    pub background_color: [f32; 4],
    pub background_hidden: bool,
    pub layers: Vec<LayerNode>,
    pub warnings: Vec<ImportWarning>,
}

#[derive(Debug, Clone)]
pub enum LayerNode {
    Raster(SilicaLayer),
    Group {
        name: String,
        hidden: bool,
        children: Vec<LayerNode>,
    },
}

#[derive(Debug, Clone)]
pub struct SilicaLayer {
    pub uuid: String,
    pub name: String,
    pub opacity: f32,
    pub hidden: bool,
    pub blend_mode: ProKhatBlendMode,
    pub alpha_locked: bool,
    pub clipped: bool,
    pub is_reference: bool,
    pub mask_uuid: Option<String>,
    pub has_text_or_3d_metadata: bool,
}

struct KeyedArchive<'a> {
    objects: &'a [Value],
}

impl<'a> KeyedArchive<'a> {
    fn new(root: &'a Value) -> Result<(Self, &'a Dictionary), ImportError> {
        let dict = root
            .as_dictionary()
            .ok_or_else(|| ImportError::InvalidArchive("root is not a dictionary".into()))?;

        let objects = dict
            .get("$objects")
            .and_then(Value::as_array)
            .ok_or_else(|| ImportError::InvalidArchive("missing $objects table".into()))?;

        let root_uid = dict
            .get("$top")
            .and_then(Value::as_dictionary)
            .and_then(|top| top.get("root"))
            .and_then(Value::as_uid)
            .ok_or_else(|| ImportError::InvalidArchive("missing $top.root UID".into()))?;

        let archive = Self { objects };
        let doc_dict = archive
            .resolve_uid(root_uid)
            .and_then(Value::as_dictionary)
            .ok_or_else(|| ImportError::InvalidArchive("root object is not a dictionary".into()))?;

        Ok((archive, doc_dict))
    }

    fn resolve_uid(&self, uid: Uid) -> Option<&'a Value> {
        let idx = usize::try_from(uid.get()).ok()?;
        let val = self.objects.get(idx)?;
        if val.as_string() == Some("$null") {
            return None;
        }
        Some(val)
    }

    fn resolve_value(&self, val: &'a Value) -> Option<&'a Value> {
        match val.as_uid() {
            Some(uid) => self.resolve_uid(uid),
            None => Some(val),
        }
    }

    fn field(&self, dict: &'a Dictionary, key: &str) -> Option<&'a Value> {
        dict.get(key).and_then(|v| self.resolve_value(v))
    }

    fn class_name(&self, dict: &'a Dictionary) -> Option<&'a str> {
        let class_dict = self.field(dict, "$class")?.as_dictionary()?;
        self.field(class_dict, "$classname")?.as_string()
    }

    fn ns_array_items(&self, val: &'a Value) -> Vec<&'a Value> {
        let Some(dict) = self.resolve_value(val).and_then(Value::as_dictionary) else {
            return Vec::new();
        };
        dict.get("NS.objects")
            .and_then(Value::as_array)
            .map(|arr| arr.iter().collect())
            .unwrap_or_default()
    }
}

pub fn parse_document_archive(bytes: &[u8]) -> Result<ProcreateDocument, ImportError> {
    let root = Value::from_reader(Cursor::new(bytes))?;
    let (archive, doc) = KeyedArchive::new(&root)?;
    let mut warnings = Vec::new();

    let name = archive
        .field(doc, "name")
        .and_then(Value::as_string)
        .unwrap_or("Untitled")
        .to_owned();

    let size_str = archive
        .field(doc, "size")
        .and_then(Value::as_string)
        .ok_or_else(|| ImportError::InvalidArchive("missing canvas size".into()))?;
    let (width, height) = parse_cgsize(size_str)?;

    let tile_size = archive
        .field(doc, "tileSize")
        .and_then(Value::as_unsigned_integer)
        .unwrap_or(256) as u32;

    let dpi = archive
        .field(doc, "SilicaDocumentTrackedDPIKey")
        .or_else(|| archive.field(doc, "dpi"))
        .and_then(as_f32)
        .unwrap_or(300.0);

    let orientation = archive
        .field(doc, "orientation")
        .and_then(Value::as_unsigned_integer)
        .unwrap_or(1) as u8;

    let flipped_horizontally = archive
        .field(doc, "flippedHorizontally")
        .and_then(Value::as_boolean)
        .unwrap_or(false);

    let flipped_vertically = archive
        .field(doc, "flippedVertically")
        .and_then(Value::as_boolean)
        .unwrap_or(false);

    let background_hidden = archive
        .field(doc, "backgroundHidden")
        .and_then(Value::as_boolean)
        .unwrap_or(false);

    let background_color = archive
        .field(doc, "backgroundColor")
        .and_then(Value::as_data)
        .and_then(parse_bg_rgba)
        .unwrap_or([1.0, 1.0, 1.0, 1.0]);

    let color_profile = parse_color_profile(&archive, doc, &mut warnings);

    let mut visited = HashSet::new();
    let layers = doc
        .get("layers")
        .map(|v| parse_layer_list(&archive, v, &mut visited, &mut warnings))
        .unwrap_or_default();

    Ok(ProcreateDocument {
        name,
        width,
        height,
        tile_size,
        dpi,
        orientation,
        flipped_horizontally,
        flipped_vertically,
        color_profile,
        background_color,
        background_hidden,
        layers,
        warnings,
    })
}

fn parse_layer_list(
    archive: &KeyedArchive<'_>,
    list_val: &Value,
    visited: &mut HashSet<u64>,
    warnings: &mut Vec<ImportWarning>,
) -> Vec<LayerNode> {
    let mut nodes = Vec::new();
    for item in archive.ns_array_items(list_val) {
        if let Some(uid) = item.as_uid() {
            if !visited.insert(uid.get()) {
                continue;
            }
        }
        let Some(dict) = archive.resolve_value(item).and_then(Value::as_dictionary) else {
            continue;
        };

        match archive.class_name(dict) {
            Some("SilicaGroup") => {
                let name = archive
                    .field(dict, "name")
                    .and_then(Value::as_string)
                    .unwrap_or("Group")
                    .to_owned();
                let hidden = archive
                    .field(dict, "isHidden")
                    .and_then(Value::as_boolean)
                    .unwrap_or(false);
                let children = dict
                    .get("children")
                    .map(|c| parse_layer_list(archive, c, visited, warnings))
                    .unwrap_or_default();
                nodes.push(LayerNode::Group { name, hidden, children });
            }
            _ => {
                if let Some(layer) = parse_silica_layer(archive, dict, warnings) {
                    nodes.push(LayerNode::Raster(layer));
                }
            }
        }
    }
    nodes
}

fn parse_silica_layer(
    archive: &KeyedArchive<'_>,
    dict: &Dictionary,
    warnings: &mut Vec<ImportWarning>,
) -> Option<SilicaLayer> {
    let uuid = archive.field(dict, "UUID")?.as_string()?.to_owned();
    let name = archive
        .field(dict, "name")
        .and_then(Value::as_string)
        .unwrap_or("Layer")
        .to_owned();

    let opacity = archive
        .field(dict, "opacity")
        .and_then(as_f32)
        .unwrap_or(1.0)
        .clamp(0.0, 1.0);

    let hidden = archive
        .field(dict, "hidden")
        .and_then(Value::as_boolean)
        .unwrap_or(false);

    let raw_blend = archive
        .field(dict, "extendedBlend")
        .or_else(|| archive.field(dict, "blend"))
        .and_then(Value::as_signed_integer)
        .unwrap_or(0);

    let blend_mode = match blend::from_silica_id(raw_blend) {
        Some(mode) => mode,
        None => {
            warnings.push(ImportWarning::UnmappedBlendMode {
                layer: name.clone(),
                raw_id: raw_blend,
            });
            ProKhatBlendMode::Normal
        }
    };

    let mask_uuid = archive
        .field(dict, "mask")
        .and_then(Value::as_dictionary)
        .and_then(|m| archive.field(m, "UUID"))
        .and_then(Value::as_string)
        .map(ToOwned::to_owned);

    let has_text = archive.field(dict, "text").is_some();
    let has_3d = archive.field(dict, "textureSet").is_some();
    if has_text {
        warnings.push(ImportWarning::RasterizedFallback {
            layer: name.clone(),
            feature: "editable text",
        });
    }
    if has_3d {
        warnings.push(ImportWarning::RasterizedFallback {
            layer: name.clone(),
            feature: "3D texture layer",
        });
    }

    Some(SilicaLayer {
        uuid,
        name,
        opacity,
        hidden,
        blend_mode,
        alpha_locked: archive
            .field(dict, "alphaLocked")
            .and_then(Value::as_boolean)
            .unwrap_or(false),
        clipped: archive
            .field(dict, "clipped")
            .and_then(Value::as_boolean)
            .unwrap_or(false),
        is_reference: archive
            .field(dict, "isReference")
            .and_then(Value::as_boolean)
            .unwrap_or(false),
        mask_uuid,
        has_text_or_3d_metadata: has_text || has_3d,
    })
}

fn parse_color_profile(
    archive: &KeyedArchive<'_>,
    doc: &Dictionary,
    warnings: &mut Vec<ImportWarning>,
) -> ColorSpace {
    let Some(profile_dict) = archive.field(doc, "colorProfile").and_then(Value::as_dictionary)
    else {
        return ColorSpace::SRgb;
    };
    let name = archive
        .field(profile_dict, "SiColorProfileArchiveICCNameKey")
        .and_then(Value::as_string)
        .unwrap_or("sRGB");

    if name.contains("P3") {
        ColorSpace::DisplayP3
    } else if name.contains("sRGB") {
        ColorSpace::SRgb
    } else {
        warnings.push(ImportWarning::UnsupportedColorProfile(name.to_owned()));
        ColorSpace::UnknownFallbackSRgb(name.to_owned())
    }
}

pub(crate) fn parse_cgsize(raw: &str) -> Result<(u32, u32), ImportError> {
    let trimmed = raw.trim().trim_start_matches('{').trim_end_matches('}');
    let mut parts = trimmed.split(',');
    let w = parts
        .next()
        .and_then(|s| s.trim().parse::<f64>().ok())
        .ok_or_else(|| ImportError::InvalidArchive(format!("bad CGSize width: {raw}")))?;
    let h = parts
        .next()
        .and_then(|s| s.trim().parse::<f64>().ok())
        .ok_or_else(|| ImportError::InvalidArchive(format!("bad CGSize height: {raw}")))?;
    if w <= 0.0 || h <= 0.0 {
        return Err(ImportError::InvalidArchive(format!("non-positive CGSize: {raw}")));
    }
    Ok((w.round() as u32, h.round() as u32))
}

fn parse_bg_rgba(data: &[u8]) -> Option<[f32; 4]> {
    if data.len() < 16 {
        return None;
    }
    let f = |i: usize| f32::from_le_bytes(data[i..i + 4].try_into().ok()?);
    Some([f(0)?, f(4)?, f(8)?, f(12)?])
}

fn as_f32(v: &Value) -> Option<f32> {
    v.as_real()
        .map(|f| f as f32)
        .or_else(|| v.as_signed_integer().map(|i| i as f32))
}
