package com.prokhat.store

import android.content.Context
import android.util.AtomicFile
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.prokhat.input.StylusAction
import com.prokhat.ui.ArabicCalligraphyBrushUi
import com.prokhat.ui.CalligraphyBrushSetUi
import com.prokhat.ui.FACTORY_ARABIC_SET_ID
import com.prokhat.ui.GridOverlayType
import com.prokhat.ui.Haraka
import com.prokhat.ui.MPencilPrefs
import com.prokhat.ui.PlacedHarakatGhost
import com.prokhat.ui.QalamAngleMode
import com.prokhat.ui.StackOverlayLayer
import com.prokhat.ui.StackPresetEntry
import com.prokhat.ui.StudioLibraryBrush
import com.prokhat.ui.StudioPenInUse
import com.prokhat.ui.defaultCalligraphyBrushSets
import com.prokhat.ui.factoryDefaultArabicBrushes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** What the studio keeps, written one at a time and in order, to its end though the artwork or the window goes. */
internal val studioWrites = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

/** What the studio lays over one artwork: the grids and trace guides, the selected one of each, and its paper. */
internal data class StudioGuides(
    val layers: List<StackOverlayLayer> = emptyList(),
    val layer: String? = null,
    val ghosts: List<PlacedHarakatGhost> = emptyList(),
    val ghost: String? = null,
    val paper: String? = null
)

/**
 * Complete offline zero-GMS persistence for ProKhat on HarmonyOS:
 *  - Custom & modified Arabic Calligraphy brush sets (`filesDir/prokhat/brush_sets_ui.json`)
 *  - Portable single-set `.prokhat-brushes.json` serializer/deserializer for SAF pack sharing
 *  - Native Rust brush library path (`filesDir/prokhat/brushes.json`)
 *  - Custom saved grid overlay stack presets (`filesDir/prokhat/grid_presets.json`)
 *  - An artwork's own grids, trace guides and paper (`prokhat-guides.json` in the artwork's folder)
 *  - M-Pencil pressure gamma, palm guard, side gestures, Ahar paper ground, & RTL dock side
 */
class ProKhatPrefsStore(context: Context) {

    private val prefs = context.getSharedPreferences("prokhat_studio_prefs", Context.MODE_PRIVATE)
    private val dataDir = File(context.filesDir, "prokhat").apply { mkdirs() }

    val brushLibraryFilePath: String
        get() = File(dataDir, "brushes.json").absolutePath

    private val uiBrushSetsFile: File
        get() = File(dataDir, "brush_sets_ui.json")

    private val gridPresetsFile: File
        get() = File(dataDir, "grid_presets.json")

    fun loadMPencilPrefs(): MPencilPrefs = MPencilPrefs(
        pressureGamma = prefs.getFloat("mpencil_gamma", 1.0f),
        palmRejectionMs = prefs.getLong("mpencil_palm_ms", 250L),
        stylusOnlyDraw = if (prefs.contains("mpencil_stylus_only")) prefs.getBoolean("mpencil_stylus_only", true) else null,
        showHoverCursor = prefs.getBoolean("mpencil_hover", true),
        lock144Hz = prefs.getBoolean("display_lock_144hz", true),
        doubleTapAction = parseStylusAction(prefs.getString("mpencil_double_tap", null), StylusAction.TOGGLE_HARAKAT_QALAM),
        secondaryAction = parseStylusAction(prefs.getString("mpencil_secondary", null), StylusAction.OPEN_QUICK_MENU),
        penSeen = prefs.getBoolean("mpencil_seen", false)
    )

    fun saveMPencilPrefs(p: MPencilPrefs) {
        prefs.edit()
            .putFloat("mpencil_gamma", p.pressureGamma)
            .putLong("mpencil_palm_ms", p.palmRejectionMs)
            // (only once chosen: the other settings are saved with it)
            .apply { p.stylusOnlyDraw?.let { putBoolean("mpencil_stylus_only", it) } }
            .putBoolean("mpencil_seen", p.penSeen)
            .putBoolean("mpencil_hover", p.showHoverCursor)
            .putBoolean("display_lock_144hz", p.lock144Hz)
            .putString("mpencil_double_tap", p.doubleTapAction.name)
            .putString("mpencil_secondary", p.secondaryAction.name)
            .apply()
    }

    fun loadPaperPresetId(): String = prefs.getString("canvas_paper_id", "ahar_ivory") ?: "ahar_ivory"

    fun savePaperPresetId(id: String) {
        prefs.edit().putString("canvas_paper_id", id).apply()
    }

    /** Defaults to `true` (left-docked drawers) to stay clear of a right-handed Arabic writer's palm. */
    fun loadDockOnLeft(): Boolean = prefs.getBoolean("studio_dock_on_left", true)

    fun saveDockOnLeft(dockOnLeft: Boolean) {
        prefs.edit().putBoolean("studio_dock_on_left", dockOnLeft).apply()
    }

    // --- Arabic Calligraphy Brush Sets Persistence & Portable Pack Sharing ---

    fun loadBrushSets(): List<CalligraphyBrushSetUi> {
        if (!uiBrushSetsFile.exists()) return defaultCalligraphyBrushSets()
        val parsed = runCatching {
            val arr = JSONArray(uiBrushSetsFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    decodeBrushSet(arr.getJSONObject(i))?.let(::add)
                }
            }
        }.getOrDefault(emptyList())

        if (parsed.isEmpty()) return defaultCalligraphyBrushSets()
        // Always ensure the built-in Arabic Calligraphy set exists
        return if (parsed.any { it.id == FACTORY_ARABIC_SET_ID }) {
            parsed.map { set ->
                if (set.id != FACTORY_ARABIC_SET_ID) set else {
                    val existing = set.brushes.map { it.id }.toSet()
                    set.copy(nameEn = "Arabic & Farsi", nameAr = "الخط العربي والفارسي",
                        brushes = set.brushes + factoryDefaultArabicBrushes().filterNot { it.id in existing })
                }
            }
        } else {
            defaultCalligraphyBrushSets() + parsed
        }
    }

    @Synchronized
    fun saveBrushSets(sets: List<CalligraphyBrushSetUi>) {
        val arr = JSONArray()
        sets.forEach { arr.put(encodeBrushSet(it)) }
        val tmp = File(dataDir, "brush_sets_ui.json.tmp")
        tmp.writeText(arr.toString(2), Charsets.UTF_8)
        check(tmp.renameTo(uiBrushSetsFile))
    }

    /** The pen last put on the canvas, which the canvas itself keeps between artworks. */
    fun saveStudioPen(p: StudioPenInUse) {
        val o = JSONObject()
            .put("pen", encodeBrushSet(CalligraphyBrushSetUi("live", "", "", false, listOf(p.pen))))
        p.library?.let {
            o.put("librarySet", it.set).put("librarySetNth", it.setNth)
                .put("libraryBrush", it.brush).put("libraryIndex", it.index)
                .put("libraryWidth", p.libraryWidthPx.toDouble())
        }
        prefs.edit().putString("studio_pen_in_use", o.toString()).apply()
    }

    fun loadStudioPen(): StudioPenInUse? = runCatching {
        val o = JSONObject(prefs.getString("studio_pen_in_use", null) ?: return null)
        StudioPenInUse(
            pen = requireNotNull(decodeBrushSet(o.getJSONObject("pen"))).brushes.single(),
            library = if (!o.has("libraryBrush")) null else
                StudioLibraryBrush(o.getString("librarySet"), o.getInt("librarySetNth"),
                    o.getString("libraryBrush"), o.getInt("libraryIndex")),
            libraryWidthPx = o.optDouble("libraryWidth", 0.0).toFloat()
        )
    }.getOrNull()

    fun exportBrushSetToJson(set: CalligraphyBrushSetUi): String =
        encodeBrushSet(set).toString(2)

    fun importBrushSetFromJson(rawJson: String): CalligraphyBrushSetUi? = runCatching {
        val decoded = decodeBrushSet(JSONObject(rawJson)) ?: return@runCatching null
        require(decoded.brushes.size in 1..128)
        decoded.copy(
            id = "custom_set_${UUID.randomUUID().toString().take(8)}",
            isFactoryDefault = false,
            brushes = decoded.brushes.map { b ->
                b.copy(
                    id = "custom_brush_${UUID.randomUUID().toString().take(8)}",
                    isFactoryDefault = false,
                    factoryId = null
                )
            }
        )
    }.getOrNull()

    private fun encodeBrushSet(set: CalligraphyBrushSetUi): JSONObject = JSONObject().apply {
        put("id", set.id)
        put("nameEn", set.nameEn)
        put("nameAr", set.nameAr)
        put("isFactoryDefault", set.isFactoryDefault)
        val bArr = JSONArray()
        set.brushes.forEach { b ->
            bArr.put(JSONObject().apply {
                put("id", b.id)
                put("nameEn", b.nameEn)
                put("nameAr", b.nameAr)
                put("description", b.description)
                put("isFactoryDefault", b.isFactoryDefault)
                put("factoryId", b.factoryId ?: JSONObject.NULL)
            put("nibId", b.nibId ?: JSONObject.NULL)
                put("angleDeg", b.angleDeg.toDouble())
                put("aspectRatio", b.aspectRatio.toDouble())
                put("spacingPct", b.spacingPct.toDouble())
                put("streamline", b.streamline.toDouble())
                put("angleMode", b.angleMode.name)
                put("azimuthBlendWeight", b.azimuthBlendWeight.toDouble())
                put("pressureSizeAmount", b.pressureSizeAmount.toDouble())
                put("pressureGamma", b.pressureGamma.toDouble())
                put("tiltHairlineSensitivity", b.tiltHairlineSensitivity.toDouble())
                put("velocityInkDepletion", b.velocityInkDepletion.toDouble())
                put("flow", b.flow.toDouble())
                put("wetEdge", b.wetEdge.toDouble())
                put("paperGrain", b.paperGrain.toDouble())
                put("defaultSizePx", b.defaultSizePx.toDouble())
            })
        }
        put("brushes", bArr)
    }

    private fun decodeBrushSet(o: JSONObject): CalligraphyBrushSetUi? {
        val id = o.optString("id", "").ifEmpty { return null }
        val bJson = o.optJSONArray("brushes") ?: JSONArray()
        val brushes = buildList {
            for (i in 0 until bJson.length()) {
                val b = bJson.getJSONObject(i)
                val mode = runCatching { QalamAngleMode.valueOf(b.optString("angleMode", "FIXED_QATTAH")) }
                    .getOrDefault(QalamAngleMode.FIXED_QATTAH)
                val fidRaw = b.optString("factoryId", "")
                add(
                    ArabicCalligraphyBrushUi(
                        id = b.optString("id", "brush_$i"),
                        nameEn = b.optString("nameEn", "Qalam"),
                        nameAr = b.optString("nameAr", "قلم"),
                        description = b.optString("description", ""),
                        isFactoryDefault = b.optBoolean("isFactoryDefault", false),
                        nibId = b.optString("nibId", "").takeIf { it.startsWith("qalam_") }
                            ?: factoryDefaultArabicBrushes().find { it.id == fidRaw }?.nibId,
                        factoryId = fidRaw.takeIf { it.isNotEmpty() && it != "null" },
                        angleDeg = b.optDouble("angleDeg", 65.0).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        aspectRatio = b.optDouble("aspectRatio", 0.10).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        spacingPct = b.optDouble("spacingPct", 1.4).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        streamline = b.optDouble("streamline", 0.40).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        angleMode = mode,
                        azimuthBlendWeight = b.optDouble("azimuthBlendWeight", 0.18).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        pressureSizeAmount = b.optDouble("pressureSizeAmount", 0.16).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        pressureGamma = b.optDouble("pressureGamma", 0.95).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        tiltHairlineSensitivity = b.optDouble("tiltHairlineSensitivity", 0.30).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        velocityInkDepletion = b.optDouble("velocityInkDepletion", 0.05).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        flow = b.optDouble("flow", 0.96).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        wetEdge = b.optDouble("wetEdge", 0.12).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        paperGrain = b.optDouble("paperGrain", 0.08).toFloat().also { require(it.isFinite() && it in -360f..512f) },
                        defaultSizePx = b.optDouble("defaultSizePx", 36.0).toFloat().also { require(it.isFinite() && it in -360f..512f) }
                    )
                )
            }
        }
        return CalligraphyBrushSetUi(
            id = id,
            nameEn = o.optString("nameEn", "Custom Set"),
            nameAr = o.optString("nameAr", "مجموعة مخصصة"),
            isFactoryDefault = o.optBoolean("isFactoryDefault", id == FACTORY_ARABIC_SET_ID),
            brushes = if (id == FACTORY_ARABIC_SET_ID && brushes.isEmpty()) factoryDefaultArabicBrushes() else brushes
        )
    }

    // --- Custom Grid Overlay Stack Presets ---

    @Synchronized
    fun saveCustomGridPresets(presets: List<StackPresetEntry>) {
        val root = JSONArray()
        for (preset in presets) {
            val layerArr = JSONArray()
            for (l in preset.layers) {
                layerArr.put(encodeLayer(l))
            }
            root.put(JSONObject().apply {
                put("name", preset.name)
                put("layers", layerArr)
            })
        }
        // A half-written file would load as no grids at all.
        val tmp = File(dataDir, "${gridPresetsFile.name}.tmp")
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        check(tmp.renameTo(gridPresetsFile))
    }

    fun loadCustomGridPresets(): List<StackPresetEntry> {
        if (!gridPresetsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(gridPresetsFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val layersJson = obj.getJSONArray("layers")
                    val layers = buildList {
                        for (j in 0 until layersJson.length()) {
                            decodeLayer(layersJson.getJSONObject(j))?.let(::add)
                        }
                    }
                    if (layers.isNotEmpty()) {
                        add(StackPresetEntry(obj.getString("name"), layers))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    // --- What is laid over one artwork, kept in its folder ---

    private fun guidesFile(folder: File) = AtomicFile(File(folder, "prokhat-guides.json"))

    internal fun saveGuides(folder: File, guides: StudioGuides) {
        // (an artwork deleted meanwhile is not made again)
        check(folder.isDirectory)
        val data = JSONObject().put("format", 1)
            .put("layers", JSONArray().apply { guides.layers.forEach { put(encodeLayer(it)) } })
            .put("layer", guides.layer ?: JSONObject.NULL)
            .put("ghosts", JSONArray().apply {
                guides.ghosts.forEach { g ->
                    put(JSONObject().put("id", g.instanceId).put("mark", g.mark.id)
                        .put("x", g.xFraction.toDouble()).put("y", g.yFraction.toDouble())
                        .put("size", g.scalePx.toDouble()).put("rot", g.rotationDeg.toDouble())
                        .put("opacity", g.opacity.toDouble()).put("locked", g.locked))
                }
            })
            .put("ghost", guides.ghost ?: JSONObject.NULL)
            .put("paper", guides.paper ?: JSONObject.NULL)
            .toString().toByteArray()
        val file = guidesFile(folder)
        val stream = file.startWrite()
        try {
            stream.write(data)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    /** Null where there are none, or they can't be read. A mark not in [marks] is left out. */
    internal fun loadGuides(folder: File, marks: () -> List<Haraka>): StudioGuides? = runCatching {
        val data = JSONObject(guidesFile(folder).readFully().toString(Charsets.UTF_8))
        require(data.getInt("format") == 1)
        fun chosen(key: String) = if (data.isNull(key)) null else data.getString(key)
        val layers = data.getJSONArray("layers")
        val ghosts = data.getJSONArray("ghosts")
        val byId = if (ghosts.length() == 0) emptyMap() else marks().associateBy { it.id }
        StudioGuides(
            layers = (0 until layers.length()).mapNotNull { decodeLayer(layers.getJSONObject(it)) }.take(64),
            layer = chosen("layer"),
            ghosts = (0 until ghosts.length()).mapNotNull { i ->
                val g = ghosts.getJSONObject(i)
                val mark = byId[g.getString("mark")] ?: return@mapNotNull null
                PlacedHarakatGhost(g.getString("id"), mark, g.getDouble("x").toFloat(), g.getDouble("y").toFloat(),
                    g.getDouble("size").toFloat(), g.getDouble("rot").toFloat(), g.getDouble("opacity").toFloat(),
                    g.getBoolean("locked"))
            },
            ghost = chosen("ghost"),
            paper = chosen("paper")
        )
    }.getOrNull()

    private fun encodeLayer(l: StackOverlayLayer): JSONObject = JSONObject().apply {
        put("id", l.id)
        put("type", l.type.name)
        if (l.type == GridOverlayType.CONSTRUCTION_PLATE) put("plateId", l.plateId)
        put("name", l.name)
        put("visible", l.visible)
        put("locked", l.locked)
        put("snapEnabled", l.snapEnabled)
        put("centerX", l.centerXFraction.toDouble())
        put("centerY", l.centerYFraction.toDouble())
        put("width", l.widthFraction.toDouble())
        put("height", l.heightFraction.toDouble())
        put("rot", l.rotationDeg.toDouble())
        put("opacity", l.opacity.toDouble())
        put("strokeW", l.strokeWidthPx.toDouble())
        put("lineColor", l.lineColor.toArgb())
        put("accentColor", l.accentColor.toArgb())
        put("logoDiv", l.logoDivisions)
        put("showHarmonic", l.showHarmonicCircles)
        put("showGolden", l.showGoldenCircle)
        put("nuqtaPx", l.nuqtaPx.toDouble())
        put("nuqtaAlif", l.nuqtaAlifCount)
        put("nuqtaDesc", l.nuqtaDescenderCount)
        put("nuqtaKursiSlope", l.nuqtaKursiSlopeDeg.toDouble())
        put("harakatRatio", l.harakatQalamRatio.toDouble())
        put("harakatSlant", l.harakatFathaSlantDeg.toDouble())
        put("syncQalam", l.syncToActiveQalam)
        put("lawhaMargin", l.lawhaMarginRatio.toDouble())
        put("lawhaGap", l.lawhaJadwalGapPx.toDouble())
        put("snapRadiusPx", l.snapRadiusPx.toDouble())
        put("modularColumns", l.modularColumns)
        put("modularRows", l.modularRows)
        put("modularGutterX", l.modularGutterX.toDouble())
        put("modularGutterY", l.modularGutterY.toDouble())
        put("modularMarginX", l.modularMarginX.toDouble())
        put("modularMarginY", l.modularMarginY.toDouble())
        put("baselineStepPx", l.baselineStepPx.toDouble())
        put("baselineOffsetY", l.baselineOffsetY.toDouble())
        put("baselineMajorEvery", l.baselineMajorEvery)
        put("baselineVerticalRhythm", l.baselineVerticalRhythm)
        put("isoPitchPx", l.isoPitchPx.toDouble())
        put("isoVerticals", l.isoVerticals)
        put("isoHorizontals", l.isoHorizontals)
        put("modulorSteps", l.modulorSteps)
        put("modulorRed", l.modulorRed)
        put("modulorBlue", l.modulorBlue)
        put("goldenPhiGrid", l.goldenPhiGrid)
        put("goldenSpiral", l.goldenSpiral)
        put("goldenFlipH", l.goldenFlipH)
        put("goldenFlipV", l.goldenFlipV)
        put("symmetryThirds", l.symmetryThirds)
        put("symmetryDiagonals", l.symmetryDiagonals)
        put("symmetryReciprocals", l.symmetryReciprocals)
        put("iconSubgrid", l.iconSubgrid)
        put("iconSafeCircle", l.iconSafeCircle)
        put("iconKeylineRects", l.iconKeylineRects)
        put("iconCornerRatio", l.iconCornerRatio.toDouble())
        put("nuqtaPlacingAngleDeg", l.nuqtaPlacingAngleDeg.toDouble())
        put("nuqtaLineGapCount", l.nuqtaLineGapCount)
        put("nuqtaDiamondLattice", l.nuqtaDiamondLattice)
        put("nuqtaScriptLines", l.nuqtaScriptLines)
        put("nuqtaAlifRuler", l.nuqtaAlifRuler)
        put("nuqtaAlifCircle", l.nuqtaAlifCircle)
        put("nuqtaRepeatRows", l.nuqtaRepeatRows)
        put("harakatMainQalamPx", l.harakatMainQalamPx.toDouble())
        put("harakatAlifCount", l.harakatAlifCount)
        put("harakatDescenderCount", l.harakatDescenderCount)
        put("harakatUpperBandNuqtas", l.harakatUpperBandNuqtas.toDouble())
        put("harakatLowerBandNuqtas", l.harakatLowerBandNuqtas.toDouble())
        put("harakatShowUpperBand", l.harakatShowUpperBand)
        put("harakatShowLowerBand", l.harakatShowLowerBand)
        put("harakatShowSlantGuides", l.harakatShowSlantGuides)
        put("harakatShowRatioRuler", l.harakatShowRatioRuler)
        put("harakatRepeatRows", l.harakatRepeatRows)
        put("lawhaShamsaRadiusRatio", l.lawhaShamsaRadiusRatio.toDouble())
        put("lawhaCornerTicks", l.lawhaCornerTicks)
        put("lawhaShamsa", l.lawhaShowShamsa)
    }

    private fun decodeLayer(o: JSONObject): StackOverlayLayer? {
        val type = runCatching { GridOverlayType.valueOf(o.getString("type")) }.getOrNull() ?: return null
        return StackOverlayLayer(
            id = o.optString("id", "layer"),
            type = type,
            plateId = o.optInt("plateId", 1),
            name = o.optString("name", type.title),
            visible = o.optBoolean("visible", true),
            locked = o.optBoolean("locked", true),
            snapEnabled = o.optBoolean("snapEnabled", false),
            centerXFraction = o.optDouble("centerX", 0.5).toFloat(),
            centerYFraction = o.optDouble("centerY", 0.5).toFloat(),
            widthFraction = o.optDouble("width", 0.85).toFloat(),
            heightFraction = o.optDouble("height", 0.85).toFloat(),
            rotationDeg = o.optDouble("rot", 0.0).toFloat(),
            opacity = o.optDouble("opacity", 0.40).toFloat(),
            strokeWidthPx = o.optDouble("strokeW", 2.0).toFloat(),
            lineColor = Color(o.optInt("lineColor", 0xFFF6EBD6.toInt())),
            accentColor = Color(o.optInt("accentColor", 0xFFDF8856.toInt())),
            logoDivisions = o.optInt("logoDiv", 12),
            showHarmonicCircles = o.optBoolean("showHarmonic", true),
            showGoldenCircle = o.optBoolean("showGolden", true),
            nuqtaPx = o.optDouble("nuqtaPx", 42.0).toFloat(),
            nuqtaAlifCount = o.optInt("nuqtaAlif", 7),
            nuqtaDescenderCount = o.optInt("nuqtaDesc", 3),
            nuqtaKursiSlopeDeg = o.optDouble("nuqtaKursiSlope", 0.0).toFloat(),
            harakatQalamRatio = o.optDouble("harakatRatio", 0.38).toFloat(),
            harakatFathaSlantDeg = o.optDouble("harakatSlant", 38.0).toFloat(),
            syncToActiveQalam = o.optBoolean("syncQalam", true),
            lawhaMarginRatio = o.optDouble("lawhaMargin", 0.12).toFloat(),
            lawhaJadwalGapPx = o.optDouble("lawhaGap", 18.0).toFloat(),
            snapRadiusPx = o.optDouble("snapRadiusPx", 10.toDouble()).toFloat(),
            modularColumns = o.optInt("modularColumns", 12),
            modularRows = o.optInt("modularRows", 8),
            modularGutterX = o.optDouble("modularGutterX", 24.toDouble()).toFloat(),
            modularGutterY = o.optDouble("modularGutterY", 24.toDouble()).toFloat(),
            modularMarginX = o.optDouble("modularMarginX", 48.toDouble()).toFloat(),
            modularMarginY = o.optDouble("modularMarginY", 48.toDouble()).toFloat(),
            baselineStepPx = o.optDouble("baselineStepPx", 24.toDouble()).toFloat(),
            baselineOffsetY = o.optDouble("baselineOffsetY", 0.toDouble()).toFloat(),
            baselineMajorEvery = o.optInt("baselineMajorEvery", 4),
            baselineVerticalRhythm = o.optBoolean("baselineVerticalRhythm", false),
            isoPitchPx = o.optDouble("isoPitchPx", 64.toDouble()).toFloat(),
            isoVerticals = o.optBoolean("isoVerticals", true),
            isoHorizontals = o.optBoolean("isoHorizontals", false),
            modulorSteps = o.optInt("modulorSteps", 6),
            modulorRed = o.optBoolean("modulorRed", true),
            modulorBlue = o.optBoolean("modulorBlue", true),
            goldenPhiGrid = o.optBoolean("goldenPhiGrid", true),
            goldenSpiral = o.optBoolean("goldenSpiral", true),
            goldenFlipH = o.optBoolean("goldenFlipH", false),
            goldenFlipV = o.optBoolean("goldenFlipV", false),
            symmetryThirds = o.optBoolean("symmetryThirds", true),
            symmetryDiagonals = o.optBoolean("symmetryDiagonals", true),
            symmetryReciprocals = o.optBoolean("symmetryReciprocals", true),
            iconSubgrid = o.optBoolean("iconSubgrid", true),
            iconSafeCircle = o.optBoolean("iconSafeCircle", true),
            iconKeylineRects = o.optBoolean("iconKeylineRects", true),
            iconCornerRatio = o.optDouble("iconCornerRatio", 0.22.toDouble()).toFloat(),
            nuqtaPlacingAngleDeg = o.optDouble("nuqtaPlacingAngleDeg", 45.toDouble()).toFloat(),
            nuqtaLineGapCount = o.optInt("nuqtaLineGapCount", 2),
            nuqtaDiamondLattice = o.optBoolean("nuqtaDiamondLattice", true),
            nuqtaScriptLines = o.optBoolean("nuqtaScriptLines", true),
            nuqtaAlifRuler = o.optBoolean("nuqtaAlifRuler", true),
            nuqtaAlifCircle = o.optBoolean("nuqtaAlifCircle", true),
            nuqtaRepeatRows = o.optBoolean("nuqtaRepeatRows", false),
            harakatMainQalamPx = o.optDouble("harakatMainQalamPx", 42.toDouble()).toFloat(),
            harakatAlifCount = o.optInt("harakatAlifCount", 7),
            harakatDescenderCount = o.optInt("harakatDescenderCount", 3),
            harakatUpperBandNuqtas = o.optDouble("harakatUpperBandNuqtas", 2.5.toDouble()).toFloat(),
            harakatLowerBandNuqtas = o.optDouble("harakatLowerBandNuqtas", 2.0.toDouble()).toFloat(),
            harakatShowUpperBand = o.optBoolean("harakatShowUpperBand", true),
            harakatShowLowerBand = o.optBoolean("harakatShowLowerBand", true),
            harakatShowSlantGuides = o.optBoolean("harakatShowSlantGuides", true),
            harakatShowRatioRuler = o.optBoolean("harakatShowRatioRuler", true),
            harakatRepeatRows = o.optBoolean("harakatRepeatRows", false),
            lawhaShamsaRadiusRatio = o.optDouble("lawhaShamsaRadiusRatio", 0.36.toDouble()).toFloat(),
            lawhaCornerTicks = o.optBoolean("lawhaCornerTicks", true),
            lawhaShowShamsa = o.optBoolean("lawhaShamsa", true)
        )
    }

    private fun parseStylusAction(name: String?, fallback: StylusAction): StylusAction =
        name?.let { runCatching { StylusAction.valueOf(it) }.getOrNull() } ?: fallback
}
