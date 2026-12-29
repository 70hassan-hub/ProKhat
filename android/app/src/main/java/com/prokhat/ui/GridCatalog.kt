package com.prokhat.ui

import android.content.res.AssetManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class GridPlate(val id: Int, val name: String, val path: Path)

private object Plates {
    @Volatile var cached: Map<Int, GridPlate>? = null
        private set

    // Parse the same normalized centre lines as the native SVG and snap engine.
    // Paths are immutable after publication. Keep the file off the drawing thread.
    @Synchronized fun load(assets: AssetManager): Map<Int, GridPlate> {
        cached?.let { return it }
        return assets.open("prokhat_plates.jsonl").bufferedReader().useLines { rows ->
            rows.filter { it.isNotBlank() }.associate { row ->
                val data = JSONObject(row)
                val id = data.getInt("id")
                val path = Path()
                val lines = data.getJSONArray("lines")
                for (i in 0 until lines.length()) {
                    val line = lines.getJSONArray(i)
                    path.moveTo(line.getInt(0).toFloat(), line.getInt(1).toFloat())
                    path.lineTo(line.getInt(2).toFloat(), line.getInt(3).toFloat())
                }
                val circles = data.getJSONArray("circles")
                for (i in 0 until circles.length()) {
                    val c = circles.getJSONArray(i)
                    val x = c.getInt(0).toFloat()
                    val y = c.getInt(1).toFloat()
                    val r = c.getInt(2).toFloat()
                    path.addOval(Rect(x-r, y-r, x+r, y+r))
                }
                id to GridPlate(id, data.getString("name"), path)
            }
        }.also { cached = it }
    }
}

@Composable
internal fun rememberPlates(): Map<Int, GridPlate> {
    val assets = LocalContext.current.assets
    val result by produceState(Plates.cached ?: emptyMap(), assets) {
        value = withContext(Dispatchers.IO) { Plates.load(assets) }
    }
    return result
}

private enum class Shelf(val title: String) {
    LOGOS("Logo grids · الشعارات"), LAYOUT("Layout · التصميم"),
    ARABIC("Arabic · الخط العربي"), FARSI("Farsi · فارسی"),
    RULED("Lined paper · ورق مسطر"), SAVED("My grids · شبكاتي")
}

private fun single(layer: StackOverlayLayer) = StackPresetEntry(layer.name, listOf(layer))

private fun practice(script: NuqtaScriptPreset, name: String, width: Float, angle: Float) =
    single(defaultLayerFor(GridOverlayType.NUQTA_PROPORTIONAL).copy(
        name = name, nuqtaPx = width, nuqtaAlifCount = script.alifNuqtas,
        nuqtaDescenderCount = script.descenderNuqtas, nuqtaAlifCircle = false,
        nuqtaDiamondLattice = false, nuqtaRepeatRows = true, nuqtaKursiSlopeDeg = angle,
        syncToActiveQalam = false, lineColor = Color(0xFF3784A0), opacity = 0.53f
    ))

private fun shelves(plates: Map<Int, GridPlate>, saved: List<StackPresetEntry>): Map<Shelf, List<StackPresetEntry>> {
    val presets = builtInStackPresets()
    val layout = GridOverlayType.entries.filterNot { it in setOf(
        GridOverlayType.CONSTRUCTION_PLATE, GridOverlayType.NUQTA_PROPORTIONAL,
        GridOverlayType.HARAKAT_GUIDE, GridOverlayType.CALLIGRAPHY_LAWHA
    ) }.map { single(defaultLayerFor(it)) }
    val farsi = NuqtaScriptPreset.NASTALIQ
    return mapOf(
        Shelf.LOGOS to plates.values.map {
            single(defaultLayerFor(GridOverlayType.CONSTRUCTION_PLATE).copy(
                name = it.id.toString().padStart(2, '0') + "  " + it.name, plateId = it.id))
        },
        // The basic isometric, Thuluth and Nastaliq guides already have single-layer presets.
        Shelf.LAYOUT to layout + presets.take(3),
        Shelf.ARABIC to listOf(
            presets[4],
            practice(NuqtaScriptPreset.NASKH, "Naskh · النسخ", 24f, 0f),
            practice(NuqtaScriptPreset.RUQAH, "Ruq’ah · الرقعة", 26f, 0f),
            practice(NuqtaScriptPreset.DIWANI, "Diwani · الديواني", 34f, 0f),
            practice(NuqtaScriptPreset.KUFIC, "Kufic · الكوفي", 44f, 0f),
            single(defaultLayerFor(GridOverlayType.HARAKAT_GUIDE)),
            single(defaultLayerFor(GridOverlayType.CALLIGRAPHY_LAWHA))
        ) + presets.subList(5, 8),
        Shelf.FARSI to listOf(
            presets.last().copy(name = "Nastaliq · نستعلیق 13.5°"),
            practice(farsi, "Fine nastaliq · خفی 13.5°", 22f, 13.5f),
            practice(farsi, "Jali · جلی 13.5°", 52f, 13.5f),
            practice(farsi, "Shekasteh · شکسته 18°", 30f, 18f),
            practice(farsi, "Kursi · کرسی 9°", 34f, 9f)
        ),
        Shelf.RULED to listOf("Fine · ضيق" to 32, "Medium · متوسط" to 48,
            "Wide · عريض" to 72, "Display · جلي" to 108).map { (title, step) ->
            single(defaultLayerFor(GridOverlayType.BASELINE).copy(
                name = "$title · ${step}px", widthFraction = .92f, heightFraction = .9f,
                baselineStepPx = step.toFloat(), baselineMajorEvery = 4,
                baselineVerticalRhythm = false, opacity = .48f, strokeWidthPx = 1.5f,
                lineColor = Color(0xFF4188A7), accentColor = Color(0xFF447D97)
            ))
        },
        Shelf.SAVED to saved
    )
}

@Composable
internal fun GridCatalog(saved: List<StackPresetEntry>, active: Int, close: () -> Unit,
                         delete: ((StackPresetEntry) -> Unit)? = null,
                         apply: (StackPresetEntry, Boolean) -> Unit) {
    val plates = rememberPlates()
    val groups = remember(plates, saved) { shelves(plates, saved) }
    var shelf by remember { mutableStateOf(Shelf.LOGOS) }
    var query by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<StackPresetEntry?>(null) }
    deleting?.let { entry ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text("Delete “${entry.name}”? · حذف «${entry.name}»؟") },
            confirmButton = { Button(onClick = { deleting = null; delete?.invoke(entry) }) { Text("Delete · حذف") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel · إلغاء") } })
    }
    val needle = query.trim().map { it.digitToIntOrNull()?.digitToChar() ?: it }.joinToString("")
    val choices = if (needle.isBlank()) groups.getValue(shelf) else groups.values.flatten().filter {
        it.name.contains(needle, ignoreCase = true)
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.90f).widthIn(max = 1080.dp).fillMaxHeight(.88f),
            shape = RoundedCornerShape(22.dp), color = Color(0xFF191C24), contentColor = Color.White) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Grid presets · مكتبة الشبكات", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = close) { Text("Close · إغلاق") }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search all by name or number · الاسم أو الرقم") },
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White))
                Shelf.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { key ->
                            val selected = shelf == key && query.isBlank()
                            Surface(Modifier.weight(1f).padding(top = 6.dp).clickable { shelf = key; query = "" },
                                color = if (selected) Color(0xFF814933) else Color(0xFF292E3A),
                                shape = RoundedCornerShape(12.dp)) {
                                Text(key.title + "  " + groups.getValue(key).size, Modifier.padding(10.dp),
                                    style = MaterialTheme.typography.labelMedium, color = Color.White)
                            }
                        }
                    }
                }
                if (active > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(replace, { replace = it })
                    Text(if (replace) "Replace active stack · استبدال الشبكات" else "Add to stack · إضافة فوق الشبكات الحالية")
                }
                Spacer(Modifier.height(8.dp))
                if (choices.isEmpty()) Text(when {
                    plates.isEmpty() -> "Loading…"
                    query.isNotBlank() -> "No matches · لا توجد نتائج"
                    else -> "Save your current stack to see it here · احفظ شبكتك لتظهر هنا"
                })
                key(shelf, needle) {
                    LazyVerticalGrid(columns = GridCells.Adaptive(158.dp), modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(choices) { entry ->
                            val fits = entry.layers.isNotEmpty() && entry.layers.size + (if (replace) 0 else active) <= 64
                            Surface(Modifier.clickable(enabled = fits) { apply(entry, replace) },
                                shape = RoundedCornerShape(14.dp), color = Color(0xFF262B37)) {
                                Column {
                                    Canvas(Modifier.fillMaxWidth().height(112.dp).background(Color(0xFF111722)).clipToBounds()) {
                                        val factor = minOf(size.width, size.height) / 1200f
                                        scale(factor) {
                                            inset((size.width - 1200f)/2, (size.height - 1200f)/2) {
                                                for (layer in entry.layers) if (layer.visible) {
                                                    drawOverlayLayer(layer.copy(opacity = .88f,
                                                        lineColor = Color(0xFFC5DCEC), strokeWidthPx = 1.05f / factor),
                                                        plates[layer.plateId])
                                                }
                                            }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(if (fits) entry.name else "Stack limit · 64", Modifier.weight(1f).padding(10.dp),
                                            color = Color.White, style = MaterialTheme.typography.labelMedium,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (delete != null && entry in saved) TextButton(onClick = { deleting = entry }) {
                                            Text("×", Modifier.semantics { contentDescription = "Delete ${entry.name}" },
                                                color = Color(0xFFFF8888))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
