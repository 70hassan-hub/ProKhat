package com.prokhat.ui

import android.app.Application
import androidx.compose.ui.geometry.Offset
import kotlin.math.hypot
import kotlin.math.max
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class HarakaPlaceTest {
    private val marks by lazy { harakatCatalog(RuntimeEnvironment.getApplication().assets) }
    private val rgb = 0x3080C0

    private fun MarkPicture.w() = image.width.toInt()
    private fun MarkPicture.h() = image.height.toInt()
    private fun MarkPicture.alpha(x: Int, y: Int) = image.rgba[(y * w() + x) * 4 + 3].toInt() and 0xff

    /** The box of what is painted: left, top, right, bottom, in the picture. */
    private fun MarkPicture.painted(): List<Int> {
        val x = (0 until w()).filter { i -> (0 until h()).any { alpha(i, it) > 0 } }
        val y = (0 until h()).filter { i -> (0 until w()).any { alpha(it, i) > 0 } }
        return listOf(x.first(), y.first(), x.last() + 1, y.last() + 1)
    }

    @Test fun everyMarkIsPaintedWholeInTheColourAndSizeAsked() {
        for (mark in marks) {
            val made = mark.picture(rgb, MarkPlace(Offset(200f, 150f), 120f))!!
            val bytes = made.image.rgba
            for (i in bytes.indices step 4) {
                val c = (bytes[i].toInt() and 0xff shl 16) or (bytes[i + 1].toInt() and 0xff shl 8) or (bytes[i + 2].toInt() and 0xff)
                if (c != rgb) fail("${mark.id}: $c at ${i / 4}")
            }
            val (left, top, right, bottom) = made.painted()
            assertEquals(mark.id, 120f, max(right - left, bottom - top).toFloat(), 4f)
            assertEquals(mark.id, 200f, made.x + (left + right) / 2f, 2.5f)
            assertEquals(mark.id, 150f, made.y + (top + bottom) / 2f, 2.5f)
            // nothing of it is cut off at the picture's edge, and something of it is solid
            assertTrue(mark.id, left > 0 && top > 0 && right < made.w() && bottom < made.h())
            assertTrue(mark.id, (0 until made.h()).any { y -> (0 until made.w()).any { made.alpha(it, y) == 255 } })
        }
    }

    @Test fun aHoleInAMarkStaysOpen() {
        // a ring's middle
        val mark = Haraka(HarakaShape.SUKUN, HarakaScript.OTHER, 1,
            "M-1000 -1000L1000 -1000L1000 1000L-1000 1000ZM-400 -400L-400 400L400 400L400 -400Z")
        val made = mark.picture(rgb, MarkPlace(Offset(100f, 100f), 100f))!!
        assertEquals(0, made.alpha(100 - made.x, 100 - made.y))
        assertEquals(255, made.alpha(60 - made.x, 100 - made.y))
    }

    @Test fun aTurnedMarkIsPaintedTurned() {
        val mark = marks.first { it.shape == HarakaShape.MADDA }
        val (l, t, r, b) = mark.picture(rgb, MarkPlace(Offset(200f, 200f), 160f))!!.painted()
        val (l2, t2, r2, b2) = mark.picture(rgb, MarkPlace(Offset(200f, 200f), 160f, 90f))!!.painted()
        assertTrue(r - l > b - t)
        assertEquals((r - l).toFloat(), (b2 - t2).toFloat(), 4f)
        assertEquals((b - t).toFloat(), (r2 - l2).toFloat(), 4f)
        // clockwise, as the guide shows it: what points right points down
        val arrow = Haraka(HarakaShape.OTHER, HarakaScript.OTHER, 1, "M-1000 -100L1000 0L-1000 100Z")
        val tip = arrow.rings(Offset(50f, 50f), 80f, 90f).single()[1]
        assertEquals(50f, tip.x, .01f)
        assertEquals(90f, tip.y, .01f)
    }

    @Test fun aMarkAtACornerOrTooBigIsKeptWholeOnTheCanvas() {
        val mark = marks.first()
        for (side in listOf(90f, 900f)) for (x in listOf(.05f, .95f)) for (y in listOf(.05f, .95f)) {
            val guide = PlacedHarakatGhost(mark = mark, xFraction = x, yFraction = y, scalePx = side, rotationDeg = 30f)
            val place = mark.place(guide, null, 42f, 300, 200)
            if (side == 90f) assertEquals(side, place.side, 0f)
            assertEquals(30f, place.degrees, 0f)
            val made = mark.picture(rgb, place)!!
            assertTrue(made.x >= 0 && made.y >= 0 && made.x + made.w() <= 300 && made.y + made.h() <= 200)
            for (i in 0 until made.w()) assertEquals(0, made.alpha(i, 0) + made.alpha(i, made.h() - 1))
            for (i in 0 until made.h()) assertEquals(0, made.alpha(0, i) + made.alpha(made.w() - 1, i))
        }
    }

    @Test fun aMarkGoesWhereItsOwnGuideIsElseWhereTheCanvasIsSeen() {
        val (mark, other) = marks
        val first = PlacedHarakatGhost(mark = mark, xFraction = .25f, yFraction = .5f, scalePx = 80f, rotationDeg = 45f)
        val last = first.copy(instanceId = "last", xFraction = .75f)
        val others = PlacedHarakatGhost(mark = other)
        val guides = listOf(first, last, others)
        assertEquals(first, guides.guideFor(mark, first.instanceId))
        assertEquals(last, guides.guideFor(mark, others.instanceId))
        assertNull(listOf(others).guideFor(mark, others.instanceId))
        assertEquals(MarkPlace(Offset(250f, 500f), 80f, 45f), mark.place(first, Offset(700f, 700f), 42f, 1000, 1000))
        assertEquals(MarkPlace(Offset(700f, 600f), 42f * 2.4f), mark.place(null, Offset(700f, 600f), 42f, 1000, 1000))
        assertEquals(Offset(500f, 500f), mark.place(null, null, 42f, 1000, 1000).centre)
    }

    /** Beside a fine pen a mark came in smaller than its own handles; a guide's size is the user's own. */
    @Test fun aNewMarkIsNeverTooSmallToSee() {
        val mark = marks.first()
        val seen = clearMarkPx(Offset(1000f, 1000f), Offset(1000f, 1266f), 2048, 2048)
        assertEquals(266f, seen, 0f)
        assertEquals(266f, mark.place(null, null, 11f, 2048, 2048, seen).side, 0f)
        assertEquals("zoomed in, beside the pen's letters", 192f, mark.place(null, null, 80f, 2048, 2048, 30f).side, 0f)
        val guide = PlacedHarakatGhost(mark = mark, scalePx = 60f)
        assertEquals(60f, mark.place(guide, null, 11f, 2048, 2048, seen).side, 0f)
        assertEquals("half of a small canvas", 100f, clearMarkPx(Offset.Zero, Offset(900f, 0f), 200, 400), 0f)
        assertEquals(0f, clearMarkPx(null, Offset.Zero, 200, 400), 0f)
    }

    @Test fun outlinesFollowTheMarkAsClosedRings() {
        for (mark in marks) {
            val at = MarkPlace(Offset(200f, 200f), 300f, 20f)
            val rings = mark.rings(at.centre, at.side, at.degrees)
            assertEquals(mark.id, mark.d.count { it == 'M' }, rings.size)
            for (ring in rings) {
                assertTrue(mark.id, ring.size >= 3)
                assertNotEquals(mark.id, ring.first(), ring.last())
            }
            val points = rings.flatten()
            val made = mark.picture(rgb, at)!!
            val (left, top, right, bottom) = made.painted()
            assertEquals(mark.id, (made.x + left).toFloat(), points.minOf { it.x }, 3f)
            assertEquals(mark.id, (made.y + top).toFloat(), points.minOf { it.y }, 3f)
            assertEquals(mark.id, (made.x + right).toFloat(), points.maxOf { it.x }, 3f)
            assertEquals(mark.id, (made.y + bottom).toFloat(), points.maxOf { it.y }, 3f)
        }
        // a round drawn with four curves stays round
        val k = 552
        val round = Haraka(HarakaShape.DOTS, HarakaScript.OTHER, 1, "M1000 0C1000 $k $k 1000 0 1000" +
            "C-$k 1000 -1000 $k -1000 0C-1000 -$k -$k -1000 0 -1000C$k -1000 1000 -$k 1000 0Z")
        val ring = round.rings(Offset.Zero, 1000f, 0f).single()
        for ((a, b) in ring.zip(ring.drop(1) + ring.first()))
            assertEquals(500f, hypot((a.x + b.x) / 2, (a.y + b.y) / 2), .4f)
    }

    @Test fun aTapFindsTheTopmostGuideUnderItThenOneBesideIt() {
        val square = Haraka(HarakaShape.DOTS, HarakaScript.OTHER, 1, "M-1000 -500L1000 -500L1000 500L-1000 500Z")
        val low = PlacedHarakatGhost(instanceId = "low", mark = square, xFraction = .3f, yFraction = .5f, scalePx = 100f)
        val top = low.copy(instanceId = "top", xFraction = .35f)
        val stood = low.copy(instanceId = "stood", xFraction = .8f, rotationDeg = 90f)
        val guides = listOf(low, top, stood)
        fun at(x: Float, y: Float, reach: Float = 0f) = guides.at(Offset(x, y), 1000f, 1000f, reach)?.instanceId
        assertEquals("top", at(320f, 500f))
        assertEquals("low", at(255f, 500f))
        assertEquals("stood", at(800f, 545f))
        assertNull(at(845f, 500f))
        assertEquals("stood", at(845f, 500f, 30f))
        // one it is on comes before one above it that it is only near
        assertEquals("low", at(295f, 500f, 30f))
        assertNull(at(600f, 100f, 30f))
    }
}
