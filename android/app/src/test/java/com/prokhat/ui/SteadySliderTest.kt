package com.prokhat.ui

import android.app.Application
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.procraft.ui.ActivityKnown
import io.github.artcraftandroid.procraft.ui.ProCraftTheme
import io.github.artcraftandroid.procraft.ui.LocalSliderHold
import io.github.artcraftandroid.procraft.ui.SliderHold
import io.github.artcraftandroid.procraft.ui.slideInList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A slider among settings that scroll moves alone, under a pen that isn't quite level and a hand resting by it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w740dp-h1100dp-xhdpi")
class SteadySliderTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ActivityKnown()).around(compose)

    private val sliders = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)
    private var shown by mutableStateOf<@Composable () -> Unit>({})

    private fun show(content: @Composable () -> Unit) {
        shown = content
        compose.waitForIdle()
    }

    private fun nodes() = compose.onAllNodes(sliders).fetchSemanticsNodes()
    private fun value(i: Int) = nodes()[i].config[SemanticsProperties.ProgressBarRangeInfo].current
    private fun places() = nodes().map { it.positionInRoot }

    /** Drags each slider by its knob, up or down first and then along: it moves, and none of them from its place. */
    private fun eachMovesAlone(name: String) {
        val count = nodes().size
        assertTrue(name, count > 1)
        for (i in 0 until count) {
            runCatching { compose.onAllNodes(sliders)[i].performScrollTo() }
            compose.waitForIdle()
            val node = nodes()[i]
            val info = node.config[SemanticsProperties.ProgressBarRangeInfo]
            val at = (info.current - info.range.start) / (info.range.endInclusive - info.range.start)
            // (as much of it as the settings show)
            val seen = node.boundsInRoot
            val start = Offset(seen.left + 4f + (seen.width - 8f) * at, seen.center.y)
            val way = if (at > .5f) -1 else 1
            val before = places()
            val root = compose.onRoot()
            root.performTouchInput { down(start) }
            for ((x, y) in listOf(4f to 14f, 8f to 28f, 14f to 40f, 60f to 44f, 120f to 30f, 180f to 40f)) {
                root.performTouchInput { moveTo(start + Offset(x * way, y)) }
                compose.waitForIdle()
                assertEquals("$name, slider $i", before, places())
            }
            assertNotEquals("$name, slider $i", info.current, value(i))
            root.performTouchInput { up() }
            compose.waitForIdle()
            assertEquals("$name, slider $i", before, places())
        }
    }

    @Test fun thePensSettings() {
        compose.setContent { shown() }
        val brushes = History(StudioBrushes.at(defaultCalligraphyBrushSets(), factoryDefaultArabicBrushes().first { it.nameEn == "Book Naskh" }.id))
        var held: Any? = null
        // (in the second there is too little room for the panes: they go sideways too)
        for (beside in listOf(0.dp, 60.dp)) {
            show {
                Box(Modifier.padding(start = beside)) {
                    ArabicCalligraphyBrushStudioScreen(brushes.now.sets, brushes.now.pen,
                        { brushes.change(brushes.now.copy(sets = it), held) },
                        { set, shown -> brushes.amend(brushes.now.copy(set = set, pen = shown)) },
                        {}, {}, onHold = { held = it; if (it == null) brushes.settle() }, activeSetId = brushes.now.set)
                }
            }
            eachMovesAlone("$beside")
        }
    }

    @Test fun theGridsSettings() {
        compose.setContent { shown() }
        for (type in GridOverlayType.entries) {
            val layer = defaultLayerFor(type)
            val grids = History(listOf(layer))
            var held: Any? = null
            show {
                key(type) {
                    Box(Modifier.padding(86.dp)) {
                        GridOverlayStackPanel(grids.now, layer.id, emptyList(), { grids.change(it, held) }, {}, { _, _ -> }, {}, {}, {},
                            grids.canUndo, grids.canRedo, {}, {}, { held = it; if (it == null) grids.settle() }, Size(2000f, 3000f))
                    }
                }
            }
            eachMovesAlone("$type")
        }
    }

    @Test fun theHarakatsAndThePencilsSettings() {
        compose.setContent { shown() }
        var ghost by mutableStateOf(PlacedHarakatGhost(mark = harakatCatalog(compose.activity.assets).first(), scalePx = 200f))
        show {
            Box(Modifier.padding(86.dp)) {
                HarakatGuidePanel(42f, listOf(ghost), {}, {}, {}, {}, {}, {}, Modifier, ghost, onDuplicateGhost = {}, onDeleteGhost = {},
                    onChangeGhost = { ghost = it }, guideMostPx = 1000f, guideTaps = 0)
            }
        }
        eachMovesAlone("harakat")
        var prefs by mutableStateOf(MPencilPrefs())
        show { Box(Modifier.height(500.dp)) { MPencilPreferencesScreen(prefs, { prefs = it }) } }
        eachMovesAlone("pencil")
    }

    /** Whatever a value says, its slider and those after it stay where they are. */
    @Test fun noValueMovesASlider() {
        val pen = factoryDefaultArabicBrushes().first { it.nameEn == "Book Naskh" }
        var large by mutableFloatStateOf(1f)
        val sets = mutableStateOf(StudioBrushes.at(defaultCalligraphyBrushSets(), pen.id))
        compose.setContent {
            // (the theme sets its own size of text: inside it)
            ProCraftTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, large)) {
                    // (its narrowest settings)
                    Box(Modifier.padding(start = 60.dp)) {
                        ArabicCalligraphyBrushStudioScreen(sets.value.sets, sets.value.pen, { sets.value = sets.value.copy(sets = it) },
                            { set, shown -> sets.value = sets.value.copy(set = set, pen = shown) }, {}, {}, activeSetId = sets.value.set)
                    }
                }
            }
        }
        for (size in listOf(1f, 1.15f, 1.3f)) {
            compose.runOnIdle { large = size }
            compose.waitForIdle()
            for (i in nodes().indices) {
                val range = nodes()[i].config[SemanticsProperties.ProgressBarRangeInfo].range
                var before: List<Offset>? = null
                for (step in 0..50) {
                    val to = range.start + (range.endInclusive - range.start) * step / 50f
                    compose.onAllNodes(sliders)[i].performSemanticsAction(SemanticsActions.SetProgress) { it(to) }
                    compose.waitForIdle()
                    // (the first change may turn the set's own buttons on)
                    if (step > 0) assertEquals("text $size, slider $i at $to", before ?: places().also { before = it }, places())
                }
            }
        }
    }

    private var at by mutableFloatStateOf(.5f)
    private var done = 0
    private var other by mutableFloatStateOf(.5f)
    private var otherDone = 0
    private lateinit var scroll: ScrollState

    /** Two sliders, the first's middle at (300, 48) and the second's at (300, 144), in a list 600 wide and tall. */
    private fun list(way: LayoutDirection = LayoutDirection.Ltr) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides way) {
                val hold = remember { SliderHold() }
                scroll = rememberScrollState()
                CompositionLocalProvider(LocalSliderHold provides hold) {
                    Column(Modifier.size(300.dp).testTag("list").verticalScroll(scroll, overscrollEffect = null, enabled = !hold.held)) {
                        SteadySlider(at, { at = it }, 0f..1f, Modifier.testTag("slider").height(48.dp), { done++ })
                        SteadySlider(other, { other = it }, 0f..1f, Modifier.testTag("other").height(48.dp), { otherDone++ })
                        Spacer(Modifier.height(900.dp))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun touch(then: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("list").performTouchInput(then)
        compose.waitForIdle()
    }

    @Test fun aHandBesideThePenDoesNotScroll() {
        list()
        // the hand first, then the pen on the knob
        touch {
            down(1, Offset(300f, 400f))
            down(2, Offset(300f, 48f))
        }
        for (i in 1..8) touch {
            updatePointerTo(1, Offset(300f, 400f - i * 12f))
            updatePointerTo(2, Offset(300f + i * 10f, 48f))
            move()
        }
        assertEquals(0, scroll.value)
        assertTrue("$at", at > .6f)
        assertEquals(0, done)
        touch { up(2); up(1) }
        assertEquals(1, done)
    }

    @Test fun offTheKnobTheListScrollsAndATapSets() {
        list()
        // up from the track, past the knob
        touch { swipe(Offset(500f, 60f), Offset(496f, -200f), 200) }
        assertEquals(.5f, at, 0f)
        assertTrue(scroll.value > 0)
        assertEquals(0, done)
        compose.onNodeWithTag("slider").performScrollTo()
        compose.waitForIdle()
        touch { click(Offset(540f, 48f)) }
        assertEquals(.9f, at, .02f)
        assertEquals(1, done)
        // the knob touched and let go stays
        val was = at
        touch { click(Offset(528f, 48f)) }
        assertEquals(was, at, 0f)
        assertEquals(1, done)
        // along the track, off the knob
        touch { swipe(Offset(120f, 48f), Offset(240f, 60f), 200) }
        assertEquals(.4f, at, .02f)
        assertEquals(2, done)
    }

    @Test fun aTouchTakenBackSetsNothing() {
        list()
        // a palm on the track, which the system takes back as the pen lands
        touch { down(Offset(500f, 48f)) }
        touch { cancel() }
        assertEquals(.5f, at, 0f)
        assertEquals(0, done)
    }

    @Test fun aHandOnAnotherSliderSetsNothing() {
        list()
        touch {
            down(1, Offset(300f, 48f))
            down(2, Offset(500f, 144f))
        }
        // the hand slides across the other's track and lifts first, the pen still dragging
        for (i in 1..6) touch {
            updatePointerTo(1, Offset(300f + i * 10f, 48f))
            updatePointerTo(2, Offset(500f, 144f + i * 6f))
            move()
        }
        touch { up(2) }
        // and one on its knob
        touch { down(3, Offset(300f, 144f)) }
        for (i in 1..6) touch {
            updatePointerTo(1, Offset(360f + i * 10f, 48f))
            updatePointerTo(3, Offset(300f + i * 10f, 144f))
            move()
        }
        touch { up(3) }
        assertEquals(.5f, other, 0f)
        assertEquals(0, otherDone)
        assertEquals(0, done)
        touch { up(1) }
        assertEquals(.7f, at, .02f)
        assertEquals(1, done)
        assertEquals(0, scroll.value)
    }

    @Test fun aLongSwipeOverATrackIsNoTap() {
        list()
        // a hand rests on the list, which listens to it alone
        touch { down(1, Offset(300f, 400f)) }
        touch { down(2, Offset(500f, 144f)) }
        for (i in 1..6) touch { moveTo(2, Offset(500f, 144f - i * 20f)) }
        touch { up(2); up(1) }
        assertEquals(.5f, at, 0f)
        assertEquals(.5f, other, 0f)
        assertEquals(0, done + otherDone)
    }

    @Test fun theKnobIsHeldWhileTheListStillGlides() {
        list()
        compose.runOnIdle { runBlocking { scroll.scrollTo(700) } }
        compose.mainClock.autoAdvance = false
        val list = compose.onNodeWithTag("list")
        list.performTouchInput { swipe(Offset(300f, 100f), Offset(300f, 560f), 120) }
        // until its first slider is in sight, gliding
        var frames = 0
        while (scroll.value > 40 && frames++ < 400) compose.mainClock.advanceTimeByFrame()
        assertTrue("${scroll.value}", scroll.value in 1..40 && scroll.isScrollInProgress)
        val y = 48f - scroll.value
        list.performTouchInput { down(Offset(300f, y)) }
        compose.mainClock.advanceTimeBy(100)
        val stopped = scroll.value
        for (i in 1..8) {
            list.performTouchInput { moveTo(Offset(300f + i * 15f, y + i * 6f)) }
            compose.mainClock.advanceTimeBy(32)
        }
        assertEquals(stopped, scroll.value)
        assertEquals(.7f, at, .02f)
        list.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(stopped, scroll.value)
        assertEquals(1, done)
        // and the list goes on scrolling after it
        compose.mainClock.autoAdvance = true
        touch { swipe(Offset(300f, 500f), Offset(300f, 200f), 200) }
        assertTrue("${scroll.value}", scroll.value > stopped + 100)
    }

    /** A hand and a pen in the one stream of touches, as [touch] can't say. */
    private fun send(action: Int, vararg at: Triple<Int, Int, Offset>) {
        compose.runOnUiThread {
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(now, now, action, at.size,
                Array(at.size) { i -> MotionEvent.PointerProperties().apply { id = at[i].first; toolType = at[i].second } },
                Array(at.size) { i -> MotionEvent.PointerCoords().apply { x = at[i].third.x; y = at[i].third.y; pressure = 1f; size = 1f } },
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN or InputDevice.SOURCE_STYLUS, 0)
            compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0).dispatchTouchEvent(event)
            event.recycle()
        }
        compose.waitForIdle()
    }

    @Test fun aPenTakesTheSliderAHandRestsOn() {
        list()
        val finger = MotionEvent.TOOL_TYPE_FINGER
        val pen = MotionEvent.TOOL_TYPE_STYLUS
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        // resting on the track, on the knob, and having gone past being a tap
        for ((i, rest) in listOf(Offset(500f, 48f), Offset(310f, 48f), Offset(500f, 90f)).withIndex()) {
            compose.runOnIdle { at = .5f }
            compose.waitForIdle()
            send(MotionEvent.ACTION_DOWN, Triple(0, finger, Offset(rest.x, 48f)))
            send(MotionEvent.ACTION_MOVE, Triple(0, finger, rest))
            send(MotionEvent.ACTION_POINTER_DOWN or second, Triple(0, finger, rest), Triple(1, pen, Offset(300f, 48f)))
            for (k in 1..6) send(MotionEvent.ACTION_MOVE, Triple(0, finger, rest + Offset(0f, k * 4f)), Triple(1, pen, Offset(300f + k * 20f, 48f + k * 5f)))
            assertEquals("$rest", .7f, at, .02f)
            assertEquals(0, scroll.value)
            send(MotionEvent.ACTION_POINTER_UP or second, Triple(0, finger, rest + Offset(0f, 24f)), Triple(1, pen, Offset(420f, 78f)))
            assertEquals("$rest", .7f, at, .02f)
            assertEquals(2 * i + 1, done)
            // and again, the hand still there
            val hand = Triple(0, finger, rest + Offset(0f, 24f))
            send(MotionEvent.ACTION_POINTER_DOWN or second, hand, Triple(1, pen, Offset(420f, 48f)))
            for (k in 1..6) send(MotionEvent.ACTION_MOVE, hand, Triple(1, pen, Offset(420f - k * 10f, 48f + k * 5f)))
            send(MotionEvent.ACTION_POINTER_UP or second, hand, Triple(1, pen, Offset(360f, 78f)))
            send(MotionEvent.ACTION_UP, hand)
            assertEquals("$rest", .6f, at, .02f)
            assertEquals(2 * i + 2, done)
            assertEquals(0, scroll.value)
        }
    }

    /** All the app's sliders and lists go by one hold, without being told of it. */
    @Test fun theyShareOneHold() {
        val seen = mutableListOf<SliderHold>()
        compose.setContent {
            seen += LocalSliderHold.current
            androidx.compose.ui.window.Popup { seen += LocalSliderHold.current }
        }
        compose.waitForIdle()
        assertEquals(1, seen.distinct().size)
        assertFalse(seen.first().held)
    }

    @Test fun aPenTakesTheHoldFromAFinger() {
        val hold = SliderHold()
        val gone = mutableListOf<String>()
        val finger = { gone += "finger" }
        val pen = { gone += "pen" }
        val second = { gone += "second" }
        assertTrue(hold.take(false, finger))
        assertFalse(hold.take(false, second))
        assertTrue(hold.take(true, pen))
        assertEquals(listOf("finger"), gone)
        // the finger's own end lets nothing go
        hold.free(finger)
        assertTrue(hold.held)
        assertFalse(hold.take(false, second))
        assertFalse(hold.take(true, second))
        hold.free(pen)
        assertFalse(hold.held)
        assertEquals(listOf("finger"), gone)
    }

    /** The general app's sliders, taller than their bars, in a list that isn't switched off meanwhile. */
    @Test fun aSliderInAPanelMovesAlone() {
        var x by mutableFloatStateOf(300f)
        var ended = 0
        compose.setContent {
            val hold = remember { SliderHold() }
            scroll = rememberScrollState()
            Column(Modifier.size(300.dp).testTag("list").verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(64.dp).testTag("row").pointerInput(hold) {
                    slideInList(hold, { Offset(x, size.height - 35f) }, { x = it }, { ended++ })
                })
                Spacer(Modifier.height(900.dp))
            }
        }
        compose.waitForIdle()
        val was = compose.onNodeWithTag("row").fetchSemanticsNode().positionInRoot
        touch { down(Offset(300f, 100f)) }
        for ((dx, dy) in listOf(4f to 14f, 8f to 30f, 14f to 44f, 100f to 30f)) {
            touch { moveTo(Offset(300f + dx, 100f + dy)) }
            assertEquals(was, compose.onNodeWithTag("row").fetchSemanticsNode().positionInRoot)
        }
        assertEquals(400f, x, .5f)
        touch { up() }
        assertEquals(1, ended)
        // off the knob, across: the list's
        touch { swipe(Offset(100f, 100f), Offset(104f, -200f), 200) }
        assertEquals(400f, x, .5f)
        assertTrue(scroll.value > 0)
    }

    @Test fun itFollowsThePenInAnArabicLayout() {
        list(LayoutDirection.Rtl)
        touch { swipe(Offset(300f, 48f), Offset(120f, 48f), 200) }
        assertEquals(.8f, at, .02f)
        touch { click(Offset(540f, 48f)) }
        assertEquals(.1f, at, .02f)
    }

    /** Where the knob is drawn: the touch looks for it there. */
    @Test fun theKnobIsWhereItIsLookedFor() {
        list()
        for (share in listOf(0f, .25f, .5f, 1f)) {
            compose.runOnIdle { at = share }
            compose.waitForIdle()
            val pixels = compose.onNodeWithTag("list").captureToImage().toPixelMap()
            // (the knob is taller than its track)
            val ink = (0 until 600).filter { pixels[it, 14].alpha > .5f && pixels[it, 14] != pixels[300, 400] }
            // 4 dp wide, all of it within the slider at either end
            assertEquals("$share", 4f + 592f * share, (ink.first() + ink.last() + 1) / 2f, 1f)
        }
    }
}
