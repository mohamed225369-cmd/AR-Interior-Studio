package com.interior.studio.update

import org.junit.Assert.*
import org.junit.Test

class UpdatePolicyTest {
    private val hash="a".repeat(64)
    @Test fun comparesVersionsAndSigners() {
        assertEquals(UpdatePolicy.Decision.AVAILABLE,UpdatePolicy.decide(3,4,hash,hash))
        assertEquals(UpdatePolicy.Decision.CURRENT,UpdatePolicy.decide(3,3,hash,hash))
        assertEquals(UpdatePolicy.Decision.OLDER,UpdatePolicy.decide(3,2,hash,hash))
        assertEquals(UpdatePolicy.Decision.DIFFERENT_SIGNER,UpdatePolicy.decide(3,4,hash,"b".repeat(64)))
    }
    @Test fun checksManifestBounds() {
        assertTrue(UpdatePolicy.validMetadata("v0.4.0","0.4.0",4,100,hash,hash))
        assertFalse(UpdatePolicy.validMetadata("v0.4.0","0.3.0",4,100,hash,hash))
        assertFalse(UpdatePolicy.validMetadata("v0.4.0","0.4.0",4,UpdatePolicy.MAX_APK_BYTES+1,hash,hash))
        assertFalse(UpdatePolicy.validMetadata("v0.4.0","0.4.0",4,100,"not-a-hash",hash))
    }
    @Test fun downloadProgressAndRetryIntervals() {
        assertEquals(0,UpdatePolicy.downloadPercent(0,100))
        assertEquals(35,UpdatePolicy.downloadPercent(350,1000))
        assertEquals(100,UpdatePolicy.downloadPercent(1000,1000))
        assertEquals(100,UpdatePolicy.downloadPercent(1001,1000))
        assertEquals("6.13 MB",UpdatePolicy.formatBytes(6129147))
        assertEquals(60000L,UpdatePolicy.checkInterval(true))
        assertEquals(21600000L,UpdatePolicy.checkInterval(false))
    }
    @Test fun restrictsDownloadOrigins() {
        assertTrue(UpdatePolicy.allowedUrl(UpdatePolicy.LATEST_API,true))
        assertTrue(UpdatePolicy.allowedUrl(UpdatePolicy.assetUrl("v0.4.0",UpdatePolicy.APK_NAME),false))
        assertTrue(UpdatePolicy.allowedUrl("https://release-assets.githubusercontent.com/example?token=test",false))
        assertFalse(UpdatePolicy.allowedUrl("http://github.com/file",false))
        assertFalse(UpdatePolicy.allowedUrl("https://github.com.evil.example/file",false))
        assertFalse(UpdatePolicy.allowedUrl("https://evil.example@github.com/file",false))
        assertFalse(UpdatePolicy.allowedUrl("https://github.com:8443/file",false))
        assertFalse(UpdatePolicy.allowedUrl("https://api.github.com/repos/another/repo/releases/latest",true))
    }
}
