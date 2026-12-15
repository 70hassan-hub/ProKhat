# ProKhat (برو خط) — MatePad Pro 13.2 Fork Kit (v9 Release Candidate)

Complete drop-in source kit to build **ProKhat** (`com.prokhat.studio`) on top of `bearcraft-studios/procraft` (`MIT OR Apache-2.0`), optimized for the **Huawei MatePad Pro 13.2** (2880×1920 144 Hz 10-bit P3 OLED, NearLink M-Pencil, zero-GMS HarmonyOS).

## What's Fixed & Added in v9 (61 Files)
- **`aapt2`-Clean Android Adaptive Icon XMLs:** Moved master `ic_launcher_foreground.svg` to `design-assets/` and added `res/drawable/ic_launcher_{background,foreground,monochrome}.xml` + `res/mipmap-anydpi-v26/ic_launcher{_round}.xml` (zero `.svg` files under `res/`).
- **Full Brush-Set Persistence & Shareable `.prokhat-brushes.json` Packs:** `ProKhatPrefsStore` persists all custom/edited calligraphy brush sets atomically to `filesDir/prokhat/brush_sets_ui.json`, paired with `ProKhatBrushPackIo.kt` (Android SAF export/import) and Rust JNI hooks (`nativeExportBrushSetJson` / `nativeImportBrushSetJson`).
- **Nastaliq *Kursi* (`الكرسي`) Sloped Baseline:** Added `kursi_slope_deg` (`0°`–`25°`, `13.5°` Nastaliq preset) across `crates/logo-grid/src/stack.rs` and `GridOverlayStack.kt` with a built-in **Nastaliq Mashq (4ن • 13.5° Kursi)** stack preset.
- **Real Canvas Dimensions & RTL Ergonomics in `ProKhatStudioHost.kt`:** Passes live `canvasWidthPx` × `canvasHeightPx` into SVG/spec-sheet exports, localizes floating studio chrome via `values/strings.prokhat.xml` & `values-ar/strings.prokhat.xml`, and adds a persistent **Left/Right RTL Dock Flip** (left-docked by default to stay clear of a right-handed Arabic calligrapher's palm).
- **All v8 Fixes Preserved:** `com.prokhat.io` package naming, Rust Edition 2024 `#[unsafe(no_mangle)]`, `proguard-prokhat.pro` R8 JNI keep rules, `ProKhatNativeLoader.kt`, low-RAM streaming `.procreate` exporter (`write_procreate_archive_streaming`), `AlphaMode` premultiplied↔straight conversion, thread-safe `MutableStateFlow` import progress, 11 stackable overlays (including Logo Grid, Nuqta + Kursi, Harakat Guide, and Calligraphy Lawha), 12 factory Arabic Qalam brushes, 16 Harakat/Hilyah trace guides, and 4 Ahar paper grounds.

## 3-Step Drop-In Integration
1. Clone upstream onto `prokhat-main` via `.\tools\init_prokhat_fork.ps1` and extract this ZIP into the repo root.
2. Add `mod prokhat_mod;` to upstream's `crates/procraft-android/src/lib.rs` and add crate dependencies to `Cargo.toml`.
3. Merge `android/app/build.prokhat-snippet.gradle.kts` and `AndroidManifest.prokhat-snippet.xml`, wrap your Compose canvas in `ProKhatStudioHost { ... }`, verify with `cargo test -p procreate-import -p procreate-export -p logo-grid -p arabic-calligraphy-brushes`, and run `.github/workflows/prokhat-release.yml` (or `.\tools\build_prokhat.ps1`).
