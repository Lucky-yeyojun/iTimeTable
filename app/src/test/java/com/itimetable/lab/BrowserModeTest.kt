package com.itimetable.lab

import com.itimetable.lab.domain.BrowserMode
import org.junit.Assert.*
import org.junit.Test

class BrowserModeTest {
    @Test fun desktopAgentUsesTheInstalledEngineVersionWithoutMobileMarkers() {
        val agent = BrowserMode.desktopAgent("Mozilla/5.0 (Linux; Android 15; phone; wv) AppleWebKit/537.36 Version/4.0 Chrome/130.0.6723.2 Mobile Safari/537.36")
        assertTrue(agent.contains("Chrome/130.0.6723.2"))
        assertTrue(agent.contains("X11; Linux x86_64"))
        listOf("Android", "Mobile", "; wv", "Version/4.0").forEach { assertFalse(agent.contains(it)) }
    }
    @Test fun fallbackDoesNotInventAChromeVersion() {
        val agent = BrowserMode.desktopAgent("custom agent")
        assertTrue(agent.startsWith("Mozilla/5.0"))
        assertFalse(agent.contains("Chrome/"))
    }
}
