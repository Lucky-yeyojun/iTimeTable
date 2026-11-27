package com.wakeup.lab.integration

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.wakeup.lab.LabApplication
import com.wakeup.lab.R
import com.wakeup.lab.domain.Rules
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** Native collection widgets keep all courses scrollable instead of clipping a screenshot. */
class CourseWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))

    private data class Row(
        val title: String,
        val info: String,
        val color: Int,
        val heading: Boolean = false,
    )

    private inner class Factory(private val widgetId: Int) : RemoteViewsFactory {
        private var rows = emptyList<Row>()
        private var tableId = 0L
        private var dark = false
        private var look = com.wakeup.lab.domain.Style()

        override fun onCreate() {
            onDataSetChanged()
        }

        override fun onDataSetChanged() {
            rows =
                runBlocking(Dispatchers.IO) {
                    val repo = (application as LabApplication).repository
                    val snapshot = repo.snapshot()
                    dark = snapshot.settings["widget.$widgetId.dark"] == "true"
                    look = WidgetStyles.get(snapshot.settings, "day")
                    val table =
                        snapshot.tables.find {
                            it.id == snapshot.settings["widget.$widgetId.table"]?.toLongOrNull()
                        } ?: snapshot.table
                    tableId = table.id
                    val courses = repo.dao.courses(table.id)
                    val times = repo.times(snapshot.timeTables.find { it.id == table.timeTableId })
                    val provider =
                        AppWidgetManager.getInstance(this@CourseWidgetService)
                            .getAppWidgetInfo(widgetId)
                            ?.provider
                    val next = provider?.className == NextWidget::class.java.name
                    val list = mutableListOf<Row>()
                    for (offset in 0 until if (next) 2 else 1) {
                        val date = LocalDate.now().plusDays(offset.toLong())
                        val week = Rules.week(table.startDate, date)
                        val sessions =
                            courses
                                .flatMap { c -> c.sessions.map { c to it.meeting } }
                                .filter {
                                    it.second.day == date.dayOfWeek.value &&
                                        Rules.active(it.second, week)
                                }
                                .sortedBy { it.second.startNode }
                        if (next)
                            list +=
                                Row(
                                    (if (offset == 0) "今天" else "明天") + "  $date",
                                    "",
                                    Color.TRANSPARENT,
                                    true,
                                )
                        sessions.forEach { (course, meeting) ->
                            val start =
                                if (meeting.ownTime) meeting.startTime
                                else times.getOrNull(meeting.startNode - 1)?.first.orEmpty()
                            val end =
                                if (meeting.ownTime) meeting.endTime
                                else
                                    times
                                        .getOrNull(meeting.startNode + meeting.step - 2)
                                        ?.second
                                        .orEmpty()
                            val info =
                                listOf(
                                        if (look.showTime) "$start - $end" else "",
                                        if (look.showLocation) meeting.room else "",
                                        if (look.showTeacher) meeting.teacher else "",
                                    )
                                    .filter { it.isNotBlank() }
                                    .joinToString("  ")
                            list +=
                                Row(
                                    course.course.name,
                                    info,
                                    runCatching { Color.parseColor(course.course.color) }
                                        .getOrDefault(0xffa197d4.toInt()),
                                )
                        }
                        if (next && sessions.isEmpty()) list += Row("没有课程哦", "", Color.TRANSPARENT)
                    }
                    list
                }
        }

        override fun getViewAt(position: Int): RemoteViews {
            val row = rows.getOrNull(position) ?: Row("", "", Color.TRANSPARENT)
            return RemoteViews(packageName, R.layout.widget_row).apply {
                setTextViewText(R.id.widget_row_title, row.title)
                setTextViewText(R.id.widget_row_info, row.info)
                setTextViewTextSize(
                    R.id.widget_row_title,
                    android.util.TypedValue.COMPLEX_UNIT_SP,
                    look.itemTextSize.toFloat(),
                )
                setTextViewTextSize(
                    R.id.widget_row_info,
                    android.util.TypedValue.COMPLEX_UNIT_SP,
                    look.itemTextSize - 1f,
                )
                setViewVisibility(
                    R.id.widget_row_info,
                    if (row.info.isBlank()) android.view.View.GONE else android.view.View.VISIBLE,
                )
                setInt(R.id.widget_row_bar, "setBackgroundColor", row.color)
                setTextColor(
                    R.id.widget_row_title,
                    if (dark) android.graphics.Color.WHITE
                    else if (row.heading) look.textColor else look.courseTextColor,
                )
                setTextColor(
                    R.id.widget_row_info,
                    if (dark) 0xffd0d3e0.toInt() else look.courseTextColor,
                )
                setOnClickFillInIntent(
                    R.id.widget_row_root,
                    Intent().putExtra("widgetTable", tableId),
                )
            }
        }

        override fun getCount() = rows.size

        override fun getItemId(position: Int) = position.toLong()

        override fun getViewTypeCount() = 1

        override fun hasStableIds() = false

        override fun getLoadingView(): RemoteViews? = null

        override fun onDestroy() {
            rows = emptyList()
        }
    }
}
