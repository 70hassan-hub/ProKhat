package com.prokhat.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import io.github.artcraftandroid.procraft.ui.ActivityKnown
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CanvasPreparingTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ActivityKnown()).around(compose)

    private fun note() = compose.onNodeWithText("Preparing the canvas", substring = true)

    @Test fun aSlowCanvasSaysItIsOnItsWayUntilItShows() {
        var shown = false
        compose.mainClock.autoAdvance = false
        compose.setContent { CanvasPreparing { shown } }
        compose.mainClock.advanceTimeBy(PREPARING_AFTER_MS / 2)
        note().assertDoesNotExist()
        compose.mainClock.advanceTimeBy(PREPARING_AFTER_MS)
        note().assertIsDisplayed()
        shown = true
        compose.mainClock.advanceTimeBy(400)
        note().assertDoesNotExist()
    }

    @Test fun aQuickCanvasSaysNothing() {
        compose.mainClock.autoAdvance = false
        compose.setContent { CanvasPreparing { true } }
        compose.mainClock.advanceTimeBy(PREPARING_AFTER_MS * 3)
        note().assertDoesNotExist()
    }
}
