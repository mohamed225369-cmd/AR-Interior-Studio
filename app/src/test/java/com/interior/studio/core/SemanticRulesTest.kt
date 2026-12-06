package com.interior.studio.core

import org.junit.Assert.*
import org.junit.Test

class SemanticRulesTest {
    @Test fun onlyWallAndFloorCanBePainted() {
        assertEquals(1,SemanticRules.requiredClass(ScanTarget.WALL))
        assertEquals(4,SemanticRules.requiredClass(ScanTarget.UPWARD))
        assertEquals("window",SemanticRules.label(9))
        assertEquals("door",SemanticRules.label(15))
        val wall=ByteArray(9){1}
        assertTrue(SemanticRules.majority(wall,3,3,.5f,.5f,1))
        assertFalse(SemanticRules.majority(wall,3,3,.5f,.5f,4))
        wall[4]=9
        assertFalse(SemanticRules.majority(wall,3,3,.5f,.5f,1))
    }
    @Test fun staleAndMovedMasksAreRejected() {
        assertTrue(SemanticRules.usable(400,0.002f,.999f))
        assertFalse(SemanticRules.usable(1201,0f,1f))
        assertFalse(SemanticRules.usable(400,.03f,1f))
        assertFalse(SemanticRules.usable(400,0f,.97f))
        assertFalse(SemanticRules.usable(-1,0f,1f))
    }
    @Test fun rejectUncertainMaskEdgesAndOutOfFrame() {
        val mixed=byteArrayOf(9,9,1,9,1,1,15,15,1)
        assertFalse(SemanticRules.majority(mixed,3,3,.5f,.5f,1))
        assertFalse(SemanticRules.majority(ByteArray(9){1},3,3,1.1f,.5f,1))
    }
}
