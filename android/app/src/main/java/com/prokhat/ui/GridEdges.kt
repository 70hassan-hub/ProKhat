package com.prokhat.ui

import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The widest margin and bleed, of the page's shorter side. */
internal const val MARGIN_MOST = 0.42f
internal const val BLEED_MOST = 0.25f

/** A grid's smallest and largest size, of the page's. */
internal const val GRID_LEAST = 0.15f
internal const val GRID_MOST = 1.5f

/** Whether the grid keeps one size both ways, measured on the page's shorter side. */
internal val GridOverlayType.isSquare
    get() = this == GridOverlayType.CONSTRUCTION_PLATE || this == GridOverlayType.LOGO_CONSTRUCTION ||
        this == GridOverlayType.ICON_KEYLINES

/** The grid's own size on [page], before it is turned. */
internal fun StackOverlayLayer.sizeOn(page: Size): Size {
    val short = min(page.width, page.height)
    return if (type.isSquare) Size(short * widthFraction, short * widthFraction)
    else Size(page.width * widthFraction, page.height * heightFraction)
}

/** How far a grid's sides stand in from the page's (a margin), or past them where negative (a bleed), canvas px. */
internal data class GridEdges(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    private val all get() = listOf(left, top, right, bottom)
    /** Whether left is as right and top as bottom. */
    val paired get() = abs(left - right) < 1f && abs(top - bottom) < 1f
    val margin get() = all.min().coerceAtLeast(0f)
    val bleed get() = (-all.min()).coerceAtLeast(0f)

    companion object {
        fun all(px: Float) = GridEdges(px, px, px, px)
    }
}

/** The grid's edges on [page]. A square one's are those of the page's shorter side. */
internal fun StackOverlayLayer.edges(page: Size): GridEdges {
    val size = sizeOn(page)
    if (type.isSquare) return GridEdges.all((min(page.width, page.height) - size.width) / 2)
    val x = page.width * centerXFraction
    val y = page.height * centerYFraction
    return GridEdges(x - size.width / 2, y - size.height / 2, page.width - x - size.width / 2, page.height - y - size.height / 2)
}

/** The grid with its sides at [edges] of [page]. A square one is put back in the middle, its [GridEdges.left] all round. */
internal fun StackOverlayLayer.withEdges(edges: GridEdges, page: Size): StackOverlayLayer {
    val short = min(page.width, page.height)
    if (short <= 0f) return this
    if (type.isSquare) {
        val side = (1f - 2 * edges.left / short).coerceIn(GRID_LEAST, GRID_MOST)
        return copy(centerXFraction = .5f, centerYFraction = .5f, widthFraction = side, heightFraction = side)
    }
    val w = (1f - (edges.left + edges.right) / page.width).coerceIn(GRID_LEAST, GRID_MOST)
    val h = (1f - (edges.top + edges.bottom) / page.height).coerceIn(GRID_LEAST, GRID_MOST)
    return copy(
        centerXFraction = (.5f + (edges.left - edges.right) / 2 / page.width).coerceIn(.05f, .95f),
        centerYFraction = (.5f + (edges.top - edges.bottom) / 2 / page.height).coerceIn(.05f, .95f),
        widthFraction = w,
        heightFraction = h
    )
}

/**
 * How far in one side [asked] for can go with the side across from it [kept] where it is, on a page
 * [length] long that way: the grid stays within its sizes, and its middle on the page.
 */
internal fun sideWithin(asked: Float, kept: Float, length: Float) = asked
    .coerceAtMost(min(length * (1 - GRID_LEAST) - kept, kept + .9f * length))
    .coerceAtLeast(max(length * (1 - GRID_MOST) - kept, kept - .9f * length))

/** Whether any of the grids shown goes past [page]: its bleed is drawn there too. */
internal fun List<StackOverlayLayer>.bleedsPast(page: Size) = any { layer ->
    val size = layer.sizeOn(page)
    val x = page.width * layer.centerXFraction
    val y = page.height * layer.centerYFraction
    layer.visible && max(abs(x - page.width / 2) + size.width / 2 - page.width / 2,
        abs(y - page.height / 2) + size.height / 2 - page.height / 2) > 0.5f
}

/** An edge in words: a margin, a bleed or the page's own edge. */
internal fun edgeLabel(px: Float) = when {
    px.roundToInt() > 0 -> "Margin ${px.roundToInt()} px"
    px.roundToInt() < 0 -> "Bleed ${-px.roundToInt()} px"
    else -> "Page edge"
}
