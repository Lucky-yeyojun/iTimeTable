package com.itimetable.lab

import android.app.Application
import com.itimetable.lab.data.Repository

class LabApplication : Application() {
    val repository by lazy { Repository(this) }

    override fun onCreate() {
        super.onCreate()
        com.itimetable.lab.integration.WidgetClock.register(this)
        com.google.android.material.color.DynamicColors.applyToActivitiesIfAvailable(
            this,
            com.google.android.material.color.DynamicColorsOptions.Builder()
                .setPrecondition { _, _ ->
                    getSharedPreferences("appearance", 0).getBoolean("dynamicColors", false)
                }
                .build(),
        )
    }
}
