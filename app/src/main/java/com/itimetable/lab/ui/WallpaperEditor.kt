package com.itimetable.lab.ui

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import com.itimetable.lab.domain.*
import kotlinx.coroutines.*

internal data class WallpaperEdit(
    val tableId: Long,
    val source: String,
    val framing: WallpaperFraming,
)

internal fun MainActivity.editWallpaper(uri: Uri, adjustExisting: Boolean = false) {
    val style = data.style
    val frame =
        if (adjustExisting)
            WallpaperFraming(style.wallpaperX, style.wallpaperY, style.wallpaperZoom)
        else WallpaperFraming()
    runCatching {
        contentResolver.takePersistableUriPermission(
            uri,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
    }
    vm.wallpaperEdit = WallpaperEdit(data.table.id, uri.toString(), frame)
    resumeWallpaperEditor()
}

internal fun MainActivity.resumeWallpaperEditor() {
    val draft = vm.wallpaperEdit ?: return
    if (wallpaperLoading || wallpaperSheet != null) return
    wallpaperLoading = true
    lifecycleScope.launch {
        val bitmap =
            try {
                wallpaperLoader.forCrop(Uri.parse(draft.source))
            } catch (cancelled: CancellationException) {
                wallpaperLoading = false
                throw cancelled
            } catch (e: Exception) {
                wallpaperLoading = false
                vm.wallpaperEdit = null
                error(e)
                return@launch
            }
        wallpaperLoading = false
        if (isFinishing || isDestroyed) {
            bitmap.recycle()
            return@launch
        }
        val (sheet, body) = iosSheet("背景图片取景")
        wallpaperSheet = sheet
        val ratio =
            (window.decorView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels)
                .toFloat() /
                (window.decorView.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels)
                    .coerceAtLeast(1)
        val crop =
            WallpaperCropView(this@resumeWallpaperEditor, bitmap, ratio, draft.framing) { frame ->
                vm.wallpaperEdit = draft.copy(framing = frame)
            }
        if (sheet is GuardedBottomSheetDialog) {
            sheet.trackInputChanges = false
            sheet.hasUnsavedChanges = {
                crop.framing != draft.framing || draft.source != data.style.background
            }
        }
        body.addView(text("拖动照片调整位置，双指缩放。照片始终保持原比例，确认后应用。", 12f, 0xff888e9a.toInt()))
        body.addView(
            crop,
            LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * .48f).toInt())
                .apply { topMargin = dp(12) },
        )
        body.addView(
            text("居中重置", 14f, IOS_ACCENT).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { crop.framing = WallpaperFraming() }
            }
        )
        body.sheetSave(this@resumeWallpaperEditor) {
            val frame = crop.framing
            vm.wallpaperEdit = null
            vm.change(com.itimetable.lab.integration.RefreshScope.WIDGETS) {
                require(dao.table(draft.tableId) != null) { "课表已被删除" }
                updateStyle(draft.tableId) {
                    background = draft.source
                    wallpaperX = frame.x
                    wallpaperY = frame.y
                    wallpaperZoom = frame.zoom
                }
                setting("wallpaper.${draft.tableId}", draft.source)
            }
            sheet.dismiss()
        }
        sheet.setOnDismissListener {
            wallpaperSheet = null
            if (!isChangingConfigurations && !preservingWallpaperDraft) vm.wallpaperEdit = null
            bitmap.recycle()
        }
        sheet.present()
    }
}

/** The phone-shaped viewport fixes aspect ratio; only one uniform scale is ever applied. */
internal class WallpaperCropView(
    context: Context,
    private val bitmap: Bitmap,
    private val aspect: Float,
    initial: WallpaperFraming = WallpaperFraming(),
    private val changed: (WallpaperFraming) -> Unit = {},
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val viewport = RectF()
    private val matrix = Matrix()
    var framing = initial
        set(value) {
            field = value
            changed(value)
            invalidate()
        }

    private var lastX = 0f
    private var lastY = 0f
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private val detector =
        ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    if (viewport.width() <= 0) return false
                    val old = placement()
                    val zoom = (framing.zoom * detector.scaleFactor).coerceIn(1f, 4f)
                    val next =
                        WallpaperFramingRules.place(
                            bitmap.width,
                            bitmap.height,
                            viewport.width(),
                            viewport.height(),
                            framing.copy(zoom = zoom),
                        )
                    val imageX = (detector.focusX - viewport.left - old.left) / old.scale
                    val imageY = (detector.focusY - viewport.top - old.top) / old.scale
                    changeFromOffset(
                        detector.focusX - viewport.left - imageX * next.scale,
                        detector.focusY - viewport.top - imageY * next.scale,
                        next.scale,
                        zoom,
                    )
                    return true
                }
            },
        )

    init {
        contentDescription = "背景图片取景，拖动位置，双指缩放"
        isFocusable = true
    }

    private fun placement() =
        WallpaperFramingRules.place(
            bitmap.width,
            bitmap.height,
            viewport.width(),
            viewport.height(),
            framing,
        )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val width = minOf(w.toFloat(), h * aspect.coerceAtLeast(.1f))
        val height = width / aspect.coerceAtLeast(.1f)
        viewport.set((w - width) / 2, (h - height) / 2, (w + width) / 2, (h + height) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(if (context.darkTheme()) 0xff171b24.toInt() else 0xffe5e8ef.toInt())
        if (viewport.width() <= 0) return
        val p = placement()
        matrix.setScale(p.scale, p.scale)
        matrix.postTranslate(viewport.left + p.left, viewport.top + p.top)
        val saved = canvas.save()
        canvas.clipRect(viewport)
        canvas.drawBitmap(bitmap, matrix, paint)
        canvas.restoreToCount(saved)
        paint.style = Paint.Style.STROKE
        paint.color = 0x99ffffff.toInt()
        paint.strokeWidth = context.dp(1).toFloat()
        canvas.drawRect(viewport, paint)
        paint.color = 0x55ffffff
        for (i in 1..2) {
            val x = viewport.left + viewport.width() * i / 3
            val y = viewport.top + viewport.height() * i / 3
            canvas.drawLine(x, viewport.top, x, viewport.bottom, paint)
            canvas.drawLine(viewport.left, y, viewport.right, y, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun changeFromOffset(left: Float, top: Float, scale: Float, zoom: Float) {
        val x = left.coerceIn(minOf(0f, viewport.width() - bitmap.width * scale), 0f)
        val y = top.coerceIn(minOf(0f, viewport.height() - bitmap.height * scale), 0f)
        framing =
            WallpaperFraming(
                (viewport.width() / 2 - x) / (bitmap.width * scale),
                (viewport.height() / 2 - y) / (bitmap.height * scale),
                zoom,
            )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        detector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointer = event.getPointerId(0)
                lastX = event.x
                lastY = event.y
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointer)
                if (index >= 0 && viewport.width() > 0) {
                    val x = event.getX(index)
                    val y = event.getY(index)
                    if (!detector.isInProgress) {
                        val p = placement()
                        changeFromOffset(
                            p.left + x - lastX,
                            p.top + y - lastY,
                            p.scale,
                            framing.zoom,
                        )
                    }
                    lastX = x
                    lastY = y
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointer) {
                    val i = if (event.actionIndex == 0) 1 else 0
                    pointer = event.getPointerId(i)
                    lastX = event.getX(i)
                    lastY = event.getY(i)
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                pointer = MotionEvent.INVALID_POINTER_ID
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
        if (
            action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
                action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        ) {
            framing =
                framing.copy(
                    zoom =
                        (framing.zoom +
                                if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) .25f
                                else -.25f)
                            .coerceIn(1f, 4f)
                )
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }
}
