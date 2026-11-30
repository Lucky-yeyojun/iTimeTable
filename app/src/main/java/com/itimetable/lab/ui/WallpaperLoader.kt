package com.itimetable.lab.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.view.View
import androidx.lifecycle.lifecycleScope
import com.itimetable.lab.domain.WallpaperFraming
import java.util.WeakHashMap
import kotlin.math.*
import kotlinx.coroutines.*

/** Activity-owned, bounded cache; decoding never blocks a scroll or page transition. */
internal class WallpaperLoader(private val owner: MainActivity) {
    private val budget =
        (Runtime.getRuntime().maxMemory() / 16).coerceIn(4L shl 20, 12L shl 20).toInt()
    private val cache =
        object : LruCache<String, Bitmap>(budget) {
            override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
        }
    private val pending = mutableMapOf<String, Deferred<Bitmap?>>()
    private val requests = WeakHashMap<View, Any>()

    fun apply(view: View, source: String, framing: WallpaperFraming = WallpaperFraming()) {
        val token = Any()
        requests[view] = token
        cache.get(source)?.let {
            setWallpaper(view, it, framing)
            return
        }
        val load =
            pending.getOrPut(source) {
                owner.lifecycleScope.async(Dispatchers.IO) {
                    try {
                        decode(Uri.parse(source))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
            }
        owner.lifecycleScope.launch {
            try {
                val bitmap = load.await() ?: return@launch
                cache.put(source, bitmap)
                if (requests[view] === token) {
                    setWallpaper(view, bitmap, framing)
                }
            } finally {
                if (pending[source] === load) pending.remove(source)
            }
        }
    }

    /** Also invalidates an outstanding image when switching back to a color/default background. */
    fun cancel(view: View) {
        requests.remove(view)
    }

    private fun setWallpaper(view: View, bitmap: Bitmap, framing: WallpaperFraming) {
        view.background = WallpaperDrawable(bitmap, framing)
        if (view === owner.root) owner.glassScene.refreshBackdrop()
    }

    private fun decode(uri: Uri): Bitmap? {
        val maxPixels = min(2_000_000, budget / 4)
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(
                ImageDecoder.createSource(owner.contentResolver, uri)
            ) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale =
                    minOf(1.0, 2048.0 / max(w, h), sqrt(maxPixels.toDouble() / (w.toDouble() * h)))
                decoder.setTargetSize(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
                // The contrast sampler and image export also draw to a software Canvas.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        owner.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (
            max(bounds.outWidth, bounds.outHeight) / sample > 2048 ||
                (bounds.outWidth.toLong() / sample) * (bounds.outHeight / sample) > maxPixels
        ) sample *= 2
        val bitmap =
            owner.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(
                    it,
                    null,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                )
            } ?: return null
        val orientation =
            runCatching {
                    if (Build.VERSION.SDK_INT >= 24)
                        owner.contentResolver.openInputStream(uri)?.use {
                            android.media
                                .ExifInterface(it)
                                .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
                        } ?: 1
                    else {
                        val temporary =
                            java.io.File.createTempFile(
                                "image-orientation-",
                                ".tmp",
                                owner.cacheDir,
                            )
                        try {
                            owner.contentResolver.openInputStream(uri)?.use { input ->
                                temporary.outputStream().use { output ->
                                    val buffer = ByteArray(8192)
                                    var total = 0
                                    while (true) {
                                        val n = input.read(buffer)
                                        if (n < 0) break
                                        total += n
                                        require(total <= 20 * 1024 * 1024)
                                        output.write(buffer, 0, n)
                                    }
                                }
                            }
                            android.media
                                .ExifInterface(temporary.absolutePath)
                                .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
                        } finally {
                            temporary.delete()
                        }
                    }
                }
                .getOrDefault(1)
        val transform = android.graphics.Matrix()
        when (orientation) {
            2 -> transform.setScale(-1f, 1f)
            3 -> transform.setRotate(180f)
            4 -> transform.setScale(1f, -1f)
            5 -> {
                transform.setRotate(90f)
                transform.postScale(-1f, 1f)
            }
            6 -> transform.setRotate(90f)
            7 -> {
                transform.setRotate(-90f)
                transform.postScale(-1f, 1f)
            }
            8 -> transform.setRotate(-90f)
        }
        return if (transform.isIdentity) bitmap
        else
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true).also {
                if (it !== bitmap) bitmap.recycle()
            }
    }

    suspend fun forCrop(uri: Uri): Bitmap =
        withContext(Dispatchers.IO) { decode(uri) ?: error("无法读取这张图片，请重新选择") }

    fun evict(source: String) {
        cache.remove(source)
        pending.remove(source)?.cancel()
    }

    fun clear() {
        pending.values.toList().forEach { it.cancel() }
        pending.clear()
        requests.clear()
        cache.evictAll()
    }
}
