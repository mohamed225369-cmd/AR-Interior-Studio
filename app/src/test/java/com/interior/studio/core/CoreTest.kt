package com.interior.studio.core

import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    @Test fun catalogContainsValidGeometry() {
        for(kind in Furniture.entries) {
            val mesh=Catalog.mesh(kind)
            assertTrue(mesh.count>0 && mesh.count%3==0)
            assertTrue(mesh.height>0 && mesh.width>0 && mesh.depth>0)
            assertTrue(mesh.vertices.all { it.isFinite() })
        }
    }
    @Test fun scaleAndAngleAreBounded() {
        assertEquals(3f,TransformLimits.scale(2f,10f),.0001f)
        assertEquals(.25f,TransformLimits.scale(.5f,.1f),.0001f)
        assertEquals(345f,TransformLimits.rotation(0f,-15f),.0001f)
        assertEquals(5f,TransformLimits.rotation(350f,15f),.0001f)
    }
    @Test fun objQuadTriangulatesAndNormalizes() {
        val mesh=ObjParser.parse("v 0 0 0\nv 2 0 0\nv 2 2 0\nv 0 2 0\nf 1 2 3 4")
        assertEquals(6,mesh.count)
        assertEquals(.8f,mesh.height,.001f)
        assertEquals(.8f,mesh.width,.001f)
        assertEquals(0f,mesh.vertices.filterIndexed { index,_-> index%9==1 }.minOrNull()!!,.001f)
    }
    @Test fun objNegativeIndicesWork() {
        val mesh=ObjParser.parse("v 0 0 0\nv 1 0 0\nv 0 1 0\nf -3 -2 -1")
        assertEquals(3,mesh.count)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsBadIndex() {
        ObjParser.parse("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 9")
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsNonfinite() {
        ObjParser.parse("v NaN 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3")
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsNoFaces() {
        ObjParser.parse("v 0 0 0")
    }
}
