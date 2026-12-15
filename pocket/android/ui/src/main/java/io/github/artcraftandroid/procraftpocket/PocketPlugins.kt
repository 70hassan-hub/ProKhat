package io.github.artcraftandroid.procraftpocket

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import io.github.artcraftandroid.procraft.tr
import androidx.compose.runtime.setValue
import io.github.artcraftandroid.procraft.canvas.PluginValues
import io.github.artcraftandroid.procraft.core.ArtworkStore
import io.github.artcraftandroid.procraft.core.CanvasSessionInterface
import io.github.artcraftandroid.procraft.core.FolderBroughtIn
import io.github.artcraftandroid.procraft.core.NoticeKind
import io.github.artcraftandroid.procraft.core.PluginBrushControl
import io.github.artcraftandroid.procraft.core.PluginControl
import io.github.artcraftandroid.procraft.core.PluginFit
import io.github.artcraftandroid.procraft.core.PluginInfo
import io.github.artcraftandroid.procraft.core.PluginInterface
import io.github.artcraftandroid.procraft.core.PluginOffer
import io.github.artcraftandroid.procraft.core.PluginPanel
import io.github.artcraftandroid.procraft.core.PluginPlace
import io.github.artcraftandroid.procraft.core.PluginReach
import io.github.artcraftandroid.procraft.core.PluginSlider
import io.github.artcraftandroid.procraft.core.Plugins

/**
 * The hooks this interface has no part for, as manifests name them: the tablet's floating and
 * pinned panels and its layout, its hardware keys, its size and part sizes, keeping clear of the
 * status bar and its slider look; and the parts of the tablet's not here yet: the colour panel's
 * steps, the floating colour window, brush sounds, brush preview colours and several Reference
 * windows. Every hook the core knows is here or in [POCKET_HOOKS] (a test holds that).
 */
val POCKET_LACKS_HOOKS = listOf(
    "floating_panels", "pin_panels", "panel_layout", "key_shortcut",
    "interface_scale", "interface_part_scale", "keep_clear", "slider_look",
    "colour_panel", "floating_picker_only", "stroke_sound",
    "brush_preview_colour", "reference_windows",
)

/**
 * The hooks that reach Pocket: those the core runs on the canvas once it goes by the plugins
 * (strokes, fills, picks, pastes, guides, the view, paper, gestures, the surround, saves), the
 * gallery's bring-in as it shows ([PocketPlugins.bringIn]), time-lapse exports
 * ([PocketPlugins.videoExported]), the brush studio's Randomise ([studioRandomises]), the
 * layers' labels down their rows' left edges, Classic's square as a picker plugin draws it or as
 * a triangle ([classicSquare]), the message bar's notices a plugin hides ([noticeShows]), and
 * In-between in a frame's options ([framePluginRows]).
 */
val POCKET_HOOKS = listOf(
    "position", "pick_layer", "paste_mask", "fill_mask", "fill_all_layers", "radial_segments", "opacity_together",
    "quickshape_curve", "stroke_kept", "layer_added", "gesture_lock", "view_look", "paper", "pressure",
    "surround_picture", "interface_colour", "stroke_fill", "view_dim_others", "view_smooth", "artwork_saved",
    "gallery_opened", "video_exported", "randomise_brush", "layer_label", "picker", "colour_triangle",
    "hide_notices", "hide_undo_notice", "inbetween",
)

/**
 * Whether the message bar tells a notice of [kind]: one of something gone wrong always; what undo or redo did, or
 * something done, unless a plugin hides it (a plugin that fails to say hides nothing).
 */
fun noticeShows(p: Plugins, kind: NoticeKind): Boolean = kind == NoticeKind.PROBLEM || runCatching { p.showsNotice(kind) }.getOrDefault(true)

/** Whether a plugin that is on sets brushes at random, so the brush studio shows Randomise; a plugin that fails to say counts as no. */
fun studioRandomises(p: Plugins): Boolean = runCatching { p.randomisesBrushes() }.getOrDefault(false)

/** The places this interface shows no plugin action in: the phone has no pen buttons. */
val POCKET_LACKS_PLACES = listOf(PluginPlace.PEN)

/**
 * The other parts of a plugin this interface has none of yet: kinds of artwork, menus, keys (its
 * filters show in Adjustments, its kinds of layer in Layers' +, its brush rows in the studio's Properties).
 */
val POCKET_LACKS_PARTS = listOf("kinds", "menu", "keys")

/** The rows the plugins that are on (and work) add to the brush studio, each kept with the brush. */
fun pocketBrushControls(list: List<PluginInfo>): List<PluginBrushControl> = list.filter { it.on && it.problem == null }.flatMap { it.brushControls }

/**
 * Pocket's side of the one plugin store both interfaces use ([plugins], its values kept in
 * [prefs], the interface settings the Full interface keeps them in): what Prefs › Plugins lists and
 * changes, the files offered to it, Restricted mode, safe mode, and the panel a plugin's action
 * shows. Lines about files it refused go to [log]. [changed] hears every change, so the open
 * canvas goes by the plugins again.
 */
class PocketPlugins(
    val plugins: Plugins,
    private val prefs: SharedPreferences,
    private val log: (String) -> Unit,
) {
    var changed: () -> Unit = {}

    /** The plugins, as their page shows them. */
    var list by mutableStateOf(plugins.plugins())
        private set

    /** Restricted mode: while it's on, plugins from outside the app don't run. */
    var restricted by mutableStateOf(plugins.restricted())
        private set

    /** Restricted mode being turned off, while its warning asks first. */
    var askingRestrictedOff by mutableStateOf(false)
        private set

    /** What to ask on this start, if the app last ended in front with plugins running: whether to start with them off. */
    var safeModeOffer by mutableStateOf(plugins.safeModeOffer())
        private set

    /** A plugin file waiting on its question, and what it holds. */
    var offer by mutableStateOf<PluginOffer?>(null)
        private set
    private var offered: ByteArray? = null

    /** The panel a plugin's action showed, while it is open. */
    var panel by mutableStateOf<PluginPanel?>(null)
        private set

    private val reaches = HashMap<String, PluginFit>()

    init {
        // what app.interface answers plugins while this interface shows
        runCatching { plugins.setInterface(PluginInterface.POCKET) }
    }

    /** How much of [info] this interface has, and what of it it lacks (asked once for each version). */
    fun reach(info: PluginInfo): PluginFit = reaches.getOrPut("${info.id} ${info.version}") {
        runCatching { plugins.reach(info.id, PluginInterface.POCKET, POCKET_LACKS_HOOKS, POCKET_LACKS_PLACES, POCKET_LACKS_PARTS) }
            .getOrDefault(PluginFit(PluginReach.ALL, emptyList(), emptyList()))
    }

    /**
     * What the plugins bring in from a folder of theirs as the gallery shows, into [store] (a long
     * call, not for the main thread): none if it failed.
     */
    fun bringIn(store: ArtworkStore): FolderBroughtIn? = runCatching { plugins.galleryOpened(store) }.getOrNull()

    /** A time-lapse video of the artwork [name] was exported to [path]: a copy for the folder a plugin keeps them in, if one does. */
    fun videoExported(path: String, name: String) {
        runCatching { plugins.videoExported(path, name) }
    }

    /** The list read again: a plugin may have stopped on a stroke since. */
    fun read() {
        list = plugins.plugins()
    }

    private fun after() {
        read()
        changed()
    }

    /** [s] goes by the plugins that reach a canvas: their brush engines, layer kinds, filters and hooks. */
    fun apply(s: CanvasSessionInterface) = s.usePlugins(plugins)

    fun setOn(info: PluginInfo, on: Boolean) {
        if (!plugins.setOn(info.id, on)) return
        PluginValues.keepOn(prefs, info.onKey, on)
        after()
    }

    fun setSwitch(key: String, on: Boolean) {
        if (!plugins.setSwitch(key, on)) return
        PluginValues.keepSwitch(prefs, key, on)
        after()
    }

    fun setSlider(slider: PluginSlider, value: Float) {
        val landed = plugins.setSlider(slider.key, value) ?: return
        PluginValues.keepSlider(prefs, slider, landed)
        after()
    }

    /** A choice picked from a plugin's menu: the controls it set kept as the card keeps them. */
    fun choose(key: String) = keep(plugins.choose(key))

    /** Controls a plugin set itself, kept as the card keeps them. */
    fun keep(changed: List<PluginControl>) {
        if (changed.isEmpty()) return
        PluginValues.keepControls(prefs, changed)
        after()
    }

    /**
     * A plugin file's [bytes] (none: it couldn't be read) offered from [from]: nothing in it runs
     * and nothing is kept until it is accepted. One that can't come in logs one line ([refused]
     * makes it from why) and answers what to say.
     */
    fun offerFile(bytes: ByteArray?, from: String, refused: (why: String) -> String): String? {
        if (bytes == null) {
            log(refused("it can't be read")) // i18n: literal
            return tr("This file can't be read.")
        }
        val o = plugins.inspect(bytes)
        o.refused?.let { why ->
            log(refused(why))
            return why
        }
        offered = bytes
        offer = o
        return null
    }

    fun decline() {
        offered = null
        offer = null
    }

    /** Imports the file asked about; it shows at once. What to say, if anything. */
    fun accept(): String? {
        val bytes = offered
        decline()
        val said = bytes?.let(plugins::install)
        after()
        return said
    }

    /** Removes an imported plugin, its folder and its values; what to say if it couldn't be. */
    fun remove(info: PluginInfo): String? {
        val forget = plugins.remove(info.id) ?: return tr("This plugin couldn't be removed.")
        PluginValues.forget(prefs, forget)
        after()
        return null
    }

    /** Restricted mode turned [on] or off; off asks first unless [sure]. */
    fun changeRestricted(on: Boolean, sure: Boolean = false) {
        if (!on && !sure) {
            askingRestrictedOff = true
            return
        }
        askingRestrictedOff = false
        plugins.setRestricted(on)
        restricted = plugins.restricted()
        after()
    }

    fun cancelRestrictedOff() {
        askingRestrictedOff = false
    }

    /** The answer to [safeModeOffer]: [turnOff] switches those plugins off, kept off. */
    fun answerSafeMode(turnOff: Boolean) {
        PluginValues.keepOff(prefs, plugins.answerSafeMode(turnOff))
        safeModeOffer = null
        after()
    }

    /** After a plugin ran (an action, a panel's row, its own thread): its panel, the controls it set, the list. */
    fun ran() {
        panel = plugins.panel()
        keep(plugins.takeControlsSet())
        read()
    }

    fun closePanel() {
        plugins.closePanel()
        panel = null
    }
}

/** The log's one line for a plugin file not taken, from [from]: the core's, or a plain one where it can't say. */
fun refusedLine(from: String, name: String?, size: Long?, head: ByteArray, why: String): String =
    runCatching { io.github.artcraftandroid.procraft.core.importRefusedLine(from, name, size?.toULong(), head, listOf("plugins"), why, null) }
        .getOrElse { "import refused, from $from: \"$name\"; tried plugins; $why" } // i18n: literal
