package com.prokhat.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalConfiguration
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.ToolKind
import io.github.artcraftandroid.procraft.core.prokhatGridSvg
import io.github.artcraftandroid.procraft.core.prokhatMarkSvg
import io.github.artcraftandroid.procraft.ui.Pc
import kotlinx.coroutines.*
import org.json.JSONObject
import com.prokhat.store.ProKhatPrefsStore
import kotlin.math.roundToInt

enum class ProKhatDrawerTab { NONE, BRUSHES, GRIDS, HARAKAT, MPENCIL }

data class AharPaperPreset(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val color: Color,
    val hex: String
)

fun builtInAharPaperPresets(): List<AharPaperPreset> = listOf(
    AharPaperPreset("ahar_ivory", "Burnished Ahar Ivory", "ورق آهار عاجي", Color(0xFFF6EBD6), "#F6EBD6"),
    AharPaperPreset("warm_parchment", "Manuscript Parchment", "رقّ مخطوط دافئ", Color(0xFFF2E9DC), "#F2E9DC"),
    AharPaperPreset("studio_navy", "Deep Studio Navy", "كحلي الاستوديو", Color(0xFF191D35), "#191D35"),
    AharPaperPreset("charcoal_slate", "Obsidian Slate", "رمادي ليلي", Color(0xFF14161B), "#14161B")
)


// Apply the same canvas-to-window affine transform to both drawing and hit-testing.
@Composable
private fun DocumentViewport(vm: CanvasViewModel, width: Int, height: Int, content: @Composable () -> Unit) {
    Layout(content = { Box(Modifier.fillMaxSize()) { content() } },
        modifier = Modifier.fillMaxSize().clipToBounds()) { children, bounds ->
        val page = children.single().measure(Constraints.fixed(width, height))
        layout(bounds.maxWidth, bounds.maxHeight) {
            page.placeWithLayer(0, 0) {
                val m = vm.viewMatrix
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = m[4]
                translationY = m[5]
                scaleX = kotlin.math.hypot(m[0], m[1])
                scaleY = if (m[0]*m[3] < m[1]*m[2]) -scaleX else scaleX
                rotationZ = kotlin.math.atan2(m[1], m[0]) * 180f / kotlin.math.PI.toFloat()
                clip = true
            }
        }
    }
}

private fun Context.readPack(uri: Uri): String {
    return requireNotNull(contentResolver.openInputStream(uri)).bufferedReader().use { reader ->
        val block = CharArray(8192)
        val text = StringBuilder()
        while (true) {
            val n = reader.read(block)
            if (n < 0) break
            require(text.length + n <= 1024 * 1024)
            text.append(block, 0, n)
        }
        text.toString()
    }
}

@Composable
fun ProKhatStudioHost(vm: CanvasViewModel, session: CanvasSession, available: Boolean) {
    val context = LocalContext.current
    val ar = LocalConfiguration.current.locales[0].language == "ar"
    val prefsStore = remember { ProKhatPrefsStore(context) }
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var building by remember(session) { mutableStateOf(false) }
    var askSheet by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }
    fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun write(uri: Uri?) {
        val raw = pending ?: return
        pending = null
        if (uri == null) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                        it.write(raw.toByteArray())
                    }
                }.isSuccess
            }
            notice(if (ok) "Saved · تم الحفظ" else "Save failed · تعذّر الحفظ")
        }
    }
    var activeDrawer by remember { mutableStateOf(ProKhatDrawerTab.NONE) }
    val nativeBrushes = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            activeDrawer = ProKhatDrawerTab.NONE
            vm.importBrushes(uri)
            expanded = false
        }
    }
    val svg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/svg+xml"), ::write)
    val pack = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), ::write)
    val firstSets = remember { prefsStore.loadBrushSets() }
    var held by remember { mutableStateOf<Any?>(null) }
    val canvas = remember(vm, session) {
        object : StudioCanvas {
            override fun paintWidthPx() = session.prokhatWidth()

            override fun nibOf() = session.prokhatNibOf()

            override fun libraryBrush() = session.prokhatLibraryBrush()?.let { placeOf(it, vm.brushSets) }

            override fun apply(pen: ArabicCalligraphyBrushUi, widthPx: Float, nibOf: Float?): Boolean {
                val single = CalligraphyBrushSetUi("live", "", "", false, listOf(pen))
                val data = JSONObject(prefsStore.exportBrushSetToJson(single)).getJSONArray("brushes").getJSONObject(0)
                    .put("width", widthPx.toDouble()).put("azimuth", azimuthWeight(pen).toDouble())
                    .put("id", pen.nibId ?: pen.factoryId ?: pen.id)
                nibOf?.let { data.put("nibOf", it.toDouble()) }
                val ok = vm.applyStudioQalam(data.toString())
                if (!ok) notice("Unable to apply pen")
                return ok
            }

            override fun choose(brush: StudioLibraryBrush): Boolean {
                val found = brushAt(brush, vm.brushSets) ?: return false
                vm.select(ToolKind.PAINT)
                vm.chooseBrush(found)
                return true
            }
        }
    }
    val pens = remember(canvas) {
        StudioPenSwitch(canvas, prefsStore, firstSets.firstOrNull()?.brushes?.firstOrNull()
            ?: factoryDefaultArabicBrushes().first())
    }
    // (a tool held down takes another's brush, and another library's may be as this one's: the brush
    // shown stays the same)
    LaunchedEffect(vm.currentBrush, vm.tool, vm.size) { pens.brushChanged() }

    var dockOnLeft by remember { mutableStateOf(prefsStore.loadDockOnLeft()) }
    var customGridPresets by remember { mutableStateOf(prefsStore.loadCustomGridPresets()) }
    var gridLayers by remember { mutableStateOf<List<StackOverlayLayer>>(emptyList()) }
    var selectedGridId by remember { mutableStateOf<String?>(null) }
    var harakatGhosts by remember { mutableStateOf<List<PlacedHarakatGhost>>(emptyList()) }
    var selectedGhostId by remember { mutableStateOf<String?>(null) }


    val brushes = remember { History(StudioBrushes.at(firstSets, pens.pen.id)) }
    var visit by remember { mutableStateOf(0) }
    val (canvasWidthPx, canvasHeightPx) = if (gridLayers.isEmpty() && harakatGhosts.isEmpty()) 0 to 0 else vm.canvasPixels
    val paintWidthPx = remember(vm.size, vm.currentBrush, vm.tool) { session.prokhatWidth() }
    val activeMainBrushSizePx = pens.nibOfPx ?: paintWidthPx
    val harakatSizePx = (activeMainBrushSizePx * 0.38f).coerceAtLeast(3f)
    val papers = remember { builtInAharPaperPresets() }
    var activePaper by remember { mutableStateOf<AharPaperPreset?>(null) }
    val none = ProKhatDrawerTab.NONE
    val drawerAlignment = if (dockOnLeft) Alignment.CenterStart else Alignment.CenterEnd
    val drawerHorizontalPadding = PaddingValues(horizontal = 16.dp, vertical = 86.dp)
    var saving by remember { mutableStateOf<Job?>(null) }
    fun persistBrushes() {
        val updated = brushes.now.sets
        saving?.cancel()
        saving = scope.launch {
            delay(240)
            withContext(Dispatchers.IO) {
                runCatching { prefsStore.saveBrushSets(updated) }.onFailure {
                    withContext(Dispatchers.Main) { notice("Brush set save failed") }
                }
            }
        }
    }
    fun persistAndSetBrushes(updated: List<CalligraphyBrushSetUi>) {
        brushes.change(brushes.now.copy(sets = updated), held)
        persistBrushes()
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val set = withContext(Dispatchers.IO) {
                runCatching { prefsStore.importBrushSetFromJson(context.readPack(uri)) }.getOrNull()
            }
            if (set == null) notice("Invalid ProKhat brush set") else {
                held = null
                persistAndSetBrushes(brushes.now.sets + set)
                notice(set.nameEn)
            }
        }
    }
    val shortcut by rememberUpdatedState<() -> Unit> { pens.toggle(harakatSizePx) }
    DisposableEffect(available, expanded) {
        if (available && expanded) vm.qalamShortcut = { shortcut() }
        onDispose { vm.qalamShortcut = null }
    }
    val guides = remember(gridLayers, activeMainBrushSizePx) {
        syncStackToActiveQalam(gridLayers, activeMainBrushSizePx)
    }
    LaunchedEffect(guides, canvasWidthPx, canvasHeightPx) {
        val magnetic = guides.filter { it.visible && it.snapEnabled }
        session.prokhatSetGuides(if (magnetic.isEmpty()) "" else
            serializeStackToRustJson(magnetic, canvasWidthPx.toFloat(), canvasHeightPx.toFloat()))
    }
    fun saveVector(name: String, generate: () -> String?) {
        scope.launch {
            val text = withContext(Dispatchers.Default) { runCatching { generate() }.getOrNull() }
            if (text == null) notice("Check visible guides · تحقق من الأدلة") else {
                pending = text
                svg.launch(name + ".svg")
            }
        }
    }
    fun export(sheet: Boolean) {
        askSheet = false
        val json = serializeStackToRustJson(guides, canvasWidthPx.toFloat(), canvasHeightPx.toFloat())
        saveVector(if (sheet) "ProKhat-sheet" else "ProKhat-grid") {
            prokhatGridSvg(json, canvasWidthPx.toUInt(), canvasHeightPx.toUInt(), sheet)
        }
    }
    if (askSheet) AlertDialog(onDismissRequest = { askSheet = false },
        title = { Text("SVG · تصدير") },
        confirmButton = { TextButton(onClick = { export(false) }) { Text("Grid · الشبكة") } },
        dismissButton = { TextButton(onClick = { export(true) }) { Text("Spec sheet · المواصفات") } })
    if (building && available) {
        key(session) {
            ShapeEditor(vm, session, guides.filter { it.visible }, customGridPresets) { building = false }
        }
    }
    BackHandler(enabled = available && expanded && !building) {
        if (activeDrawer != none) activeDrawer = none else expanded = false
    }
    val labelBrushes = if (ar) "الأقلام" else "Brushes"
    val labelGrids = if (ar) "الشبكات" else "Grids"
    val labelHarakat = if (ar) "التشكيل" else "Harakat"
    val labelMPencil = "M-Pencil"
    val labelDockFlip = if (ar) "تبديل الجانب" else "Flip dock"
    val labelHarakatMode = "تشكيل"

    Box(Modifier.fillMaxSize()) {
        if (canvasWidthPx in 1..32767 && canvasHeightPx in 1..32767) {
            DocumentViewport(vm, canvasWidthPx, canvasHeightPx) {
                MultiGridCanvasOverlay(guides,
                    selectedGridId.takeIf { available && activeDrawer == ProKhatDrawerTab.GRIDS },
                    { item -> gridLayers = gridLayers.map { if (it.id == item.id) item else it } })
                HarakatCanvasGhostOverlay(harakatGhosts,
                    selectedGhostId.takeIf { available && activeDrawer == ProKhatDrawerTab.HARAKAT },
                    { item -> harakatGhosts = harakatGhosts.map { if (it.instanceId == item.instanceId) item else it } })
            }
        }
        if (!available) return@Box
        if (!expanded) {
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = { expanded = true }, colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xEE191D35), contentColor = Color(0xFFF6EBD6))) {
                Text("ProKhat  ·  خط", fontWeight = FontWeight.SemiBold)
            }
            FilledTonalButton(onClick = { expanded = true; activeDrawer = ProKhatDrawerTab.GRIDS }) {
                Text("Grids  ·  الشبكات")
            }
            }
            return@Box
        }
        // 4. Floating Studio Action Pill (Bottom-Center, clears top notch & side sliders)
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding().padding(bottom = 8.dp),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xEE191D35),
            tonalElevation = 10.dp
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioPillTab("×", false) { activeDrawer = none; expanded = false }
                // One-Tap Main Qalam <-> Harakat Qalam Switcher
                FilledTonalButton(
                    onClick = { pens.toggle(harakatSizePx) },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (pens.harakat) Color(0xFFDF8856) else Color(0xFF28304C),
                        contentColor = if (pens.harakat) Color(0xFF191D35) else Color(0xFFF6EBD6)
                    )
                ) {
                    Text(
                        text = if (pens.harakat) penLabel(labelHarakatMode, paintWidthPx)
                        else penLabel(pens.pen.nameAr, activeMainBrushSizePx),
                        fontWeight = FontWeight.SemiBold
                    )
                }

                StudioPillTab(labelBrushes, activeDrawer == ProKhatDrawerTab.BRUSHES) {
                    activeDrawer = if (activeDrawer == ProKhatDrawerTab.BRUSHES) ProKhatDrawerTab.NONE else ProKhatDrawerTab.BRUSHES
                }
                StudioPillTab("$labelGrids (${gridLayers.count { it.visible }})", activeDrawer == ProKhatDrawerTab.GRIDS) {
                    activeDrawer = if (activeDrawer == ProKhatDrawerTab.GRIDS) ProKhatDrawerTab.NONE else ProKhatDrawerTab.GRIDS
                }
                StudioPillTab("Shape Builder", building) { building = true }
                StudioPillTab(labelHarakat, activeDrawer == ProKhatDrawerTab.HARAKAT) {
                    activeDrawer = if (activeDrawer == ProKhatDrawerTab.HARAKAT) ProKhatDrawerTab.NONE else ProKhatDrawerTab.HARAKAT
                }
                StudioPillTab(labelMPencil, activeDrawer == ProKhatDrawerTab.MPENCIL) {
                    activeDrawer = if (activeDrawer == ProKhatDrawerTab.MPENCIL) ProKhatDrawerTab.NONE else ProKhatDrawerTab.MPENCIL
                }

                // Left/Right RTL Dock Flip Button
                TextButton(
                    onClick = {
                        dockOnLeft = !dockOnLeft
                        prefsStore.saveDockOnLeft(dockOnLeft)
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text(
                        text = if (dockOnLeft) "⇤ $labelDockFlip" else "$labelDockFlip ⇥",
                        color = Color(0xFF9AA2B4),
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                // Quick Ahar Paper Swatches
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    papers.forEach { paper ->
                        val selected = paper.id == activePaper?.id
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(paper.color)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color(0xFFDF8856) else Color(0xFF6B748B),
                                    shape = CircleShape
                                )
                                .clickable {
                                    activePaper = paper
                                    vm.setBackgroundRgb(paper.color.toArgb() and 0xffffff, true)
                                }
                        )
                    }
                }
            }
        }


        when (activeDrawer) {
            ProKhatDrawerTab.NONE -> Unit
            ProKhatDrawerTab.BRUSHES -> Surface(Modifier.align(Alignment.Center)
                // clear of the size and opacity sliders, whichever side they are on
                .padding(vertical = 86.dp, horizontal = Pc.sideBarShown + 6.dp).fillMaxSize(),
                color = Color(0xFF14161B), shape = RoundedCornerShape(18.dp)) {
                Column {
                    val pen = brushes.now.shown
                    BrushStudioBar(pen?.nameAr.orEmpty(), brushes.canUndo, brushes.canRedo, canApply = pen != null,
                        onBack = { activeDrawer = none },
                        onUndo = { brushes.undo(); visit++; persistBrushes() },
                        onRedo = { brushes.redo(); visit++; persistBrushes() },
                        onImport = { nativeBrushes.launch(arrayOf("*/*")) },
                        onApply = { if (pen != null && pens.apply(pen)) activeDrawer = none })
                    ArabicCalligraphyBrushStudioScreen(brushes.now.sets, brushes.now.pen, ::persistAndSetBrushes,
                        { set, shown -> brushes.amend(brushes.now.copy(set = set, pen = shown)) },
                        { set ->
                            pending = prefsStore.exportBrushSetToJson(set)
                            pack.launch("ProKhat-brushes.json")
                        },
                        { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
                        onHold = { held = it; if (it == null) brushes.settle() },
                        activeSetId = brushes.now.set, visit = visit)
                }
            }
            ProKhatDrawerTab.GRIDS -> {
                Box(
                    modifier = Modifier
                        .align(drawerAlignment)
                        .padding(drawerHorizontalPadding)
                ) {
                    GridOverlayStackPanel(
                        layers = guides,
                        selectedLayerId = selectedGridId,
                        customPresets = customGridPresets,
                        onLayersChange = { gridLayers = it.take(64) },
                        onSelectLayer = { selectedGridId = it },
                        onSavePreset = { name, stack ->
                            val updated = customGridPresets.filterNot { it.name == name } + StackPresetEntry(name, stack)
                            customGridPresets = updated
                            scope.launch(Dispatchers.IO) { runCatching { prefsStore.saveCustomGridPresets(updated) } }
                        },
                        onExportStackSvg = { askSheet = true },
                        onBuildShapes = { building = true }
                    )
                }
            }
            ProKhatDrawerTab.HARAKAT -> {
                Box(
                    modifier = Modifier
                        .align(drawerAlignment)
                        .padding(drawerHorizontalPadding)
                ) {
                    HarakatGuidePanel(
                        activeMainQalamPx = activeMainBrushSizePx,
                        placedGhosts = harakatGhosts,
                        onPlaceGhostGuide = { ghost ->
                            harakatGhosts = harakatGhosts + ghost
                            selectedGhostId = ghost.instanceId
                        },
                        onClearGhosts = {
                            harakatGhosts = emptyList()
                            selectedGhostId = null
                        },
                        onSwitchToMatchedHarakatBrush = pens::useHarakat,
                        onExportHarakatSvg = { mark ->
                            saveVector(mark.id) { prokhatMarkSvg(mark.id, activeMainBrushSizePx) }
                        }
                    )
                }
            }
            ProKhatDrawerTab.MPENCIL -> {
                Box(
                    modifier = Modifier
                        .align(drawerAlignment)
                        .widthIn(min = 380.dp, max = 480.dp)
                        .fillMaxHeight(0.80f)
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    MPencilPreferencesScreen(
                        prefs = vm.studioPrefs,
                        onPrefsChange = { updated ->
                            vm.studioPrefs = updated
                            prefsStore.saveMPencilPrefs(updated)
                        }
                    )
                }
            }
        }

    }
}

/** A pen's name and width in that order. The name stands apart (U+2068, U+2069), or Arabic would carry the number to its own left. */
internal fun penLabel(name: String, px: Float) = "\u200E\u2068$name\u2069 · ${px.roundToInt()} px"

@Composable
private fun StudioPillTab(label: String, active: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(
            contentColor = if (active) Color(0xFFDF8856) else Color(0xFFF6EBD6)
        )
    ) {
        Text(label, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}
