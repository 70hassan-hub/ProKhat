// SPDX-License-Identifier: MIT OR Apache-2.0
package com.prokhat.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import io.github.artcraftandroid.procraft.canvas.palmContact
import io.github.artcraftandroid.procraft.canvas.pointerKindOf
import io.github.artcraftandroid.procraft.core.PointerKind
import kotlin.math.*

internal enum class BuilderTool(val label: String) {
    MERGE("Merge"), ERASE("Subtract"), NODE("Nodes"), LINE("Line"), CIRCLE("Circle"), RECT("Box")
}

/** The filling tip's radius on the screen, in dp: zoomed in, it is finer on the page. */
private const val TIP = 7f
/** How far the tip goes, in dp, before it is drawing and no longer a tap. */
private const val SLOP = 4f

internal class BuilderBoard(context: Context, private val w: Int, private val h: Int) : View(context) {
    var commit: (Design) -> Unit = {}
    var construct: (List<Float>) -> Unit = {}
    /** Only the pen fills, and one finger moves the page. */
    var stylusOnly = false
    /** How long after the pen lifts a finger is taken for the hand that held it, in ms. */
    var palmGuardMs = 0L
    private val density = resources.displayMetrics.density
    private var state: Design? = null
    private var tool = BuilderTool.MERGE
    private var grid = true
    private var guides = Path()
    private var layers = emptyList<List<IntArray>>()
    private var fills = emptyList<Path>()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var zoom = 1f
    private var dx = 0f
    private var dy = 0f
    private val scale get() = (min(width/w.toFloat(),height/h.toFloat())*.93f*zoom).coerceAtLeast(.0001f)
    private val tx get() = width/2f + dx - w*scale/2
    private val ty get() = height/2f + dy - h*scale/2
    fun fit() { zoom = 1f; dx = 0f; dy = 0f; invalidate() }
    private fun point(x:Float,y:Float) = Vertex((x-tx)/scale,(y-ty)/scale)
    private var hover = -1
    private var activeId = -1
    private var modifierId = -1
    private var node = -1
    private var erase = false
    private var dragged = false
    private var covered = LongArray(0)
    private var start: Vertex? = null
    private var last: Vertex? = null
    private val sweep = linkedSetOf<Int>()
    private var previousSpan = 0f
    private var previousX = Float.NaN
    private var previousY = Float.NaN
    /** Pointers that are the hand resting on the board: they do nothing until they lift. */
    private val palms = mutableSetOf<Int>()
    private var guardUntil = 0L

    fun display(d: Design, mode: BuilderTool, showGrid: Boolean) {
        if (d !== state || mode != tool) reset()
        if (d.mesh !== state?.mesh) {
            guides = Path().apply {
                for (edge in d.mesh.edges) {
                    val a = d.mesh.points[edge[0]]
                    val b = d.mesh.points[edge[1]]
                    moveTo(a.x,a.y)
                    lineTo(b.x,b.y)
                }
            }
        }
        if (d !== state) {
            layers = d.layers.map { d.mesh.contours(it.cells) }
            fills = layers.map { d.mesh.pathOf(it) }
        }
        state = d
        tool = mode
        grid = showGrid
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val d = state ?: return
        // Compose doesn't clip a view to its place: unclipped, this colour covers the bars around it.
        c.clipRect(0,0,width,height)
        c.drawColor(0xff12151d.toInt())
        c.save()
        c.translate(tx,ty)
        c.scale(scale,scale)
        c.clipRect(0f,0f,w.toFloat(),h.toFloat())
        c.drawColor(0xfffffdf8.toInt())
        d.layers.forEachIndexed { i,l ->
            if (l.visible) {
                val path = if (node < 0) fills[i] else d.mesh.pathOf(layers[i],node,last)
                paintLayer(c,w,h,l,path,ink)
            }
        }
        if (grid) {
            pen.color = 0x994c849f.toInt()
            pen.strokeWidth = .85f*density/scale
            c.drawPath(guides,pen)
        }
        ink.color = if (erase || tool == BuilderTool.ERASE) 0xa0f44d52.toInt() else 0x9516bda5.toInt()
        if (hover>=0) c.drawPath(d.mesh.pathOf(d.mesh.faces[hover]),ink)
        if (sweep.isNotEmpty()) {
            val pending = d.mesh.pathOf(d.mesh.contours(sweep))
            paintLayer(c,w,h,d.layer.copy(color=ink.color),pending,ink)
        }
        pen.color = 0xffce5c31.toInt()
        pen.strokeWidth = 1.5f*density/scale
        val a = start
        val b = last
        if (a != null && b != null) when(tool) {
            BuilderTool.LINE -> c.drawLine(a.x,a.y,b.x,b.y,pen)
            BuilderTool.RECT -> c.drawRect(min(a.x,b.x),min(a.y,b.y),max(a.x,b.x),max(a.y,b.y),pen)
            BuilderTool.CIRCLE -> c.drawCircle(a.x,a.y,hypot(a.x-b.x,a.y-b.y),pen)
            else -> Unit
        }
        if (tool == BuilderTool.NODE) {
            ink.color = pen.color
            // Keep curve vertices easy to distinguish as the artist zooms in.
            val spacing = 7f*density/scale
            var prev: Vertex? = null
            for (id in d.mesh.points.indices) {
                val p = if (id == node && b != null) b else d.mesh.points[id]
                val old = prev
                if (id != node && old != null && hypot(p.x-old.x,p.y-old.y)<spacing) continue
                c.drawCircle(p.x,p.y,(if (id==node) 5f else 2f)*density/scale,ink)
                prev=p
            }
        }
        c.restore()
        if (tool == BuilderTool.MERGE) {
            ink.color = if (modifierId>=0) 0xffbb4032.toInt() else 0xdf273447.toInt()
            c.drawRoundRect(modifyBox(),14f*density,14f*density,ink)
            ink.color = Color.WHITE
            ink.textSize = 12f*density
            ink.textAlign = Paint.Align.CENTER
            c.drawText("Modify −",52f*density,height-30f*density,ink)
        }
    }

    private fun modifyBox() = RectF(8f*density,height-60f*density,96f*density,height-8f*density)
    private fun reset() {
        sweep.clear()
        node = -1
        start = null
        last = null
        hover = -1
        erase = false
        dragged = false
        activeId = -1
        letGo()
        invalidate()
    }
    /** The next touch moves the page from where it is then, not from where the last one was. */
    private fun letGo() {
        previousSpan = 0f
        previousX = Float.NaN
    }
    override fun onHoverEvent(e: MotionEvent): Boolean {
        if (activeId == -1) {
            hover = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) -1
                else state?.mesh?.hit(point(e.x,e.y)) ?: -1
            invalidate()
        }
        return true
    }
    private fun pen(e: MotionEvent, i: Int) =
        pointerKindOf(e,i).let { it == PointerKind.STYLUS || it == PointerKind.STYLUS_ERASER }
    private fun finger(e: MotionEvent, i: Int) = pointerKindOf(e,i) == PointerKind.FINGER
    private fun palm(e: MotionEvent, i: Int) =
        palmContact(e.getToolType(i),pointerKindOf(e,i),e.getTouchMajor(i),resources.displayMetrics.xdpi)
    private fun live(e: MotionEvent) = (0 until e.pointerCount).filter { e.getPointerId(it) !in palms }

    private fun begin(e: MotionEvent, i: Int) {
        val d = state ?: return
        reset()
        activeId = e.getPointerId(i)
        val p = point(e.getX(i),e.getY(i))
        start = p
        last = p
        erase = modifierId != -1 || tool == BuilderTool.ERASE ||
            e.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER ||
            (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        when(tool) {
            BuilderTool.NODE -> {
                var nearest = 18f*density / scale
                d.mesh.points.forEachIndexed { n,v ->
                    val dist = hypot(v.x-p.x,v.y-p.y)
                    if (dist < nearest) { nearest=dist; node=n }
                }
                if (node>=0) last=d.mesh.points[node]
            }
            BuilderTool.MERGE, BuilderTool.ERASE -> {
                val id = d.mesh.hit(p)
                if (id>=0) sweep.add(id)
                covered = d.mesh.uncovered()
            }
            else -> Unit
        }
    }

    private fun move(p: Vertex) {
        val d = state ?: return
        val old = last ?: return
        if (old == p) return
        if (tool == BuilderTool.MERGE || tool == BuilderTool.ERASE) {
            d.mesh.sweep(old,p) { sweep.add(it) }
            // not for the shake of a tap, which is meant for one region
            val first = start ?: old
            val drawn = dragged
            if (!drawn) dragged = hypot(p.x-first.x,p.y-first.y)*scale > SLOP*density
            if (dragged) d.mesh.cover(if (drawn) old else first,p,TIP*density/scale,covered) { sweep.add(it) }
        }
        last = Vertex(p.x.coerceIn(0f,w.toFloat()),p.y.coerceIn(0f,h.toFloat()))
    }
    private fun finish() {
        val d = state ?: return
        val first = start ?: return
        val end = last ?: return
        if (node>=0 && d.mesh.points[node]!=end && hypot(first.x-end.x,first.y-end.y)*scale > density) {
            commit(d.copy(mesh=d.mesh.moved(node,end),nodesEdited=true))
        } else if (sweep.isNotEmpty()) {
            val cells = if (erase) d.layer.cells-sweep else d.layer.cells+sweep
            commit(d.change(d.layer.copy(cells=cells,visible=true)))
        } else if (tool.ordinal >= BuilderTool.LINE.ordinal && hypot(first.x-end.x,first.y-end.y)*scale > 3*density) {
            construct(listOf((tool.ordinal-BuilderTool.LINE.ordinal).toFloat(),first.x,first.y,end.x,end.y))
        }
        reset()
    }

    /** Moves the page with pointer [i], or with [i] and [j] moves and zooms it. */
    private fun carry(e: MotionEvent, i: Int, j: Int = i) {
        if (activeId != -1) reset()
        val x = (e.getX(i)+e.getX(j))/2
        val y = (e.getY(i)+e.getY(j))/2
        val span = hypot(e.getX(i)-e.getX(j),e.getY(i)-e.getY(j))
        if (!previousX.isNaN()) {
            val anchor = point(previousX,previousY)
            if (previousSpan>1f && span>1f) zoom = (zoom*span/previousSpan).coerceIn(.5f,40f)
            dx = (x-width/2f-(anchor.x-w/2f)*scale).coerceIn(-w*scale/2,w*scale/2)
            dy = (y-height/2f-(anchor.y-h/2f)*scale).coerceIn(-h*scale/2,h*scale/2)
        }
        previousSpan=span
        previousX=x
        previousY=y
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        val id = e.getPointerId(i)
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.actionMasked==MotionEvent.ACTION_DOWN) {
                    modifierId=-1
                    palms.clear()
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                letGo()
                val a = e.findPointerIndex(activeId)
                val modify = tool == BuilderTool.MERGE && modifyBox().contains(e.getX(i),e.getY(i))
                // with the pen down or just lifted, a finger is the hand that holds it
                if (palm(e,i) || finger(e,i) && !modify && (e.eventTime<guardUntil || a>=0 && pen(e,a))) palms+=id
                else if (modify) {
                    modifierId=id
                    if (activeId>=0) erase=true
                } else if (pen(e,i)) {
                    for (n in 0 until e.pointerCount) if (n!=i && e.getPointerId(n)!=modifierId) palms+=e.getPointerId(n)
                    begin(e,i)
                } else {
                    val on = live(e)
                    if (on.size==1 || modifierId!=-1 && activeId<0) {
                        if (stylusOnly && finger(e,i)) { if (on.size==1) carry(e,i) } else begin(e,i)
                    } else if (on.size==2 && modifierId<0) carry(e,on[0],on[1])
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (n in 0 until e.pointerCount) {
                    val grown = e.getPointerId(n)
                    if (grown !in palms && grown!=modifierId && palm(e,n)) {
                        palms+=grown
                        if (grown==activeId) reset() else letGo()
                    }
                }
                val a=e.findPointerIndex(activeId)
                val on=live(e)
                if (on.size==2 && modifierId<0 && on.none { pen(e,it) }) carry(e,on[0],on[1])
                else if (a<0 && stylusOnly && on.size==1 && modifierId<0 && finger(e,on[0])) carry(e,on[0])
                else if (a>=0) {
                    for (j in 0 until e.historySize) move(point(e.getHistoricalX(a,j),e.getHistoricalY(a,j)))
                    move(point(e.getX(a),e.getY(a)))
                }
            }
            MotionEvent.ACTION_POINTER_UP,MotionEvent.ACTION_UP -> {
                letGo()
                palms-=id
                if (pen(e,i)) guardUntil=e.eventTime+palmGuardMs
                if (id==modifierId) modifierId=-1
                if (id==activeId) {
                    if ((e.flags and 0x20) != 0) reset() // FLAG_CANCELED on pointer up
                    else { move(point(e.getX(i),e.getY(i))); finish() }
                }
            }
            MotionEvent.ACTION_CANCEL -> {modifierId=-1;palms.clear();reset()}
        }
        invalidate()
        return true
    }
}
