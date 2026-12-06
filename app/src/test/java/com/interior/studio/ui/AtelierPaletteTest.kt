package com.interior.studio.ui

import org.junit.Assert.*
import org.junit.Test

class AtelierPaletteTest {
    @Test fun independentlyAccessibleThemes() {
        for(p in listOf(AtelierPalette.Light,AtelierPalette.Dark)) {
            assertTrue(AtelierPalette.contrast(p.text,p.surface)>=4.5)
            assertTrue(AtelierPalette.contrast(p.muted,p.surface)>=4.5)
            assertTrue(AtelierPalette.contrast(p.text,p.raised)>=4.5)
            assertTrue(AtelierPalette.contrast(p.muted,p.raised)>=4.5)
            assertTrue(AtelierPalette.contrast(p.onAccent,p.accent)>=4.5)
            assertTrue(AtelierPalette.contrast(p.warning,p.surface)>=4.5)
            assertTrue(AtelierPalette.contrast(p.accent,p.surface)>=4.5)
        }
    }
    @Test fun themePreferencesAndSystemFallback() {
        assertEquals(Appearance.SYSTEM,Appearance.fromSaved("bad"))
        assertEquals(Appearance.DARK,Appearance.fromSaved("DARK"))
        assertTrue(Appearance.SYSTEM.dark(true))
        assertFalse(Appearance.SYSTEM.dark(false))
        assertTrue(Appearance.DARK.dark(false))
        assertFalse(Appearance.LIGHT.dark(true))
    }
}
