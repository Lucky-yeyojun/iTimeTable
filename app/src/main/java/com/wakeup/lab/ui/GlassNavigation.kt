package com.wakeup.lab.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.*
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.wakeup.lab.R
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class GlassTab(
    val label: String,
    val description: String,
    val destination: String,
    val icon: Int,
)

internal val glassTabs =
    listOf(
        GlassTab("课表", "课表导航", "schedule", R.drawable.ic_twotone_class_24),
        GlassTab("导入", "导入课表", "import", R.drawable.ic_twotone_download_24),
        GlassTab("日程", "日程导航", "agenda", R.drawable.ic_twotone_event_note_24),
        GlassTab("设置", "全局设置导航", "settings", R.drawable.ic_outline_settings_24),
    )

internal class GlassTabBar(val owner: MainActivity) :
    GlassPanel(owner, owner.glassScene, 28), Choreographer.FrameCallback {
    private val cells = mutableListOf<LinearLayout>()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private var selected = 0
    private var position = 0f
    private var target = 0f
    private var velocity = 0f
    private var previousFrame = 0L
    private var running = false
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    val visualPosition: Float
        get() = position

    init {
        tag = "liquid_navigation"
        val row =
            owner.row().apply { setPadding(owner.dp(4), owner.dp(4), owner.dp(4), owner.dp(4)) }
        glassTabs.forEachIndexed { index, tab ->
            val cell =
                owner.column().apply {
                    gravity = Gravity.CENTER
                    contentDescription = owner.tr(tab.description)
                    isFocusable = true
                    setOnClickListener {
                        select(index)
                        owner.openGlassTab(tab.destination)
                    }
                }
            cell.addView(
                ImageView(owner).apply { setImageResource(tab.icon) },
                LinearLayout.LayoutParams(owner.dp(21), owner.dp(21)),
            )
            cell.addView(
                owner.text(owner.tr(tab.label), 10f).apply {
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setPadding(0, owner.dp(2), 0, 0)
                }
            )
            cells.add(cell)
            row.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
        }
        addView(row, LayoutParams(-1, -1))
        onToneChanged = { updateInk() }
        updateInk()
    }

    fun select(index: Int, animate: Boolean = true) {
        if (index != selected) selectionTick()
        selected = index
        target = index.toFloat()
        cells.forEachIndexed { i, view -> view.isSelected = i == index }
        updateInk()
        if (!animate || scene.reducedMotion) {
            stopSpring()
            position = index.toFloat()
            invalidate()
        } else startSpring()
    }

    private fun startSpring() {
        if (!running) {
            running = true
            previousFrame = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun updateInk() {
        cells.forEachIndexed { i, cell ->
            val color =
                if (i == if (dragging) position.roundToInt().coerceIn(0, 3) else selected) {
                    if (isDark) 0xfff5f7fc.toInt() else 0xff15191f.toInt()
                } else if (isDark) 0xffe1e5f2.toInt() else 0xff46536b.toInt()
            (cell.getChildAt(0) as ImageView).setColorFilter(color)
            (cell.getChildAt(1) as TextView).apply {
                setTextColor(color)
                setTypeface(null, if (i == selected) Typeface.BOLD else Typeface.NORMAL)
            }
        }
    }

    override fun drawSelection(canvas: Canvas) {
        val inset = owner.dp(4).toFloat()
        val cellWidth = (width - inset * 2) / glassTabs.size
        val stretch = if (scene.reducedMotion) 0f else (abs(velocity) * .003f).coerceAtMost(.13f)
        val cx = inset + (position + .5f) * cellWidth
        val halfWidth = cellWidth * (.5f + stretch) - owner.dp(1)
        fill.color = if (isDark) 0x456c778a else 0x25242d3b
        val bounds = RectF(cx - halfWidth, inset, cx + halfWidth, height - inset)
        canvas.drawRoundRect(bounds, bounds.height() / 2, bounds.height() / 2, fill)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt =
            if (previousFrame == 0L) .016f
            else ((frameTimeNanos - previousFrame) / 1_000_000_000f).coerceIn(.001f, .032f)
        previousFrame = frameTimeNanos
        val acceleration =
            (target - position) * (if (dragging) 410f else 250f) -
                velocity * (if (dragging) 30f else 22f)
        velocity += acceleration * dt
        position += velocity * dt
        if (dragging) updateInk()
        invalidate()
        if (!dragging && abs(selected - position) < .001f && abs(velocity) < .01f) {
            position = selected.toFloat()
            stopSpring()
        } else Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (abs(event.x - downX) > slop && abs(event.x - downX) > abs(event.y - downY)) {
                    dragging = true
                    parent.requestDisallowInterceptTouchEvent(true)
                    startSpring()
                    return true
                }
            }
        }
        return dragging
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(event)
        val candidate =
            ((event.x - owner.dp(4)) / ((width - owner.dp(8)) / 4f) - .5f).coerceIn(0f, 3f)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!scene.reducedMotion) {
                    val before = target.roundToInt()
                    target = candidate
                    if (before != target.roundToInt()) selectionTick()
                    startSpring()
                }
            }
            MotionEvent.ACTION_UP -> {
                dragging = false
                val index = candidate.roundToInt()
                select(index)
                owner.openGlassTab(glassTabs[index].destination)
                parent.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                select(selected)
                parent.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun stopSpring() {
        running = false
        previousFrame = 0L
        velocity = 0f
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        stopSpring()
        super.onDetachedFromWindow()
    }
}

internal fun MainActivity.glassEnabled() = data.settings["liquidGlass"] != "false"

internal fun MainActivity.openGlassTab(destination: String) {
    if (screen == destination) return
    history.clear()
    if (destination != "schedule") history.add("schedule")
    screen = destination
    render()
}

internal fun MainActivity.addGlassHeader(toolbar: MaterialToolbar) {
    toolbar.setBackgroundColor(Color.TRANSPARENT)
    val panel =
        GlassPanel(this, glassScene, 25).apply {
            addView(toolbar, FrameLayout.LayoutParams(-1, -1))
            onToneChanged = { dark ->
                val color = if (dark) 0xfff0f3ff.toInt() else 0xff25334c.toInt()
                toolbar.setTitleTextColor(color)
                toolbar.navigationIcon?.setTint(color)
            }
        }
    glassScene.chrome.addView(
        panel,
        FrameLayout.LayoutParams(-1, dp(50), Gravity.TOP).apply {
            setMargins(dp(24), dp(8), dp(24), 0)
        },
    )
}

internal fun MainActivity.showGlassScheduleHeader() {
    val panel = GlassPanel(this, glassScene, 29).apply { tag = "schedule_floating_header" }
    val row = row().apply { setPadding(dp(16), dp(4), dp(6), dp(4)) }
    val labels =
        column().apply {
            contentDescription = "选择周数"
            setOnClickListener { showWeekPicker() }
        }
    val date =
        text(
                scheduleDate().format(DateTimeFormatter.ofPattern("M月d日")),
                18f,
                0xff25334c.toInt(),
                true,
            )
            .apply {
                includeFontPadding = false
                tag = "schedule_header_date"
            }
    val subtitle =
        text("第 $selectedWeek 周  ·  ${scheduleDateStatus()}  ⌄", 10.5f, 0xff69768d.toInt()).apply {
            tag = "schedule_header_week"
            includeFontPadding = false
            setPadding(0, dp(3), 0, 0)
        }
    labels.addView(date)
    labels.addView(subtitle)
    row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
    val share =
        icon(R.drawable.ic_outline_share1_24, "分享课表") {}
            .apply {
                background = null
                setOnClickListener { showExportMenu(this) }
            }
    val more =
        icon(R.drawable.ic_outline_more_vert_24, "更多") { showMore() }.apply { background = null }
    share.setPadding(dp(9), dp(11), dp(9), dp(11))
    more.setPadding(dp(9), dp(11), dp(9), dp(11))
    row.addView(share, LinearLayout.LayoutParams(dp(38), dp(44)))
    row.addView(more, LinearLayout.LayoutParams(dp(38), dp(44)))
    panel.addView(row, FrameLayout.LayoutParams(-1, -1))
    panel.onToneChanged = { dark ->
        val ink = if (dark) 0xfff0f3ff.toInt() else 0xff25334c.toInt()
        date.setTextColor(ink)
        subtitle.setTextColor(if (dark) 0xffc4cde1.toInt() else 0xff69768d.toInt())
        share.setColorFilter(ink)
        more.setColorFilter(ink)
    }
    share.setColorFilter(if (darkTheme()) Color.WHITE else 0xff25334c.toInt())
    more.setColorFilter(if (darkTheme()) Color.WHITE else 0xff25334c.toInt())
    glassScene.chrome.addView(
        panel,
        FrameLayout.LayoutParams(-1, dp(58), Gravity.TOP).apply {
            setMargins(dp(30), dp(8), dp(30), 0)
        },
    )
}

internal fun MainActivity.updateGlassDock() {
    val index = glassTabs.indexOfFirst { it.destination == screen }
    if (!glassEnabled() || index < 0) return
    val scene = glassScene
    if (scene.tabs == null) {
        scene.tabs = GlassTabBar(this)
        scene.dock.addView(
            scene.tabs,
            FrameLayout.LayoutParams(-1, dp(56), Gravity.BOTTOM).apply {
                setMargins(dp(16), 0, dp(84), dp(16))
            },
        )
        val add = GlassPanel(this, scene, 28)
        val button =
            icon(R.drawable.ic_outline_add_24, "添加课程") { newCourse() }
                .apply {
                    background = null
                    setPadding(dp(16), dp(16), dp(16), dp(16))
                    setColorFilter(if (darkTheme()) 0xffa9c4ff.toInt() else 0xff345dd5.toInt())
                }
        add.onToneChanged = { dark ->
            button.setColorFilter(if (dark) 0xffa9c4ff.toInt() else 0xff345dd5.toInt())
        }
        add.addView(button, FrameLayout.LayoutParams(-1, -1))
        scene.dock.addView(
            add,
            FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(16)
                bottomMargin = dp(16)
            },
        )
    }
    scene.tabs?.select(index, animate = scene.dock.visibility == View.VISIBLE || scene.frames > 1)
    scene.dock.visibility = View.VISIBLE
}

/** A single material surface; its content uses ordinary readable controls. */
internal fun MainActivity.applyGlassSheet(
    sheet: BottomSheetDialog,
    body: View,
    cornerDp: Int = 32,
) {
    if (!glassEnabled()) {
        sheet.setContentView(body)
        return
    }
    val panel =
        GlassPanel(this, glassScene, cornerDp).apply {
            adaptsToBackdrop = false
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
    sheet.setContentView(panel)
    sheet.setOnShowListener {
        val container =
            sheet.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
        container?.setBackgroundColor(Color.TRANSPARENT)
        sheet.window?.setDimAmount(.16f)
    }
}

internal fun MainActivity.showGlassMenu(
    anchor: View,
    labels: List<String>,
    onSelect: (Int) -> Unit,
) {
    val panel = GlassPanel(this, glassScene, 26).apply { adaptsToBackdrop = false }
    val body = column().apply { setPadding(dp(7), dp(7), dp(7), dp(7)) }
    val popup =
        PopupWindow(panel, dp(246), -2, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation = dp(12).toFloat()
        }
    labels.forEachIndexed { index, label ->
        body.addView(
            text(tr(label), 15f, 0xff202128.toInt()).apply {
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(50)
                setPadding(dp(17), dp(10), dp(17), dp(10))
                isFocusable = true
                setOnClickListener {
                    popup.dismiss()
                    onSelect(index)
                }
            },
            LinearLayout.LayoutParams(-1, -2),
        )
    }
    panel.addView(body, FrameLayout.LayoutParams(-1, -2))
    popup.showAsDropDown(anchor, 0, dp(8), Gravity.END)
}
