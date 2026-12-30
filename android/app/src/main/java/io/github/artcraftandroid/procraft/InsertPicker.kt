package io.github.artcraftandroid.procraft

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.core.content.FileProvider
import androidx.core.content.edit
import java.io.File

/** Where a picture to insert comes from. */
enum class InsertFrom { FILE, PHOTO, CAMERA }

/** A picture asked for: whether a [video]'s frames do too, whether it goes on a [private] layer, and the [artwork] it is for. */
data class InsertAsk(val from: InsertFrom, val video: Boolean, val private: Boolean, val artwork: File?)

/**
 * The windows Actions' Insert a file, Insert a photo and Take a photo open, registered with the
 * activity rather than the panel: what is picked comes in even if the panel closed while the window
 * was up, or the system, short of memory, ended the app meanwhile (it is handed on as the activity
 * is made again, with what was asked, which is kept). Made with the activity, before it starts;
 * [picked] hears the picture and what asked for it.
 */
internal class InsertPicker(private val activity: ComponentActivity, private val picked: (Uri, InsertAsk) -> Unit) {
    /** The pictures of the device's other apps (its gallery), where the system has no photo picker of its own. */
    private class FromApps : GetContent() {
        override fun createIntent(context: Context, input: String): Intent {
            val types = input.split(' ')
            return super.createIntent(context, types.singleOrNull() ?: "*/*").putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
        }
    }

    private val file = activity.registerForActivityResult(OpenDocument(), ::came)
    private val photo = activity.registerForActivityResult(PickVisualMedia(), ::came)
    private val apps = activity.registerForActivityResult(FromApps(), ::came)

    // the camera writes its picture to a file of ours, which goes in like a photo: under a name of
    // its own, as it may wait for the canvas while another is taken
    private val camera = activity.registerForActivityResult(TakePicture()) { taken ->
        val own = File(shotFile().parentFile, "camera-${System.currentTimeMillis()}.jpg")
        came(if (!taken) null else if (shotFile().renameTo(own)) shared(own) else shared(shotFile()))
    }

    private val kept get() = activity.getSharedPreferences("insert", Context.MODE_PRIVATE)

    private fun shotFile() = File(File(activity.cacheDir, "exports").apply { mkdirs() }, "camera.jpg")

    private fun shared(file: File) = FileProvider.getUriForFile(activity, activity.packageName + ".files", file)

    private fun came(uri: Uri?) {
        val from = kept.getString(FROM, null)?.let { name -> InsertFrom.entries.firstOrNull { it.name == name } }
        val ask = InsertAsk(from ?: InsertFrom.FILE, kept.getBoolean(VIDEO, true), kept.getBoolean(PRIVATE, false), kept.getString(ARTWORK, null)?.let(::File))
        openedAt = 0L
        // (what was asked stays until the next is: of two windows opened over each other, both answer)
        AppLog.i("ProCraft", if (uri == null) "insert: nothing picked" else "insert: a picture came")
        if (uri != null) picked(uri, ask)
    }

    private var openedAt = 0L

    /** Opens the window [ask]s for, or another that will do; told when the device has none. */
    fun open(ask: InsertAsk) {
        // tapped twice, one window opens
        val now = SystemClock.uptimeMillis()
        if (openedAt != 0L && now - openedAt < TWICE_MS) return
        openedAt = now
        // (on disk before the window is up: the app may be ended behind it)
        kept.edit(commit = true) {
            putString(FROM, ask.from.name)
            putBoolean(VIDEO, ask.video)
            putBoolean(PRIVATE, ask.private)
            putString(ARTWORK, ask.artwork?.path)
        }
        val types = if (ask.video) arrayOf("image/*", "video/*") else arrayOf("image/*")
        val opened = when (ask.from) {
            InsertFrom.CAMERA -> camera.opens(shared(shotFile()))
            InsertFrom.FILE -> file.opens(types) || apps.opens(types.joinToString(" "))
            InsertFrom.PHOTO -> {
                val kinds = if (ask.video) PickVisualMedia.ImageAndVideo else PickVisualMedia.ImageOnly
                PickVisualMedia.isPhotoPickerAvailable(activity) && photo.opens(PickVisualMediaRequest(kinds)) ||
                    apps.opens(types.joinToString(" ")) || file.opens(types)
            }
        }
        if (opened) return
        openedAt = 0L
        Toast.makeText(activity, if (ask.from == InsertFrom.CAMERA) tr("No camera app is available.") else NO_PICKER, Toast.LENGTH_LONG).show()
    }

    private fun <I> ActivityResultLauncher<I>.opens(input: I) =
        runCatching { launch(input) }.onFailure { AppLog.e("ProCraft", "opening a window to insert from", it) }.isSuccess

    private companion object {
        const val TWICE_MS = 1000L
        const val FROM = "from"
        const val VIDEO = "video"
        const val PRIVATE = "private"
        const val ARTWORK = "artwork"
    }
}
