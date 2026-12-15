package com.prokhat

import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thread-safe, idempotent native library loader for ProKhat's Rust JNI bridges.
 * Keeps `System.loadLibrary("procraft_android")` centralized so every bridge object/class
 * can safely call `ProKhatNativeLoader.ensureLoaded()` without duplicate loads or crashes.
 */
object ProKhatNativeLoader {
    private const val TAG = "ProKhatNative"
    private const val LIB_NAME = "procraft_android"

    private val loaded = AtomicBoolean(false)
    @Volatile
    var lastLoadError: Throwable? = null
        private set

    fun ensureLoaded(): Boolean {
        if (loaded.get()) return true
        return synchronized(this) {
            if (loaded.get()) return@synchronized true
            try {
                System.loadLibrary(LIB_NAME)
                loaded.set(true)
                lastLoadError = null
                true
            } catch (t: UnsatisfiedLinkError) {
                lastLoadError = t
                Log.e(TAG, "Failed to load native library lib$LIB_NAME.so", t)
                false
            }
        }
    }
}
