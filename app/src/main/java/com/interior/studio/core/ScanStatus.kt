package com.interior.studio.core

enum class ScanStage { OPENING_CAMERA, TRACKING, SCANNING, READY, ERROR }
enum class ScanTarget { NONE, WALL, UPWARD }
enum class DepthStatus { WARMING_UP, ACTIVE, NOT_SUPPORTED, NOT_CHECKED }

data class ScanStatus(
    val stage: ScanStage,
    val detail: String,
    val mode: EditMode = EditMode.PAINT,
    val walls: Int = 0,
    val upward: Int = 0,
    val objects: Int = 0,
    val depth: DepthStatus = DepthStatus.NOT_CHECKED,
    val target: ScanTarget = ScanTarget.NONE,
    val targetPainted: Boolean = false,
    val actionReady: Boolean = false,
    val notice: String = "",
    val stabilizing:Boolean=false,
    val canUndo:Boolean=false,
    val hasSelection:Boolean=false,
    val targetDistanceCm:Int=0,
    val aiStatus:String="AI loading…"
) {
    val canApply: Boolean get() = stage == ScanStage.READY && actionReady && target != ScanTarget.NONE
    val scanning: Boolean get() = stage == ScanStage.OPENING_CAMERA ||
        stage == ScanStage.TRACKING || stage == ScanStage.SCANNING
    val actionLabel: String get() = when(mode) {
        EditMode.PAINT -> "Apply finish"
        EditMode.ERASE_PAINT -> "Erase finish"
        EditMode.PLACE -> "Place object"
        EditMode.MOVE -> "Move here"
        EditMode.SELECT -> "Select an object"
    }
}

object ScanRules {
    fun canApply(mode: EditMode, target: ScanTarget, targetPainted: Boolean,
                 hasSelection: Boolean, objectCount: Int, paintCount: Int): Boolean {
        if(target == ScanTarget.NONE) return false
        return when(mode) {
            EditMode.PAINT -> targetPainted || paintCount < TransformLimits.MAX_PAINTS
            EditMode.ERASE_PAINT -> targetPainted
            EditMode.PLACE -> target == ScanTarget.UPWARD && objectCount < TransformLimits.MAX_OBJECTS
            EditMode.MOVE -> target == ScanTarget.UPWARD && hasSelection
            EditMode.SELECT -> false
        }
    }
    fun guidance(mode: EditMode, target: ScanTarget, ready: Boolean,
                 hasSelection: Boolean, targetPainted: Boolean, objectCount: Int, paintCount: Int): String {
        if(mode == EditMode.SELECT) return "Tap a placed object or use Next; then move, rotate or resize."
        if(mode == EditMode.MOVE && !hasSelection) return "Select an object before moving it."
        if(mode == EditMode.PLACE && objectCount >= TransformLimits.MAX_OBJECTS) return "Object limit reached; delete an object first."
        if(mode == EditMode.PAINT && !targetPainted && paintCount >= TransformLimits.MAX_PAINTS) return "Finish limit reached; erase a finish first."
        if(target == ScanTarget.NONE) return "Aim at a wall or upward surface; move slowly, toward textured areas."
        if((mode == EditMode.MOVE || mode == EditMode.PLACE) && target != ScanTarget.UPWARD)
            return "Aim at a detected floor or upward-facing surface, not a wall."
        if(mode == EditMode.ERASE_PAINT && !targetPainted) return "Aim at a surface with an applied finish."
        if(ready) return when(mode) {
            EditMode.PAINT -> "Choose a color or material, then Apply finish or tap the surface."
            EditMode.ERASE_PAINT -> "Erase finish or tap the painted surface."
            EditMode.PLACE -> "Place object or tap the detected surface."
            EditMode.MOVE -> "Move here or tap the detected surface."
            EditMode.SELECT -> "Select an object."
        }
        return "Keep scanning."
    }
}
