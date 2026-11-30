package com.itimetable.lab.integration

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.itimetable.lab.LabApplication
import com.itimetable.lab.R
import com.itimetable.lab.domain.AgendaDayLayout
import com.itimetable.lab.domain.Rules
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** Native collection widgets keep all courses scrollable instead of clipping a screenshot. */
class CourseWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(
            intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1),
            intent.getIntExtra("weekWidth", 0),
            intent.getIntExtra("weekHeight", 0),
            runCatching { LocalDate.parse(intent.getStringExtra("widgetDate")) }
                .getOrDefault(LocalDate.now()),
        )

    private data class Row(
        val title: String,
        val info: String,
        val color: Int,
        val heading: Boolean = false,
        val eventId: Long = 0,
        val done: Boolean = false,
        val occurrenceDate: String = "",
        val occurrenceStart: Long = 0,
        val sort: Int = Int.MAX_VALUE,
        val start: String = "",
    )

    private inner class Factory(
        private val widgetId: Int,
        private val exactWidth: Int,
        private val exactHeight: Int,
        private val baseDate: LocalDate,
    ) : RemoteViewsFactory {
        private var rows = emptyList<Row>()
        private var weekly: WeekWidgetRenderer? = null
        private var agendaWeekly: AgendaWeekRenderer? = null
        private var agendaRows = false
        private var compactDay = false
        private var tableId = 0L
        private var dark = false
        private var look = com.itimetable.lab.domain.Style()

        // RemoteViewsService calls this while binding on the main thread. Database
        // initialization belongs in onDataSetChanged, invoked on the factory Binder thread.
        override fun onCreate() = Unit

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
                    val batches = repo.dao.importBatches(table.id)
                    val provider =
                        AppWidgetManager.getInstance(this@CourseWidgetService)
                            .getAppWidgetInfo(widgetId)
                            ?.provider
                    val agenda =
                        provider?.className.orEmpty() in
                            listOf(
                                AgendaDayWidget::class.java.name,
                                AgendaWeekWidget::class.java.name,
                            )
                    agendaRows = agenda
                    compactDay =
                        agenda &&
                            WeekWidgetAppearance.width(
                                this@CourseWidgetService,
                                AppWidgetManager.getInstance(this@CourseWidgetService)
                                    .getAppWidgetOptions(widgetId),
                            ) < 260
                    if (provider?.className == AgendaDayWidget::class.java.name) {
                        weekly = null
                        agendaWeekly = null
                        val plan = AgendaDayLayout.plan(snapshot, baseDate)
                        val dayRows = mutableListOf<Row>()
                        fun add(item: com.itimetable.lab.domain.AgendaDayItem) {
                            val d = item.event.details
                            val start = item.occurrence.start
                            val end = item.occurrence.end
                            val tag = snapshot.agendaTags.firstOrNull { it.id == d.tagId }
                            dayRows +=
                                Row(
                                    d.title,
                                    listOf(
                                            if (d.allDay) "全天"
                                            else "${start.toLocalTime()} – ${end.toLocalTime()}",
                                            d.location,
                                        )
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · "),
                                    if (item.completed) 0xffaeb2bb.toInt()
                                    else
                                        runCatching { Color.parseColor(tag?.color ?: "#527CE6") }
                                            .getOrDefault(0xff527ce6.toInt()),
                                    eventId = item.event.id,
                                    done = item.completed,
                                    occurrenceDate = start.toLocalDate().toString(),
                                    occurrenceStart = start.toInstant().toEpochMilli(),
                                    start = if (d.allDay) "全天" else start.toLocalTime().toString(),
                                )
                        }
                        plan.pending.forEach(::add)
                        if (
                            AgendaDayLayout.showCompleted(snapshot.settings) &&
                                plan.completed.isNotEmpty()
                        ) {
                            val collapsed =
                                snapshot.settings["widget.$widgetId.completedCollapsed"] == "true"
                            dayRows +=
                                Row(
                                    "已完成 (${plan.completed.size}) ${if(collapsed) "›" else "⌄"}",
                                    "",
                                    Color.TRANSPARENT,
                                    heading = true,
                                )
                            if (!collapsed) plan.completed.forEach(::add)
                        }
                        return@runBlocking dayRows
                    }
                    agendaWeekly =
                        if (provider?.className?.substringAfterLast('.') == "AgendaWeekWidget") {
                            val options =
                                AppWidgetManager.getInstance(this@CourseWidgetService)
                                    .getAppWidgetOptions(widgetId)
                            val offset =
                                (snapshot.settings["widget.$widgetId.weekOffset"]?.toIntOrNull()
                                        ?: 0)
                                    .coerceIn(-520, 520)
                            AgendaWeekRenderer(
                                snapshot,
                                Rules.monday(baseDate).plusWeeks(offset.toLong()),
                                dark,
                                exactWidth.takeIf { it > 0 }
                                    ?: (WeekWidgetAppearance.width(
                                        this@CourseWidgetService,
                                        options,
                                    ) - 16),
                                exactHeight.takeIf { it > 0 }
                                    ?: WeekWidgetAppearance.bodyHeight(
                                        WeekWidgetAppearance.height(
                                            this@CourseWidgetService,
                                            options,
                                        )
                                    ),
                                baseDate,
                            )
                        } else null
                    if (agendaWeekly != null) {
                        weekly = null
                        return@runBlocking emptyList<Row>()
                    }
                    if (!agenda) look = WidgetStyles.get(snapshot.settings, "courseDay")
                    val isWeek =
                        provider?.className?.substringAfterLast('.') ==
                            WeekWidget::class.java.simpleName
                    weekly =
                        if (isWeek) {
                            look = repo.style(table)
                            dark = WeekWidgetAppearance.dark(this@CourseWidgetService, snapshot)
                            val week =
                                com.itimetable.lab.domain.WeekWidgetLayout.week(
                                    if (batches.any { !it.mondayConfirmed }) 1
                                    else Rules.week(table.startDate, baseDate),
                                    snapshot.settings["widget.$widgetId.weekOffset"]?.toIntOrNull()
                                        ?: 0,
                                    table.maxWeek,
                                )
                            val options =
                                AppWidgetManager.getInstance(this@CourseWidgetService)
                                    .getAppWidgetOptions(widgetId)
                            val width =
                                exactWidth.takeIf { it > 0 }
                                    ?: (WeekWidgetAppearance.width(
                                        this@CourseWidgetService,
                                        options,
                                    ) - 16)
                            val height =
                                exactHeight.takeIf { it > 0 }
                                    ?: WeekWidgetAppearance.bodyHeight(
                                        WeekWidgetAppearance.height(
                                            this@CourseWidgetService,
                                            options,
                                        )
                                    )
                            WeekWidgetRenderer(
                                snapshot.copy(
                                    table = table,
                                    times = times,
                                    courses = courses,
                                    style = look,
                                    importBatches = batches,
                                    importNotes = repo.dao.importNotes(table.id),
                                ),
                                week,
                                dark,
                                width,
                                height,
                                baseDate,
                            )
                        } else null
                    if (isWeek) return@runBlocking emptyList<Row>()
                    if (!agenda && batches.any { !it.mondayConfirmed })
                        return@runBlocking emptyList<Row>()
                    val agendaWeek = provider?.className == AgendaWeekWidget::class.java.name
                    val next =
                        provider?.className?.substringAfterLast('.') ==
                            NextWidget::class.java.simpleName
                    val list = mutableListOf<Row>()
                    for (offset in 0 until if (agendaWeek) 7 else if (next) 2 else 1) {
                        val date =
                            (if (agendaWeek) Rules.monday(baseDate) else baseDate).plusDays(
                                offset.toLong()
                            )
                        val week = Rules.week(table.startDate, date)
                        val sessions =
                            courses
                                .flatMap { c -> c.sessions.map { c to it.meeting } }
                                .filter {
                                    it.second.day == date.dayOfWeek.value &&
                                        Rules.active(it.second, week)
                                }
                                .sortedBy { it.second.startNode }
                        if (next || agendaWeek)
                            list +=
                                Row(
                                    (if (agendaWeek) Rules.dayNames[date.dayOfWeek.value - 1]
                                    else if (offset == 0) "今天" else "明天") + "  $date",
                                    "",
                                    Color.TRANSPARENT,
                                    true,
                                )
                        val dayBegin = list.size
                        if (!agenda)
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
                                            "第 ${meeting.startNode}–${meeting.startNode + meeting.step - 1} 节" +
                                                if (look.showTime && end.isNotBlank()) " · 至 $end"
                                                else "",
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
                                        sort =
                                            runCatching {
                                                    java.time.LocalTime.parse(start).toSecondOfDay()
                                                }
                                                .getOrDefault(Int.MAX_VALUE),
                                        start =
                                            if (look.showTime) start
                                            else
                                                "${meeting.startNode}–${meeting.startNode + meeting.step - 1}节",
                                    )
                            }
                        if (agenda || snapshot.settings["mergeAgendaCourses"] == "true")
                            snapshot.agendaEvents.forEach { event ->
                                com.itimetable.lab.domain.AgendaRules.onDate(
                                        event.details,
                                        date,
                                        java.time.ZoneId.systemDefault(),
                                    )
                                    .forEach { occurrence ->
                                        val tag =
                                            snapshot.agendaTags.firstOrNull {
                                                it.id == event.details.tagId
                                            }
                                        val completion =
                                            snapshot.completion(
                                                event.id,
                                                occurrence.start.toLocalDate(),
                                            )
                                        if (completion?.hidden == true) return@forEach
                                        val done = completion != null
                                        val time =
                                            if (event.details.allDay) "全天"
                                            else
                                                "${occurrence.start.toLocalTime()} – ${occurrence.end.toLocalTime()}"
                                        list +=
                                            Row(
                                                event.details.title,
                                                "$time  ${event.details.location}",
                                                runCatching {
                                                        Color.parseColor(tag?.color ?: "#3760E8")
                                                    }
                                                    .getOrDefault(0xff3760e8.toInt()),
                                                eventId = event.id,
                                                done = done,
                                                occurrenceDate =
                                                    occurrence.start.toLocalDate().toString(),
                                                occurrenceStart =
                                                    occurrence.start.toInstant().toEpochMilli(),
                                                sort =
                                                    if (event.details.allDay) -1
                                                    else
                                                        occurrence.start
                                                            .toLocalTime()
                                                            .toSecondOfDay(),
                                                start =
                                                    if (event.details.allDay) "全天"
                                                    else occurrence.start.toLocalTime().toString(),
                                            )
                                    }
                            }
                        val ordered =
                            list
                                .subList(dayBegin, list.size)
                                .sortedWith(compareBy<Row> { it.done }.thenBy { it.sort })
                        list.subList(dayBegin, list.size).clear()
                        list.addAll(ordered)
                        if (agendaWeek && list.size == dayBegin)
                            list += Row("暂无日程", "", Color.TRANSPARENT)
                        if (next && list.size == dayBegin)
                            list += Row("没有课程哦", "", Color.TRANSPARENT)
                    }
                    list
                }
        }

        override fun getViewAt(position: Int): RemoteViews {
            agendaWeekly?.let { renderer ->
                return RemoteViews(packageName, R.layout.widget_agenda_week_row).apply {
                    setImageViewBitmap(R.id.widget_week_row, renderer.row(position))
                    AgendaWeekWidgets.dayViews.forEachIndexed { day, view ->
                        setContentDescription(view, renderer.description(position, day))
                        setOnClickFillInIntent(
                            view,
                            Intent()
                                .putExtra(
                                    "agendaDate",
                                    renderer.monday.plusDays(day.toLong()).toString(),
                                ),
                        )
                    }
                }
            }
            weekly?.let { renderer ->
                return RemoteViews(packageName, R.layout.widget_week_row).apply {
                    setImageViewBitmap(R.id.widget_week_row, renderer.row(position))
                    setContentDescription(R.id.widget_week_row, "第 ${position + 1} 节课表")
                    setOnClickFillInIntent(
                        R.id.widget_week_row,
                        Intent().putExtra("widgetTable", tableId),
                    )
                }
            }
            val row = rows.getOrNull(position) ?: Row("", "", Color.TRANSPARENT)
            if (agendaRows && row.heading)
                return RemoteViews(packageName, R.layout.widget_agenda_completed).apply {
                    setTextViewText(R.id.widget_completed_heading, row.title)
                    setTextColor(
                        R.id.widget_completed_heading,
                        if (dark) 0xffadb3bf.toInt() else 0xff848995.toInt(),
                    )
                    setContentDescription(R.id.widget_completed_heading, "折叠或展开${row.title}")
                    setOnClickFillInIntent(
                        R.id.widget_completed_heading,
                        Intent().putExtra("widgetId", widgetId).putExtra("toggleCompleted", true),
                    )
                }
            return RemoteViews(
                    packageName,
                    if (agendaRows) R.layout.widget_row else R.layout.widget_course_row,
                )
                .apply {
                    val ink = if (dark) Color.WHITE else 0xff17191e.toInt()
                    val secondary = if (dark) 0xffc6c9d0.toInt() else 0xff34363b.toInt()
                    fun faded(color: Int) =
                        if (row.done)
                            androidx.core.graphics.ColorUtils.setAlphaComponent(color, 128)
                        else color
                    setTextViewText(R.id.widget_row_title, row.title)
                    setTextViewText(R.id.widget_row_info, row.info)
                    setTextViewText(R.id.widget_row_start, row.start)
                    setTextViewTextSize(
                        R.id.widget_row_title,
                        android.util.TypedValue.COMPLEX_UNIT_SP,
                        look.itemTextSize.toFloat().coerceIn(13f, 18f),
                    )
                    setTextColor(
                        R.id.widget_row_title,
                        faded(
                            if (agendaRows || dark || look.courseTextColor == Color.WHITE) ink
                            else look.courseTextColor
                        ),
                    )
                    setTextColor(R.id.widget_row_info, faded(secondary))
                    setTextColor(R.id.widget_row_start, faded(secondary))
                    setViewVisibility(
                        R.id.widget_row_info,
                        if (row.info.isBlank()) android.view.View.GONE
                        else android.view.View.VISIBLE,
                    )
                    setViewVisibility(
                        R.id.widget_time_column,
                        if (row.heading || (agendaRows && compactDay)) android.view.View.GONE
                        else android.view.View.VISIBLE,
                    )
                    setViewVisibility(
                        R.id.widget_row_bar,
                        if (row.heading || row.color == Color.TRANSPARENT) android.view.View.GONE
                        else android.view.View.VISIBLE,
                    )
                    val tint =
                        if (row.done) (if (dark) 0xff30333a.toInt() else 0xffe9eaee.toInt())
                        else
                            androidx.core.graphics.ColorUtils.blendARGB(
                                if (dark) 0xff252932.toInt() else Color.WHITE,
                                row.color,
                                if (dark) .25f else .12f,
                            )
                    val flat = row.heading || row.color == Color.TRANSPARENT
                    setInt(
                        R.id.widget_row_card,
                        "setBackgroundResource",
                        if (flat) android.R.color.transparent
                        else if (dark) R.drawable.widget_card_dark else R.drawable.widget_card,
                    )
                    if (android.os.Build.VERSION.SDK_INT >= 31)
                        setColorStateList(
                            R.id.widget_row_card,
                            "setBackgroundTintList",
                            android.content.res.ColorStateList.valueOf(
                                if (flat) Color.TRANSPARENT else tint
                            ),
                        )
                    setInt(R.id.widget_row_bar, "setColorFilter", row.color)
                    setViewVisibility(
                        R.id.widget_done,
                        if (row.eventId != 0L) android.view.View.VISIBLE else android.view.View.GONE,
                    )
                    setImageViewResource(
                        R.id.widget_done_icon,
                        if (row.done && agendaRows) R.drawable.widget_checked_muted
                        else if (row.done) R.drawable.widget_checked
                        else R.drawable.widget_unchecked,
                    )
                    setContentDescription(
                        R.id.widget_done,
                        if (row.done) "撤销完成：${row.title}" else "完成：${row.title}",
                    )
                    val flags =
                        android.graphics.Paint.ANTI_ALIAS_FLAG or
                            if (row.done) android.graphics.Paint.STRIKE_THRU_TEXT_FLAG else 0
                    setInt(R.id.widget_row_title, "setPaintFlags", flags)
                    setInt(R.id.widget_row_info, "setPaintFlags", flags)
                    if (row.eventId != 0L)
                        setOnClickFillInIntent(
                            R.id.widget_done,
                            Intent()
                                .putExtra("eventId", row.eventId)
                                .putExtra("occurrenceDate", row.occurrenceDate),
                        )
                    setOnClickFillInIntent(
                        R.id.widget_row_root,
                        if (row.eventId != 0L)
                            Intent()
                                .putExtra("agendaOpenId", row.eventId)
                                .putExtra("agendaStart", row.occurrenceStart)
                        else Intent().putExtra("widgetTable", tableId),
                    )
                }
        }

        override fun getCount() = agendaWeekly?.count ?: weekly?.count ?: rows.size

        override fun getItemId(position: Int) = position.toLong()

        override fun getViewTypeCount() = 2

        override fun hasStableIds() = false

        override fun getLoadingView(): RemoteViews? =
            if (agendaWeekly != null) RemoteViews(packageName, R.layout.widget_agenda_loading)
            else null

        override fun onDestroy() {
            rows = emptyList()
        }
    }
}
