// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.artcraftandroid.procraft.canvas

import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent

/** All samples stay in Android uptime milliseconds, including historical samples. */
internal fun sampleUptimeMs(e: MotionEvent, h: Int = -1): Double {
    if (Build.VERSION.SDK_INT >= 34) {
        return (if (h < 0) e.eventTimeNanos else e.getHistoricalEventTimeNanos(h)) / 1_000_000.0
    }
    return (if (h < 0) e.eventTime else e.getHistoricalEventTime(h)).toDouble()
}

/** A vendor extension may supply verified radians. Orientation is never barrel roll. */
internal fun interface PenRollSource {
    fun radians(e: MotionEvent, pointer: Int, history: Int): Float?
}

internal val noBarrelRoll = PenRollSource { _, _, _ -> null }

/** Aggregate real pen events only. No coordinates, device identifiers or document data. */
internal class MatePadPen {
    private var active = -1
    private var packets = 0L
    private var samples = 0L
    private var history = 0L
    private var highestPressure = 0f
    private var highestTilt = 0f
    private var maxDispatchAge = 0L
    private var first = 0.0
    private var last = 0.0

    fun observe(e: MotionEvent) {
        val a = e.actionMasked
        if (a == MotionEvent.ACTION_CANCEL) { reset(); return }
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            val i = e.actionIndex
            if (a == MotionEvent.ACTION_DOWN) reset()
            val type = e.getToolType(i)
            if (type != MotionEvent.TOOL_TYPE_STYLUS && type != MotionEvent.TOOL_TYPE_ERASER) return
            if (active != -1) return
            active = e.getPointerId(i)
            first = sampleUptimeMs(e, if (e.historySize > 0) 0 else -1)
        }
        if (active < 0) return
        val i = e.findPointerIndex(active)
        if (i < 0) { reset(); return }
        val ending = a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP
        if (ending && i != e.actionIndex) return
        if (ending && e.flags and MotionEvent.FLAG_CANCELED != 0) { reset(); return }
        packets++
        history += e.historySize.toLong()
        samples += 1L + e.historySize
        last = sampleUptimeMs(e)
        maxDispatchAge = maxOf(maxDispatchAge, SystemClock.uptimeMillis() - e.eventTime)
        for (h in 0 until e.historySize) {
            point(e.getHistoricalPressure(i, h), e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, i, h))
        }
        point(e.getPressure(i), e.getAxisValue(MotionEvent.AXIS_TILT, i))
        if (ending) {
            if (last - first >= 500 && samples > 1) {
                val rate = (samples - 1) * 1000.0 / (last - first)
                Log.i("MatePadInk", "samples=" + samples + " packets=" + packets +
                    " history=" + history + " observedSamplesHz=" + rate.toInt() +
                    " maxPressure=" + highestPressure + " maxTiltRad=" + highestTilt +
                    " maxDispatchAgeMs=" + maxDispatchAge)
            }
            reset()
        }
    }

    private fun point(p: Float, t: Float) {
        if (p.isFinite()) highestPressure = maxOf(highestPressure, p)
        if (t.isFinite()) highestTilt = maxOf(highestTilt, t)
    }

    fun reset() {
        active = -1
        samples = 0L
        packets = 0L
        history = 0L
        highestPressure = 0f
        highestTilt = 0f
        maxDispatchAge = 0L
    }
}
