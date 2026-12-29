<p align="center"><img src="android/app/src/full/res/drawable-nodpi/procraft_mark.png" width="96" alt="ProKhat calligraphic khāʾ"></p>

# ProKhat · برو خط

An Android drawing studio for Arabic calligraphy on the Huawei MatePad Pro 13.2 and M-Pencil.

**برو خط** استوديو للرسم والخط العربي على أجهزة هواوي. تضمّ مكتبة الفرش ١٢ قلمًا للكتابة والتشكيل وضبط النِّسب. اختر **أقلام الخط العربي** من مكتبة الفرش لتبدأ.

## What is in this repository

The Android app starts from the [MatePad Beta 2 source](https://github.com/70hassan-hub/procraft/commit/84fa5bb680d4ec9621bcc115794d40b6637e7d08). The full tablet edition has its own application ID `com.prokhat.studio`, English and Arabic launcher labels and the ProKhat adaptive icon. Its window asks for wide color only while a Display P3 canvas is open. Its ID keeps its local gallery separate from ProCraft. The Kotlin namespace and Rust library name stay unchanged to keep the existing native bindings working.

| Area | Location | Status |
| --- | --- | --- |
| Android tablet and M-Pencil support | [Android app](android/app) | Full flavor with offline manifest restrictions |
| Painting and GPU rendering | [Rust engine](crates/engine), [GPU](crates/gpu), [core](crates/core) | MatePad source snapshot |
| Arabic Calligraphy | [Pen definitions](crates/core/src/stock_library/qalam.rs), [brush guide](docs/stock-brushes.md) | Included in the stock library |
| ProKhat v9 | [Complete kit](prokhat/v9), [integration notes](prokhat/README.md) | Integrated studio, magnetic guides, Harakat and SVG through the main Rust library. |

## Open the studio

Open a canvas and tap **ProKhat · خط** at the bottom. In **Brushes**, choose a pen, try it in the pad and tap **Apply · تطبيق**. A pen you change is also taken up when you go back without Apply; one you only look at isn't. The pad shows the pen's head and a sample stroke as the canvas would paint them. The native brush library will show the working pen as **ProKhat Studio → Live Qalam**. The twelve original stock pens remain available.

افتح لوحة الرسم واضغط على **ProKhat · خط** أسفل الشاشة. من **الأقلام** اختر القلم وجرّبه، ثم اضغط **تطبيق**. من **الشبكات** اختر ميزان النقط أو خطوط التعليق، ومن **التشكيل** اختر الحركة واضغط **أضف للوحة** لتصبح طبقة مستقلة تحرّكها وتكبّرها وتديرها، أو أضف دليلًا لتتبعها. أغلق لوحة الأدلة قبل الكتابة فوقها.

- **Grids** lets you combine eleven guide types. Unlock a selected guide to position it. Close its panel to paint over the guide. Magnetic snapping is optional. Save a named preset for reuse or export an SVG grid or specification sheet.
- **Harakat** offers 321 marks, sorted by shape and by script (Thuluth, Naskh, other), with placement notes. Tap **Add to canvas · أضف للوحة** to put the mark on a layer of its own in the current color, ready to move, resize and turn. The layer is painted, so enlarging it a lot later softens it: for a big mark, place a tracing guide at that size first, and while it is selected the mark takes its place. Tap **Edit as shape · حرّر كشكل** to open the mark in Shape Builder. To write it by hand, tap **Tracing guide · دليل للتتبع**, position it and close the panel. Tap a guide while the panel is open to select it. Then drag the page to move it, drag the round handle at its corner to size and turn it, or use the panel's **Size** and **Turn** sliders, **Duplicate** and **Delete**. Use a matched nib for the mark. Tap the pen in the dock to switch back.
- **M-Pencil** adjusts the pressure response, hover preview, palm guard and refresh preference. Pen shortcuts in the expanded dock depend on the events Android reports.
- Tap a paper swatch to change the artwork background. Tap **×** to collapse the dock. Grids and guides stay separate from the painting, are kept with the artwork and remain visible until hidden or cleared.

## Build the tablet app

In GitHub Actions, select [ProKhat ARM64 test APK](https://github.com/70hassan-hub/ProKhat/actions/workflows/prokhat-arm64.yml) and run it manually on `studio-v9`; it also runs on every push there. It checks the brush library, verifies the archive of kit sources and packages an APK. With a [permanent signing key](docs/signing.md) set up, each build installs over the last and keeps its artwork. Without one the key is temporary: back up artwork before replacing an installation signed by a different key.

For a local build, use JDK 17, Android SDK 37, NDK 29.0.14206865, Rust 1.99.0 with the `aarch64-linux-android` target and cargo-ndk 4.1.2. With the SDK and NDK configured, run these commands from the repository root.

```sh
cd android
./gradlew :app:assembleFullRelease -Pprocraft.abis=arm64-v8a
```

The APK is written to `android/app/build/outputs/apk/full/release/app-full-release.apk`. This repository setup has not yet been validated on a physical MatePad.

## Provenance

The base contains the tracked files from [70hassan-hub/procraft](https://github.com/70hassan-hub/procraft) except its four project-specific workflows. The [original README](README.ProCraft.md), [notices](NOTICE), [attributions](ATTRIBUTION.md), [MIT license](LICENSE-MIT) and [Apache 2.0 license](LICENSE-APACHE) remain available. ProCraft originates at [bearcraft-studios/procraft](https://github.com/bearcraft-studios/procraft).
