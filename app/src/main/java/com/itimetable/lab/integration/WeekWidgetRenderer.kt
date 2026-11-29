package com.itimetable.lab.integration

import android.graphics.*
import android.text.*
import com.itimetable.lab.data.Snapshot
import com.itimetable.lab.domain.*
import java.time.LocalDate

/** Draw independent scroll rows at the host width; card geometry stays in dp. */
class WeekWidgetRenderer(
    private val data: Snapshot,
    private val week: Int,
    private val dark: Boolean,
    hostWidth: Int,
) {
    private val style = data.style
    private val scale = 2.5f
    private val width = (hostWidth.coerceIn(120, 384) * scale).toInt()
    private val rowHeight = style.itemHeight.coerceIn(28, 72) * scale
    private val gutter = 27 * scale
    private val ink = if (dark) Color.WHITE else 0xff252b3a.toInt()
    private val secondary = if (dark) 0xffb6bfd0.toInt() else 0xff7d8596.toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val plan =
        WeekWidgetLayout.plan(
            (data.courses + AgendaProjection.courses(data, week)).map { it.draft() },
            style,
            data.table.nodes,
            week,
        )
    val count
        get() = plan.rows

    private fun bitmap(height: Int) =
        Bitmap.createBitmap(width, height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)

    private fun label(
        canvas: Canvas,
        value: String,
        x: Float,
        baseline: Float,
        size: Float,
        color: Int,
        bold: Boolean = false,
    ) {
        paint.color = color
        paint.textSize = size * scale
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        canvas.drawText(value, x, baseline, paint)
    }

    fun header(): Bitmap =
        bitmap((38 * scale).toInt()).also { image ->
            val canvas = Canvas(image)
            val column = (width - gutter) / plan.days.size
            label(canvas, "节", 6 * scale, 22 * scale, 9f, secondary)
            plan.days.forEachIndexed { index, day ->
                val date = Rules.courseDate(data.table.startDate, week, day)
                val x = gutter + index * column
                val today = date == LocalDate.now()
                if (today) {
                    paint.color = if (dark) 0xff304578.toInt() else 0xffeaf0ff.toInt()
                    canvas.drawRoundRect(
                        x + 2 * scale,
                        0f,
                        x + column - 2 * scale,
                        35 * scale,
                        8 * scale,
                        8 * scale,
                        paint,
                    )
                }
                paint.textAlign = Paint.Align.CENTER
                label(
                    canvas,
                    Rules.dayNames[day - 1],
                    x + column / 2,
                    13 * scale,
                    10f,
                    if (today) 0xff527ce6.toInt() else ink,
                    true,
                )
                label(
                    canvas,
                    "${date.monthValue}/${date.dayOfMonth}",
                    x + column / 2,
                    28 * scale,
                    9f,
                    secondary,
                )
                paint.textAlign = Paint.Align.LEFT
            }
        }

    fun row(index: Int): Bitmap = bitmap(rowHeight.toInt()).also { drawRow(Canvas(it), index) }

    private fun drawRow(canvas: Canvas, index: Int) {
        val column = (width - gutter) / plan.days.size
        val offset = index * rowHeight
        paint.color = if (dark) 0x18ffffff else 0x127d8596
        paint.strokeWidth = scale / 2
        canvas.drawLine(gutter, rowHeight - 1, width.toFloat(), rowHeight - 1, paint)
        label(canvas, "${index + 1}", 7 * scale, 17 * scale, 10f, secondary, true)
        if (style.showTime)
            data.times
                .getOrNull(index)
                ?.first
                ?.takeIf { it.isNotBlank() }
                ?.let { label(canvas, it, scale, 28 * scale, 7f, secondary) }
        canvas.save()
        canvas.translate(0f, -offset)
        plan.placements
            .filter {
                it.meeting.startNode - 1 <= index &&
                    it.meeting.startNode + it.meeting.step - 2 >= index
            }
            .forEach { placement ->
                val m = placement.meeting
                val active = Rules.active(m, week)
                val laneWidth = column / placement.lanes
                val x =
                    gutter +
                        plan.days.indexOf(m.day) * column +
                        placement.lane * laneWidth +
                        2 * scale
                val y = (m.startNode - 1) * rowHeight + 2 * scale
                val right = x + laneWidth - 4 * scale
                val bottom = (m.startNode - 1 + m.step) * rowHeight - 2 * scale
                val color =
                    runCatching { Color.parseColor(placement.course.color) }
                        .getOrDefault(0xff6088dc.toInt())
                val alpha = if (active) 1f else style.otherWeekCourseAlpha / 100f
                val base = if (dark) 0xff202734.toInt() else Color.WHITE
                paint.color =
                    androidx.core.graphics.ColorUtils.blendARGB(
                        base,
                        color,
                        .12f + style.itemAlpha / 100f * .2f,
                    )
                paint.alpha = (255 * alpha).toInt()
                val radius = style.radius.coerceIn(0, 16) * scale
                canvas.drawRoundRect(x, y, right, bottom, radius, radius, paint)
                paint.alpha = 255
                paint.color = style.strokeColor
                paint.alpha = (Color.alpha(style.strokeColor) * alpha).toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = scale / 2
                canvas.drawRoundRect(x, y, right, bottom, radius, radius, paint)
                paint.style = Paint.Style.FILL
                paint.alpha = 255
                val text =
                    buildList {
                            if (!active) add("非本周")
                            add(placement.course.name)
                            if (style.showLocation && m.room.isNotBlank()) add(m.room)
                            if (style.showTeacher && m.teacher.isNotBlank()) add(m.teacher)
                        }
                        .joinToString("\n")
                val textPaint =
                    TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize =
                            this@WeekWidgetRenderer.style.itemTextSize.coerceIn(8, 16) * scale
                        this.color =
                            if (dark) Color.WHITE
                            else if (this@WeekWidgetRenderer.style.courseTextColor == Color.WHITE)
                                ink
                            else this@WeekWidgetRenderer.style.courseTextColor
                        this.alpha = (255 * alpha).toInt()
                    }
                val layout =
                    StaticLayout.Builder.obtain(
                            text,
                            0,
                            text.length,
                            textPaint,
                            (right - x - 6 * scale).toInt().coerceAtLeast(1),
                        )
                        .setIncludePad(false)
                        .setLineSpacing(scale, 1f)
                        .build()
                canvas.save()
                canvas.clipRect(x, y, right, bottom)
                canvas.translate(x + 3 * scale, y + 5 * scale)
                layout.draw(canvas)
                canvas.restore()
            }
        canvas.restore()
    }

    fun preview(): Bitmap {
        val header = header()
        val rows = minOf(count, 10)
        return bitmap(header.height + (rows * rowHeight).toInt()).also { image ->
            val canvas = Canvas(image)
            canvas.drawColor(if (dark) 0xff202430.toInt() else Color.WHITE)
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
