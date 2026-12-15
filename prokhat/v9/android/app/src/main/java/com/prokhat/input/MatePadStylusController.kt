package com.prokhat.input

import com.prokhat.ProKhatNativeLoader

import android.app.Activity
import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import androidx.input.motionprediction.MotionEventPredictor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

enum class StylusAction { TOGGLE_ERASER, OPEN_QUICK_MENU, TOGGLE_HARAKAT_QALAM }

class MatePadStylusController(
    targetView: View,
    private val producerPtr: Long,
    var pressureGamma: Float = 1.0f,
    var palmRejectionWindowMs: Long = 250L
) {
    companion object {
        private const val RECORD_BYTES = 40
        private const val MAX_BATCH_SAMPLES = 128
        private const val FLAG_PREDICTED = 1 shl 0
        private const val FLAG_ERASER = 1 shl 1
    }

    init { ProKhatNativeLoader.ensureLoaded() }

    private val predictor = MotionEventPredictor.newInstance(targetView)

    private val directBuffer: ByteBuffer = ByteBuffer
        .allocateDirect(MAX_BATCH_SAMPLES * RECORD_BYTES)
        .order(ByteOrder.nativeOrder())

    private var activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
    private var palmGuardUntilNs = 0L
    var primaryButtonAction: StylusAction = StylusAction.TOGGLE_HARAKAT_QALAM
    var secondaryButtonAction: StylusAction = StylusAction.OPEN_QUICK_MENU
    private var sideActionListener: ((StylusAction) -> Unit)? = null

    fun setOnSideAction(listener: (StylusAction) -> Unit) {
        sideActionListener = listener
    }

    fun lockHighRefreshRate(activity: Activity, surface: Surface?) {
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        }

        val bestMode = display?.supportedModes?.maxByOrNull { it.refreshRate }
        if (bestMode != null && bestMode.refreshRate >= 120f) {
            val lp = activity.window.attributes
            lp.preferredDisplayModeId = bestMode.modeId
            activity.window.attributes = lp
        }

        if (surface != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            surface.setFrameRate(
                bestMode?.refreshRate ?: 144f,
                Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
            )
        }
    }

    fun onTouchEvent(event: MotionEvent, stylusOnlyDraw: Boolean): Boolean {
        val idx = event.actionIndex
        val toolType = event.getToolType(idx)
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS ||
            toolType == MotionEvent.TOOL_TYPE_ERASER

        if (!isStylus) {
            val nowNs = System.nanoTime()
            if (stylusOnlyDraw && event.pointerCount == 1) return false
            if (nowNs < palmGuardUntilNs && event.pointerCount == 1) return false
            return false
        }

        palmGuardUntilNs = System.nanoTime() + palmRejectionWindowMs * 1_000_000L
        predictor.record(event)

        val eraserFlag = if (toolType == MotionEvent.TOOL_TYPE_ERASER) FLAG_ERASER else 0

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeStylusPointerId = event.getPointerId(idx)
                flushBatch(event, phase = 0, baseFlags = eraserFlag, predicted = false)
            }
            MotionEvent.ACTION_MOVE -> {
                flushBatch(event, phase = 1, baseFlags = eraserFlag, predicted = false)
                predictor.predict()?.let { predicted ->
                    flushBatch(
                        predicted,
                        phase = 1,
                        baseFlags = eraserFlag or FLAG_PREDICTED,
                        predicted = true
                    )
                    predicted.recycle()
                }
            }
            MotionEvent.ACTION_UP -> {
                flushBatch(event, phase = 2, baseFlags = eraserFlag, predicted = false)
                activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
            }
            MotionEvent.ACTION_CANCEL -> {
                flushBatch(event, phase = 3, baseFlags = eraserFlag, predicted = false)
                activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
            }
        }
        return true
    }

    fun onKeyDown(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> {
            sideActionListener?.invoke(primaryButtonAction)
            true
        }
        KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> {
            sideActionListener?.invoke(secondaryButtonAction)
            true
        }
        else -> false
    }

    private fun flushBatch(
        event: MotionEvent,
        phase: Int,
        baseFlags: Int,
        predicted: Boolean
    ) {
        val ptrIdx = event.findPointerIndex(activeStylusPointerId).takeIf { it >= 0 } ?: 0
        val histCount = if (predicted) 0 else event.historySize
        var written = 0
        directBuffer.clear()

        for (h in 0 until histCount) {
            if (written >= MAX_BATCH_SAMPLES - 1) break
            writeSample(
                timestampNs = event.getHistoricalEventTime(h) * 1_000_000L,
                x = event.getHistoricalX(ptrIdx, h),
                y = event.getHistoricalY(ptrIdx, h),
                pressure = shapePressure(event.getHistoricalPressure(ptrIdx, h)),
                tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, ptrIdx, h),
                azimuth = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, ptrIdx, h),
                roll = 0f,
                phase = phase,
                flags = baseFlags
            )
            written++
        }

        writeSample(
            timestampNs = event.eventTime * 1_000_000L,
            x = event.getX(ptrIdx),
            y = event.getY(ptrIdx),
            pressure = shapePressure(event.getPressure(ptrIdx)),
            tilt = event.getAxisValue(MotionEvent.AXIS_TILT, ptrIdx),
            azimuth = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, ptrIdx),
            roll = 0f,
            phase = phase,
            flags = baseFlags
        )
        written++

        nativePushStrokeBuffer(producerPtr, directBuffer, written)
    }

    private fun writeSample(
        timestampNs: Long,
        x: Float,
        y: Float,
        pressure: Float,
        tilt: Float,
        azimuth: Float,
        roll: Float,
        phase: Int,
        flags: Int
    ) {
        directBuffer
            .putLong(timestampNs)
            .putFloat(x)
            .putFloat(y)
            .putFloat(pressure)
            .putFloat(tilt)
            .putFloat(azimuth)
            .putFloat(roll)
            .putInt(phase)
            .putInt(flags)
    }

    private fun shapePressure(raw: Float): Float {
        val clamped = raw.coerceIn(0f, 1f)
        return if (pressureGamma == 1.0f) clamped else clamped.pow(pressureGamma)
    }

    private external fun nativePushStrokeBuffer(
        producerPtr: Long,
        directBuf: ByteBuffer,
        sampleCount: Int
    ): Int
}
