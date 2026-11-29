package com.itimetable.lab.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.view.View
import androidx.lifecycle.lifecycleScope
import java.util.WeakHashMap
import kotlin.math.*
import kotlinx.coroutines.*

/** Activity-owned, bounded cache; decoding never blocks a scroll or page transition. */
internal class WallpaperLoader(private val owner: MainActivity) {
    private val budget = (Runtime.getRuntime().maxMemory() / 16).coerceIn(4L shl 20, 12L shl 20).toInt()
    private val cache = object : LruCache<String, Bitmap>(budget) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val pending = mutableMapOf<String, Deferred<Bitmap?>>()
    private val requests = WeakHashMap<View, Any>()

    fun apply(view: View, source: String) {
        val token = Any()
        requests[view] = token
        cache.get(source)?.let { setWallpaper(view, it); return }
        val load = pending.getOrPut(source) {
            owner.lifecycleScope.async(Dispatchers.IO) {
                try { decode(Uri.parse(source)) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            }
        }
        owner.lifecycleScope.launch {
            try {
                val bitmap = load.await() ?: return@launch
                cache.put(source, bitmap)
                if (requests[view] === token) {
                    setWallpaper(view, bitmap)
                }
            } finally {
                if (pending[source] === load) pending.remove(source)
            }
        }
    }

    /** Also invalidates an outstanding image when switching back to a color/default background. */
    fun cancel(view: View) { requests.remove(view) }

    private fun setWallpaper(view: View, bitmap: Bitmap) {
        view.background = BitmapDrawable(owner.resources, bitmap)
        if (view === owner.root) owner.glassScene.refreshBackdrop()
    }

    private fun decode(uri: Uri): Bitmap? {
        val maxPixels = min(2_000_000, budget / 4)
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(owner.contentResolver, uri)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(1.0, 2048.0 / max(w, h), sqrt(maxPixels.toDouble() / (w.toDouble() * h)))
                decoder.setTargetSize(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
                // The contrast sampler and image export also draw to a software Canvas.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        owner.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 2048 ||
            (bounds.outWidth.toLong() / sample) * (bounds.outHeight / sample) > maxPixels) sample *= 2
        return owner.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    fun evict(source: String) { cache.remove(source); pending.remove(source)?.cancel() }
    fun clear() {
        pending.values.toList().forEach { it.cancel() }
        pending.clear()
        requests.clear()
        cache.evictAll()
    }
}
