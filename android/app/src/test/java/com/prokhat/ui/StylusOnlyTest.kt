package com.prokhat.ui

import android.app.Application
import android.content.Context
import com.prokhat.store.ProKhatPrefsStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Who paints: until a pen is seen anything does, then the pen alone, and what M-Pencil is set to before either. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StylusOnlyTest {
    private val app = RuntimeEnvironment.getApplication()
    private val store = ProKhatPrefsStore(app)

    @Test fun aFingerPaintsUntilAPenIsSeen() {
        assertFalse(MPencilPrefs().stylusOnly())
        assertTrue(MPencilPrefs(penSeen = true).stylusOnly())
    }

    @Test fun whatWasChosenWinsWhetherOrNotAPenWasSeen() {
        for (seen in listOf(false, true)) {
            assertTrue(MPencilPrefs(stylusOnlyDraw = true, penSeen = seen).stylusOnly())
            assertFalse(MPencilPrefs(stylusOnlyDraw = false, penSeen = seen).stylusOnly())
        }
    }

    @Test fun aMouseIsNeverHeldBack() {
        for (chosen in listOf(null, true, false)) for (seen in listOf(false, true)) {
            assertFalse(MPencilPrefs(stylusOnlyDraw = chosen, penSeen = seen).stylusOnly(mouse = true))
        }
    }

    @Test fun savingAnotherSettingChoosesNothing() {
        assertNull(store.loadMPencilPrefs().stylusOnlyDraw)
        store.saveMPencilPrefs(store.loadMPencilPrefs().copy(pressureGamma = 1.4f))
        assertNull(store.loadMPencilPrefs().stylusOnlyDraw)
        store.saveMPencilPrefs(store.loadMPencilPrefs().copy(penSeen = true))
        val kept = store.loadMPencilPrefs()
        assertTrue(kept.penSeen && kept.stylusOnly())
        store.saveMPencilPrefs(kept.copy(stylusOnlyDraw = false))
        assertFalse(store.loadMPencilPrefs().stylusOnly())
    }

    @Test fun aChoiceSavedByAnEarlierVersionIsKept() {
        val saved = app.getSharedPreferences("prokhat_studio_prefs", Context.MODE_PRIVATE)
        for (chosen in listOf(true, false)) {
            saved.edit().clear().putBoolean("mpencil_stylus_only", chosen).commit()
            assertEquals(chosen, store.loadMPencilPrefs().stylusOnly())
        }
    }
}
