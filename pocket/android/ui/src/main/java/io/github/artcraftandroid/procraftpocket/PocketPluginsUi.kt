package io.github.artcraftandroid.procraftpocket

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.core.PanelRow
import io.github.artcraftandroid.procraft.core.PluginBadge
import io.github.artcraftandroid.procraft.tr
import io.github.artcraftandroid.procraft.core.PluginControl
import io.github.artcraftandroid.procraft.core.PluginInfo
import io.github.artcraftandroid.procraft.core.PluginKind
import io.github.artcraftandroid.procraft.core.PluginPanel
import io.github.artcraftandroid.procraft.core.PluginPlace
import io.github.artcraftandroid.procraft.core.PluginSlider
import io.github.artcraftandroid.procraft.core.Plugins
import io.github.artcraftandroid.procraft.core.filterLayerBadge
import io.github.artcraftandroid.procraft.core.pluginKindBadge
import io.github.artcraftandroid.procraft.core.trianglePicture
import io.github.artcraftandroid.procraft.core.trianglePoint
import io.github.artcraftandroid.procraft.core.triangleSv

/** The plugins' rows for [place] in an Actions tab: their actions, and their switches there, while they are on. */
fun pluginRows(vm: PocketViewModel, place: PluginPlace): List<ActionRow> {
    // read with the list, so the rows follow a plugin turned on or off
    vm.plugins.list
    val p = vm.plugins.plugins
    val actions = runCatching { p.actionsIn(place) }.getOrDefault(emptyList()).map { a -> ActionRow.Plain(a.label) { vm.runPluginAction(a.key) } }
    val switches = runCatching { p.controlsIn(place) }.getOrDefault(emptyList()).mapNotNull { c ->
        (c as? PluginControl.Switch)?.control?.let { s -> ActionRow.Switch(s.label, s.on) { on -> vm.plugins.setSwitch(s.key, on) } }
    }
    return switches + actions
}

/** The plugins' actions shown at [place] (a layer's options, Layer Actions), while they are on, as menu rows that run them. */
fun pluginMenuItems(vm: PocketViewModel, place: PluginPlace): List<MenuItem> =
    runCatching { vm.plugins.plugins.actionsIn(place) }.getOrDefault(emptyList()).map { a -> MenuItem(a.label) { vm.runPluginAction(a.key) } }

/** A row of the menu Layers' + opens once plugins add kinds of layer or filter layers. */
sealed interface NewLayerRow {
    val label: String

    /** A layer of the app's own. */
    data object Plain : NewLayerRow {
        override val label: String get() = tr("Layer")
    }

    /** A layer of a plugin's kind [key]. */
    data class Kind(val key: String, override val label: String) : NewLayerRow

    /** A filter layer: which filter is picked next. */
    data object Filter : NewLayerRow {
        override val label: String get() = tr("Filter Layer")
    }
}

/** What Layers' + offers: a layer, then each plugin kind, then Filter Layer while any filter can be one; none (+ adds a layer at once) while plugins add neither. */
fun newLayerRows(p: Plugins): List<NewLayerRow> {
    val kinds = runCatching { p.layerKinds() }.getOrDefault(emptyList())
    val filters = runCatching { p.layerFilters() }.getOrDefault(emptyList())
    if (kinds.isEmpty() && filters.isEmpty()) return emptyList()
    return listOf(NewLayerRow.Plain) + kinds.map { NewLayerRow.Kind(it.key, it.label) } + listOfNotNull(NewLayerRow.Filter.takeIf { filters.isNotEmpty() })
}

/**
 * What + 's menu shows in [row]'s glyph place, as the layers it adds show on their thumbnails: a plugin kind's badge
 * ([kindBadge]: the one its manifest draws, or a plug), the filter layers' for Filter Layer ([filterBadge]); none for a
 * layer of the app's own, or a kind no plugin adds now.
 */
fun newLayerBadge(
    row: NewLayerRow,
    p: Plugins,
    kindBadge: (PluginKind) -> PluginBadge = ::pluginKindBadge,
    filterBadge: () -> PluginBadge = ::filterLayerBadge,
): PluginBadge? = when (row) {
    NewLayerRow.Plain -> null
    is NewLayerRow.Kind -> runCatching { p.layerKinds().firstOrNull { it.key == row.key }?.let(kindBadge) }.getOrNull()
    NewLayerRow.Filter -> runCatching { filterBadge() }.getOrNull()
}

/**
 * Classic's square as a plugin has it in place of the app's own ([classicSquare]): its [picture] for a hue, so many pixels
 * square (premultiplied RGBA; none while it can't be drawn), the saturation and brightness a touch at a point [pick]s
 * (points 0..1 across and down), the [point] a colour's knob sits at, and, while it has the hue on a ring of its own, the
 * [hue] a touch starting at a point picks and the [huePoint] the hue's knob sits at (none: the hue slider has the hue).
 */
class ClassicSquare(
    val picture: (hue: Float, side: Int) -> ByteArray?,
    val pick: (x: Float, y: Float) -> List<Float>?,
    val point: (s: Float, v: Float) -> List<Float>?,
    val hue: (x: Float, y: Float) -> Float? = { _, _ -> null },
    val huePoint: (h: Float) -> List<Float>? = { null },
)

/** The core's triangle for Classic's square: its picture for a hue, the colour at a point, a colour's point. */
class ClassicTriangle(
    val picture: (hue: Float, side: UInt) -> ByteArray = ::trianglePicture,
    val sv: (x: Float, y: Float) -> List<Float> = ::triangleSv,
    val point: (s: Float, v: Float) -> List<Float> = ::trianglePoint,
)

/**
 * Classic's square as the plugins on have it: a picker plugin's ([Plugins.pickerOn]), its picture drawn by [drawPicker]
 * (on the open canvas's GPU), its touches, knobs and hue ring its own; else the [triangle] a plugin asks for
 * ([Plugins.colourTriangle]); none while neither (the app's own square), nor while a plugin fails to say. An answer a
 * plugin fails to give is none: the knob then sits as on the app's own square, and the touch picks nothing.
 */
fun classicSquare(p: Plugins, drawPicker: (hue: Float, side: UInt) -> ByteArray?, triangle: ClassicTriangle = ClassicTriangle()): ClassicSquare? = when {
    runCatching { p.pickerOn() }.getOrDefault(false) -> ClassicSquare(
        picture = { h, n -> runCatching { drawPicker(h, n.toUInt()) }.getOrNull() },
        pick = { x, y -> runCatching { p.pickerPick(x, y) }.getOrNull() },
        point = { s, v -> runCatching { p.pickerPoint(s, v) }.getOrNull() },
        hue = { x, y -> runCatching { p.pickerHue(x, y) }.getOrNull() },
        huePoint = { h -> runCatching { p.pickerHuePoint(h) }.getOrNull() },
    )
    runCatching { p.colourTriangle() }.getOrDefault(false) -> ClassicSquare(
        picture = { h, n -> runCatching { triangle.picture(h, n.toUInt()) }.getOrNull() },
        pick = { x, y -> runCatching { triangle.sv(x, y) }.getOrNull() },
        point = { s, v -> runCatching { triangle.point(s, v) }.getOrNull() },
    )
    else -> null
}

/** Where the knob of saturation [s] and brightness [v] sits in Classic's square (0..1 across and down): as [square] says, or as on the app's own. */
fun classicKnob(square: ClassicSquare?, s: Float, v: Float): List<Float> = square?.point?.invoke(s, v)?.takeIf { it.size >= 2 } ?: listOf(s, 1f - v)

/**
 * The hue, saturation and brightness a touch at ([x], [y]) of Classic's square picks (0..1 across and down) from the colour
 * [h], [s], [v]: on the app's own square saturation across and brightness up; on [square], what it says; on its hue ring
 * ([ring]: the touch began there), the hue alone. None while the plugin says nothing.
 */
fun classicTouch(square: ClassicSquare?, x: Float, y: Float, ring: Boolean, h: Float, s: Float, v: Float): List<Float>? {
    val (cx, cy) = x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)
    if (square == null) return listOf(h, cx, 1f - cy)
    if (ring) return square.hue(x, y)?.let { listOf(it, s, v) }
    return square.pick(cx, cy)?.takeIf { it.size >= 2 }?.let { listOf(h, it[0], it[1]) }
}

/** Whether a touch starting at ([x], [y]) of Classic's square is on [square]'s own hue ring. */
fun classicRing(square: ClassicSquare?, x: Float, y: Float): Boolean = square?.hue?.invoke(x, y) != null

/** A row plugins add to a frame's options: In-between (a frame drawn between it and the next), or an action of theirs for the frame. */
sealed interface FramePluginRow {
    val label: String

    data object Inbetween : FramePluginRow {
        override val label: String get() = tr("In-between")
    }

    data class Action(val key: String, override val label: String) : FramePluginRow
}

/**
 * What plugins add under a frame's Duplicate and Delete: In-between while one draws in-betweens and another frame follows
 * ([beforeLast]), then their actions for a frame; none while a plugin fails to say.
 */
fun framePluginRows(p: Plugins, beforeLast: Boolean): List<FramePluginRow> =
    listOfNotNull(FramePluginRow.Inbetween.takeIf { beforeLast && runCatching { p.tweens() }.getOrDefault(false) }) +
        runCatching { p.actionsIn(PluginPlace.FRAME) }.getOrDefault(emptyList()).map { FramePluginRow.Action(it.key, it.label) }

/** The frame options card's height with [rows] more under Duplicate and Delete, each a line and a row. */
fun frameOptionsHeight(rows: Int): Dp = AssistSize.SheetHeight + (GuideSize.Line + AssistSize.SwitchRow) * rows

/** The filter layers on offer, a section for each of their groups. */
fun filterLayerSections(p: Plugins): List<List<Pair<String, String>>> =
    runCatching { p.layerFilters() }.getOrDefault(emptyList()).groupBy { it.group }.values.map { g -> g.map { it.id to it.label } }

/** A row of the plugins' group in Adjustments:a filter, by its plugin's id, or an action shown there, by its key. */
sealed interface AdjustPluginRow {
    val label: String

    data class Filter(val id: String, override val label: String) : AdjustPluginRow

    data class Action(val key: String, override val label: String) : AdjustPluginRow
}

/** The group Adjustments shows under its own four while plugins offer any: their filters, then their actions there. */
fun adjustPluginRows(p: Plugins): List<AdjustPluginRow> =
    runCatching { p.filters() }.getOrDefault(emptyList()).map { AdjustPluginRow.Filter(it.id, it.name) } +
        runCatching { p.actionsIn(PluginPlace.ADJUSTMENTS) }.getOrDefault(emptyList()).map { AdjustPluginRow.Action(it.key, it.label) }

/** Where a plugin slider's [value] sits along its track, 0..1. */
fun sliderFraction(least: Float, most: Float, value: Float): Float = if (most > least) ((value - least) / (most - least)).coerceIn(0f, 1f) else 0f

/** A plugin slider's value at [fraction] along its track, on its steps. */
fun sliderValueAt(least: Float, most: Float, step: Float, fraction: Float): Float {
    val v = least + (most - least) * fraction.coerceIn(0f, 1f)
    return if (step > 0f) (least + Math.round((v - least) / step) * step).coerceIn(least, most) else v
}

internal fun sliderText(value: Float, step: Float): String = if (step >= 1f) Math.round(value).toString() else String.format(java.util.Locale.ROOT, "%.2f", value)

/** Asks before Restricted mode goes off: plugins from outside the app then run. */
private fun askRestrictedOff(vm: PocketViewModel) {
    val warning = runCatching { vm.plugins.plugins.fullAccessWarning() }.getOrDefault(tr("Plugins from outside the app will run."))
    vm.alert = AlertShown(tr("Turn off Restricted mode?"), warning, tr("Turn off")) { vm.plugins.changeRestricted(false, sure = true) }
}

/** Asks before a plugin is removed, with its folder and its settings. */
private fun askRemove(vm: PocketViewModel, info: PluginInfo) {
    vm.alert = AlertShown(tr("Remove {0}?", info.name), tr("Its settings go with it."), tr("Remove")) { vm.plugins.remove(info)?.let(vm::tell) }
}

/**
 * Actions › Prefs › Plugins: Import (the system's picker), Restricted mode, then each plugin's
 * card: its name and switch, its words, how much of it this interface has, why it does nothing,
 * and while it is on its settings, its actions and Remove.
 */
@Composable
fun PluginsSheet(vm: PocketViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.offerPlugin(it) } }
    PocketSheet(Detent.Full, {}, { vm.pluginsOpen = false }, detents = listOf(Detent.Full)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            RowGroup {
                GroupRow(tr("Import"), onClick = { runCatching { picker.launch(arrayOf("*/*")) } }) {}
                GroupRow(tr("Restricted mode")) {
                    PocketSwitch(vm.plugins.restricted) { on -> if (on) vm.plugins.changeRestricted(true) else askRestrictedOff(vm) }
                }
            }
            for (info in vm.plugins.list) PluginCard(vm, info)
        }
    }
}

@Composable
private fun PluginCard(vm: PocketViewModel, info: PluginInfo) {
    val c = LocalPocketColors.current
    RowGroup {
        GroupRow(info.name) { PocketSwitch(info.on) { on -> vm.plugins.setOn(info, on) } }
        val words = listOfNotNull(info.description.ifBlank { null }, io.github.artcraftandroid.procraft.canvas.reachWords(vm.plugins.reach(info), io.github.artcraftandroid.procraft.core.PluginInterface.POCKET), info.problem)
        for (w in words) Text(w, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), color = c.secondaryText, fontSize = 13.sp)
        if (info.on) {
            for (control in info.top + info.controls + info.features.flatMap { f -> listOf(PluginControl.Switch(f.control)) + if (f.control.on) f.controls else emptyList() }) {
                ControlRow(vm, control)
            }
            for (a in info.actions.filter { it.place == PluginPlace.CARD } + info.features.filter { it.control.on }.flatMap { it.actions }.filter { it.place == PluginPlace.CARD }) {
                GroupRow(a.label, onClick = { vm.runPluginAction(a.key) }) {}
            }
        }
        GroupRow(tr("Remove"), onClick = { askRemove(vm, info) }) {}
    }
}

@Composable
private fun ControlRow(vm: PocketViewModel, control: PluginControl) {
    when (control) {
        is PluginControl.Switch -> GroupRow(control.control.label) { PocketSwitch(control.control.on) { on -> vm.plugins.setSwitch(control.control.key, on) } }
        is PluginControl.Slider -> PluginSliderRow(control.control) { vm.plugins.setSlider(control.control, it) }
        // files, folders and textures are picked on the Full interface's page for now
        else -> Unit
    }
}

@Composable
private fun PluginSliderRow(s: PluginSlider, set: (Float) -> Unit) {
    Box(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) {
        SliderRow(s.label, sliderFraction(s.least, s.most, s.value), text = sliderText(s.value, s.step), width = Dp.Unspecified) { f ->
            set(sliderValueAt(s.least, s.most, s.step, f))
        }
    }
}

/** The panel a plugin's action shows, as a sheet: its title and its rows, each touch told to the plugin; dragged away, it closes. */
@Composable
fun PluginPanelSheet(vm: PocketViewModel, panel: PluginPanel) {
    val c = LocalPocketColors.current
    PocketSheet(Detent.Half, {}, { vm.plugins.closePanel() }, detents = listOf(Detent.Half, Detent.Full)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(panel.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = c.title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            RowGroup {
                panel.rows.forEachIndexed { i, row ->
                    when (row) {
                        is PanelRow.Text -> Text(row.text, Modifier.padding(16.dp), color = c.secondaryText, fontSize = 15.sp)
                        is PanelRow.Slider -> Box(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) {
                            SliderRow(row.label, sliderFraction(row.least, row.most, row.value), text = sliderText(row.value, row.step) + row.unit, width = Dp.Unspecified) { f ->
                                vm.touchPluginPanel(i, sliderValueAt(row.least, row.most, row.step, f))
                            }
                        }
                        is PanelRow.Switch -> GroupRow(row.label) { PocketSwitch(row.on) { on -> vm.touchPluginPanel(i, if (on) 1f else 0f) } }
                        is PanelRow.Choice -> GroupRow(row.label, onClick = { vm.touchPluginPanel(i, nextChoice(row.chosen.toInt(), row.options.size).toFloat()) }) {
                            Text(row.options.getOrElse(row.chosen.toInt()) { "" }, color = c.accent, fontSize = 17.sp)
                        }
                        is PanelRow.Button -> GroupRow(row.label, onClick = { vm.touchPluginPanel(i, 1f) }) {}
                        is PanelRow.Colours -> GroupRow(row.label) {}
                        is PanelRow.Brushes -> GroupRow(row.label) {}
                        is PanelRow.Keys -> GroupRow(row.label) {}
                        is PanelRow.Control -> Unit
                    }
                }
            }
            GroupRow(tr("Done"), onClick = { vm.plugins.closePanel() }) {}
        }
    }
}

/** The choice after [chosen] of [count], round to the first. */
fun nextChoice(chosen: Int, count: Int): Int = if (count <= 0) 0 else (chosen + 1) % count
