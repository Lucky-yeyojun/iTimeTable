package com.itimetable.lab

import com.itimetable.lab.domain.SettingsSearch
import org.junit.Assert.*
import org.junit.Test

class SettingsSearchTest {
    @Test
    fun blankDoesNotReturnTheEntireIndex() {
        assertTrue(SettingsSearch.find("  ").isEmpty())
    }

    @Test
    fun localizedTitleOutranksKeyword() {
        assertEquals("theme", SettingsSearch.find("显示主题").first().id)
    }

    @Test
    fun lunchFindsTheTimePlanRatherThanDroppingAnUnknownLabel() {
        assertEquals("breaks", SettingsSearch.find("午休").single().id)
    }

    @Test
    fun mixedCaseAndMultipleTermsMustAllMatch() {
        assertEquals("ai", SettingsSearch.find(" DEEPSEEK   KEY ").single().id)
    }

    @Test
    fun completedWidgetControlHasItsOwnReachableRoute() {
        assertEquals("agendaSettings", SettingsSearch.find("显示已完成日程").first().route)
    }

    @Test
    fun translatedTitleIsAlsoSearchable() {
        assertEquals(
            "theme",
            SettingsSearch.find("color scheme") { if (it == "显示主题") "Color scheme" else it }
                .first()
                .id,
        )
    }

    @Test
    fun nonsenseHasNoFalsePositive() {
        assertTrue(SettingsSearch.find("no-such-setting-12345").isEmpty())
    }

    @Test
    fun destinationsAreUniqueAndEveryResultHasARoute() {
        assertEquals(
            SettingsSearch.destinations.size,
            SettingsSearch.destinations.map { it.id }.distinct().size,
        )
        assertTrue(SettingsSearch.destinations.all { it.route.isNotBlank() })
    }
}
