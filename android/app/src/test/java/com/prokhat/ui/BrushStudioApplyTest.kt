package com.prokhat.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.prokhat.store.ProKhatPrefsStore
import io.github.artcraftandroid.procraft.ui.ActivityKnown
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Apply uses the pen the studio last told its host of, so that must be the one on show. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w1400dp-h900dp")
class BrushStudioApplyTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ActivityKnown()).around(compose)

    private val stock = factoryDefaultArabicBrushes()
    private fun mine(id: String) = stock.first().copy(
        id = id, nameEn = "Pen $id", nameAr = "Pen $id", isFactoryDefault = false, factoryId = null
    )
    private var sets by mutableStateOf(listOf(
        CalligraphyBrushSetUi(FACTORY_ARABIC_SET_ID, "Stock", "Stock set", true, stock),
        CalligraphyBrushSetUi("mine", "Mine", "My set", false, listOf(mine("a"), mine("b")))
    ))
    private var applied by mutableStateOf(stock[1])

    private fun show() {
        compose.setContent {
            ArabicCalligraphyBrushStudioScreen(sets, applied.id, { sets = it }, { _, id ->
                applied = sets.flatMap { it.brushes }.first { it.id == id }
            })
        }
        compose.waitForIdle()
    }

    @Test fun changingSetMovesThePenApplyUses() {
        show()
        assertEquals(stock[1].id, applied.id)
        compose.onNodeWithText("My set").performClick()
        compose.waitForIdle()
        assertEquals("a", applied.id)
    }

    @Test fun deletingThePenOnShowLeavesAnotherToApply() {
        applied = sets[1].brushes[0]
        show()
        compose.onAllNodesWithText("Delete").onFirst().performClick()
        compose.waitForIdle()
        assertEquals(listOf("b"), sets[1].brushes.map { it.id })
        assertEquals("b", applied.id)
    }

    @Test fun resettingAnotherCardLeavesThePenOnShowToApply() {
        val edited = stock.first().copy(angleDeg = 50f)
        sets = listOf(sets[0].copy(brushes = listOf(edited) + stock.drop(1)))
        show()
        compose.onNodeWithText("Reset").performClick()
        compose.waitForIdle()
        assertEquals(stock.first(), sets[0].brushes.first())
        assertEquals(stock[1].id, applied.id)
    }

    @Test fun savedGridsReplaceTheFileWhole() {
        val store = ProKhatPrefsStore(RuntimeEnvironment.getApplication())
        val layers = listOf(defaultLayerFor(GridOverlayType.HARAKAT_GUIDE))
        store.saveCustomGridPresets(listOf(StackPresetEntry("One", layers)))
        store.saveCustomGridPresets(listOf(StackPresetEntry("One", layers), StackPresetEntry("Two", layers)))
        assertEquals(listOf("One", "Two"), store.loadCustomGridPresets().map { it.name })
        val dir = java.io.File(RuntimeEnvironment.getApplication().filesDir, "prokhat")
        assertTrue(dir.list().orEmpty().none { it.endsWith(".tmp") })
    }
}
