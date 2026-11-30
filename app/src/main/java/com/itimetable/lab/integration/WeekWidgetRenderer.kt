package com.itimetable.lab.integration

import android.graphics.*
import android.text.*
import androidx.core.graphics.ColorUtils
import com.itimetable.lab.data.Snapshot
import com.itimetable.lab.domain.*
import java.time.LocalDate
import kotlin.math.*

/** The bound timetable supplies colors, display rules and times; only density adapts. */
class WeekWidgetRenderer(
    private val data: Snapshot,
    private val week: Int,
    private val dark: Boolean,
    hostWidth: Int,
    hostHeight: Int = 300,
    private val today: LocalDate = LocalDate.now(),
) {
    private val style = data.style
    private val logicalWidth = hostWidth.coerceAtLeast(120).toFloat()
    private val scale = minOf(3f, 1024f / logicalWidth)
    private val width = (logicalWidth * scale).roundToInt()
    private val gutter = 34f * scale
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val plan =
        WeekWidgetLayout.plan(
            (data.courses + AgendaProjection.courses(data, week))
                .sortedByDescending { it.course.id }
                .map { it.draft() },
            style,
            data.table.nodes,
            week,
            Rules.date(data.table.startDate).dayOfWeek.value,
            data.times,
        )
    private val column = (width - gutter) / plan.days.size
    private val compact = logicalWidth < 280
    private val padding = (if (compact) 2f else 3f) * scale
    private val titleSize =
        (style.itemTextSize * minOf(1f, logicalWidth / 320f)).coerceAtLeast(7.5f)
    private val titlePaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = titleSize * scale
            typeface = Typeface.DEFAULT
        }
    private val alignment =
        if (style.itemCenterHorizontal) Layout.Alignment.ALIGN_CENTER
        else Layout.Alignment.ALIGN_NORMAL
    private val rowHeight: Float
    val count
        get() = plan.rows

    val periodHeightDp
        get() = rowHeight / scale

    init {
        val base = (hostHeight / 6f).coerceIn(if (style.showTimeBar) 28f else 22f, 100f) * scale
        val required =
            plan.placements.maxOfOrNull {
                (layout(
                        headline(it.course.name, it.meeting),
                        titlePaint,
                        column - 2f * scale - 2 * padding,
                    )
                    .height + 2 * padding) / it.meeting.step
            } ?: 0f
        rowHeight = ceil(max(base, required))
    }

    private fun ink(color: Int) =
        if (dark && color in listOf(Color.BLACK, 0xff202128.toInt(), 0xff24232b.toInt()))
            0xffe5e2ed.toInt()
        else color

    private val secondary
        get() = ColorUtils.setAlphaComponent(ink(style.textColor), 155)

    private fun bitmap(height: Int) =
        Bitmap.createBitmap(width, height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)

    private fun label(
        canvas: Canvas,
        value: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        bold: Boolean = false,
    ) {
        paint.color = color
        paint.textSize = size * scale
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        canvas.drawText(value, x, y, paint)
    }

    private fun layout(value: String, p: TextPaint, space: Float, maxLines: Int = Int.MAX_VALUE) =
        StaticLayout.Builder.obtain(value, 0, value.length, p, space.toInt().coerceAtLeast(1))
            .setIncludePad(false)
            .setAlignment(alignment)
            .setLineSpacing(.6f * scale, 1f)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

    private fun headline(name: String, m: Meeting) =
        buildList {
                if (!Rules.active(m, week)) add("[非本周]")
                if (style.showTime)
                    (if (m.ownTime) m.startTime
                        else data.times.getOrNull(m.startNode - 1)?.first.orEmpty())
                        .takeIf { it.isNotBlank() }
                        ?.let(::add)
                add(name)
            }
            .joinToString("\n")

    fun header(): Bitmap =
        bitmap((44 * scale).roundToInt()).also { image ->
            val canvas = Canvas(image)
            val first = Rules.weekStart(data.table.startDate, week)
            val dateConfirmed = data.importBatches.none { !it.mondayConfirmed }
            paint.textAlign = Paint.Align.CENTER
            label(
                canvas,
                if (dateConfirmed) "${first.monthValue}" else "日",
                gutter / 2,
                17 * scale,
                10f,
                ink(style.textColor),
                true,
            )
            label(canvas, if (dateConfirmed) "月" else "期", gutter / 2, 34 * scale, 10f, ink(style.textColor), true)
            plan.days.forEachIndexed { index, day ->
                val date = Rules.courseDate(data.table.startDate, week, day)
                val today = dateConfirmed && date == this.today
                val center = gutter + (index + .5f) * column
                label(
                    canvas,
                    Rules.dayNames[day - 1],
                    center,
                    14 * scale,
                    minOf(style.headerTextSize.toFloat(), if (compact) 10f else 12f),
                    if (today) ink(style.textColor) else secondary,
                    today,
                )
                if (today) {
                    paint.color = if (dark) 0xff626b7c.toInt() else 0xff343941.toInt()
                    val side = minOf(22 * scale, column - 2 * scale)
                    canvas.drawRoundRect(
                        center - side / 2,
                        20 * scale,
                        center + side / 2,
                        42 * scale,
                        4 * scale,
                        4 * scale,
                        paint,
                    )
                }
                label(
                    canvas,
                    if (dateConfirmed) date.dayOfMonth.toString() else "—",
                    center,
                    35 * scale,
                    if (compact) 10f else style.headerTextSize.toFloat(),
                    if (today) Color.WHITE else secondary,
                )
            }
            paint.textAlign = Paint.Align.LEFT
        }

    fun row(index: Int): Bitmap = bitmap(rowHeight.toInt()).also { drawRow(Canvas(it), index) }

    private fun drawRow(canvas: Canvas, index: Int) {
        paint.textAlign = Paint.Align.CENTER
        val number = if (compact) 10f else 15.5f
        val times = data.times.getOrNull(index)
        val line = (if (compact) 7f else 9.5f) * scale
        val labelHeight = (number * scale) + (if (style.showTimeBar) 2 * line else 0f)
        val top = max(0f, (rowHeight - labelHeight) / 2)
        label(
            canvas,
            "${index+1}",
            gutter / 2,
            top + number * scale,
            number,
            ink(style.textColor),
            true,
        )
        if (style.showTimeBar) {
            label(
                canvas,
                times?.first.orEmpty(),
                gutter / 2,
                top + number * scale + line,
                if (compact) 7f else 9.5f,
                secondary,
            )
            label(
                canvas,
                times?.second.orEmpty(),
                gutter / 2,
                top + number * scale + line * 2,
                if (compact) 7f else 9.5f,
                secondary,
            )
        }
        paint.textAlign = Paint.Align.LEFT
        if (style.showGrid) {
            paint.color = ColorUtils.setAlphaComponent(ink(style.textColor), 35)
            paint.strokeWidth = scale / 2
            canvas.drawLine(gutter, rowHeight - 1, width.toFloat(), rowHeight - 1, paint)
            for (i in 0..plan.days.size) canvas.drawLine(
                gutter + i * column,
                0f,
                gutter + i * column,
                rowHeight,
                paint,
            )
        }
        canvas.save()
        canvas.translate(0f, -index * rowHeight)
        plan.placements
            .filter {
                it.meeting.startNode - 1 <= index &&
                    it.meeting.startNode + it.meeting.step - 2 >= index
            }
            .forEach { placement ->
                val m = placement.meeting
                val active = Rules.active(m, week)
                val x = gutter + plan.days.indexOf(m.day) * column
                val y = (m.startNode - 1) * rowHeight
                val right = x + column - 2 * scale
                val bottom = y + m.step * rowHeight - 2 * scale
                val color =
                    runCatching { Color.parseColor(placement.course.color) }
                        .getOrDefault(0xffff2d65.toInt())
                val opacity = if (active) 1f else style.otherWeekCourseAlpha / 100f
                paint.color =
                    (color and 0xffffff) or
                        ((style.itemAlpha * 255 / 100 * opacity).roundToInt() shl 24)
                val radius = style.radius * scale
                canvas.drawRoundRect(x, y, right, bottom, radius, radius, paint)
                val stroke =
                    if (style.strokeColorCompose)
                        ColorUtils.setAlphaComponent(color, Color.alpha(style.strokeColor))
                    else style.strokeColor
                paint.color = stroke
                paint.alpha = (Color.alpha(stroke) * opacity).toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = if (compact) scale else 2 * scale
                paint.pathEffect =
                    if (style.useDottedLine) DashPathEffect(floatArrayOf(8 * scale, 8 * scale), 0f)
                    else null
                canvas.drawRoundRect(x, y, right, bottom, radius, radius, paint)
                paint.pathEffect = null
                paint.style = Paint.Style.FILL
                paint.alpha = 255
                val textColor =
                    if (style.textColorCompose)
                        ColorUtils.compositeColors(style.courseTextColor, color)
                    else style.courseTextColor
                titlePaint.color = textColor
                titlePaint.alpha = (255 * opacity).roundToInt()
                val space = right - x - 2 * padding
                val head = layout(headline(placement.course.name, m), titlePaint, space)
                val room = bottom - y - 2 * padding - head.height
                val detailPaint =
                    TextPaint(titlePaint).apply {
                        textSize = (titleSize - .5f).coerceAtLeast(6f) * scale
                    }
                val detail =
                    buildList {
                            if (style.showLocation && m.room.isNotBlank()) add("@${m.room}")
                            if (style.showTeacher && m.teacher.isNotBlank()) add(m.teacher)
                        }
                        .joinToString("\n")
                val gap = (if (compact) 2f else 6f) * scale
                val lines =
                    ((room - gap) / (detailPaint.fontSpacing + .6f * scale))
                        .toInt()
                        .coerceAtLeast(0)
                val foot =
                    if (!compact && detail.isNotBlank() && lines > 0)
                        layout(detail, detailPaint, space, lines)
                    else null
                val total = head.height + (if (foot == null) 0f else gap + foot.height)
                val start =
                    if (style.itemCenterVertical && total < bottom - y) (bottom - y - total) / 2
                    else padding
                canvas.save()
                canvas.clipRect(x, y, right, bottom)
                canvas.translate(x + padding, y + start)
                head.draw(canvas)
                if (foot != null) {
                    canvas.translate(0f, head.height + gap)
                    foot.draw(canvas)
                }
                canvas.restore()
            }
        canvas.restore()
    }

    fun preview(maxRows: Int = 8): Bitmap {
        val header = header()
        val rows = minOf(count, maxRows.coerceIn(1, 60))
        return bitmap(header.height + (rows * rowHeight).toInt()).also { image ->
            val canvas = Canvas(image)
            canvas.drawColor(
                runCatching { Color.parseColor(style.background) }
                    .getOrDefault(if (dark) 0xff172236.toInt() else Color.WHITE)
                    .let { if (dark && it == Color.WHITE) 0xff202430.toInt() else it }
            )
            canvas.drawBitmap(header, 0f, 0f, null)
            repeat(rows) { index ->
                canvas.save()
                canvas.translate(0f, header.height + index * rowHeight)
                canvas.clipRect(0f, 0f, width.toFloat(), rowHeight)
                drawRow(canvas, index)
                canvas.restore()
            }
        }
    }
}
