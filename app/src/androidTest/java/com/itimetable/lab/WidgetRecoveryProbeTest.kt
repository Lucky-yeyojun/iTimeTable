package com.itimetable.lab

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.itimetable.lab.domain.AgendaCompletionRules
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** Read only: inspect owned fixtures and the four settings used by desktop widget checks. */
@RunWith(AndroidJUnit4::class)
class WidgetRecoveryProbeTest {
    @Test
    fun restoreExplicitlyConfirmedPreferences() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        org.junit.Assume.assumeTrue(args.getString("confirmWidgetPreferences") == "true")
        val theme =
            when (args.getString("confirmedTheme")) {
                "light" -> "浅色"
                "dark" -> "深色"
                "system" -> "跟随系统"
                else -> error("Explicit theme required")
            }
        val mode = args.getString("confirmedMode")!!.also { check(it in setOf("KEEP", "AUTO")) }
        val retention =
            args.getString("confirmedRetention")!!.also { check(it in setOf("0", "1", "7", "30")) }
        val show =
            args.getString("confirmedCompleted")!!.also { check(it in setOf("true", "false")) }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = (context.applicationContext as LabApplication).repository
        val selected =
            mapOf(
                "theme" to theme,
                AgendaCompletionRules.MODE_KEY to mode,
                AgendaCompletionRules.RETENTION_KEY to retention,
                "agendaWidgetShowCompleted" to show,
            )
        selected.forEach { (key, value) -> repo.setting(key, value) }
        val checkpoint = File(context.cacheDir, "agenda-day-recovery.json")
        if (checkpoint.exists()) checkpoint.writeText(repo.gson.toJson(selected))
        com.itimetable.lab.integration.SystemRefresh.update(context)
        File(context.getExternalFilesDir(null), "widget-confirmed-preferences.json")
            .writeText(repo.gson.toJson(selected))
    }

    @Test
    fun inspectOwnedFixtureRecoveryState() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = (context.applicationContext as LabApplication).repository
        repo.initialize()
        val allowed =
            setOf(
                "theme",
                "agendaWidgetShowCompleted",
                AgendaCompletionRules.MODE_KEY,
                AgendaCompletionRules.RETENTION_KEY,
            )
        val report =
            mapOf(
                "settings" to repo.settings().filterKeys { it in allowed },
                "ownedEvents" to
                    repo.dao
                        .agendaEvents()
                        .filter { it.details.note == "agenda-day-owned" }
                        .map { it.id },
                "recoveryCheckpointExists" to
                    File(context.cacheDir, "agenda-day-recovery.json").exists(),
            )
        File(context.getExternalFilesDir(null), "widget-recovery-state.json")
            .writeText(repo.gson.toJson(report))
    }
}
