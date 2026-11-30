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
            val t = if (top) dp(18).toFloat() else 0f
            val b = if (bottom) dp(18).toFloat() else 0f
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
    subtitle: String? = null,
    chrome: PageChromeOptions = PageChromeOptions(largeTitle = screen == "settings"),
): LinearLayout {
    if (com.itimetable.lab.BuildConfig.CLASSIC_SCROLL)
        return classicInsetPage(title, action, onAction, subtitle)
    root.setBackgroundColor(pageColor())
    val largeTitle = chrome.largeTitle
    val navHeight = dp(chrome.navigationHeightDp + if (subtitle == null) 0 else 8)
    glassScene.chrome.addView(
        View(this).apply {
            setBackgroundColor(chrome.navigationColor ?: pageColor())
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },
        FrameLayout.LayoutParams(-1, navHeight, Gravity.TOP),
    )
    val header = FrameLayout(this)
    val compactTitle =
        text(tr(title), 18f, 0xff202128.toInt(), true).apply {
            tag = "page_compact_title"
            gravity = Gravity.CENTER
            setPadding(dp(if (action == null) 56 else 72), 0, dp(if (action == null) 56 else 72), 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            alpha = if (largeTitle) 0f else 1f
            importantForAccessibility =
                if (largeTitle) View.IMPORTANT_FOR_ACCESSIBILITY_NO
                else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
    header.addView(
        compactTitle,
        FrameLayout.LayoutParams(-1, if (subtitle == null) -1 else dp(30), Gravity.TOP),
    )
    if (subtitle != null)
        header.addView(
            text(subtitle, 11.5f, 0xff92959e.toInt()).apply {
                gravity = Gravity.CENTER
                tag = "agenda_counts"
            },
            FrameLayout.LayoutParams(-1, dp(22), Gravity.TOP).apply { topMargin = dp(31) },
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
        FrameLayout.LayoutParams(-1, dp(if (subtitle == null) 52 else 58), Gravity.TOP).apply {
            setMargins(dp(16), dp(8), dp(16), 0)
        },
    )
    val scroll =
        InsetScrollView(this).apply {
            tag = "page_scroll"
            contentClipTop = navHeight
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            setPadding(
                0,
                dp(chrome.contentTopDp + if (subtitle == null) 0 else 8),
                0,
                dp(
                    chrome.contentBottomDp
                        ?: if (glassTabs.any { it.destination == screen }) 94 else 24
                ),
            )
            clipToPadding = false
        }
    val body =
        column().apply {
            setPadding(dp(chrome.horizontalPaddingDp), 0, dp(chrome.horizontalPaddingDp), dp(24))
        }
    var expandedTitle: TextView? = null
    if (largeTitle) {
        expandedTitle =
            text(tr(title), chrome.titleSizeSp, 0xff202128.toInt(), true).apply {
                tag = "page_large_title"
                setPadding(dp(4), dp(10), 0, dp(16))
                minimumHeight = dp(76)
            }
        body.addView(expandedTitle, LinearLayout.LayoutParams(-1, -2))
    }
    scroll.onOffsetChanged = { offset ->
        if (largeTitle) {
            val state =
                com.itimetable.lab.domain.PageCollapseRules.at(
                    offset,
                    maxOf(dp(chrome.collapseDistanceDp), (expandedTitle?.height ?: 0) - dp(12)),
                )
            compactTitle.alpha = state.compactAlpha
            expandedTitle?.alpha = state.largeAlpha
            expandedTitle?.importantForAccessibility =
                if (state.largeAlpha < .1f) View.IMPORTANT_FOR_ACCESSIBILITY_NO
                else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            compactTitle.importantForAccessibility =
                if (state.compactAlpha < .1f) View.IMPORTANT_FOR_ACCESSIBILITY_NO
                else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
    }
    expandedTitle?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        scroll.onOffsetChanged?.invoke(scroll.scrollY)
    }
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
