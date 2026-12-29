package com.prokhat.ui

import androidx.compose.runtime.getValue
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

/** The studio's pen, and the brush a harakat nib of a [libraryWidthPx] main pen was taken up over. */
data class StudioPenInUse(
    val pen: ArabicCalligraphyBrushUi,
    val library: StudioLibraryBrush? = null,
    val libraryWidthPx: Float = 0f
)

/** What the switch needs of the canvas. All of it is the paint tool's, whichever tool is in hand. */
internal interface StudioCanvas {
    fun paintWidthPx(): Float
    /** The width of the main pen the brush in hand stands in for, none if it is no harakat nib. */
    fun nibOf(): Float?
    /** None while the paint tool holds the studio's own pen. */
    fun libraryBrush(): StudioLibraryBrush?
    fun apply(pen: ArabicCalligraphyBrushUi, widthPx: Float, nibOf: Float?): Boolean
    /** False if the library no longer has it. */
    fun choose(brush: StudioLibraryBrush): Boolean
}

/**
 * The one-tap switch between the main qalam and its harakat nib. The brush in hand says whether it
 * is a nib, and of how wide a pen, so it stays true however brushes are chosen, moved or copied.
 * The pen's own settings are kept here, from one artwork to the next.
 */
internal class StudioPenSwitch(
    private val canvas: StudioCanvas,
    private val store: ProKhatPrefsStore,
    fallback: ArabicCalligraphyBrushUi
) {
    private var kept by mutableStateOf(store.loadStudioPen() ?: StudioPenInUse(fallback))

    val pen: ArabicCalligraphyBrushUi get() = kept.pen
    /** The main pen's width while its harakat nib is in hand. */
    var nibOfPx by mutableStateOf(canvas.nibOf())
        private set
    val harakat: Boolean get() = nibOfPx != null

    fun apply(next: ArabicCalligraphyBrushUi): Boolean = applyMain(next, next.defaultSizePx)

    /**
     * The studio is left showing [next], which was [before] as it opened (none if it wasn't there):
     * a pen changed there is the one written with from then on. One only looked at isn't taken. The pen in hand
     * stays as wide as it was set beside the canvas, unless its size was what changed. Whether it is another now.
     */
    fun left(next: ArabicCalligraphyBrushUi, before: ArabicCalligraphyBrushUi?): Boolean {
        brushChanged()
        // (the pen in hand may have been changed and left without Apply before now)
        val mine = inHand(next)
        val from = if (mine) pen else before
        if (from != null && next.settingsMatch(from)) return false
        val sized = mine && next.defaultSizePx == pen.defaultSizePx
        return applyMain(next, if (sized) nibOfPx ?: canvas.paintWidthPx() else next.defaultSizePx)
    }

    /** Whether the main pen written with, or stood in for by its harakat nib, is [other]'s earlier self. */
    private fun inHand(other: ArabicCalligraphyBrushUi) = other.id == pen.id &&
        if (harakat) replaced() == null else canvas.libraryBrush() == null

    fun useHarakat(widthPx: Float) {
        brushChanged()
        val main = nibOfPx ?: canvas.paintWidthPx()
        val from = if (harakat) replaced() else canvas.libraryBrush()
        val cut = pen.copy(spacingPct = minOf(pen.spacingPct, 1.2f), velocityInkDepletion = 0f)
        if (canvas.apply(cut, widthPx, main)) keep(StudioPenInUse(pen, from, main))
    }

    fun toggle(harakatWidthPx: Float) {
        brushChanged()
        val main = nibOfPx ?: return useHarakat(harakatWidthPx)
        if (replaced()?.let(canvas::choose) == true) brushChanged() else applyMain(pen, main)
    }

    /** The paint tool may have been given another brush. */
    fun brushChanged() {
        nibOfPx = canvas.nibOf()
    }

    /** The brush this nib was taken up over. One of another width is another library's. */
    private fun replaced() = kept.library.takeIf { nibOfPx?.let { abs(it - kept.libraryWidthPx) < 0.01f } == true }

    private fun applyMain(next: ArabicCalligraphyBrushUi, widthPx: Float): Boolean =
        canvas.apply(next, widthPx, null).also { if (it) keep(StudioPenInUse(next)) }

    private fun keep(now: StudioPenInUse) {
        kept = now
        brushChanged()
        store.saveStudioPen(now)
    }
}

/** The share of the pen's turn the nib takes. Fixed pens carry no weight of their own to blend by. */
internal fun azimuthWeight(brush: ArabicCalligraphyBrushUi): Float = when (brush.angleMode) {
    QalamAngleMode.FIXED_QATTAH -> 0f
    QalamAngleMode.AZIMUTH_BLENDED -> brush.azimuthBlendWeight.takeIf { it > 0f } ?: 0.18f
    QalamAngleMode.AZIMUTH_FOLLOW -> 1f
}
