package com.itimetable.lab.integration

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.*
import android.net.Uri
import android.os.Build
import com.itimetable.lab.LabApplication
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

object WidgetPinning {
    data class Added(val token: String, val id: Int)

    val added = MutableStateFlow<Added?>(null)

    fun request(
        context: Context,
        choice: WidgetChoice,
        table: Long?,
        dark: Boolean,
        token: String,
    ): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val manager = AppWidgetManager.getInstance(context)
        if (!manager.isRequestPinAppWidgetSupported) return false
        val intent =
            Intent(context, WidgetPinnedReceiver::class.java)
                .setData(Uri.parse("itimetable://pin/$token"))
                .putExtra("provider", choice.provider.name)
                .putExtra("table", table ?: -1)
                .putExtra("dark", dark)
                .putExtra("token", token)
        val callback =
            PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
            )
        return try {
            manager.requestPinAppWidget(ComponentName(context, choice.provider), null, callback)
        } catch (_: RuntimeException) {
            false
        }
    }
}

/** Pin requests do not invoke the normal configuration activity; apply the prior selection here. */
class WidgetPinnedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id =
            intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID,
            )
        val choice =
            WidgetCatalog.choices.firstOrNull {
                it.provider.name == intent.getStringExtra("provider")
            } ?: return
        val info = AppWidgetManager.getInstance(context).getAppWidgetInfo(id) ?: return
        if (info.provider != ComponentName(context, choice.provider)) return
        val token = intent.getStringExtra("token") ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (context.applicationContext as LabApplication).repository
                repo.initialize()
                val table = intent.getLongExtra("table", -1)
                if (!choice.agenda && repo.dao.table(table) != null)
                    repo.setting("widget.$id.table", table.toString())
                repo.setting("widget.$id.dark", intent.getBooleanExtra("dark", false).toString())
                SystemRefresh.update(context)
                WidgetPinning.added.value = WidgetPinning.Added(token, id)
            } finally {
                pending.finish()
            }
        }
    }
}
