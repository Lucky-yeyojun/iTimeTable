package com.itimetable.lab.integration

import android.graphics.*
import android.text.*
import androidx.core.graphics.ColorUtils
import com.itimetable.lab.data.Snapshot
import com.itimetable.lab.domain.*
import java.time.LocalDate
import kotlin.math.roundToInt

/** Seven calendar columns and a scrollable time axis, using the actual occurrence state. */
class AgendaWeekRenderer(
    data: Snapshot,
    val monday: LocalDate,
    val dark: Boolean,
    hostWidth: Int,
    hostHeight: Int = 300,
    private val today: LocalDate = LocalDate.now(),
) {
    val plan = AgendaWeekLayout.plan(data, monday)
    private val scale = minOf(3f, 1024f / hostWidth.coerceAtLeast(120))
    private val width = (hostWidth.coerceAtLeast(120) * scale).roundToInt()
    private val gutter = (32 * scale).roundToInt()
    private val column = (width - gutter) / 7f
    private val rowHeight = (hostHeight / 5f).coerceIn(46f, 84f) * scale
    private val allDayHeight = (minOf(plan.allDayRows, 3) * 26 + 6) * scale
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = if (dark) Color.WHITE else 0xff242832.toInt()
    private val secondary = if (dark) 0xffa9afbd.toInt() else 0xff848995.toInt()
    val count
        get() = plan.rowCount

    private fun bitmap(h: Float) =
        Bitmap.createBitmap(width, h.roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)

    private fun text(
        c: Canvas,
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
        c.drawText(value, x, y, paint)
    }

    fun header(): Bitmap =
        bitmap(44 * scale).also { image ->
            val c = Canvas(image)
            paint.textAlign = Paint.Align.CENTER
            text(c, "${monday.monthValue}月", gutter / 2f, 28 * scale, 9f, secondary)
            for (day in 0..6) {
                val date = monday.plusDays(day.toLong())
                val x = gutter + (day + .5f) * column
                text(
                    c,
                    Rules.dayNames[day],
                    x,
                    13 * scale,
                    10f,
                    if (date == today) ink else secondary,
                    date == today,
                )
                if (date == today) {
                    paint.color = if (dark) 0xff697caa.toInt() else 0xff527ce6.toInt()
                    c.drawRoundRect(
                        x - 10 * scale,
                        19 * scale,
                        x + 10 * scale,
                        41 * scale,
                        5 * scale,
                        5 * scale,
                        paint,
                    )
                }
                text(
                    c,
                    date.dayOfMonth.toString(),
                    x,
                    34 * scale,
                    10f,
                    if (date == today) Color.WHITE else secondary,
                )
            }
            paint.textAlign = Paint.Align.LEFT
        }

    fun row(index: Int): Bitmap =
        bitmap(if (index == 0) allDayHeight else rowHeight).also { image ->
            val c = Canvas(image)
            val hour = plan.firstHour + index - 1
            text(
                c,
                if (index == 0) "全天" else "%02d:00".format(hour),
                2 * scale,
                if (index == 0) 18 * scale else 12 * scale,
                8f,
                secondary,
            )
            for (day in 0..6) {
                val date = monday.plusDays(day.toLong())
                val left = gutter + day * column
                if (date == today) {
                    paint.color = if (dark) 0x124f6eaa else 0x08527ce6
                    c.drawRect(left, 0f, left + column, image.height.toFloat(), paint)
                }
                paint.color = if (dark) 0x183f506a else 0x14788092
                paint.strokeWidth = scale * .5f
                c.drawLine(left, 0f, left, image.height.toFloat(), paint)
                c.drawLine(left, 0f, left + column, 0f, paint)
                val entries = plan.blocks.filter { it.date == date && it.allDay == (index == 0) }
                entries.forEachIndexed { n, b ->
                    if (index == 0 && n >= 3) return@forEachIndexed
                    val lane = column / b.lanes
                    val x = left + b.lane * lane + scale
                    val y =
                        if (index == 0) (n * 26 + 3) * scale
                        else (b.start / 60f - hour) * rowHeight + scale
                    val height =
                        if (index == 0) 23 * scale
                        else
                            ((b.end - b.start) / 60f * rowHeight - 2 * scale).coerceAtLeast(
                                2 * scale
                            )
                    if (y >= image.height || y + height <= 0) return@forEachIndexed
                    c.save()
                    c.clipRect(left, 0f, left + column, image.height.toFloat())
                    val color = if (b.completed) secondary else b.color
                    paint.color = ColorUtils.setAlphaComponent(color, if (dark) 65 else 38)
                    c.drawRoundRect(
                        x,
                        y,
                        x + lane - 2 * scale,
                        y + height,
                        4 * scale,
                        4 * scale,
                        paint,
                    )
                    paint.color = ColorUtils.setAlphaComponent(color, if (b.completed) 100 else 220)
                    c.drawRoundRect(
                        x,
                        y + 2 * scale,
                        x + 2 * scale,
                        y + height - 2 * scale,
                        scale,
                        scale,
                        paint,
                    )
                    val size = if (column / scale < 40) 8f else 9.5f
                    val tp =
                        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            textSize = size * scale
                            this.color = if (b.completed) secondary else ink
                            typeface = Typeface.DEFAULT_BOLD
                        }
                    val details =
                        if (hostWidthForDetails() && !b.completed && b.location.isNotBlank())
                            "\n${b.location}"
                        else ""
                    val title =
                        if (index == 0 && n == 2 && entries.size > 3) "+${entries.size-2} 项"
                        else (if (b.completed) "✓ " else "") + b.title + details
                    val layout =
                        StaticLayout.Builder.obtain(
                                title,
                                0,
                                title.length,
                                tp,
                                (lane - 8 * scale).roundToInt().coerceAtLeast(1),
                            )
                            .setIncludePad(false)
                            .setMaxLines(
                                ((height - 6 * scale) / (size * scale * 1.2f))
                                    .toInt()
                                    .coerceIn(1, 12)
                            )
                            .setEllipsize(TextUtils.TruncateAt.END)
                            .build()
                    c.clipRect(x, y, x + lane - 2 * scale, y + height)
                    c.translate(x + 4 * scale, y + 3 * scale)
                    layout.draw(c)
                    c.restore()
                }
            }
        }

    private fun hostWidthForDetails() = width / scale >= 330

    fun description(index: Int, day: Int): String {
        val date = monday.plusDays(day.toLong())
        val hour = plan.firstHour + index - 1
        val titles =
            plan.blocks
                .filter {
                    it.date == date &&
                        if (index == 0) it.allDay
                        else !it.allDay && it.start < (hour + 1) * 60 && it.end > hour * 60
                }
                .joinToString("、") { it.title }
        return "$date ${if(index==0)"全天" else "$hour 时"} ${titles.ifBlank {"暂无日程"}}"
    }

    fun preview(): Bitmap {
        val header = header()
        val rows = (0 until minOf(count, 7)).map(::row)
        return bitmap(header.height + rows.sumOf { it.height }.toFloat()).also { result ->
            val c = Canvas(result)
            c.drawColor(if (dark) 0xff202430.toInt() else Color.WHITE)
            c.drawBitmap(header, 0f, 0f, null)
            var y = header.height.toFloat()
            rows.forEach {
                c.drawBitmap(it, 0f, y, null)
                y += it.height
            }
        }
    }
}
