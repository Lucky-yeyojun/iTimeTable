package com.itimetable.lab.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.*
import androidx.core.graphics.ColorUtils
import com.itimetable.lab.R
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import java.time.LocalDate
import kotlin.math.*

class ScheduleView(
    context: Context,
    val data: Snapshot,
    val week: Int,
    val onCourse: (List<FullCourse>) -> Unit,
    val onSlot: (Int, Int) -> Unit,
    val onWeek: (Int) -> Unit,
    val floatingChrome: Boolean = false,
    val selectedDate: LocalDate? = null,
    val onDate: ((LocalDate) -> Unit)? = null,
    val onCreate: ((GridSelection) -> Unit)? = null,
    val onWeekPreview: ((Int?) -> Unit)? = null,
    val interactionEnabled: Boolean = true,
) : FrameLayout(context) {
    private val style: Style = data.style
    private val days =
        (if (style.sundayFirst) listOf(7, 1, 2, 3, 4, 5, 6)
            else List(7) { (Rules.date(data.table.startDate).dayOfWeek.value - 1 + it) % 7 + 1 })
            .filter { it != 6 || style.showSat }
            .filter { it != 7 || style.showSun }
    private val allSessions = (data.courses + AgendaProjection.courses(data,week)).flatMap { c -> c.sessions.map { c to it.meeting } }
    private val sessions =
        allSessions.filter {
            it.second.day in days && ScheduleDisplay.visible(it.second, week, style)
        }
    private val baseRows: Int =
        ScheduleDisplay.rows(
                data.table.nodes,
                data.times,
                allSessions.map { it.second },
                week,
                style,
            )
            .size
    private var rows: Int = baseRows
    private val left = context.dp(34)
    private val header = context.dp(50)
    private val rowHeight: Int = context.dp(style.itemHeight + 2)
    internal val scroll =
        InsetScrollView(context)

    private val grid = FrameLayout(context)
    private val columns = mutableListOf<FrameLayout>()
    private val periods = mutableListOf<View>()
    private var cellWidth = 1f
    private var builtWidth = 0
    private val plus =
        android.widget.ImageView(context).apply {
            setImageResource(com.itimetable.lab.R.drawable.ic_outline_add_24)
            imageTintList=android.content.res.ColorStateList.valueOf(Color.WHITE)
            scaleType=android.widget.ImageView.ScaleType.CENTER
            background = rounded(0xcfff2d65.toInt(), context.dp(7).toFloat())
            contentDescription = "创建选中课程"
            elevation = context.dp(3).toFloat()
            setOnClickListener { finishCreation() }
        }
    private val handle =
        context.text("↑\n↓", 12f, 0xff62646d.toInt(), true).apply {
            gravity = android.view.Gravity.CENTER
            includeFontPadding = false
            contentDescription = "拖拽课程跨度"
            background = rounded(Color.WHITE, context.dp(12).toFloat())
            elevation = context.dp(5).toFloat()
        }
    var creation: GridSelection? = null
        private set

    var resizing = false
        private set

    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var paging = false
    private var pageDelta = 0f
    private var neighbor: ScheduleView? = null
    private var neighborWeek = 0
    private var preview: Int? = null
    private var settling: ValueAnimator? = null
    private val reduced
        get() = (context as? MainActivity)?.glassScene?.reducedMotion == true

    init {
        tag = "schedule_view"
        clipChildren = false
        scroll.isFillViewport = true
        scroll.tag = "page_scroll"
        scroll.isVerticalScrollBarEnabled = false
        if (floatingChrome) {
            scroll.setPadding(0, context.dp(76), 0, context.dp(90))
            scroll.clipToPadding = false
        }
        grid.tag = "schedule_grid"
        grid.clipChildren = false
        scroll.addView(grid, FrameLayout.LayoutParams(-1, header + rows * rowHeight))
        addView(scroll, LayoutParams(-1, -1))
        var anchor: GridSelection? = null
        var initialY = 0f
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    anchor = creation
                    initialY = event.rawY
                    resizing = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    scroll.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE ->
                    anchor?.let { original ->
                        val next =
                            GridSelectionRules.resize(
                                original,
                                ((event.rawY - initialY) / rowHeight).roundToInt(),
                                data.table.nodes,
                                sessions.map { it.second },
                            )
                        if (next != creation) {
                            creation = next
                            handle.selectionTick()
                            showCreation(false)
                        }
                    }
                MotionEvent.ACTION_UP -> {
                    resizing = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    scroll.requestDisallowInterceptTouchEvent(false)
                    finishCreation()
                }
                MotionEvent.ACTION_CANCEL -> {
                    resizing = false
                    creation = anchor
                    showCreation(false)
                    parent?.requestDisallowInterceptTouchEvent(false)
                    scroll.requestDisallowInterceptTouchEvent(false)
                }
            }
            true
        }
        // A posted callback can run before the first layout on physical devices. In that
        // case width was zero and the grid was never built. Also rebuild after rotation.
        grid.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right > left && (builtWidth == 0 || right - left != oldRight - oldLeft)) buildGrid()
        }
    }

    private fun buildGrid() {
        if (grid.width <= 0 || builtWidth == grid.width) return
        builtWidth = grid.width
        grid.removeAllViews()
        columns.clear()
        periods.clear()
        cellWidth = (grid.width - left - context.dp(2)).toFloat() / days.size
        if (style.showGrid)
            grid.addView(
                object : View(context) {
                    private val paint =
                        android.graphics.Paint().apply {
                            color =
                                ColorUtils.setAlphaComponent(this@ScheduleView.style.textColor, 35)
                            strokeWidth = 1f
                        }

                    override fun onDraw(canvas: android.graphics.Canvas) {
                        for (n in 1 until rows) canvas.drawLine(
                            left.toFloat(),
                            (header + n * rowHeight).toFloat(),
                            width.toFloat(),
                            (header + n * rowHeight).toFloat(),
                            paint,
                        )
                        for (i in 0..days.size) canvas.drawLine(
                            left + i * cellWidth,
                            header.toFloat(),
                            left + i * cellWidth,
                            (header + rows * rowHeight).toFloat(),
                            paint,
                        )
                    }
                },
                LayoutParams(-1, -1),
            )
        val start = Rules.weekStart(data.table.startDate, week)
        val dateConfirmed = data.importBatches.none { !it.mondayConfirmed }
        grid.addView(
            context.text(if (dateConfirmed) "${start.monthValue}\n月" else "日\n期", 12f, style.textColor, true).apply {
                gravity = android.view.Gravity.CENTER
                setOnClickListener { clearCreation() }
            },
            LayoutParams(left, header),
        )
        days.forEachIndexed { index, day ->
            val date = Rules.courseDate(data.table.startDate, week, day)
            val today = dateConfirmed && date == LocalDate.now()
            val selected = dateConfirmed && date == selectedDate
            val muted = ColorUtils.setAlphaComponent(context.ink(style.textColor), 155)
            val title =
                context.column().apply {
                    gravity = android.view.Gravity.CENTER
                    tag = "date_header_$date"
                    isSelected = selected
                    contentDescription = "$date，周${Rules.dayNames[day-1]}"
                    if (dateConfirmed && interactionEnabled && onDate != null)
                        setOnClickListener {
                            clearCreation()
                            onDate.invoke(date)
                        }
                }
            title.addView(
                context
                    .text(
                        Rules.dayNames[day - 1],
                        style.headerTextSize.toFloat(),
                        if (selected) IOS_ACCENT else if (today) style.textColor else muted,
                        today || selected,
                    )
                    .apply {
                        gravity = android.view.Gravity.CENTER
                        includeFontPadding = false
                    },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(4) },
            )
            title.addView(
                context
                    .text(
                        if (dateConfirmed) date.dayOfMonth.toString() else "—",
                        style.headerTextSize.toFloat(),
                        if (selected) IOS_ACCENT else if (today) Color.WHITE else muted,
                    )
                    .apply {
                        gravity = android.view.Gravity.CENTER
                        includeFontPadding = false
                        tag = "day_number_$date"
                        fontFeatureSettings = "tnum"
                        if (today || selected)
                            background =
                                rounded(
                                    if (selected) {
                                        if (context.darkTheme()) 0xff653044.toInt()
                                        else 0xffffe0e9.toInt()
                                    } else if (context.darkTheme()) 0xff626b7c.toInt()
                                    else 0xff343941.toInt(),
                                    context.dp(4).toFloat(),
                                )
                    },
                LinearLayout.LayoutParams(context.dp(22), context.dp(22)),
            )
            grid.addView(
                title,
                LayoutParams(cellWidth.toInt() - context.dp(2), header - context.dp(2)).apply {
                    leftMargin = left + (index * cellWidth).toInt()
                    topMargin = context.dp(1)
                },
            )
        }
        for (node in 1..data.table.nodes) {
            val label =
                context.column().apply {
                    gravity = android.view.Gravity.CENTER
                    contentDescription = "第${node}节"
                    tag = "period_$node"
                    setOnClickListener { clearCreation() }
                }
            label.addView(
                context.text(node.toString(), 15.5f, style.textColor).apply {
                    gravity = android.view.Gravity.CENTER
                    includeFontPadding = false
                    typeface =
                        android.graphics.Typeface.create(
                            "sans-serif-medium",
                            android.graphics.Typeface.NORMAL,
                        )
                }
            )
            if (style.showTimeBar)
                for (clock in
                    listOf(
                        data.times.getOrNull(node - 1)?.first.orEmpty(),
                        data.times.getOrNull(node - 1)?.second.orEmpty(),
                    )) label.addView(
                    context
                        .text(
                            clock,
                            9.5f,
                            ColorUtils.setAlphaComponent(context.ink(style.textColor), 165),
                        )
                        .apply {
                            gravity = android.view.Gravity.CENTER
                            includeFontPadding = false
                            fontFeatureSettings = "tnum"
                        }
                )
            periods.add(label)
            grid.addView(
                label,
                LayoutParams(left, rowHeight - context.dp(2)).apply {
                    topMargin = header + (node - 1) * rowHeight
                },
            )
        }
        days.forEachIndexed { index, day ->
            val column = FrameLayout(context).apply { tag = "day_column_$day" }
            if (interactionEnabled) {
                var x = 0f
                var y = 0f
                var handled = false
                var cancelled = false
                var hadSelection = false
                val longPress = Runnable {
                    if (!cancelled && !handled && !hadSelection) {
                        val node = (y / rowHeight).toInt() + 1
                        if (node in 1..rows && !GridSelectionRules.occupied(day, node, sessions.map { it.second })) {
                            creation = GridSelection(day, node, node)
                            showCreation(true)
                            column.selectionTick()
                            handled = true
                        }
                    }
                }
                column.setOnTouchListener { _, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            x = event.x
                            y = event.y
                            handled = false
                            cancelled = false
                            hadSelection = creation != null
                            column.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (abs(event.x - x) > ViewConfiguration.get(context).scaledTouchSlop ||
                                abs(event.y - y) > ViewConfiguration.get(context).scaledTouchSlop) {
                                cancelled = true
                                column.removeCallbacks(longPress)
                            }
                        }
                        MotionEvent.ACTION_UP -> {
                            column.removeCallbacks(longPress)
                            if (!handled && !cancelled) {
                                if (hadSelection) clearCreation()
                                else {
                                    val node = (y / rowHeight).toInt() + 1
                                    if (node in 1..rows && !GridSelectionRules.occupied(day, node, sessions.map { it.second })) {
                                        creation = GridSelection(day, node, node)
                                        showCreation(true)
                                        column.selectionTick()
                                    } else clearCreation()
                                }
                            }
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            cancelled = true
                            column.removeCallbacks(longPress)
                        }
                    }
                    true
                }
            }
            columns.add(column)
            grid.addView(
                column,
                LayoutParams(cellWidth.toInt(), rowHeight * rows).apply {
                    leftMargin = left + (index * cellWidth).toInt()
                    topMargin = header
                },
            )
            val daySessions = sessions.filter { it.second.day == day }
            val placed = mutableListOf<Meeting>()
            daySessions
                .sortedWith(
                    compareBy<Pair<FullCourse, Meeting>> { !Rules.active(it.second, week) }
                        .thenByDescending { it.second.level }
                        .thenByDescending { it.first.course.id }
                )
                .forEach { (course, m) ->
                    if (
                        placed.any {
                            it.startNode < m.startNode + m.step &&
                                m.startNode < it.startNode + it.step
                        }
                    )
                        return@forEach
                    placed.add(m)
                    val active = Rules.active(m, week)
                    val overlap =
                        daySessions
                            .filter { (_, v) ->
                                v.startNode < m.startNode + m.step &&
                                    m.startNode < v.startNode + v.step
                            }
                            .map { it.first }
                            .distinctBy { it.course.id }
                    val headline =
                        buildList {
                                if (!active) add("[非本周]")
                                if (style.showTime) {
                                    val t =
                                        if (m.ownTime) m.startTime
                                        else data.times.getOrNull(m.startNode - 1)?.first.orEmpty()
                                    if (t.isNotBlank()) add(t)
                                }
                                add(course.course.name)
                            }
                            .joinToString("\n")
                    val detail =
                        buildList {
                                if (style.showLocation && m.room.isNotBlank()) add("@${m.room}")
                                if (style.showTeacher && m.teacher.isNotBlank()) add(m.teacher)
                            }
                            .joinToString("\n")
                    val color =
                        runCatching { Color.parseColor(course.course.color) }
                            .getOrDefault(IOS_ACCENT)
                    val tile =
                        CourseTile(context, headline, detail, style).apply {
                            setTextColor(
                                if (style.textColorCompose)
                                    ColorUtils.compositeColors(style.courseTextColor, color)
                                else style.courseTextColor
                            )
                            setPadding(context.dp(3), context.dp(4), context.dp(3), context.dp(4))
                            background =
                                android.graphics.drawable.GradientDrawable().apply {
                                    setColor(
                                        (color and 0xffffff) or
                                            ((style.itemAlpha * 255 / 100) shl 24)
                                    )
                                    cornerRadius = context.dp(style.radius).toFloat()
                                    val stroke =
                                        if (style.strokeColorCompose)
                                            (color and 0xffffff) or
                                                (Color.alpha(style.strokeColor) shl 24)
                                        else style.strokeColor
                                    if (style.useDottedLine)
                                        setStroke(context.dp(2), stroke, 8f, 8f)
                                    else setStroke(context.dp(2), stroke)
                                }
                            alpha = if (active) 1f else style.otherWeekCourseAlpha / 100f
                            contentDescription =
                                "${course.course.name}，周${Rules.dayNames[day-1]}，第${m.startNode}至${m.startNode+m.step-1}节，${Rules.weekText(m)}"
                            if (interactionEnabled)
                                setOnClickListener {
                                    clearCreation()
                                    onCourse(overlap)
                                }
                        }
                    column.addView(
                        tile,
                        LayoutParams(
                                cellWidth.toInt() - context.dp(2),
                                rowHeight * m.step - context.dp(2),
                            )
                            .apply { topMargin = (m.startNode - 1) * rowHeight },
                    )
                }
        }
        grid.addView(plus, LayoutParams(1, 1))
        grid.addView(handle, LayoutParams(context.dp(18), context.dp(46)))
        plus.visibility = GONE
        handle.visibility = GONE
        updateExtent()
        if (sessions.isEmpty()) {
            val empty = context.column().apply { gravity = android.view.Gravity.CENTER }
            val customEmptyImage = data.settings["emptyImage"]?.takeIf { it.isNotBlank() }
            if (data.settings["showEmpty"] == "true" && customEmptyImage != null)
                empty.addView(
                    ImageView(context).apply {
                        runCatching { setImageURI(android.net.Uri.parse(customEmptyImage)) }
                        contentDescription = "自定义空课表图片"
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    },
                    LinearLayout.LayoutParams(-1, context.dp(180)),
                )
            empty.addView(
                context.text("本周没有课程哦", 14f, style.textColor).apply {
                    gravity = android.view.Gravity.CENTER
                }
            )
            addView(
                empty,
                LayoutParams(-1, -2, android.view.Gravity.CENTER).apply {
                    leftMargin = left + context.dp(30)
                    rightMargin = context.dp(30)
                },
            )
        }
    }

    private fun updateExtent() {
        rows = max(baseRows, creation?.end ?: 0)
        val h =
            header +
                rows * rowHeight +
                if (data.settings["bottomSpace"] == "true") context.dp(200) else 0
        grid.minimumHeight = h
        grid.layoutParams.height = h
        grid.requestLayout()
        periods.forEachIndexed { i, v -> v.visibility = if (i < rows) VISIBLE else GONE }
        columns.forEach {
            it.layoutParams.height = rows * rowHeight
            it.requestLayout()
        }
    }

    private fun showCreation(animated: Boolean) {
        val value = creation ?: return clearCreation()
        updateExtent()
        val index = days.indexOf(value.day)
        val hw = context.dp(18)
        val gap = context.dp(3)
        val wasVisible = plus.visibility == VISIBLE
        val w = cellWidth.toInt() - context.dp(2)
        plus.layoutParams.width = w
        plus.layoutParams.height = value.span * rowHeight - context.dp(2)
        plus.requestLayout()
        plus.visibility = VISIBLE
        handle.visibility = VISIBLE
        val handleHeight = minOf(context.dp(46), value.span * rowHeight - context.dp(2))
        handle.layoutParams.height = handleHeight
        handle.requestLayout()
        val x = left + index * cellWidth
        val y = (header + (value.start - 1) * rowHeight).toFloat()
        fun move(v: View, tx: Float, ty: Float) {
            v.animate().cancel()
            if (animated && wasVisible && !reduced)
                v.animate()
                    .x(tx)
                    .y(ty)
                    .setDuration(180)
                    .setInterpolator(OvershootInterpolator(.6f))
                    .start()
            else {
                v.x = tx
                v.y = ty
            }
        }
        move(plus, x, y)
        move(handle, if (index == days.lastIndex) x - hw - gap else x + w + gap, y + (value.span * rowHeight - handleHeight) / 2f)
        plus.contentDescription =
            "创建选中课程 周${Rules.dayNames[value.day-1]} 第${value.start}至${value.end}节"
        handle.contentDescription =
            "拖拽课程跨度 周${Rules.dayNames[value.day-1]} 第${value.start}至${value.end}节"
    }

    fun clearCreation() {
        creation = null
        resizing = false
        plus.animate().cancel()
        handle.animate().cancel()
        plus.visibility = GONE
        handle.visibility = GONE
        updateExtent()
    }

    private fun finishCreation() {
        val value = creation ?: return
        plus.actionTick()
        clearCreation()
        if (onCreate != null) onCreate.invoke(value) else onSlot(value.day, value.start)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (!interactionEnabled || resizing) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downTime = event.eventTime
                paging = false
                val gy = event.y + scroll.scrollY - scroll.paddingTop
                if (event.x < left || gy < header || gy > header + rows * rowHeight) clearCreation()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (
                    abs(dx) > ViewConfiguration.get(context).scaledTouchSlop * 1.4f &&
                        abs(dx) > abs(dy) * 1.15f
                ) {
                    paging = true
                    clearCreation()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return paging
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!paging) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> movePage(event.x - downX)
            MotionEvent.ACTION_UP -> {
                val velocity =
                    (event.x - downX) * 1000f / (event.eventTime - downTime).coerceAtLeast(1)
                val commit = abs(pageDelta) > width * .23f || abs(velocity) > context.dp(650)
                finishPage(commit)
            }
            MotionEvent.ACTION_CANCEL -> finishPage(false)
        }
        return true
    }

    private fun movePage(delta: Float) {
        pageDelta = delta
        val target = week + if (delta < 0) 1 else -1
        val valid = target in 1..data.table.maxWeek
        if (valid && target != neighborWeek && !reduced) {
            neighbor?.let { removeView(it) }
            neighborWeek = target
            neighbor =
                ScheduleView(
                        context,
                        data,
                        target,
                        {},
                        { _, _ -> },
                        {},
                        floatingChrome,
                        selectedDate,
                        interactionEnabled = false,
                    )
                    .also {
                        addView(it, LayoutParams(-1, -1))
                        it.post { it.scroll.scrollTo(0, scroll.scrollY) }
                    }
        }
        val offset = if (valid) delta.coerceIn(-width.toFloat(), width.toFloat()) else delta * .16f
        if (!reduced) {
            scroll.translationX = offset
            neighbor?.translationX = offset + if (delta < 0) width else -width
        }
        val next = if (valid && abs(delta) > width * .5f) target else null
        if (next != preview) {
            preview = next
            onWeekPreview?.invoke(next)
            if (next != null) selectionTick()
        }
    }

    private fun finishPage(commit: Boolean) {
        val target = week + if (pageDelta < 0) 1 else -1
        val apply = commit && target in 1..data.table.maxWeek
        paging = false
        parent?.requestDisallowInterceptTouchEvent(false)
        if (apply && preview != target) selectionTick()
        val finish = {
            neighbor?.let { removeView(it) }
            neighbor = null
            neighborWeek = 0
            scroll.translationX = 0f
            onWeekPreview?.invoke(null)
            if (apply) onWeek(target)
        }
        if (reduced) {
            finish()
            return
        }
        val end = if (apply) if (pageDelta < 0) -width.toFloat() else width.toFloat() else 0f
        settling?.cancel()
        settling =
            ValueAnimator.ofFloat(scroll.translationX, end).apply {
                duration = 220
                interpolator = DecelerateInterpolator(1.5f)
                addUpdateListener {
                    val x = it.animatedValue as Float
                    scroll.translationX = x
                    neighbor?.translationX = x + if (pageDelta < 0) width else -width
                }
                addListener(
                    object : android.animation.AnimatorListenerAdapter() {
                        private var cancelled = false

                        override fun onAnimationCancel(animation: android.animation.Animator) {
                            cancelled = true
                        }

                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            if (!cancelled && isAttachedToWindow) finish()
                        }
                    }
                )
                start()
            }
    }

    override fun onDetachedFromWindow() {
        settling?.cancel()
        plus.animate().cancel()
        handle.animate().cancel()
        super.onDetachedFromWindow()
    }
}
