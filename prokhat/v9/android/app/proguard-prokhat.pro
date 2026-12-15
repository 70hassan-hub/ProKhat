# ProKhat JNI & Serialization Keep Rules (required for R8 release builds)

# Preserve all native JNI bridge classes/objects and external methods
-keep class com.prokhat.ProKhatNativeLoader { *; }
-keep class com.prokhat.io.ProcreateSafImporter { *; }
-keep class com.prokhat.io.ProcreateSafExporter { *; }
-keep class com.prokhat.io.ImportProgressListener { *; }
-keep class com.prokhat.input.MatePadStylusController { *; }
-keep class com.prokhat.ui.LogoGridNativeBridge { *; }
-keep class com.prokhat.ui.CalligraphyBrushNativeBridge { *; }
-keep class com.prokhat.ui.HarakatNativeBridge { *; }

# Keep JNI callback signatures invoked from Rust via env.call_method(...)
-keepclassmembers class * implements com.prokhat.io.ImportProgressListener {
    public void onProgress(int, int, java.lang.String);
}

# Keep all native methods across com.prokhat.**
-keepclasseswithmembernames,includedescriptorclasses class com.prokhat.** {
    native <methods>;
}
