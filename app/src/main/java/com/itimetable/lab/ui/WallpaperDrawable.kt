package com.itimetable.lab.ui

import android.graphics.*
import android.graphics.drawable.Drawable
import com.itimetable.lab.domain.*

/**
 * Equal scaling in both axes at every viewport size, including appearance previews and rotation.
 */
internal class WallpaperDrawable(
    private val bitmap: Bitmap,
    private val framing: WallpaperFraming,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.width() <= 0 || bounds.height() <= 0) return
        val p =
            WallpaperFramingRules.place(
                bitmap.width,
                bitmap.height,
                bounds.width().toFloat(),
                bounds.height().toFloat(),
                framing,
            )
        matrix.setScale(p.scale, p.scale)
        matrix.postTranslate(bounds.left + p.left, bounds.top + p.top)
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipRect(bounds)
        canvas.drawBitmap(bitmap, matrix, paint)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
        invalidateSelf()
    }

    @Deprecated("Drawable compatibility") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
