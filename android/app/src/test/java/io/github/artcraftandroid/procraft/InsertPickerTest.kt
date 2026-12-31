package io.github.artcraftandroid.procraft

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** What Actions' inserts pick comes in, also where the app was ended behind the window it was picked in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], application = Application::class)
class InsertPickerTest {
    class Host : ComponentActivity() {
        val came = mutableListOf<Pair<Uri, InsertAsk>>()
        internal val picker = InsertPicker(this) { uri, ask -> came += uri to ask }
    }

    private val picture = Uri.parse("content://pictures/1")

    private fun ask(from: InsertFrom, private: Boolean = false) = InsertAsk(from, video = true, private, File("/artworks/a"))

    @Test
    fun aPictureComesWithWhatWasAsked() {
        val host = Robolectric.buildActivity(Host::class.java).setup().get()
        host.picker.open(ask(InsertFrom.FILE, private = true))
        val asked = shadowOf(host).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, asked.intent.action)
        shadowOf(host).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(picture))
        assertEquals(listOf(picture to ask(InsertFrom.FILE, private = true)), host.came.toList())
    }

    @Test
    fun aPhotoIsPickedInTheDevicesGalleryWhereThereIsNoPhotoPicker() {
        val host = Robolectric.buildActivity(Host::class.java).setup().get()
        host.picker.open(ask(InsertFrom.PHOTO))
        val asked = shadowOf(host).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_GET_CONTENT, asked.action)
        assertEquals(listOf("image/*", "video/*"), asked.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)!!.toList())
    }

    @Test
    fun aPictureComesInAfterTheAppWasEndedBehindTheWindow() {
        val first = Robolectric.buildActivity(Host::class.java).setup()
        first.get().picker.open(ask(InsertFrom.PHOTO, private = true))
        val asked = shadowOf(first.get()).nextStartedActivityForResult
        val kept = Bundle()
        first.pause().stop().saveInstanceState(kept).destroy()
        val again = Robolectric.buildActivity(Host::class.java).create(kept).start().restoreInstanceState(kept)
        again.get().activityResultRegistry.dispatchResult(asked.requestCode, Activity.RESULT_OK, Intent().setData(picture))
        again.resume()
        assertEquals(listOf(picture to ask(InsertFrom.PHOTO, private = true)), again.get().came.toList())
    }

    @Test
    fun oneOfTwoWindowsClosedLeavesTheOtherWhatWasAsked() {
        val host = Robolectric.buildActivity(Host::class.java).setup().get()
        host.picker.open(ask(InsertFrom.FILE, private = true))
        val asked = shadowOf(host).nextStartedActivityForResult
        android.os.SystemClock.sleep(2000)
        host.picker.open(ask(InsertFrom.FILE, private = true))
        host.activityResultRegistry.dispatchResult(asked.requestCode, Activity.RESULT_CANCELED, null)
        host.activityResultRegistry.dispatchResult(asked.requestCode, Activity.RESULT_OK, Intent().setData(picture))
        assertEquals(listOf(picture to ask(InsertFrom.FILE, private = true)), host.came.toList())
    }

    @Test
    fun aPhotoTakenAfterAnotherLeavesTheFirst() {
        val host = Robolectric.buildActivity(Host::class.java).setup().get()
        val shot = File(host.cacheDir, "exports/camera.jpg")
        for (photo in listOf("first", "second")) {
            android.os.SystemClock.sleep(2000)
            host.picker.open(ask(InsertFrom.CAMERA))
            val asked = shadowOf(host).nextStartedActivityForResult
            assertEquals(android.provider.MediaStore.ACTION_IMAGE_CAPTURE, asked.intent.action)
            shot.writeText(photo)
            host.activityResultRegistry.dispatchResult(asked.requestCode, Activity.RESULT_OK, null)
            Thread.sleep(5)
        }
        val photos = host.came.map { (uri, _) -> host.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
        assertEquals(listOf("first", "second"), photos)
    }

    @Test
    fun nothingPickedInsertsNothing() {
        val host = Robolectric.buildActivity(Host::class.java).setup().get()
        host.picker.open(ask(InsertFrom.FILE))
        shadowOf(host).receiveResult(shadowOf(host).nextStartedActivityForResult.intent, Activity.RESULT_CANCELED, null)
        assertTrue(host.came.isEmpty())
        assertNull(shadowOf(host).nextStartedActivityForResult)
    }
}
