package io.github.artcraftandroid.procraft

import android.content.ActivityNotFoundException
import android.content.Context
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher

/** Said in both languages, as ProKhat's own screens are. */
internal const val NO_PICKER = "This device has no app for choosing files or pictures · لا يوجد على هذا الجهاز تطبيق لاختيار الملفات أو الصور"

/**
 * Opens the system's window for picking or saving files, or says that the device has none (its
 * Files app turned off, or a trimmed system without one), where opening it would end the app.
 * Whether it opened.
 */
internal fun <I> ActivityResultLauncher<I>.launchOrTell(input: I, context: Context): Boolean = try {
    launch(input)
    true
} catch (none: ActivityNotFoundException) {
    AppLog.e("ProCraft", "no app opens the picker asked for", none)
    Toast.makeText(context, NO_PICKER, Toast.LENGTH_LONG).show()
    false
}
