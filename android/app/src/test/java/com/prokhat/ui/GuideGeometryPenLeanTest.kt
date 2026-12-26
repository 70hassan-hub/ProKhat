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

    @Test fun aLatticeLineByACornerIsWhole() {
        // 2048 page, 24 px at 54 degrees, line 10: past a corner by less than a float can tell.
        val turned = Math.toRadians(54.0)
        for (k in listOf(-10, 10)) {
            val m = -(kotlin.math.sin(turned) / kotlin.math.cos(turned)).toFloat()
            val (a, b) = requireNotNull(clipIsoLine(m, k * 24f / kotlin.math.cos(turned).toFloat(), 921.6f, 860.16f))
            assertTrue((b - a).getDistance() > 2100f)
        }
        // 2160 page, 36 px at 62 degrees, line 12.
        val angle = Math.toRadians(62.0)
        val slope = -(kotlin.math.sin(angle) / kotlin.math.cos(angle)).toFloat()
        val step = 36f / kotlin.math.cos(angle).toFloat()
        val frame = defaultLayerFor(GridOverlayType.NUQTA_PROPORTIONAL)
        val hw = 2160f * frame.widthFraction / 2f
        val hh = 2160f * frame.heightFraction / 2f
        for (k in listOf(-12, 12)) {
            val (a, b) = requireNotNull(clipIsoLine(slope, k * step, hw, hh)) { "line $k" }
            assertTrue("line $k is ${(b - a).getDistance()} long", (b - a).getDistance() > 1500f)
        }
        // And no line anywhere is a stub where a longer one lies.
        for (deg in 30..75) for (size in 20..60 step 2) {
            val turn = Math.toRadians(deg.toDouble())
            val m = -tan(turn).toFloat()
            val c = size / kotlin.math.cos(turn).toFloat()
            val most = kotlin.math.ceil((hh + hw * abs(m)) / c).toInt()
            for (k in -most..most) {
                // How far the line is from the middle says whether it crosses the frame.
                val off = abs(k * size.toFloat())
                val reach = (hw * kotlin.math.sin(turn) + hh * kotlin.math.cos(turn)).toFloat()
                val line = clipIsoLine(m, k * c, hw, hh)
                if (off < reach - 1f) assertNotNull("$deg, $size, $k", line)
                val inner = abs(hw * kotlin.math.sin(turn) - hh * kotlin.math.cos(turn)).toFloat()
                if (off < inner) assertTrue("$deg, $size, $k", (line!!.second - line.first).getDistance() > 2f * hh - 1f)
            }
        }
    }

    @Test fun aPortraitGoldenSpiralIsTheLandscapeOneOnItsSide() {
        val wide = goldenSpiralPoints(1618f, 1000f, false, false)
        val tall = goldenSpiralPoints(1000f, 1618f, false, false)
        assertEquals(7 * 17, wide.size)
        assertEquals(wide.size, tall.size)
        for ((a, b) in wide.zip(tall)) {
            assertEquals(a.x, b.y, 0.01f)
            assertEquals(a.y, b.x, 0.01f)
        }
        // Of any proportions it is one line, as on a 9:16 page.
        for ((w, h) in listOf(918f to 1632f, 1632f to 918f, 1000f to 1500f, 1000f to 1990f, 1000f to 1000f)) {
            val points = goldenSpiralPoints(w, h, false, false)
            assertTrue(points.size >= 17)
            for ((p, q) in points.zipWithNext()) assertTrue("$w x $h", (p - q).getDistance() < 100f)
        }
        val flipped = goldenSpiralPoints(1000f, 1618f, true, false)
        assertEquals(-tall[20].x, flipped[20].x, 0.01f)
        assertEquals(tall[20].y, flipped[20].y, 0.01f)
    }
}
