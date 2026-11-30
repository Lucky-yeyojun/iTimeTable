package com.itimetable.lab.ui

import android.view.*
import android.widget.*
import com.itimetable.lab.R

/** Fixed-title page chrome from the first 2.0.0 source, 821bd95. */
internal fun MainActivity.classicInsetPage(
    title: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    subtitle: String? = null,
): LinearLayout {
    root.setBackgroundColor(pageColor())
    val header = FrameLayout(this)
    header.addView(
        text(tr(title), 18f, 0xff202128.toInt(), true).apply {
            tag = "page_classic_title"
            gravity = Gravity.CENTER
            setPadding(dp(if (action == null) 56 else 72), 0, dp(if (action == null) 56 else 72), 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        },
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
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setPadding(
                0,
                dp(if (subtitle == null) 80 else 88),
                0,
                dp(if (glassTabs.any { it.destination == screen }) 94 else 24),
            )
            clipToPadding = false
        }
    val body = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
    scroll.addView(body)
    root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    return body
}
