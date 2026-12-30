package io.github.artcraftandroid.procraft.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Which slider is held: one at a time. A pen takes the hold from a finger, nothing else takes it. */
internal class SliderHold {
    private var letGo by mutableStateOf<(() -> Unit)?>(null)
    private var byPen = false

    val held: Boolean get() = letGo != null

    fun refuses(pen: Boolean) = letGo != null && (byPen || !pen)

    /** Whether the hold is now [letGo]'s, which is called if a pen takes it over. */
    fun take(pen: Boolean, letGo: () -> Unit): Boolean {
        if (refuses(pen)) return false
        val before = this.letGo
        this.letGo = letGo
        byPen = pen
        before?.invoke()
        return true
    }

    fun free(letGo: () -> Unit) {
        if (this.letGo === letGo) this.letGo = null
    }
}

/** The app's one hold: its sliders share it, and its lists stand still meanwhile. */
internal val LocalSliderHold = staticCompositionLocalOf { SliderHold() }

/** Room round the knob's middle where a touch holds it at once, whichever way it then goes. */
private val KNOB_REACH = 24.dp

/** Elsewhere a touch is the slider's once it has gone this far more or less along it: sooner than a list scrolls. */
private val ALONG_AT = 4.dp

private fun goesAlong(gone: Offset, least: Float) = abs(gone.x) > least && abs(gone.x) >= abs(gone.y) * .6f

/**
 * The touches of a slider in a list that scrolls. On its [knob] a touch holds it at once and moves it by
 * as much as it goes itself; off it, one along the track takes the knob there, one across it is the
 * list's, and a tap sets it. (Waiting to see which way it went lost it to the list whenever a pen went a
 * little up or down as it set off.) [slide] is given where along the slider the knob's middle is wanted,
 * [done] follows the last of them, and [holding] says as it is held and let go. A pen landing while a
 * finger or the hand is on the slider goes on in its place.
 */
internal suspend fun PointerInputScope.slideInList(
    hold: SliderHold,
    knob: () -> Offset,
    slide: (x: Float) -> Unit,
    done: () -> Unit,
    holding: (Boolean) -> Unit = {},
) = eachTouch { follow(it, hold, knob, slide, done, holding) }

/**
 * Has [follow] follow one touch after another, each till it ends, or till it gives the pen that landed
 * meanwhile. While others are still down (a hand resting on the slider) a pen is followed all the same,
 * as often as it lands.
 */
internal suspend fun PointerInputScope.eachTouch(follow: suspend AwaitPointerEventScope.(PointerInputChange) -> PointerInputChange?) = awaitEachGesture {
    // (a list still gliding has taken the touch that stops it)
    var down: PointerInputChange? = awaitFirstDown(requireUnconsumed = false)
    while (down != null) down = follow(down) ?: awaitPen()
}

internal val PointerInputChange.byPen get() = type == PointerType.Stylus || type == PointerType.Eraser

/** The pen that lands with this, if one does. */
internal fun PointerEvent.pen() = changes.firstOrNull { it.byPen && it.changedToDownIgnoreConsumed() }

/** A pen that lands before every touch here is up. */
private suspend fun AwaitPointerEventScope.awaitPen(): PointerInputChange? {
    while (currentEvent.changes.any { it.pressed }) awaitPointerEvent().pen()?.let { return it }
    return null
}

/** Follows the touch of [down] till it ends, or gives the pen that landed instead. */
private suspend fun AwaitPointerEventScope.follow(
    down: PointerInputChange,
    hold: SliderHold,
    knob: () -> Offset,
    slide: (x: Float) -> Unit,
    done: () -> Unit,
    holding: (Boolean) -> Unit,
): PointerInputChange? {
    val pen = down.byPen
    val away = knob() - down.position
    val reach = KNOB_REACH.toPx()
    val onKnob = abs(away.x) <= reach && abs(away.y) <= reach
    // (a list still gliding takes the touch that stops it; the knob is held all the same)
    if (down.isConsumed && !onKnob) return null
    var mine = false
    var over = false
    var changed = false
    val letGo = {
        if (!over) {
            over = true
            if (mine) holding(false)
            if (changed) done()
        }
    }
    fun take(): Boolean {
        if (!hold.take(pen, letGo)) return false
        mine = true
        holding(true)
        return true
    }
    try {
        if (onKnob) {
            if (!take()) return null
            down.consume()
        }
        while (true) {
            val event = awaitPointerEvent()
            if (!pen) event.pen()?.let { return it }
            val at = event.changes.firstOrNull { it.id == down.id } ?: return null
            // (a pen took another slider meanwhile)
            if (over) return null
            if (!mine) {
                // the list's, or cancelled as a palm's is, or another slider is held
                if (at.isConsumed || hold.refuses(pen)) return null
                val gone = at.position - down.position
                val along = goesAlong(gone, ALONG_AT.toPx())
                if (!along && gone.getDistance() > viewConfiguration.touchSlop) return null
                if (!at.pressed) {
                    at.consume()
                    changed = true
                    slide(at.position.x)
                    return null
                }
                if (!along) {
                    // (the list, round it, hears of a move after it)
                    if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.id == down.id && it.isConsumed }) return null
                    continue
                }
                if (!take()) return null
            }
            if (!at.pressed) {
                at.consume()
                return null
            }
            if (at.position.x != at.previousPosition.x) {
                changed = true
                slide(at.position.x + if (onKnob) away.x else 0f)
            }
            at.consume()
        }
    } finally {
        hold.free(letGo)
        letGo()
    }
}
