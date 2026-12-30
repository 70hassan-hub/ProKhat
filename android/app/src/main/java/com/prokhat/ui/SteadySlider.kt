package com.prokhat.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Whether a slider of the settings around it is held: they stand still meanwhile. */
internal val LocalSliderHeld = staticCompositionLocalOf<MutableState<Boolean>?> { null }

/**
 * Settings that scroll, but never while one of their sliders is held (under a hand resting on them the
 * list slid away from the pen), and without stretching at their ends.
 */
@Composable
internal fun Modifier.steadyScroll(held: State<Boolean>): Modifier =
    verticalScroll(rememberScrollState(), overscrollEffect = null, enabled = !held.value)

/** Room round the knob where a touch holds it at once, whichever way it then goes. */
private val KNOB_REACH = 24.dp
/** Elsewhere on its track a touch is the slider's once it has gone this far more or less along it. */
private val ALONG_AT = 4.dp
/** The knob's own half: its middle goes from this to as much before the end. */
private val KNOB_HALF = 2.dp

/** Whose a touch is that has gone [along] the slider and [across] it (either way), having landed off the knob. */
internal fun goesAlong(along: Float, across: Float, least: Float) = abs(along) > least && abs(along) >= abs(across) * .6f

/**
 * A slider for settings that scroll. The Material one gave its touch up to the list when a pen went a
 * little up or down as it set off: the list moved, and the slider didn't. On the knob it is held at
 * once and moves by as much as the touch does; off it, a touch along the track takes the knob there,
 * one across it scrolls the list, and a tap sets it.
 */
@Composable
internal fun SteadySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {}
) {
    val now by rememberUpdatedState(value)
    val range by rememberUpdatedState(valueRange)
    val change by rememberUpdatedState(onValueChange)
    val done by rememberUpdatedState(onValueChangeFinished)
    val held = LocalSliderHeld.current
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val touches = remember { MutableInteractionSource() }
    Box(modifier) {
        Slider(value = value, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange, interactionSource = touches)
        // over it, so its own touch handling hears nothing (its semantics stay)
        Box(Modifier.matchParentSize().pointerInput(held, mirrored) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val inset = KNOB_HALF.toPx()
                val travel = (size.width - 2 * inset).coerceAtLeast(1f)
                val span = range.endInclusive - range.start
                val share = if (span > 0f) ((now - range.start) / span).coerceIn(0f, 1f) else 0f
                val knob = inset + travel * (if (mirrored) 1f - share else share)
                fun set(x: Float) {
                    val to = ((x - inset) / travel).coerceIn(0f, 1f)
                    change(range.start + (range.endInclusive - range.start) * (if (mirrored) 1f - to else to))
                }
                val onKnob = abs(down.position.x - knob) <= KNOB_REACH.toPx()
                val apart = if (onKnob) knob - down.position.x else 0f
                var drag: DragInteraction.Start? = null
                var changed = false
                fun hold() {
                    held?.value = true
                    drag = DragInteraction.Start().also { touches.tryEmit(it) }
                }
                try {
                    if (onKnob) {
                        down.consume()
                        hold()
                    }
                    while (true) {
                        val at = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (drag == null) {
                            if (!at.pressed) {
                                at.consume()
                                changed = true
                                set(at.position.x)
                                break
                            }
                            val gone = at.position - down.position
                            if (!goesAlong(gone.x, gone.y, ALONG_AT.toPx())) {
                                // (the list, round it, hears of a move after it)
                                if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.id == down.id && it.isConsumed }) break
                                continue
                            }
                            hold()
                        }
                        if (!at.pressed) {
                            at.consume()
                            break
                        }
                        if (at.position.x != at.previousPosition.x) {
                            changed = true
                            set(at.position.x + apart)
                        }
                        at.consume()
                    }
                } finally {
                    drag?.let {
                        held?.value = false
                        touches.tryEmit(DragInteraction.Stop(it))
                    }
                    if (changed) done()
                }
            }
        })
    }
}
