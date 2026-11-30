package com.itimetable.lab.ui

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.lifecycle.lifecycleScope
import com.google.gson.*
import com.itimetable.lab.data.SmartSheet
import com.itimetable.lab.data.SmartSpreadsheets
import com.itimetable.lab.domain.*
import java.io.File
import kotlinx.coroutines.*

internal fun MainActivity.readSmartImage(uri: Uri) {
    if (vm.intelligence.busy) {
        notice("请先完成或取消正在进行的请求")
        return
    }
    lifecycleScope.launch {
        runCatching {
                withContext(Dispatchers.IO) {
                    val bytes =
                        contentResolver.openInputStream(uri)?.use {
                            it.smartBytes(20 * 1024 * 1024)
                        } ?: error("无法读取图片")
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "请选择有效的课表图片" }
                    val options =
                        BitmapFactory.Options().apply {
                            var sample = 1
                            while (
                                maxOf(bounds.outWidth, bounds.outHeight) / sample > 2800
                            ) sample *= 2
                            inSampleSize = sample
                        }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("无法解码图片")
                }
            }
            .onSuccess { bitmap ->
                val (sheet, body) = iosSheet("保留课表区域")
                aiCaption(body, "拖动四角裁剪，只保留课表内容。请避开姓名、学号等个人信息。")
                val crop = SmartCropView(this@readSmartImage, bitmap)
                var closed = false
                var saving = false
                body.addView(
                    crop,
                    LinearLayout.LayoutParams(
                        -1,
                        (resources.displayMetrics.heightPixels * .46f).toInt(),
                    ),
                )
                body.addView(
                    text("恢复全图", 13f, AI_BLUE).apply {
                        gravity = android.view.Gravity.CENTER
                        setPadding(0, dp(10), 0, dp(10))
                        setOnClickListener { crop.reset() }
                    }
                )
                body.addView(
                    aiAction("使用所选区域") {
                        if (saving) return@aiAction
                        saving = true
                        val piece = crop.crop()
                        val selected = piece.copy(Bitmap.Config.ARGB_8888, false)
                        if (piece !== bitmap) piece.recycle()
                        if (selected == null) {
                            saving = false
                            notice("无法处理图片，请重新选择")
                            return@aiAction
                        }
                        lifecycleScope.launch {
                            runCatching {
                                    withContext(Dispatchers.IO) {
                                        try {
                                            val file =
                                                File(
                                                    cacheDir,
                                                    "smart-source-" +
                                                        java.util.UUID.randomUUID() +
                                                        ".jpg",
                                                )
                                            file.outputStream().use {
                                                selected.compress(
                                                    Bitmap.CompressFormat.JPEG,
                                                    88,
                                                    it,
                                                )
                                            }
                                            require(file.length() <= 5 * 1024 * 1024) {
                                                "图片较大，请缩小裁剪范围"
                                            }
                                            file
                                        } finally {
                                            selected.recycle()
                                        }
                                    }
                                }
                                .onSuccess { file ->
                                    if (closed) file.delete()
                                    else {
                                        val state = vm.intelligence
                                        state.imageFile?.let { File(it).delete() }
                                        state.imageFile = file.path
                                        if (state.sourceGeometry != null) state.sourceText = ""
                                        state.sourceGeometry = null
                                        state.sourceName = "截图补充说明"
                                        state.status = ""
                                        sheet.dismiss()
                                        state.changed()
                                    }
                                }
                                .onFailure {
                                    if (!closed && it !is CancellationException) error(it)
                                }
                            saving = false
                        }
                    },
                    LinearLayout.LayoutParams(-1, dp(46)),
                )
                sheet.setOnDismissListener {
                    closed = true
                    bitmap.recycle()
                }
                sheet.present()
            }
            .onFailure { error(it) }
    }
}

internal class SmartCropView(context: Context, private val bitmap: Bitmap) : View(context) {
    private val selected = RectF(0f, 0f, 1f, 1f)
    private val image = RectF()
    private val box = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var corner = -1

    init {
        contentDescription = "拖动四个角选择课表区域"
    }

    fun reset() {
        selected.set(0f, 0f, 1f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        image.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        canvas.drawColor(0xfff0f1f6.toInt())
        paint.alpha = 255
        canvas.drawBitmap(bitmap, null, image, paint)
        box.set(
            image.left + selected.left * w,
            image.top + selected.top * h,
            image.left + selected.right * w,
            image.top + selected.bottom * h,
        )
        paint.color = 0x700b1020
        canvas.drawRect(image.left, image.top, image.right, box.top, paint)
        canvas.drawRect(image.left, box.bottom, image.right, image.bottom, paint)
        canvas.drawRect(image.left, box.top, box.left, box.bottom, paint)
        canvas.drawRect(box.right, box.top, image.right, box.bottom, paint)
        paint.color = AI_BLUE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dp(2).toFloat()
        canvas.drawRoundRect(box, context.dp(4).toFloat(), context.dp(4).toFloat(), paint)
        paint.style = Paint.Style.FILL
        for (point in
            listOf(
                box.left to box.top,
                box.right to box.top,
                box.left to box.bottom,
                box.right to box.bottom,
            )) canvas.drawCircle(point.first, point.second, context.dp(6).toFloat(), paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (image.width() <= 0 || image.height() <= 0) return false
        val x = ((event.x - image.left) / image.width()).coerceIn(0f, 1f)
        val y = ((event.y - image.top) / image.height()).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val points =
                    listOf(
                        selected.left to selected.top,
                        selected.right to selected.top,
                        selected.left to selected.bottom,
                        selected.right to selected.bottom,
                    )
                corner =
                    points.indices.minBy { i ->
                        val p = points[i]
                        (p.first - x) * (p.first - x) + (p.second - y) * (p.second - y)
                    }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (corner == 0 || corner == 2)
                    selected.left = x.coerceAtMost(selected.right - .05f)
                else selected.right = x.coerceAtLeast(selected.left + .05f)
                if (corner <= 1) selected.top = y.coerceAtMost(selected.bottom - .05f)
                else selected.bottom = y.coerceAtLeast(selected.top + .05f)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
        }
        return false
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun crop(): Bitmap {
        val left = (selected.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val top = (selected.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val right = (selected.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
        val bottom = (selected.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }
}

private fun java.io.InputStream.smartBytes(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(out.size() + count <= max) { "请选择 20 MB 以下的文件" }
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}

internal fun MainActivity.readSmartFile(uri: Uri) {
    if (vm.intelligence.busy) {
        notice("请先完成或取消正在进行的请求")
        return
    }
    lifecycleScope.launch {
        runCatching {
                withContext(Dispatchers.IO) {
                    val name =
                        contentResolver
                            .query(
                                uri,
                                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                                null,
                                null,
                                null,
                            )
                            ?.use { if (it.moveToFirst()) it.getString(0) else "" }
                            .orEmpty()
                    val bytes =
                        contentResolver.openInputStream(uri)?.use {
                            it.smartBytes(20 * 1024 * 1024)
                        } ?: error("无法读取文件")
                    val choices =
                        if (name.endsWith(".xlsx", true) || name.endsWith(".xls", true))
                            SmartSpreadsheets.options(bytes, name)
                        else
                            listOf(
                                SmartSheet(
                                    name,
                                    bytes.toString(Charsets.UTF_8).let {
                                        if ('\uFFFD' in it) bytes.toString(charset("GB18030"))
                                        else it
                                    },
                                )
                            )
                    name to choices
                }
            }
            .onSuccess { (name, choices) ->
                fun choose(sheet: SmartSheet) {
                    if (sheet.text.length > SmartImport.MAX_TEXT) {
                        message("工作表内容较多", "请先保留课表区域，或选择较小的工作表。")
                        return
                    }
                    val restored = runCatching { SmartArchive.read(sheet.text) }
                    if (restored.isFailure) {
                        error(restored.exceptionOrNull()!!)
                        return
                    }
                    restored.getOrNull()?.let {
                        openSmartReview(it)
                        return
                    }
                    val state = vm.intelligence
                    state.source(
                        sheet.text,
                        name + if (choices.size > 1) " · " + sheet.name else "",
                    )
                    state.imageFile?.let { File(it).delete() }
                    state.imageFile = null
                    state.status = ""
                    state.changed()
                }
                if (choices.size == 1) choose(choices.single())
                else select("选择课表工作表", choices.map { it.name }) { choose(choices[it]) }
            }
            .onFailure { error(it) }
    }
}

internal fun MainActivity.captureSmartWeb() {
    webView?.evaluateJavascript(
        """
        (function(){
          var out=[];
          function read(doc){
            var tables=doc.querySelectorAll('table');
            for(var i=0;i<tables.length;i++){
              var table=tables[i],rows=table.rows,items=[];
              if(!table.innerText.trim())continue;
              for(var r=0;r<rows.length;r++){
                var cells=[];
                for(var c=0;c<rows[r].cells.length;c++){
                  var cell=rows[r].cells[c];
                  cells.push({column:c,rowSpan:cell.rowSpan,colSpan:cell.colSpan,text:cell.innerText.trim()});
                }
                items.push({row:r,cells:cells});
              }
              out.push(items);
            }
          }
          read(document);
          for(var n=0;n<frames.length;n++){try{read(frames[n].document);}catch(e){}}
          if(!out.length)return document.body.innerText;
          return JSON.stringify({tables:out});
        })()
    """
            .trimIndent()
    ) { result ->
        runCatching {
                val value = JsonParser.parseString(result).asString
                require(value.length <= SmartImport.MAX_TEXT) { "页面内容较多，请用截图选取课表区域" }
                require(value.isNotBlank()) { "页面没有可读取的课表，请使用截图或粘贴文字" }
                startSmartImport(value, "当前网页的课表数据")
            }
            .onFailure { error(it) }
    }
}
