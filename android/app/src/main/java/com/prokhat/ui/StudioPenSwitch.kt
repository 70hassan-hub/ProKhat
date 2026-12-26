package com.prokhat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prokhat.store.ProKhatPrefsStore
import io.github.artcraftandroid.procraft.core.BrushInfo
import io.github.artcraftandroid.procraft.core.BrushSetInfo
import kotlin.math.abs

/**
 * A brush of the canvas's own library, found again by name: its set moves as others come and go.
 * [setNth] counts the sets before its own of the same name, as a duplicated set has.
 */
data class StudioLibraryBrush(val set: String, val setNth: Int, val brush: String, val index: Int)

internal fun placeOf(brush: BrushInfo, sets: List<BrushSetInfo>): StudioLibraryBrush {
    val at = brush.set.toInt()
    val name = sets.getOrNull(at)?.name.orEmpty()
    return StudioLibraryBrush(name, sets.take(at).count { it.name == name }, brush.name, brush.index.toInt())
}

internal fun brushAt(place: StudioLibraryBrush, sets: List<BrushSetInfo>): BrushInfo? {
    val named = sets.filter { it.name == place.set }
    return (listOfNotNull(named.getOrNull(place.setNth)) + named).firstNotNullOfOrNull { set ->
        set.brushes.filter { it.name == place.brush }.minByOrNull { abs(it.index.toInt() - place.index) }
    }
}

/**
 * The studio's pen. With [nib] the canvas's slot for it holds its harakat nib instead, which stands
 * in for [library]'s brush, or for the pen itself at [mainWidthPx].
 */
data class StudioPenInUse(
    val pen: ArabicCalligraphyBrushUi,
    val mainWidthPx: Float,
    val nib: Boolean,
    val library: StudioLibraryBrush? = null
)

/** What the switch needs of the canvas. All of it is the paint tool's, whichever tool is in hand. */
internal interface StudioCanvas {
    fun paintWidthPx(): Float
    /** None while the paint tool holds the studio's own pen. */
    fun libraryBrush(): StudioLibraryBrush?
    fun apply(pen: ArabicCalligraphyBrushUi, widthPx: Float): Boolean
    /** False if the library no longer has it. */
    fun choose(brush: StudioLibraryBrush): Boolean
}

/**
 * The one-tap switch between the main qalam and its harakat nib. The canvas keeps the pen in hand
 * from one artwork to the next, so what it is and what to go back to are kept with it.
 */
internal class StudioPenSwitch(
    private val canvas: StudioCanvas,
    private val store: ProKhatPrefsStore,
    fallback: ArabicCalligraphyBrushUi
) {
    private val kept = store.loadStudioPen()

    var pen by mutableStateOf(kept?.pen ?: fallback)
        private set
    /** The main qalam's width while the harakat nib is in hand. */
    var mainWidthPx by mutableFloatStateOf(kept?.mainWidthPx ?: fallback.defaultSizePx)
        private set

    // What the slot holds is apart from whether it is in hand: a library brush chosen over the nib
    // leaves it there, to be chosen again.
    private var nib by mutableStateOf(kept?.nib == true)
    private var library = kept?.library
    private var slotInHand by mutableStateOf(canvas.libraryBrush() == null)

    val harakat: Boolean get() = nib && slotInHand

    fun apply(next: ArabicCalligraphyBrushUi): Boolean = applyMain(next, next.defaultSizePx)

    fun useHarakat(widthPx: Float) {
        brushChanged()
        val from = if (harakat) library else canvas.libraryBrush()
        val main = if (harakat) mainWidthPx else canvas.paintWidthPx()
        val cut = pen.copy(spacingPct = minOf(pen.spacingPct, 1.2f), velocityInkDepletion = 0f)
        if (!canvas.apply(cut, widthPx)) return
        nib = true
        library = from
        mainWidthPx = main
        keep()
    }

    fun toggle(harakatWidthPx: Float) {
        brushChanged()
        if (!harakat) return useHarakat(harakatWidthPx)
        if (library?.let(canvas::choose) == true) brushChanged() else applyMain(pen, mainWidthPx)
    }

    /** The paint tool may have been given another brush. */
    fun brushChanged() {
        slotInHand = canvas.libraryBrush() == null
    }

    private fun applyMain(next: ArabicCalligraphyBrushUi, widthPx: Float): Boolean {
        if (!canvas.apply(next, widthPx)) return false
        pen = next
        nib = false
        library = null
        mainWidthPx = widthPx
        keep()
        return true
    }

    private fun keep() {
        brushChanged()
        store.saveStudioPen(StudioPenInUse(pen, mainWidthPx, nib, library))
    }
}

/** The share of the pen's turn the nib takes. Fixed pens carry no weight of their own to blend by. */
internal fun azimuthWeight(brush: ArabicCalligraphyBrushUi): Float = when (brush.angleMode) {
    QalamAngleMode.FIXED_QATTAH -> 0f
    QalamAngleMode.AZIMUTH_BLENDED -> brush.azimuthBlendWeight.takeIf { it > 0f } ?: 0.18f
    QalamAngleMode.AZIMUTH_FOLLOW -> 1f
}
