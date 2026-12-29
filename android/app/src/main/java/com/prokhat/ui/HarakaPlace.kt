package com.prokhat.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidPath
import io.github.artcraftandroid.procraft.core.ThumbnailImage
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Where a mark goes, in canvas pixels: its middle, its longer side, and its turn clockwise. */
internal data class MarkPlace(val centre: Offset, val side: Float, val degrees: Float = 0f)

/** A mark as painted: straight RGBA8, its top left at ([x], [y]) on the canvas. */
internal class MarkPicture(val image: ThumbnailImage, val x: Int, val y: Int)

/**
 * The longer side a new mark or guide starts at: beside letters of this pen, but no less than [clearPx],
 * the canvas pixels that show it clearly. Beside a fine pen it was lost under its own handles.
 */
internal fun newMarkSide(qalamPx: Float, clearPx: Float = 0f) = maxOf((qalamPx * 2.4f).coerceIn(48f, 220f), clearPx)

/** How much of the window a new mark takes at least, in dp. */
internal const val CLEAR_MARK_DP = 130f

/**
 * The pixels of a [w] by [h] canvas under [CLEAR_MARK_DP] of the window, where the window's points [a] and
 * [b], that far apart, are on the canvas; no more than half of the canvas, nor any where that isn't known.
 */
internal fun clearMarkPx(a: Offset?, b: Offset?, w: Int, h: Int): Float {
    if (a == null || b == null) return 0f
    val px = (b - a).getDistance()
    return if (px.isFinite()) px.coerceAtMost(minOf(w, h) / 2f) else 0f
}

/**
 * The guide [mark] is put in place by: the selected one, if it is this mark's and is [seen]. A guide left
 * elsewhere put the mark where nobody was looking, as small as the guide was.
 */
internal fun List<PlacedHarakatGhost>.guideFor(
    mark: Haraka, selectedId: String?, seen: (PlacedHarakatGhost) -> Boolean = { true }
): PlacedHarakatGhost? = firstOrNull { it.instanceId == selectedId && it.mark.id == mark.id && seen(it) }

/**
 * The middle of the widest part of the [page] seen in a [w] by [h] window beside [panel], all in the
 * window's pixels: of all that is seen of the page if no part [least] wide is beside the panel.
 */
internal fun openMiddle(w: Float, h: Float, page: Rect, panel: Rect?, least: Float): Offset {
    val seen = page.intersect(Rect(0f, 0f, w, h))
    if (seen.width <= 0f || seen.height <= 0f) return Offset(w / 2, h / 2)
    if (panel == null || panel.isEmpty) return seen.center
    val beside = listOf(seen.copy(right = minOf(seen.right, panel.left)), seen.copy(left = maxOf(seen.left, panel.right)))
        .maxBy { it.width }
    return if (beside.width < least) seen.center else beside.center
}

/** This guide with its middle at [at] on a [w] by [h] canvas, a little aside of any of [others] already there. */
internal fun PlacedHarakatGhost.placedAt(at: Offset, w: Float, h: Float, others: List<PlacedHarakatGhost>): PlacedHarakatGhost {
    var next = copy(xFraction = (at.x / w).coerceIn(.05f, .95f), yFraction = (at.y / h).coerceIn(.05f, .95f))
    // (as many as are there at most, each beside the last)
    repeat(others.size) {
        val taken = others.any {
            abs(it.xFraction - next.xFraction) * w < scalePx / 8 && abs(it.yFraction - next.yFraction) * h < scalePx / 8
        }
        if (taken) next = next.another(w, h)
    }
    return next
}

/**
 * Where the handle that sizes and turns this guide is on a [w] by [h] page: off a [corner] by [out], from
 * 0, the lower right. Without one, off the first corner that has it on the page.
 */
internal fun PlacedHarakatGhost.handleAt(w: Float, h: Float, out: Float, corner: Int = handleCorner(w, h, out)): Offset {
    val box = mark.outline.getBounds()
    val turn = Math.toRadians(rotationDeg.toDouble())
    val x = if (corner % 2 == 0) box.right * scalePx + out else box.left * scalePx - out
    val y = if (corner < 2) box.bottom * scalePx + out else box.top * scalePx - out
    return Offset(xFraction * w + (x * cos(turn) - y * sin(turn)).toFloat(), yFraction * h + (x * sin(turn) + y * cos(turn)).toFloat())
}

/** The corner the handle is off: one with all of it on the page, or the one that has it least far off. */
internal fun PlacedHarakatGhost.handleCorner(w: Float, h: Float, out: Float): Int = (0..3).minBy {
    val at = handleAt(w, h, out, it)
    maxOf(0f, out - at.x, at.x - (w - out)) + maxOf(0f, out - at.y, at.y - (h - out))
}

/** This guide once its handle has been drawn from [from] to [to]: about its middle, as far and as far round. */
internal fun PlacedHarakatGhost.drawnBy(from: Offset, to: Offset, w: Float, h: Float): PlacedHarakatGhost {
    val middle = Offset(xFraction * w, yFraction * h)
    val a = from - middle
    val b = to - middle
    if (a.getDistance() < 1f || b.getDistance() < 1f) return this
    val turned = Math.toDegrees((atan2(b.y, b.x) - atan2(a.y, a.x)).toDouble()).toFloat()
    return copy(scalePx = (scalePx * b.getDistance() / a.getDistance()).coerceIn(GUIDE_LEAST_PX, guideMost(w, h)),
        rotationDeg = (rotationDeg + turned) % 360f)
}

internal const val GUIDE_LEAST_PX = 24f

/** The longest side a guide may have on a [w] by [h] page. */
internal fun guideMost(w: Float, h: Float) = maxOf(420f, w, h)

/** The guide under [p] on a [w] by [h] page, the topmost first; one just beside it, within [reach], if none is. */
internal fun List<PlacedHarakatGhost>.at(p: Offset, w: Float, h: Float, reach: Float): PlacedHarakatGhost? {
    fun PlacedHarakatGhost.holds(reach: Float): Boolean {
        val turn = Math.toRadians(rotationDeg.toDouble())
        val dx = p.x - xFraction * w
        val dy = p.y - yFraction * h
        val x = (dx * cos(turn) + dy * sin(turn)).toFloat()
        val y = (dy * cos(turn) - dx * sin(turn)).toFloat()
        val box = mark.outline.getBounds()
        return x >= box.left * scalePx - reach && x <= box.right * scalePx + reach &&
            y >= box.top * scalePx - reach && y <= box.bottom * scalePx + reach
    }
    return lastOrNull { it.holds(0f) } ?: lastOrNull { it.holds(reach) }
}

/** Another guide like this one, a little below and beside it so that both show. */
internal fun PlacedHarakatGhost.another(w: Float, h: Float): PlacedHarakatGhost {
    val dx = scalePx / 4 / w
    val dy = scalePx / 4 / h
    return copy(
        instanceId = UUID.randomUUID().toString().take(8),
        xFraction = (if (xFraction + dx > .95f) xFraction - dx else xFraction + dx).coerceIn(.05f, .95f),
        yFraction = (if (yFraction + dy > .95f) yFraction - dy else yFraction + dy).coerceIn(.05f, .95f),
    )
}

/**
 * Where the mark goes on a [w] by [h] canvas: as its [guide] has it, else in the middle of what is
 * [seen] of the canvas, [clearPx] big at least. All of it is kept on the canvas, what is past the edge being lost for good.
 */
internal fun Haraka.place(guide: PlacedHarakatGhost?, seen: Offset?, qalamPx: Float, w: Int, h: Int, clearPx: Float = 0f): MarkPlace {
    val asked = if (guide != null) {
        MarkPlace(Offset(guide.xFraction * w, guide.yFraction * h), guide.scalePx, guide.rotationDeg)
    } else {
        MarkPlace(seen ?: Offset(w / 2f, h / 2f), newMarkSide(qalamPx, clearPx))
    }
    val edge = rings(Offset.Zero, asked.side, asked.degrees).flatten()
    val left = edge.minOf { it.x }
    val top = edge.minOf { it.y }
    val right = edge.maxOf { it.x }
    val bottom = edge.maxOf { it.y }
    // a clear pixel all round, and the soft edge's own
    val room = 1.5f
    val fit = minOf(1f, (w - 2 * room) / (right - left), (h - 2 * room) / (bottom - top)).coerceAtLeast(0f)
    return asked.copy(
        centre = Offset(
            asked.centre.x.coerceAtMost(w - room - right * fit).coerceAtLeast(room - left * fit),
            asked.centre.y.coerceAtMost(h - room - bottom * fit).coerceAtLeast(room - top * fit),
        ),
        side = asked.side * fit,
    )
}

/** The mark painted in [rgb] at [at], as big as it is and no bigger; none on a canvas too small for it. */
internal fun Haraka.picture(rgb: Int, at: MarkPlace): MarkPicture? {
    if (at.side < 1f) return null
    val edge = rings(at.centre, at.side, at.degrees).flatten()
    // (the lines fall this short of the curve painted at most)
    val short = .15f
    val left = floor(edge.minOf { it.x } - short).toInt() - 1
    val top = floor(edge.minOf { it.y } - short).toInt() - 1
    val w = ceil(edge.maxOf { it.x } + short).toInt() + 1 - left
    val h = ceil(edge.maxOf { it.y } + short).toInt() + 1 - top
    // a copy: the outline is shared
    val path = Path(outline.asAndroidPath())
    path.transform(Matrix().apply {
        setScale(at.side, at.side)
        postRotate(at.degrees)
        postTranslate(at.centre.x - left, at.centre.y - top)
    })
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    try {
        Canvas(bitmap).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG))
        val bytes = ByteArray(w * h * 4)
        val row = IntArray(w)
        var n = 0
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (c in row) {
                // the colour itself everywhere, so that soft edges take no dark in
                bytes[n++] = (rgb ushr 16).toByte()
                bytes[n++] = (rgb ushr 8).toByte()
                bytes[n++] = rgb.toByte()
                bytes[n++] = (c ushr 24).toByte()
            }
        }
        return MarkPicture(ThumbnailImage(w.toUInt(), h.toUInt(), bytes), left, top)
    } finally {
        bitmap.recycle()
    }
}

private val STEP = Regex("([MLCZ])([^MLCZ]*)")

/** The mark's closed outlines at a place, their curves as lines no more than about 0.15 pixels off. */
internal fun Haraka.rings(centre: Offset, side: Float, degrees: Float): List<List<Vertex>> {
    val turn = Math.toRadians(degrees.toDouble())
    val across = (cos(turn) * side / Haraka.UNIT).toFloat()
    val down = (sin(turn) * side / Haraka.UNIT).toFloat()
    fun at(x: Float, y: Float) = Vertex(centre.x + x * across - y * down, centre.y + x * down + y * across)
    val rings = mutableListOf<MutableList<Vertex>>()
    for (step in STEP.findAll(d)) {
        val n = step.groupValues[2].trim().split(' ').mapNotNull { it.toFloatOrNull() }
        when (step.groupValues[1]) {
            "M" -> rings.add(mutableListOf(at(n[0], n[1])))
            "L" -> rings.last().add(at(n[0], n[1]))
            "C" -> {
                val p = rings.last().last()
                val a = at(n[0], n[1])
                val b = at(n[2], n[3])
                val q = at(n[4], n[5])
                val bend = maxOf(hypot(p.x - 2 * a.x + b.x, p.y - 2 * a.y + b.y),
                    hypot(a.x - 2 * b.x + q.x, a.y - 2 * b.y + q.y))
                val count = ceil(sqrt(.75f * bend / .15f)).toInt().coerceIn(4, 400)
                for (i in 1..count) {
                    val t = i / count.toFloat()
                    val u = 1 - t
                    rings.last().add(Vertex(
                        u * u * u * p.x + 3 * u * u * t * a.x + 3 * u * t * t * b.x + t * t * t * q.x,
                        u * u * u * p.y + 3 * u * u * t * a.y + 3 * u * t * t * b.y + t * t * t * q.y))
                }
            }
            // closed by itself: the start isn't told twice
            "Z" -> rings.last().let { if (it.last() == it.first()) it.removeAt(it.lastIndex) }
        }
    }
    return rings
}
