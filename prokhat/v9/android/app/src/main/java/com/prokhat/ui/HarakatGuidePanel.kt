package com.prokhat.ui

import com.prokhat.ProKhatNativeLoader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlin.math.roundToInt

enum class HarakatGroupUi(val labelEn: String, val labelAr: String) {
    ALL("All", "الكل"),
    PRIMARY("Primary", "الحركات"),
    TANWEEN("Tanween", "التنوين"),
    COMPOUNDS("Stops & Hamza", "الضبط والهمزة"),
    HILYAH("Fillers / Hilyah", "الحليات والميزان")
}

data class HarakatMarkUi(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val symbol: String,
    val group: HarakatGroupUi,
    val zoneLabel: String,
    val defaultQalamRatio: Float,
    val widthNuqtas: Float,
    val heightNuqtas: Float,
    val slantDeg: Float,
    val placementRuleAr: String,
    val placementRuleEn: String,
    val strokeGuideAr: String,
    val strokeGuideEn: String,
    val strokes: List<List<Offset>>
)

data class PlacedHarakatGhost(
    val instanceId: String = UUID.randomUUID().toString().take(8),
    val mark: HarakatMarkUi,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.35f,
    val scalePx: Float = 96f,
    val rotationDeg: Float = 0f,
    val opacity: Float = 0.42f,
    val locked: Boolean = false
)

object HarakatNativeBridge {
    init { ProKhatNativeLoader.ensureLoaded() }

    external fun nativeListHarakatCatalogJson(): String
    external fun nativeDeriveHarakatBrushJson(mainBrushJson: String): String
    external fun nativeExportHarakatSvg(harakatId: String, mainQalamPx: Float, strokeHex: String): String
}

fun defaultHarakatCatalog(): List<HarakatMarkUi> = listOf(
    HarakatMarkUi(
        "fatha", "Fatha", "فتحة", "َ", HarakatGroupUi.PRIMARY, "Upper Band (علوي)",
        0.40f, 2.0f, 1.0f, 38f,
        "تُوضع في النطاق العلوي فوق الحرف بميلان ثابت (٣٥–٤٢°) نحو اليسار الأسفل.",
        "Place in the Upper Band above the letter body at a consistent 35–42° downward-left slant.",
        "ابدأ من الأعلى يميناً بكامل عرض القلم واسحب بانسياب نحو الأسفل يساراً.",
        "Start upper-right with full nib width; pull diagonally down-left with a crisp tapered tail.",
        listOf(listOf(Offset(0.36f, -0.22f), Offset(0.05f, -0.02f), Offset(-0.36f, 0.22f)))
    ),
    HarakatMarkUi(
        "kasra", "Kasra", "كسرة", "ِ", HarakatGroupUi.PRIMARY, "Lower Band (سفلي)",
        0.40f, 2.0f, 1.0f, 38f,
        "تُوضع في النطاق السفلي أسفل السطر أو كأس الحرف بنفس زاوية ميلان الفتحة تماماً.",
        "Place in the Lower Band beneath the baseline or letter bowl, mirroring the Fatha slant.",
        "تُكتب بنفس حركة الفتحة مع ترك فراغ متوازن أسفل النقاط السفلية.",
        "Identical mechanics to Fatha; keep clear breathing room below lower nuqta dots.",
        listOf(listOf(Offset(0.36f, -0.22f), Offset(0.05f, -0.02f), Offset(-0.36f, 0.22f)))
    ),
    HarakatMarkUi(
        "damma", "Damma", "ضمة", "ُ", HarakatGroupUi.PRIMARY, "Upper Band (علوي)",
        0.40f, 1.8f, 2.0f, 45f,
        "تُوضع في النطاق العلوي على هيئة واو صغيرة، رأسها بمقدار نقطة وعنقها منساب نحو اليسار.",
        "Shaped like a miniature Waw in the Upper Band with a closed ~1-nuqta head and curving tail.",
        "أولاً: ارسم الرأس الدائري بسنّ القلم. ثانياً: انزل بانحناء رشيق نحو اليسار بذيل مدبب.",
        "Step 1: Form the compact head loop with the nib corner. Step 2: Sweep smoothly down-left.",
        listOf(listOf(
            Offset(0.08f, -0.10f), Offset(0.24f, -0.26f), Offset(0.06f, -0.38f), Offset(-0.12f, -0.24f),
            Offset(-0.02f, -0.06f), Offset(0.16f, -0.08f), Offset(0.10f, 0.14f), Offset(-0.14f, 0.32f), Offset(-0.34f, 0.36f)
        ))
    ),
    HarakatMarkUi(
        "sukun", "Sukun", "سكون", "ْ", HarakatGroupUi.PRIMARY, "Upper Band (علوي)",
        0.38f, 1.3f, 1.3f, 45f,
        "يُوضع فوق الحرف الساكن دائرةً خفيفة أو رأس خاء مقطوعة في الثلث والنسخ.",
        "Centered above vowelless letters as a light open loop or miniature headless Kha.",
        "ارسمه بخفة بسنّ القلم العلوي حتى لا يثقل بصرياً كالنقطة.",
        "Draw lightly with the upper nib corner so it stays airy and distinct from a nuqta dot.",
        listOf(listOf(
            Offset(0.02f, -0.30f), Offset(0.24f, -0.18f), Offset(0.26f, 0.08f),
            Offset(0.06f, 0.28f), Offset(-0.20f, 0.22f), Offset(-0.26f, -0.04f), Offset(-0.10f, -0.26f)
        ))
    ),
    HarakatMarkUi(
        "tanween_fath", "Tanween Fath", "تنوين فتح", "ً", HarakatGroupUi.TANWEEN, "Upper Band (علوي)",
        0.38f, 2.2f, 1.8f, 38f,
        "فتحتان متوازيتان في النطاق العلوي تفصل بينهما مسافة ثلاثة أرباع نقطة تقريباً.",
        "Two parallel Fathas stacked ~0.7 nuqta apart in the Upper Band.",
        "اكتب الفتحة السفلى أولاً لضبط الموقع ثم ضع العليا موازية لها.",
        "Anchor the lower stroke first, then stack the upper parallel stroke cleanly.",
        listOf(
            listOf(Offset(0.34f, -0.34f), Offset(0.02f, -0.14f), Offset(-0.34f, 0.06f)),
            listOf(Offset(0.34f, -0.04f), Offset(0.02f, 0.16f), Offset(-0.34f, 0.36f))
        )
    ),
    HarakatMarkUi(
        "tanween_kasr", "Tanween Kasr", "تنوين كسر", "ٍ", HarakatGroupUi.TANWEEN, "Lower Band (سفلي)",
        0.38f, 2.2f, 1.8f, 38f,
        "كسرتان متوازيتان في النطاق السفلي أسفل الحرف الأخير بنفس زاوية الميلان.",
        "Two parallel Kasras stacked neatly beneath the final letter in the Lower Band.",
        "حافظ على نفس المسافة بين الشرطتين كما في تنوين الفتح.",
        "Keep inter-stroke spacing identical to Tanween Fath for visual consistency.",
        listOf(
            listOf(Offset(0.34f, -0.34f), Offset(0.02f, -0.14f), Offset(-0.34f, 0.06f)),
            listOf(Offset(0.34f, -0.04f), Offset(0.02f, 0.16f), Offset(-0.34f, 0.36f))
        )
    ),
    HarakatMarkUi(
        "tanween_damm", "Tanween Damm", "تنوين ضم", "ٌ", HarakatGroupUi.TANWEEN, "Upper Band (علوي)",
        0.38f, 2.2f, 2.2f, 45f,
        "ضمة يعلوها قوس معكوس متداخل في الثلث والنسخ الكلاسيكي.",
        "Classic Damma crowned by an inverted interlocking crescent arc.",
        "ارسم الضمة الأساسية أولاً ثم توّجها بقوس معكوس رقيق.",
        "Draw the primary Damma first, then cap its upper shoulder with a delicate return arc.",
        listOf(
            listOf(
                Offset(0.06f, -0.02f), Offset(0.22f, -0.16f), Offset(0.06f, -0.28f),
                Offset(-0.10f, -0.14f), Offset(0.04f, 0.04f), Offset(0.04f, 0.22f), Offset(-0.22f, 0.36f)
            ),
            listOf(Offset(-0.24f, -0.12f), Offset(-0.08f, -0.36f), Offset(0.22f, -0.36f), Offset(0.34f, -0.18f))
        )
    ),
    HarakatMarkUi(
        "shadda", "Shadda", "شدة", "ّ", HarakatGroupUi.COMPOUNDS, "Upper Band (علوي)",
        0.38f, 2.2f, 1.4f, 55f,
        "مأخوذة من رأس الشين؛ الفتحة والضمة فوقها والكسرة أسفلها مباشرة.",
        "Miniature headless Seen; Fatha/Damma sit above it, while Kasra tucks directly beneath it.",
        "ثلاث سنون متناسقة من اليمين إلى اليسار مع ارتفاع طفيف في السن الأخير.",
        "Three crisp rhythmic teeth moving right-to-left with a slightly lifted final stroke.",
        listOf(listOf(
            Offset(0.36f, -0.22f), Offset(0.26f, 0.18f), Offset(0.12f, 0.14f), Offset(0.08f, -0.18f),
            Offset(0.00f, 0.18f), Offset(-0.16f, 0.16f), Offset(-0.24f, -0.24f), Offset(-0.36f, 0.12f)
        ))
    ),
    HarakatMarkUi(
        "madda", "Madda", "مدة", "ٓ", HarakatGroupUi.COMPOUNDS, "Upper Band (علوي)",
        0.38f, 3.8f, 1.2f, 25f,
        "تمتد أفقياً بمقدار ٣–٤ نقاط فوق الألف أو حرف المد.",
        "Spans 3–4 Harakat nuqtas horizontally above Alif or elongated letters.",
        "ابدأ برفع خفيف بسن القلم يميناً ثم انساب بموجة متوازنة تنتهي بذيل مدبب.",
        "Enter lightly on the right corner, flow through the S-wave center, and release sharp left.",
        listOf(listOf(
            Offset(0.42f, 0.06f), Offset(0.30f, -0.20f), Offset(0.12f, -0.14f),
            Offset(-0.08f, 0.14f), Offset(-0.30f, 0.16f), Offset(-0.42f, -0.06f)
        ))
    ),
    HarakatMarkUi(
        "dagger_alif", "Dagger Alif", "ألف خنجرية", "ٰ", HarakatGroupUi.COMPOUNDS, "Upper Band (علوي)",
        0.36f, 0.8f, 2.5f, 85f,
        "ألف صغيرة قائمة بمقدار نقطتين ونصف تُوضع فوق الحرف في مثل (هٰذا، الرحمٰن).",
        "Upright miniature Alif (~2.5 Harakat nuqtas tall) for classical medial long-a.",
        "اسحب عمودياً للأسفل مع ترفيع خفيف في النهاية السفلية.",
        "Pull cleanly downward with a 2–3° natural tilt and tapered foot.",
        listOf(listOf(Offset(0.04f, -0.40f), Offset(0.00f, 0.02f), Offset(-0.05f, 0.40f)))
    ),
    HarakatMarkUi(
        "hamza", "Hamza", "همزة", "ء", HarakatGroupUi.COMPOUNDS, "Upper / Lower Band",
        0.42f, 2.0f, 2.0f, 45f,
        "مأخوذة من رأس العين؛ تستقر فوق الألف أو أسفلها أو على السطر بقاعدة متزنة.",
        "Derived from the head of Ayn; sits centered above/below Alif or on the baseline.",
        "أولاً: ارسم حاجب العين من اليمين لليسار. ثانياً: ارجع بزاوية حادة ثم اسحب القاعدة يساراً.",
        "Step 1: Form the curved eyebrow right-to-left. Step 2: Pivot back and sweep left along the base.",
        listOf(listOf(
            Offset(0.24f, -0.26f), Offset(0.04f, -0.36f), Offset(-0.18f, -0.24f),
            Offset(-0.16f, -0.02f), Offset(0.14f, 0.04f), Offset(-0.04f, 0.22f), Offset(-0.34f, 0.34f)
        ))
    ),
    HarakatMarkUi(
        "hamzat_wasl", "Hamzat Wasl", "همزة وصل", "ٱ", HarakatGroupUi.COMPOUNDS, "Upper Band (علوي)",
        0.36f, 2.4f, 1.5f, 40f,
        "رأس صاد صغيرة توضع أعلى ألف الوصل للدلالة على وصل القراءة.",
        "Miniature Sad head placed atop Alif al-Wasl for silent liaison.",
        "ارسم عين الصاد اللوزية ثم ارجع بالقاعدة نحو اليسار.",
        "Draw a tight almond Sad eye rising right-to-left, then glide across the base.",
        listOf(listOf(
            Offset(-0.14f, 0.14f), Offset(0.08f, -0.24f), Offset(0.34f, -0.14f),
            Offset(0.22f, 0.14f), Offset(-0.34f, 0.22f)
        ))
    ),
    HarakatMarkUi(
        "hilyah_mizan", "Mizan Mark", "علامة الميزان", "◊", HarakatGroupUi.HILYAH, "Balanced Void (تزييني)",
        0.33f, 1.5f, 1.5f, 45f,
        "تُستخدم في الثلث والديواني الجلي لموازنة الفراغات البصرية دون أن تلتبس بالحركات.",
        "Balances open negative space in Thuluth & Diwani Jali without clashing with vowels.",
        "ارسمها بخفة داخل الفراغات المفتوحة للحفاظ على كثافة السطر.",
        "Draw a delicate hollow diamond inside empty compositional pockets.",
        listOf(listOf(
            Offset(0f, -0.32f), Offset(0.32f, 0f), Offset(0f, 0.32f), Offset(-0.32f, 0f), Offset(0f, -0.32f)
        ))
    ),
    HarakatMarkUi(
        "hilyah_small_ha", "Small Ha (Muhmalah)", "حاء مهملة", "ح", HarakatGroupUi.HILYAH, "Lower Band (سفلي)",
        0.33f, 1.8f, 2.2f, 50f,
        "تُوضع أسفل الحاء أو السين المهملة لتأكيد خلو الحرف من النقاط وتجميل الفراغ.",
        "Tucked under undotted Ha or Sin to confirm no dots and balance lower voids.",
        "ارسم حاجب حاء صغيرة ثم أدر بطنها بنصف دائرة رشيقة.",
        "Form a crisp miniature Ha brow then sweep a tight semicircular belly below.",
        listOf(listOf(
            Offset(-0.18f, -0.30f), Offset(0.22f, -0.26f), Offset(-0.14f, -0.02f),
            Offset(-0.24f, 0.22f), Offset(0.04f, 0.36f), Offset(0.26f, 0.26f)
        ))
    ),
    HarakatMarkUi(
        "hilyah_small_kaf", "Small Kaf", "كاف صغيرة", "ك", HarakatGroupUi.HILYAH, "Upper Band (علوي)",
        0.33f, 1.6f, 2.2f, 55f,
        "تُوضع داخل صحن الكاف المفردة أو المتطرفة لتمييزها عن اللام (وليست همزة).",
        "Placed inside final Kaf's bowl to distinguish it from Lam (distinct from Hamza).",
        "شكل كاف مصغّرة على هيئة (S) رشيقة تختلف عن الهمزة في الرأس والانحدار.",
        "S-shaped miniature Kaf: angled upper hook, straight spine, curved base return.",
        listOf(listOf(
            Offset(0.24f, -0.36f), Offset(-0.12f, -0.22f), Offset(0.16f, 0.02f),
            Offset(-0.22f, 0.26f), Offset(0.18f, 0.34f)
        ))
    ),
    HarakatMarkUi(
        "hilyah_qaws", "Qaws Crescent", "قوس تزييني", "︶", HarakatGroupUi.HILYAH, "Balanced Void (تزييني)",
        0.33f, 2.6f, 1.2f, 20f,
        "قوس رقيق يُوضع في المساحات الفارغة فوق المدّات (الكشيدة) في الثلث والديواني الجلي.",
        "Delicate curved filler placed above elongated Kashida stretches in Thuluth/Diwani Jali.",
        "قوس واحد ناعم يزداد سمكه في المنتصف ويدقّ في طرفيه.",
        "Single sweeping arc thicker at its belly and needle-sharp at both tips.",
        listOf(listOf(
            Offset(0.40f, -0.14f), Offset(0.18f, 0.14f), Offset(-0.16f, 0.16f), Offset(-0.40f, -0.12f)
        ))
    )
)

@Composable
fun HarakatCanvasGhostOverlay(
    ghosts: List<PlacedHarakatGhost>,
    selectedGhostId: String?,
    onUpdateGhost: (PlacedHarakatGhost) -> Unit,
    modifier: Modifier = Modifier
) {
    if (ghosts.isEmpty()) return

    val active = ghosts.firstOrNull { it.instanceId == selectedGhostId && !it.locked }
    val gestureMod = if (active != null) {
        modifier.pointerInput(active) {
            detectTransformGestures { _, pan, zoom, rotation ->
                val w = size.width.coerceAtLeast(1).toFloat()
                val h = size.height.coerceAtLeast(1).toFloat()
                onUpdateGhost(
                    active.copy(
                        xFraction = (active.xFraction + pan.x / w).coerceIn(0.05f, 0.95f),
                        yFraction = (active.yFraction + pan.y / h).coerceIn(0.05f, 0.95f),
                        scalePx = (active.scalePx * zoom).coerceIn(24f, 420f),
                        rotationDeg = (active.rotationDeg + rotation) % 360f
                    )
                )
            }
        }
    } else {
        modifier
    }

    Canvas(modifier = gestureMod.fillMaxSize()) {
        for (g in ghosts) {
            val cx = size.width * g.xFraction
            val cy = size.height * g.yFraction
            val isSel = g.instanceId == selectedGhostId
            val color = (if (isSel) Color(0xFFDF8856) else Color(0xFFF6EBD6))
                .copy(alpha = g.opacity.coerceIn(0.10f, 0.90f))

            withTransform({
                translate(left = cx, top = cy)
                rotate(degrees = g.rotationDeg, pivot = Offset.Zero)
            }) {
                for (stroke in g.mark.strokes) {
                    if (stroke.size < 2) continue
                    val path = Path().apply {
                        stroke.forEachIndexed { idx, pt ->
                            val px = pt.x * g.scalePx
                            val py = pt.y * g.scalePx
                            if (idx == 0) moveTo(px, py) else lineTo(px, py)
                        }
                    }
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(
                            width = (g.scalePx * 0.085f).coerceAtLeast(2.5f),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun HarakatGuidePanel(
    activeMainQalamPx: Float,
    placedGhosts: List<PlacedHarakatGhost>,
    onPlaceGhostGuide: (PlacedHarakatGhost) -> Unit,
    onClearGhosts: () -> Unit,
    onSwitchToMatchedHarakatBrush: (targetSizePx: Float) -> Unit,
    onExportHarakatSvg: (HarakatMarkUi) -> Unit,
    modifier: Modifier = Modifier
) {
    val catalog = remember { defaultHarakatCatalog() }
    var selectedGroup by remember { mutableStateOf(HarakatGroupUi.ALL) }
    var selectedMark by remember { mutableStateOf(catalog.first()) }

    val filtered = remember(selectedGroup) {
        if (selectedGroup == HarakatGroupUi.ALL) catalog
        else catalog.filter { it.group == selectedGroup }
    }
    val matchedNibPx = (activeMainQalamPx * selectedMark.defaultQalamRatio).coerceAtLeast(3f)

    Surface(
        modifier = modifier.widthIn(min = 380.dp, max = 470.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF1A1D26),
        tonalElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Harakat & Tashkeel Guide (دليل التشكيل)",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFF6EBD6),
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Main Qalam: ${activeMainQalamPx.roundToInt()} px → Harakat Qalam: ${matchedNibPx.roundToInt()} px",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFDF8856)
                    )
                }
                if (placedGhosts.isNotEmpty()) {
                    TextButton(onClick = onClearGhosts) {
                        Text("Clear (${placedGhosts.size})", color = Color(0xFFFF8888))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HarakatGroupUi.entries.forEach { group ->
                    FilterChip(
                        selected = selectedGroup == group,
                        onClick = { selectedGroup = group },
                        label = { Text("${group.labelAr} • ${group.labelEn}") }
                    )
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { mark ->
                    val isSel = mark.id == selectedMark.id
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSel) Color(0xFF282E42) else Color(0xFF12141B))
                            .border(
                                width = if (isSel) 1.5.dp else 1.dp,
                                color = if (isSel) Color(0xFFDF8856) else Color(0xFF262B38),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { selectedMark = mark }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HarakatMiniPreview(mark = mark, modifier = Modifier.size(34.dp))
                        Text(
                            text = mark.nameAr,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF12141B),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HarakatEnlargedGuideCanvas(
                            mark = selectedMark,
                            modifier = Modifier
                                .size(110.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF191D35))
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${selectedMark.nameAr} — ${selectedMark.nameEn}",
                                color = Color(0xFFF6EBD6),
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Zone: ${selectedMark.zoneLabel}",
                                color = Color(0xFF8FB8FF),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = "Proportions: ${selectedMark.widthNuqtas}×${selectedMark.heightNuqtas} nuqtas • Slant ${selectedMark.slantDeg.roundToInt()}°",
                                color = Color(0xFFD5DAE5),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = "Qalam Ratio: ${(selectedMark.defaultQalamRatio * 100).roundToInt()}% (${matchedNibPx.roundToInt()} px)",
                                color = Color(0xFFDF8856),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    HorizontalDivider(color = Color(0xFF262B38))

                    Text("Placement Rule (موضع الحركة)", color = Color(0xFFDF8856), style = MaterialTheme.typography.labelMedium)
                    Text(selectedMark.placementRuleAr, color = Color(0xFFF6EBD6), style = MaterialTheme.typography.bodySmall)
                    Text(selectedMark.placementRuleEn, color = Color(0xFF9AA2B4), style = MaterialTheme.typography.bodySmall)

                    Text("Stroke Execution (طريقة الكتابة)", color = Color(0xFFDF8856), style = MaterialTheme.typography.labelMedium)
                    Text(selectedMark.strokeGuideAr, color = Color(0xFFF6EBD6), style = MaterialTheme.typography.bodySmall)
                    Text(selectedMark.strokeGuideEn, color = Color(0xFF9AA2B4), style = MaterialTheme.typography.bodySmall)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSwitchToMatchedHarakatBrush(matchedNibPx) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Use ${matchedNibPx.roundToInt()}px Qalam")
                        }
                        FilledTonalButton(
                            onClick = {
                                onPlaceGhostGuide(
                                    PlacedHarakatGhost(
                                        mark = selectedMark,
                                        scalePx = (activeMainQalamPx * 2.4f).coerceIn(48f, 220f)
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("+ Trace Guide")
                        }
                    }

                    OutlinedButton(
                        onClick = { onExportHarakatSvg(selectedMark) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Export ${selectedMark.nameEn} Guide as SVG")
                    }
                }
            }
        }
    }
}

@Composable
private fun HarakatMiniPreview(mark: HarakatMarkUi, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val scale = size.minDimension * 0.85f
        for (stroke in mark.strokes) {
            if (stroke.size < 2) continue
            val path = Path().apply {
                stroke.forEachIndexed { idx, pt ->
                    val px = cx + pt.x * scale
                    val py = cy + pt.y * scale
                    if (idx == 0) moveTo(px, py) else lineTo(px, py)
                }
            }
            drawPath(
                path = path,
                color = Color(0xFFF6EBD6),
                style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
private fun HarakatEnlargedGuideCanvas(mark: HarakatMarkUi, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val gridCol = Color(0xFFF2E9DC).copy(alpha = 0.14f)

        for (i in 1..3) {
            val p = w * (i / 4f)
            drawLine(gridCol, Offset(p, 0f), Offset(p, h), strokeWidth = 1f)
            drawLine(gridCol, Offset(0f, p), Offset(w, p), strokeWidth = 1f)
        }

        val scale = size.minDimension * 0.82f
        for (stroke in mark.strokes) {
            if (stroke.size < 2) continue
            val path = Path().apply {
                stroke.forEachIndexed { idx, pt ->
                    val px = cx + pt.x * scale
                    val py = cy + pt.y * scale
                    if (idx == 0) moveTo(px, py) else lineTo(px, py)
                }
            }
            drawPath(
                path = path,
                color = Color(0xFFF6EBD6),
                style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            val start = stroke.first()
            drawCircle(
                color = Color(0xFFDF8856),
                radius = 5.5f,
                center = Offset(cx + start.x * scale, cy + start.y * scale)
            )
        }
    }
}
