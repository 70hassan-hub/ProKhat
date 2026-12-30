package com.prokhat.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.procraft.ui.ActivityKnown
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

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

    private var at by mutableFloatStateOf(.5f)
    private var done = 0

    private fun list(way: LayoutDirection = LayoutDirection.Ltr) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides way) {
                val held = remember { mutableStateOf(false) }
                CompositionLocalProvider(LocalSliderHeld provides held) {
                    Column(Modifier.size(300.dp).testTag("list").steadyScroll(held)) {
                        SteadySlider(at, { at = it }, 0f..1f, Modifier.testTag("slider"), { done++ })
                        Spacer(Modifier.height(900.dp))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun aHandBesideThePenDoesNotScroll() {
        list()
        val slider = places().single()
        val list = compose.onNodeWithTag("list")
        list.performTouchInput {
            // the hand first, then the pen on the knob
            down(1, Offset(centerX, 400f))
            down(2, Offset(centerX, 48f))
        }
        for (i in 1..8) list.performTouchInput {
            updatePointerTo(1, Offset(centerX, 400f - i * 12f))
            updatePointerTo(2, Offset(centerX + i * 10f, 48f))
            move()
        }
        compose.waitForIdle()
        assertEquals(slider, places().single())
        assertTrue("$at", at > .6f)
        assertEquals(0, done)
        list.performTouchInput { up(2); up(1) }
        compose.waitForIdle()
        assertEquals(1, done)
    }

    @Test fun offTheKnobTheListScrollsAndATapSets() {
        list()
        val list = compose.onNodeWithTag("list")
        val was = places().single()
        // up from the track, past the knob
        list.performTouchInput { swipe(Offset(500f, 60f), Offset(496f, -200f), 200) }
        compose.waitForIdle()
        assertEquals(.5f, at, 0f)
        assertNotEquals(was, places().single())
        assertEquals(0, done)
        compose.onNodeWithTag("slider").performScrollTo()
        compose.onNodeWithTag("slider").performTouchInput { click(percentOffset(.9f, .5f)) }
        compose.waitForIdle()
        assertEquals(.9f, at, .02f)
        assertEquals(1, done)
        // the knob touched and let go stays
        compose.onNodeWithTag("slider").performTouchInput { click(percentOffset(.88f, .5f)) }
        compose.waitForIdle()
        assertEquals(.9f, at, .02f)
        // along the track, off the knob
        compose.onNodeWithTag("slider").performTouchInput { swipe(percentOffset(.2f, .5f), percentOffset(.4f, .6f), 200) }
        compose.waitForIdle()
        assertEquals(.4f, at, .02f)
    }

    @Test fun itFollowsThePenInAnArabicLayout() {
        list(LayoutDirection.Rtl)
        compose.onNodeWithTag("slider").performTouchInput { swipe(center, percentOffset(.2f, .5f), 200) }
        compose.waitForIdle()
        assertEquals(.8f, at, .02f)
        compose.onNodeWithTag("slider").performTouchInput { click(percentOffset(.9f, .5f)) }
        compose.waitForIdle()
        assertTrue("$at", abs(at - .1f) < .02f)
    }

    /** Where the knob is drawn: the touch looks for it there. */
    @Test fun theKnobIsWhereItIsLookedFor() {
        list()
        for (share in listOf(0f, .25f, .5f, 1f)) {
            compose.runOnIdle { at = share }
            compose.waitForIdle()
            val drawn = compose.onNodeWithTag("list").captureToImage()
            val pixels = drawn.toPixelMap()
            // (the knob is taller than its track)
            val row = 48 - 34
            val ink = (0 until 600).filter { pixels[it, row].alpha > .5f && pixels[it, row] != pixels[300, 400] }
            // 4 dp wide, all of it within the slider at either end
            assertEquals("$share", 4f + 592f * share, (ink.first() + ink.last() + 1) / 2f, 1f)
        }
    }
}
