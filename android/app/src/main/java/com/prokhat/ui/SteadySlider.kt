package com.prokhat.ui

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.ui.SliderHold
import io.github.artcraftandroid.procraft.ui.slideInList

/** Which slider of the settings around it is held: they stand still meanwhile. */
internal val LocalSliderHold = staticCompositionLocalOf<SliderHold?> { null }

/**
 * Settings that scroll, but never while one of their sliders is held (under a hand resting on them the
 * list slid away from the pen), and without stretching at their ends.
 */
@Composable
internal fun Modifier.steadyScroll(hold: SliderHold): Modifier =
    verticalScroll(rememberScrollState(), overscrollEffect = null, enabled = !hold.held)

/** The knob's own half: its middle goes from this to as much before the end. */
private val KNOB_HALF = 2.dp

/** Room for a value: "200 px" and a little more, in the text's own size. */
private val VALUE_ROOM = 48.sp

/**
 * A slider's name and value. The value's room is the same whatever it says: the name beside it broke in
 * two at some values and not at others, and moved the slider being dragged.
 */
@Composable
internal fun SliderName(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), color = Color(0xFFD5DAE5))
        Text(value, Modifier.widthIn(min = with(LocalDensity.current) { VALUE_ROOM.toDp() }), color = Color(0xFF9AA2B4),
            textAlign = TextAlign.End, maxLines = 1, softWrap = false)
    }
}

/** A slider for settings that scroll, held as [slideInList] says: the Material one gave its touch up to the list. */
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
    val own = remember { SliderHold() }
    val hold = LocalSliderHold.current ?: own
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val touches = remember { MutableInteractionSource() }
    Box(modifier) {
        Slider(value = value, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange, interactionSource = touches)
        // over it, so its own touch handling hears nothing (its semantics stay)
        Box(Modifier.matchParentSize().pointerInput(hold, mirrored) {
            val inset = KNOB_HALF.toPx()
            fun travel() = (size.width - 2 * inset).coerceAtLeast(1f)
            var drag: DragInteraction.Start? = null
            slideInList(
                hold,
                knob = {
                    val span = range.endInclusive - range.start
                    val share = if (span > 0f) ((now - range.start) / span).coerceIn(0f, 1f) else 0f
                    Offset(inset + travel() * (if (mirrored) 1f - share else share), size.height / 2f)
                },
                slide = { x ->
                    val to = ((x - inset) / travel()).coerceIn(0f, 1f)
                    change(range.start + (range.endInclusive - range.start) * (if (mirrored) 1f - to else to))
                },
                done = { done() },
                holding = { held ->
                    drag?.let { touches.tryEmit(DragInteraction.Stop(it)) }
                    drag = if (held) DragInteraction.Start().also { touches.tryEmit(it) } else null
                }
            )
        })
    }
}
