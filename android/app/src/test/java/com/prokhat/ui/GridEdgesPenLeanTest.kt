package com.prokhat.ui

import androidx.compose.ui.geometry.Size
import org.junit.Assert.*
import org.junit.Test

class GridEdgesPenLeanTest {
    private val page = Size(2000f, 3000f)

    @Test fun everyGridTakesAMarginAndABleed() {
        for (type in GridOverlayType.entries) for (px in listOf(840f, 200f, 0f, -120f, -500f)) {
            val edges = defaultLayerFor(type).withEdges(GridEdges.all(px), page).edges(page)
            for (side in listOf(edges.left, edges.top, edges.right, edges.bottom)) assertEquals("$type $px", px, side, 1f)
        }
    }

    @Test fun onlyAGridPastThePageIsDrawnThere() {
        val grid = defaultLayerFor(GridOverlayType.MODULAR)
        fun past(e: GridEdges, shown: Boolean = true) = listOf(grid.withEdges(e, page).copy(visible = shown)).bleedsPast(page)
        assertFalse(past(GridEdges.all(0f)))
        assertTrue(past(GridEdges.all(-5f)))
        assertTrue(past(GridEdges(-5f, 100f, 100f, 100f)))
        assertTrue(past(GridEdges(100f, 100f, 100f, -5f)))
        assertFalse(past(GridEdges.all(-5f), shown = false))
    }

    @Test fun undoStepsAreBoundByWhatTheyHold() {
        fun kept(count: Int, parts: (Int) -> List<Pair<Any, Long>>) = MutableList(count) { it }.apply { keepNearest(room = 1000L, parts = parts) }
        assertEquals((100..399).toList(), kept(400) { emptyList() })
        // each holding something of its own
        assertEquals((30..39).toList(), kept(40) { listOf(Any() to 100L) })
        // too large, the newest eight stay
        assertEquals((32..39).toList(), kept(40) { listOf(Any() to 900L) })
        // what they share counts once
        val shared = Any()
        assertEquals(200, kept(200) { listOf(shared to 900L) }.size)
    }
}
