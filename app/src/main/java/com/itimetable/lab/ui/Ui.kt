package com.itimetable.lab.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*
import androidx.core.view.setPadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.itimetable.lab.R
import com.itimetable.lab.ui.LabDialogBuilder as MaterialAlertDialogBuilder

fun Context.dp(v: Int) = (v * resources.displayMetrics.density + .5f).toInt()

fun Context.text(
    value: String,
    size: Float = 14f,
    color: Int = Color.BLACK,
    bold: Boolean = false,
) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(ink(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.row() =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

fun rounded(color: Int, radius: Float) =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

fun Context.icon(resource: Int, description: String, action: () -> Unit) =
    ImageButton(this).apply {
        setImageResource(resource)
        imageTintList = android.content.res.ColorStateList.valueOf(ink(Color.BLACK))
        contentDescription = tr(description)
        setPadding(dp(12))
        background =
            android.util.TypedValue().let {
                theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
                androidx.appcompat.content.res.AppCompatResources.getDrawable(
                    this@icon,
                    it.resourceId,
                )
            }
        setOnClickListener { action() }
    }

fun Context.button(label: String, action: () -> Unit) =
    MaterialButton(this).apply {
        text = tr(label)
        isAllCaps = false
        backgroundTintList = android.content.res.ColorStateList.valueOf(IOS_ACCENT)
        setTextColor(Color.WHITE)
        cornerRadius = dp(24)
        minimumHeight = dp(48)
        elevation = 0f
        setOnClickListener { action() }
    }

fun Context.input(
    label: String,
    value: String = "",
    multiline: Boolean = false,
): Pair<TextInputLayout, TextInputEditText> {
    val outer =
        TextInputLayout(this).apply {
            hint = tr(label)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
            boxBackgroundColor = if (darkTheme()) 0xff25262d.toInt() else Color.WHITE
            setBoxCornerRadii(
                dp(14).toFloat(),
                dp(14).toFloat(),
                dp(14).toFloat(),
                dp(14).toFloat(),
            )
            boxStrokeWidth = 0
            boxStrokeColor = IOS_ACCENT
        }
    val edit =
        TextInputEditText(outer.context).apply {
            setText(value)
            setSingleLine(!multiline)
            if (multiline) minLines = 3
            textSize = 14f
        }
    outer.addView(edit, LinearLayout.LayoutParams(-1, -2))
    return outer to edit
}

fun Context.message(title: String, body: String) =
    MaterialAlertDialogBuilder(this)
        .setTitle(tr(title))
        .setMessage(tr(body))
        .setPositiveButton(tr("确定"), null)
        .show()

fun Context.error(error: Throwable) = message("操作未完成", error.message ?: "请检查输入内容")

fun LinearLayout.section(title: String) {
    if (title.isBlank()) {
        addView(android.view.View(context), LinearLayout.LayoutParams(-1, context.dp(12)))
        return
    }
    addView(
        context
            .text(title, 12f, if (context.darkTheme()) 0xff9b9ca6.toInt() else 0xff85878f.toInt())
            .apply {
                setPadding(
                    context.dp(16),
                    context.dp(if (title.isBlank()) 7 else 20),
                    context.dp(16),
                    context.dp(8),
                )
            }
    )
}

fun LinearLayout.setting(
    title: String,
    detail: String = "",
    value: String = "",
    action: (() -> Unit)? = null,
): LinearLayout {
    val previous = if (childCount > 0) getChildAt(childCount - 1) else null
    val previousTag = previous?.tag as? Pair<*, *>
    val first = previousTag?.first != "setting_row"
    fun groupBackground(top: Boolean, bottom: Boolean) = context.insetRowBackground(top, bottom)
    if (!first && previous != null)
        previous.background = groupBackground(previousTag?.second == true, false)
    val outer =
        context.row().apply {
            minimumHeight = context.dp(52)
            setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(10))
            background = groupBackground(first, true)
            tag = "setting_row" to first
        }
    val labels = context.column()
    labels.addView(context.text(title, 16f, 0xff202128.toInt()))
    if (detail.isNotBlank())
        labels.addView(
            context.text(detail, 12.5f, 0xff61636e.toInt()).apply {
                setPadding(0, context.dp(4), 0, 0)
            }
        )
    outer.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
    if (value.isNotBlank())
        outer.addView(
            context.text(value, 14f, 0xff646778.toInt()).apply {
                maxWidth = context.dp(160)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(context.dp(12), 0, 0, 0)
            }
        )
    if (action != null) {
        outer.addView(
            context.text("›", 23f, 0xffa4a7af.toInt()).apply {
                setPadding(context.dp(10), 0, 0, 0)
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        )
        outer.isClickable = true
        outer.setOnClickListener { action() }
    }
    addView(outer, LinearLayout.LayoutParams(-1, -2))
    return outer
}

fun LinearLayout.toggle(
    title: String,
    checked: Boolean,
    detail: String = "",
    action: (Boolean) -> Unit,
) {
    val r = setting(title, detail)
    r.setPadding(context.dp(16), context.dp(4), context.dp(16), context.dp(4))
    val check =
        IosToggle(context).apply {
            setChecked(checked)
            contentDescription = title
            onCheckedChange = action
        }
    r.addView(
        check,
        LinearLayout.LayoutParams(context.dp(58), context.dp(48)).apply {
            leftMargin = context.dp(10)
        },
    )
    r.setOnClickListener { check.performClick() }
}
