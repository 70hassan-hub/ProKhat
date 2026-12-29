package com.prokhat.ui

import android.app.Application
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.prokhat.store.ProKhatPrefsStore
import com.prokhat.store.StudioGuides
import java.io.File
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The grids, trace guides and paper that stay with an artwork. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class StudioGuidesTest {
    private val app = RuntimeEnvironment.getApplication()
    private val store = ProKhatPrefsStore(app)
    private val marks = harakatCatalog(app.assets)
    private val folder = File(app.filesDir, "artwork")
    private val file = File(folder, "prokhat-guides.json")

    @Before fun anArtwork() {
        folder.mkdirs()
    }

    @Test fun theyComeBackAsTheyWereLeft() {
        val grids = listOf(
            defaultLayerFor(GridOverlayType.NUQTA_PROPORTIONAL).copy(centerXFraction = .3f, locked = false),
            defaultLayerFor(GridOverlayType.CALLIGRAPHY_LAWHA).copy(visible = false)
        )
        val ghosts = listOf(
            PlacedHarakatGhost(mark = marks[7], xFraction = .2f, yFraction = .7f, scalePx = 180f, rotationDeg = -12f),
            PlacedHarakatGhost(mark = marks.last(), opacity = .6f, locked = true)
        )
        val left = StudioGuides(grids, grids[0].id, ghosts, ghosts[1].instanceId, "studio_navy")
        store.saveGuides(folder, left)
        val back = requireNotNull(store.loadGuides(folder) { marks })
        assertEquals(left, back)
        store.saveGuides(folder, StudioGuides())
        assertEquals(StudioGuides(), store.loadGuides(folder) { marks })
    }

    @Test fun whatCantBeReadIsPassedOver() {
        assertNull(store.loadGuides(folder) { marks })
        for (broken in listOf("", "{", "[]", """{"format":2,"layers":[],"ghosts":[]}""", """{"format":1}""")) {
            file.writeText(broken)
            assertNull(broken, store.loadGuides(folder) { marks })
        }
        // a mark this version doesn't have goes alone
        val ghosts = listOf(PlacedHarakatGhost(mark = marks[0]), PlacedHarakatGhost(mark = marks[1]))
        store.saveGuides(folder, StudioGuides(ghosts = ghosts))
        assertEquals(ghosts.drop(1), store.loadGuides(folder) { marks.drop(1) }!!.ghosts)
    }

    @Test fun aDeletedArtworkIsNotMadeAgain() {
        folder.deleteRecursively()
        assertTrue(runCatching { store.saveGuides(folder, StudioGuides(paper = "studio_navy")) }.isFailure)
        assertFalse(folder.exists())
    }

    @Test fun aTraceGuideIsSeenOnEveryPaper() {
        val guide = PlacedHarakatGhost(mark = marks[0], xFraction = .5f, yFraction = .5f, scalePx = 150f)
        for (paper in builtInAharPaperPresets().map { it.color } + Color.White) {
            val page = ImageBitmap(200, 200)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(page), Size(200f, 200f)) {
                drawRect(paper)
                drawGhost(guide, selected = false)
            }
            val pixels = page.toPixelMap()
            val on = paper.luminance() + .05f
            val seen = (0 until 200).sumOf { y ->
                (0 until 200).count { x ->
                    val here = pixels[x, y].luminance() + .05f
                    maxOf(here, on) / minOf(here, on) > 1.8f
                }
            }
            assertTrue("$paper: $seen", seen > 40)
        }
    }
}
