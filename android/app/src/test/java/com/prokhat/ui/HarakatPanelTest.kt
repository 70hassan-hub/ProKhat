package com.prokhat.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.artcraftandroid.procraft.ui.ActivityKnown
import javax.xml.parsers.DocumentBuilderFactory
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
class HarakatPanelTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ActivityKnown()).around(compose)

    private val marks by lazy { harakatCatalog(compose.activity.assets) }
    private var placed by mutableStateOf(emptyList<PlacedHarakatGhost>())
    private var saved: Haraka? = null

    private fun show() {
        compose.setContent {
            HarakatGuidePanel(42f, placed, { placed = placed + it }, { placed = emptyList() }, {}, { saved = it })
        }
    }

    @Test fun everyMarkIsWholeAndHasItsOwnName() {
        assertEquals(321, marks.size)
        assertEquals(321, marks.map { it.id }.toSet().size)
        assertEquals(HarakaShape.entries.toSet(), marks.map { it.shape }.toSet())
        assertEquals(HarakaScript.entries.toSet(), marks.map { it.script }.toSet())
        for (mark in marks) {
            // points along the edge, as (fraction, x, y): a path's own bounds take in its curves' handles
            val edge = mark.outline.asAndroidPath().approximate(.001f).toList().chunked(3)
            val x = edge.map { it[1] }
            val y = edge.map { it[2] }
            assertEquals(mark.id, 1f, maxOf(x.max() - x.min(), y.max() - y.min()), .01f)
            assertEquals(mark.id, 0f, x.max() + x.min(), .01f)
            assertEquals(mark.id, 0f, y.max() + y.min(), .01f)
        }
        for (mark in marks) {
            val svg = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(mark.svg().byteInputStream())
            assertEquals(mark.nameEn, svg.getElementsByTagName("title").item(0).textContent)
        }
    }

    @Test fun shapeAndScriptNarrowTheMarks() {
        show()
        compose.onNodeWithText("• Damma", substring = true).performScrollTo().performClick()
        val dammas = marks.filter { it.shape == HarakaShape.DAMMA }
        for (mark in dammas) compose.onNodeWithContentDescription(mark.nameEn).assertExists()
        compose.onNodeWithContentDescription(marks.first().nameEn).assertDoesNotExist()
        // the notes and buttons are for a mark that is showing
        compose.onNodeWithContentDescription(dammas.first().nameEn).assertIsSelected()

        compose.onNodeWithText("Naskh", substring = true).performScrollTo().performClick()
        val naskh = dammas.single { it.script == HarakaScript.NASKH }
        compose.onAllNodes(hasAnyAncestor(hasTestTag("harakat marks")) and hasClickAction()).assertCountEquals(1)
        compose.onNodeWithContentDescription(naskh.nameEn).performClick()
        compose.onNodeWithText("+ Trace Guide").performScrollTo().performClick()
        assertEquals(naskh.id, placed.single().mark.id)
        compose.onNodeWithText("Export", substring = true).performScrollTo().performClick()
        assertEquals(naskh.id, saved?.id)

        // no naskh ornaments, so that choice is off
        compose.onNodeWithText("Ornaments", substring = true).assertIsNotEnabled()
    }

    @Test fun anotherShapeStartsFromItsTop() {
        show()
        val grid = compose.onNodeWithTag("harakat marks")
        grid.performScrollToKey(marks.last { it.shape == HarakaShape.MADDA }.id)
        compose.onNodeWithText("Ornaments", substring = true).performScrollTo().performClick()
        compose.onNodeWithContentDescription(marks.first { it.shape == HarakaShape.ORNAMENTS }.nameEn).assertIsDisplayed()
    }
}
