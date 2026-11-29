package com.itimetable.lab.ui

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.*
import com.itimetable.lab.R

internal fun Context.insetRowBackground(top: Boolean, bottom: Boolean): Drawable =
    object : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()

        override fun onBoundsChange(bounds: Rect) {
            val t = if (top) dp(23).toFloat() else 0f
            val b = if (bottom) dp(23).toFloat() else 0f
            path.reset()
            path.addRoundRect(
                RectF(bounds),
                floatArrayOf(t, t, t, t, b, b, b, b),
                Path.Direction.CW,
            )
        }

        override fun draw(canvas: Canvas) {
            paint.color = if (darkTheme()) 0xff25262d.toInt() else Color.WHITE
            canvas.drawPath(path, paint)
            if (!bottom) {
                paint.color = if (darkTheme()) 0xff3b3d46.toInt() else 0xffe7e8ed.toInt()
                paint.strokeWidth = 1f
                canvas.drawLine(
                    bounds.left + dp(16).toFloat(),
                    bounds.bottom - .5f,
                    bounds.right - dp(16).toFloat(),
                    bounds.bottom - .5f,
                    paint,
                )
            }
        }

        override fun setAlpha(alpha: Int) {}

        override fun setColorFilter(filter: ColorFilter?) {}

        @Deprecated("Drawable compatibility") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

internal fun MainActivity.insetPage(
    title: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
): LinearLayout {
    root.setBackgroundColor(pageColor())
    val header = FrameLayout(this)
    header.addView(
        text(tr(title), 18f, 0xff202128.toInt(), true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(56), 0, dp(if (action == null) 56 else 72), 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        },
        FrameLayout.LayoutParams(-1, -1),
    )
    val back =
        if (glassEnabled())
            GlassPanel(this, glassScene, 24).apply {
                addView(
                    icon(R.drawable.ic_arrow_back_black_24, "返回") { back() }
                        .apply { background = null },
                    FrameLayout.LayoutParams(-1, -1),
                )
            }
        else
            FrameLayout(this).apply {
                addView(
                    icon(R.drawable.ic_arrow_back_black_24, "返回") { back() },
                    FrameLayout.LayoutParams(-1, -1),
                )
            }
    header.addView(
        back,
        FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START or Gravity.CENTER_VERTICAL),
    )
    if (action != null)
        header.addView(
            text(tr(action), 14f, IOS_ACCENT, true).apply {
                gravity = Gravity.CENTER
                background =
                    rounded(
                        if (darkTheme()) 0xff30323c.toInt() else android.graphics.Color.WHITE,
                        dp(18).toFloat(),
                    )
                setOnClickListener { onAction?.invoke() }
            },
            FrameLayout.LayoutParams(dp(66), dp(38), Gravity.END or Gravity.CENTER_VERTICAL),
        )
    glassScene.chrome.addView(
        header,
        FrameLayout.LayoutParams(-1, dp(52), Gravity.TOP).apply {
            setMargins(dp(16), dp(8), dp(16), 0)
        },
    )
    val scroll =
        InsetScrollView(this).apply {
            tag = "page_scroll"
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setPadding(0, dp(80), 0, dp(if (glassTabs.any { it.destination == screen }) 94 else 24))
            clipToPadding = false
        }
    val body = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
    scroll.addView(body)
    root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    return body
}

internal fun LinearLayout.insetEntry(
    title: String,
    icon: Int,
    value: String = "",
    action: () -> Unit,
): LinearLayout {
    val row = setting(title, value = value, action = action)
    row.addView(
        ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(context.ink(0xff202128.toInt()))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },
        0,
        LinearLayout.LayoutParams(context.dp(22), context.dp(22)).apply {
            rightMargin = context.dp(13)
        },
    )
    return row
}
