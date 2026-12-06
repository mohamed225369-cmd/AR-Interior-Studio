package com.interior.studio.core

enum class EditMode { PAINT, ERASE_PAINT, PLACE, SELECT, MOVE }
enum class Finish(val shaderId: Int) { COLOR(0), WOOD(1), TILE(2) }
data class SurfaceFinish(val rgb: FloatArray, val finish: Finish = Finish.COLOR, val opacity:Float=.88f) {
    init { require(rgb.size == 3 && rgb.all { it in 0f..1f } && opacity in .15f..1f) }
}
object TransformLimits {
    const val MAX_OBJECTS=20
    const val MAX_PAINTS=30
    fun scale(current: Float, factor: Float): Float =
        (current*factor).coerceIn(.25f,3f)
    fun rotation(current: Float, change: Float): Float =
        ((current+change)%360f+360f)%360f
}
