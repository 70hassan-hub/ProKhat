package com.prokhat.ui

import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.RequestDisallowInterceptTouchEvent
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.procraft.canvas.penSamples
import io.github.artcraftandroid.procraft.core.PadStroke
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

const val FACTORY_ARABIC_SET_ID = "factory_arabic_calligraphy"

/** The least the studio's three panes fit side by side in. */
private val StudioLeastWidth = 720.dp

/** How tall the test pad is in a settings pane [pane] tall: a short one keeps more than half for the settings. */
internal fun studioPadHeight(pane: Dp): Dp =
    minOf(170.dp, maxOf(pane * 0.36f, minOf(96.dp, pane * 0.45f))).coerceAtLeast(0.dp)

enum class QalamAngleMode(val label: String) {
    FIXED_QATTAH("Fixed Qattah"),
    AZIMUTH_BLENDED("Blended Azimuth"),
    AZIMUTH_FOLLOW("Full Azimuth")
}

data class ArabicCalligraphyBrushUi(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val description: String,
    val isFactoryDefault: Boolean,
    val factoryId: String?,
    val angleDeg: Float,
    val aspectRatio: Float,
    val spacingPct: Float,
    val streamline: Float,
    val angleMode: QalamAngleMode,
    val azimuthBlendWeight: Float = 0.18f,
    val pressureSizeAmount: Float,
    val pressureGamma: Float,
    val tiltHairlineSensitivity: Float,
    val velocityInkDepletion: Float,
    val flow: Float,
    val wetEdge: Float,
    val paperGrain: Float,
    val defaultSizePx: Float,
    val nibId: String? = factoryId
) {
    fun settingsMatch(other: ArabicCalligraphyBrushUi): Boolean =
        angleDeg == other.angleDeg &&
            aspectRatio == other.aspectRatio &&
            spacingPct == other.spacingPct &&
            streamline == other.streamline &&
            angleMode == other.angleMode &&
            azimuthBlendWeight == other.azimuthBlendWeight &&
            pressureSizeAmount == other.pressureSizeAmount &&
            pressureGamma == other.pressureGamma &&
            tiltHairlineSensitivity == other.tiltHairlineSensitivity &&
            velocityInkDepletion == other.velocityInkDepletion &&
            flow == other.flow &&
            wetEdge == other.wetEdge &&
            paperGrain == other.paperGrain &&
            defaultSizePx == other.defaultSizePx
}

data class CalligraphyBrushSetUi(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val isFactoryDefault: Boolean,
    val brushes: List<ArabicCalligraphyBrushUi>
)


/** Immutable factory defaults mirroring `crates/arabic-calligraphy-brushes/src/defaults.rs`. */
private val originalPens = listOf(
    ArabicCalligraphyBrushUi("qalam_thuluth", "Thuluth Qalam", "قلم الثلث", "65° classical reed with crisp edges & corner-tilt hairlines", true, "qalam_thuluth", 65f, 0.09f, 1.4f, 0.42f, QalamAngleMode.FIXED_QATTAH, 0f, 0.16f, 0.95f, 0.35f, 0.06f, 0.96f, 0.14f, 0.08f, 42f),
    ArabicCalligraphyBrushUi("qalam_jali_thuluth", "Jali Thuluth Bamboo", "قلم الثلث الجلي (قصب)", "Monumental 64° bamboo qalam with pressure bleed", true, "qalam_jali_thuluth", 64f, 0.08f, 1.5f, 0.48f, QalamAngleMode.AZIMUTH_BLENDED, 0.12f, 0.18f, 1.00f, 0.30f, 0.12f, 0.94f, 0.24f, 0.14f, 78f),
    ArabicCalligraphyBrushUi("qalam_naskh", "Naskh Handam", "قلم النسخ (هندام)", "63° manuscript & poetry nib with ultra-tight spacing", true, "qalam_naskh", 63f, 0.11f, 1.2f, 0.34f, QalamAngleMode.FIXED_QATTAH, 0f, 0.10f, 0.92f, 0.28f, 0.03f, 0.98f, 0.08f, 0.05f, 22f),
    ArabicCalligraphyBrushUi("qalam_ruqah", "Ruq'ah Reed", "قلم الرقعة", "60° compact, snappy reed with minimal lag", true, "qalam_ruqah", 60f, 0.14f, 1.4f, 0.22f, QalamAngleMode.FIXED_QATTAH, 0f, 0.08f, 1.05f, 0.20f, 0.04f, 0.98f, 0.06f, 0.06f, 26f),
    ArabicCalligraphyBrushUi("qalam_diwani", "Diwani Classic", "قلم الديواني", "Steep 70° sweeping reed with smooth curve streamline", true, "qalam_diwani", 70f, 0.08f, 1.2f, 0.55f, QalamAngleMode.AZIMUTH_BLENDED, 0.18f, 0.24f, 0.88f, 0.42f, 0.05f, 0.97f, 0.12f, 0.06f, 34f),
    ArabicCalligraphyBrushUi("qalam_diwani_jali", "Diwani Jali Precision", "قلم الديواني الجلي", "Razor 72° fine-edge reed for dense interlaced compositions", true, "qalam_diwani_jali", 72f, 0.07f, 1.1f, 0.52f, QalamAngleMode.FIXED_QATTAH, 0f, 0.20f, 0.90f, 0.45f, 0.03f, 0.98f, 0.10f, 0.04f, 26f),
    ArabicCalligraphyBrushUi("qalam_nastaliq", "Nastaliq / Farsi Qalam", "قلم النستعليق (الفارسي)", "71° high-contrast bevel with pronounced corner-lift hairlines", true, "qalam_nastaliq", 71f, 0.075f, 1.2f, 0.46f, QalamAngleMode.AZIMUTH_BLENDED, 0.22f, 0.26f, 0.86f, 0.48f, 0.07f, 0.96f, 0.16f, 0.08f, 38f),
    ArabicCalligraphyBrushUi("qalam_kufic_mushafi", "Kufic Mushafi", "قلم الكوفي المصحفي", "52° bold architectural reed for parchment Kufic", true, "qalam_kufic_mushafi", 52f, 0.16f, 1.4f, 0.60f, QalamAngleMode.FIXED_QATTAH, 0f, 0.06f, 1.00f, 0.15f, 0.04f, 0.99f, 0.12f, 0.10f, 44f),
    ArabicCalligraphyBrushUi("qalam_kufic_square", "Kufic Square / Geometric", "قلم الكوفي المربع", "Zero-variance 45° geometric nib for grid-aligned Kufic", true, "qalam_kufic_square", 45f, 0.18f, 1.3f, 0.65f, QalamAngleMode.FIXED_QATTAH, 0f, 0.00f, 1.00f, 0.00f, 0.00f, 1.00f, 0.00f, 0.00f, 48f),
    ArabicCalligraphyBrushUi("qalam_maghribi", "Maghribi Rounded Nib", "قلم الخط المغربي", "58° rounded-point Andalusi reed for fluid loops", true, "qalam_maghribi", 58f, 0.48f, 1.6f, 0.44f, QalamAngleMode.FIXED_QATTAH, 0f, 0.22f, 0.92f, 0.18f, 0.04f, 0.97f, 0.15f, 0.08f, 26f),
    ArabicCalligraphyBrushUi("qalam_tashkeel", "Tashkeel & Nuqta Nib", "قلم التشكيل والنقاط", "Fine 64° micro-bevel for harakat diacritics & diamond nuqta dots", true, "qalam_tashkeel", 64f, 0.12f, 1.2f, 0.28f, QalamAngleMode.FIXED_QATTAH, 0f, 0.14f, 0.90f, 0.30f, 0.00f, 0.98f, 0.06f, 0.03f, 10f),
    ArabicCalligraphyBrushUi("qalam_dry_bamboo", "Dry Bamboo Flourish", "قلم القصب الجاف (فني)", "66° split-bamboo nib with velocity dry-ink break & ahar grain", true, "qalam_dry_bamboo", 66f, 0.09f, 1.8f, 0.36f, QalamAngleMode.AZIMUTH_BLENDED, 0.28f, 0.30f, 0.95f, 0.40f, 0.42f, 0.88f, 0.20f, 0.38f, 84f)
)

// Original ProKhat tunings. Do not assign third-party pack IDs to these pens.
private val studioPens by lazy {
    val base = originalPens.associateBy { it.id }
    fun variant(parent: String, slug: String, en: String, ar: String, note: String,
                angle: Float, bevel: Float, width: Float, pressure: Float, smoothing: Float) =
        base.getValue("qalam_" + parent).copy(
            id = "qalam_" + slug, factoryId = "qalam_" + slug, nameEn = en, nameAr = ar,
            description = note, angleDeg = angle, aspectRatio = bevel, defaultSizePx = width,
            pressureSizeAmount = pressure, streamline = smoothing
        )
    originalPens + listOf(
        variant("thuluth", "thuluth_fine", "Fine Thuluth", "ثلث دقيق",
            "A narrow cut for counters and interlaced details", 67f, .068f, 20f, .14f, .49f)
            .copy(spacingPct = .95f, wetEdge = .04f),
        variant("naskh", "naskh_book", "Book Naskh", "نسخ الكتب",
            "Even ink for compact Arabic text", 62f, .135f, 16f, .055f, .28f)
            .copy(flow = 1f, paperGrain = 0f),
        variant("naskh", "naskh_title", "Naskh Titles", "نسخ العناوين",
            "Broader bowls and an even baseline for headings", 64f, .1f, 40f, .12f, .43f),
        variant("ruqah", "ruqah_notes", "Ruq’ah Notes", "رقعة سريعة",
            "A compact fixed cut with minimal smoothing", 57f, .18f, 18f, .06f, .12f),
        variant("diwani", "diwani_flow", "Flowing Diwani", "ديواني مرسل",
            "A flexible reed with slow turns for long joins", 68f, .095f, 42f, .3f, .63f)
            .copy(azimuthBlendWeight = .24f, pressureGamma = .8f),
        variant("diwani", "wissam", "Wissam", "وسام",
            "A slender cut for expressive sweeps and tapered returns", 73f, .065f, 32f, .34f, .54f)
            .copy(tiltHairlineSensitivity = .55f, azimuthBlendWeight = .26f),
        variant("diwani_jali", "wissam_display", "Wissam Display", "وسام عريض",
            "Fixed edge for high contrast lettering", 69f, .085f, 54f, .18f, .58f)
            .copy(flow = 1f, paperGrain = 0f),
        variant("nastaliq", "farsi_khafi", "Farsi Khafi", "نستعلیق خفی",
            "Fine Persian hand with steady contact at small sizes", 70f, .092f, 18f, .16f, .38f)
            .copy(azimuthBlendWeight = .1f, spacingPct = .9f, wetEdge = .05f),
        variant("nastaliq", "farsi_jali", "Farsi Jali", "نستعلیق جلی",
            "Broad strokes for large suspended forms", 72f, .06f, 60f, .24f, .59f)
            .copy(pressureGamma = .96f, azimuthBlendWeight = .14f),
        variant("nastaliq", "shekasteh", "Shekasteh", "شکسته نستعلیق",
            "Short smoothing for fast linked Persian strokes", 68f, .083f, 28f, .33f, .25f)
            .copy(azimuthBlendWeight = .34f, velocityInkDepletion = .12f),
        variant("nastaliq", "farsi_mashq", "Farsi Mashq", "قلم مشق فارسی",
            "Fixed angle for practising consistent proportions", 71f, .1f, 36f, .04f, .4f)
            .copy(angleMode = QalamAngleMode.FIXED_QATTAH, azimuthBlendWeight = 0f, paperGrain = 0f),
        variant("tashkeel", "tashkeel_fine", "Fine Harakat", "حركات دقيقة",
            "Short clean accents for small letters", 62f, .16f, 7f, .08f, .16f)
            .copy(flow = 1f, spacingPct = .9f, paperGrain = 0f)
    )
}

fun factoryDefaultArabicBrushes(): List<ArabicCalligraphyBrushUi> = studioPens

private fun family(brush: ArabicCalligraphyBrushUi): String {
    if (!brush.isFactoryDefault) return "My pens · أقلامي"
    return when (brush.factoryId?.removePrefix("qalam_")?.substringBefore('_')) {
        "thuluth", "jali" -> "Thuluth · الثلث"
        "naskh" -> "Naskh · النسخ"
        "ruqah" -> "Ruq’ah · الرقعة"
        "diwani", "wissam" -> "Diwani & Wissam · الديواني والوسام"
        "nastaliq", "farsi", "shekasteh" -> "Farsi · فارسی"
        "kufic", "maghribi" -> "Kufic & Maghribi · الكوفي والمغربي"
        else -> "Marks & texture · التشكيل والملمس"
    }
}

fun defaultCalligraphyBrushSets(): List<CalligraphyBrushSetUi> = listOf(
    CalligraphyBrushSetUi(
        id = FACTORY_ARABIC_SET_ID,
        nameEn = "Arabic & Farsi",
        nameAr = "الخط العربي والفارسي",
        isFactoryDefault = true,
        brushes = factoryDefaultArabicBrushes()
    )
)

fun isBrushModifiedFromFactory(brush: ArabicCalligraphyBrushUi): Boolean {
    val fid = brush.factoryId ?: return false
    val pristine = factoryDefaultArabicBrushes().firstOrNull { it.factoryId == fid } ?: return false
    return !brush.settingsMatch(pristine)
}

/**
 * Three-pane MatePad Pro 13.2 Brush Library & Arabic Calligraphy Brush Studio:
 *   - Pane 1: Brush Sets (Default Arabic Calligraphy + Create/Delete Custom Sets + Reset All Defaults)
 *   - Pane 2: Brushes in active set (bilingual names, angle badges, Duplicate / Reset / Delete actions)
 *   - Pane 3: Live Qalam Drawing Test Pad & full parameter customizer
 */
@Composable
internal fun ArabicCalligraphyBrushStudioScreen(
    sets: List<CalligraphyBrushSetUi>,
    activeBrushId: String?,
    onSetsChange: (List<CalligraphyBrushSetUi>) -> Unit,
    /** The set and the pen on show: none in an empty set. */
    onShow: (String, String?) -> Unit,
    onExportSetPack: ((CalligraphyBrushSetUi) -> Unit)? = null,
    onImportSetPack: (() -> Unit)? = null,
    /** A slider is being moved (what it changes), or let go (null): its changes are one step to undo. */
    onHold: (Any?) -> Unit = {},
    activeSetId: String? = null,
    /** Another number goes to the active set and pen again, as after Undo. */
    visit: Int = 0,
    padInk: PadInk? = null,
    modifier: Modifier = Modifier
) {
    var selectedSetId by remember(visit) { mutableStateOf(activeSetId ?: sets.firstOrNull { s -> s.brushes.any { it.id == activeBrushId } }?.id ?: sets.firstOrNull()?.id ?: FACTORY_ARABIC_SET_ID) }
    val currentSet = sets.firstOrNull { it.id == selectedSetId } ?: sets.first()
    var editingBrushId by remember(currentSet.id, visit) {
        mutableStateOf(
            currentSet.brushes.firstOrNull { it.id == activeBrushId }?.id
                ?: currentSet.brushes.firstOrNull()?.id
        )
    }
    var filter by remember(currentSet.id) { mutableStateOf("") }
    val families = currentSet.brushes.groupBy(::family)
    val editingBrush = currentSet.brushes.firstOrNull { it.id == editingBrushId }
        ?: currentSet.brushes.firstOrNull()
    // Apply uses the host's pen. Changing or deleting a set or pen must move it too.
    LaunchedEffect(currentSet.id, editingBrush?.id, visit) { onShow(currentSet.id, editingBrush?.id) }
    // a slider that goes with the studio, still held, is never let go
    val release by rememberUpdatedState(onHold)
    DisposableEffect(Unit) { onDispose { release(null) } }
    val across = rememberScrollState()
    val sliderHeld = remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    var showNewSetDialog by remember { mutableStateOf(false) }
    var showResetAllDialog by remember { mutableStateOf(false) }
    var duplicateTargetPrompt by remember { mutableStateOf<ArabicCalligraphyBrushUi?>(null) }

    fun updateBrushInCurrentSet(updated: ArabicCalligraphyBrushUi) {
        onSetsChange(
            sets.map { s ->
                if (s.id != currentSet.id) s
                else s.copy(brushes = s.brushes.map { if (it.id == updated.id) updated else it })
            }
        )
    }

    fun duplicateBrushToSet(source: ArabicCalligraphyBrushUi, targetSetId: String) {
        val copy = source.copy(
            id = "custom_brush_${UUID.randomUUID().toString().take(8)}",
            nameEn = "${source.nameEn} Copy",
            nameAr = "${source.nameAr} (نسخة)",
            isFactoryDefault = false,
            factoryId = null
        )
        onSetsChange(
            sets.map { s ->
                if (s.id == targetSetId) s.copy(brushes = s.brushes + copy) else s
            }
        )
        selectedSetId = targetSetId
        editingBrushId = copy.id
        onShow(targetSetId, copy.id)
    }

    fun resetSingleDefaultBrush(brush: ArabicCalligraphyBrushUi) {
        val fid = brush.factoryId ?: return
        val pristine = factoryDefaultArabicBrushes().firstOrNull { it.factoryId == fid } ?: return
        updateBrushInCurrentSet(pristine)
    }

    fun resetAllDefaultBrushes() {
        val pristineList = factoryDefaultArabicBrushes()
        onSetsChange(
            sets.map { s ->
                if (s.id != FACTORY_ARABIC_SET_ID) s
                else {
                    val userCopies = s.brushes.filter { !it.isFactoryDefault }
                    s.copy(brushes = pristineList + userCopies)
                }
            }
        )
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF14161B))) {
    // Upright, the lists give way so the settings keep room for their words. Narrower than that
    // (half a screen), the three are moved across.
    val room = maxOf(maxWidth, StudioLeastWidth)
    val setsWidth = (room * 0.18f).coerceIn(180.dp, 230.dp)
    val pensWidth = (room * 0.27f).coerceIn(220.dp, 300.dp)
    // less the room around the panes and within the settings' own
    val padHeight = studioPadHeight(maxHeight - 72.dp)
    Row(
        modifier = Modifier
            .horizontalScroll(across, enabled = maxWidth < StudioLeastWidth && !sliderHeld.value)
            .width(room)
            .fillMaxHeight()
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // --- PANE 1: Brush Sets Rail ---
        Surface(
            modifier = Modifier.width(setsWidth).fillMaxHeight(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1A1D26)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Brush Sets", color = Color.White, fontWeight = FontWeight.SemiBold)
                    FilledTonalButton(
                        onClick = { showNewSetDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("+ New", maxLines = 1, softWrap = false) }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(sets, key = { it.id }) { set ->
                        val isSel = set.id == currentSet.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSel) Color(0xFF282E42) else Color.Transparent)
                                .clickable {
                                    selectedSetId = set.id
                                    editingBrushId = set.brushes.firstOrNull()?.id
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = set.nameAr,
                                    color = if (isSel) Color(0xFFF6EBD6) else Color.White,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${set.nameEn} (${set.brushes.size})",
                                    color = Color(0xFF8C94A6),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!set.isFactoryDefault) {
                                TextButton(
                                    onClick = {
                                        val remaining = sets.filterNot { it.id == set.id }
                                        onSetsChange(remaining)
                                        if (isSel) selectedSetId = FACTORY_ARABIC_SET_ID
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp)
                                ) { Text("×", color = Color(0xFFFF8888)) }
                            }
                        }
                    }
                }

                if (onExportSetPack != null || onImportSetPack != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (onExportSetPack != null) {
                            OutlinedButton(
                                onClick = { onExportSetPack(currentSet) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Export", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (onImportSetPack != null) {
                            OutlinedButton(
                                onClick = onImportSetPack,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Import", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { showResetAllDialog = true },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Reset Default Set", color = Color(0xFFDF8856), textAlign = TextAlign.Center)
                }
            }
        }

        // --- PANE 2: Brushes in Selected Set ---
        Surface(
            modifier = Modifier.width(pensWidth).fillMaxHeight(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1A1D26)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(currentSet.nameAr, color = Color(0xFFF6EBD6), fontWeight = FontWeight.SemiBold)
                        Text(currentSet.nameEn, color = Color(0xFF8C94A6), style = MaterialTheme.typography.labelSmall)
                    }
                    if (!currentSet.isFactoryDefault) {
                        FilledTonalButton(
                            onClick = {
                                val blank = factoryDefaultArabicBrushes().first().copy(
                                    id = "custom_brush_${UUID.randomUUID().toString().take(8)}",
                                    nameEn = "Custom Qalam",
                                    nameAr = "قلم مخصص",
                                    isFactoryDefault = false,
                                    factoryId = null
                                )
                                onSetsChange(sets.map { s ->
                                    if (s.id == currentSet.id) s.copy(brushes = s.brushes + blank) else s
                                })
                                editingBrushId = blank.id
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("+ Brush") }
                    }
                }

                OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Find a pen · بحث") },
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White))
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    families.forEach { (heading, group) ->
                        val pens = group.filter {
                            (heading + " " + it.nameEn + " " + it.nameAr).contains(filter.trim(), ignoreCase = true)
                        }
                        if (pens.isNotEmpty()) item {
                            Text(heading, color = Color(0xFFDF8856), style = MaterialTheme.typography.labelLarge)
                        }
                    items(pens, key = { it.id }) { brush ->
                        val isSel = brush.id == editingBrush?.id
                        val modified = isBrushModifiedFromFactory(brush)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) Color(0xFF252B3D) else Color(0xFF13151C),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isSel) 1.5.dp else 0.dp,
                                    color = if (isSel) Color(0xFFDF8856) else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    editingBrushId = brush.id
                                    onShow(currentSet.id, brush.id)
                                    // where the settings are past the edge, over to them
                                    scope.launch { across.animateScrollTo(across.maxValue) }
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(brush.nameAr, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text(brush.nameEn, color = Color(0xFF9AA2B4), style = MaterialTheme.typography.labelSmall)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (modified) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFFDF8856))
                                            )
                                        }
                                        Text(
                                            text = "${brush.angleDeg.roundToInt()}°",
                                            color = Color(0xFFDF8856),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                QalamStrokePreviewRibbon(brush = brush, modifier = Modifier.fillMaxWidth().height(28.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(
                                        onClick = { duplicateTargetPrompt = brush },
                                        contentPadding = PaddingValues(horizontal = 8.dp)
                                    ) { Text("Duplicate") }

                                    if (modified) {
                                        TextButton(
                                            onClick = { resetSingleDefaultBrush(brush) },
                                            contentPadding = PaddingValues(horizontal = 8.dp)
                                        ) { Text("Reset", color = Color(0xFFDF8856)) }
                                    }

                                    if (!brush.isFactoryDefault) {
                                        TextButton(
                                            onClick = {
                                                onSetsChange(sets.map { s ->
                                                    if (s.id == currentSet.id)
                                                        s.copy(brushes = s.brushes.filterNot { it.id == brush.id })
                                                    else s
                                                })
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp)
                                        ) { Text("Delete", color = Color(0xFFFF8888)) }
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }
        }

        // --- PANE 3: Live Qalam Studio & Customizer ---
        Surface(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1A1D26)
        ) {
            if (editingBrush == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Select or duplicate a brush to customize", color = Color(0xFF8C94A6))
                }
            } else {
                val modified = isBrushModifiedFromFactory(editingBrush)
                val letGo = { onHold(null) }
                Column(Modifier.fillMaxSize().padding(20.dp)) {
                // Live interactive M-Pencil Qalam scratch pad: first, and out of the scrolling, so it
                // holds its place while the settings under it are looked through and changed
                LiveQalamTestPad(
                    brush = editingBrush,
                    ink = padInk,
                    modifier = Modifier
                        .testTag("test pad")
                        .fillMaxWidth()
                        .height(padHeight)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF10131C))
                )
                Spacer(Modifier.height(14.dp))
                CompositionLocalProvider(LocalSliderHeld provides sliderHeld) { Column(
                    modifier = Modifier
                        .testTag("brush settings")
                        .weight(1f)
                        .fillMaxWidth()
                        .steadyScroll(sliderHeld),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            text = editingBrush.nameAr,
                            // (as wide as the pane: at its own width a short name broke in two)
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Left,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color(0xFFF6EBD6),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(editingBrush.nameEn, color = Color(0xFFF6EBD6), fontWeight = FontWeight.Medium)
                        Text(
                            text = editingBrush.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9AA2B4)
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { duplicateTargetPrompt = editingBrush }) {
                            Text("Duplicate")
                        }
                        if (editingBrush.isFactoryDefault) {
                            Button(
                                onClick = { resetSingleDefaultBrush(editingBrush) },
                                enabled = modified
                            ) {
                                // (the same words either way: a shorter name moved what is under it)
                                Text("Reset Default")
                            }
                        }
                    }

                    // Nib Geometry Section
                    Text("Qalam Nib Geometry (قَطّة القلم)", color = Color(0xFFDF8856), fontWeight = FontWeight.SemiBold)
                    BrushParamSlider("Qattah Cut Angle", editingBrush.angleDeg, 0f..90f, "${editingBrush.angleDeg.roundToInt()}°", letGo) {
                        onHold(editingBrush.id to "Qattah Cut Angle")
                        updateBrushInCurrentSet(editingBrush.copy(angleDeg = it))
                    }
                    BrushParamSlider("Nib Thickness (Aspect Ratio)", editingBrush.aspectRatio, 0.05f..0.60f, String.format("%.2f", editingBrush.aspectRatio), letGo) {
                        onHold(editingBrush.id to "Nib Thickness (Aspect Ratio)")
                        updateBrushInCurrentSet(editingBrush.copy(aspectRatio = it))
                    }
                    BrushParamSlider("Default Nib Size", editingBrush.defaultSizePx, 4f..200f, "${editingBrush.defaultSizePx.roundToInt()} px", letGo) {
                        onHold(editingBrush.id to "Default Nib Size")
                        updateBrushInCurrentSet(editingBrush.copy(defaultSizePx = it))
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QalamAngleMode.entries.forEach { mode ->
                            FilterChip(
                                selected = editingBrush.angleMode == mode,
                                onClick = { updateBrushInCurrentSet(editingBrush.copy(angleMode = mode)) },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    HorizontalDivider(color = Color(0xFF2B303C))

                    // Responsiveness & Dynamics Section
                    Text("M-Pencil Responsiveness & Stabilization", color = Color(0xFFDF8856), fontWeight = FontWeight.SemiBold)
                    BrushParamSlider("Stroke Spacing", editingBrush.spacingPct, 0.8f..8.0f, String.format("%.1f%%", editingBrush.spacingPct), letGo) {
                        onHold(editingBrush.id to "Stroke Spacing")
                        updateBrushInCurrentSet(editingBrush.copy(spacingPct = it))
                    }
                    BrushParamSlider("StreamLine Stabilization", editingBrush.streamline, 0f..1f, "${(editingBrush.streamline * 100).roundToInt()}%", letGo) {
                        onHold(editingBrush.id to "StreamLine Stabilization")
                        updateBrushInCurrentSet(editingBrush.copy(streamline = it))
                    }
                    BrushParamSlider("Pressure Width Flex", editingBrush.pressureSizeAmount, 0f..0.75f, "${(editingBrush.pressureSizeAmount * 100).roundToInt()}%", letGo) {
                        onHold(editingBrush.id to "Pressure Width Flex")
                        updateBrushInCurrentSet(editingBrush.copy(pressureSizeAmount = it))
                    }
                    BrushParamSlider("Tilt Corner-Hairline Sensitivity", editingBrush.tiltHairlineSensitivity, 0f..1f, "${(editingBrush.tiltHairlineSensitivity * 100).roundToInt()}%", letGo) {
                        onHold(editingBrush.id to "Tilt Corner-Hairline Sensitivity")
                        updateBrushInCurrentSet(editingBrush.copy(tiltHairlineSensitivity = it))
                    }

                    HorizontalDivider(color = Color(0xFF2B303C))

                    // Ink & Ahar Paper Section
                    Text("Ink Flow & Ahar Paper Physics", color = Color(0xFFDF8856), fontWeight = FontWeight.SemiBold)
                    BrushParamSlider("Ink Flow", editingBrush.flow, 0.30f..1.0f, "${(editingBrush.flow * 100).roundToInt()}%", letGo) {
                        onHold(editingBrush.id to "Ink Flow")
                        updateBrushInCurrentSet(editingBrush.copy(flow = it))
                    }
                    BrushParamSlider("Pressure Bleed", editingBrush.wetEdge, 0f..0.60f, "${(editingBrush.wetEdge * 100).roundToInt()}%", letGo) {
                        onHold(editingBrush.id to "Pressure Bleed")
                        updateBrushInCurrentSet(editingBrush.copy(wetEdge = it))
                    }
                    BrushParamSlider("Velocity Dry-Ink Break", editingBrush.velocityInkDepletion, 0f..0.75f, "${(editingBrush.velocityInkDepletion * 100).roundToInt()}%", letGo) {
                        onHold(editingBrush.id to "Velocity Dry-Ink Break")
                        updateBrushInCurrentSet(editingBrush.copy(velocityInkDepletion = it))
                    }
                    BrushParamSlider("Paper Grain", editingBrush.paperGrain, 0f..0.75f, "${(editingBrush.paperGrain * 100).roundToInt()}%", letGo) {
                        onHold(editingBrush.id to "Paper Grain")
                        updateBrushInCurrentSet(editingBrush.copy(paperGrain = it))
                    }
                } }
                }
            }
        }
    }
    }

    // Dialog: Create New Custom Brush Set
    if (showNewSetDialog) {
        var nameEn by remember { mutableStateOf("") }
        var nameAr by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewSetDialog = false },
            title = { Text("Create Custom Brush Set") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = nameAr, onValueChange = { nameAr = it }, label = { Text("Arabic Name (اسم المجموعة)") }, singleLine = true)
                    OutlinedTextField(value = nameEn, onValueChange = { nameEn = it }, label = { Text("English Name") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (nameEn.isNotBlank() || nameAr.isNotBlank()) {
                        val newSet = CalligraphyBrushSetUi(
                            id = "custom_set_${UUID.randomUUID().toString().take(8)}",
                            nameEn = nameEn.trim().ifEmpty { nameAr.trim() },
                            nameAr = nameAr.trim().ifEmpty { nameEn.trim() },
                            isFactoryDefault = false,
                            brushes = emptyList()
                        )
                        onSetsChange(sets + newSet)
                        selectedSetId = newSet.id
                        showNewSetDialog = false
                    }
                }) { Text("Create Set") }
            },
            dismissButton = {
                TextButton(onClick = { showNewSetDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Dialog: Duplicate Brush into Current or Custom Set
    duplicateTargetPrompt?.let { brushToDup ->
        AlertDialog(
            onDismissRequest = { duplicateTargetPrompt = null },
            title = { Text("Duplicate \"${brushToDup.nameAr}\"") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose destination brush set:")
                    sets.forEach { targetSet ->
                        OutlinedButton(
                            onClick = {
                                duplicateBrushToSet(brushToDup, targetSet.id)
                                duplicateTargetPrompt = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${targetSet.nameAr} (${targetSet.nameEn})")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { duplicateTargetPrompt = null }) { Text("Cancel") }
            }
        )
    }

    // Dialog: Confirm Reset All Default Brushes
    if (showResetAllDialog) {
        AlertDialog(
            onDismissRequest = { showResetAllDialog = false },
            title = { Text("Reset Default Arabic Brushes?") },
            text = {
                Text("Restores all 24 built-in Arabic and Farsi brushes to their original factory settings. Your custom brush sets and duplicated brushes are kept safely intact.")
            },
            confirmButton = {
                Button(onClick = {
                    resetAllDefaultBrushes()
                    showResetAllDialog = false
                }) { Text("Reset Defaults") }
            },
            dismissButton = {
                TextButton(onClick = { showResetAllDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/** Above the studio: the way back, and Undo and Redo for its pens and sets. */
@Composable
internal fun BrushStudioBar(
    pen: String, canUndo: Boolean, canRedo: Boolean, canApply: Boolean,
    onBack: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onImport: () -> Unit, onApply: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 18.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack) { Text("‹ Back · رجوع", maxLines = 1) }
        TextButton(enabled = canUndo, onClick = onUndo) { Text("Undo") }
        TextButton(enabled = canRedo, onClick = onRedo) { Text("Redo") }
        // these give way first
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(pen, Modifier.weight(1f).padding(horizontal = 8.dp), color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onImport) { Text("Import .brushset", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Button(enabled = canApply, onClick = onApply) { Text("Apply · تطبيق", maxLines = 1) }
    }
}

/** The ink a straight nib leaves along a wave, at the brush's own cut angle and thickness. */
@Composable
private fun QalamStrokePreviewRibbon(brush: ArabicCalligraphyBrushUi, modifier: Modifier = Modifier) {
    // the flow thins the stroke as a whole, not each piece over the last
    Canvas(modifier = modifier.graphicsLayer { alpha = brush.flow.coerceIn(0.25f, 1f) }) {
        val steps = 200
        val halfNib = size.height * 0.30f
        val angleRad = Math.toRadians(brush.angleDeg.toDouble()).toFloat()
        val dx = cos(angleRad) * halfNib
        val dy = sin(angleRad) * halfNib // clockwise, as the canvas turns the cut
        val thickness = (halfNib * 2f * brush.aspectRatio).coerceAtLeast(1.5f)
        val ink = Color(0xFFF6EBD6)
        var lastA = Offset.Zero
        var lastB = Offset.Zero
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val x = size.width * (0.06f + 0.88f * t)
            val y = size.height * 0.5f + sin(t * Math.PI * 2.0).toFloat() * (size.height * 0.20f)
            val taper = sin(t * Math.PI).toFloat().coerceAtLeast(0f).pow(0.35f)
            val a = Offset(x - dx * taper, y - dy * taper)
            val b = Offset(x + dx * taper, y + dy * taper)
            drawLine(ink, a, b, strokeWidth = thickness, cap = StrokeCap.Butt)
            // what the nib's edge passes over from the last place to this one
            if (i > 0) drawPath(Path().apply {
                moveTo(lastA.x, lastA.y); lineTo(lastB.x, lastB.y); lineTo(b.x, b.y); lineTo(a.x, a.y); close()
            }, ink)
            lastA = a
            lastB = b
        }
    }
}

/**
 * The nib the test pad writes with, in pixels: from its middle to one end, and how thick it is.
 * Small enough that the slider's largest size fits the pad, so each step of it shows.
 */
internal fun padNib(brush: ArabicCalligraphyBrushUi, density: Float): Pair<Offset, Float> {
    val half = brush.defaultSizePx * 0.18f * density
    val rad = Math.toRadians(brush.angleDeg.toDouble()).toFloat()
    // clockwise, as the canvas turns the cut
    return Offset(cos(rad) * half, sin(rad) * half) to (half * 2f * brush.aspectRatio).coerceAtLeast(2f)
}

/**
 * The nib's head as the empty pad shows it, larger than it writes: from its middle to one end, and how
 * thick it is, [most] being the reach of the slider's largest size. A small nib is enlarged the most.
 */
internal fun padHead(brush: ArabicCalligraphyBrushUi, most: Float): Pair<Offset, Float> {
    val half = most * (brush.defaultSizePx / 200f).coerceIn(0f, 1f).pow(0.5f)
    val rad = Math.toRadians(brush.angleDeg.toDouble()).toFloat()
    return Offset(cos(rad) * half, sin(rad) * half) to (half * 2f * brush.aspectRatio).coerceAtLeast(2f)
}

/**
 * Draws the test pad with the canvas's own engine, white on clear: the pen, what is written, the pad's
 * size, how much of its left is the head's, and how long the head is. None where it can't.
 */
internal typealias PadInk = suspend (ArabicCalligraphyBrushUi, List<PadStroke>, IntSize, Float, Float) -> ImageBitmap?

private class PadPicture(val image: ImageBitmap, val pen: String, val strokes: List<PadStroke>)

/** The share of the pad its pen's head keeps to itself, on the left. */
private const val PAD_HEAD_SHARE = 0.3f

/** The longest half of a head a pad of this size has room for. */
private fun headMost(pad: IntSize) = minOf(pad.height * 0.36f, pad.width * PAD_HEAD_SHARE * 0.44f)

/** A stroke's way as the pen's StreamLine smooths it, near enough while it is still being written. */
private fun smoothed(stroke: PadStroke, streamline: Float): List<Offset> {
    val follow = (1f - streamline * 0.72f).coerceIn(0.18f, 1f)
    var last: Offset? = null
    return stroke.samples.map { s ->
        val raw = Offset(s.x, s.y)
        (last?.let { it + (raw - it) * follow } ?: raw).also { last = it }
    }
}

/**
 * Interactive test pad: the pen's head, always there and in its place, and beside it room to write in. Until
 * something is written, a sample stroke stands there. [ink] draws them as the canvas would, so that every
 * setting shows; what is being written, and all of it without [ink], is drawn here, simpler.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LiveQalamTestPad(brush: ArabicCalligraphyBrushUi, ink: PadInk?, modifier: Modifier = Modifier) {
    val strokes = remember(brush.id) { History<List<PadStroke>>(emptyList()) }
    var active by remember(brush.id) { mutableStateOf<PadStroke?>(null) }
    var pointer by remember(brush.id) { mutableIntStateOf(-1) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var picture by remember { mutableStateOf<PadPicture?>(null) }
    val density = LocalDensity.current.density
    val current by rememberUpdatedState(brush)
    val aside = size.width * PAD_HEAD_SHARE

    LaunchedEffect(ink, strokes) {
        if (ink == null) return@LaunchedEffect
        // the newest is drawn once the one before it is done, those between left out
        snapshotFlow { Triple(current, strokes.now, size) }.conflate().collect { (pen, written, room) ->
            if (room.width < 1 || room.height < 1) return@collect
            val head = padHead(pen, headMost(room)).first.getDistance() * 2f
            picture = ink(pen, written, room, room.width * PAD_HEAD_SHARE, head)?.let { PadPicture(it, pen.id, written) }
        }
    }

    val steer = remember { RequestDisallowInterceptTouchEvent() }
    Box(modifier = modifier
        .onSizeChanged { size = it }
        .drawBehind {
            // Subtle writing baseline guide
            drawLine(
                color = Color(0xFF283044),
                start = Offset(aside, this.size.height * 0.62f),
                end = Offset(this.size.width - 24f, this.size.height * 0.62f),
                strokeWidth = 1.5f
            )
        }
    ) {
        // (under the buttons, which keep their own taps)
        Box(Modifier.fillMaxSize().pointerInteropFilter(steer) { e ->
            // (the ink stays off the head's place: a stroke begun there is one once it comes out)
            fun added(to: PadStroke?, i: Int): PadStroke? {
                val least = aside + abs(padNib(brush, density).first.x)
                val more = penSamples(e, i).let { all -> if (to == null) all.dropWhile { it.x < aside } else all }
                    .map { it.copy(x = it.x.coerceAtLeast(least)) }
                if (to == null && more.isEmpty()) return null
                return PadStroke(e.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS, to?.samples.orEmpty() + more)
            }
            val i = e.actionIndex
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    steer(true)
                    pointer = e.getPointerId(i)
                    active = added(null, i)
                }
                // the pen takes over from a hand that touched first
                MotionEvent.ACTION_POINTER_DOWN -> if (e.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS && active?.pen != true) {
                    pointer = e.getPointerId(i)
                    active = added(null, i)
                }
                MotionEvent.ACTION_MOVE -> e.findPointerIndex(pointer).takeIf { it >= 0 }?.let { active = added(active, it) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(i) == pointer) {
                    added(active, i)?.let { strokes.change(strokes.now + it) }
                    active = null
                    pointer = -1
                }
                MotionEvent.ACTION_CANCEL -> {
                    active = null
                    pointer = -1
                }
            }
            true
        })
        val shade = Color(0xFFF6EBD6)
        val shown = picture
        val blank = strokes.now.isEmpty() && active == null
        if (shown != null) Canvas(Modifier.fillMaxSize()) {
            // (a sample drawn before anything was written goes as soon as something is)
            clipRect(right = if (shown.strokes.isEmpty() && !blank) aside else this.size.width) {
                drawImage(shown.image, dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()),
                    colorFilter = ColorFilter.tint(shade))
            }
        }
        // the flow thins the ink as a whole: its pieces, laid over each other, came out solid
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = brush.flow.coerceIn(0.25f, 1f) }) {
            val (reach, strokeW) = padNib(brush, density)

            fun renderStroke(pts: List<Offset>) {
                pts.singleOrNull()?.let { drawLine(shade, it - reach, it + reach, strokeWidth = strokeW) }
                for (i in 0 until pts.size - 1) {
                    val a = pts[i]
                    val b = pts[i + 1]
                    val dist = (b - a).getDistance()
                    val subSteps = (dist / 1.8f).roundToInt().coerceAtLeast(1)
                    for (s in 0..subSteps) {
                        val f = s / subSteps.toFloat()
                        val p = Offset(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
                        drawLine(shade, p - reach, p + reach, strokeWidth = strokeW)
                    }
                    // what the nib's edge passes over between them, or fine stripes show through
                    drawPath(Path().apply {
                        val (a1, a2) = (a - reach) to (a + reach)
                        val (b1, b2) = (b - reach) to (b + reach)
                        moveTo(a1.x, a1.y); lineTo(a2.x, a2.y); lineTo(b2.x, b2.y); lineTo(b1.x, b1.y); close()
                    }, shade)
                }
            }

            val inPicture = if (shown != null && shown.pen == brush.id) shown.strokes else emptyList()
            strokes.now.filter { mine -> inPicture.none { it === mine } }.forEach { renderStroke(smoothed(it, brush.streamline)) }
            active?.let { renderStroke(smoothed(it, brush.streamline)) }
            if (shown == null) {
                val head = Offset(aside / 2, this.size.height * 0.46f)
                val (end, thick) = padHead(brush, headMost(size))
                drawLine(shade, head - end, head + end, strokeWidth = thick)
                if (blank) renderStroke(List(41) { i ->
                    val t = i / 40f
                    val room = this.size.width - aside
                    Offset(aside + room * (0.1f + 0.8f * t), this.size.height * (0.56f - 0.13f * sin(t * 2f * Math.PI.toFloat())))
                })
            }
        }

        // the angle stands by its slider: here its digits would shift the words as it turned
        Text(
            text = "Test Pad · لوحة التجربة",
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            color = Color(0xFF6B748B),
            style = MaterialTheme.typography.labelSmall
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = { strokes.undo() },
                enabled = strokes.canUndo,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) { Text("Undo stroke") }
            TextButton(
                onClick = { strokes.change(emptyList()) },
                enabled = strokes.now.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) { Text("Clear") }
        }
    }
}

@Composable
internal fun BrushParamSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onDone: () -> Unit,
    onChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            // (the name gives way: a value that broke in two pushed the sliders down)
            Text(label, Modifier.weight(1f).padding(end = 8.dp), color = Color(0xFFD5DAE5))
            Text(valueText, color = Color(0xFF9AA2B4), maxLines = 1, softWrap = false)
        }
        SteadySlider(value, onChange, range, onValueChangeFinished = onDone)
    }
}
