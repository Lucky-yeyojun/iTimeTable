package com.itimetable.lab.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.appcompat.widget.AppCompatTextView
import com.itimetable.lab.domain.Style

/** Regular-weight course text with cached layout and a smaller, separated detail block. */
internal class CourseTile(
    context: Context,
    private val title: String,
    private val detail: String,
    private val style: Style,
) : AppCompatTextView(context) {
    private var head: StaticLayout? = null
    private var foot: StaticLayout? = null
    private var layoutWidth = -1

    init {
        text = listOf(title, detail).filter { it.isNotBlank() }.joinToString("\n")
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = style.itemTextSize.toFloat()
        includeFontPadding = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildLayouts()
    }

    private fun rebuildLayouts() {
        val metrics = resources.displayMetrics
        val available = (width - paddingLeft - paddingRight).coerceAtLeast(1)
        layoutWidth = available
        val alignment =
            if (style.itemCenterHorizontal) Layout.Alignment.ALIGN_CENTER
            else Layout.Alignment.ALIGN_NORMAL
        fun layout(value: String, size: Float): StaticLayout {
            val paint =
                TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = size * metrics.scaledDensity
                    color = currentTextColor
                    typeface = this@CourseTile.typeface
                }
            return StaticLayout.Builder.obtain(value, 0, value.length, paint, available)
                .setIncludePad(false)
                .setLineSpacing(metrics.density * .6f, 1f)
                .setAlignment(alignment)
                .build()
        }
        head = layout(title, style.itemTextSize.toFloat())
        foot =
            if (detail.isNotBlank()) layout(detail, (style.itemTextSize - .5f).coerceAtLeast(6f))
            else null
    }

    override fun onDraw(canvas: Canvas) {
        if (layoutWidth != (width - paddingLeft - paddingRight).coerceAtLeast(1)) rebuildLayouts()
        val head = head ?: return
        val foot = foot
        head.paint.color = currentTextColor
        foot?.paint?.color = currentTextColor
        val gap = if (foot != null) context.dp(6) else 0
        val total = head.height + gap + (foot?.height ?: 0)
        val top =
            if (style.itemCenterVertical && total < height) (height - total) / 2f
            else paddingTop.toFloat()
        canvas.save()
        canvas.clipRect(0, 0, width, height)
        canvas.translate(paddingLeft.toFloat(), top)
        head.draw(canvas)
        if (foot != null) {
            canvas.translate(0f, (head.height + gap).toFloat())
            foot.draw(canvas)
        }
        canvas.restore()
    }
}
