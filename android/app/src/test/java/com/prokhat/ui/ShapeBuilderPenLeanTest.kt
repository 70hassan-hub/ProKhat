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
}
