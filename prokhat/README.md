# ProKhat v9 source kit

[The v9 directory](v9) contains all 62 original files from `prokhat-matepad132-fork-kit-v9.zip`. Its archive SHA-256 is `733a3c1e978f524d8744ac8e66c39a03cac7527c1f7645088069417fd407bf39`. Keep the snapshot intact for comparison. The [original directions](v9/README_DROPIN.md) describe a different layout from the pinned MatePad engine.

From this directory on Linux, verify the extracted files with `sha256sum --check SHA256SUMS`. The separate [Cargo workspace](Cargo.toml) lets contributors work on the four Rust packages with `cargo test --workspace --all-targets`. Dependency resolution and those tests still need validation.

## Runtime boundaries

- The full Android flavor uses the existing Compose canvas. The [studio host](../android/app/src/main/java/com/prokhat/ui/ProKhatStudioHost.kt) provides document-relative guides, offline document pickers, and the dock. The canvas session owns strokes, the layer tree, history and the brush library. Grid stacks are reusable via named presets. Active guides and tracing marks are temporary workspace aids.
- [Live Qalam](../crates/core/src/stock_library/qalam.rs) uses one managed brush slot. Applying a studio pen replaces that working pen. To retain variations, duplicate them in the studio. Studio set import and export use JSON. The normal brush library continues to handle brushset files.
- [The UniFFI bridge](../crates/core/src/prokhat.rs) exports SVG and installs precomputed snap paths. The [grid module](../crates/core/src/studio_grid) adapts the v9 source and fixes a malformed quoted ID in a test. The Harakat are outlines in [harakat.txt](../android/app/src/main/assets/harakat.txt), a line each: shape, script and SVG path. The Android package uses libprocraft_core.so throughout.
- The existing MatePad gallery reader handles artwork. The kit's separate JNI loader, gallery writer, plugin samples and packaging scripts are outside the runtime.
- The M-Pencil screen asks for a supported refresh mode at or below 144 Hz. Check actual mode reports on the target tablet. Double-tap and secondary-button actions require matching input events. There is no synthetic barrel rotation or vendor pinch detection.

## Device acceptance checklist

1. With airplane mode enabled, open an artwork. Apply Thuluth, write successive strokes and dots, undo and redo. Change the nib angle and pressure curve and compare strokes. Confirm the stock pens still appear after restarting.
2. Place Nuqta and Nastaliq guides on a non-square page. Unlock and transform a guide, then close its panel. Pan, rotate and zoom the page. Check the guide follows the paper, the pen paints underneath and toggling snap changes only nearby strokes.
3. Place a Fatha, use its matched nib, draw over it and return to the original width. Clear the trace. Export a mark, the stack and a sheet to local storage. Open each SVG and verify page size and orientation.
4. Duplicate a pen, export and re-import its set, restart and confirm the copy survives. Check that cancelling the picker and opening invalid JSON leave the original set intact.
5. Test hover, palm contact, two-finger gestures, double-tap and secondary-button delivery. Capture actual refresh and frame times in a sustained drawing session. Repeat on a 70-layer test document and after a thermal cooldown.
