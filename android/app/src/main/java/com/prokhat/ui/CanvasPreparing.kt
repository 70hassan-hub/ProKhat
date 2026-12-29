package com.prokhat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** How long a canvas may take to show before it is said to be on its way: most take less. */
internal const val PREPARING_AFTER_MS = 900L

/**
 * Over a canvas that has not [shown] yet, that it is being made ready: the first one after an update can
 * wait for the graphics driver to be tried, and a black page read as an app that had stopped.
 */
@Composable
internal fun CanvasPreparing(shown: () -> Boolean) {
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(PREPARING_AFTER_MS)
        while (!shown()) {
            waiting = true
            delay(150)
        }
        waiting = false
    }
    if (waiting) Column(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Color(0xFFDF8856))
        Text("Preparing the canvas… · جارٍ تجهيز اللوحة", color = Color(0xFFF6EBD6))
    }
}
