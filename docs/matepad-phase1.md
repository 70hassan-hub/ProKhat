# ProCraft MatePad • ARM64 test build

Base `bearcraft-studios/procraft@00cab1f7d02f193ec36780febdf0f990c05737cb`. Preserve the upstream license, notice and attribution files. The full Android flavor uses a separate application ID. No production signing secrets or external publishing are used.

## Build and install

The MatePad workflow signs its release-optimized build with the [permanent key](signing.md), or with a temporary one where none is set up. Changing the signing key usually requires removing the previous test install. Back up your art via the system file picker before removing the app. Use disposable copies of projects. Install only on an APK-compatible device and keep the original app and source files.

```sh
cd android
./gradlew --no-daemon :app:assembleFullRelease -Pprocraft.abis=arm64-v8a
```

After extracting the Actions artifact on a computer with Android platform tools, check SHA256SUMS and run the following commands with the tablet connected and authorized.

```sh
adb devices -l
adb install ProCraft-MatePad-arm64-test.apk
adb logcat -v time -s MatePadInk:I
```

## Acceptance run

1. In airplane mode, confirm first launch, gallery creation, fonts, stock brushes, save, cold reopen and export to a local SAF provider. Check undo across ten interrupted strokes. Write down model, OS build, power mode and backend.
2. Use the same simple brush on a 2880 × 1920 canvas for 60 seconds of continuous spirals, then repeat with a textured brush. Try both display preferences if available. Record activeHz changes, sample rate, max dispatch age, and the native pace report from the app log. New-ink frame gaps exclude pauses. The 144 Hz target is 6.94 ms per refresh. Neither a vote nor samples per second establishes frame delivery.
3. Collect a system trace with FrameTimeline when supported. Record missed frames, p50/p95/p99 present intervals, peak memory and temperature over ten minutes. For pen-to-light delay, film contact and first lit pixel in the same shot at 240 fps or faster over 30 trials and report the camera interval. Never label dispatch or CPU present time as photon latency.
4. Check hover, light-to-heavy pressure, cardinal tilt, pen plus palm, simultaneous finger, canceled pointer, rotation, split screen and background/resume. Verify predicted pixels disappear on lift and never enter saved art. Roll is disabled unless a verified source supplies it.
5. Test small known .procreate files with asymmetric corners, masks, an old LZO layer, an LZ4 layer and video. Compare pixels, names, clipping and orientation to known exports. Keep copies. The seekable ZIP path avoids a file-sized buffer but still materializes decoded layers and recording segments. Do not assume 8K × 70 layers fits.
6. On Vulkan and the available GL fallback, try a 70-layer sparse 2K document, Liquify, undo, redo, save, reopen and compare. Stop on blank tiles, missing layers, driver reset or a sustained one-stamp cadence. Record exact backend and reproduction steps.

No physical tablet results are implied by a successful CI run.
