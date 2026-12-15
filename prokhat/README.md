# ProKhat v9 source kit

[The v9 directory](v9) contains all 62 original files from `prokhat-matepad132-fork-kit-v9.zip`. Its archive SHA-256 is `733a3c1e978f524d8744ac8e66c39a03cac7527c1f7645088069417fd407bf39`. Keep the snapshot intact for comparison. The [original directions](v9/README_DROPIN.md) describe a different layout from the pinned MatePad engine.

From this directory on Linux, verify the extracted files with `sha256sum --check SHA256SUMS`. The separate [Cargo workspace](Cargo.toml) lets contributors work on the four Rust packages with `cargo test --workspace --all-targets`. Dependency resolution and those tests still need validation.

## Integration boundaries

- **Android** uses the full flavor at `android/app/src/full`. The application ID, English and Arabic launcher resources, icon and wide-color request are applied there or in the app Gradle file. Use the top-level Android project. The kit's PowerShell scripts and release workflow are archived with the original source.
- **Painting** already includes the twelve stock Arabic calligraphy pens. Connect the kit's brush studio to the existing library before exposing its separate presets, so artists keep their custom brushes.
- **Native bindings** use `crates/core` and `libprocraft_core.so`. The kit expects a separate `procraft-android` crate and `libprocraft_android.so`. Its JNI entry points and stroke queue require an adapter before enabling the Compose host.
- **Artwork** already has an import path in the MatePad base. Check the v9 reader and writer against layered fixtures and confirm gallery compatibility before connecting them to the file picker.
- **Studio UI** includes source for the grid overlays, lettering guides, paper backgrounds and M-Pencil settings. These panels are outside the Android build until their engine connections are ready.
