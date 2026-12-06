package com.interior.studio.core

/** Bounded geometry-only OBJ reader. No network, MTL, external files or textures. */
object ObjParser {
    const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_VERTICES = 50000
    private const val MAX_TRIANGLES = 40000

    fun parse(text: String): Mesh {
        require(text.length <= MAX_BYTES) { "OBJ exceeds 2 MB" }
        val points = ArrayList<Vec3>()
        val triangles = ArrayList<IntArray>()
        val whitespace = Regex("\\s+")
        for (raw in text.lineSequence()) {
            require(raw.length <= 65536) { "OBJ line too long" }
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val parts = line.split(whitespace)
            when(parts[0]) {
                "v" -> {
                    require(parts.size >= 4 && points.size < MAX_VERTICES) { "Invalid vertex or too many vertices" }
                    val values=parts.subList(1,4).map { it.toFloat() }
                    require(values.all { it.isFinite() && kotlin.math.abs(it) <= 1e6f }) { "Invalid coordinate" }
                    points.add(Vec3(values[0],values[1],values[2]))
                }
                "f" -> {
                    require(parts.size in 4..257) { "Invalid polygon" }
                    val indices=parts.drop(1).map {
                        val i=it.substringBefore('/').toInt()
                        val index=if(i<0) points.size+i else i-1
                        require(i!=0 && index in points.indices) { "Invalid face index" }
                        index
                    }
                    for(i in 1 until indices.lastIndex) {
                        require(triangles.size < MAX_TRIANGLES) { "Too many triangles" }
                        triangles.add(intArrayOf(indices[0],indices[i],indices[i+1]))
                    }
                }
            }
        }
        require(triangles.isNotEmpty()) { "No OBJ faces" }
        val used=triangles.asSequence().flatMap { it.asSequence() }.map { points[it] }.toList()
        val minX=used.minOf { it.x }; val maxX=used.maxOf { it.x }
        val minY=used.minOf { it.y }; val maxY=used.maxOf { it.y }
        val minZ=used.minOf { it.z }; val maxZ=used.maxOf { it.z }
        val extent=maxOf(maxX-minX,maxY-minY,maxZ-minZ)
        require(extent > .000001f) { "Degenerate OBJ geometry" }
        val scale=.8f/extent
        fun normalize(p:Vec3)=Vec3((p.x-(minX+maxX)/2)*scale,(p.y-minY)*scale,(p.z-(minZ+maxZ)/2)*scale)
        val builder=MeshBuilder()
        val color=floatArrayOf(.73f,.74f,.76f)
        for(t in triangles) builder.triangle(normalize(points[t[0]]),normalize(points[t[1]]),normalize(points[t[2]]),color)
        return builder.build()
    }
}
