package com.prokhat.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.LayoutBar
import io.github.artcraftandroid.procraft.core.ToolKind
import io.github.artcraftandroid.procraft.core.prokhatGridSvg
import io.github.artcraftandroid.procraft.launchOrTell
import io.github.artcraftandroid.procraft.ui.Pc
import kotlinx.coroutines.*
import org.json.JSONObject
import com.prokhat.store.ProKhatPrefsStore
import com.prokhat.store.StudioGuides
import com.prokhat.store.studioWrites
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.hypot
import kotlin.math.pow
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
private fun DocumentViewport(vm: CanvasViewModel, width: Int, height: Int, past: Boolean = false, content: @Composable () -> Unit) {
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
                clip = !past
            }
        }
    }
}

/** Whether the size and opacity sliders stand against that side now, where Edit layout may have moved them. */
private fun CanvasViewModel.sideBarStands(onLeft: Boolean): Boolean {
    if (!showSideBar || barCollapsed(LayoutBar.SIDE_BAR) != null) return false
    if (barMoved(LayoutBar.SIDE_BAR) == null) return rightHanded != onLeft
    val sides = barTouching(LayoutBar.SIDE_BAR) ?: return false
    return if (onLeft) sides.left else sides.right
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
    // the mark Shape Builder opens with, if it was opened from one
    var shapeStart by remember(session) { mutableStateOf<List<List<Vertex>>?>(null) }
    var askSheet by remember { mutableStateOf(false) }
    // the file with what is to be saved while the system's picker is open, which may outlast this screen
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun write(uri: Uri?) {
        val waiting = pending?.let(::File)
        pending = null
        if (uri == null) {
            waiting?.delete()
            return
        }
        scope.launch {
            if (waiting?.isFile != true) {
                notice("Nothing was saved, export again · لم يُحفظ شيء، أعد التصدير")
                // the empty file the picker has just made
                withContext(Dispatchers.IO) {
                    runCatching {
                        val made = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
                        if (made == 0L) DocumentsContract.deleteDocument(context.contentResolver, uri)
                    }
                }
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
                        waiting.inputStream().use { it.copyTo(out) }
                    }
                }.isSuccess.also { waiting.delete() }
            }
            notice(if (ok) "Saved · تم الحفظ" else "Save failed · تعذّر الحفظ")
        }
    }
    fun saveAs(name: String, picker: ActivityResultLauncher<String>, text: String) {
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    // (what is left in this folder is cleared at a later start)
                    val folder = File(context.cacheDir, "exports").apply { mkdirs() }
                    File.createTempFile("prokhat", null, folder).apply { writeText(text) }
                }.getOrNull()
            }
            if (file == null) {
                notice("Save failed · تعذّر الحفظ")
                return@launch
            }
            pending = file.path
            if (!picker.launchOrTell(name, context)) {
                pending = null
                file.delete()
            }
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
    // the pens as the studio opened, until it is left
    var opened by remember { mutableStateOf<List<ArabicCalligraphyBrushUi>?>(null) }
    fun penData(pen: ArabicCalligraphyBrushUi, widthPx: Float): JSONObject {
        val single = CalligraphyBrushSetUi("live", "", "", false, listOf(pen))
        return JSONObject(prefsStore.exportBrushSetToJson(single)).getJSONArray("brushes").getJSONObject(0)
            .put("width", widthPx.toDouble()).put("azimuth", azimuthWeight(pen).toDouble())
            .put("id", pen.nibId ?: pen.factoryId ?: pen.id)
    }
    val canvas = remember(vm, session) {
        object : StudioCanvas {
            override fun paintWidthPx() = session.prokhatWidth()

            override fun nibOf() = session.prokhatNibOf()

            override fun libraryBrush() = session.prokhatLibraryBrush()?.let { placeOf(it, vm.brushSets) }

            override fun apply(pen: ArabicCalligraphyBrushUi, widthPx: Float, nibOf: Float?): Boolean {
                val data = penData(pen, widthPx)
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
    val screen = LocalDensity.current.density
    val padInk: PadInk = remember(vm, session, screen) {
        { pen, strokes, size, aside, head ->
            withContext(Dispatchers.Default) {
                val gamma = vm.studioPrefs.pressureGamma
                val written = if (gamma == 1f) strokes else strokes.map { stroke ->
                    if (!stroke.pen) stroke
                    else stroke.copy(samples = stroke.samples.map { it.copy(pressure = it.pressure.pow(gamma)) })
                }
                val nib = padNib(pen, screen).first.getDistance() * 2f
                // (the artwork may be closed meanwhile)
                runCatching {
                    session.prokhatPad(penData(pen, nib).toString(), written, size.width.toUInt(), size.height.toUInt(), aside, head)
                }.getOrNull()?.let { t ->
                    val bitmap = Bitmap.createBitmap(t.width.toInt(), t.height.toInt(), Bitmap.Config.ARGB_8888)
                    bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(t.rgba))
                    bitmap.asImageBitmap()
                }
            }
        }
    }
    // (a tool held down takes another's brush, and another library's may be as this one's: the brush
    // shown stays the same)
    LaunchedEffect(vm.currentBrush, vm.tool, vm.size) { pens.brushChanged() }

    var dockOnLeft by remember { mutableStateOf(prefsStore.loadDockOnLeft()) }
    var customGridPresets by remember { mutableStateOf(prefsStore.loadCustomGridPresets()) }
    fun persistGridPresets(updated: List<StackPresetEntry>) {
        customGridPresets = updated
        studioWrites.launch {
            if (runCatching { prefsStore.saveCustomGridPresets(updated) }.isFailure) {
                withContext(Dispatchers.Main) { notice("Save failed · تعذّر الحفظ") }
            }
        }
    }
    val grids = remember { History(emptyList<StackOverlayLayer>()) }
    val gridLayers = grids.now
    // the slider being dragged in the grids' panel
    var heldGrid by remember { mutableStateOf<Any?>(null) }
    var selectedGridId by remember { mutableStateOf<String?>(null) }
    var harakatGhosts by remember { mutableStateOf<List<PlacedHarakatGhost>>(emptyList()) }
    var selectedGhostId by remember { mutableStateOf<String?>(null) }
    // counts the taps on guides: one on the guide already selected shows its mark again
    var guideTaps by rememberSaveable { mutableStateOf(0) }
    var addingMark by remember { mutableStateOf(false) }
    // the layer of the mark last added, and the guide it took the place of
    var usedGuide by remember { mutableStateOf<Pair<ULong, PlacedHarakatGhost>?>(null) }
    // the panel is away while a mark is transformed: it comes back as it was
    val drawers = rememberSaveableStateHolder()


    val brushes = remember { History(StudioBrushes.at(firstSets, pens.pen.id)) }
    var visit by remember { mutableStateOf(0) }
    val (canvasWidthPx, canvasHeightPx) = if (gridLayers.isEmpty() && harakatGhosts.isEmpty()) 0 to 0 else vm.canvasPixels
    val pageSize = Size(canvasWidthPx.toFloat(), canvasHeightPx.toFloat())
    val paintWidthPx = remember(vm.size, vm.currentBrush, vm.tool) { session.prokhatWidth() }
    val activeMainBrushSizePx = pens.nibOfPx ?: paintWidthPx
    // the library's brush in hand, if it isn't one of the studio's pens
    val libraryBrush = remember(vm.size, vm.currentBrush, vm.tool, pens.pen, pens.nibOfPx) { canvas.libraryBrush()?.brush }
    val harakatSizePx = (activeMainBrushSizePx * 0.38f).coerceAtLeast(3f)
    val papers = remember { builtInAharPaperPresets() }
    var activePaper by remember { mutableStateOf<AharPaperPreset?>(null) }
    val folder = remember { vm.artworkFolder() }
    // as the artwork's folder has them, once read
    var keptGuides by remember { mutableStateOf<StudioGuides?>(null) }
    fun laid() = StudioGuides(grids.now, selectedGridId, harakatGhosts, selectedGhostId, activePaper?.id)
    fun keepGuides() {
        val before = keptGuides
        val now = laid()
        if (folder == null || before == null || now == before) return
        keptGuides = now
        studioWrites.launch {
            if (runCatching { prefsStore.saveGuides(folder, now) }.isFailure) withContext(Dispatchers.Main) {
                // tried again with the next change
                if (keptGuides === now) keptGuides = before
                notice("Guides not saved · تعذّر حفظ الأدلة")
            }
        }
    }
    LaunchedEffect(Unit) {
        val read = folder?.let { at ->
            studioWrites.async { prefsStore.loadGuides(at) { harakatCatalog(context.assets) } }.await()
        } ?: StudioGuides()
        // over them, whatever was laid while they were read
        grids.amend(read.layers + grids.now)
        harakatGhosts = read.ghosts + harakatGhosts
        selectedGridId = selectedGridId ?: read.layer
        selectedGhostId = selectedGhostId ?: read.ghost
        activePaper = activePaper ?: papers.firstOrNull { it.id == read.paper }
        keptGuides = read
    }
    LaunchedEffect(laid()) {
        delay(800)
        keepGuides()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keepGuides() }
    DisposableEffect(Unit) { onDispose { keepGuides() } }
    val none = ProKhatDrawerTab.NONE
    /** The studio left some way other than Apply: a pen changed there is what is written with. */
    fun leaveStudio() {
        val before = opened ?: return
        opened = null
        if (vm.session !== session) return
        val all = brushes.now.sets.flatMap { it.brushes }
        // the pen shown, or the one in hand if another is only looked at
        val taken = listOfNotNull(brushes.now.shown, all.firstOrNull { it.id == pens.pen.id }).distinctBy { it.id }
            .firstOrNull { pen -> pens.left(pen, before.firstOrNull { it.id == pen.id }) } ?: return
        notice("${taken.nameEn} is in hand · القلم الآن ${taken.nameAr}")
    }
    val studioOpen = expanded && activeDrawer == ProKhatDrawerTab.BRUSHES
    LaunchedEffect(studioOpen) {
        if (studioOpen) opened = opened ?: brushes.now.sets.flatMap { it.brushes } else leaveStudio()
    }
    // (the gallery's button closes the artwork with the studio open)
    val leave by rememberUpdatedState(::leaveStudio)
    DisposableEffect(vm, session) {
        vm.beforeClosing = { leave() }
        onDispose { vm.beforeClosing = null }
    }
    val drawerAlignment = if (dockOnLeft) Alignment.CenterStart else Alignment.CenterEnd
    // Animation Assist's timeline is 96 tall and 25 up from the bottom: the buttons and the dock go over it
    val overTimeline = if (vm.animation != null) 121.dp else 0.dp
    val besideBar = if (vm.sideBarStands(onLeft = dockOnLeft)) Pc.sideBarShown + 6.dp else 16.dp
    val drawerPadding = PaddingValues(start = if (dockOnLeft) besideBar else 16.dp, top = 86.dp,
        end = if (dockOnLeft) 16.dp else besideBar, bottom = 86.dp + overTimeline)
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
                // (brought in, not changed here)
                opened = opened?.plus(set.brushes)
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
                saveAs(name + ".svg", svg, text)
            }
        }
    }
    val clearMark = with(LocalDensity.current) { CLEAR_MARK_DP.dp.toPx() }
    fun clearPx(): Float {
        val (w, h) = vm.canvasSize()
        val middle = vm.windowSize / 2f
        return clearMarkPx(vm.windowToCanvas(middle), vm.windowToCanvas(middle + Offset(clearMark, 0f)), w, h)
    }
    // where the harakat's panel is on the window, while it is there
    var panelAt by remember { mutableStateOf<Rect?>(null) }
    fun onWindow(p: Offset): Offset {
        val m = vm.viewMatrix
        return Offset(m[0] * p.x + m[2] * p.y + m[4], m[1] * p.x + m[3] * p.y + m[5])
    }
    fun inSight(guide: PlacedHarakatGhost): Boolean {
        val (w, h) = vm.canvasSize()
        return Rect(0f, 0f, vm.windowSize.x, vm.windowSize.y).contains(onWindow(Offset(guide.xFraction * w, guide.yFraction * h)))
    }
    /** Whether the panel would hide a mark laid at [place]: it lies over some of it, or over the middle of an upright window. */
    fun underPanel(place: MarkPlace): Boolean {
        val m = vm.viewMatrix
        val reach = place.side / 2 * hypot(m[0], m[1])
        val panel = panelAt ?: return false
        return panel.contains(vm.windowSize / 2f) || panel.overlaps(Rect(onWindow(place.centre), reach))
    }
    fun guideFor(mark: Haraka) = harakatGhosts.guideFor(mark, selectedGhostId, ::inSight)
    /** Lays [guide] on the part of the page the panel leaves open: upright it was laid under the panel. */
    fun layGuide(guide: PlacedHarakatGhost) {
        val (w, h) = vm.canvasSize()
        if (w < 1 || h < 1) return
        val corners = listOf(Offset.Zero, Offset(w.toFloat(), 0f), Offset(0f, h.toFloat()), Offset(w.toFloat(), h.toFloat())).map(::onWindow)
        val page = Rect(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
        // (room for the guide and its handle)
        val open = openMiddle(vm.windowSize.x, vm.windowSize.y, page, panelAt, clearMark * 1.4f)
        val laid = guide.placedAt(vm.windowToCanvas(open) ?: Offset(w / 2f, h / 2f), w.toFloat(), h.toFloat(), harakatGhosts)
        harakatGhosts = harakatGhosts + laid
        selectedGhostId = laid.instanceId
    }
    fun placeOf(mark: Haraka, guide: PlacedHarakatGhost?): MarkPlace {
        val (w, h) = vm.canvasSize()
        return mark.place(guide, vm.windowToCanvas(vm.windowSize / 2f), activeMainBrushSizePx, w, h, clearPx())
    }
    fun addToCanvas(mark: Haraka) {
        if (addingMark) return
        addingMark = true
        val guide = guideFor(mark)
        val place = placeOf(mark, guide)
        val rgb = vm.colorRgb()
        // on a model the mark goes to the middle of the window, its guide's place unused
        val flat = !vm.modelOpen || vm.modelFlat
        scope.launch {
            try {
                val picture = withContext(Dispatchers.Default) { runCatching { mark.picture(rgb, place) }.getOrNull() }
                if (vm.session !== session) return@launch
                if (picture == null) notice("Couldn't add the mark · تعذّرت إضافة الحركة")
                else if (vm.insertShape(picture.image, picture.x, picture.y, if (ar) mark.nameAr else mark.nameEn)) {
                    // the panel came back over the mark once it was placed
                    if (!flat || underPanel(place)) activeDrawer = ProKhatDrawerTab.NONE
                    if (flat) notice("Added on its own layer. Drag a corner or pinch to size it · أُضيفت في طبقة مستقلة، اسحب الزاوية لتكبيرها")
                    if (guide != null && flat) {
                        // the mark is where its guide was
                        usedGuide = vm.layers.firstOrNull { it.current }?.let { it.id to guide }
                        harakatGhosts = harakatGhosts.filterNot { it.instanceId == guide.instanceId }
                        if (selectedGhostId == guide.instanceId) selectedGhostId = null
                    }
                }
            } finally {
                addingMark = false
            }
        }
    }
    // the mark's adding undone, its guide is back where it was
    LaunchedEffect(vm.layers) {
        val (layer, guide) = usedGuide ?: return@LaunchedEffect
        if (vm.layers.any { it.id == layer }) return@LaunchedEffect
        usedGuide = null
        if (vm.canRedo && harakatGhosts.none { it.instanceId == guide.instanceId }) {
            harakatGhosts = harakatGhosts + guide
            selectedGhostId = guide.instanceId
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
            ShapeEditor(vm, session, guides.filter { it.visible }, customGridPresets,
                close = { building = false; shapeStart = null }, start = shapeStart)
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
            DocumentViewport(vm, canvasWidthPx, canvasHeightPx, past = guides.bleedsPast(pageSize)) {
                MultiGridCanvasOverlay(guides,
                    selectedGridId.takeIf { available && activeDrawer == ProKhatDrawerTab.GRIDS },
                    // (a hidden background shows what is round the canvas)
                    if (vm.background.visible) Color(vm.backgroundRgb() or 0xff000000.toInt()) else Pc.Surround,
                    { item -> grids.change(grids.now.map { if (it.id == item.id) item else it }, item.id) },
                    { grids.settle() })
                val placing = available && activeDrawer == ProKhatDrawerTab.HARAKAT
                val finger = with(LocalDensity.current) { 16.dp.toPx() }
                HarakatCanvasGhostOverlay(harakatGhosts,
                    selectedGhostId.takeIf { placing },
                    { item -> harakatGhosts = harakatGhosts.map { if (it.instanceId == item.instanceId) item else it } },
                    onSelectGhost = if (placing) ({ selectedGhostId = it; guideTaps++ }) else null,
                    tapReach = { finger / kotlin.math.hypot(vm.viewMatrix[0], vm.viewMatrix[1]) })
            }
        }
        if (!available) return@Box
        if (!expanded) {
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp + overTimeline),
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
                .navigationBarsPadding().padding(bottom = 8.dp + overTimeline),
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
                        else penLabel(libraryBrush ?: pens.pen.nameAr, activeMainBrushSizePx),
                        fontWeight = FontWeight.SemiBold
                    )
                }

                StudioPillTab(labelBrushes, activeDrawer == ProKhatDrawerTab.BRUSHES) {
                    activeDrawer = if (activeDrawer == ProKhatDrawerTab.BRUSHES) ProKhatDrawerTab.NONE else ProKhatDrawerTab.BRUSHES
                }
                StudioPillTab("$labelGrids (${gridLayers.count { it.visible }})", activeDrawer == ProKhatDrawerTab.GRIDS) {
                    activeDrawer = if (activeDrawer == ProKhatDrawerTab.GRIDS) ProKhatDrawerTab.NONE else ProKhatDrawerTab.GRIDS
                }
                StudioPillTab("Shape Builder", building) { shapeStart = null; building = true }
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
                        val selected = vm.background.visible && vm.backgroundRgb() == (paper.color.toArgb() and 0xffffff)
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
                .padding(vertical = 86.dp, horizontal = Pc.sideBarShown + 6.dp).padding(bottom = overTimeline).fillMaxSize(),
                color = Color(0xFF14161B), shape = RoundedCornerShape(18.dp)) {
                Column {
                    val pen = brushes.now.shown
                    BrushStudioBar(pen?.nameAr.orEmpty(), brushes.canUndo, brushes.canRedo, canApply = pen != null,
                        onBack = { activeDrawer = none },
                        onUndo = { brushes.undo(); visit++; persistBrushes() },
                        onRedo = { brushes.redo(); visit++; persistBrushes() },
                        onImport = { nativeBrushes.launchOrTell(arrayOf("*/*"), context) },
                        onApply = { if (pen != null && pens.apply(pen)) { opened = null; activeDrawer = none } })
                    ArabicCalligraphyBrushStudioScreen(brushes.now.sets, brushes.now.pen, ::persistAndSetBrushes,
                        { set, shown -> brushes.amend(brushes.now.copy(set = set, pen = shown)) },
                        { set -> saveAs("ProKhat-brushes.json", pack, prefsStore.exportBrushSetToJson(set)) },
                        { open.launchOrTell(arrayOf("application/json", "application/octet-stream", "text/plain"), context) },
                        onHold = { held = it; if (it == null) brushes.settle() },
                        activeSetId = brushes.now.set, visit = visit, padInk = padInk)
                }
            }
            ProKhatDrawerTab.GRIDS -> {
                Box(
                    modifier = Modifier
                        .align(drawerAlignment)
                        .padding(drawerPadding)
                ) {
                    GridOverlayStackPanel(
                        layers = guides,
                        selectedLayerId = selectedGridId,
                        customPresets = customGridPresets,
                        onLayersChange = { grids.change(it.take(64), heldGrid) },
                        onSelectLayer = { selectedGridId = it },
                        onSavePreset = { name, stack ->
                            persistGridPresets(customGridPresets.filterNot { it.name == name } + StackPresetEntry(name, stack))
                        },
                        onDeletePreset = { persistGridPresets(customGridPresets - it) },
                        onExportStackSvg = { askSheet = true },
                        onBuildShapes = { shapeStart = null; building = true },
                        canUndo = grids.canUndo,
                        canRedo = grids.canRedo,
                        onUndo = { grids.undo() },
                        onRedo = { grids.redo() },
                        onHold = { heldGrid = it; if (it == null) grids.settle() },
                        page = pageSize
                    )
                }
            }
            ProKhatDrawerTab.HARAKAT -> {
                Box(
                    modifier = Modifier
                        .align(drawerAlignment)
                        .padding(drawerPadding)
                        .onGloballyPositioned { panelAt = it.boundsInParent() }
                ) {
                    drawers.SaveableStateProvider("harakat") { HarakatGuidePanel(
                        activeMainQalamPx = activeMainBrushSizePx,
                        placedGhosts = harakatGhosts,
                        onPlaceGhostGuide = ::layGuide,
                        onClearGhosts = {
                            harakatGhosts = emptyList()
                            selectedGhostId = null
                        },
                        onSwitchToMatchedHarakatBrush = pens::useHarakat,
                        onExportHarakatSvg = { mark ->
                            saveVector(mark.id) { mark.svg() }
                        },
                        onAddToCanvas = ::addToCanvas,
                        onEditAsShape = { mark ->
                            val place = placeOf(mark, guideFor(mark))
                            shapeStart = mark.rings(place.centre, place.side, place.degrees)
                            building = true
                        },
                        selectedGhost = harakatGhosts.firstOrNull { it.instanceId == selectedGhostId },
                        onDuplicateGhost = { ghost ->
                            val copy = ghost.another(canvasWidthPx.toFloat(), canvasHeightPx.toFloat())
                            harakatGhosts = harakatGhosts + copy
                            selectedGhostId = copy.instanceId
                        },
                        onDeleteGhost = { ghost ->
                            harakatGhosts = harakatGhosts.filterNot { it.instanceId == ghost.instanceId }
                            selectedGhostId = null
                        },
                        onChangeGhost = { ghost ->
                            harakatGhosts = harakatGhosts.map { if (it.instanceId == ghost.instanceId) ghost else it }
                        },
                        guideMostPx = vm.canvasSize().let { (w, h) -> guideMost(w.toFloat(), h.toFloat()) },
                        guideTaps = guideTaps,
                        clearPx = ::clearPx
                    ) }
                }
            }
            ProKhatDrawerTab.MPENCIL -> {
                Box(
                    modifier = Modifier
                        .align(drawerAlignment)
                        .padding(start = if (dockOnLeft) besideBar else 16.dp, end = if (dockOnLeft) 16.dp else besideBar,
                            bottom = overTimeline)
                        .widthIn(min = 348.dp, max = 448.dp)
                        .fillMaxHeight(0.80f)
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
