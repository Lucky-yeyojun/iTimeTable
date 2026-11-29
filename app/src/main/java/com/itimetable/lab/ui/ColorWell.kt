package com.itimetable.lab.ui

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.itimetable.lab.domain.Transfer

internal class ColorWell(context: Context, var color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rainbow =
        intArrayOf(
            0xffff3b30.toInt(),
            0xffffcc00.toInt(),
            0xff34c759.toInt(),
            0xff32ade6.toInt(),
            0xff5856d6.toInt(),
            0xffaf52de.toInt(),
            0xffff2d55.toInt(),
            0xffff3b30.toInt(),
        )

    init {
        isFocusable = true
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val r = minOf(width, height) * .39f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density * 2.6f
        paint.shader = SweepGradient(x, y, rainbow, null)
        canvas.drawCircle(x, y, r, paint)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(x, y, r - resources.displayMetrics.density * 4.5f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = 0x18000000
        canvas.drawCircle(x, y, r - resources.displayMetrics.density * 4.5f, paint)
        paint.style = Paint.Style.FILL
    }
}

private class SaturationBoard(context: Context, val hsv: FloatArray, val change: () -> Unit) :
    View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        paint.shader =
            LinearGradient(
                0f,
                0f,
                width.toFloat(),
                0f,
                Color.WHITE,
                Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f)),
                Shader.TileMode.CLAMP,
            )
        canvas.drawRoundRect(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            context.dp(14).toFloat(),
            context.dp(14).toFloat(),
            paint,
        )
        paint.shader =
            LinearGradient(
                0f,
                0f,
                0f,
                height.toFloat(),
                Color.TRANSPARENT,
                Color.BLACK,
                Shader.TileMode.CLAMP,
            )
        canvas.drawRoundRect(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            context.dp(14).toFloat(),
            context.dp(14).toFloat(),
            paint,
        )
        paint.shader = null
        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dp(2).toFloat()
        canvas.drawCircle(
            (hsv[1] * width).coerceIn(context.dp(8).toFloat(), width - context.dp(8).toFloat()),
            ((1 - hsv[2]) * height).coerceIn(
                context.dp(8).toFloat(),
                height - context.dp(8).toFloat(),
            ),
            context.dp(6).toFloat(),
            paint,
        )
        paint.style = Paint.Style.FILL
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (
            e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE
        ) {
            parent.requestDisallowInterceptTouchEvent(true)
            hsv[1] = (e.x / width).coerceIn(0f, 1f)
            hsv[2] = (1 - e.y / height).coerceIn(0f, 1f)
            change()
            invalidate()
            return true
        }
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            parent.requestDisallowInterceptTouchEvent(false)
            performClick()
            return true
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

internal fun LinearLayout.colorSetting(title: String, color: Int, action: (Int) -> Unit) {
    val owner = context as MainActivity
    val row = setting(title)
    row.setPadding(context.dp(16), context.dp(6), context.dp(16), context.dp(6))
    val well =
        ColorWell(context, color).apply {
            contentDescription = title + "颜色选择器"
            setOnClickListener {
                owner.showColorPicker(title, this.color) { chosen ->
                    this.color = chosen
                    invalidate()
                    action(chosen)
                }
            }
        }
    row.addView(
        well,
        LinearLayout.LayoutParams(context.dp(42), context.dp(42)).apply {
            leftMargin = context.dp(12)
        },
    )
    row.setOnClickListener { well.performClick() }
}

internal fun MainActivity.showColorPicker(title: String, initial: Int, onColor: (Int) -> Unit) {
    val sheet = GuardedBottomSheetDialog(this)
    val body = column().apply { setPadding(dp(20), dp(18), dp(20), dp(24)) }
    val heading = row()
    heading.addView(
        text(title, 19f, 0xff202128.toInt(), true),
        LinearLayout.LayoutParams(0, -2, 1f),
    )
    var selected = initial
    val hsv = FloatArray(3)
    Color.colorToHSV(initial, hsv)
    val preview = ColorWell(this, initial)
    heading.addView(preview, LinearLayout.LayoutParams(dp(44), dp(44)))
    body.addView(heading)
    val edit =
        EditText(this).apply {
            contentDescription = "颜色十六进制"
            textSize = 14f
            setSingleLine()
            setText("#%08X".format(initial))
        }
    lateinit var board: SaturationBoard
    fun update() {
        selected = Color.HSVToColor(Color.alpha(initial), hsv)
        preview.color = selected
        preview.invalidate()
        edit.setText("#%08X".format(selected))
    }
    board = SaturationBoard(this, hsv) { update() }.apply { contentDescription = "颜色饱和度和亮度" }
    body.addView(board, LinearLayout.LayoutParams(-1, dp(140)).apply { topMargin = dp(12) })
    val hue =
        SeekBar(this).apply {
            max = 360
            progress = hsv[0].toInt()
            contentDescription = "色相"
            progressDrawable =
                GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(
                            Color.RED,
                            Color.YELLOW,
                            Color.GREEN,
                            Color.CYAN,
                            Color.BLUE,
                            Color.MAGENTA,
                            Color.RED,
                        ),
                    )
                    .apply {
                        cornerRadius = dp(8).toFloat()
                        setSize(dp(240), dp(12))
                    }
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, p: Int, from: Boolean) {
                        if (from) {
                            hsv[0] = p.toFloat()
                            update()
                            board.invalidate()
                        }
                    }

                    override fun onStartTrackingTouch(bar: SeekBar) {}

                    override fun onStopTrackingTouch(bar: SeekBar) {}
                }
            )
        }
    body.addView(hue, LinearLayout.LayoutParams(-1, dp(40)))
    val swatches = GridLayout(this).apply { columnCount = 8 }
    (listOf("#FFFFFF", "#000000", "#FF2D65", "#7A8DDB") + Transfer.palette.take(12)).forEach { hex
        ->
        val color = Color.parseColor(hex)
        swatches.addView(
            View(this).apply {
                background = rounded(color, dp(8).toFloat())
                contentDescription = "颜色 $hex"
                setOnClickListener {
                    selected = color
                    Color.colorToHSV(color, hsv)
                    hue.progress = hsv[0].toInt()
                    preview.color = color
                    preview.invalidate()
                    board.invalidate()
                    edit.setText(hex)
                }
            },
            GridLayout.LayoutParams().apply {
                width = dp(29)
                height = dp(29)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            },
        )
    }
    body.addView(swatches)
    body.addView(edit, LinearLayout.LayoutParams(-1, dp(44)))
    val actions = row()
    actions.addView(
        text("取消", 15f, 0xff202128.toInt()).apply {
            gravity = Gravity.CENTER
            background =
                rounded(
                    if (darkTheme()) 0xff393c48.toInt() else 0xffeeeff4.toInt(),
                    dp(15).toFloat(),
                )
            setOnClickListener { sheet.dismiss() }
        },
        LinearLayout.LayoutParams(0, dp(46), 1f),
    )
    actions.addView(
        text("确定颜色", 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(IOS_ACCENT, dp(15).toFloat())
            setOnClickListener {
                runCatching { Color.parseColor(edit.text.toString().trim()) }
                    .onSuccess {
                        sheet.dismiss()
                        onColor(it)
                    }
                    .onFailure { edit.error = "请输入 #RRGGBB 或 #AARRGGBB" }
            }
        },
        LinearLayout.LayoutParams(0, dp(46), 1f).apply { leftMargin = dp(10) },
    )
    body.addView(actions)
    applyGlassSheet(sheet, body)
    sheet.show()
    sheet.behavior.state =
        com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
}
