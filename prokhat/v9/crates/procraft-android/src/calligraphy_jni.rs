#![cfg(target_os = "android")]

use std::path::Path;

use arabic_calligraphy_brushes::{
    all_harakat_specs, derive_harakat_brush, export_harakat_svg, generate_nib_mask_alpha8,
    lookup_harakat, BrushLibrary, CalligraphyBrush,
};
use jni::objects::{JClass, JString};
use jni::sys::{jbyteArray, jint, jstring};
use jni::JNIEnv;

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeLoadOrInitLibrary<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    library_path: JString<'local>,
) -> jstring {
    let path_str: String = match env.get_string(&library_path) {
        Ok(s) => s.into(),
        Err(e) => return jstr(&env, &format!("ERR|{e}")),
    };
    match BrushLibrary::load_or_init(Path::new(&path_str)).and_then(|lib| {
        let _ = lib.save_to_file(Path::new(&path_str));
        lib.to_json()
    }) {
        Ok(json) => jstr(&env, &json),
        Err(e) => jstr(&env, &format!("ERR|{e}")),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeCreateCustomSet<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    library_path: JString<'local>,
    name_en: JString<'local>,
    name_ar: JString<'local>,
) -> jstring {
    mutate_library(&mut env, &library_path, |lib, env| {
        let en: String = env.get_string(&name_en).map(Into::into).unwrap_or_default();
        let ar: String = env.get_string(&name_ar).map(Into::into).unwrap_or_default();
        lib.create_custom_set(en, ar).map(|_| ())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeDeleteCustomSet<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    library_path: JString<'local>,
    set_id: JString<'local>,
) -> jstring {
    mutate_library(&mut env, &library_path, |lib, env| {
        let sid: String = env.get_string(&set_id).map(Into::into).unwrap_or_default();
        lib.delete_custom_set(&sid)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeDuplicateBrush<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    library_path: JString<'local>,
    source_set_id: JString<'local>,
    brush_id: JString<'local>,
    target_set_id: JString<'local>,
) -> jstring {
    mutate_library(&mut env, &library_path, |lib, env| {
        let src: String = env.get_string(&source_set_id).map(Into::into).unwrap_or_default();
        let bid: String = env.get_string(&brush_id).map(Into::into).unwrap_or_default();
        let dst: String = env.get_string(&target_set_id).map(Into::into).unwrap_or_default();
        let target_opt = if dst.is_empty() { None } else { Some(dst.as_str()) };
        lib.duplicate_brush(&src, &bid, target_opt).map(|_| ())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeCustomizeBrush<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    library_path: JString<'local>,
    set_id: JString<'local>,
    brush_json: JString<'local>,
) -> jstring {
    mutate_library(&mut env, &library_path, |lib, env| {
        let sid: String = env.get_string(&set_id).map(Into::into).unwrap_or_default();
        let raw: String = env.get_string(&brush_json).map(Into::into).unwrap_or_default();
        let parsed: CalligraphyBrush = serde_json::from_str(&raw)?;
        lib.customize_brush(&sid, parsed).map(|_| ())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeResetDefaultBrush<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    library_path: JString<'local>,
    brush_id: JString<'local>,
) -> jstring {
    mutate_library(&mut env, &library_path, |lib, env| {
        let bid: String = env.get_string(&brush_id).map(Into::into).unwrap_or_default();
        lib.reset_default_brush(&bid).map(|_| ())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeResetAllDefaultBrushes<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    library_path: JString<'local>,
) -> jstring {
    mutate_library(&mut env, &library_path, |lib, _env| {
        lib.reset_all_default_brushes();
        Ok(())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeGenerateNibMaskAlpha8<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    brush_json: JString<'local>,
    mask_size: jint,
) -> jbyteArray {
    let raw: String = match env.get_string(&brush_json) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let Ok(brush) = serde_json::from_str::<CalligraphyBrush>(&raw) else {
        return std::ptr::null_mut();
    };
    let mask = generate_nib_mask_alpha8(&brush, mask_size.clamp(16, 256) as u32);
    env.byte_array_from_slice(&mask)
        .map(|a| a.into_raw())
        .unwrap_or(std::ptr::null_mut())
}


#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeExportBrushSetJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    library_path: JString<'local>,
    set_id: JString<'local>,
) -> jstring {
    let path_str: String = match env.get_string(&library_path) {
        Ok(s) => s.into(),
        Err(e) => return jstr(&env, &format!("ERR|{e}")),
    };
    let sid: String = env.get_string(&set_id).map(Into::into).unwrap_or_default();
    match BrushLibrary::load_or_init(Path::new(&path_str)).and_then(|lib| lib.export_set_json(&sid)) {
        Ok(json) => jstr(&env, &json),
        Err(e) => jstr(&env, &format!("ERR|{e}")),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_CalligraphyBrushNativeBridge_nativeImportBrushSetJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    library_path: JString<'local>,
    set_json: JString<'local>,
) -> jstring {
    mutate_library(&mut env, &library_path, |lib, env| {
        let raw: String = env.get_string(&set_json).map(Into::into).unwrap_or_default();
        lib.import_custom_set_json(&raw).map(|_| ())
    })
}

fn mutate_library<'local, F>(
    env: &mut JNIEnv<'local>,
    library_path: &JString<'local>,
    op: F,
) -> jstring
where
    F: FnOnce(&mut BrushLibrary, &mut JNIEnv<'local>) -> Result<(), arabic_calligraphy_brushes::BrushLibraryError>,
{
    let path_str: String = match env.get_string(library_path) {
        Ok(s) => s.into(),
        Err(e) => return jstr(env, &format!("ERR|{e}")),
    };
    let path = Path::new(&path_str);
    let result = BrushLibrary::load_or_init(path).and_then(|mut lib| {
        op(&mut lib, env)?;
        lib.save_to_file(path)?;
        lib.to_json()
    });
    match result {
        Ok(json) => jstr(env, &json),
        Err(e) => jstr(env, &format!("ERR|{e}")),
    }
}

fn jstr(env: &JNIEnv, text: &str) -> jstring {
    env.new_string(text)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_HarakatNativeBridge_nativeListHarakatCatalogJson(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    match serde_json::to_string(&all_harakat_specs()) {
        Ok(json) => jstr(&env, &json),
        Err(e) => jstr(&env, &format!("ERR|{e}")),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_HarakatNativeBridge_nativeDeriveHarakatBrushJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    main_brush_json: JString<'local>,
) -> jstring {
    let raw: String = match env.get_string(&main_brush_json) {
        Ok(s) => s.into(),
        Err(e) => return jstr(&env, &format!("ERR|{e}")),
    };
    match serde_json::from_str::<CalligraphyBrush>(&raw)
        .map(|main| derive_harakat_brush(&main))
        .and_then(|derived| serde_json::to_string(&derived))
    {
        Ok(json) => jstr(&env, &json),
        Err(e) => jstr(&env, &format!("ERR|{e}")),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_prokhat_ui_HarakatNativeBridge_nativeExportHarakatSvg<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    harakat_id: JString<'local>,
    main_qalam_px: jni::sys::jfloat,
    stroke_hex: JString<'local>,
) -> jstring {
    let hid: String = env.get_string(&harakat_id).map(Into::into).unwrap_or_default();
    let hex: String = env.get_string(&stroke_hex).map(Into::into).unwrap_or_else(|_| "#F6EBD6".into());
    match lookup_harakat(&hid) {
        Some(spec) => jstr(&env, &export_harakat_svg(&spec, main_qalam_px, &hex)),
        None => jstr(&env, &format!("ERR|Unknown harakat id: {hid}")),
    }
}
