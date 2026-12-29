package com.prokhat.ui

import org.junit.Assert.*
import org.junit.Test

class ShapeBuilderPenLeanTest {
    private val mesh = BuilderMesh(listOf(Vertex(0f,0f),Vertex(1f,0f),Vertex(2f,0f),
        Vertex(0f,1f),Vertex(1f,1f),Vertex(2f,1f)),
        listOf(intArrayOf(1,4)),
        listOf(listOf(intArrayOf(0,1,4,3)),listOf(intArrayOf(1,2,5,4))))

    @Test fun fastSweepAndRealUnion() {
        val picked = mutableSetOf<Int>()
        mesh.sweep(Vertex(.1f,.5f),Vertex(1.99f,.5f)) { picked.add(it) }
        assertEquals(setOf(0,1), picked)
        assertEquals(6, mesh.contours(picked).single().size)
        assertEquals(-1,mesh.hit(Vertex(2.5f,.5f)))
    }

    @Test fun holesAndLayerBooleans() {
        val donut = BuilderMesh(mesh.points + listOf(Vertex(.2f,.2f),Vertex(.2f,.8f),
            Vertex(.8f,.8f),Vertex(.8f,.2f)),emptyList(),
            listOf(listOf(intArrayOf(0,1,4,3),intArrayOf(6,7,8,9))))
        assertEquals(-1,donut.hit(Vertex(.4f,.5f)))
        assertEquals(0,donut.hit(Vertex(.9f,.5f)))
        val d = Design(mesh,listOf(ShapeLayer(0,setOf(0,1)), ShapeLayer(1,setOf(1))),1)
        assertEquals(setOf(0),d.combineBelow(Combine.SUBTRACT).layer.cells)
        assertEquals(setOf(1),d.combineBelow(Combine.INTERSECT).layer.cells)
        assertEquals(setOf(0),d.combineBelow(Combine.XOR).layer.cells)
        assertEquals(setOf(0,1),d.combineBelow(Combine.ADD).layer.cells)
        assertEquals(2,d.layers.size)
    }

    // The second cell cut in two by a mark that reaches past it.
    @Test fun aMarkIsTheTopLayerAndCutCellsKeepTheirColour() {
        val cut = BuilderMesh(listOf(Vertex(0f,0f),Vertex(1f,0f),Vertex(1.5f,0f),Vertex(2f,0f),Vertex(3f,0f),
            Vertex(0f,1f),Vertex(1f,1f),Vertex(1.5f,1f),Vertex(2f,1f),Vertex(3f,1f)),emptyList(),
            (0..3).map { listOf(intArrayOf(it,it+1,it+6,it+5)) })
        val at = listOf(Vertex(.5f,.5f),Vertex(1.25f,.5f),Vertex(1.75f,.5f),Vertex(2.5f,.5f))
        val old = Design(mesh,listOf(ShapeLayer(1,setOf(0),symmetry=4),ShapeLayer(2,setOf(1),false)),0)
        val d = old.withMark(cut,at,listOf(false,false,true,true),7)
        assertSame(cut,d.mesh)
        assertEquals(listOf(ShapeLayer(1,setOf(0),symmetry=4),ShapeLayer(2,setOf(1,2),false),ShapeLayer(7,setOf(2,3))),d.layers)
        assertEquals(2,d.active)
        // or clearing the shape would let the guides be made again, without the mark
        assertTrue(d.nodesEdited)

        val alone = Design(BuilderMesh(emptyList(),emptyList(),emptyList()),emptyList())
            .withMark(cut,at,listOf(false,true,false,true),7)
        assertEquals(listOf(ShapeLayer(7,setOf(1,3))),alone.layers)
        assertEquals(0,alone.active)
    }

    private fun BuilderMesh.under(radius: Float, vararg path: Vertex) = mutableSetOf<Int>().also { picked ->
        val covered = uncovered()
        for (i in 1 until path.size) cover(path[i-1],path[i],radius,covered) { picked.add(it) }
    }

    // Two columns of 10 with a sliver between them.
    @Test fun theTipTakesWhatItMostlyCovers() {
        val cells = BuilderMesh(listOf(Vertex(0f,0f),Vertex(10f,0f),Vertex(10f,10f),Vertex(0f,10f),
            Vertex(11f,4f),Vertex(11f,6f),Vertex(21f,0f),Vertex(21f,10f)),emptyList(),
            listOf(listOf(intArrayOf(0,1,2,3)),listOf(intArrayOf(1,4,5,2)),listOf(intArrayOf(1,6,7,2,5,4))))
        // the sliver is never crossed, and the far column barely touched
        assertEquals(setOf(0,1),cells.under(4f,Vertex(8f,0f),Vertex(8f,10f)))
        // covered a piece at a time
        assertEquals(setOf(0,1),cells.under(4f,*Array(11) { Vertex(8f,it.toFloat()) }))
        assertEquals(emptySet<Int>(),cells.under(1f,Vertex(5f,4f),Vertex(5f,6f)))
    }

    @Test fun theTipLeavesALongThinRegionItOnlyTouches() {
        val round = (0..40).map { it*Math.PI/40 }
        fun arc(r: Float) = round.map { Vertex(r*kotlin.math.cos(it).toFloat(),r*kotlin.math.sin(it).toFloat()) }
        val ring = BuilderMesh(arc(200f)+arc(204f).reversed(),emptyList(),listOf(listOf(IntArray(82) { it })))
        // where its middle would be, well inside it; then across it
        assertEquals(emptySet<Int>(),ring.under(7f,Vertex(-20f,128f),Vertex(20f,129f)))
        assertEquals(emptySet<Int>(),ring.under(7f,Vertex(0f,190f),Vertex(0f,215f)))
        assertEquals(setOf(0),ring.under(7f,*arc(202f).toTypedArray()))
    }
}
