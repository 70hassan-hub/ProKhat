// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.artcraftandroid.procraft.canvas

import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import android.view.Surface
import android.view.SurfaceView

/** Request a high cadence only during input. Pace Rust from Android's active mode. */
internal class MatePadDisplay(
    private val view: SurfaceView,
    private val onRate: (Float) -> Unit,
) : DisplayManager.DisplayListener {
    private val displays = view.context.getSystemService(DisplayManager::class.java)
    private var registered = false
    private var activeHz = 0f
    private var preferred = 0f
    private var requested = 0f
    private var touching = false
    private val relax = Runnable {
        touching = false
        vote(0f)
    }

    fun attach() {
        if (!registered && displays != null) {
            displays.registerDisplayListener(this, view.handler)
            registered = true
        }
        update(true)
    }

    fun input(down: Boolean) {
        view.removeCallbacks(relax)
        if (down) {
            touching = true
            vote(preferred)
        } else {
            // Avoid switching modes between short pen strokes.
            view.postDelayed(relax, 900L)
        }
    }

    fun pause() {
        view.removeCallbacks(relax)
        relax.run()
    }

    fun detach() {
        pause()
        if (registered) displays?.unregisterDisplayListener(this)
        registered = false
        requested = 0f
        activeHz = 0f
    }

    override fun onDisplayChanged(displayId: Int) {
        if (registered && view.display?.displayId == displayId) update(false)
    }
    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit

    private fun update(force: Boolean) {
        val d = view.display ?: return
        val mode = d.mode
        val hz = d.refreshRate.takeIf { it.isFinite() && it > 0f } ?: return
        preferred = d.supportedModes.asSequence()
            .filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
            .map { it.refreshRate }
            .filter { it.isFinite() && it > 0f && it <= 144.5f }
            .maxOrNull() ?: hz
        if (force || activeHz != hz) {
            activeHz = hz
            onRate(hz)
            Log.i("MatePadInk", "mode=" + mode.modeId + " activeHz=" + hz +
                " preferredHz=" + preferred + " wide=" + d.isWideColorGamut)
        }
        if (touching) vote(preferred)
    }

    private fun vote(hz: Float) {
        if (Build.VERSION.SDK_INT < 30 || requested == hz) return
        val surface = view.holder.surface
        if (!surface.isValid) return
        try {
            surface.setFrameRate(hz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            requested = hz
        } catch (failure: RuntimeException) {
            // A disappearing surface or an unsupported vote must not cancel painting.
            Log.w("MatePadInk", "Frame rate request declined", failure)
        }
    }
}
