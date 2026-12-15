<p align="center"><img src="prokhat/v9/design-assets/ic_launcher_foreground.svg" width="96" alt="ProKhat pen and paper icon"></p>

# ProKhat · برو خط

An Android drawing studio for Arabic calligraphy on the Huawei MatePad Pro 13.2 and M-Pencil.

**برو خط** استوديو للرسم والخط العربي على أجهزة هواوي. تضمّ مكتبة الفرش ١٢ قلمًا للكتابة والتشكيل وضبط النِّسب. اختر **أقلام الخط العربي** من مكتبة الفرش لتبدأ.

## What is in this repository

The Android app starts from the [MatePad Beta 2 source](https://github.com/70hassan-hub/procraft/commit/84fa5bb680d4ec9621bcc115794d40b6637e7d08). The full tablet edition has its own application ID `com.prokhat.studio`, English and Arabic launcher labels, the ProKhat adaptive icon and a wide-color request. Its ID keeps its local gallery separate from ProCraft. The Kotlin namespace and Rust library name stay unchanged to keep the existing native bindings working.

| Area | Location | Status |
| --- | --- | --- |
| Android tablet and M-Pencil support | [Android app](android/app) | Full flavor with offline manifest restrictions |
| Painting and GPU rendering | [Rust engine](crates/engine), [GPU](crates/gpu), [core](crates/core) | MatePad source snapshot |
| Arabic Calligraphy | [Pen definitions](crates/core/src/stock_library/qalam.rs), [brush guide](docs/stock-brushes.md) | Included in the stock library |
| ProKhat v9 | [Complete kit](prokhat/v9), [integration notes](prokhat/README.md) | Source preserved. The new studio panels, grid tools and native bridges still need integration. |

## Build the tablet app

In GitHub Actions, select [ProKhat ARM64 test APK](https://github.com/70hassan-hub/ProKhat/actions/workflows/prokhat-arm64.yml) and run it manually on `main`. It checks the brush library, verifies the archive of kit sources and packages a test-signed APK. Signing keys are temporary. Back up artwork before replacing an installation signed by a different key.

For a local build, use JDK 17, Android SDK 37, NDK 29.0.14206865, Rust 1.99.0 with the `aarch64-linux-android` target and cargo-ndk 4.1.2. With the SDK and NDK configured, run these commands from the repository root.

```sh
cd android
./gradlew :app:assembleFullRelease -Pprocraft.abis=arm64-v8a
```

The APK is written to `android/app/build/outputs/apk/full/release/app-full-release.apk`. This repository setup has not yet been validated on a physical MatePad.

## Provenance

The base contains the tracked files from [70hassan-hub/procraft](https://github.com/70hassan-hub/procraft) except its four project-specific workflows. The [original README](README.ProCraft.md), [notices](NOTICE), [attributions](ATTRIBUTION.md), [MIT license](LICENSE-MIT) and [Apache 2.0 license](LICENSE-APACHE) remain available. ProCraft originates at [bearcraft-studios/procraft](https://github.com/bearcraft-studios/procraft).
