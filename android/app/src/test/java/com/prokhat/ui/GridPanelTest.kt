package com.prokhat.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
                onHold = { held = it; if (it == null) grids.settle() }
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
