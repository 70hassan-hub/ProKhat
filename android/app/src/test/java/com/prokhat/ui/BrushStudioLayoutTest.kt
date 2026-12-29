package com.prokhat.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.procraft.core.PadStroke
import io.github.artcraftandroid.procraft.ui.ActivityKnown
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The studio on a tablet held upright, in the room its host leaves it, with its bar. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w740dp-h1100dp-xhdpi")
class BrushStudioLayoutTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ActivityKnown()).around(compose)

    private val stock = factoryDefaultArabicBrushes()
    private val naskh = stock.first { it.nameEn == "Book Naskh" }
    private val empty = CalligraphyBrushSetUi("empty", "Empty", "Empty set", false, emptyList())
    private val brushes = History(StudioBrushes.at(defaultCalligraphyBrushSets() + empty, naskh.id))
    private var visit by mutableStateOf(0)
    private var held: Any? = null
    private val pen get() = brushes.now.shown
    private var back = 0
    private var padInk: PadInk? = null

    private fun show() {
        compose.setContent {
            Column {
                BrushStudioBar(pen?.nameAr.orEmpty(), brushes.canUndo, brushes.canRedo, pen != null,
                    { back++ }, { brushes.undo(); visit++ }, { brushes.redo(); visit++ }, {}, {})
                ArabicCalligraphyBrushStudioScreen(brushes.now.sets, brushes.now.pen,
                    { brushes.change(brushes.now.copy(sets = it), held) },
                    { set, shown -> brushes.amend(brushes.now.copy(set = set, pen = shown)) },
                    {}, {}, onHold = { held = it; if (it == null) brushes.settle() },
                    activeSetId = brushes.now.set, visit = visit, padInk = padInk)
            }
        }
        compose.waitForIdle()
    }

    private fun slide(value: Float, letGo: Boolean) {
        // the first slider is the cut angle's
        val slider = compose.onAllNodes(hasSetProgress()).onFirst().fetchSemanticsNode()
        compose.runOnIdle { slider.config[SemanticsActions.SetProgress].action!!(value) }
        if (letGo) compose.runOnIdle { held = null; brushes.settle() }
        compose.waitForIdle()
    }
    private fun hasSetProgress() = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)
    private fun angle() = brushes.now.sets[0].brushes.first { it.nameEn == "Book Naskh" }.angleDeg

    @Test fun wordsKeepTheirRoomUpright() {
        show()
        for (mode in QalamAngleMode.entries) {
            val chip = compose.onNodeWithText(mode.label).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("${mode.label}: $chip", chip.bottom - chip.top < 50.dp && chip.right <= 740.dp && chip.right - chip.left > 70.dp)
        }
        val said = compose.onNodeWithText(naskh.description).getUnclippedBoundsInRoot()
        assertTrue("$said", said.bottom - said.top < 44.dp)
    }

    @Test fun undoAndRedoAPenAndGoBack() {
        show()
        val was = angle()
        compose.onNodeWithText("Undo").assertIsNotEnabled()
        slide(40f, letGo = true)
        assertEquals(40f, angle(), 1f)
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(was, angle(), 0f)
        // Apply takes the pen the studio last told its host of
        assertEquals(was, pen!!.angleDeg, 0f)
        compose.onNodeWithText("Redo").performClick()
        compose.waitForIdle()
        assertEquals(40f, pen!!.angleDeg, 1f)
        compose.onNodeWithText("Back", substring = true).performClick()
        assertEquals(1, back)
    }

    @Test fun undoingACopyGoesBackToItsPen() {
        show()
        for (into in listOf("الخط العربي والفارسي (Arabic & Farsi)", "Empty set (Empty)")) {
            // the last Duplicate is the settings' own; the cards' come first
            compose.onAllNodesWithText("Duplicate").onLast().performClick()
            compose.onNodeWithText(into).performClick()
            compose.waitForIdle()
            assertEquals("Book Naskh Copy", pen?.nameEn)
            compose.onNodeWithText("Undo").performClick()
            compose.waitForIdle()
            assertEquals(naskh, pen)
            compose.onNodeWithText(naskh.description).assertIsDisplayed()
        }
    }

    @Test fun undoFromAnEmptySetGoesBackToThePenItChanges() {
        show()
        slide(40f, letGo = true)
        compose.onNodeWithText("Empty set").performClick()
        compose.waitForIdle()
        assertNull(pen)
        compose.onNodeWithText("Apply", substring = true).assertIsNotEnabled()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(naskh, pen)
        compose.onNodeWithText(naskh.description).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w446dp-h900dp-xhdpi") fun halfAScreenKeepsApplyAndGoesOverToTheSettings() {
        show()
        val apply = compose.onNodeWithText("Apply · تطبيق").getUnclippedBoundsInRoot()
        assertTrue("$apply", apply.right <= 446.dp && apply.right - apply.left > 100.dp)
        compose.onNodeWithText("Thuluth Qalam").performClick()
        compose.waitForIdle()
        assertTrue(compose.onNodeWithTag("test pad").getUnclippedBoundsInRoot().right <= 446.dp)
    }

    private fun padPlace() = compose.onNodeWithTag("test pad").assertIsDisplayed().getUnclippedBoundsInRoot()

    /** Goes through every setting to the last: each comes into view under the pad, which stays where it was. */
    private fun thePadStaysOverEverySetting() {
        val was = padPlace()
        for (setting in listOf("Qattah Cut Angle", "Nib Thickness (Aspect Ratio)", "Default Nib Size", "Full Azimuth", "Stroke Spacing",
            "StreamLine Stabilization", "Pressure Width Flex", "Tilt Corner-Hairline Sensitivity", "Ink Flow", "Pressure Bleed",
            "Velocity Dry-Ink Break", "Paper Grain")) {
            val at = compose.onNodeWithText(setting).performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$setting: $at, the pad $was", at.top >= was.bottom)
            assertEquals(setting, was, padPlace())
        }
        compose.onAllNodes(hasSetProgress()).onLast().performScrollTo().assertIsDisplayed()
        assertEquals(was, padPlace())
    }

    @Test fun thePadStaysWhileTheSettingsScroll() {
        show()
        thePadStaysOverEverySetting()
    }

    @Test @Config(qualifiers = "w1280dp-h628dp-land-xhdpi") fun thePadStaysOnATabletOnItsSide() {
        show()
        thePadStaysOverEverySetting()
    }

    @Test @Config(qualifiers = "w900dp-h400dp-land-xhdpi") fun aShortWindowLeavesMoreRoomForTheSettings() {
        show()
        val pad = padPlace()
        val settings = compose.onNodeWithTag("brush settings").getUnclippedBoundsInRoot()
        assertTrue("$pad $settings", pad.bottom - pad.top < settings.bottom - settings.top)
        thePadStaysOverEverySetting()
    }

    @Test fun thePadStaysWhileASliderMovesAndForAnotherPen() {
        show()
        val was = padPlace()
        slide(9f, letGo = false)
        assertEquals(was, padPlace())
        slide(60f, letGo = true)
        assertEquals(was, padPlace())
        compose.onNodeWithText("Thuluth Qalam").performClick()
        compose.waitForIdle()
        assertEquals(was, padPlace())
    }

    @Test fun thePadsHeightGoesByItsPane() {
        for ((pane, tall) in listOf(-20 to 0f, 0 to 0f, 200 to 90f, 300 to 108f, 472 to 169.9f, 500 to 170f, 1000 to 170f)) {
            assertEquals("$pane", tall, studioPadHeight(pane.dp).value, 0.1f)
        }
    }

    @Test fun thePadsNibFollowsTheSettings() {
        // the size to both ends of its slider, where the nib stood still
        val reaches = listOf(4f, 10f, 94f, 150f, 200f).map { padNib(naskh.copy(angleDeg = 0f, defaultSizePx = it), 2f).first.x }
        assertEquals(reaches.distinct().sorted(), reaches)
        val upright = padNib(naskh.copy(angleDeg = 90f, defaultSizePx = 200f), 2f).first
        assertEquals(0f, upright.x, 0.01f)
        assertEquals(reaches.last(), upright.y, 0.01f)
        val (thin, thick) = listOf(0.1f, 0.4f).map { padNib(naskh.copy(aspectRatio = it, defaultSizePx = 100f), 2f).second }
        assertEquals(4f, thick / thin, 0.01f)
    }

    @Test fun theSampleHeadIsLargeAndFollowsTheSettings() {
        val sizes = listOf(4f, 11f, 42f, 94f, 200f)
        val heads = sizes.map { padHead(naskh.copy(angleDeg = 0f, defaultSizePx = it), 60f).first.x }
        assertEquals(heads.distinct().sorted(), heads)
        assertEquals(60f, heads.last(), 0.01f)
        // larger than the small nib it stands for
        assertTrue(heads[1] > 2f * padNib(naskh.copy(angleDeg = 0f, defaultSizePx = 11f), 1f).first.x)
        val turned = padHead(naskh.copy(angleDeg = 90f, defaultSizePx = 200f), 60f).first
        assertEquals(0f, turned.x, 0.01f)
        assertEquals(60f, turned.y, 0.01f)
    }

    @Test fun aTapsShakeFillsOneRegion() {
        // cells 4 across, on a page drawn about 1 to 1 dp
        val n = 25
        val points = (0..n).flatMap { y -> (0..n).map { x -> Vertex(x * 4f, y * 4f) } }
        val cells = (0 until n).flatMap { y -> (0 until n).map { x ->
            val at = y * (n + 1) + x
            listOf(intArrayOf(at, at + 1, at + n + 2, at + n + 1))
        } }
        val board = BuilderBoard(compose.activity, 100, 100)
        // tall, to keep the Modify button off the page
        board.measure(View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY))
        board.layout(0, 0, 220, 500)
        val blank = Design(BuilderMesh(points, emptyList(), cells), listOf(ShapeLayer(0)))
        var made = blank
        board.commit = { made = it }
        fun stroke(vararg at: Float) {
            board.display(blank, BuilderTool.MERGE, true)
            at.forEachIndexed { i, x ->
                for (action in listOfNotNull(if (i == 0) 0 else 2, 1.takeIf { i == at.lastIndex })) {
                    val e = android.view.MotionEvent.obtain(0, i * 8L, action, x, 251f, 0)
                    board.onTouchEvent(e)
                    e.recycle()
                }
            }
        }
        stroke(110f, 111f)
        assertEquals(1, made.layer.cells.size)
        stroke(110f, 150f)
        // more than the row the pen went along
        assertTrue("${made.layer.cells.size}", made.layer.cells.size > 10)
    }

    @Test fun undoTakesBackTheLastTestStroke() {
        show()
        // the sample an empty pad shows is no stroke
        compose.onNodeWithText("Clear").assertIsNotEnabled()
        compose.onNodeWithText("Undo stroke").assertIsNotEnabled()
        val pad = compose.onNodeWithTag("test pad")
        pad.performTouchInput { swipe(centerLeft + percentOffset(.1f, .2f), center + percentOffset(0f, .2f)) }
        compose.onNodeWithText("Clear").assertIsEnabled().performClick()
        compose.onNodeWithText("Clear").assertIsNotEnabled()
        compose.onNodeWithText("Undo stroke").performClick()
        compose.onNodeWithText("Clear").assertIsEnabled()
        compose.onNodeWithText("Undo stroke").performClick()
        compose.onNodeWithText("Clear").assertIsNotEnabled()
        compose.onNodeWithText("Undo stroke").assertIsNotEnabled()
    }

    /** The engine draws the pad: each change of the pen and each stroke asks for it again, the head's place the same. */
    @Test fun thePadIsDrawnAgainForEverySettingAndStroke() {
        val asked = java.util.Collections.synchronizedList(mutableListOf<Pair<ArabicCalligraphyBrushUi, List<PadStroke>>>())
        val heads = java.util.Collections.synchronizedSet(mutableSetOf<Float>())
        padInk = { pen, strokes, size, aside, head ->
            asked += pen to strokes
            heads += aside
            assertTrue(head > 1f && head < size.height)
            androidx.compose.ui.graphics.ImageBitmap(size.width, size.height)
        }
        show()
        compose.waitUntil(5000) { asked.isNotEmpty() }
        assertEquals(naskh, asked.last().first)
        assertTrue(asked.last().second.isEmpty())
        val sliders = compose.onAllNodes(hasSetProgress())
        for (i in 0 until sliders.fetchSemanticsNodes().size) {
            val before = pen
            val slider = sliders[i].fetchSemanticsNode()
            val at = slider.config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo]
            val to = if (at.current < at.range.endInclusive) at.range.endInclusive else at.range.start
            compose.runOnIdle { slider.config[SemanticsActions.SetProgress].action!!(to) }
            compose.waitForIdle()
            assertNotEquals("slider $i", before, pen)
            compose.waitUntil(5000) { asked.last().first == pen }
        }
        compose.onNodeWithText("Full Azimuth").performScrollTo().performClick()
        compose.waitForIdle()
        compose.waitUntil(5000) { asked.last().first.angleMode == QalamAngleMode.AZIMUTH_FOLLOW }
        compose.onNodeWithTag("test pad").performTouchInput { swipe(center, centerRight - percentOffset(.1f, 0f)) }
        compose.waitForIdle()
        compose.waitUntil(5000) { asked.last().second.size == 1 }
        assertTrue(asked.last().second.single().samples.size > 2)
        // over the head nothing is written
        compose.onNodeWithTag("test pad").performTouchInput { swipe(percentOffset(.05f, .3f), percentOffset(.2f, .7f)) }
        compose.waitForIdle()
        compose.waitUntil(5000) { true }
        assertEquals(1, asked.last().second.size)
        val room = heads.single()
        assertTrue(asked.last().second.single().samples.all { it.x > room })
        assertEquals("the head's room, always the same", 1, heads.size)
        assertTrue("$heads", heads.single() > 20f)
    }

    @Test fun theBoardLeavesTheBarsAroundItAlone() {
        val mesh = BuilderMesh(listOf(Vertex(0f, 0f), Vertex(9f, 0f), Vertex(9f, 9f)),
            listOf(intArrayOf(0, 1)), listOf(listOf(intArrayOf(0, 1, 2))))
        val board = BuilderBoard(compose.activity, 10, 10)
        board.measure(View.MeasureSpec.makeMeasureSpec(60, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(60, View.MeasureSpec.EXACTLY))
        board.layout(0, 0, 60, 60)
        board.display(Design(mesh, listOf(ShapeLayer(0))), BuilderTool.ERASE, true)
        val seen = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        Canvas(seen).apply { translate(20f, 20f); board.draw(this) }
        assertEquals(0, seen.getPixel(50, 10))
        assertEquals(0, seen.getPixel(90, 50))
        assertEquals(0xfffffdf8.toInt(), seen.getPixel(30, 60))
    }
}
