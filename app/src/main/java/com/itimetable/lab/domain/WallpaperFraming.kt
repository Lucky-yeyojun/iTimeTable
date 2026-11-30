package com.itimetable.lab.domain

data class WallpaperFraming(val x: Float = .5f, val y: Float = .5f, val zoom: Float = 1f)

data class WallpaperPlacement(val scale: Float, val left: Float, val top: Float)

object WallpaperFramingRules {
    fun place(
        imageWidth: Int,
        imageHeight: Int,
        width: Float,
        height: Float,
        frame: WallpaperFraming,
    ): WallpaperPlacement {
        require(imageWidth > 0 && imageHeight > 0 && width > 0 && height > 0)
        fun finite(v: Float, fallback: Float) = if (v.isFinite()) v else fallback
        val zoom = finite(frame.zoom, 1f).coerceIn(1f, 4f)
        val scale = maxOf(width / imageWidth, height / imageHeight) * zoom
        val left =
            (width / 2 - finite(frame.x, .5f).coerceIn(0f, 1f) * imageWidth * scale).coerceIn(
                minOf(0f, width - imageWidth * scale),
                0f,
            )
        val top =
            (height / 2 - finite(frame.y, .5f).coerceIn(0f, 1f) * imageHeight * scale).coerceIn(
                minOf(0f, height - imageHeight * scale),
                0f,
            )
        return WallpaperPlacement(scale, left, top)
    }
}
