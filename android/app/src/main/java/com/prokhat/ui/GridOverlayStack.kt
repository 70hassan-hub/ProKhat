package com.prokhat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.clipRect
import io.github.artcraftandroid.procraft.ui.Pc
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val STACK_PHI = 1.618034f

/** The studio's thinnest to its widest pen. stack.rs keeps the same, and the limits below. */
internal val QALAM_PX = 1f..300f

// The most a guide draws, whatever the pen and the page: lattice lines each side of the middle, rows
// of writing, and slants across a row.
private const val LATTICE_LINES = 320f
private const val GUIDE_ROWS = 64f
private const val ROW_SLANTS = 200f

/** [step], or as many whole steps as keep the lines across [span] to [most]: what is left of a guide
 *  too fine to draw still falls on it. As thinned in stack.rs. */
internal fun thinned(step: Float, span: Float, most: Float): Float =
    step * ceil(span / (step * most)).coerceAtLeast(1f)

enum class GridOverlayType(val title: String, val badge: String) {
    CONSTRUCTION_PLATE("Construction plate", "EPS"),
    LOGO_CONSTRUCTION("Logo Grid", "6:4:3"),
    MODULAR("Modular Grid", "Cols×Rows"),
    BASELINE("Baseline Grid", "Type"),
    ISOMETRIC("Isometric 30°", "30°"),
    MODULOR("Modulor", "R/B φ"),
    GOLDEN_RATIO("Golden Ratio", "1:φ"),
    DYNAMIC_SYMMETRY("Thirds & Symmetry", "3rds"),
    ICON_KEYLINES("Icon Keylines", "108dp"),
    NUQTA_PROPORTIONAL("Arabic Nuqta", "نقطة"),
    HARAKAT_GUIDE("Harakat Guide", "تشكيل"),
    CALLIGRAPHY_LAWHA("Lawha Frame", "لوحة")
}

enum class NuqtaScriptPreset(
    val label: String,
    val alifNuqtas: Int,
    val descenderNuqtas: Int,
    val defaultNuqtaPx: Float,
    val defaultKursiSlopeDeg: Float = 0f
) {
    THULUTH("Thuluth (7ن)", 7, 3, 42f, 0f),
    NASKH("Naskh (5ن)", 5, 2, 24f, 0f),
    RUQAH("Ruq'ah (3ن)", 3, 2, 26f, 0f),
    DIWANI("Diwani (6ن)", 6, 2, 34f, 0f),
    NASTALIQ("Nastaliq (4ن • 13.5°)", 4, 2, 36f, 13.5f),
    KUFIC("Kufic (5ن)", 5, 2, 44f, 0f)
}

data class StackOverlayLayer(
    val id: String = UUID.randomUUID().toString().take(8),
    val type: GridOverlayType,
    val name: String = type.title,
    val visible: Boolean = true,
    val locked: Boolean = true,
    val snapEnabled: Boolean = false,
    val snapRadiusPx: Float = 10f,
    // Independent per-layer normalized transform
    val centerXFraction: Float = 0.5f,
    val centerYFraction: Float = 0.5f,
    val widthFraction: Float = 0.85f,
    val heightFraction: Float = 0.85f,
    val rotationDeg: Float = 0f,
    // Style
    val opacity: Float = 0.40f,
    val strokeWidthPx: Float = 2.0f,
    val lineColor: Color = Color(0xFFF6EBD6),
    val accentColor: Color = Color(0xFFDF8856),
    // Logo Construction
    val logoDivisions: Int = 12,
    val showHarmonicCircles: Boolean = true,
    val showGoldenCircle: Boolean = true,
    // Modular
    val modularColumns: Int = 12,
    val modularRows: Int = 8,
    val modularGutterX: Float = 24f,
    val modularGutterY: Float = 24f,
    val modularMarginX: Float = 48f,
    val modularMarginY: Float = 48f,
    // Baseline
    val baselineStepPx: Float = 24f,
    val baselineOffsetY: Float = 0f,
    val baselineMajorEvery: Int = 4,
    val baselineVerticalRhythm: Boolean = false,
    // Isometric
    val isoPitchPx: Float = 64f,
    val isoVerticals: Boolean = true,
    val isoHorizontals: Boolean = false,
    // Modulor
    val modulorSteps: Int = 6,
    val modulorRed: Boolean = true,
    val modulorBlue: Boolean = true,
    // Golden Ratio
    val goldenPhiGrid: Boolean = true,
    val goldenSpiral: Boolean = true,
    val goldenFlipH: Boolean = false,
    val goldenFlipV: Boolean = false,
    // Dynamic Symmetry / Rule of Thirds
    val symmetryThirds: Boolean = true,
    val symmetryDiagonals: Boolean = true,
    val symmetryReciprocals: Boolean = true,
    // Icon Keylines
    val iconSubgrid: Boolean = true,
    val iconSafeCircle: Boolean = true,
    val iconKeylineRects: Boolean = true,
    val iconCornerRatio: Float = 0.22f,
    // Arabic Calligraphy Nuqta Proportional Grid (Ibn Muqla)
    val nuqtaPx: Float = 42f,
    val nuqtaPlacingAngleDeg: Float = 45f,
    val nuqtaAlifCount: Int = 7,
    val nuqtaDescenderCount: Int = 3,
    val nuqtaLineGapCount: Int = 2,
    val nuqtaDiamondLattice: Boolean = true,
    val nuqtaScriptLines: Boolean = true,
    val nuqtaAlifRuler: Boolean = true,
    val nuqtaAlifCircle: Boolean = true,
    val nuqtaRepeatRows: Boolean = false,
    val nuqtaKursiSlopeDeg: Float = 0f,
    // Arabic Harakat & Tashkeel Placement Guide
    val harakatMainQalamPx: Float = 42f,
    val harakatQalamRatio: Float = 0.38f,
    val harakatAlifCount: Int = 7,
    val harakatDescenderCount: Int = 3,
    val harakatUpperBandNuqtas: Float = 2.5f,
    val harakatLowerBandNuqtas: Float = 2.0f,
    val harakatFathaSlantDeg: Float = 38f,
    val harakatShowUpperBand: Boolean = true,
    val harakatShowLowerBand: Boolean = true,
    val harakatShowSlantGuides: Boolean = true,
    val harakatShowRatioRuler: Boolean = true,
    val harakatRepeatRows: Boolean = false,
    // Auto-sync Nuqta/Harakat guides to the active Arabic Calligraphy Qalam width
    val syncToActiveQalam: Boolean = true,
    // Calligraphy Lawha (لوحة) Frame & Composition Guide
    val lawhaMarginRatio: Float = 0.12f,
    val lawhaJadwalGapPx: Float = 18f,
    val lawhaShowShamsa: Boolean = true,
    val lawhaShamsaRadiusRatio: Float = 0.36f,
    val lawhaCornerTicks: Boolean = true,
    val plateId: Int = 1
)

data class StackPresetEntry(
    val name: String,
    val layers: List<StackOverlayLayer>
)

fun defaultLayerFor(type: GridOverlayType): StackOverlayLayer = when (type) {
    GridOverlayType.CONSTRUCTION_PLATE -> StackOverlayLayer(
        type = type, lineColor = Color(0xFF4589A8), opacity = 0.70f, strokeWidthPx = 1.5f
    )
    GridOverlayType.LOGO_CONSTRUCTION -> StackOverlayLayer(
        type = type,
        name = "Logo Grid (12 div)",
        widthFraction = 0.72f,
        heightFraction = 0.72f,
        snapEnabled = false
    )
    GridOverlayType.MODULAR -> StackOverlayLayer(
        type = type,
        name = "Modular 12×8",
        opacity = 0.30f,
        lineColor = Color(0xFF5FA8FF)
    )
    GridOverlayType.BASELINE -> StackOverlayLayer(
        type = type,
        name = "Baseline 24px",
        opacity = 0.28f,
        strokeWidthPx = 1.2f,
        lineColor = Color(0xFF5FA8FF)
    )
    GridOverlayType.ISOMETRIC -> StackOverlayLayer(
        type = type,
        name = "Isometric 30°",
        snapEnabled = false
    )
    GridOverlayType.MODULOR -> StackOverlayLayer(
        type = type,
        name = "Modulor Red/Blue"
    )
    GridOverlayType.GOLDEN_RATIO -> StackOverlayLayer(
        type = type,
        name = "Golden Ratio + Spiral"
    )
    GridOverlayType.DYNAMIC_SYMMETRY -> StackOverlayLayer(
        type = type,
        name = "Thirds & Symmetry"
    )
    GridOverlayType.ICON_KEYLINES -> StackOverlayLayer(
        type = type,
        name = "Icon Keylines (108dp)",
        widthFraction = 0.72f,
        heightFraction = 0.72f,
        snapEnabled = false
    )
    GridOverlayType.NUQTA_PROPORTIONAL -> StackOverlayLayer(
        type = type,
        name = "Nuqta Grid — Thuluth (7ن)",
        widthFraction = 0.90f,
        heightFraction = 0.84f,
        opacity = 0.38f,
        strokeWidthPx = 1.6f
    )
    GridOverlayType.HARAKAT_GUIDE -> StackOverlayLayer(
        type = type,
        name = "Harakat Guide (1/3 Qalam • 38°)",
        widthFraction = 0.90f,
        heightFraction = 0.84f,
        opacity = 0.45f,
        strokeWidthPx = 1.6f,
        lineColor = Color(0xFF5FA8FF),
        accentColor = Color(0xFFDF8856),
        snapEnabled = false
    )
    GridOverlayType.CALLIGRAPHY_LAWHA -> StackOverlayLayer(
        type = type,
        name = "Lawha Jadwal & Shamsa (لوحة)",
        widthFraction = 0.94f,
        heightFraction = 0.92f,
        opacity = 0.45f,
        strokeWidthPx = 2.0f,
        snapEnabled = false
    )
}

/** How far a line from a corner, perpendicular to the opposite main diagonal, runs across and down
 *  before it leaves the page. The native guide geometry uses the same reach. */
internal fun reciprocalReach(w: Float, h: Float): Pair<Float, Float> =
    if (w >= h) h * h / w to h else w to w * w / h

/** Parallel slants through a band, right to left going down. A side edge cuts a line short but
 *  never changes its angle. The native guide geometry walks the same lines. */
internal inline fun forEachSlant(
    hw: Float, top: Float, bottom: Float, tan: Float, step: Float,
    draw: (Float, Float, Float, Float) -> Unit
) {
    val dx = (bottom - top) / tan
    var x = -hw
    while (x <= hw + dx) {
        val x1 = x.coerceIn(-hw, hw)
        val x2 = (x - dx).coerceIn(-hw, hw)
        if (kotlin.math.abs(x1 - x2) > 1f) draw(x1, top + (x - x1) * tan, x2, top + (x - x2) * tan)
        x += step
    }
}

/**
 * Synchronizes all `syncToActiveQalam`-enabled Nuqta & Harakat overlays to the active Qalam width
 * and script proportions so resizing a brush on the canvas sidebar updates grids live.
 */
fun syncStackToActiveQalam(
    layers: List<StackOverlayLayer>,
    activeQalamSizePx: Float,
    scriptAlifNuqtas: Int? = null,
    harakatRatio: Float? = null
): List<StackOverlayLayer> = layers.map { layer ->
    if (!layer.syncToActiveQalam) return@map layer
    when (layer.type) {
        GridOverlayType.NUQTA_PROPORTIONAL -> layer.copy(
            nuqtaPx = activeQalamSizePx.coerceIn(QALAM_PX),
            nuqtaAlifCount = scriptAlifNuqtas ?: layer.nuqtaAlifCount
        )
        GridOverlayType.HARAKAT_GUIDE -> layer.copy(
            harakatMainQalamPx = activeQalamSizePx.coerceIn(QALAM_PX),
            harakatAlifCount = scriptAlifNuqtas ?: layer.harakatAlifCount,
            harakatQalamRatio = harakatRatio ?: layer.harakatQalamRatio
        )
        else -> layer
    }
}

fun builtInStackPresets(): List<StackPresetEntry> = listOf(
    StackPresetEntry(
        name = "Logo + 12-Col Modular",
        layers = listOf(
            defaultLayerFor(GridOverlayType.MODULAR).copy(opacity = 0.24f),
            defaultLayerFor(GridOverlayType.LOGO_CONSTRUCTION)
        )
    ),
    StackPresetEntry(
        name = "Adaptive Icon + 6:4:3",
        layers = listOf(
            defaultLayerFor(GridOverlayType.ICON_KEYLINES),
            defaultLayerFor(GridOverlayType.LOGO_CONSTRUCTION).copy(
                name = "Safe-Zone 6:4:3",
                widthFraction = 0.44f,
                heightFraction = 0.44f,
                showGoldenCircle = false,
                opacity = 0.32f
            )
        )
    ),
    StackPresetEntry(
        name = "Editorial (Modular + Baseline + Modulor)",
        layers = listOf(
            defaultLayerFor(GridOverlayType.BASELINE),
            defaultLayerFor(GridOverlayType.MODULAR).copy(opacity = 0.25f),
            defaultLayerFor(GridOverlayType.MODULOR).copy(opacity = 0.40f)
        )
    ),
    StackPresetEntry(
        name = "Isometric Technical Sheet",
        layers = listOf(defaultLayerFor(GridOverlayType.ISOMETRIC))
    ),
    StackPresetEntry(
        name = "Arabic Mashq — Thuluth (7ن)",
        layers = listOf(defaultLayerFor(GridOverlayType.NUQTA_PROPORTIONAL))
    ),
    StackPresetEntry(
        name = "Calligraphic Logo (Nuqta + 6:4:3)",
        layers = listOf(
            defaultLayerFor(GridOverlayType.NUQTA_PROPORTIONAL).copy(
                name = "Nuqta — Naskh (5ن)",
                nuqtaPx = 28f,
                nuqtaAlifCount = 5,
                nuqtaDescenderCount = 2,
                nuqtaAlifCircle = false,
                opacity = 0.28f,
                lineColor = Color(0xFF5FA8FF)
            ),
            defaultLayerFor(GridOverlayType.LOGO_CONSTRUCTION)
        )
    ),
    StackPresetEntry(
        name = "Arabic Mashq + Harakat (التشكيل)",
        layers = listOf(
            defaultLayerFor(GridOverlayType.NUQTA_PROPORTIONAL).copy(
                nuqtaAlifCircle = false,
                opacity = 0.28f
            ),
            defaultLayerFor(GridOverlayType.HARAKAT_GUIDE)
        )
    ),
    StackPresetEntry(
        name = "Calligraphy Lawha (لوحة + 7ن)",
        layers = listOf(
            defaultLayerFor(GridOverlayType.CALLIGRAPHY_LAWHA),
            defaultLayerFor(GridOverlayType.NUQTA_PROPORTIONAL).copy(
                widthFraction = 0.72f,
                heightFraction = 0.68f,
                nuqtaAlifCircle = false,
                opacity = 0.28f,
                lineColor = Color(0xFF5FA8FF)
            )
        )
    ),
    StackPresetEntry(
        name = "Nastaliq Mashq (4ن • 13.5° Kursi)",
        layers = listOf(
            defaultLayerFor(GridOverlayType.NUQTA_PROPORTIONAL).copy(
                name = "Nuqta — Nastaliq (4ن • 13.5°)",
                nuqtaPx = 36f,
                nuqtaAlifCount = 4,
                nuqtaDescenderCount = 2,
                nuqtaAlifCircle = false,
                nuqtaRepeatRows = true,
                nuqtaKursiSlopeDeg = 13.5f
            )
        )
    )
)

/**
 * Serializes the Compose overlay stack into the exact JSON schema expected by
 * Rust's `logo_grid::OverlayStack::from_json` for grouped SVG export & stack snapping.
 */
fun serializeStackToRustJson(
    layers: List<StackOverlayLayer>,
    canvasW: Float,
    canvasH: Float
): String {
    val arr = JSONArray()

    for (layer in layers) {
        val (wPx, hPx) = layer.sizeOn(Size(canvasW, canvasH))

        val tf = JSONObject().apply {
            put("center_x", canvasW * layer.centerXFraction)
            put("center_y", canvasH * layer.centerYFraction)
            put("width_px", wPx)
            put("height_px", hPx)
            put("rotation_deg", layer.rotationDeg)
        }

        val style = JSONObject().apply {
            put("opacity", layer.opacity)
            put("stroke_width_px", layer.strokeWidthPx)
            put("color_rgba", colorToRgbaJson(layer.lineColor))
            put("accent_rgba", colorToRgbaJson(layer.accentColor))
        }

        val kind = when (layer.type) {
            GridOverlayType.CONSTRUCTION_PLATE -> JSONObject().apply {
                put("type", "construction_plate")
                put("plate_id", layer.plateId)
            }
            GridOverlayType.LOGO_CONSTRUCTION -> JSONObject().apply {
                put("type", "logo_construction")
                put("divisions", layer.logoDivisions)
                put("show_construction_circles", layer.showHarmonicCircles)
                put("show_golden_circle", layer.showGoldenCircle)
            }
            GridOverlayType.MODULAR -> JSONObject().apply {
                put("type", "modular")
                put("columns", layer.modularColumns)
                put("rows", layer.modularRows)
                put("gutter_x_px", layer.modularGutterX)
                put("gutter_y_px", layer.modularGutterY)
                put("margin_x_px", layer.modularMarginX)
                put("margin_y_px", layer.modularMarginY)
            }
            GridOverlayType.BASELINE -> JSONObject().apply {
                put("type", "baseline")
                put("step_px", layer.baselineStepPx)
                put("offset_y_px", layer.baselineOffsetY)
                put("major_every", layer.baselineMajorEvery)
                put("show_vertical_rhythm", layer.baselineVerticalRhythm)
            }
            GridOverlayType.ISOMETRIC -> JSONObject().apply {
                put("type", "isometric")
                put("pitch_px", layer.isoPitchPx)
                put("show_verticals", layer.isoVerticals)
                put("show_horizontals", layer.isoHorizontals)
            }
            GridOverlayType.MODULOR -> JSONObject().apply {
                put("type", "modulor")
                put("steps", layer.modulorSteps)
                put("show_red_series", layer.modulorRed)
                put("show_blue_series", layer.modulorBlue)
            }
            GridOverlayType.GOLDEN_RATIO -> JSONObject().apply {
                put("type", "golden_ratio")
                put("show_phi_grid", layer.goldenPhiGrid)
                put("show_spiral", layer.goldenSpiral)
                put("flip_horizontal", layer.goldenFlipH)
                put("flip_vertical", layer.goldenFlipV)
            }
            GridOverlayType.DYNAMIC_SYMMETRY -> JSONObject().apply {
                put("type", "dynamic_symmetry")
                put("show_rule_of_thirds", layer.symmetryThirds)
                put("show_diagonals", layer.symmetryDiagonals)
                put("show_reciprocals", layer.symmetryReciprocals)
            }
            GridOverlayType.ICON_KEYLINES -> JSONObject().apply {
                put("type", "icon_keylines")
                put("show_subgrid", layer.iconSubgrid)
                put("show_safe_circle", layer.iconSafeCircle)
                put("show_keyline_rects", layer.iconKeylineRects)
                put("corner_radius_ratio", layer.iconCornerRatio)
            }
            GridOverlayType.NUQTA_PROPORTIONAL -> JSONObject().apply {
                put("type", "nuqta_proportional")
                put("nuqta_px", layer.nuqtaPx)
                put("placing_angle_deg", layer.nuqtaPlacingAngleDeg)
                put("alif_nuqtas", layer.nuqtaAlifCount)
                put("descender_nuqtas", layer.nuqtaDescenderCount)
                put("line_gap_nuqtas", layer.nuqtaLineGapCount)
                put("show_diamond_lattice", layer.nuqtaDiamondLattice)
                put("show_script_lines", layer.nuqtaScriptLines)
                put("show_alif_ruler", layer.nuqtaAlifRuler)
                put("show_alif_circle", layer.nuqtaAlifCircle)
                put("repeat_rows", layer.nuqtaRepeatRows)
                put("kursi_slope_deg", layer.nuqtaKursiSlopeDeg)
            }
            GridOverlayType.HARAKAT_GUIDE -> JSONObject().apply {
                put("type", "harakat_guide")
                put("main_qalam_px", layer.harakatMainQalamPx)
                put("harakat_qalam_ratio", layer.harakatQalamRatio)
                put("alif_nuqtas", layer.harakatAlifCount)
                put("descender_nuqtas", layer.harakatDescenderCount)
                put("upper_band_nuqtas", layer.harakatUpperBandNuqtas)
                put("lower_band_nuqtas", layer.harakatLowerBandNuqtas)
                put("fatha_slant_deg", layer.harakatFathaSlantDeg)
                put("show_upper_band", layer.harakatShowUpperBand)
                put("show_lower_band", layer.harakatShowLowerBand)
                put("show_slant_guides", layer.harakatShowSlantGuides)
                put("show_ratio_ruler", layer.harakatShowRatioRuler)
                put("repeat_rows", layer.harakatRepeatRows)
            }
            GridOverlayType.CALLIGRAPHY_LAWHA -> JSONObject().apply {
                put("type", "calligraphy_lawha")
                put("outer_margin_ratio", layer.lawhaMarginRatio)
                put("jadwal_gap_px", layer.lawhaJadwalGapPx)
                put("show_shamsa_medallion", layer.lawhaShowShamsa)
                put("shamsa_radius_ratio", layer.lawhaShamsaRadiusRatio)
                put("show_corner_ticks", layer.lawhaCornerTicks)
            }
        }

        arr.put(
            JSONObject().apply {
                put("id", layer.id)
                put("name", layer.name)
                put("visible", layer.visible)
                put("locked", layer.locked)
                put("snap_enabled", layer.snapEnabled)
                put("snap_radius_px", layer.snapRadiusPx)
                put("transform", tf)
                put("style", style)
                put("kind", kind)
            }
        )
    }
    return JSONObject().put("layers", arr).toString()
}

private fun colorToRgbaJson(color: Color): JSONArray {
    val argb = color.toArgb()
    return JSONArray().apply {
        put((argb ushr 16) and 0xFF)
        put((argb ushr 8) and 0xFF)
        put(argb and 0xFF)
        put((argb ushr 24) and 0xFF)
    }
}

private val IVORY = Color(0xFFF6EBD6)
private val INK = Color(0xFF111318)

/** [line] where it can be told from the [paper], else ivory or ink, whichever can. */
internal fun seenOn(line: Color, paper: Color): Color {
    fun contrast(c: Color): Float {
        val (a, b) = c.luminance() + 0.05f to paper.luminance() + 0.05f
        return maxOf(a, b) / minOf(a, b)
    }
    return if (contrast(line) >= 1.5f) line else listOf(IVORY, INK).maxBy(::contrast)
}

/**
 * Renders EVERY visible overlay layer in the stack in z-order, its lines seen on [paper].
 * If the currently selected layer is unlocked, pan/pinch/rotate moves only that layer.
 * When all layers are locked (or selected is locked), touches pass straight through to the canvas.
 */
@Composable
fun MultiGridCanvasOverlay(
    layers: List<StackOverlayLayer>,
    selectedLayerId: String?,
    paper: Color,
    onUpdateLayer: (StackOverlayLayer) -> Unit,
    onLetGo: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (layers.none { it.visible }) return

    val activeEditable = layers.firstOrNull { it.id == selectedLayerId && it.visible && !it.locked }
    val latest by rememberUpdatedState(activeEditable)
    val interactiveMod = if (activeEditable != null) {
        modifier.pointerInput(activeEditable.id) {
            detectTransformGestures { _, pan, zoom, rotation ->
                val activeEditable = latest ?: return@detectTransformGestures
                val w = size.width.coerceAtLeast(1).toFloat()
                val h = size.height.coerceAtLeast(1).toFloat()
                onUpdateLayer(
                    activeEditable.copy(
                        centerXFraction = (activeEditable.centerXFraction + pan.x / w).coerceIn(0.05f, 0.95f),
                        centerYFraction = (activeEditable.centerYFraction + pan.y / h).coerceIn(0.05f, 0.95f),
                        widthFraction = (activeEditable.widthFraction * zoom).coerceIn(GRID_LEAST, GRID_MOST),
                        heightFraction = (activeEditable.heightFraction * zoom).coerceIn(GRID_LEAST, GRID_MOST),
                        rotationDeg = (activeEditable.rotationDeg + rotation) % 360f
                    )
                )
            }
        }.pointerInput(activeEditable.id) {
            awaitEachGesture {
                do { val event = awaitPointerEvent() } while (event.changes.any { it.pressed })
                onLetGo()
            }
        }
    } else {
        modifier
    }

    val drawn = layers.filter { it.visible }
    fun seen(on: Color) = drawn.map { it.copy(lineColor = seenOn(it.lineColor, on)) }
    val shown = remember(layers, paper) { seen(paper) }
    val outside = remember(layers) { seen(Pc.Surround) }
    val plates = if (layers.any { it.type == GridOverlayType.CONSTRUCTION_PLATE }) rememberPlates() else emptyMap()
    Canvas(modifier = interactiveMod.fillMaxSize()) {
        // a bleed's lines are seen on what is round the page, those in it on the paper
        clipRect { for (layer in shown) drawOverlayLayer(layer, plates[layer.plateId]) }
        if (layers.bleedsPast(size)) clipRect(clipOp = ClipOp.Difference) {
            for (layer in outside) drawOverlayLayer(layer, plates[layer.plateId])
        }
    }
}

internal fun DrawScope.drawOverlayLayer(layer: StackOverlayLayer, plate: GridPlate?) {
    val cx = size.width * layer.centerXFraction
    val cy = size.height * layer.centerYFraction
    val (w, h) = layer.sizeOn(size)
    val hw = w * 0.5f
    val hh = h * 0.5f

    val mainCol = layer.lineColor.copy(alpha = layer.opacity.coerceIn(0.05f, 1f))
    val symCol = layer.lineColor.copy(alpha = (layer.opacity * 1.45f).coerceIn(0.10f, 1f))
    val accCol = layer.accentColor.copy(alpha = (layer.opacity * 1.50f).coerceIn(0.15f, 1f))
    val sw = layer.strokeWidthPx

    withTransform({
        translate(left = cx, top = cy)
        rotate(degrees = layer.rotationDeg, pivot = Offset.Zero)
    }) {
        when (layer.type) {
            GridOverlayType.CONSTRUCTION_PLATE -> if (plate != null) {
                val unit = w / 10000f
                withTransform({ scale(unit, unit, Offset.Zero) }) {
                    drawPath(plate.path, mainCol, style = Stroke(width = sw / unit.coerceAtLeast(0.0001f)))
                }
            }
            GridOverlayType.LOGO_CONSTRUCTION -> {
                val divs = layer.logoDivisions.coerceIn(6, 24)
                val step = w / divs.toFloat()
                for (i in 0..divs) {
                    val p = -hw + i * step
                    val lineW = if (i == 0 || i == divs) sw * 1.25f else sw
                    drawLine(mainCol, Offset(p, -hh), Offset(p, hh), strokeWidth = lineW)
                    drawLine(mainCol, Offset(-hw, p), Offset(hw, p), strokeWidth = lineW)
                }
                drawLine(symCol, Offset(-hw, 0f), Offset(hw, 0f), strokeWidth = sw * 1.25f)
                drawLine(symCol, Offset(0f, -hh), Offset(0f, hh), strokeWidth = sw * 1.25f)
                drawLine(symCol, Offset(-hw, -hh), Offset(hw, hh), strokeWidth = sw * 1.25f)
                drawLine(symCol, Offset(-hw, hh), Offset(hw, -hh), strokeWidth = sw * 1.25f)

                if (layer.showHarmonicCircles) {
                    for (r in floatArrayOf(w / 2f, w / 3f, w / 4f)) {
                        drawCircle(symCol, r, Offset.Zero, style = Stroke(width = sw * 1.2f))
                    }
                }
                if (layer.showGoldenCircle) {
                    drawCircle(
                        color = accCol,
                        radius = w / (2f * STACK_PHI),
                        center = Offset.Zero,
                        style = Stroke(
                            width = sw * 1.3f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f), 0f)
                        )
                    )
                }
            }

            GridOverlayType.MODULAR -> {
                val cols = layer.modularColumns.coerceIn(1, 32)
                val rows = layer.modularRows.coerceIn(1, 32)
                val mx = layer.modularMarginX.coerceIn(0f, hw * 0.84f)
                val my = layer.modularMarginY.coerceIn(0f, hh * 0.84f)
                val innerW = (w - 2f * mx).coerceAtLeast(1f)
                val innerH = (h - 2f * my).coerceAtLeast(1f)
                val gx = layer.modularGutterX.coerceIn(0f, innerW / (cols * 2f))
                val gy = layer.modularGutterY.coerceIn(0f, innerH / (rows * 2f))

                drawRect(symCol, Offset(-hw, -hh), Size(w, h), style = Stroke(width = sw * 1.2f))
                drawRect(accCol, Offset(-hw + mx, -hh + my), Size(innerW, innerH), style = Stroke(width = sw * 1.1f))

                val left = -hw + mx; val right = hw - mx; val top = -hh + my; val bottom = hh - my
                val colW = (innerW - gx * (cols - 1)) / cols
                for (c in 0 until cols) {
                    val x0 = left + c * (colW + gx)
                    val x1 = x0 + colW
                    if (c > 0) drawLine(mainCol, Offset(x0, top), Offset(x0, bottom), strokeWidth = sw)
                    if (c + 1 < cols) drawLine(mainCol, Offset(x1, top), Offset(x1, bottom), strokeWidth = sw)
                }
                val rowH = (innerH - gy * (rows - 1)) / rows
                for (r in 0 until rows) {
                    val y0 = top + r * (rowH + gy)
                    val y1 = y0 + rowH
                    if (r > 0) drawLine(mainCol, Offset(left, y0), Offset(right, y0), strokeWidth = sw)
                    if (r + 1 < rows) drawLine(mainCol, Offset(left, y1), Offset(right, y1), strokeWidth = sw)
                }
            }

            GridOverlayType.BASELINE -> {
                val step = layer.baselineStepPx.coerceIn(6f, 256f)
                val major = layer.baselineMajorEvery.coerceIn(2, 16)
                var y = -hh + ((layer.baselineOffsetY % step) + step) % step
                var idx = 0
                while (y <= hh + 0.5f) {
                    val isMaj = idx % major == 0
                    drawLine(
                        color = if (isMaj) accCol else mainCol,
                        start = Offset(-hw, y),
                        end = Offset(hw, y),
                        strokeWidth = if (isMaj) sw * 1.25f else sw
                    )
                    y += step
                    idx++
                }
                if (layer.baselineVerticalRhythm) {
                    var x = -hw
                    var vIdx = 0
                    while (x <= hw + 0.5f) {
                        val isMaj = vIdx % major == 0
                        drawLine(
                            color = if (isMaj) symCol else mainCol,
                            start = Offset(x, -hh),
                            end = Offset(x, hh),
                            strokeWidth = if (isMaj) sw * 1.15f else sw
                        )
                        x += step
                        vIdx++
                    }
                }
            }

            GridOverlayType.ISOMETRIC -> {
                val pitch = layer.isoPitchPx.coerceIn(16f, 256f)
                val tan30 = 1f / sqrt(3f)
                val dxStep = pitch * (sqrt(3f) * 0.5f)

                if (layer.isoVerticals) {
                    drawLine(symCol, Offset(0f, -hh), Offset(0f, hh), strokeWidth = sw * 1.15f)
                    var x = dxStep
                    while (x <= hw) {
                        drawLine(mainCol, Offset(x, -hh), Offset(x, hh), strokeWidth = sw)
                        drawLine(mainCol, Offset(-x, -hh), Offset(-x, hh), strokeWidth = sw)
                        x += dxStep
                    }
                }
                if (layer.isoHorizontals) {
                    drawLine(symCol, Offset(-hw, 0f), Offset(hw, 0f), strokeWidth = sw * 1.15f)
                    var y = pitch * 0.5f
                    while (y <= hh) {
                        drawLine(mainCol, Offset(-hw, y), Offset(hw, y), strokeWidth = sw)
                        drawLine(mainCol, Offset(-hw, -y), Offset(hw, -y), strokeWidth = sw)
                        y += pitch * 0.5f
                    }
                }

                val maxC = hh + hw * tan30
                val count = ceil(maxC / pitch).toInt()
                for (k in -count..count) {
                    val c = k * pitch
                    val col = if (k == 0) symCol else mainCol
                    val lw = if (k == 0) sw * 1.2f else sw
                    clipIsoLine(tan30, c, hw, hh)?.let { (a, b) -> drawLine(col, a, b, strokeWidth = lw) }
                    clipIsoLine(-tan30, c, hw, hh)?.let { (a, b) -> drawLine(col, a, b, strokeWidth = lw) }
                }
            }

            GridOverlayType.MODULOR -> {
                drawRect(mainCol, Offset(-hw, -hh), Size(w, h), style = Stroke(width = sw))
                val steps = layer.modulorSteps.coerceIn(2, 10)
                if (layer.modulorRed) {
                    var ratio = 1f / STACK_PHI
                    repeat(steps) {
                        val x = -hw + w * ratio
                        val y = -hh + h * ratio
                        drawLine(accCol, Offset(x, -hh), Offset(x, hh), strokeWidth = sw * 1.15f)
                        drawLine(accCol, Offset(-hw, y), Offset(hw, y), strokeWidth = sw * 1.15f)
                        ratio /= STACK_PHI
                    }
                }
                if (layer.modulorBlue) {
                    val blueCol = Color(0xFF5FA8FF).copy(alpha = (layer.opacity * 1.4f).coerceIn(0.15f, 1f))
                    var ratio = 1f / (STACK_PHI * 1.13137f)
                    repeat(steps) {
                        val x = hw - w * ratio
                        val y = hh - h * ratio
                        drawLine(blueCol, Offset(x, -hh), Offset(x, hh), strokeWidth = sw * 1.1f)
                        drawLine(blueCol, Offset(-hw, y), Offset(hw, y), strokeWidth = sw * 1.1f)
                        ratio /= STACK_PHI
                    }
                }
            }

            GridOverlayType.GOLDEN_RATIO -> {
                drawRect(mainCol, Offset(-hw, -hh), Size(w, h), style = Stroke(width = sw))
                if (layer.goldenPhiGrid) {
                    val r = 1f - (1f / STACK_PHI)
                    val x1 = -hw + w * r; val x2 = hw - w * r
                    val y1 = -hh + h * r; val y2 = hh - h * r
                    drawLine(mainCol, Offset(x1, -hh), Offset(x1, hh), strokeWidth = sw)
                    drawLine(mainCol, Offset(x2, -hh), Offset(x2, hh), strokeWidth = sw)
                    drawLine(mainCol, Offset(-hw, y1), Offset(hw, y1), strokeWidth = sw)
                    drawLine(mainCol, Offset(-hw, y2), Offset(hw, y2), strokeWidth = sw)
                }
                if (layer.goldenSpiral) {
                    val path = buildComposeGoldenSpiralPath(w, h, layer.goldenFlipH, layer.goldenFlipV)
                    drawPath(path, color = accCol, style = Stroke(width = sw * 1.35f))
                }
            }

            GridOverlayType.DYNAMIC_SYMMETRY -> {
                drawRect(mainCol, Offset(-hw, -hh), Size(w, h), style = Stroke(width = sw))
                if (layer.symmetryThirds) {
                    val tx = w / 3f; val ty = h / 3f
                    drawLine(mainCol, Offset(-hw + tx, -hh), Offset(-hw + tx, hh), strokeWidth = sw)
                    drawLine(mainCol, Offset(hw - tx, -hh), Offset(hw - tx, hh), strokeWidth = sw)
                    drawLine(mainCol, Offset(-hw, -hh + ty), Offset(hw, -hh + ty), strokeWidth = sw)
                    drawLine(mainCol, Offset(-hw, hh - ty), Offset(hw, hh - ty), strokeWidth = sw)
                }
                if (layer.symmetryDiagonals) {
                    drawLine(symCol, Offset(-hw, hh), Offset(hw, -hh), strokeWidth = sw * 1.25f)
                    drawLine(symCol, Offset(-hw, -hh), Offset(hw, hh), strokeWidth = sw * 1.25f)
                }
                if (layer.symmetryReciprocals) {
                    val (rx, ry) = reciprocalReach(w, h)
                    drawLine(accCol, Offset(-hw, -hh), Offset(-hw + rx, -hh + ry), strokeWidth = sw * 1.1f)
                    drawLine(accCol, Offset(hw, -hh), Offset(hw - rx, -hh + ry), strokeWidth = sw * 1.1f)
                    drawLine(accCol, Offset(-hw, hh), Offset(-hw + rx, hh - ry), strokeWidth = sw * 1.1f)
                    drawLine(accCol, Offset(hw, hh), Offset(hw - rx, hh - ry), strokeWidth = sw * 1.1f)
                }
            }

            GridOverlayType.ICON_KEYLINES -> {
                if (layer.iconSubgrid) {
                    val step = w / 12f
                    for (i in 0..12) {
                        val p = -hw + i * step
                        drawLine(mainCol, Offset(p, -hh), Offset(p, hh), strokeWidth = sw * 0.85f)
                        drawLine(mainCol, Offset(-hw, p), Offset(hw, p), strokeWidth = sw * 0.85f)
                    }
                }
                drawLine(symCol, Offset(-hw, 0f), Offset(hw, 0f), strokeWidth = sw * 1.15f)
                drawLine(symCol, Offset(0f, -hh), Offset(0f, hh), strokeWidth = sw * 1.15f)
                drawLine(symCol, Offset(-hw, -hh), Offset(hw, hh), strokeWidth = sw * 1.15f)
                drawLine(symCol, Offset(-hw, hh), Offset(hw, -hh), strokeWidth = sw * 1.15f)

                val maskSide = w * (72f / 108f)
                val cr = maskSide * layer.iconCornerRatio.coerceIn(0f, 0.5f)
                drawRoundRect(
                    color = accCol,
                    topLeft = Offset(-maskSide * 0.5f, -maskSide * 0.5f),
                    size = Size(maskSide, maskSide),
                    cornerRadius = CornerRadius(cr, cr),
                    style = Stroke(width = sw * 1.35f)
                )
                if (layer.iconSafeCircle) {
                    drawCircle(
                        color = accCol,
                        radius = w * (33f / 108f),
                        center = Offset.Zero,
                        style = Stroke(
                            width = sw * 1.25f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 6f), 0f)
                        )
                    )
                    drawCircle(symCol, w * (22f / 108f), Offset.Zero, style = Stroke(width = sw))
                }
                if (layer.iconKeylineRects) {
                    val sq = w * (52f / 108f)
                    val longEdge = w * (60f / 108f)
                    val shortEdge = w * (44f / 108f)
                    val kr = w * (4f / 108f)
                    drawRoundRect(symCol, Offset(-sq / 2f, -sq / 2f), Size(sq, sq), CornerRadius(kr, kr), style = Stroke(width = sw))
                    drawRoundRect(symCol, Offset(-longEdge / 2f, -shortEdge / 2f), Size(longEdge, shortEdge), CornerRadius(kr, kr), style = Stroke(width = sw))
                    drawRoundRect(symCol, Offset(-shortEdge / 2f, -longEdge / 2f), Size(shortEdge, longEdge), CornerRadius(kr, kr), style = Stroke(width = sw))
                }
            }

            GridOverlayType.NUQTA_PROPORTIONAL -> {
                val s = layer.nuqtaPx.coerceIn(QALAM_PX)
                val alphaDeg = layer.nuqtaPlacingAngleDeg.coerceIn(30f, 75f)
                val alphaRad = Math.toRadians(alphaDeg.toDouble()).toFloat()
                val sinA = sin(alphaRad)
                val cosA = cos(alphaRad)
                val dotH = s * (sinA + cosA)
                val alifN = layer.nuqtaAlifCount.coerceIn(3, 12)
                val descN = layer.nuqtaDescenderCount.coerceIn(1, 6)
                val gapN = layer.nuqtaLineGapCount.coerceIn(1, 8)
                val alifH = alifN * dotH
                val descH = descN * dotH
                val bandPitch = (alifN + descN + gapN) * dotH

                // Outer frame
                drawRect(mainCol, Offset(-hw, -hh), Size(w, h), style = Stroke(width = sw))

                // 1. Diagonal Nuqta Diamond Lattice
                if (layer.nuqtaDiamondLattice) {
                    // one spacing for both families, or the diamonds would not be square
                    val cell = thinned(s, sqrt(hw * hw + hh * hh), LATTICE_LINES)
                    val slopeA = -sinA / cosA.coerceAtLeast(1e-4f)
                    val stepCA = cell / cosA.coerceAtLeast(1e-4f)
                    val countA = ceil((hh + hw * kotlin.math.abs(slopeA)) / stepCA).toInt()
                    for (k in -countA..countA) {
                        clipIsoLine(slopeA, k * stepCA, hw, hh)?.let { (a, b) ->
                            drawLine(mainCol, a, b, strokeWidth = sw * 0.85f)
                        }
                    }

                    val slopeB = cosA / sinA.coerceAtLeast(1e-4f)
                    val stepCB = cell / sinA.coerceAtLeast(1e-4f)
                    val countB = ceil((hh + hw * kotlin.math.abs(slopeB)) / stepCB).toInt()
                    for (k in -countB..countB) {
                        clipIsoLine(slopeB, k * stepCB, hw, hh)?.let { (a, b) ->
                            drawLine(mainCol, a, b, strokeWidth = sw * 0.85f)
                        }
                    }
                }

                // Compute writing baseline positions
                val baselines = ArrayList<Float>()
                if (layer.nuqtaRepeatRows && bandPitch > 1f) {
                    val row = thinned(bandPitch, h, GUIDE_ROWS)
                    var y = -hh + alifH + dotH * 0.5f
                    while (y + descH <= hh + 0.5f) {
                        baselines.add(y)
                        y += row
                    }
                    if (baselines.isEmpty()) baselines.add((alifH - descH) * 0.5f)
                } else {
                    baselines.add((alifH - descH) * 0.5f)
                }

                val halfS = s * 0.5f
                for (baseY in baselines) {
                    val alifTopY = baseY - alifH
                    val descBotY = baseY + descH

                    // 2. Writing Baseline (Khatt al-Asas), Alif Ascender, & Descender Lines
                    if (layer.nuqtaScriptLines) {
                        if (baseY in -hh..hh) {
                            drawLine(accCol, Offset(-hw, baseY), Offset(hw, baseY), strokeWidth = sw * 1.45f)
                        }
                        if (alifTopY in -hh..hh) {
                            drawLine(symCol, Offset(-hw, alifTopY), Offset(hw, alifTopY), strokeWidth = sw * 1.25f)
                        }
                        if (descBotY in -hh..hh) {
                            drawLine(
                                color = symCol,
                                start = Offset(-hw, descBotY),
                                end = Offset(hw, descBotY),
                                strokeWidth = sw * 1.1f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                            )
                        }
                    }

                    // 3. RTL Stacked Nuqta Reference Ruler Column (Mizan al-Nuqat)
                    if (layer.nuqtaAlifRuler) {
                        val rulerX = hw - dotH * 1.15f
                        for (i in 0 until alifN) {
                            val cyD = baseY - (i + 0.5f) * dotH
                            if (cyD - dotH * 0.5f >= -hh && cyD + dotH * 0.5f <= hh) {
                                val diamond = buildDiamondPath(rulerX, cyD, halfS, sinA, cosA)
                                drawPath(diamond, color = accCol.copy(alpha = accCol.alpha * 0.25f))
                                drawPath(diamond, color = accCol, style = Stroke(width = sw * 1.2f))
                            }
                        }
                        for (j in 0 until descN) {
                            val cyD = baseY + (j + 0.5f) * dotH
                            if (cyD - dotH * 0.5f >= -hh && cyD + dotH * 0.5f <= hh) {
                                val diamond = buildDiamondPath(rulerX, cyD, halfS, sinA, cosA)
                                drawPath(diamond, color = symCol, style = Stroke(width = sw * 1.0f))
                            }
                        }
                    }

                    // 4. Ibn Muqla Alif-Diameter Proportional Circle
                    if (layer.nuqtaAlifCircle) {
                        val radius = alifH * 0.5f
                        drawCircle(
                            color = accCol,
                            radius = radius,
                            center = Offset(0f, baseY - radius),
                            style = Stroke(
                                width = sw * 1.3f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f), 0f)
                            )
                        )
                    }

                    // 5. Optional Nastaliq Sloped Kursi (الكرسي) descending word-seat guides
                    if (layer.nuqtaKursiSlopeDeg >= 0.5f) {
                        val slopeRad = Math.toRadians(layer.nuqtaKursiSlopeDeg.coerceIn(0.5f, 25f).toDouble()).toFloat()
                        val tanS = (sin(slopeRad) / cos(slopeRad)).coerceAtLeast(0.05f)
                        val bandTop = alifTopY.coerceAtLeast(-hh)
                        val bandBot = descBotY.coerceAtMost(hh)
                        if (bandBot > bandTop + 2f) {
                            val run = (bandBot - bandTop) / tanS
                            val pitchX = thinned((alifH * 0.95f).coerceAtLeast(s * 3f), w + run, ROW_SLANTS)
                            val kursiDash = PathEffect.dashPathEffect(floatArrayOf(7f, 6f), 0f)
                            var anchorX = hw
                            while (anchorX >= -hw - run) {
                                val x1 = anchorX.coerceIn(-hw, hw)
                                val y1 = bandTop + (anchorX - x1) * tanS
                                val x2 = (anchorX - run).coerceIn(-hw, hw)
                                val y2 = bandTop + (anchorX - x2) * tanS
                                if (y1 in (bandTop - 0.5f)..(bandBot + 0.5f) &&
                                    y2 in (bandTop - 0.5f)..(bandBot + 0.5f) &&
                                    kotlin.math.abs(x1 - x2) > 1f
                                ) {
                                    drawLine(
                                        color = accCol.copy(alpha = accCol.alpha * 0.72f),
                                        start = Offset(x1, y1),
                                        end = Offset(x2, y2),
                                        strokeWidth = sw * 0.95f,
                                        pathEffect = kursiDash
                                    )
                                }
                                anchorX -= pitchX
                            }
                        }
                    }
                }
            }

            GridOverlayType.HARAKAT_GUIDE -> {
                val sMain = layer.harakatMainQalamPx.coerceIn(QALAM_PX)
                val ratio = layer.harakatQalamRatio.coerceIn(0.25f, 0.75f)
                val sHar = sMain * ratio
                val sqrt2 = sqrt(2f)
                val dotH = sMain * sqrt2
                val hDotH = sHar * sqrt2

                val alifN = layer.harakatAlifCount.coerceIn(3, 12)
                val descN = layer.harakatDescenderCount.coerceIn(1, 6)
                val upH = layer.harakatUpperBandNuqtas.coerceIn(1f, 4f) * dotH
                val loH = layer.harakatLowerBandNuqtas.coerceIn(1f, 4f) * dotH
                val alifH = alifN * dotH
                val descH = descN * dotH
                val bandPitch = alifH + descH + upH + loH

                val baselines = ArrayList<Float>()
                if (layer.harakatRepeatRows && bandPitch > 1f) {
                    val row = thinned(bandPitch, h, GUIDE_ROWS)
                    var y = -hh + alifH + upH * 0.5f
                    while (y + descH <= hh + 0.5f) {
                        baselines.add(y)
                        y += row
                    }
                    if (baselines.isEmpty()) baselines.add((alifH - descH) * 0.5f)
                } else {
                    baselines.add((alifH - descH) * 0.5f)
                }

                val slantRad = Math.toRadians(layer.harakatFathaSlantDeg.coerceIn(25f, 60f).toDouble()).toFloat()
                val tanSlant = (sin(slantRad) / cos(slantRad)).coerceAtLeast(0.2f)
                val slantStepX = thinned((sMain * 2.2f).coerceAtLeast(24f), w, ROW_SLANTS)
                val sin45 = sqrt(0.5f)

                for (baseY in baselines) {
                    val alifTopY = baseY - alifH
                    val upperTop = (alifTopY - upH * 0.40f).coerceAtLeast(-hh)
                    val upperMid = (alifTopY + upH * 0.25f).coerceIn(-hh, hh)
                    val upperBot = (alifTopY + upH * 0.85f).coerceIn(-hh, hh)
                    val lowerTop = (baseY + dotH * 0.45f).coerceIn(-hh, hh)
                    val lowerBot = (baseY + descH + loH * 0.35f).coerceAtMost(hh)

                    if (layer.harakatShowUpperBand && upperBot > upperTop + 2f) {
                        drawRect(
                            color = mainCol.copy(alpha = mainCol.alpha * 0.14f),
                            topLeft = Offset(-hw, upperTop),
                            size = Size(w, upperBot - upperTop)
                        )
                        drawLine(accCol, Offset(-hw, upperTop), Offset(hw, upperTop), strokeWidth = sw * 1.2f)
                        drawLine(mainCol, Offset(-hw, upperMid), Offset(hw, upperMid), strokeWidth = sw * 0.9f)
                        drawLine(accCol, Offset(-hw, upperBot), Offset(hw, upperBot), strokeWidth = sw * 1.2f)

                        if (layer.harakatShowSlantGuides) {
                            forEachSlant(hw, upperTop, upperBot, tanSlant, slantStepX) { x1, y1, x2, y2 ->
                                drawLine(mainCol, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw * 0.8f)
                            }
                        }
                    }

                    if (layer.harakatShowLowerBand && lowerBot > lowerTop + 2f) {
                        drawRect(
                            color = mainCol.copy(alpha = mainCol.alpha * 0.14f),
                            topLeft = Offset(-hw, lowerTop),
                            size = Size(w, lowerBot - lowerTop)
                        )
                        drawLine(accCol, Offset(-hw, lowerTop), Offset(hw, lowerTop), strokeWidth = sw * 1.2f)
                        drawLine(accCol, Offset(-hw, lowerBot), Offset(hw, lowerBot), strokeWidth = sw * 1.2f)

                        if (layer.harakatShowSlantGuides) {
                            forEachSlant(hw, lowerTop, lowerBot, tanSlant, slantStepX) { x1, y1, x2, y2 ->
                                drawLine(mainCol, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw * 0.8f)
                            }
                        }
                    }

                    if (layer.harakatShowRatioRuler) {
                        val mainX = hw - dotH * 2.4f
                        val subX = hw - dotH * 1.1f
                        val cyRef = (upperTop + upperBot) * 0.5f
                        val mainDia = buildDiamondPath(mainX, cyRef, sMain * 0.5f, sin45, sin45)
                        drawPath(mainDia, color = symCol, style = Stroke(width = sw * 1.1f))

                        val subTop = buildDiamondPath(subX, cyRef - hDotH * 0.5f, sHar * 0.5f, sin45, sin45)
                        val subBot = buildDiamondPath(subX, cyRef + hDotH * 0.5f, sHar * 0.5f, sin45, sin45)
                        drawPath(subTop, color = accCol.copy(alpha = accCol.alpha * 0.3f))
                        drawPath(subTop, color = accCol, style = Stroke(width = sw * 1.2f))
                        drawPath(subBot, color = accCol.copy(alpha = accCol.alpha * 0.3f))
                        drawPath(subBot, color = accCol, style = Stroke(width = sw * 1.2f))
                    }
                }
            }

            GridOverlayType.CALLIGRAPHY_LAWHA -> {
                val minEdge = min(w, h)
                val margin = minEdge * layer.lawhaMarginRatio.coerceIn(0f, MARGIN_MOST)
                val gap = layer.lawhaJadwalGapPx.coerceIn(4f, 64f)

                drawRect(mainCol, Offset(-hw, -hh), Size(w, h), style = Stroke(width = sw))
                val ox = (hw - margin).coerceAtLeast(12f)
                val oy = (hh - margin).coerceAtLeast(12f)
                drawRect(accCol, Offset(-ox, -oy), Size(ox * 2f, oy * 2f), style = Stroke(width = sw * 1.4f))

                val ix = (ox - gap).coerceAtLeast(8f)
                val iy = (oy - gap).coerceAtLeast(8f)
                drawRect(accCol, Offset(-ix, -iy), Size(ix * 2f, iy * 2f), style = Stroke(width = sw * 1.15f))

                // Subtle inner symmetry axes
                drawLine(mainCol, Offset(-ix, 0f), Offset(ix, 0f), strokeWidth = sw * 0.8f)
                drawLine(mainCol, Offset(0f, -iy), Offset(0f, iy), strokeWidth = sw * 0.8f)

                if (layer.lawhaCornerTicks) {
                    val sin45 = sqrt(0.5f)
                    val tick = gap * 1.4f
                    for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) {
                        drawLine(symCol, Offset(sx * ox, sy * oy), Offset(sx * (ox - tick), sy * (oy - tick)), strokeWidth = sw)
                        val dia = buildDiamondPath(sx * (ox - gap * 0.5f), sy * (oy - gap * 0.5f), gap * 0.28f, sin45, sin45)
                        drawPath(dia, color = accCol, style = Stroke(width = sw))
                    }
                }

                if (layer.lawhaShowShamsa) {
                    val r = (iy * 2f) * layer.lawhaShamsaRadiusRatio.coerceIn(0.15f, 0.48f)
                    drawCircle(
                        color = accCol,
                        radius = r,
                        center = Offset.Zero,
                        style = Stroke(width = sw * 1.3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 6f), 0f))
                    )
                    drawCircle(symCol, r / STACK_PHI, Offset.Zero, style = Stroke(width = sw))
                }
            }
        }
    }
}

private fun buildDiamondPath(cx: Float, cy: Float, halfS: Float, sinA: Float, cosA: Float): Path {
    val corners = arrayOf(
        -halfS to -halfS,
        halfS to -halfS,
        halfS to halfS,
        -halfS to halfS
    )
    return Path().apply {
        corners.forEachIndexed { idx, (px, py) ->
            val rx = cx + px * cosA - py * sinA
            val ry = cy + px * sinA + py * cosA
            if (idx == 0) moveTo(rx, ry) else lineTo(rx, ry)
        }
        close()
    }
}

/** As clip_line_to_rect in stack.rs, which strokes snap by. */
internal fun clipIsoLine(slope: Float, intercept: Float, hw: Float, hh: Float): Pair<Offset, Offset>? {
    // Clipped along x, so a line through a corner is neither lost nor counted twice.
    var from = -hw
    var to = hw
    if (abs(slope) > 1e-5f) {
        val a = (-hh - intercept) / slope
        val b = (hh - intercept) / slope
        from = maxOf(from, minOf(a, b))
        to = minOf(to, maxOf(a, b))
    } else if (abs(intercept) > hh) return null
    if (to - from < 1e-3f) return null
    fun at(x: Float) = Offset(x, (slope * x + intercept).coerceIn(-hh, hh))
    return at(from) to at(to)
}

private fun buildComposeGoldenSpiralPath(w: Float, h: Float, flipH: Boolean, flipV: Boolean): Path =
    Path().apply {
        goldenSpiralPoints(w, h, flipH, flipV).forEachIndexed { i, p ->
            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
    }

/** As build_golden_spiral_points in stack.rs. */
internal fun goldenSpiralPoints(w: Float, h: Float, flipH: Boolean, flipV: Boolean): List<Offset> {
    val points = ArrayList<Offset>()
    var end: Offset? = null
    // The first square is cut from the width. On a portrait page the spiral is
    // laid out on its side, then mirrored about the diagonal.
    val portrait = h > w
    var rw = if (portrait) h else w
    var rh = if (portrait) w else h
    var x0 = -rw * 0.5f
    var y0 = -rh * 0.5f

    for (step in 0 until 7) {
        val sq = min(rw, rh)
        if (sq < 2f) break
        val (cx, cy, startAng) = when (step % 4) {
            0 -> { val c = Triple(x0 + sq, y0 + sq, PI.toFloat()); x0 += sq; rw -= sq; c }
            1 -> { val c = Triple(x0, y0 + sq, -(PI / 2.0).toFloat()); y0 += sq; rh -= sq; c }
            2 -> { val c = Triple(x0 + rw - sq, y0, 0f); rw -= sq; c }
            else -> { val c = Triple(x0 + sq, y0 + rh - sq, (PI / 2.0).toFloat()); rh -= sq; c }
        }
        // Squares cut from a page of other proportions stop meeting: the spiral ends there.
        fun at(a: Float) = Offset(cx + sq * cos(a), cy + sq * sin(a))
        if (end?.let { (it - at(startAng)).getDistance() > 0.5f } == true) break
        end = at(startAng + (PI / 2.0).toFloat())
        val segs = 16
        for (i in 0..segs) {
            val a = startAng + (PI / 2.0).toFloat() * (i / segs.toFloat())
            val (px, py) = at(a)
            val lx = if (portrait) py else px
            val ly = if (portrait) px else py
            points += Offset(if (flipH) -lx else lx, if (flipV) -ly else ly)
        }
    }
    return points
}

/**
 * Full stackable overlay switcher & inspector drawer for MatePad Pro 13.2.
 */
@Composable
fun GridOverlayStackPanel(
    layers: List<StackOverlayLayer>,
    selectedLayerId: String?,
    customPresets: List<StackPresetEntry>,
    onLayersChange: (List<StackOverlayLayer>) -> Unit,
    onSelectLayer: (String?) -> Unit,
    onSavePreset: (String, List<StackOverlayLayer>) -> Unit,
    onDeletePreset: (StackPresetEntry) -> Unit,
    onExportStackSvg: () -> Unit,
    onBuildShapes: () -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    /** What is being dragged: its changes are one step for Undo. None once let go. */
    onHold: (Any?) -> Unit,
    /** The canvas's size, px. */
    page: Size,
    modifier: Modifier = Modifier
) {
    var browsing by remember { mutableStateOf(false) }
    if (browsing) GridCatalog(customPresets, layers.size, { browsing = false }, onDeletePreset) { preset, replace ->
        val next = preset.layers.map { it.copy(id = UUID.randomUUID().toString().take(8)) }
        onLayersChange(if (replace) next else layers + next)
        onSelectLayer(next.firstOrNull()?.id)
        browsing = false
    }
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) SaveGridsDialog(customPresets.map { it.name }, { naming = false }) { onSavePreset(it, layers) }
    val selected = layers.firstOrNull { it.id == selectedLayerId } ?: layers.firstOrNull()
    val swatches = listOf(
        Color(0xFFF6EBD6), // Warm Ivory
        Color(0xFF111318), // Ink Black
        Color(0xFFDF8856), // Brushed Copper
        Color(0xFF5FA8FF)  // Blueprint Cyan
    )

    fun updateLayer(updated: StackOverlayLayer) {
        onLayersChange(layers.map { if (it.id == updated.id) updated else it })
    }

    @Composable
    fun LabeledSlider(
        label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueLabel: String, onChange: (Float) -> Unit
    ) = StackSlider(label, value, range, valueLabel, { onHold(null) }) {
        onHold(selected?.id to label)
        onChange(it)
    }

    Surface(
        modifier = modifier.widthIn(min = 360.dp, max = 440.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF1A1C22),
        tonalElevation = 8.dp
    ) {
        val sliderHeld = remember { mutableStateOf(false) }
        CompositionLocalProvider(LocalSliderHeld provides sliderHeld) { Column(
            modifier = Modifier
                .padding(20.dp)
                .steadyScroll(sliderHeld),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Grid & Layout Overlays",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${layers.count { it.visible }} active • stackable transforms",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF9AA2B4)
                    )
                }
                Button(
                    onClick = onExportStackSvg,
                    enabled = layers.any { it.visible }
                ) {
                    Text("Export SVG")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = canUndo, onClick = onUndo) { Text("Undo · تراجع") }
                TextButton(enabled = canRedo, onClick = onRedo) { Text("Redo · إعادة") }
            }
            Button(onClick = { browsing = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Grid presets  ·  مكتبة الشبكات")
            }
            FilledTonalButton(onClick = onBuildShapes, modifier = Modifier.fillMaxWidth()) {
                Text("Shape Builder  ·  منشئ الأشكال")
            }
            Text("47 logo grids  ·  Arabic & Farsi  ·  Lined paper", color = Color(0xFFB0C3D4),
                style = MaterialTheme.typography.labelSmall)
            // 2. Active Overlay Stack (z-order, eye, lock, reorder, delete)
            if (layers.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF12141A),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        layers.forEachIndexed { idx, layer ->
                            val isSel = layer.id == selected?.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSel) Color(0xFF252A38) else Color.Transparent)
                                    .clickable { onSelectLayer(layer.id) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = layer.name,
                                        color = if (layer.visible) Color.White else Color(0xFF6E768A),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                    Text(
                                        text = "${layer.type.badge} • ${when {
                                            layer.locked -> "Locked"
                                            layer.id == selectedLayerId -> "Drag/Pinch"
                                            else -> "Unlocked, tap to move"
                                        }}",
                                        color = Color(0xFF8C94A6),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    TextButton(
                                        onClick = { updateLayer(layer.copy(visible = !layer.visible)) },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) { Text(if (layer.visible) "Hide" else "Show") }

                                    TextButton(
                                        onClick = {
                                            // only the selected layer moves
                                            if (layer.locked) onSelectLayer(layer.id)
                                            updateLayer(layer.copy(locked = !layer.locked))
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) { Text(if (layer.locked) "Unlock" else "Lock") }

                                    if (idx > 0) {
                                        TextButton(
                                            onClick = {
                                                val mut = layers.toMutableList()
                                                val item = mut.removeAt(idx)
                                                mut.add(idx - 1, item)
                                                onLayersChange(mut)
                                            },
                                            contentPadding = PaddingValues(horizontal = 4.dp)
                                        ) { Text("↑") }
                                    }
                                    TextButton(
                                        onClick = {
                                            val remaining = layers.filterNot { it.id == layer.id }
                                            onLayersChange(remaining)
                                            if (isSel) onSelectLayer(remaining.firstOrNull()?.id)
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) { Text("×", color = Color(0xFFFF8888)) }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Selected Layer Controls
            selected?.let { cur ->
                HorizontalDivider(color = Color(0xFF2B303C))
                Text(
                    text = "Settings: ${cur.name}",
                    color = Color(0xFFDF8856),
                    fontWeight = FontWeight.SemiBold
                )

                when (cur.type) {
                    GridOverlayType.CONSTRUCTION_PLATE -> {
                        LabeledSlider("Scale", cur.widthFraction, .15f..1.5f, "${(cur.widthFraction * 100).roundToInt()}%") {
                            updateLayer(cur.copy(widthFraction = it, heightFraction = it))
                        }
                        LabeledSlider("Rotation", cur.rotationDeg.coerceIn(-360f, 360f), -360f..360f, "${cur.rotationDeg.roundToInt()}°") {
                            updateLayer(cur.copy(rotationDeg = it))
                        }
                    }
                    GridOverlayType.LOGO_CONSTRUCTION -> {
                        LabeledSlider("Divisions", cur.logoDivisions.toFloat(), 6f..24f, "${cur.logoDivisions}×${cur.logoDivisions}") {
                            updateLayer(cur.copy(logoDivisions = it.roundToInt().coerceIn(6, 24)))
                        }
                        StackToggle("6:4:3 Harmonic Circles", cur.showHarmonicCircles) {
                            updateLayer(cur.copy(showHarmonicCircles = it))
                        }
                        StackToggle("Golden Circle (1/φ)", cur.showGoldenCircle) {
                            updateLayer(cur.copy(showGoldenCircle = it))
                        }
                    }
                    GridOverlayType.MODULAR -> {
                        LabeledSlider("Columns", cur.modularColumns.toFloat(), 2f..24f, "${cur.modularColumns}") {
                            updateLayer(cur.copy(modularColumns = it.roundToInt()))
                        }
                        LabeledSlider("Rows", cur.modularRows.toFloat(), 2f..24f, "${cur.modularRows}") {
                            updateLayer(cur.copy(modularRows = it.roundToInt()))
                        }
                        // (as wide as the page asks: 160 px was next to nothing on a large one)
                        val short = min(cur.sizeOn(page).width, cur.sizeOn(page).height)
                        LabeledSlider("Gutter", cur.modularGutterX, 0f..max(96f, short * .1f), "${cur.modularGutterX.roundToInt()} px") {
                            updateLayer(cur.copy(modularGutterX = it, modularGutterY = it))
                        }
                        LabeledSlider("Inner margin · الهامش الداخلي", cur.modularMarginX, 0f..max(160f, short * MARGIN_MOST), "${cur.modularMarginX.roundToInt()} px") {
                            updateLayer(cur.copy(modularMarginX = it, modularMarginY = it))
                        }
                    }
                    GridOverlayType.BASELINE -> {
                        LabeledSlider("Baseline Step", cur.baselineStepPx, 8f..128f, "${cur.baselineStepPx.roundToInt()} px") {
                            updateLayer(cur.copy(baselineStepPx = it))
                        }
                        LabeledSlider("Major Accent Every", cur.baselineMajorEvery.toFloat(), 2f..12f, "${cur.baselineMajorEvery} lines") {
                            updateLayer(cur.copy(baselineMajorEvery = it.roundToInt()))
                        }
                        StackToggle("Vertical Rhythm Lines", cur.baselineVerticalRhythm) {
                            updateLayer(cur.copy(baselineVerticalRhythm = it))
                        }
                    }
                    GridOverlayType.ISOMETRIC -> {
                        LabeledSlider("Cell Pitch", cur.isoPitchPx, 20f..180f, "${cur.isoPitchPx.roundToInt()} px") {
                            updateLayer(cur.copy(isoPitchPx = it))
                        }
                        StackToggle("Vertical Axes", cur.isoVerticals) { updateLayer(cur.copy(isoVerticals = it)) }
                        StackToggle("Horizontal Hex Axes", cur.isoHorizontals) { updateLayer(cur.copy(isoHorizontals = it)) }
                    }
                    GridOverlayType.MODULOR -> {
                        LabeledSlider("Harmonic Steps", cur.modulorSteps.toFloat(), 2f..10f, "${cur.modulorSteps}") {
                            updateLayer(cur.copy(modulorSteps = it.roundToInt()))
                        }
                        StackToggle("Red Series (φ)", cur.modulorRed) { updateLayer(cur.copy(modulorRed = it)) }
                        StackToggle("Blue Series (Double φ)", cur.modulorBlue) { updateLayer(cur.copy(modulorBlue = it)) }
                    }
                    GridOverlayType.GOLDEN_RATIO -> {
                        StackToggle("Phi Grid (1 : 0.618 : 1)", cur.goldenPhiGrid) { updateLayer(cur.copy(goldenPhiGrid = it)) }
                        StackToggle("Fibonacci Golden Spiral", cur.goldenSpiral) { updateLayer(cur.copy(goldenSpiral = it)) }
                        StackToggle("Flip Spiral Horizontally", cur.goldenFlipH) { updateLayer(cur.copy(goldenFlipH = it)) }
                        StackToggle("Flip Spiral Vertically", cur.goldenFlipV) { updateLayer(cur.copy(goldenFlipV = it)) }
                    }
                    GridOverlayType.DYNAMIC_SYMMETRY -> {
                        StackToggle("Rule of Thirds", cur.symmetryThirds) { updateLayer(cur.copy(symmetryThirds = it)) }
                        StackToggle("Baroque & Sinister Diagonals", cur.symmetryDiagonals) { updateLayer(cur.copy(symmetryDiagonals = it)) }
                        StackToggle("Reciprocal Diagonals", cur.symmetryReciprocals) { updateLayer(cur.copy(symmetryReciprocals = it)) }
                    }
                    GridOverlayType.ICON_KEYLINES -> {
                        StackToggle("12×12 Fine Subgrid", cur.iconSubgrid) { updateLayer(cur.copy(iconSubgrid = it)) }
                        StackToggle("66dp Safe-Zone Circle", cur.iconSafeCircle) { updateLayer(cur.copy(iconSafeCircle = it)) }
                        StackToggle("Square/Portrait/Landscape Keylines", cur.iconKeylineRects) { updateLayer(cur.copy(iconKeylineRects = it)) }
                        LabeledSlider("Squircle Corner Ratio", cur.iconCornerRatio, 0.05f..0.45f, String.format("%.2f", cur.iconCornerRatio)) {
                            updateLayer(cur.copy(iconCornerRatio = it))
                        }
                    }
                    GridOverlayType.NUQTA_PROPORTIONAL -> {
                        Text("Script Proportion Preset (ميزان النقط)", color = Color(0xFFD5DAE5), style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            NuqtaScriptPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = cur.nuqtaAlifCount == preset.alifNuqtas && cur.nuqtaDescenderCount == preset.descenderNuqtas,
                                    onClick = {
                                        updateLayer(
                                            cur.copy(
                                                name = "Nuqta — ${preset.label}",
                                                nuqtaAlifCount = preset.alifNuqtas,
                                                nuqtaDescenderCount = preset.descenderNuqtas,
                                                nuqtaPx = preset.defaultNuqtaPx,
                                                nuqtaKursiSlopeDeg = preset.defaultKursiSlopeDeg
                                            )
                                        )
                                    },
                                    label = { Text(preset.label) }
                                )
                            }
                        }
                        LabeledSlider("Nuqta Size (Qalam Width)", cur.nuqtaPx, QALAM_PX, "${cur.nuqtaPx.roundToInt()} px") {
                            updateLayer(cur.copy(nuqtaPx = it, syncToActiveQalam = false))
                        }
                        LabeledSlider("Diamond Placing Angle (α)", cur.nuqtaPlacingAngleDeg, 30f..75f, "${cur.nuqtaPlacingAngleDeg.roundToInt()}°") {
                            updateLayer(cur.copy(nuqtaPlacingAngleDeg = it))
                        }
                        LabeledSlider("Alif Height", cur.nuqtaAlifCount.toFloat(), 3f..12f, "${cur.nuqtaAlifCount} nuqtas") {
                            updateLayer(cur.copy(nuqtaAlifCount = it.roundToInt().coerceIn(3, 12)))
                        }
                        LabeledSlider("Descender Depth", cur.nuqtaDescenderCount.toFloat(), 1f..6f, "${cur.nuqtaDescenderCount} nuqtas") {
                            updateLayer(cur.copy(nuqtaDescenderCount = it.roundToInt().coerceIn(1, 6)))
                        }
                        StackToggle("Diagonal Diamond Lattice", cur.nuqtaDiamondLattice) { updateLayer(cur.copy(nuqtaDiamondLattice = it)) }
                        StackToggle("Baseline / Alif / Descender Lines", cur.nuqtaScriptLines) { updateLayer(cur.copy(nuqtaScriptLines = it)) }
                        StackToggle("RTL Stacked Alif Nuqta Ruler", cur.nuqtaAlifRuler) { updateLayer(cur.copy(nuqtaAlifRuler = it)) }
                        StackToggle("Ibn Muqla Alif Circle", cur.nuqtaAlifCircle) { updateLayer(cur.copy(nuqtaAlifCircle = it)) }
                        LabeledSlider(
                            "Nastaliq Kursi Slope (الكرسي)",
                            cur.nuqtaKursiSlopeDeg,
                            0f..20f,
                            if (cur.nuqtaKursiSlopeDeg < 0.5f) "Off (0°)" else String.format("%.1f°", cur.nuqtaKursiSlopeDeg)
                        ) { updateLayer(cur.copy(nuqtaKursiSlopeDeg = it)) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = cur.nuqtaKursiSlopeDeg < 0.5f,
                                onClick = { updateLayer(cur.copy(nuqtaKursiSlopeDeg = 0f)) },
                                label = { Text("Flat (0°)") }
                            )
                            FilterChip(
                                selected = kotlin.math.abs(cur.nuqtaKursiSlopeDeg - 13.5f) < 1f,
                                onClick = { updateLayer(cur.copy(nuqtaKursiSlopeDeg = 13.5f)) },
                                label = { Text("Nastaliq (13.5°)") }
                            )
                        }
                        StackToggle("Auto-Sync to Active Qalam Size", cur.syncToActiveQalam) { updateLayer(cur.copy(syncToActiveQalam = it)) }
                        StackToggle("Repeat Mashq Writing Rows", cur.nuqtaRepeatRows) { updateLayer(cur.copy(nuqtaRepeatRows = it)) }
                    }
                    GridOverlayType.HARAKAT_GUIDE -> {
                        Text("Harakat Qalam Ratio (نسبة قلم التشكيل)", color = Color(0xFFD5DAE5), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                Triple("1/3 Thuluth/Diwani", 0.33f, 7),
                                Triple("1/2 Naskh/Kufic", 0.50f, 5),
                                Triple("2/3 Fine", 0.66f, 5)
                            ).forEach { (label, ratio, alifN) ->
                                FilterChip(
                                    selected = kotlin.math.abs(cur.harakatQalamRatio - ratio) < 0.04f,
                                    onClick = {
                                        updateLayer(
                                            cur.copy(
                                                name = "Harakat ($label)",
                                                harakatQalamRatio = ratio,
                                                harakatAlifCount = alifN
                                            )
                                        )
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                        LabeledSlider("Main Qalam Width", cur.harakatMainQalamPx, QALAM_PX, "${cur.harakatMainQalamPx.roundToInt()} px") {
                            updateLayer(cur.copy(harakatMainQalamPx = it, syncToActiveQalam = false))
                        }
                        LabeledSlider("Harakat Qalam Ratio", cur.harakatQalamRatio, 0.25f..0.75f, "${(cur.harakatQalamRatio * 100).roundToInt()}% (${(cur.harakatMainQalamPx * cur.harakatQalamRatio).roundToInt()} px)") {
                            updateLayer(cur.copy(harakatQalamRatio = it))
                        }
                        LabeledSlider("Fatha / Kasra Slant Angle", cur.harakatFathaSlantDeg, 25f..60f, "${cur.harakatFathaSlantDeg.roundToInt()}°") {
                            updateLayer(cur.copy(harakatFathaSlantDeg = it))
                        }
                        LabeledSlider("Alif Height Alignment", cur.harakatAlifCount.toFloat(), 3f..12f, "${cur.harakatAlifCount} nuqtas") {
                            updateLayer(cur.copy(harakatAlifCount = it.roundToInt().coerceIn(3, 12)))
                        }
                        StackToggle("Upper Harakat Band (علوي)", cur.harakatShowUpperBand) { updateLayer(cur.copy(harakatShowUpperBand = it)) }
                        StackToggle("Lower Harakat Band (سفلي)", cur.harakatShowLowerBand) { updateLayer(cur.copy(harakatShowLowerBand = it)) }
                        StackToggle("Parallel Fatha/Kasra Slant Guides", cur.harakatShowSlantGuides) { updateLayer(cur.copy(harakatShowSlantGuides = it)) }
                        StackToggle("RTL Main vs. Harakat Ratio Diamonds", cur.harakatShowRatioRuler) { updateLayer(cur.copy(harakatShowRatioRuler = it)) }
                        StackToggle("Auto-Sync to Active Qalam Size", cur.syncToActiveQalam) { updateLayer(cur.copy(syncToActiveQalam = it)) }
                        StackToggle("Repeat Mashq Rows", cur.harakatRepeatRows) { updateLayer(cur.copy(harakatRepeatRows = it)) }
                    }
                    GridOverlayType.CALLIGRAPHY_LAWHA -> {
                        LabeledSlider("Outer Margin Ratio", cur.lawhaMarginRatio, 0f..MARGIN_MOST, "${(cur.lawhaMarginRatio * 100).roundToInt()}%") {
                            updateLayer(cur.copy(lawhaMarginRatio = it))
                        }
                        LabeledSlider("Double Jadwal Gap", cur.lawhaJadwalGapPx, 4f..48f, "${cur.lawhaJadwalGapPx.roundToInt()} px") {
                            updateLayer(cur.copy(lawhaJadwalGapPx = it))
                        }
                        StackToggle("Centered Shamsa Medallion (شمسة)", cur.lawhaShowShamsa) {
                            updateLayer(cur.copy(lawhaShowShamsa = it))
                        }
                        if (cur.lawhaShowShamsa) {
                            LabeledSlider("Shamsa Radius Ratio", cur.lawhaShamsaRadiusRatio, 0.15f..0.48f, "${(cur.lawhaShamsaRadiusRatio * 100).roundToInt()}%") {
                                updateLayer(cur.copy(lawhaShamsaRadiusRatio = it))
                            }
                        }
                        StackToggle("Corner Tarsim Diamonds", cur.lawhaCornerTicks) {
                            updateLayer(cur.copy(lawhaCornerTicks = it))
                        }
                    }
                }

                EdgeControls(cur, page, ::updateLayer) { label, value, range, shown, onChange ->
                    LabeledSlider(label, value, range, shown, onChange)
                }

                StackToggle("Magnetic Stroke Snap", cur.snapEnabled) {
                    updateLayer(cur.copy(snapEnabled = it))
                }
                LabeledSlider("Opacity", cur.opacity, 0.05f..1.0f, "${(cur.opacity * 100).roundToInt()}%") {
                    updateLayer(cur.copy(opacity = it))
                }
                LabeledSlider("Line Width", cur.strokeWidthPx, 1.0f..6.0f, String.format("%.1f px", cur.strokeWidthPx)) {
                    updateLayer(cur.copy(strokeWidthPx = it))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Color", color = Color(0xFFD5DAE5))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        swatches.forEach { sw ->
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(sw)
                                    .border(
                                        width = if (cur.lineColor.toArgb() == sw.toArgb()) 2.5.dp else 1.dp,
                                        color = if (cur.lineColor.toArgb() == sw.toArgb()) Color(0xFFDF8856) else Color(0xFF475063),
                                        shape = CircleShape
                                    )
                                    .clickable { updateLayer(cur.copy(lineColor = sw)) }
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        updateLayer(
                            cur.copy(
                                centerXFraction = 0.5f,
                                centerYFraction = 0.5f,
                                rotationDeg = 0f
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Reset Layer Position & Rotation")
                }
            }

            HorizontalDivider(color = Color(0xFF2B303C))
            FilledTonalButton(onClick = { naming = true }, enabled = layers.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("Save to My grids  ·  حفظ في شبكاتي")
            }
        } }
    }
}

/** Asks what to call the stack, and again before a name already [taken] replaces those grids. */
@Composable
private fun SaveGridsDialog(taken: List<String>, close: () -> Unit, save: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    val wanted = name.trim()
    val replaces = asked == wanted
    fun done() {
        if (wanted.isEmpty()) return
        if (wanted in taken && !replaces) asked = wanted else {
            save(wanted)
            close()
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Save to My grids · حفظ في شبكاتي") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name · الاسم") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() })
                )
                if (replaces) {
                    Text("“$wanted” is already in My grids. Replace it?")
                    Text("«$wanted» محفوظة في شبكاتي من قبل. هل تريد استبدالها؟")
                }
            }
        },
        confirmButton = {
            Button(enabled = wanted.isNotEmpty(), onClick = ::done) {
                Text(if (replaces) "Replace · استبدال" else "Save · حفظ")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel · إلغاء") } }
    )
}

/** The [layer]'s margins on the [page], and its bleed past it: all sides alike, or each on its own. */
@Composable
private fun EdgeControls(
    layer: StackOverlayLayer,
    page: Size,
    update: (StackOverlayLayer) -> Unit,
    slider: @Composable (String, Float, ClosedFloatingPointRange<Float>, String, (Float) -> Unit) -> Unit
) {
    val short = min(page.width, page.height)
    if (short <= 0f) return
    val edges = layer.edges(page)
    var apart by remember(layer.id) { mutableStateOf(!layer.type.isSquare && !edges.paired) }
    // one moved on the canvas meanwhile too: a single slider would put it back in the middle
    LaunchedEffect(layer.id, edges.paired) { if (!layer.type.isSquare && !edges.paired) apart = true }
    fun set(next: GridEdges) = update(layer.withEdges(next, page))
    val most = short * MARGIN_MOST
    val past = short * BLEED_MOST
    // (a turned grid's are its own sides', before it was turned)
    Text("Margins & bleed · الهوامش والنزف" + if (layer.rotationDeg % 360f != 0f) " (before turning · قبل التدوير)" else "", color = Color(0xFFDF8856), fontWeight = FontWeight.SemiBold)
    if (apart) {
        slider("Left · يسار", edges.left, -past..most, edgeLabel(edges.left)) { set(edges.copy(left = sideWithin(it, edges.right, page.width))) }
        slider("Right · يمين", edges.right, -past..most, edgeLabel(edges.right)) { set(edges.copy(right = sideWithin(it, edges.left, page.width))) }
        slider("Top · أعلى", edges.top, -past..most, edgeLabel(edges.top)) { set(edges.copy(top = sideWithin(it, edges.bottom, page.height))) }
        slider("Bottom · أسفل", edges.bottom, -past..most, edgeLabel(edges.bottom)) { set(edges.copy(bottom = sideWithin(it, edges.top, page.height))) }
    } else {
        slider("Margin · الهامش", edges.margin, 0f..most, "${edges.margin.roundToInt()} px") { set(GridEdges.all(it)) }
        slider("Bleed past the page · النزف", edges.bleed, 0f..past, "${edges.bleed.roundToInt()} px") { set(GridEdges.all(-it)) }
    }
    if (!layer.type.isSquare) StackToggle("Each side on its own · كل جهة على حدة", apart) { apart = it }
}

@Composable
private fun StackSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onLetGo: () -> Unit,
    onChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // (the name gives way: a value that broke in two pushed the sliders down)
            Text(label, Modifier.weight(1f).padding(end = 8.dp), color = Color(0xFFD5DAE5))
            Text(valueLabel, color = Color(0xFF9AA2B4), maxLines = 1, softWrap = false)
        }
        SteadySlider(value, onChange, range, onValueChangeFinished = onLetGo)
    }
}

@Composable
private fun StackToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color(0xFFD5DAE5))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
