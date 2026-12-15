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
import com.prokhat.io.ProcreateSafImporter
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

/**
 * Resolves localized strings from `values/strings.prokhat.xml` and `values-ar/strings.prokhat.xml`
 * without hardcoding an upstream Gradle `R` package import.
 */
@Composable
private fun prokhatText(resName: String, fallback: String): String {
    val ctx = LocalContext.current
    return remember(ctx.resources.configuration, resName) {
        resolveProKhatString(ctx, resName, fallback)
    }
}

private fun resolveProKhatString(context: Context, resName: String, fallback: String): String {
    val id = context.resources.getIdentifier(resName, "string", context.packageName)
    return if (id != 0) context.getString(id) else fallback
}

/**
 * Single drop-in Compose host wrapping upstream ProCraft's canvas viewport.
 * Wires in one place:
 *  - Persistent Arabic Calligraphy brush sets, custom grid stacks, M-Pencil prefs, paper ground & RTL dock side
 *  - Real artwork canvas dimensions (`canvasWidthPx` x `canvasHeightPx`) for vector SVG & spec-sheet export
 *  - Auto-synced Nuqta (with Nastaliq Kursi slope) & Harakat grid overlays (`MultiGridCanvasOverlay`)
 *  - Interactive Harakat ghost-trace overlay (`HarakatCanvasGhostOverlay`)
 *  - Floating one-tap **Main Qalam <-> Harakat Qalam** switcher, RTL dock flip, & Ahar Paper swatches
 *  - SAF `.prokhat-brushes.json` pack export/import hooks & thread-safe `.procreate` import dialog
 */
@Composable
fun ProKhatStudioHost(
    activeMainBrushSizePx: Float,
    canvasWidthPx: Int = 2880,
    canvasHeightPx: Int = 1920,
    galleryDir: String,
    pendingImportUri: Uri?,
    onActiveBrushSelected: (ArabicCalligraphyBrushUi, Float) -> Unit,
    onPaperColorChanged: (AharPaperPreset) -> Unit,
    onOpenImportedArtwork: (String) -> Unit,
    onDismissImportUri: () -> Unit,
    onExportStackSvg: (stackJson: String, canvasW: Int, canvasH: Int) -> Unit,
    onExportHarakatSvg: (HarakatMarkUi) -> Unit,
    onExportBrushPackJson: ((setName: String, setJson: String) -> Unit)? = null,
    onRequestImportBrushPack: ((onJsonLoaded: (String) -> Unit) -> Unit)? = null,
    canvasContent: @Composable BoxScope.() -> Unit
) {
    val context = LocalContext.current
    val prefsStore = remember { ProKhatPrefsStore(context) }
    val safImporter = remember { ProcreateSafImporter(context) }

    var activeDrawer by remember { mutableStateOf(ProKhatDrawerTab.NONE) }
    var brushSets by remember { mutableStateOf(prefsStore.loadBrushSets()) }
    var activeBrush by remember {
        mutableStateOf(
            brushSets.firstOrNull()?.brushes?.firstOrNull()
                ?: factoryDefaultArabicBrushes().first()
        )
    }
    var isHarakatMode by remember { mutableStateOf(false) }

    var mPencilPrefs by remember { mutableStateOf(prefsStore.loadMPencilPrefs()) }
    var dockOnLeft by remember { mutableStateOf(prefsStore.loadDockOnLeft()) }
    var customGridPresets by remember { mutableStateOf(prefsStore.loadCustomGridPresets()) }
    var gridLayers by remember { mutableStateOf<List<StackOverlayLayer>>(emptyList()) }
    var selectedGridId by remember { mutableStateOf<String?>(null) }
    var harakatGhosts by remember { mutableStateOf<List<PlacedHarakatGhost>>(emptyList()) }
    var selectedGhostId by remember { mutableStateOf<String?>(null) }

    // Ensure Rust's native brush library file is initialized on disk alongside UI persistence
    LaunchedEffect(Unit) {
        runCatching {
            CalligraphyBrushNativeBridge.nativeLoadOrInitLibrary(prefsStore.brushLibraryFilePath)
        }
    }

    val papers = remember { builtInAharPaperPresets() }
    var activePaper by remember {
        val savedId = prefsStore.loadPaperPresetId()
        mutableStateOf(papers.firstOrNull { it.id == savedId } ?: papers.first())
    }

    // Auto-sync Nuqta & Harakat overlays whenever main Qalam size changes
    LaunchedEffect(activeMainBrushSizePx, activeBrush.id) {
        if (gridLayers.any { it.syncToActiveQalam }) {
            gridLayers = syncStackToActiveQalam(gridLayers, activeMainBrushSizePx)
        }
    }

    val harakatSizePx = (activeMainBrushSizePx * 0.38f).coerceAtLeast(3f)
    val drawerAlignment = if (dockOnLeft) Alignment.CenterStart else Alignment.CenterEnd
    val drawerHorizontalPadding = if (dockOnLeft) PaddingValues(start = 16.dp, top = 64.dp, bottom = 84.dp)
    else PaddingValues(end = 16.dp, top = 64.dp, bottom = 84.dp)

    fun persistAndSetBrushes(updated: List<CalligraphyBrushSetUi>) {
        brushSets = updated
        prefsStore.saveBrushSets(updated)
    }

    fun toggleMainVsHarakatQalam() {
        isHarakatMode = !isHarakatMode
        if (isHarakatMode) {
            val harakatNib = activeBrush.copy(
                id = "${activeBrush.id}_harakat",
                nameEn = "${activeBrush.nameEn} (Harakat)",
                nameAr = "تشكيل ${activeBrush.nameAr}",
                defaultSizePx = harakatSizePx,
                spacingPct = minOf(activeBrush.spacingPct, 1.2f),
                velocityInkDepletion = 0f
            )
            onActiveBrushSelected(harakatNib, harakatSizePx)
        } else {
            onActiveBrushSelected(activeBrush, activeMainBrushSizePx)
        }
    }

    val labelBrushes = prokhatText("prokhat_tab_brushes", "Brushes")
    val labelGrids = prokhatText("prokhat_tab_grids", "Grids")
    val labelHarakat = prokhatText("prokhat_tab_harakat", "Harakat")
    val labelMPencil = prokhatText("prokhat_tab_mpencil", "M-Pencil")
    val labelDockFlip = prokhatText("prokhat_dock_flip", "Flip Dock")
    val labelHarakatMode = prokhatText("prokhat_mode_harakat_qalam", "تشكيل")

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Upstream ProCraft Vulkan/GLES Canvas
        canvasContent()

        // 2. Stackable Multi-Overlay Grid Layer (11 grid types incl. Nuqta + Nastaliq Kursi + Harakat + Lawha)
        MultiGridCanvasOverlay(
            layers = gridLayers,
            selectedLayerId = selectedGridId,
            onUpdateLayer = { updated ->
                gridLayers = gridLayers.map { if (it.id == updated.id) updated else it }
            }
        )

        // 3. Interactive Harakat Ghost-Trace Overlay
        HarakatCanvasGhostOverlay(
            ghosts = harakatGhosts,
            selectedGhostId = selectedGhostId,
            onUpdateGhost = { updated ->
                harakatGhosts = harakatGhosts.map { if (it.instanceId == updated.instanceId) updated else it }
            }
        )

        // 4. Floating Studio Action Pill (Bottom-Center, clears top notch & side sliders)
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xEE191D35),
            tonalElevation = 10.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // One-Tap Main Qalam <-> Harakat Qalam Switcher
                FilledTonalButton(
                    onClick = ::toggleMainVsHarakatQalam,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isHarakatMode) Color(0xFFDF8856) else Color(0xFF28304C),
                        contentColor = if (isHarakatMode) Color(0xFF191D35) else Color(0xFFF6EBD6)
                    )
                ) {
                    Text(
                        text = if (isHarakatMode) "$labelHarakatMode ${harakatSizePx.roundToInt()}px"
                        else "${activeBrush.nameAr} ${activeMainBrushSizePx.roundToInt()}px",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                StudioPillTab(labelBrushes, activeDrawer == ProKhatDrawerTab.BRUSHES) {
                    activeDrawer = if (activeDrawer == ProKhatDrawerTab.BRUSHES) ProKhatDrawerTab.NONE else ProKhatDrawerTab.BRUSHES
                }
                StudioPillTab("$labelGrids (${gridLayers.count { it.visible }})", activeDrawer == ProKhatDrawerTab.GRIDS) {
                    activeDrawer = if (activeDrawer == ProKhatDrawerTab.GRIDS) ProKhatDrawerTab.NONE else ProKhatDrawerTab.GRIDS
                }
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
                        val selected = paper.id == activePaper.id
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(paper.color)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color(0xFFDF8856) else Color(0xFF6B748B),
                                    shape = CircleShape
                                )
                                .clickable {
                                    activePaper = paper
                                    prefsStore.savePaperPresetId(paper.id)
                                    onPaperColorChanged(paper)
                                }
                        )
                    }
                }
            }
        }

        // 5. Contextual Studio Drawers (docked left by default for right-handed Arabic RTL writing)
        when (activeDrawer) {
            ProKhatDrawerTab.NONE -> Unit
            ProKhatDrawerTab.BRUSHES -> {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(0.90f)
                        .fillMaxHeight(0.80f)
                ) {
                    ArabicCalligraphyBrushStudioScreen(
                        sets = brushSets,
                        activeBrushId = activeBrush.id,
                        onSetsChange = ::persistAndSetBrushes,
                        onSelectActiveBrush = { chosen ->
                            activeBrush = chosen
                            isHarakatMode = false
                            onActiveBrushSelected(chosen, chosen.defaultSizePx)
                        },
                        onExportSetPack = onExportBrushPackJson?.let { exporter ->
                            { set -> exporter(set.nameEn, prefsStore.exportBrushSetToJson(set)) }
                        },
                        onImportSetPack = onRequestImportBrushPack?.let { importer ->
                            {
                                importer { rawJson ->
                                    prefsStore.importBrushSetFromJson(rawJson)?.let { importedSet ->
                                        persistAndSetBrushes(brushSets + importedSet)
                                    }
                                }
                            }
                        }
                    )
                }
            }
            ProKhatDrawerTab.GRIDS -> {
                Box(
                    modifier = Modifier
                        .align(drawerAlignment)
                        .padding(drawerHorizontalPadding)
                ) {
                    GridOverlayStackPanel(
                        layers = gridLayers,
                        selectedLayerId = selectedGridId,
                        customPresets = customGridPresets,
                        onLayersChange = { gridLayers = it },
                        onSelectLayer = { selectedGridId = it },
                        onSavePreset = { name, stack ->
                            val updated = customGridPresets.filterNot { it.name == name } + StackPresetEntry(name, stack)
                            customGridPresets = updated
                            prefsStore.saveCustomGridPresets(updated)
                        },
                        onExportStackSvg = {
                            val w = canvasWidthPx.coerceAtLeast(1)
                            val h = canvasHeightPx.coerceAtLeast(1)
                            val json = serializeStackToRustJson(gridLayers, w.toFloat(), h.toFloat())
                            onExportStackSvg(json, w, h)
                        }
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
                        onSwitchToMatchedHarakatBrush = { targetPx ->
                            isHarakatMode = true
                            val derived = activeBrush.copy(
                                id = "${activeBrush.id}_harakat",
                                defaultSizePx = targetPx
                            )
                            onActiveBrushSelected(derived, targetPx)
                        },
                        onExportHarakatSvg = onExportHarakatSvg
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
                        prefs = mPencilPrefs,
                        onPrefsChange = { updated ->
                            mPencilPrefs = updated
                            prefsStore.saveMPencilPrefs(updated)
                        }
                    )
                }
            }
        }

        // 6. Thread-Safe .procreate Import Dialog
        pendingImportUri?.let { uri ->
            ProcreateImportDialog(
                uri = uri,
                galleryDir = galleryDir,
                importer = safImporter,
                onOpenArtwork = { artworkId ->
                    onDismissImportUri()
                    onOpenImportedArtwork(artworkId)
                },
                onDismiss = onDismissImportUri
            )
        }
    }
}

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
