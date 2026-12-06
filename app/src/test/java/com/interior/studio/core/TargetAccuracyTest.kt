package com.interior.studio.core

import org.junit.Assert.*
import org.junit.Test

class TargetAccuracyTest {
    @Test fun validatesPolygonAndRange() {
        assertEquals(1f,TargetAccuracy.polygonArea(floatArrayOf(0f,0f,1f,0f,1f,1f,0f,1f)),.0001f)
        assertEquals(0f,TargetAccuracy.polygonArea(floatArrayOf(0f,0f,1f,1f)),.0001f)
        assertTrue(TargetAccuracy.eligible(.4f,2f,true))
        assertFalse(TargetAccuracy.eligible(.01f,2f,true))
        assertFalse(TargetAccuracy.eligible(.4f,2f,false))
        assertFalse(TargetAccuracy.eligible(.4f,.1f,true))
    }
    @Test fun comparesCameraDepthAndRejectsOcclusion() {
        assertTrue(TargetAccuracy.depthMatches(2f,2.07f))
        assertTrue(TargetAccuracy.depthMatches(2f,0f))
        assertFalse(TargetAccuracy.depthMatches(2f,1.2f))
        assertFalse(TargetAccuracy.depthMatches(2f,2.8f))
        assertEquals(2.1f,TargetAccuracy.medianDepth(floatArrayOf(0f,1.9f,2f,2.1f,4f,0f)),.001f)
        assertEquals(0f,TargetAccuracy.medianDepth(floatArrayOf(0f,2f,0f)),.0001f)
    }
    @Test fun targetLockResetsOnLossOrTargetChange() {
        val hold=TargetHold<String>()
        assertFalse(hold.observe("wall1",0))
        assertFalse(hold.observe("wall1",279))
        assertTrue(hold.observe("wall1",280))
        assertFalse(hold.observe("wall2",281))
        assertFalse(hold.observe(null,600))
        assertFalse(hold.observe("wall2",700))
        assertTrue(hold.observe("wall2",980))
        hold.reset()
        assertFalse(hold.observe("wall2",1000))
    }
}
