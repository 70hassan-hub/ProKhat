package com.prokhat.ui

import android.app.Application
import com.prokhat.store.ProKhatPrefsStore
import io.github.artcraftandroid.procraft.core.BrushInfo
import io.github.artcraftandroid.procraft.core.BrushSetInfo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StudioPenSwitchTest {
    private val stock = factoryDefaultArabicBrushes()
    private val thuluth = stock.first()
    private val ruqah = stock.first { it.id == "qalam_ruqah" }
    private val store = ProKhatPrefsStore(RuntimeEnvironment.getApplication())

    /** The paint tool alone. The canvas keeps it from one artwork to the next. */
    private class Paint : StudioCanvas {
        var library: StudioLibraryBrush? = StudioLibraryBrush("Inking", 0, "Dry Ink", 3)
        var pen: ArabicCalligraphyBrushUi? = null
        var width = 80f
        var nib: Float? = null
        var refuses = false
        var deleted = false

        override fun paintWidthPx() = width
        override fun nibOf() = nib
        override fun libraryBrush() = library
        override fun apply(pen: ArabicCalligraphyBrushUi, widthPx: Float, nibOf: Float?): Boolean {
            if (refuses) return false
            library = null
            this.pen = pen
            width = widthPx
            nib = nibOf
            return true
        }
        override fun choose(brush: StudioLibraryBrush): Boolean {
            if (deleted) return false
            library = brush
            pen = null
            nib = null
            width = 80f
            return true
        }
    }

    private val paint = Paint()
    private fun open() = StudioPenSwitch(paint, store, thuluth)

    @Test fun thePenAndItsWidthComeBackFromHarakat() {
        val pens = open()
        assertTrue(pens.apply(ruqah))
        paint.width = 300f // the side slider
        pens.toggle(114f)
        assertTrue(pens.harakat)
        assertEquals(114f, paint.width)
        assertEquals(300f, pens.nibOfPx)
        // Another mark's nib is still a stand-in for the same main pen.
        pens.useHarakat(126f)
        assertEquals(300f, pens.nibOfPx)
        pens.toggle(114f)
        assertFalse(pens.harakat)
        assertEquals("qalam_ruqah", paint.pen?.id)
        assertEquals(300f, paint.width)
    }

    @Test fun aPenChangedInTheStudioIsWrittenWithOnceItIsLeft() {
        val pens = open()
        pens.apply(ruqah)
        paint.width = 90f // the side slider
        val turned = ruqah.copy(angleDeg = 30f)
        assertTrue(pens.left(turned, ruqah))
        assertEquals(30f, paint.pen?.angleDeg)
        assertEquals("only its angle was changed", 90f, paint.width)
        // its own size changed, it has that
        assertTrue(pens.left(turned.copy(defaultSizePx = 50f), turned))
        assertEquals(50f, paint.width)
        // another pen changed there is taken up, one looked at is not
        val now = pens.pen
        assertFalse(pens.left(thuluth, thuluth))
        assertFalse(pens.left(now, now))
        assertEquals(now, pens.pen)
        assertTrue(pens.left(thuluth.copy(aspectRatio = .3f), thuluth))
        assertEquals("qalam_thuluth", paint.pen?.id)
        assertEquals(thuluth.defaultSizePx, paint.width)
        // a new copy too
        assertTrue(pens.left(ruqah.copy(id = "mine"), null))
        assertEquals("mine", pens.pen.id)
    }

    @Test fun changesLeftWithoutApplyBeforeReachThePenInHand() {
        val pens = open()
        pens.apply(ruqah)
        val turned = ruqah.copy(angleDeg = 30f)
        assertTrue(pens.left(turned, turned))
        assertEquals(30f, paint.pen?.angleDeg)
        // but a library brush isn't put down for a pen only looked at
        paint.library = StudioLibraryBrush("Inking", 0, "Dry Ink", 3)
        assertFalse(pens.left(turned.copy(angleDeg = 40f), turned.copy(angleDeg = 40f)))
        assertNotNull(paint.library)
        assertTrue(pens.left(turned.copy(angleDeg = 40f), turned))
        assertNull(paint.library)
    }

    @Test fun reopeningAnArtworkKeepsThePenAndTheMode() {
        open().apply { apply(ruqah.copy(angleDeg = 58f)); toggle(10f) }
        val again = open()
        assertTrue(again.harakat)
        assertEquals("qalam_ruqah", again.pen.id)
        again.toggle(4f)
        assertEquals(58f, paint.pen?.angleDeg)
        assertEquals(ruqah.defaultSizePx, paint.width)
        val main = open()
        assertFalse(main.harakat)
        assertEquals("qalam_ruqah", main.pen.id)
        // Harakat, then a library brush with the studio closed: not harakat on the next opening.
        main.toggle(10f)
        paint.library = StudioLibraryBrush("Inking", 0, "Technical Pen", 1)
        paint.nib = null
        assertFalse(open().harakat)
    }

    @Test fun aLibraryBrushInHandComesBackFromHarakat() {
        val before = paint.library
        open().toggle(30f)
        assertEquals("qalam_thuluth", paint.pen?.id)
        open().toggle(30f) // reopened in between
        assertEquals(before, paint.library)
        assertEquals(80f, paint.width)
        // Deleted meanwhile, the studio's pen stands in at the brush's width.
        open().toggle(30f)
        paint.deleted = true
        open().toggle(30f)
        assertEquals("qalam_thuluth", paint.pen?.id)
        assertEquals(80f, paint.width)
    }

    @Test fun choosingAnotherBrushLeavesHarakat() {
        val pens = open()
        pens.toggle(30f)
        pens.brushChanged() // the nib itself
        assertTrue(pens.harakat)
        paint.library = StudioLibraryBrush("Inking", 0, "Technical Pen", 1)
        paint.nib = null
        paint.width = 12f
        pens.brushChanged()
        assertFalse(pens.harakat)
        pens.toggle(5f)
        assertEquals(12f, pens.nibOfPx)
        pens.toggle(5f)
        assertEquals("Technical Pen", paint.library?.brush)
    }

    @Test fun theNibChosenAgainFromTheLibraryIsStillTheNib() {
        val pens = open()
        pens.apply(thuluth)
        pens.toggle(16f)
        paint.library = StudioLibraryBrush("Inking", 0, "Technical Pen", 1)
        paint.nib = null
        pens.brushChanged()
        assertFalse(pens.harakat)
        // Previous brush, or the studio's slot picked in the library.
        paint.library = null
        paint.nib = 42f
        paint.width = 16f
        pens.brushChanged()
        assertTrue(pens.harakat)
        assertEquals(42f, pens.nibOfPx)
        assertTrue(open().harakat)
        pens.toggle(16f)
        assertFalse(pens.harakat)
        assertEquals(42f, paint.width)
        assertEquals(thuluth, paint.pen)
    }

    @Test fun aNibOfAnotherLibraryGoesBackToItsOwnWidth() {
        open().toggle(30f) // over Dry Ink, 80 px
        // Another library's slot, left on the nib of a 42 px pen.
        paint.nib = 42f
        paint.width = 16f
        val pens = open()
        assertTrue(pens.harakat)
        pens.toggle(16f)
        assertNull(paint.library)
        assertEquals(42f, paint.width)
        assertFalse(pens.harakat)
    }

    @Test fun aBrushIsFoundAgainAsSetsMoveAndAreCopied() {
        fun set(at: Int, name: String, vararg brushes: String) = BrushSetInfo(
            name, brushes.mapIndexed { i, b -> BrushInfo(at.toUInt(), i.toUInt(), b) }, 0u, null
        )
        val sets = listOf(set(0, "Inking", "A", "B"), set(1, "Inking", "A", "B"), set(2, "Other", "B"))
        val place = placeOf(sets[1].brushes[1], sets)
        assertEquals(sets[1].brushes[1], brushAt(place, sets))
        val moved = listOf(set(0, "ProKhat Studio", "Live Qalam"), set(1, "Inking", "A", "B"),
            set(2, "Inking", "A", "New", "B"), set(3, "Other", "B"))
        assertEquals(moved[2].brushes[2], brushAt(place, moved))
        assertEquals(sets[0].brushes[1], brushAt(place, listOf(sets[0], sets[2])))
        assertNull(brushAt(place, listOf(sets[2])))
    }

    @Test fun aRefusedPenChangesNothing() {
        val pens = open()
        paint.refuses = true
        assertFalse(pens.apply(ruqah))
        pens.toggle(30f)
        assertFalse(pens.harakat)
        assertEquals("qalam_thuluth", pens.pen.id)
        assertNull(store.loadStudioPen())
    }

    @Test fun blendedAlwaysBlends() {
        assertEquals(0f, azimuthWeight(thuluth))
        assertEquals(0.18f, azimuthWeight(thuluth.copy(angleMode = QalamAngleMode.AZIMUTH_BLENDED)))
        val diwani = stock.first { it.id == "qalam_wissam" }
        assertEquals(0.26f, azimuthWeight(diwani))
        assertEquals(1f, azimuthWeight(diwani.copy(angleMode = QalamAngleMode.AZIMUTH_FOLLOW)))
    }
}
