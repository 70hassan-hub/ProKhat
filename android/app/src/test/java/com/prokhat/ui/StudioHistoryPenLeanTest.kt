package com.prokhat.ui

import org.junit.Assert.*
import org.junit.Test

class StudioHistoryPenLeanTest {
    @Test fun aDragIsOneStep() {
        val h = History(0)
        for (v in 1..5) h.change(v, "angle")
        h.settle()
        h.change(6, "angle")
        h.change(7, "size")
        h.undo(); assertEquals(6, h.now)
        h.undo(); assertEquals(5, h.now)
        h.undo(); assertEquals(0, h.now)
        assertFalse(h.canUndo)
        h.redo(); assertEquals(5, h.now)
        // a drag on from what Redo brought back is a step of its own
        h.change(8, "angle")
        assertFalse(h.canRedo)
        h.undo(); assertEquals(5, h.now)
        h.change(5)
        assertTrue(h.canRedo)
    }

    @Test fun onlySoManySteps() {
        val h = History(0, limit = 3)
        for (v in 1..9) h.change(v)
        repeat(9) { h.undo() }
        assertEquals(6, h.now)
    }

    @Test fun thePensNameStaysAheadOfItsWidth() {
        val label = penLabel("قلم الثلث", 76.2f)
        val bidi = java.text.Bidi(label, java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
        assertTrue(bidi.baseIsLeftToRight())
        assertEquals(0, bidi.getLevelAt(label.indexOf("76")) % 2)
        assertTrue(label.endsWith("76 px"))
    }
}
