package com.itimetable.lab

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Reads only the active wallpaper configuration; no database or course data is exported. */
class WallpaperProbeTest {
    @Test fun activeWallpaper() = runBlocking {
        val i = InstrumentationRegistry.getInstrumentation()
        val repo = (i.targetContext.applicationContext as LabApplication).repository
        val prefs = repo.settings()
        val tables = repo.dao.tables()
        val table = tables.find { it.id == prefs["currentTable"]?.toLongOrNull() } ?: tables.first()
        i.sendStatus(0, Bundle().apply {
            putString("stream", "ACTIVE_WALLPAPER=" + repo.style(table).background + "\n")
        })
    }
}
