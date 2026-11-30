package com.itimetable.lab.ui

import android.content.Context
import android.view.*
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlin.math.abs

/** The content owns scrolling; sheet dragging is an explicit, guarded gesture. */
internal class GuardedBottomSheetDialog(context: Context) : BottomSheetDialog(context) {
    var hasUnsavedChanges: () -> Boolean = { false }
    var trackInputChanges = true
    private var originalInputs: List<String>? = null

    private fun inputState(): List<String> {
        val values = mutableListOf<String>()
        fun visit(view: View) {
            when (view) {
                is EditText -> values.add("text:${view.text}")
                is IosWheel -> values.add("wheel:${view.label}:${view.value}")
                is android.widget.SeekBar -> values.add("slider:${view.progress}")
                is android.widget.Checkable -> values.add("checked:${view.isChecked}")
                is ColorWell -> values.add("color:${view.color}")
                is android.widget.TextView ->
                    if (view.contentDescription?.toString()?.endsWith("日期选择") == true)
                        values.add("date:${view.text}")
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        card?.let { visit(it) }
        return values
    }

    private fun isDirty() =
        hasUnsavedChanges() ||
            (trackInputChanges && originalInputs?.let { it != inputState() } == true)

    private var startX = 0f
    private var startY = 0f
    private var pulling = false
    private var blocked = false
    private var confirming = false
    private var scrollOwner: View? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val card
        get() = findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)

    private val limit
        get() = context.resources.displayMetrics.density * 60f

    private var confirmation: androidx.appcompat.app.AlertDialog? = null
    private var backCallback: android.window.OnBackInvokedCallback? = null
    private val hitLocation = IntArray(2)

    private fun backRequest() {
        val decor = window?.decorView
        if (
            decor != null &&
                androidx.core.view.ViewCompat.getRootWindowInsets(decor)
                    ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
        )
            context
                .getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                .hideSoftInputFromWindow(decor.windowToken, 0)
        else requestUserDismiss()
    }

    override fun onStart() {
        super.onStart()
        behavior.isDraggable = false
        fun contentOnly(view: View) {
            if (view is android.widget.ScrollView) {
                view.isNestedScrollingEnabled = false
                view.overScrollMode = View.OVER_SCROLL_NEVER
            }
            if (view is ViewGroup)
                for (i in 0 until view.childCount) contentOnly(view.getChildAt(i))
        }
        card?.let { contentOnly(it) }
        if (originalInputs == null) originalInputs = inputState()
        setOnKeyListener { _, key, event ->
            if (key == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) backRequest()
                true
            } else false
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val callback = android.window.OnBackInvokedCallback { backRequest() }
            backCallback = callback
            window
                ?.onBackInvokedDispatcher
                ?.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                    callback,
                )
        }
    }

    override fun onStop() {
        if (android.os.Build.VERSION.SDK_INT >= 33)
            backCallback?.let {
                window?.onBackInvokedDispatcher?.unregisterOnBackInvokedCallback(it)
            }
        backCallback = null
        confirmation?.dismiss()
        confirmation = null
        confirming = false
        super.onStop()
    }

    private fun hit(view: View, x: Float, y: Float): Boolean {
        val at = hitLocation
        view.getLocationOnScreen(at)
        return view.isShown &&
            x >= at[0] &&
            x < at[0] + view.width &&
            y >= at[1] &&
            y < at[1] + view.height
    }

    private fun under(view: View, x: Float, y: Float): List<View> {
        if (!hit(view, x, y)) return emptyList()
        if (view is ViewGroup)
            for (i in view.childCount - 1 downTo 0) {
                val path = under(view.getChildAt(i), x, y)
                if (path.isNotEmpty()) return listOf(view) + path
            }
        return listOf(view)
    }

    private fun reset() {
        card
            ?.animate()
            ?.translationY(0f)
            ?.setDuration(280)
            ?.setInterpolator(OvershootInterpolator(.65f))
            ?.start()
    }

    fun requestUserDismiss() {
        if (confirming) return
        if (!isDirty()) {
            dismiss()
            return
        }
        confirming = true
        reset()
        val dialog =
            LabDialogBuilder(context)
                .setTitle("放弃本次编辑？")
                .setMessage("尚未保存的内容将丢失。")
                .setNegativeButton("继续编辑") { _, _ ->
                    confirming = false
                    reset()
                }
                .setPositiveButton("放弃并关闭") { _, _ ->
                    confirming = false
                    dismiss()
                }
                .setOnCancelListener {
                    confirming = false
                    reset()
                }
                .show()
        dialog.window?.setDimAmount(.3f)
        confirmation = dialog
        dialog.window?.setBackgroundDrawable(
            android.graphics.drawable.GradientDrawable().apply {
                setColor(if (context.darkTheme()) 0xe82a2b34.toInt() else 0xe8ffffff.toInt())
                cornerRadius = context.dp(24).toFloat()
            }
        )
    }

    override fun cancel() {
        if (
            isShowing &&
                behavior.state ==
                    com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_HIDDEN
        )
            behavior.state =
                com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        requestUserDismiss()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val sheet = card ?: return super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX
                startY = event.rawY
                pulling = false
                val targets = under(sheet, event.rawX, event.rawY)
                scrollOwner =
                    targets.lastOrNull {
                        it is android.widget.ScrollView ||
                            it is androidx.core.widget.NestedScrollView ||
                            it is androidx.recyclerview.widget.RecyclerView
                    }
                blocked =
                    !hit(sheet, event.rawX, event.rawY) ||
                        targets.any {
                            it is IosWheel ||
                                it is EditText ||
                                it is android.widget.SeekBar ||
                                it is WallpaperCropView ||
                                it is SmartCropView
                        }
                sheet.animate().cancel()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                blocked = true
                if (pulling) {
                    reset()
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (confirming) return true
                if (!blocked) {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    val canScroll = scrollOwner?.canScrollVertically(-1) == true
                    if (!pulling && canScroll) {
                        startY = event.rawY
                        return super.dispatchTouchEvent(event)
                    }
                    if (!pulling && dy > slop && dy > abs(dx) * 1.3f) {
                        pulling = true
                        MotionEvent.obtain(event).also {
                            it.action = MotionEvent.ACTION_CANCEL
                            super.dispatchTouchEvent(it)
                            it.recycle()
                        }
                    }
                    if (pulling) {
                        val distance = SheetPullRules.offset(dy, limit)
                        sheet.translationY = distance
                        if (SheetPullRules.shouldConfirm(dy, limit)) {
                            blocked = true
                            requestUserDismiss()
                        }
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                if (pulling) {
                    reset()
                    pulling = false
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }
}

internal object SheetPullRules {
    fun offset(distance: Float, limit: Float) =
        (distance.coerceAtLeast(0f) * .22f).coerceAtMost(limit * 1.05f)

    fun shouldConfirm(distance: Float, limit: Float) = offset(distance, limit) >= limit
}
