package com.prokhat.ui

import android.app.Application
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the builder keeps between openings, and whose touches it takes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class ShapeBuilderKeepTest {
    @get:Rule val folder = TemporaryFolder()

    // two cells side by side on a page 100 across
    private val mesh = BuilderMesh(listOf(Vertex(0f,0f),Vertex(50f,0f),Vertex(100f,0f),
        Vertex(0f,100f),Vertex(50f,100f),Vertex(100f,100f)),
        listOf(intArrayOf(1,4)),
        listOf(listOf(intArrayOf(0,1,4,3)),listOf(intArrayOf(1,2,5,4))))
    private val blank = Design(mesh,listOf(ShapeLayer(5)))
    private fun filled(vararg cells: Int) = blank.change(blank.layer.copy(cells=cells.toSet()))

    private fun files() = BuilderFiles(100,100,folder.root)
    private fun BuilderFiles.keep(d: Design) = autosave(d,"{}",0f,false)

    @Test fun workNotSavedComesBackAndTheDraftStays() {
        files().save(filled(0),"{}",0f,false)
        assertFalse(files().unsaved())
        files().keep(filled(0,1).copy(nodesEdited=true))

        val again = files()
        assertTrue(again.exists() && again.unsaved())
        val back = again.load()
        assertTrue(back.unsaved && back.design.nodesEdited)
        assertEquals(setOf(0,1),back.design.layer.cells)

        // let go of, the draft saved by hand is what is left
        again.settle(back.design)
        assertFalse(files().unsaved())
        val draft = files().load()
        assertFalse(draft.unsaved)
        assertEquals(setOf(0),draft.design.layer.cells)
    }

    @Test fun savedOrLetGoOfNothingIsKeptLate() {
        val files = files()
        val d = filled(1)
        files.keep(d)
        assertTrue(files.exists())
        files.save(d,"{}",0f,false)
        files.keep(d)
        assertFalse(files.unsaved())
        files.keep(filled(0))
        assertTrue(files.unsaved())
    }

    @Test fun unsavedWorkThatCannotBeReadGivesWayToTheDraft() {
        files().save(filled(0),"{}",0f,false)
        folder.root.resolve("prokhat-shapes-100x100-auto.json").writeText("{")
        assertEquals(setOf(0),files().load().design.layer.cells)
    }

    private var made = blank
    private val board by lazy {
        BuilderBoard(RuntimeEnvironment.getApplication(),100,100).also {
            // tall, to keep the Modify button off the page
            it.measure(View.MeasureSpec.makeMeasureSpec(220,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY))
            it.layout(0,0,220,500)
            it.display(blank,BuilderTool.MERGE,true)
            it.commit = { d -> made = d }
        }
    }

    private class Touch(val tool: Int, val x: Float, val y: Float = 250f, val major: Float = 0f)
    private fun touch(action: Int, time: Long, vararg at: Touch) {
        val e = MotionEvent.obtain(0,time,action,at.size,
            Array(at.size) { i -> MotionEvent.PointerProperties().apply { id=i;toolType=at[i].tool } },
            Array(at.size) { i -> MotionEvent.PointerCoords().apply { x=at[i].x;y=at[i].y;touchMajor=at[i].major;pressure=1f;size=1f } },
            0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
        board.onTouchEvent(e)
        e.recycle()
    }
    private fun tap(time: Long, at: Touch) {
        made = blank
        touch(MotionEvent.ACTION_DOWN,time,at)
        touch(MotionEvent.ACTION_UP,time+20,at)
    }
    private val taken get() = made.layer.cells
    private val pen = MotionEvent.TOOL_TYPE_STYLUS
    private val finger = MotionEvent.TOOL_TYPE_FINGER

    @Test fun theHandThatHoldsThePenFillsNothing() {
        board.palmGuardMs = 250
        tap(0,Touch(finger,60f))
        assertEquals(setOf(0),taken)
        tap(1000,Touch(pen,60f))
        assertEquals(setOf(0),taken)
        // just after the pen, then once that is over
        tap(1100,Touch(finger,60f))
        assertEquals(emptySet<Int>(),taken)
        tap(1400,Touch(finger,60f))
        assertEquals(setOf(0),taken)
        // a whole palm, whenever it comes
        tap(3000,Touch(finger,60f,major=board.resources.displayMetrics.xdpi*2))
        assertEquals(emptySet<Int>(),taken)
    }

    @Test fun aHandRestingBesideThePenDoesNotStopIt() {
        val palm = Touch(finger,180f,major=board.resources.displayMetrics.xdpi*2)
        val second = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val lift = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        touch(MotionEvent.ACTION_DOWN,0,palm)
        touch(second,10,palm,Touch(pen,60f))
        touch(MotionEvent.ACTION_MOVE,20,palm,Touch(pen,62f))
        touch(lift,30,palm,Touch(pen,62f))
        touch(MotionEvent.ACTION_MOVE,40,palm)
        touch(MotionEvent.ACTION_UP,50,palm)
        assertEquals(setOf(0),taken)
    }

    @Test fun withOnlyThePenFillingAFingerMovesThePage() {
        board.stylusOnly = true
        // the page is 204 across: under the pen at 190, the second cell
        tap(0,Touch(pen,190f))
        assertEquals(setOf(1),taken)
        made = blank
        touch(MotionEvent.ACTION_DOWN,1000,Touch(finger,60f))
        for (n in 1..10) touch(MotionEvent.ACTION_MOVE,1000L+n,Touch(finger,60f+8*n))
        touch(MotionEvent.ACTION_UP,1020,Touch(finger,140f))
        assertEquals(emptySet<Int>(),taken)
        // moved 80 to the right, the first cell is there now
        tap(2000,Touch(pen,185f))
        assertEquals(setOf(0),taken)
    }
}
