package com.prokhat.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w740dp-h1100dp-xhdpi")
class GridPanelTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ActivityKnown()).around(compose)

    private val logo = defaultLayerFor(GridOverlayType.LOGO_CONSTRUCTION)
    private val lawha = defaultLayerFor(GridOverlayType.CALLIGRAPHY_LAWHA)
    private val grids = History(listOf(logo, lawha))
    private var selected by mutableStateOf<String?>(logo.id)
    private var presets by mutableStateOf(emptyList<StackPresetEntry>())
    private var held: Any? = null

    private fun show() {
        compose.setContent {
            GridOverlayStackPanel(
                layers = grids.now, selectedLayerId = selected, customPresets = presets,
                onLayersChange = { grids.change(it, held) }, onSelectLayer = { selected = it },
                onSavePreset = { name, stack -> presets = presets.filterNot { it.name == name } + StackPresetEntry(name, stack) },
                onDeletePreset = { presets = presets - it }, onExportStackSvg = {}, onBuildShapes = {},
                canUndo = grids.canUndo, canRedo = grids.canRedo, onUndo = { grids.undo() }, onRedo = { grids.redo() },
                onHold = { held = it; if (it == null) grids.settle() },
                page = Size(2000f, 3000f)
            )
        }
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    @Test fun unlockingAGridSelectsIt() {
        show()
        compose.onAllNodesWithText("Unlock")[1].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(lawha.id, selected)
        assertFalse(grids.now[1].locked)
        compose.onNodeWithText("Drag/Pinch", substring = true).assertExists()
        // the one unlocked but not selected doesn't move
        compose.onNodeWithText("Unlock").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(logo.id, selected)
        compose.onAllNodesWithText("Drag/Pinch", substring = true).assertCountEquals(1)
        compose.onNodeWithText("tap to move", substring = true).assertExists()
    }

    private fun drag(slider: String, to: Float) {
        // (a slider's name is just before it)
        val name = compose.onNodeWithText(slider).performScrollTo().fetchSemanticsNode().boundsInRoot
        val sliders = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        val at = sliders.fetchSemanticsNodes().withIndex().filter { it.value.boundsInRoot.top >= name.top - 1 }.minBy { it.value.boundsInRoot.top }.index
        sliders[at].performSemanticsAction(SemanticsActions.SetProgress) { it(to) }
        compose.waitForIdle()
    }

    @Test fun aGridGoesPastThePageAndBackInsideAMargin() {
        selected = lawha.id
        show()
        drag("Bleed past the page · النزف", 300f)
        val page = Size(2000f, 3000f)
        assertEquals(300f, grids.now[1].edges(page).bleed, 1f)
        assertTrue(grids.now.bleedsPast(page))
        compose.onNodeWithText("300 px").assertExists()
        drag("Margin · الهامش", 200f)
        assertEquals(200f, grids.now[1].edges(page).margin, 1f)
        assertEquals(GridEdges.all(200f).toString(), grids.now[1].edges(page).let { GridEdges(it.left.roundToInt().toFloat(), it.top.roundToInt().toFloat(), it.right.roundToInt().toFloat(), it.bottom.roundToInt().toFloat()) }.toString())
        assertFalse(grids.now.bleedsPast(page))
        // one side on its own
        compose.onNodeWithText("Each side on its own", substring = true).performScrollTo()
        val switch = compose.onNodeWithText("Each side on its own", substring = true).fetchSemanticsNode().boundsInRoot.center.y
        val all = compose.onAllNodes(isToggleable())
        val i = all.fetchSemanticsNodes().withIndex().minBy { abs(it.value.boundsInRoot.center.y - switch) }.index
        all[i].performClick()
        compose.waitForIdle()
        drag("Left · يسار", -400f)
        val edges = grids.now[1].edges(page)
        assertEquals(listOf(-400, 200, 200, 200), listOf(edges.left, edges.top, edges.right, edges.bottom).map { it.roundToInt() })
        compose.onNodeWithText("Bleed 400 px").assertExists()
    }

    @Test fun aGridMovedOnTheCanvasKeepsItsPlaceUnderTheSliders() {
        selected = lawha.id
        show()
        compose.onNodeWithText("Margin · الهامش").assertExists()
        val page = Size(2000f, 3000f)
        compose.runOnIdle { grids.change(grids.now.map { if (it.id == lawha.id) it.withEdges(GridEdges(100f, 200f, 1100f, 1600f), page) else it }, null) }
        compose.waitForIdle()
        compose.onNodeWithText("Margin · الهامش").assertDoesNotExist()
        drag("Left · يسار", 300f)
        val edges = grids.now[1].edges(page)
        assertEquals(listOf(300, 200, 1100, 1600), listOf(edges.left, edges.top, edges.right, edges.bottom).map { it.roundToInt() })
    }

    @Test fun theEngineGetsTheSameFrame() {
        val page = Size(2000f, 3000f)
        val grid = defaultLayerFor(GridOverlayType.MODULAR).withEdges(GridEdges(-100f, 50f, 300f, -40f), page)
        val json = serializeStackToRustJson(listOf(grid), page.width, page.height)
        for ((name, px) in listOf("width_px" to 1800f, "height_px" to 2990f, "center_x" to 800f, "center_y" to 1545f)) {
            val sent = Regex("\"$name\":\\s*([-0-9.]+)").find(json)!!.groupValues[1].toFloat()
            assertEquals(name, px, sent, 1f)
        }
    }

    @Test fun aGridTakenOffComesBack() {
        show()
        compose.onNodeWithText("Undo · تراجع").assertIsNotEnabled()
        compose.onAllNodesWithText("×").onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(lawha), grids.now)
        tap("Undo · تراجع")
        assertEquals(listOf(logo, lawha), grids.now)
        tap("Redo · إعادة")
        assertEquals(listOf(lawha), grids.now)
    }

    @Test fun aSlidersDragIsOneStep() {
        show()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).onFirst()
            .performScrollTo().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertNotEquals(logo.logoDivisions, grids.now[0].logoDivisions)
        tap("Undo · تراجع")
        assertEquals(listOf(logo, lawha), grids.now)
        assertFalse(grids.canUndo)
    }

    private fun save(name: String) {
        compose.onNodeWithText("Save to My grids  ·  حفظ في شبكاتي").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput(name)
        tap("Save · حفظ")
    }

    @Test fun aNameAlreadySavedIsAskedAbout() {
        show()
        save("Mashq")
        assertEquals(listOf(StackPresetEntry("Mashq", listOf(logo, lawha))), presets)
        compose.runOnIdle { grids.change(listOf(lawha)) }
        save("Mashq")
        assertEquals(listOf(logo, lawha), presets.single().layers)
        tap("Replace · استبدال")
        assertEquals(listOf(lawha), presets.single().layers)
        compose.onNodeWithText("Replace · استبدال").assertDoesNotExist()
    }

    @Test fun aSavedGridCanBeDeleted() {
        presets = listOf(StackPresetEntry("Mine", listOf(logo)), StackPresetEntry("Kept", listOf(lawha)))
        show()
        tap("Grid presets  ·  مكتبة الشبكات")
        tap("My grids · شبكاتي  2")
        compose.onNodeWithContentDescription("Delete Mine").performClick()
        compose.waitForIdle()
        assertEquals(2, presets.size)
        tap("Delete · حذف")
        assertEquals(listOf("Kept"), presets.map { it.name })
    }
}
