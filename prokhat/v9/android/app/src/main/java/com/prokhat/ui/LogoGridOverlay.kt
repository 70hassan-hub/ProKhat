package com.prokhat.ui

import com.prokhat.ProKhatNativeLoader
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private const val PHI = 1.618034f

data class LogoGridState(
    val enabled: Boolean = false,
    val divisions: Int = 12,                     // 6..24 (12 divides by 2, 3, 4, 6)
    val showConstructionCircles: Boolean = true, // 6:4:3 harmonic radii (1/2, 1/3, 1/4)
    val showGoldenCircle: Boolean = true,        // 1/phi diameter (~0.618 * side)
    val centerXFraction: Float = 0.5f,           // Normalized to canvas viewport
    val centerYFraction: Float = 0.5f,
    val sideFraction: Float = 0.72f,             // Relative to min(canvasW, canvasH)
    val rotationDeg: Float = 0f,
    val locked: Boolean = true,
    val snapEnabled: Boolean = false,
    val opacity: Float = 0.40f,
    val strokeWidthPx: Float = 2.5f,
    val lineColor: Color = Color(0xFFF6EBD6),    // Warm Ivory
    val goldenColor: Color = Color(0xFFDF8856)   // Brushed Copper
)

data class LogoGridNamedPreset(
    val name: String,
    val state: LogoGridState
)

object LogoGridNativeBridge {
    init { ProKhatNativeLoader.ensureLoaded() }

    external fun nativeExportSvg(
        canvasW: Int,
        canvasH: Int,
        divisions: Int,
        showHarmonic: Boolean,
        showGolden: Boolean,
        centerX: Float,
        centerY: Float,
        sidePx: Float,
        rotationDeg: Float,
        opacity: Float,
        strokeWidthPx: Float,
        colorArgb: Int,
        goldenArgb: Int
    ): String

    external fun nativeSnapPoint(
        x: Float,
        y: Float,
        divisions: Int,
        showHarmonic: Boolean,
        showGolden: Boolean,
        centerX: Float,
        centerY: Float,
        sidePx: Float,
        rotationDeg: Float,
        snapRadiusPx: Float
    ): FloatArray

    external fun nativeExportStackSvgJson(
        stackJson: String,
        canvasW: Int,
        canvasH: Int
    ): String?

    external fun nativeExportSpecSheetSvgJson(
        stackJson: String,
        canvasW: Int,
        canvasH: Int,
        projectTitle: String,
        bgHex: String,
        artworkBase64: String
    ): String?

    external fun nativeSnapStackPointJson(
        stackJson: String,
        x: Float,
        y: Float
    ): FloatArray

    fun buildSvgSaveIntent(title: String = "logo-construction-grid"): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/svg+xml"
            putExtra(Intent.EXTRA_TITLE, "$title.svg")
        }

    fun writeSvgToUri(context: Context, uri: Uri, svgContent: String) {
        context.contentResolver.openOutputStream(uri, "w")?.use { out ->
            out.write(svgContent.toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }
}

/**
 * Renders the Logo Construction Grid directly above the ProKhat canvas.
 * When `state.locked == true`, touch/stylus events pass straight through to the brush engine.
 * When unlocked, drag/pinch/rotate directly positions the square overlay over your sketch.
 */
@Composable
fun LogoGridCanvasOverlay(
    state: LogoGridState,
    onTransformChange: (LogoGridState) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.enabled) return

    val interactiveMod = if (!state.locked) {
        modifier.pointerInput(state) {
            detectTransformGestures { _, pan, zoom, rotation ->
                val w = size.width.coerceAtLeast(1).toFloat()
                val h = size.height.coerceAtLeast(1).toFloat()
                onTransformChange(
                    state.copy(
                        centerXFraction = (state.centerXFraction + pan.x / w).coerceIn(0.05f, 0.95f),
                        centerYFraction = (state.centerYFraction + pan.y / h).coerceIn(0.05f, 0.95f),
                        sideFraction = (state.sideFraction * zoom).coerceIn(0.15f, 1.50f),
                        rotationDeg = (state.rotationDeg + rotation) % 360f
                    )
                )
            }
        }
    } else {
        modifier
    }

    Canvas(modifier = interactiveMod.fillMaxSize()) {
        val cx = size.width * state.centerXFraction
        val cy = size.height * state.centerYFraction
        val side = minOf(size.width, size.height) * state.sideFraction
        val half = side / 2f
        val divs = state.divisions.coerceIn(6, 24)
        val step = side / divs.toFloat()

        val divColor = state.lineColor.copy(alpha = state.opacity.coerceIn(0.05f, 1f))
        val symColor = state.lineColor.copy(alpha = (state.opacity * 1.45f).coerceIn(0.1f, 1f))
        val goldColor = state.goldenColor.copy(alpha = (state.opacity * 1.5f).coerceIn(0.15f, 1f))

        withTransform({
            translate(left = cx, top = cy)
            rotate(degrees = state.rotationDeg, pivot = Offset.Zero)
        }) {
            // 1. Divided square field (6..24 divisions)
            for (i in 0..divs) {
                val pos = -half + i * step
                val isBorder = (i == 0 || i == divs)
                val sw = if (isBorder) state.strokeWidthPx * 1.25f else state.strokeWidthPx
                drawLine(divColor, Offset(pos, -half), Offset(pos, half), strokeWidth = sw)
                drawLine(divColor, Offset(-half, pos), Offset(half, pos), strokeWidth = sw)
            }

            // 2. Always-on symmetry axes: both medians and both diagonals
            val symStroke = state.strokeWidthPx * 1.25f
            drawLine(symColor, Offset(-half, 0f), Offset(half, 0f), strokeWidth = symStroke)
            drawLine(symColor, Offset(0f, -half), Offset(0f, half), strokeWidth = symStroke)
            drawLine(symColor, Offset(-half, -half), Offset(half, half), strokeWidth = symStroke)
            drawLine(symColor, Offset(-half, half), Offset(half, -half), strokeWidth = symStroke)

            // 3. Three concentric harmonic circles (6:4:3 ratio => radii 1/2, 1/3, 1/4 of side)
            if (state.showConstructionCircles) {
                val harmonicRadii = floatArrayOf(side / 2f, side / 3f, side / 4f)
                for (r in harmonicRadii) {
                    drawCircle(
                        color = symColor,
                        radius = r,
                        center = Offset.Zero,
                        style = Stroke(width = state.strokeWidthPx * 1.2f)
                    )
                }
            }

            // 4. Optional Golden Circle (diameter = side / phi => radius = side / (2 * phi))
            if (state.showGoldenCircle) {
                val goldenRadius = side / (2f * PHI)
                drawCircle(
                    color = goldColor,
                    radius = goldenRadius,
                    center = Offset.Zero,
                    style = Stroke(
                        width = state.strokeWidthPx * 1.3f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f), 0f)
                    )
                )
            }
        }
    }
}

/**
 * Floating control panel for ProKhat's Canvas Guides drawer on the MatePad Pro 13.2.
 */
@Composable
fun LogoGridControlPanel(
    state: LogoGridState,
    savedPresets: List<LogoGridNamedPreset>,
    onStateChange: (LogoGridState) -> Unit,
    onSavePreset: (String, LogoGridState) -> Unit,
    onDeletePreset: (String) -> Unit,
    onExportSvgClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var presetInput by remember { mutableStateOf("") }
    val swatches = listOf(
        Color(0xFFF6EBD6), // Warm Ivory
        Color(0xFF111318), // Ink Black
        Color(0xFFDF8856), // Brushed Copper
        Color(0xFF5FA8FF)  // Blueprint Cyan
    )

    Surface(
        modifier = modifier.widthIn(min = 340.dp, max = 420.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF1A1C22),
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
                        text = "Logo Construction Grid",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "6:4:3 harmonic circles + 1/φ golden guide",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF9AA2B4)
                    )
                }
                Switch(
                    checked = state.enabled,
                    onCheckedChange = { onStateChange(state.copy(enabled = it)) }
                )
            }

            HorizontalDivider(color = Color(0xFF2B303C))

            // Divisions (6 to 24) + quick harmonic divisor chips
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Grid Divisions", color = Color.White, fontWeight = FontWeight.Medium)
                    Text("${state.divisions} × ${state.divisions}", color = Color(0xFFDF8856))
                }
                Slider(
                    value = state.divisions.toFloat(),
                    onValueChange = { onStateChange(state.copy(divisions = it.roundToInt().coerceIn(6, 24))) },
                    valueRange = 6f..24f,
                    steps = 17
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(6, 8, 12, 16, 24).forEach { count ->
                        FilterChip(
                            selected = state.divisions == count,
                            onClick = { onStateChange(state.copy(divisions = count)) },
                            label = { Text("$count") }
                        )
                    }
                }
            }

            // Circle & workflow toggles
            GridSwitchRow(
                label = "6:4:3 Harmonic Circles",
                checked = state.showConstructionCircles,
                onChange = { onStateChange(state.copy(showConstructionCircles = it)) }
            )
            GridSwitchRow(
                label = "Golden Circle (1/φ)",
                checked = state.showGoldenCircle,
                onChange = { onStateChange(state.copy(showGoldenCircle = it)) }
            )
            GridSwitchRow(
                label = "Magnetic Stroke Snap",
                checked = state.snapEnabled,
                onChange = { onStateChange(state.copy(snapEnabled = it)) }
            )
            GridSwitchRow(
                label = "Lock Overlay Position",
                checked = state.locked,
                onChange = { onStateChange(state.copy(locked = it)) }
            )

            HorizontalDivider(color = Color(0xFF2B303C))

            // Opacity, Line Width & Color Swatches
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Opacity", color = Color(0xFFD5DAE5))
                Text("${(state.opacity * 100).roundToInt()}%", color = Color(0xFF9AA2B4))
            }
            Slider(
                value = state.opacity,
                onValueChange = { onStateChange(state.copy(opacity = it)) },
                valueRange = 0.05f..1.0f
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Line Width", color = Color(0xFFD5DAE5))
                Text(String.format("%.1f px", state.strokeWidthPx), color = Color(0xFF9AA2B4))
            }
            Slider(
                value = state.strokeWidthPx,
                onValueChange = { onStateChange(state.copy(strokeWidthPx = it)) },
                valueRange = 1.0f..8.0f
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Line Color", color = Color(0xFFD5DAE5))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    swatches.forEach { swatch ->
                        val selected = state.lineColor.toArgb() == swatch.toArgb()
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color(0xFFDF8856) else Color(0xFF475063),
                                    shape = CircleShape
                                )
                                .clickable { onStateChange(state.copy(lineColor = swatch)) }
                        )
                    }
                }
            }

            // Transform Reset & SVG Export
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onStateChange(
                            state.copy(
                                centerXFraction = 0.5f,
                                centerYFraction = 0.5f,
                                sideFraction = 0.72f,
                                rotationDeg = 0f
                            )
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Reset Position")
                }
                Button(
                    onClick = onExportSvgClick,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Export SVG")
                }
            }

            // Workspace Presets
            HorizontalDivider(color = Color(0xFF2B303C))
            Text("Saved Grid Presets", color = Color.White, fontWeight = FontWeight.Medium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = presetInput,
                    onValueChange = { presetInput = it },
                    placeholder = { Text("Preset name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = {
                        val trimmed = presetInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onSavePreset(trimmed, state)
                            presetInput = ""
                        }
                    }
                ) {
                    Text("Save")
                }
            }
            savedPresets.forEach { preset ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { onStateChange(preset.state.copy(enabled = true)) }) {
                        Text(preset.name, color = Color(0xFFF6EBD6))
                    }
                    TextButton(onClick = { onDeletePreset(preset.name) }) {
                        Text("Delete", color = Color(0xFFFF8888))
                    }
                }
            }
        }
    }
}

@Composable
private fun GridSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color(0xFFD5DAE5))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
