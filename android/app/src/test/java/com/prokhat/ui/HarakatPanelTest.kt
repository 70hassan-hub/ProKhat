package com.prokhat.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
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
    private var selected by mutableStateOf<PlacedHarakatGhost?>(null)
    private var taps by mutableStateOf(0)
    private var saved: Haraka? = null
    private var added: Haraka? = null
    private var edited: Haraka? = null

    private fun show(modifier: Modifier = Modifier) {
        compose.setContent {
            HarakatGuidePanel(42f, placed, { placed = placed + it }, { placed = emptyList() }, {}, { saved = it },
                { added = it }, { edited = it }, modifier, selected,
                onDuplicateGhost = { placed = placed + it.another(1000f, 1000f) },
                onDeleteGhost = { placed = placed - it }, guideTaps = taps)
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
        compose.onNodeWithText("Add to canvas", substring = true).performClick()
        assertEquals(naskh.id, added?.id)
        compose.onNodeWithText("Edit as shape", substring = true).performClick()
        assertEquals(naskh.id, edited?.id)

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

    @Test fun addingToTheCanvasNeedsNoScrolling() {
        // what a tablet on its side leaves the panel
        show(Modifier.height(600.dp))
        compose.onNodeWithText("+ Trace Guide").assertIsNotDisplayed()
        compose.onNodeWithText("Edit as shape", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Add to canvas", substring = true).assertIsDisplayed().performClick()
        assertEquals(marks.first().id, added?.id)
    }

    @Test fun aSelectedGuideShowsItsMarkAndGoesOrIsCopiedAlone() {
        val first = PlacedHarakatGhost(mark = marks.first())
        val other = PlacedHarakatGhost(mark = marks.first { it.shape == HarakaShape.STOPS })
        placed = listOf(first, other)
        show()
        compose.onNodeWithText("Delete", substring = true).assertDoesNotExist()
        compose.onNodeWithText("• Damma", substring = true).performScrollTo().performClick()
        selected = other
        compose.waitForIdle()
        // though another shape was being shown
        compose.onNodeWithText("Add to canvas", substring = true).performClick()
        assertEquals(other.mark.id, added?.id)
        compose.onNodeWithText("Duplicate", substring = true).performScrollTo().performClick()
        val copy = placed.last()
        assertEquals(listOf(first, other), placed.dropLast(1))
        assertEquals(other.mark.id, copy.mark.id)
        assertNotEquals(other.instanceId, copy.instanceId)
        assertNotEquals(other.xFraction, copy.xFraction)
        compose.onNodeWithText("Delete", substring = true).performScrollTo().performClick()
        assertEquals(listOf(first, copy), placed)
    }

    @Test fun aSecondTapOnTheSelectedGuideShowsItsMarkAgain() {
        val guide = PlacedHarakatGhost(mark = marks.first { it.shape == HarakaShape.STOPS })
        placed = listOf(guide)
        selected = guide
        show()
        compose.onNodeWithText("• Damma", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Add to canvas", substring = true).performClick()
        assertEquals(HarakaShape.DAMMA, added?.shape)
        taps++
        compose.waitForIdle()
        compose.onNodeWithText("Add to canvas", substring = true).performClick()
        assertEquals(guide.mark.id, added?.id)
    }

    @Test fun tappingAGuideOnTheCanvasSelectsIt() {
        val left = PlacedHarakatGhost(mark = marks.first(), xFraction = .25f, yFraction = .5f)
        val right = left.copy(instanceId = "right", xFraction = .75f)
        val over = right.copy(instanceId = "over", yFraction = .55f)
        var chosen by mutableStateOf("right")
        compose.setContent {
            HarakatCanvasGhostOverlay(listOf(left, right, over), chosen, {}, Modifier.requiredSize(300.dp).testTag("page"),
                onSelectGhost = { chosen = it })
        }
        fun tap(x: Float, y: Float) {
            compose.onNodeWithTag("page").performTouchInput { click(Offset(width * x, height * y)) }
            compose.waitForIdle()
        }
        tap(.25f, .5f)
        assertEquals(left.instanceId, chosen)
        // the one on top where two lie over each other
        tap(.75f, .53f)
        assertEquals("over", chosen)
        // beside them all, nothing changes
        tap(.5f, .1f)
        assertEquals("over", chosen)
    }
}
