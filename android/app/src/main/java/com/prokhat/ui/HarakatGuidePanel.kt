package com.prokhat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlin.math.roundToInt
import io.github.artcraftandroid.procraft.ui.SliderHold

data class PlacedHarakatGhost(
    val instanceId: String = UUID.randomUUID().toString().take(8),
    val mark: Haraka,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.35f,
    val scalePx: Float = 96f,
    val rotationDeg: Float = 0f,
    val opacity: Float = 0.42f,
    val locked: Boolean = false
)

/**
 * The guides over the page, which is laid out in canvas pixels. With [onSelectGhost] a tap on one
 * selects it, or within [tapReach] of one, which is in canvas pixels too and so follows the zoom.
 * The selected one is moved and pinched anywhere on the page, or sized and turned by the handle at its corner.
 */
@Composable
fun HarakatCanvasGhostOverlay(
    ghosts: List<PlacedHarakatGhost>,
    selectedGhostId: String?,
    onUpdateGhost: (PlacedHarakatGhost) -> Unit,
    modifier: Modifier = Modifier,
    onSelectGhost: ((String) -> Unit)? = null,
    tapReach: () -> Float = { 0f }
) {
    if (ghosts.isEmpty()) return

    val active = ghosts.firstOrNull { it.instanceId == selectedGhostId && !it.locked }
    val latest by rememberUpdatedState(active)
    val placed by rememberUpdatedState(ghosts)
    val select by rememberUpdatedState(onSelectGhost)
    val reach by rememberUpdatedState(tapReach)
    val onUpdate by rememberUpdatedState(onUpdateGhost)
    // the corner whose handle is being drawn, so it doesn't change for another on the way
    var corner by remember { mutableStateOf<Int?>(null) }
    val tapMod = if (onSelectGhost != null) {
        modifier.pointerInput(Unit) {
            detectTapGestures { p ->
                placed.at(p, size.width.toFloat(), size.height.toFloat(), reach())?.let { select?.invoke(it.instanceId) }
            }
        }
    } else {
        modifier
    }
    val gestureMod = if (active != null) {
        tapMod.pointerInput(active.instanceId) {
            detectTransformGestures { _, pan, zoom, rotation ->
                val active = latest ?: return@detectTransformGestures
                val w = size.width.coerceAtLeast(1).toFloat()
                val h = size.height.coerceAtLeast(1).toFloat()
                onUpdateGhost(
                    active.copy(
                        xFraction = (active.xFraction + pan.x / w).coerceIn(0.05f, 0.95f),
                        yFraction = (active.yFraction + pan.y / h).coerceIn(0.05f, 0.95f),
                        scalePx = (active.scalePx * zoom).coerceIn(GUIDE_LEAST_PX, guideMost(w, h)),
                        rotationDeg = (active.rotationDeg + rotation) % 360f
                    )
                )
            }
        }.pointerInput(active.instanceId, "handle") {
            // the handle, by one finger or the pen: before the guide's own move and pinch, which it stops
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val held = latest ?: return@awaitEachGesture
                val w = size.width.coerceAtLeast(1).toFloat()
                val h = size.height.coerceAtLeast(1).toFloat()
                val out = reach()
                if (out <= 0f) return@awaitEachGesture
                // (a guide grown past the page's edges has its corners off it: the handle is held at the edge)
                val at = held.handleAt(w, h, out).let { Offset(it.x.coerceIn(0f, w), it.y.coerceIn(0f, h)) }
                if ((down.position - at).getDistance() > out * 1.5f) return@awaitEachGesture
                down.consume()
                corner = held.handleCorner(w, h, out)
                try {
                    drag(down.id) {
                        it.consume()
                        onUpdate(held.drawnBy(down.position, it.position, w, h))
                    }
                } finally {
                    corner = null
                }
            }
        }
    } else {
        tapMod
    }

    Canvas(modifier = gestureMod.fillMaxSize()) {
        for (g in ghosts) drawGhost(g, g.instanceId == selectedGhostId)
        val out = tapReach()
        if (active != null && out > 0f) {
            val at = active.handleAt(size.width, size.height, out, corner ?: active.handleCorner(size.width, size.height, out))
                .let { Offset(it.x.coerceIn(0f, size.width), it.y.coerceIn(0f, size.height)) }
            drawLine(Color(0xFFDF8856), Offset(active.xFraction * size.width, active.yFraction * size.height), at, out / 10)
            drawCircle(Color(0xFFDF8856), out * 0.7f, at)
            drawCircle(Color.White, out * 0.7f, at, style = Stroke(out / 6))
        }
    }
}

/** A light guide with a thin dark edge, so it is seen on any paper and over what is painted. */
internal fun DrawScope.drawGhost(g: PlacedHarakatGhost, selected: Boolean) {
    val alpha = g.opacity.coerceIn(0.10f, 0.90f)
    val edge = (size.minDimension / 800f).coerceAtLeast(1f) / g.scalePx
    withTransform({
        translate(left = size.width * g.xFraction, top = size.height * g.yFraction)
        rotate(degrees = g.rotationDeg, pivot = Offset.Zero)
        scale(g.scalePx, g.scalePx, Offset.Zero)
    }) {
        drawPath(g.mark.outline, (if (selected) Color(0xFFDF8856) else Color(0xFFF6EBD6)).copy(alpha = alpha))
        drawPath(g.mark.outline, Color(0xFF111318).copy(alpha = (alpha * 1.6f).coerceAtMost(0.90f)), style = Stroke(edge))
    }
}

@Composable
fun HarakatGuidePanel(
    activeMainQalamPx: Float,
    placedGhosts: List<PlacedHarakatGhost>,
    onPlaceGhostGuide: (PlacedHarakatGhost) -> Unit,
    onClearGhosts: () -> Unit,
    onSwitchToMatchedHarakatBrush: (targetSizePx: Float) -> Unit,
    onExportHarakatSvg: (Haraka) -> Unit,
    onAddToCanvas: (Haraka) -> Unit,
    onEditAsShape: (Haraka) -> Unit,
    modifier: Modifier = Modifier,
    selectedGhost: PlacedHarakatGhost? = null,
    onDuplicateGhost: (PlacedHarakatGhost) -> Unit = {},
    onDeleteGhost: (PlacedHarakatGhost) -> Unit = {},
    onChangeGhost: (PlacedHarakatGhost) -> Unit = {},
    /** The largest size a guide may be given here, in canvas pixels. */
    guideMostPx: Float = 420f,
    /** How many taps guides have had: another on the one selected shows its mark again. */
    guideTaps: Int = 0,
    /** The canvas pixels a new guide needs to show clearly, as the canvas is seen now. */
    clearPx: () -> Float = { 0f }
) {
    val assets = LocalContext.current.assets
    val catalog = remember { harakatCatalog(assets) }
    // null is every shape, or every script
    var shape by rememberSaveable { mutableStateOf<HarakaShape?>(null) }
    var script by rememberSaveable { mutableStateOf<HarakaScript?>(null) }
    var selectedId by rememberSaveable { mutableStateOf(catalog.first().id) }
    val shown = remember(shape, script) {
        catalog.filter { (shape == null || it.shape == shape) && (script == null || it.script == script) }
    }
    val sections = remember(shown) { shown.groupBy { it.shape }.toList() }
    val selectedMark = shown.firstOrNull { it.id == selectedId } ?: shown.first()
    // a guide just selected has its mark here, so that what is added is what was tapped
    var guideShown by rememberSaveable { mutableStateOf<String?>(null) }
    val tapped = selectedGhost?.let { "${it.instanceId} $guideTaps" }
    LaunchedEffect(tapped) {
        if (selectedGhost == null || tapped == guideShown) return@LaunchedEffect
        guideShown = tapped
        val mark = selectedGhost.mark
        selectedId = mark.id
        if (shape != null && shape != mark.shape) shape = null
        if (script != null && script != mark.script) script = null
    }
    val matchedNibPx = (activeMainQalamPx * selectedMark.shape.qalamRatio).coerceAtLeast(3f)

    Surface(
        modifier = modifier.widthIn(min = 380.dp, max = 470.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF1A1D26),
        tonalElevation = 8.dp
    ) {
        val sliderHold = remember { SliderHold() }
        CompositionLocalProvider(LocalSliderHold provides sliderHold) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .steadyScroll(sliderHold),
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

                if (selectedGhost != null) Column {
                    Text("Selected guide · الدليل المحدد", color = Color(0xFF9AA2B4), style = MaterialTheme.typography.labelSmall)
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { onDuplicateGhost(selectedGhost) }, modifier = Modifier.weight(1f)) {
                            Text("Duplicate · كرّر")
                        }
                        OutlinedButton(onClick = { onDeleteGhost(selectedGhost) }, modifier = Modifier.weight(1f)) {
                            Text("Delete · احذف", color = Color(0xFFFF8888))
                        }
                    }
                    BrushParamSlider("Size · الحجم", selectedGhost.scalePx.coerceIn(GUIDE_LEAST_PX, guideMostPx),
                        GUIDE_LEAST_PX..guideMostPx, "${selectedGhost.scalePx.roundToInt()} px", {}) {
                        onChangeGhost(selectedGhost.copy(scalePx = it))
                    }
                    // (-180 to 180, straight in the middle)
                    val turn = (selectedGhost.rotationDeg % 360f).let { if (it > 180f) it - 360f else if (it < -180f) it + 360f else it }
                    BrushParamSlider("Turn · الدوران", turn, -180f..180f, "${turn.roundToInt()}°", {}) {
                        onChangeGhost(selectedGhost.copy(rotationDeg = it))
                    }
                }

                HarakatFilter("Shape · الشكل", HarakaShape.entries, shape, { "${it.labelAr} • ${it.labelEn}" },
                    { kind -> catalog.count { (kind == null || it.shape == kind) && (script == null || it.script == script) } }) { shape = it }
                HarakatFilter("Script · الخط", HarakaScript.entries, script, { "${it.labelAr} • ${it.labelEn}" },
                    { hand -> catalog.count { (hand == null || it.script == hand) && (shape == null || it.shape == shape) } }) { script = it }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    // another choice starts from its top
                    state = rememberSaveable(shape, script, saver = LazyGridState.Saver) { LazyGridState() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .testTag("harakat marks"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for ((kind, marks) in sections) {
                        item(key = kind.name, span = { GridItemSpan(maxLineSpan) }) {
                            Text("${kind.labelAr} • ${kind.labelEn} (${marks.size})", color = Color(0xFFDF8856),
                                style = MaterialTheme.typography.labelMedium)
                        }
                        items(marks, key = { it.id }) { mark ->
                            val isSel = mark.id == selectedMark.id
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSel) Color(0xFF282E42) else Color(0xFF12141B))
                                    .border(
                                        width = if (isSel) 1.5.dp else 1.dp,
                                        color = if (isSel) Color(0xFFDF8856) else Color(0xFF262B38),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .selectable(isSel) { selectedId = mark.id }
                                    .semantics { contentDescription = mark.nameEn }
                            ) {
                                HarakatPreview(mark, Modifier.fillMaxSize().padding(8.dp))
                            }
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
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Zone: ${selectedMark.shape.zone}",
                                color = Color(0xFF8FB8FF),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = "Script: ${selectedMark.script.labelAr} • ${selectedMark.script.labelEn}",
                                color = Color(0xFFD5DAE5),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = "Qalam Ratio: ${(selectedMark.shape.qalamRatio * 100).roundToInt()}% (${matchedNibPx.roundToInt()} px)",
                                color = Color(0xFFDF8856),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        HorizontalDivider(color = Color(0xFF262B38))

                        Text("Placement Rule (موضع الحركة)", color = Color(0xFFDF8856), style = MaterialTheme.typography.labelMedium)
                        ArabicNote(selectedMark.shape.placeAr)
                        Text(selectedMark.shape.placeEn, color = Color(0xFF9AA2B4), style = MaterialTheme.typography.bodySmall)

                        selectedMark.shape.write?.let { (ar, en) ->
                            Text("Stroke Execution (طريقة الكتابة)", color = Color(0xFFDF8856), style = MaterialTheme.typography.labelMedium)
                            ArabicNote(ar)
                            Text(en, color = Color(0xFF9AA2B4), style = MaterialTheme.typography.bodySmall)
                        }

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
                                            scalePx = newMarkSide(activeMainQalamPx, clearPx())
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Tracing guide · دليل للتتبع", textAlign = TextAlign.Center)
                            }
                        }

                        OutlinedButton(
                            onClick = { onExportHarakatSvg(selectedMark) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Export ${selectedMark.nameEn} as SVG")
                        }
                    }
                }
            }

            // below the scrolling part: what puts the mark on the canvas is always in sight
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HarakatEnlargedGuideCanvas(
                    mark = selectedMark,
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF191D35))
                )
                Text(
                    text = "${selectedMark.nameAr}\n${selectedMark.nameEn}",
                    color = Color(0xFFF6EBD6),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onAddToCanvas(selectedMark) }, modifier = Modifier.weight(1f)) {
                    Text("+ Add to canvas · أضف للوحة", textAlign = TextAlign.Center)
                }
                FilledTonalButton(onClick = { onEditAsShape(selectedMark) }, modifier = Modifier.weight(1f)) {
                    Text("Edit as shape · حرّر كشكل", textAlign = TextAlign.Center)
                }
            }
        } }
    }
}

@Composable
private fun ArabicNote(text: String) = Text(text, Modifier.fillMaxWidth(), Color(0xFFF6EBD6),
    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Rtl))

/** A row of choices, each with how many marks it would show. Tapping the chosen one again shows them all. */
@Composable
private fun <T> HarakatFilter(title: String, choices: List<T>, chosen: T?, label: (T) -> String, count: (T?) -> Int, onChoose: (T?) -> Unit) {
    Column {
        Text(title, color = Color(0xFF9AA2B4), style = MaterialTheme.typography.labelSmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            FilterChip(chosen == null, { onChoose(null) }, { Text("الكل • All (${count(null)})") })
            for (choice in choices) {
                val n = count(choice)
                FilterChip(chosen == choice, { onChoose(if (chosen == choice) null else choice) },
                    { Text("${label(choice)} ($n)") }, enabled = n > 0 || chosen == choice)
            }
        }
    }
}

private fun DrawScope.drawHaraka(mark: Haraka, side: Float) = withTransform({
    translate(size.width / 2, size.height / 2)
    scale(side, side, Offset.Zero)
}) { drawPath(mark.outline, Color(0xFFF6EBD6)) }

@Composable
private fun HarakatPreview(mark: Haraka, modifier: Modifier = Modifier) {
    Canvas(modifier) { drawHaraka(mark, size.minDimension) }
}

@Composable
private fun HarakatEnlargedGuideCanvas(mark: Haraka, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val gridCol = Color(0xFFF2E9DC).copy(alpha = 0.14f)

        for (i in 1..3) {
            val p = w * (i / 4f)
            drawLine(gridCol, Offset(p, 0f), Offset(p, h), strokeWidth = 1f)
            drawLine(gridCol, Offset(0f, p), Offset(w, p), strokeWidth = 1f)
        }
        drawHaraka(mark, size.minDimension * 0.82f)
    }
}
