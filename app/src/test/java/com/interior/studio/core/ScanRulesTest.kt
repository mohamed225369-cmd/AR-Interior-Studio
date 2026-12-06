package com.interior.studio.core

import org.junit.Assert.*
import org.junit.Test

class ScanRulesTest {
    @Test fun paintRequiresTargetAndRespectsLimit() {
        assertFalse(ScanRules.canApply(EditMode.PAINT,ScanTarget.NONE,false,false,0,0))
        assertTrue(ScanRules.canApply(EditMode.PAINT,ScanTarget.WALL,false,false,0,0))
        assertTrue(ScanRules.canApply(EditMode.PAINT,ScanTarget.UPWARD,true,false,0,30))
        assertFalse(ScanRules.canApply(EditMode.PAINT,ScanTarget.WALL,false,false,0,30))
    }
    @Test fun eraseRequiresPaintAndPlacementRequiresUpwardSurface() {
        assertFalse(ScanRules.canApply(EditMode.ERASE_PAINT,ScanTarget.WALL,false,false,0,0))
        assertTrue(ScanRules.canApply(EditMode.ERASE_PAINT,ScanTarget.WALL,true,false,0,1))
        assertFalse(ScanRules.canApply(EditMode.PLACE,ScanTarget.WALL,false,false,0,0))
        assertTrue(ScanRules.canApply(EditMode.PLACE,ScanTarget.UPWARD,false,false,0,0))
        assertFalse(ScanRules.canApply(EditMode.PLACE,ScanTarget.UPWARD,false,false,20,0))
    }
    @Test fun moveRequiresSelectionAndReadyStageGatesAction() {
        assertFalse(ScanRules.canApply(EditMode.MOVE,ScanTarget.UPWARD,false,false,1,0))
        assertTrue(ScanRules.canApply(EditMode.MOVE,ScanTarget.UPWARD,false,true,1,0))
        assertFalse(ScanStatus(ScanStage.TRACKING,"tracking",target=ScanTarget.WALL,actionReady=true).canApply)
        assertTrue(ScanStatus(ScanStage.READY,"ready",target=ScanTarget.WALL,actionReady=true).canApply)
    }
}
