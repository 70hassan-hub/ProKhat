package io.github.artcraftandroid.procraft

import android.app.Application
import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** A device with no app for picking files says so: tapping Import there ended the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LaunchOrTellTest {
    private class Picker(private val installed: Boolean) : ActivityResultLauncher<String>() {
        val asked = mutableListOf<String>()
        override val contract: ActivityResultContract<String, *> = ActivityResultContracts.GetContent()
        override fun launch(input: String, options: ActivityOptionsCompat?) {
            if (!installed) throw ActivityNotFoundException()
            asked += input
        }
        override fun unregister() = Unit
    }

    @Test
    fun withNoPickerItIsToldAndTheAppGoesOn() {
        assertFalse(Picker(installed = false).launchOrTell("image/*", RuntimeEnvironment.getApplication()))
        assertEquals(NO_PICKER, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aPickerThatOpensSaysNothing() {
        val picker = Picker(installed = true)
        assertTrue(picker.launchOrTell("image/*", RuntimeEnvironment.getApplication()))
        assertEquals(listOf("image/*"), picker.asked)
        assertNull(ShadowToast.getLatestToast())
    }
}
