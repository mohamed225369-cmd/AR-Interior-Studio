package com.interior.studio.core

import kotlin.math.sqrt

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun minus(other: Vec3) = Vec3(x-other.x,y-other.y,z-other.z)
    fun cross(b: Vec3) = Vec3(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x)
    fun unit(): Vec3 {
        val len = sqrt(x*x+y*y+z*z)
        return if (len > 0.000001f) Vec3(x/len,y/len,z/len) else Vec3(0f,1f,0f)
    }
}

/** Interleaved position, normal, RGB; coordinates in meters, Y up. */
data class Mesh(val vertices: FloatArray, val height: Float, val width: Float, val depth: Float) {
    init { require(vertices.isNotEmpty() && vertices.size % 27 == 0) }
    val count: Int get() = vertices.size / 9
}

class MeshBuilder {
    private val data = ArrayList<Float>()
    private var low = Vec3(Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY)
    private var high = Vec3(Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY)
    fun triangle(a: Vec3,b: Vec3,c: Vec3,color: FloatArray) {
        val n = (b-a).cross(c-a).unit()
        for (p in listOf(a,b,c)) {
            low = Vec3(minOf(low.x,p.x),minOf(low.y,p.y),minOf(low.z,p.z))
            high = Vec3(maxOf(high.x,p.x),maxOf(high.y,p.y),maxOf(high.z,p.z))
            data.addAll(listOf(p.x,p.y,p.z,n.x,n.y,n.z,color[0],color[1],color[2]))
        }
    }
    private fun quad(a: Vec3,b: Vec3,c: Vec3,d: Vec3,color: FloatArray) {
        triangle(a,b,c,color); triangle(a,c,d,color)
    }
    fun box(x: Float,y: Float,z: Float,w: Float,h: Float,d: Float,color: FloatArray) {
        val x0=x-w/2; val x1=x+w/2; val y0=y; val y1=y+h; val z0=z-d/2; val z1=z+d/2
        val a=Vec3(x0,y0,z0); val b=Vec3(x1,y0,z0); val c=Vec3(x1,y1,z0); val e=Vec3(x0,y1,z0)
        val f=Vec3(x0,y0,z1); val g=Vec3(x1,y0,z1); val i=Vec3(x1,y1,z1); val j=Vec3(x0,y1,z1)
        quad(b,a,e,c,color); quad(f,g,i,j,color); quad(a,f,j,e,color)
        quad(g,b,c,i,color); quad(e,j,i,c,color); quad(a,b,g,f,color)
    }
    fun build() = Mesh(data.toFloatArray(),high.y-low.y,high.x-low.x,high.z-low.z)
}

enum class Furniture { SOFA, TABLE, CHAIR, CABINET }
object Catalog {
    private val fabric=floatArrayOf(.26f,.47f,.43f)
    private val wood=floatArrayOf(.52f,.32f,.19f)
    private val cream=floatArrayOf(.85f,.79f,.67f)
    private val dark=floatArrayOf(.17f,.19f,.19f)
    fun mesh(kind: Furniture): Mesh {
        val b=MeshBuilder()
        when(kind) {
            Furniture.SOFA -> {
                b.box(0f,.13f,0f,1.8f,.29f,.78f,fabric)
                b.box(0f,.42f,-.31f,1.8f,.46f,.18f,fabric)
                for(x in listOf(-.79f,.79f)) b.box(x,.42f,0f,.21f,.23f,.75f,fabric)
                for(x in listOf(-.37f,.37f)) b.box(x,.42f,.035f,.72f,.11f,.55f,cream)
                for(x in listOf(-.75f,.75f)) for(z in listOf(-.27f,.27f)) b.box(x,0f,z,.085f,.13f,.085f,wood)
            }
            Furniture.TABLE -> {
                b.box(0f,.42f,0f,1.05f,.075f,.60f,wood)
                for(x in listOf(-.43f,.43f)) for(z in listOf(-.23f,.23f)) b.box(x,0f,z,.055f,.42f,.055f,dark)
            }
            Furniture.CHAIR -> {
                b.box(0f,.42f,0f,.47f,.08f,.48f,cream)
                b.box(0f,.50f,-.20f,.45f,.40f,.07f,wood)
                for(x in listOf(-.18f,.18f)) for(z in listOf(-.18f,.18f)) b.box(x,0f,z,.045f,.42f,.045f,wood)
            }
            Furniture.CABINET -> {
                b.box(0f,.05f,0f,.9f,.86f,.40f,wood)
                for(x in listOf(-.23f,.23f)) {
                    b.box(x,.08f,.21f,.43f,.79f,.035f,cream)
                    b.box(x,.47f,.24f,.10f,.025f,.035f,dark)
                }
                b.box(0f,0f,0f,.82f,.05f,.35f,dark)
            }
        }
        return b.build()
    }
}
