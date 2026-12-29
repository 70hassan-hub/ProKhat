// SPDX-License-Identifier: MIT OR Apache-2.0
package com.prokhat.ui

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.util.AtomicFile
import io.github.artcraftandroid.procraft.core.ThumbnailImage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.Locale

internal fun BuilderMesh.pathOf(rings: List<IntArray>, moving: Int = -1, at: Vertex? = null) = Path().apply {
    fillType = Path.FillType.EVEN_ODD
    for (ring in rings) {
        for ((n,id) in ring.withIndex()) {
            val p = if (id == moving && at != null) at else points[id]
            if (n == 0) moveTo(p.x,p.y) else lineTo(p.x,p.y)
        }
        close()
    }
}

internal fun copies(symmetry: Int, draw: (Boolean,Float) -> Unit) {
    if (symmetry == -1) {
        draw(false,0f)
        draw(true,0f)
    } else for (n in 0 until symmetry) draw(false,360f*n/symmetry)
}

internal fun paintLayer(c: Canvas, w: Int, h: Int, layer: ShapeLayer, path: Path, ink: Paint) {
    ink.color = layer.color
    copies(layer.symmetry) { mirror, degrees ->
        c.save()
        if (mirror) c.scale(-1f,1f,w/2f,h/2f) else c.rotate(degrees,w/2f,h/2f)
        c.drawPath(path,ink)
        c.restore()
    }
}

internal class BuilderFiles(val w: Int, val h: Int, folder: File?) {
    private val file = folder?.let { AtomicFile(File(it, "prokhat-shapes-${w}x$h.json")) }
    /** Work not saved by hand, apart from the draft so that one stays as it was left. */
    private val auto = folder?.let { AtomicFile(File(it, "prokhat-shapes-${w}x$h-auto.json")) }
    /** The design last saved, placed or let go of: one told late to autosave it leaves nothing behind. */
    private var settled: Design? = null
    val canSave get() = file != null
    private fun AtomicFile?.there() = this != null && (baseFile.isFile || File(baseFile.path+".bak").exists())
    fun exists() = file.there() || auto.there()
    fun unsaved() = auto.there()

    @Synchronized fun save(d: Design, source: String, gap: Float, frame: Boolean) {
        write(requireNotNull(file),d,source,gap,frame)
        settle(d)
    }

    @Synchronized fun autosave(d: Design, source: String, gap: Float, frame: Boolean) {
        if (d !== settled && auto != null) write(auto,d,source,gap,frame)
    }

    /** [d] needs no keeping any more: it was saved or let go of. */
    @Synchronized fun settle(d: Design) {
        settled = d
        auto?.delete()
    }

    private fun write(target: AtomicFile, d: Design, source: String, gap: Float, frame: Boolean) {
        val data = JSONObject().put("format",1).put("source",source).put("gap",gap.toDouble()).put("frame",frame)
            .put("active",d.active).put("nodes",d.nodesEdited).put("extra",JSONArray(d.extra))
            .put("mesh",d.mesh.encode()).put("layers",JSONArray().apply {
                d.layers.forEach { l -> put(JSONObject().put("cells",JSONArray(l.cells)).put("ink",l.color)
                    .put("visible",l.visible).put("symmetry",l.symmetry)) }
            }).toString().toByteArray()
        require(data.size <= 24*1024*1024)
        val stream = target.startWrite()
        try {
            stream.write(data)
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
    }

    data class Draft(val design: Design, val source: String, val gap: Float, val frame: Boolean, val unsaved: Boolean)
    /** The work not saved by hand if there is any, else the draft (or if that work can't be read). */
    fun load(): Draft {
        if (auto.there()) runCatching { read(requireNotNull(auto),true) }.onSuccess { return it }
        return read(requireNotNull(file),false)
    }
    private fun read(store: AtomicFile, unsaved: Boolean): Draft {
        require(store.baseFile.length() <= 24*1024*1024)
        val data = JSONObject(store.readFully().toString(Charsets.UTF_8))
        require(data.getInt("format") == 1)
        val mesh = BuilderMesh.read(data.getJSONObject("mesh"))
        val list = data.getJSONArray("layers")
        require(list.length() in 1..32)
        val layers = List(list.length()) { i ->
            val item = list.getJSONObject(i)
            val cells = item.getJSONArray("cells")
            val ids = List(cells.length()) { cells.getInt(it).also { n -> require(n in mesh.faces.indices) } }
            val sym = item.getInt("symmetry")
            require(sym in listOf(-1,1,4,6,8))
            ShapeLayer(item.getInt("ink"),ids.toSet(),item.getBoolean("visible"),sym)
        }
        val extras = data.getJSONArray("extra")
        val extra = List(extras.length()) { n -> List(5) { extras.getJSONArray(n).getDouble(it).toFloat() } }
        val active = data.getInt("active").also { require(it in layers.indices) }
        return Draft(Design(mesh,layers,active,extra,data.getBoolean("nodes")),
            data.getString("source"),data.getDouble("gap").toFloat(),data.getBoolean("frame"),unsaved)
    }

    private fun render(canvas: Canvas,d: Design) {
        val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        for (layer in d.layers) if (layer.visible && layer.cells.isNotEmpty()) {
            paintLayer(canvas,w,h,layer,d.mesh.pathOf(d.mesh.contours(layer.cells)),ink)
        }
    }

    private fun bitmap(d: Design): Bitmap {
        require(w.toLong()*h <= 33_554_432L) { "Use SVG or PDF above 32 megapixels" }
        return Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also { render(Canvas(it),d) }
    }

    // Straight RGBA. A transparent pixel must never leave a dark fringe.
    fun picture(d: Design): ThumbnailImage {
        val b = bitmap(d)
        try {
            val bytes = ByteArray(w*h*4)
            val row = IntArray(w)
            var pos = 0
            for (y in 0 until h) {
                b.getPixels(row,0,w,0,y,w,1)
                for (c in row) {
                    bytes[pos++] = (c ushr 16).toByte()
                    bytes[pos++] = (c ushr 8).toByte()
                    bytes[pos++] = c.toByte()
                    bytes[pos++] = (c ushr 24).toByte()
                }
            }
            return ThumbnailImage(w.toUInt(),h.toUInt(),bytes)
        } finally { b.recycle() }
    }

    fun export(kind: String, d: Design, output: OutputStream) {
        when(kind) {
            "PNG" -> {
                val b = bitmap(d)
                try { check(b.compress(Bitmap.CompressFormat.PNG,100,output)) } finally { b.recycle() }
            }
            "PDF" -> {
                val pdf = PdfDocument()
                try {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(w,h,1).create())
                try { render(page.canvas,d) } finally { pdf.finishPage(page) }
                pdf.writeTo(output)
                } finally { pdf.close() }
            }
            "SVG" -> {
                val writer = output.bufferedWriter()
                writer.append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $w $h" width="$w" height="$h" fill-rule="evenodd">""")
                d.layers.forEachIndexed { i,l ->
                    if (l.visible && l.cells.isNotEmpty()) {
                        val color = String.format(Locale.ROOT,"#%06x",l.color and 0xffffff)
                        writer.append("""<g id="shape-${i+1}" fill="$color">""")
                        val paths = d.mesh.contours(l.cells)
                        copies(l.symmetry) { mirror,angle ->
                            val tf = if (mirror) "translate($w 0) scale(-1 1)" else "rotate($angle ${w/2f} ${h/2f})"
                            writer.append("<path transform=\"$tf\" d=\"")
                            for (ids in paths) {
                                for ((n,id) in ids.withIndex()) {
                                    val p = d.mesh.points[id]
                                    writer.append(if (n==0) "M" else "L").append(p.x.toString()).append(' ').append(p.y.toString())
                                }
                                writer.append("Z")
                            }
                            writer.append("\"/>")
                        }
                        writer.append("</g>")
                    }
                }
                writer.append("</svg>")
                writer.flush()
            }
            else -> error("Format")
        }
    }
}
