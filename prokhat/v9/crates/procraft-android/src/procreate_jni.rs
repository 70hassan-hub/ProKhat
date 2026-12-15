#![cfg(target_os = "android")]

use std::fs::File;
use std::io::BufReader;
use std::os::unix::io::FromRawFd;

use jni::objects::{JClass, JObject, JString, JValue};
use jni::sys::{jbyteArray, jint, jstring};
use jni::JNIEnv;
use procreate_import::{
    DecodedTile, ImportError, ImportWarning, LayerNode, ProcreateArchive, ProcreateDocument,
    SilicaLayer,
};

pub trait ProKhatLayerSink {
    fn begin_artwork(&mut self, doc: &ProcreateDocument) -> Result<String, String>;
    fn begin_group(&mut self, name: &str, hidden: bool) -> Result<(), String>;
    fn end_group(&mut self) -> Result<(), String>;
    fn begin_raster_layer(&mut self, layer: &SilicaLayer) -> Result<(), String>;
    fn write_tile(&mut self, tile: DecodedTile, is_mask: bool) -> Result<(), String>;
    fn finish_artwork(&mut self) -> Result<(), String>;
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_io_ProcreateSafImporter_nativeReadProcreateThumbnail(
    env: JNIEnv,
    _class: JClass,
    raw_fd: jint,
) -> jbyteArray {
    let file = unsafe { File::from_raw_fd(raw_fd) };
    let png = ProcreateArchive::open(BufReader::new(file))
        .ok()
        .and_then(|mut arch| arch.thumbnail_png().ok().flatten());

    match png {
        Some(bytes) => env
            .byte_array_from_slice(&bytes)
            .map(|arr| arr.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        None => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_io_ProcreateSafImporter_nativeImportProcreateFd<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    raw_fd: jint,
    gallery_dir: JString<'local>,
    listener: JObject<'local>,
) -> jstring {
    let file = unsafe { File::from_raw_fd(raw_fd) };

    let dir_str: String = match env.get_string(&gallery_dir) {
        Ok(s) => s.into(),
        Err(e) => return jstring_from(&env, &format!("ERR|Invalid galleryDir: {e}")),
    };

    match run_streaming_import(&mut env, file, &dir_str, &listener) {
        Ok((artwork_id, layer_count, warnings)) => {
            let warn_text = warnings
                .iter()
                .map(|w| format!("{w:?}"))
                .collect::<Vec<_>>()
                .join("; ");
            jstring_from(&env, &format!("OK|{artwork_id}|{layer_count}|{warn_text}"))
        }
        Err(msg) => jstring_from(&env, &format!("ERR|{msg}")),
    }
}

fn run_streaming_import(
    env: &mut JNIEnv,
    file: File,
    gallery_dir: &str,
    listener: &JObject,
) -> Result<(String, usize, Vec<ImportWarning>), String> {
    let mut archive = ProcreateArchive::open(BufReader::new(file)).map_err(|e| e.to_string())?;
    let doc = archive.parse_document().map_err(|e| e.to_string())?;

    let total_layers = count_raster_layers(&doc.layers);
    let mut completed = 0usize;
    let mut warnings = doc.warnings.clone();

    let mut sink = crate::engine_bridge::CompressedGallerySink::new(gallery_dir);
    let artwork_id = sink.begin_artwork(&doc)?;

    import_nodes(
        env,
        listener,
        &mut archive,
        &doc,
        &doc.layers,
        &mut sink,
        &mut completed,
        total_layers,
        &mut warnings,
    )?;

    sink.finish_artwork()?;
    Ok((artwork_id, total_layers, warnings))
}

#[allow(clippy::too_many_arguments)]
fn import_nodes<S: ProKhatLayerSink>(
    env: &mut JNIEnv,
    listener: &JObject,
    archive: &mut ProcreateArchive<BufReader<File>>,
    doc: &ProcreateDocument,
    nodes: &[LayerNode],
    sink: &mut S,
    completed: &mut usize,
    total_layers: usize,
    warnings: &mut Vec<ImportWarning>,
) -> Result<(), String> {
    for node in nodes {
        match node {
            LayerNode::Group { name, hidden, children } => {
                sink.begin_group(name, *hidden)?;
                import_nodes(
                    env,
                    listener,
                    archive,
                    doc,
                    children,
                    sink,
                    completed,
                    total_layers,
                    warnings,
                )?;
                sink.end_group()?;
            }
            LayerNode::Raster(layer) => {
                notify_progress(env, listener, *completed, total_layers, &layer.name);
                sink.begin_raster_layer(layer)?;

                let w = archive
                    .stream_layer_tiles(doc, &layer.uuid, &layer.name, |tile| {
                        sink.write_tile(tile, false)
                            .map_err(ImportError::InvalidArchive)
                    })
                    .map_err(|e| e.to_string())?;
                warnings.extend(w);

                if let Some(mask_uuid) = &layer.mask_uuid {
                    let mw = archive
                        .stream_layer_tiles(doc, mask_uuid, &layer.name, |tile| {
                            sink.write_tile(tile, true)
                                .map_err(ImportError::InvalidArchive)
                        })
                        .map_err(|e| e.to_string())?;
                    warnings.extend(mw);
                }

                *completed += 1;
                notify_progress(env, listener, *completed, total_layers, &layer.name);
            }
        }
    }
    Ok(())
}

fn count_raster_layers(nodes: &[LayerNode]) -> usize {
    nodes
        .iter()
        .map(|n| match n {
            LayerNode::Raster(_) => 1,
            LayerNode::Group { children, .. } => count_raster_layers(children),
        })
        .sum()
}

fn notify_progress(
    env: &mut JNIEnv,
    listener: &JObject,
    done: usize,
    total: usize,
    layer_name: &str,
) {
    if let Ok(jname) = env.new_string(layer_name) {
        let _ = env.call_method(
            listener,
            "onProgress",
            "(IILjava/lang/String;)V",
            &[
                JValue::Int(done as i32),
                JValue::Int(total as i32),
                JValue::Object(&jname),
            ],
        );
    }
}

fn jstring_from(env: &JNIEnv, text: &str) -> jstring {
    env.new_string(text)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
