package io.github.artcraftandroid.procraft

import android.app.Application
import android.content.res.Configuration
import io.github.artcraftandroid.procraft.core.configureAppLanguage
import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KProperty

class ProCraftApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // (the GPU's probe has a process of its own, and shows nothing)
        if (!inGpuProbe()) updateLanguage(resources.configuration)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!inGpuProbe()) updateLanguage(newConfig)
    }
}

private var preferred = emptyList<String>()
@Volatile private var messages = emptyMap<String, String>()
/**
 * A message's argument slot, `{0}` and on. Both braces escaped: Android's regular expressions
 * refuse a `}` standing alone (the desktop's take it), and an app that made this at its start
 * stopped there on every phone and tablet.
 */
internal val TR_SLOT = Regex("\\{([0-9]+)\\}")

internal fun updateLanguage(configuration: Configuration) {
    val locales = configuration.locales
    val tags = List(locales.size()) { locales[it].toLanguageTag() }
    if (tags == preferred) return
    messages = configureAppLanguage(tags)
    preferred = tags
}

internal fun tr(source: String): String = messages[source] ?: source

internal fun message(source: String): String = source

internal fun <T> localized(table: () -> T): ReadOnlyProperty<Any?, T> = object : ReadOnlyProperty<Any?, T> {
    private var cached: Pair<Map<String, String>, T>? = null

    override fun getValue(thisRef: Any?, property: KProperty<*>): T {
        val language = messages
        val previous = cached
        if (previous != null && previous.first === language) return previous.second
        return table().also { cached = language to it }
    }
}

internal fun tr(source: String, vararg args: Any?): String =
    TR_SLOT.replace(tr(source)) { match ->
        val index = match.groupValues[1].toIntOrNull()
        if (index != null && index < args.size) args[index].toString() else match.value
    }
