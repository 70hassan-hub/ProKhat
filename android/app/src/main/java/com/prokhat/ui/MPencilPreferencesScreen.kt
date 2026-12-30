package com.prokhat.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.prokhat.input.StylusAction
import kotlin.math.pow
import kotlin.math.roundToLong
import io.github.artcraftandroid.procraft.ui.SliderHold

data class MPencilPrefs(
    val pressureGamma: Float = 1.0f,
    val palmRejectionMs: Long = 250L,
    /** Whether only the pen paints, as chosen here; null while never chosen, when it goes by [penSeen]. */
    val stylusOnlyDraw: Boolean? = null,
    val showHoverCursor: Boolean = true,
    val lock144Hz: Boolean = true,
    val doubleTapAction: StylusAction = StylusAction.TOGGLE_HARAKAT_QALAM,
    val secondaryAction: StylusAction = StylusAction.OPEN_QUICK_MENU,
    /** A pen has come to the canvas on this device. */
    val penSeen: Boolean = false
) {
    /**
     * Whether a finger is kept from painting. Until a pen is seen it is not, or a tablet without
     * one could draw nothing. A [mouse] never is: no hand rests on the screen with it.
     */
    fun stylusOnly(mouse: Boolean = false): Boolean = !mouse && (stylusOnlyDraw ?: penSeen)
}

@Composable
fun MPencilPreferencesScreen(
    prefs: MPencilPrefs,
    onPrefsChange: (MPencilPrefs) -> Unit,
    modifier: Modifier = Modifier
) {
    val sliderHold = remember { SliderHold() }
    CompositionLocalProvider(LocalSliderHold provides sliderHold) { Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF14161B))
            .steadyScroll(sliderHold)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            text = "HUAWEI M-Pencil & 144 Hz Display",
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            fontWeight = FontWeight.SemiBold
        )

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1D2028),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pressure Response Curve", color = Color.White, fontWeight = FontWeight.Medium)
                    Text(
                        text = String.format("Gamma %.2f", prefs.pressureGamma),
                        color = Color(0xFF8FB8FF)
                    )
                }

                PressureCurveGraph(
                    gamma = prefs.pressureGamma,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF12141A))
                )

                SteadySlider(
                    value = prefs.pressureGamma,
                    onValueChange = { onPrefsChange(prefs.copy(pressureGamma = it)) },
                    valueRange = 0.40f..2.20f
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Light Touch (0.4)", color = Color(0xFF8C94A6), style = MaterialTheme.typography.labelSmall)
                    TextButton(onClick = { onPrefsChange(prefs.copy(pressureGamma = 1.0f)) }) {
                        Text("Reset Linear")
                    }
                    Text("Firm Press (2.2)", color = Color(0xFF8C94A6), style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1D2028),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ToggleRow(
                    title = "Stylus-Only Painting",
                    subtitle = if (prefs.stylusOnlyDraw == null && !prefs.penSeen) {
                        "Fingers paint until a pen is first used here · يرسم الإصبع إلى أن يُستعمل القلم هنا أول مرة"
                    } else {
                        "Fingers pan, zoom, rotate, and trigger undo/redo only"
                    },
                    checked = prefs.stylusOnly(),
                    onCheckedChange = { onPrefsChange(prefs.copy(stylusOnlyDraw = it)) }
                )
                HorizontalDivider(color = Color(0xFF2B303C))
                ToggleRow(
                    title = "NearLink Hover Cursor",
                    subtitle = "Preview brush outline and tilt orientation above the OLED glass",
                    checked = prefs.showHoverCursor,
                    onCheckedChange = { onPrefsChange(prefs.copy(showHoverCursor = it)) }
                )
                HorizontalDivider(color = Color(0xFF2B303C))
                ToggleRow(
                    title = "Prefer 144 Hz while drawing",
                    subtitle = "Requests the fastest available mode up to 144 Hz. HarmonyOS controls the actual rate.",
                    checked = prefs.lock144Hz,
                    onCheckedChange = { onPrefsChange(prefs.copy(lock144Hz = it)) }
                )
                HorizontalDivider(color = Color(0xFF2B303C))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Ignore new fingers after pen lift", color = Color.White, fontWeight = FontWeight.Medium)
                        Text("${prefs.palmRejectionMs} ms", color = Color(0xFF8FB8FF))
                    }
                    SteadySlider(
                        value = prefs.palmRejectionMs.toFloat(),
                        onValueChange = { onPrefsChange(prefs.copy(palmRejectionMs = it.roundToLong())) },
                        valueRange = 50f..500f
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1D2028),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Pen shortcuts · when reported by Android", color = Color.White, fontWeight = FontWeight.Medium)
                ActionSelectorRow(
                    label = "Double-Tap Barrel",
                    selected = prefs.doubleTapAction,
                    onSelect = { onPrefsChange(prefs.copy(doubleTapAction = it)) }
                )
                ActionSelectorRow(
                    label = "Secondary button",
                    selected = prefs.secondaryAction,
                    onSelect = { onPrefsChange(prefs.copy(secondaryAction = it)) }
                )
            }
        }
    } }
}

@Composable
private fun PressureCurveGraph(gamma: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.padding(16.dp)) {
        val w = size.width
        val h = size.height
        val gridColor = Color(0xFF2A2F3B)

        for (i in 1..3) {
            val x = w * (i / 4f)
            val y = h * (i / 4f)
            drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        drawLine(Color(0xFF475063), Offset(0f, h), Offset(w, 0f), strokeWidth = 2f)

        val path = Path()
        val steps = 64
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val out = t.pow(gamma).coerceIn(0f, 1f)
            val px = t * w
            val py = (1f - out) * h
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(
            path = path,
            color = Color(0xFF5FA8FF),
            style = Stroke(width = 5f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Color(0xFF9AA2B4), style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ActionSelectorRow(
    label: String,
    selected: StylusAction,
    onSelect: (StylusAction) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, color = Color(0xFFD5DAE5))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = selected == StylusAction.TOGGLE_ERASER,
                onClick = { onSelect(StylusAction.TOGGLE_ERASER) },
                label = { Text("Eraser") }
            )
            FilterChip(
                selected = selected == StylusAction.OPEN_QUICK_MENU,
                onClick = { onSelect(StylusAction.OPEN_QUICK_MENU) },
                label = { Text("QuickMenu") }
            )
            FilterChip(
                selected = selected == StylusAction.TOGGLE_HARAKAT_QALAM,
                onClick = { onSelect(StylusAction.TOGGLE_HARAKAT_QALAM) },
                label = { Text("Harakat Qalam") }
            )
        }
    }
}
