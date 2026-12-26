package com.prokhat.ui

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.tan

class GuideGeometryPenLeanTest {
    @Test fun slantsKeepTheirAngleAtTheSideEdges() {
        val lines = mutableListOf<List<Float>>()
        val slope = tan(Math.toRadians(38.0)).toFloat()
        forEachSlant(500f, -350f, -170f, slope, 92f) { x1, y1, x2, y2 -> lines += listOf(x1, y1, x2, y2) }
        assertTrue(lines.any { it[0] == 500f })
        assertTrue(lines.any { it[2] == -500f })
        for ((x1, y1, x2, y2) in lines) {
            assertEquals(38.0, Math.toDegrees(atan2((y2 - y1).toDouble(), (x1 - x2).toDouble())), 0.1)
            assertTrue(y1 >= -350.01f && y2 <= -169.99f)
        }
    }

    @Test fun reciprocalsMeetTheDiagonalAtRightAnglesInsideThePage() {
        for ((w, h) in listOf(1600f to 900f, 900f to 1600f, 1000f to 1000f)) {
            val (x, y) = reciprocalReach(w, h)
            assertTrue(x <= w && y <= h && (x == w || y == h))
            // Down to the right against up to the right.
            assertTrue(abs(x * w - y * h) < 1f)
        }
    }

    @Test fun aGuideSizedByHandStopsFollowingThePen() {
        val guide = defaultLayerFor(GridOverlayType.NUQTA_PROPORTIONAL).copy(nuqtaPx = 30f)
        assertEquals(64f, syncStackToActiveQalam(listOf(guide), 64f).single().nuqtaPx)
        val byHand = guide.copy(syncToActiveQalam = false)
        assertEquals(30f, syncStackToActiveQalam(listOf(byHand), 64f).single().nuqtaPx)
    }
}
