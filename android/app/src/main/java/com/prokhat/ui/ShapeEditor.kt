// SPDX-License-Identifier: MIT OR Apache-2.0
package com.prokhat.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.prokhatShapeMesh
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

@Composable
private fun Action(label: String, selected: Boolean = false, enabled: Boolean = true,
                   modifier: Modifier = Modifier, click: () -> Unit) {
    Surface(modifier.heightIn(min=40.dp).clickable(enabled=enabled,onClick=click),
        color=if (selected) Color(0xffa94723) else Color(0xff2a3040),
        contentColor=if (enabled) Color.White else Color(0xff939bad),
        shape=RoundedCornerShape(10.dp)) {
        Box(Modifier.padding(horizontal=12.dp,vertical=8.dp),contentAlignment=Alignment.Center) {
            Text(label,style=MaterialTheme.typography.labelLarge)
        }
    }
}

private data class Revision(val design: Design, val source: String, val gap: Float, val frame: Boolean)

@Composable
internal fun ShapeEditor(vm: CanvasViewModel, session: CanvasSession, guides: List<StackOverlayLayer>,
                         saved: List<StackPresetEntry>, close: () -> Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val size=remember { vm.canvasSize() }
    val w=size.first
    val h=size.second
    val folder=remember { vm.artworkFolder() }
    val files=remember { BuilderFiles(w,h,folder) }
    val initial=remember { serializeStackToRustJson(guides,w.toFloat(),h.toFloat()) }
    val ink=remember { vm.colorRgb() or 0xff000000.toInt() }
    val colors=remember { listOf(ink,0xff192331.toInt(),0xff984124.toInt(),0xffd99230.toInt(),
        0xff08766b.toInt(),0xff3864a3.toInt(),0xff824582.toInt(),0xfffcfaf3.toInt()).distinct() }
    var revision by remember { mutableStateOf<Revision?>(null) }
    var savedRevision by remember { mutableStateOf<Revision?>(null) }
    val undo=remember { mutableStateListOf<Revision>() }
    val redo=remember { mutableStateListOf<Revision>() }
    var tool by remember { mutableStateOf(BuilderTool.MERGE) }
    var showGrid by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var confirmExit by remember { mutableStateOf(false) }
    var catalog by remember { mutableStateOf(false) }
    var exports by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf(false) }
    var board by remember { mutableStateOf<BuilderBoard?>(null) }
    var replace by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showDraft by remember { mutableStateOf(false) }
    val limitRaster=w.toLong()*h>33_554_432L
    fun commit(next: Revision) {
        val before=revision
        if (before==next) return
        if (before!=null) {
            undo.add(before)
            // Layer-only history shares its geometry. Bound full mesh snapshots separately.
            while (undo.size>40 || undo.asReversed().distinctBy { it.design.mesh }.size>8) undo.removeAt(0)
        }
        redo.clear()
        revision=next
        message=""
    }
    fun change(d: Design) { revision?.let { commit(it.copy(design=d)) } }
    fun task(block: suspend ()->Unit) {
        if (busy) return
        busy=true
        message=""
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: OutOfMemoryError) { message="Low memory. Try a smaller sheet or SVG." }
            catch (_: Exception) { message="Could not complete this action. Check the file or simplify the grid." }
            finally { busy=false }
        }
    }
    fun rebuild(source: String, extra: List<List<Float>> = emptyList(), gap: Float = .75f,
                frame: Boolean = false, keep: Boolean = false) {
        val prev=revision
        task {
            val mesh=withContext(Dispatchers.Default) {
                val input=JSONObject().put("stack",JSONObject(source)).put("extra",JSONArray(extra))
                    .put("frame",frame).toString()
                prokhatShapeMesh(input,w.toUInt(),h.toUInt(),gap)?.let { BuilderMesh.read(JSONObject(it)) }
            }
            if (mesh==null) {
                message="This grid is too dense. Use fewer overlays or a coarser grid."
                return@task
            }
            val base=if (keep && prev!=null) prev.design.copy(mesh=mesh,extra=extra)
                else Design(mesh,listOf(ShapeLayer(ink)),extra=extra)
            commit(Revision(base,source,gap,frame))
            if (!keep) {
                board?.fit()
                showGrid=true
                tool=BuilderTool.MERGE
            }
            if (mesh.faces.isEmpty()) message="No enclosed areas yet. Add guides or enable Page edges."
        }
    }
    fun newGrid(block: ()->Unit) {
        val d=revision?.design
        if (d!=null && (d.nodesEdited || d.extra.isNotEmpty() || d.layers.any { it.cells.isNotEmpty() })) replace=block
        else block()
    }
    fun loadDraft() {
        task {
            val draft=withContext(Dispatchers.IO) { files.load() }
            val r=Revision(draft.design,draft.source,draft.gap,draft.frame)
            revision=r
            savedRevision=r
            if (r.source!=initial && guides.isNotEmpty()) message="Reopened your draft. Choose Canvas grids to start from the current overlays."
        }
    }
    LaunchedEffect(Unit) {
        if (withContext(Dispatchers.IO) { files.exists() }) showDraft=true
        else if (guides.isEmpty()) catalog=true
        else rebuild(initial)
    }
    fun requestClose() {
        if (!busy) {
            if (revision!=savedRevision && revision?.design?.let { d ->
                    d.nodesEdited || d.extra.isNotEmpty() || d.layers.any { it.cells.isNotEmpty() } || savedRevision!=null
                }==true) confirmExit=true else close()
        }
    }
    fun save(place: Boolean = false, exit: Boolean = false) {
        val r=revision ?: return
        task {
            check(folder!=null && folder==vm.artworkFolder())
            withContext(Dispatchers.IO) { files.save(r.design,r.source,r.gap,r.frame) }
            savedRevision=r
            message="Draft saved with this artwork"
            if (place) {
                val image=withContext(Dispatchers.Default) { files.picture(r.design) }
                check(folder==vm.artworkFolder() && vm.canvasSize()==size)
                if (session.insertImage(image,false)==null) {
                    message="Draft saved. No room for a paint layer."
                    return@task
                }
                vm.refresh()
                close()
            } else if (exit) close()
        }
    }

    fun write(kind: String, uri: android.net.Uri?) {
        val d=revision?.design ?: return
        if (uri==null) return
        task {
            withContext(Dispatchers.IO) {
                requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { files.export(kind,d,it) }
            }
            message="$kind exported without construction lines"
        }
    }
    val svg=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/svg+xml")) { write("SVG",it) }
    val pdf=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { write("PDF",it) }
    val png=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { write("PNG",it) }

    Dialog(onDismissRequest=::requestClose,properties=DialogProperties(usePlatformDefaultWidth=false,
        dismissOnClickOutside=false)) {
        val r=revision
        val d=r?.design
        val painted=d?.layers?.any { it.visible && it.cells.isNotEmpty() }==true
        val construction=d!=null && !d.nodesEdited && d.layers.all { it.cells.isEmpty() }
        Surface(Modifier.fillMaxSize(),color=Color(0xff191e2a),contentColor=Color.White) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(8.dp),
                        horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                        // Always in reach: only what follows them scrolls.
                        Action("‹ Back · رجوع") { requestClose() }
                        Action("Undo",enabled=undo.isNotEmpty()) {
                            if (r!=null && undo.isNotEmpty()) { redo.add(r);revision=undo.removeAt(undo.lastIndex);message="" }
                        }
                        Action("Redo",enabled=redo.isNotEmpty()) {
                            if (r!=null && redo.isNotEmpty()) { undo.add(r);revision=redo.removeAt(redo.lastIndex);message="" }
                        }
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("Shape Builder  ·  منشئ الأشكال",Modifier.padding(horizontal=6.dp),fontWeight=FontWeight.Bold)
                        Action("Grids") { catalog=true }
                        Action("Save draft",enabled=files.canSave && d!=null) { save() }
                        Action("Export",enabled=painted) { exports=true }
                        Action("Place layer",true,painted && files.canSave && !limitRaster) { save(place=true) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        if (d!=null && r!=null) {
                            AndroidView(
                                factory={ context -> BuilderBoard(context,w,h).also { board=it } },
                                update={ view ->
                                    view.display(d,tool,showGrid)
                                    view.commit={ change(it) }
                                    view.construct={ line ->
                                        if (construction) rebuild(r.source,d.extra+listOf(line),r.gap,r.frame,true)
                                        else message="Start a new grid to change construction lines."
                                    }
                                },modifier=Modifier.weight(1f).fillMaxHeight().clipToBounds()
                            )
                            Column(Modifier.width(204.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(10.dp),
                                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                Text("${d.mesh.faces.size} regions  ·  ${d.layer.cells.size} filled",
                                    style=MaterialTheme.typography.labelMedium,color=Color(0xff9acee2))
                                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                    Action("Merge", tool==BuilderTool.MERGE) { tool=BuilderTool.MERGE }
                                    Action("Subtract",tool==BuilderTool.ERASE) { tool=BuilderTool.ERASE }
                                }
                                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                    Action("Nodes",tool==BuilderTool.NODE) { tool=BuilderTool.NODE;showGrid=true }
                                    Action("Fit") { board?.fit() }
                                }
                                Action(if(showGrid) "Hide guides" else "Show guides",modifier=Modifier.fillMaxWidth()) { showGrid=!showGrid }
                                Text("Layer color",style=MaterialTheme.typography.labelMedium)
                                colors.chunked(4).forEach { row ->
                                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                        row.forEach { rgb ->
                                            Box(Modifier.size(36.dp).background(Color(rgb),CircleShape)
                                                .border(if (d.layer.color==rgb) 3.dp else 1.dp,
                                                    if(d.layer.color==rgb) Color(0xffffb46e) else Color.Gray,CircleShape)
                                                .clickable { change(d.change(d.layer.copy(color=rgb))) })
                                        }
                                    }
                                }
                                Action("+ Shape layer",enabled=d.layers.size<32,modifier=Modifier.fillMaxWidth()) {
                                    change(d.copy(layers=d.layers+ShapeLayer(ink),active=d.layers.size))
                                    tool=BuilderTool.MERGE
                                }
                                for (i in d.layers.indices.reversed()) {
                                    val layer=d.layers[i]
                                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                        Action("Shape ${i+1}",d.active==i,modifier=Modifier.weight(1f)) { change(d.copy(active=i)) }
                                        Action(if (layer.visible) "Hide" else "Show") {
                                            change(d.copy(layers=d.layers.toMutableList().also { it[i]=layer.copy(visible=!layer.visible) }))
                                        }
                                    }
                                }
                                Action("Symmetry  ·  "+when (val n=d.layer.symmetry) {
                                    1 -> "Off"
                                    -1 -> "Mirror"
                                    else -> "$n×"
                                },modifier=Modifier.fillMaxWidth()) {
                                    val modes=listOf(1,-1,4,6,8)
                                    change(d.change(d.layer.copy(symmetry=modes[(modes.indexOf(d.layer.symmetry)+1)%modes.size])))
                                }
                                if (d.active>0) {
                                    Text("Combine into layer ${d.active} · base cells",style=MaterialTheme.typography.labelSmall)
                                    Combine.entries.forEach { op ->
                                        Action(when(op) {
                                            Combine.ADD -> "Union"
                                            Combine.SUBTRACT -> "Subtract from below"
                                            Combine.INTERSECT -> "Intersect"
                                            Combine.XOR -> "Exclude"
                                        },modifier=Modifier.fillMaxWidth()) { change(d.combineBelow(op)) }
                                    }
                                }
                                Action("Clear shape",enabled=d.layer.cells.isNotEmpty()) { change(d.change(d.layer.copy(cells=emptySet()))) }
                                if (d.layers.size>1) Action("Delete shape") {
                                    change(d.copy(layers=d.layers.filterIndexed { i,_ -> i!=d.active },active=maxOf(0,d.active-1)))
                                }
                            }
                        } else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                            Text("Choose Grids or start a new construction below.")
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp),
                        horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                        Action("Canvas grids",enabled=guides.isNotEmpty()) { newGrid { rebuild(initial) } }
                        Action("New blank") { newGrid { rebuild(emptyStack) } }
                        Action("Kufic  ·  كوفي") { newGrid { rebuild(emptyStack,kufic(w,h),gap=0f) } }
                        if (d!=null && r!=null) {
                            for (mode in listOf(BuilderTool.LINE,BuilderTool.CIRCLE,BuilderTool.RECT)) {
                                Action(mode.label,tool==mode,construction && d.extra.size<256) { tool=mode;showGrid=true }
                            }
                            Action("Gap ${r.gap}px",enabled=construction) {
                                val gaps=listOf(0f,.75f,2f,4f)
                                rebuild(r.source,d.extra,gaps[(gaps.indexOf(r.gap)+1)%gaps.size],r.frame,true)
                            }
                            Action("Page edges",r.frame,construction) { rebuild(r.source,d.extra,r.gap,!r.frame,true) }
                        }
                    }
                    Text(message.ifBlank {
                        when {
                            limitRaster -> "Above 32 MP use SVG or PDF. Pinch to zoom."
                            tool==BuilderTool.NODE -> "Drag a shared node to reshape adjoining cells. Undo to revert."
                            tool.ordinal>=BuilderTool.LINE.ordinal -> "Drag a guide. Choose Merge when the grid is ready."
                            !construction -> "Drag to fill. Hold Modify to subtract. Add a shape layer for another color."
                            else -> "Pinch to zoom. Draw guides before filling. Tap a region or drag across several."
                        }
                    },Modifier.padding(start=12.dp,end=12.dp,bottom=8.dp),style=MaterialTheme.typography.labelMedium,
                        color=if (message.isBlank()) Color(0xffb4c7d8) else Color(0xffffbd89))
                }
                if (busy) Box(Modifier.fillMaxSize().background(Color(0x9910141a)).clickable { },
                    contentAlignment=Alignment.Center) { CircularProgressIndicator() }
            }
        }
        if (catalog) GridCatalog(saved,0,{ catalog=false }) { preset,_ ->
            catalog=false
            newGrid { rebuild(serializeStackToRustJson(preset.layers,w.toFloat(),h.toFloat())) }
        }
        if (showDraft) AlertDialog(onDismissRequest={showDraft=false;close()},
            title={Text("Shape Builder · منشئ الأشكال")},
            text={Text("There is an editable draft for this artwork. A new design replaces it only when you save or place a layer.")},
            confirmButton={TextButton(onClick={showDraft=false;loadDraft()}) { Text("Open draft") }},
            dismissButton={TextButton(onClick={
                showDraft=false
                if (guides.isEmpty()) catalog=true else rebuild(initial)
            }) { Text("Start new") }})
        if (replace!=null) AlertDialog(onDismissRequest={replace=null},title={Text("Start a new construction?")},
            text={Text("The current design stays in Undo until you close this editor. Saving a new draft replaces the previous one.")},
            confirmButton={TextButton(onClick={val next=replace;replace=null;next?.invoke()}) { Text("Start new") }},
            dismissButton={TextButton(onClick={replace=null}) { Text("Cancel") }})
        if (confirmExit) AlertDialog(onDismissRequest={confirmExit=false},title={Text("Keep your edits?")},
            text={Text("Saving keeps an editable draft here. Place layer adds a transparent copy to the painting.")},
            confirmButton={TextButton(enabled=files.canSave,onClick={confirmExit=false;save(exit=true)}) { Text("Save and close") }},
            dismissButton={TextButton(onClick={confirmExit=false;close()}) { Text("Discard edits") }})
        if (exports) AlertDialog(onDismissRequest={exports=false},title={Text("Export visible shapes")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Action("SVG · editable paths") { exports=false;svg.launch("ProKhat-shapes.svg") }
                Action("PDF · vector page") { exports=false;pdf.launch("ProKhat-shapes.pdf") }
                Action("PNG · transparent",enabled=!limitRaster) { exports=false;png.launch("ProKhat-shapes.png") }
            }},confirmButton={TextButton(onClick={exports=false}) { Text("Close") }})
    }
}

private const val emptyStack = "{\"layers\":[]}"

private fun kufic(w: Int,h: Int): List<List<Float>> {
    val side=minOf(w,h)*.88f
    val left=(w-side)/2
    val top=(h-side)/2
    return buildList {
        for (i in 0..32) {
            val pos=i*side/32
            add(listOf(0f,left+pos,top,left+pos,top+side))
            add(listOf(0f,left,top+pos,left+side,top+pos))
        }
    }
}
