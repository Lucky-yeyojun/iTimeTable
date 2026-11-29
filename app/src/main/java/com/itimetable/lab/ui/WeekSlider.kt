package com.itimetable.lab.ui

import android.content.Context
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import androidx.appcompat.widget.AppCompatSeekBar
import kotlin.math.roundToInt

internal fun Context.weekLabel(week: Int) = tr("第 %1\$d 周").format(week)

/** Native seek semantics with an uninterrupted 5 dp rail and a white capsule thumb. */
internal class WeekSlider(context: Context, private val weeks: Int, selected: Int) :
    AppCompatSeekBar(context) {
    var onWeekChanged: ((Int) -> Unit)? = null
    var onTouchFinished: (() -> Unit)? = null
    val week: Int
        get() = progress + 1

    init {
        max = (weeks - 1).coerceAtLeast(0)
        isEnabled = weeks > 1
        contentDescription = context.tr("周数调节")
        tag = "week_slider"
        background = null
        progressTintList = null
        progressBackgroundTintList = null
        thumbTintList = null
        if (Build.VERSION.SDK_INT >= 24) tickMark = null
        splitTrack = false
        minimumHeight = context.dp(48)
        setPadding(context.dp(25), 0, context.dp(25), 0)
        progressDrawable =
            LayerDrawable(
                    arrayOf(
                        WeekRail(context, false),
                        ColorDrawable(Color.TRANSPARENT),
                        WeekRail(context, true),
                    )
                )
                .apply {
                    setId(0, android.R.id.background)
                    setId(1, android.R.id.secondaryProgress)
                    setId(2, android.R.id.progress)
                }
        progress = (selected - 1).coerceIn(0, max)
        thumb = CapsuleThumb(context)
        thumbOffset = context.dp(25)
        setKeyProgressIncrement(1)
        updateDescription()
        setOnSeekBarChangeListener(
            object : OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    updateDescription()
                    if (fromUser) onWeekChanged?.invoke(week)
                }

                override fun onStartTrackingTouch(bar: SeekBar) {}

                override fun onStopTrackingTouch(bar: SeekBar) {
                    onTouchFinished?.invoke()
                }
            }
        )
    }

    private fun updateDescription() {
        if (Build.VERSION.SDK_INT >= 30) stateDescription = context.weekLabel(week)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo =
            AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                1f,
                weeks.coerceAtLeast(1).toFloat(),
                week.toFloat(),
            )
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (
            Build.VERSION.SDK_INT >= 24 &&
                action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
        ) {
            if (
                !isEnabled ||
                    arguments?.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) !=
                        true
            )
                return false
            progress =
                (arguments
                        .getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)
                        .roundToInt() - 1)
                    .coerceIn(0, max)
            onWeekChanged?.invoke(week)
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }
}

private class WeekRail(private val context: Context, private val selected: Boolean) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rail = RectF()

    override fun draw(canvas: Canvas) {
        val half = context.dp(5) / 2f
        rail.set(
            bounds.left.toFloat(),
            bounds.exactCenterY() - half,
            bounds.right.toFloat(),
            bounds.exactCenterY() + half,
        )
        if (selected) {
            if (level <= 0) return
            rail.right = rail.left + rail.width() * (level / 10000f)
            paint.color = 0xff0786ff.toInt()
        } else paint.color = if (context.darkTheme()) 0x466d7486 else 0x28778091
        canvas.drawRoundRect(rail, half, half, paint)
    }

    override fun onLevelChange(level: Int): Boolean {
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(filter: ColorFilter?) {}

    @Deprecated("Drawable compatibility") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

private class CapsuleThumb(context: Context) : Drawable() {
    private val d = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capsule = RectF()

    override fun getIntrinsicWidth() = (50 * d).roundToInt()

    override fun getIntrinsicHeight() = (40 * d).roundToInt()

    override fun draw(canvas: Canvas) {
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        for (i in 6 downTo 1) {
            val spread = i * d * .65f
            capsule.set(
                x - 19 * d - spread,
                y - 11 * d - spread + 2 * d,
                x + 19 * d + spread,
                y + 11 * d + spread + 2 * d,
            )
            paint.color = Color.argb(3 + (6 - i), 37, 42, 54)
            canvas.drawRoundRect(capsule, 11 * d + spread, 11 * d + spread, paint)
        }
        capsule.set(x - 19 * d, y - 11 * d, x + 19 * d, y + 11 * d)
        paint.color = Color.WHITE
        canvas.drawRoundRect(capsule, 11 * d, 11 * d, paint)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(filter: ColorFilter?) {}

    @Deprecated("Drawable compatibility") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
