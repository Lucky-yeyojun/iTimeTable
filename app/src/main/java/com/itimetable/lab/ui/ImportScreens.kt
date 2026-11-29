package com.itimetable.lab.ui

import android.content.*
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.*
import android.widget.*
import androidx.core.content.FileProvider
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.gson.*
import com.itimetable.lab.data.SpreadsheetReader
import com.itimetable.lab.domain.*
import com.itimetable.lab.ui.LabDialogBuilder as MaterialAlertDialogBuilder
import java.io.File
import kotlinx.coroutines.*

internal fun MainActivity.currentExport() =
    ParsedSchedule(
            data.table.name,
            data.table.startDate,
            data.table.maxWeek,
            data.table.nodes,
            data.style,
            data.times,
            data.courses.map { it.draft() },
        )
        .apply {
            data.timeTables
                .find { it.id == data.table.timeTableId }
                ?.let { time ->
                    timeName = time.name
                    sameLen = time.sameLen
                    courseLen = time.courseLen
                    sameBreakLen = time.sameBreakLen
                    breakLen = time.breakLen
                }
        }

internal fun MainActivity.showExport() {
    select(
        "分享与导出课表",
        listOf("备份文件（.itimetable_schedule）", "日历文件（.ics）", "CSV 文件", "分享备份文件", "分享课表图片"),
    ) { i ->
        if (i == 4) {
            shareImage()
            return@select
        }
        runCatching {
                val p = currentExport()
                val ext =
                    when (i) {
                        1 -> "ics"
                        2 -> "csv"
                        else -> "itimetable_schedule"
                    }
                pendingExport =
                    when (i) {
                        1 -> Transfer.ical(p)
                        2 -> Transfer.csv(p)
                        else -> Transfer.backup(p)
                    }
                pendingFilename = data.table.name.replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".$ext"
                if (i == 3) {
                    val dir = File(cacheDir, "exports").apply { mkdirs() }
                    val f = File(dir, pendingFilename)
                    f.writeText(pendingExport)
                    val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
                    startActivity(
                        Intent.createChooser(
                            Intent(Intent.ACTION_SEND)
                                .setType("application/octet-stream")
                                .putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                            "分享课表",
                        )
                    )
                } else createFile.launch(pendingFilename)
            }
            .onFailure { error(it) }
    }
}

internal fun MainActivity.shareImage() {
    val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
    root.draw(android.graphics.Canvas(bitmap))
    val dir = File(cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, "课表.png")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
    val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
    startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            "分享课表图片",
        )
    )
}

internal fun MainActivity.showImport() {
    val body = page("导入课表")
    body.section("从教务导入")
    body.setting("选择学校", "在内置浏览器中打开学校教务系统") { navigate("schools") }
    body.section("从文件导入")
    body.setting("从 CSV 文件导入", "使用课程表模板填写后另存为 CSV") {
        importMode = "csv"
        importInstructions(
            "从 CSV 文件导入",
            "请按模板填写课程名称、星期、开始节数、结束节数、老师、地点和周数。周数支持 1-16、1-16单、1-16双以及用逗号分隔的不连续周数。",
            "选择 CSV 文件",
        )
    }
    body.setting("从 HTML 文件导入", "导入保存的教务课表网页") {
        importMode = "html"
        importInstructions("从 HTML 文件导入", "请选择包含课程名称、星期、节次和周数的课表网页。登录页面或只有图片的网页无法解析。", "选择 HTML 文件")
    }
    body.setting("从备份文件导入", "恢复课程、作息时间与课表配置") {
        importMode = "backup"
        importInstructions("从备份文件导入", "请选择通过课表备份功能导出的文件，可恢复课程、作息时间及课表配置。", "选择备份文件")
    }
    body.setting("从 Excel 文件导入", "支持按课程模板填写的 .xlsx / .xls") {
        importMode = "excel"
        chooseFile.launch(arrayOf("*/*"))
    }
    body.section("其他导入方式")
    body.setting("从分享口令导入") { editTextDialog("分享口令", "", true) { code -> importShareCode(code) } }
    body.setting("粘贴课表数据", "可粘贴 CSV、HTML 或备份内容") {
        editTextDialog("课表数据", "", true) { s -> parseText(s) }
    }
    body.setting("获取 CSV 模板") {
        pendingFilename = "课表模板.csv"
        pendingExport = "\uFEFF课程名称,星期,开始节数,结束节数,老师,地点,周数\r\n高等数学,1,1,2,张老师,教学楼101,1-16\r\n"
        createFile.launch(pendingFilename)
    }
}

private fun MainActivity.importInstructions(title: String, description: String, button: String) {
    val (sheet, body) = iosSheet(title)
    body.addView(text(description, 14f).apply { setPadding(0, dp(16), 0, dp(12)) })
    val check =
        com.google.android.material.checkbox.MaterialCheckBox(this).apply {
            text = "我已阅读导入说明"
            buttonTintList = android.content.res.ColorStateList.valueOf(IOS_ACCENT)
        }
    body.addView(check)
    body.addView(
        this.button(button) {
            if (!check.isChecked) toast("请先阅读并勾选说明")
            else {
                sheet.dismiss()
                chooseFile.launch(arrayOf("*/*"))
            }
        },
        LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) },
    )
    sheet.present()
}

internal fun MainActivity.readImport(uri: Uri) {
    lifecycleScope.launch {
        runCatching {
                withContext(Dispatchers.IO) {
                    val filename =
                        contentResolver
                            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { if (it.moveToFirst()) it.getString(0) else "" }
                            .orEmpty()
                    val bytes =
                        contentResolver.openInputStream(uri)?.use {
                            it.readBytesLimited(20 * 1024 * 1024)
                        } ?: error("无法读取文件")
                    if (filename.endsWith(".xlsx", true) || filename.endsWith(".xls", true))
                        SpreadsheetReader.read(bytes, filename)
                    else parseContent(decodeText(bytes), filename)
                }
            }
            .onSuccess { previewImport(it) }
            .onFailure { error(it) }
    }
}

private fun java.io.InputStream.readBytesLimited(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = read(buf)
        if (n < 0) break
        require(out.size() + n <= max) { "请选择 20 MB 以下的课表文件" }
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

private fun decodeText(bytes: ByteArray): String {
    val s = bytes.toString(Charsets.UTF_8)
    return if (s.contains('\uFFFD')) bytes.toString(charset("GB18030")) else s
}

private fun MainActivity.parseContent(text: String, filename: String = ""): ParsedSchedule =
    when {
        filename.endsWith(com.itimetable.lab.domain.compatibilityBackupSuffix(), true) ||
            filename.endsWith(".itimetable_schedule", true) ||
            text.lines().filter { it.isNotBlank() }.size == 5 && text.trimStart().startsWith("{") ->
            Transfer.readBackup(text)
        filename.endsWith(".html", true) || text.contains(Regex("(?i)<(html|table|!doctype)")) ->
            Transfer.readHtml(text)
        text.trimStart().startsWith("{") || text.trimStart().startsWith("[") ->
            StructuredTransfer.read(text)
        else -> Transfer.readCsv(text)
    }

internal fun MainActivity.parseText(text: String) {
    lifecycleScope.launch {
        runCatching { withContext(Dispatchers.Default) { parseContent(text) } }
            .onSuccess { previewImport(it) }
            .onFailure { error(it) }
    }
}

internal fun MainActivity.previewImport(parsed: ParsedSchedule) {
    lastPreview = parsed
    val count = parsed.courses.sumOf { it.meetings.size }
    val description = buildString {
        append("共 ${parsed.courses.size} 门课程，$count 个时间段\n共 ${parsed.maxWeek} 周\n\n")
        append(
            parsed.courses.take(10).joinToString("\n") {
                "${it.name} · ${it.meetings.size} 个时间段\n" +
                    it.meetings.take(2).joinToString("；") { m ->
                        "周${Rules.dayNames[m.day-1]} ${m.startNode}–${m.startNode+m.step-1}节 · ${Rules.weekText(m)} ${m.room}"
                    }
            }
        )
        if (parsed.courses.size > 10) append("\n……")
        if (parsed.warnings.isNotEmpty()) append("\n\n" + parsed.warnings.joinToString("\n"))
    }
    val options = column()
    fun bindDate() {
        options.removeAllViews()
        options.dateSetting("第一周的第一天", Rules.date(parsed.startDate)) { date ->
            parsed.startDate = date.toString()
            bindDate()
        }
    }
    bindDate()
    MaterialAlertDialogBuilder(this)
        .setTitle("导入预览")
        .setView(options)
        .setMessage(description)
        .setNegativeButton("取消", null)
        .setPositiveButton("新建课表导入") { _, _ -> commitImport(parsed, false) }
        .setNeutralButton("覆盖当前课表") { _, _ ->
            MaterialAlertDialogBuilder(this)
                .setTitle("覆盖当前课表？")
                .setMessage("当前课表中的课程将替换为预览中的内容。")
                .setNegativeButton("取消", null)
                .setPositiveButton("覆盖") { _, _ -> commitImport(parsed, true) }
                .show()
        }
        .show()
}

private fun MainActivity.commitImport(parsed: ParsedSchedule, replace: Boolean) {
    val current = data.table
    screen = "schedule"
    history.clear()
    selectedWeek = 0
    vm.change {
        val id = importSchedule(parsed, current, replace)
        setting("currentTable", id.toString())
    }
}

internal fun MainActivity.showSchools() {
    page("选择学校")
    root.removeViewAt(root.childCount - 1)
    if (glassEnabled()) applyContentInsets(72)
    val edit =
        EditText(this).apply {
            hint = "搜索学校"
            textSize = 14f
            setSingleLine()
            setPadding(dp(24), 0, dp(24), 0)
            background =
                rounded(
                    if (darkTheme()) 0xff25262d.toInt() else android.graphics.Color.WHITE,
                    dp(18).toFloat(),
                )
        }
    root.addView(
        edit,
        LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(dp(16), dp(10), dp(16), dp(16)) },
    )
    val address =
        EditText(this).apply {
            hint = "输入教务系统网址（https://…）"
            contentDescription = "学校网址输入"
            setSingleLine()
            inputType =
                android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
    root.addView(
        address,
        LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(dp(20), 0, dp(20), 0) },
    )
    root.addView(
        button("打开教务网址") {
            val url = address.text.toString().trim().let { if ("://" in it) it else "https://$it" }
            val uri = Uri.parse(url)
            if (
                uri.scheme !in listOf("https", "http") ||
                    uri.host.isNullOrBlank() ||
                    url.any { it.isWhitespace() }
            ) {
                address.error = "请输入有效的网址"
            } else {
                schoolName = "自定义教务系统"
                schoolUrl = url
                schoolType = ""
                navigate("web")
            }
        },
        LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(dp(16), dp(4), dp(16), dp(12)) },
    )
    val all =
        runCatching {
                JsonParser.parseString(
                        assets.open("schools.json").bufferedReader().use { it.readText() }
                    )
                    .asJsonObject
                    .getAsJsonArray("data")
                    .map { it.asJsonObject }
            }
            .getOrDefault(emptyList())
    var shown = all
    val list =
        ListView(this).apply {
            dividerHeight = 1
            divider =
                android.graphics.drawable.ColorDrawable(
                    if (darkTheme()) 0xff3b3d46.toInt() else 0xffe7e8ed.toInt()
                )
            background =
                rounded(
                    if (darkTheme()) 0xff25262d.toInt() else android.graphics.Color.WHITE,
                    dp(23).toFloat(),
                )
            clipToOutline = true
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isVerticalScrollBarEnabled = false
        }
    val adapter =
        object :
            ArrayAdapter<String>(
                this,
                android.R.layout.simple_list_item_2,
                android.R.id.text1,
                all.map { it.get("name").asString }.toMutableList(),
            ) {
            override fun getView(
                position: Int,
                convertView: android.view.View?,
                parent: android.view.ViewGroup,
            ): android.view.View =
                super.getView(position, convertView, parent).apply {
                    val school = shown[position]
                    findViewById<TextView>(android.R.id.text1).apply {
                        text = school.get("name").asString
                        textSize = 16f
                        setTextColor(ink(0xff202128.toInt()))
                    }
                    findViewById<TextView>(android.R.id.text2).apply {
                        val type =
                            school.get("type")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
                        text =
                            when {
                                type.startsWith("zf") -> "正方教务"
                                type.startsWith("qz") -> "强智教务"
                                type.contains("kingo") || type == "kg_zx" -> "青果教务"
                                type.contains("shuwei") -> "树维教务"
                                type.startsWith("urp") -> "URP 教务"
                                type == "jz" -> "金智教务"
                                else -> "学校教务"
                            }
                        textSize = 12f
                        setTextColor(ink(0xff858896.toInt()))
                    }
                    minimumHeight = dp(64)
                }
        }
    list.adapter = adapter
    root.addView(
        list,
        LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(16), 0, dp(16), dp(16)) },
    )
    edit.doAfterTextChanged { s ->
        val q = s.toString().trim()
        shown =
            all.filter {
                it.get("name").asString.contains(q, true) ||
                    it.get("sortKey")?.asString?.contains(q, true) == true
            }
        adapter.clear()
        adapter.addAll(shown.map { it.get("name").asString })
    }
    list.setOnItemClickListener { _, _, i, _ ->
        val school = shown[i]
        schoolName = school.get("name").asString
        schoolUrl = school.get("url").asString
        schoolType = school.get("type")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
        navigate("web")
    }
}

@android.annotation.SuppressLint("SetJavaScriptEnabled")
internal fun MainActivity.showWeb() {
    var desktop = data.settings[BrowserMode.KEY] == "true"
    val toolbar =
        com.google.android.material.appbar.MaterialToolbar(this).apply {
            title = schoolName
            if (title.isNullOrBlank()) title = "教务导入"
            setNavigationIcon(com.itimetable.lab.R.drawable.ic_arrow_back_black_24)
            setNavigationOnClickListener { back() }
            menu.add(0, 1, 0, "导入").setShowAsAction(2)
            menu.add(0, 2, 1, "打开网址").setShowAsAction(1)
            menu.add(0, 3, 2, "刷新页面")
            menu.add(0, 4, 3, if (desktop) "手机" else "桌面").apply {
                isCheckable = true
                isChecked = desktop
                setShowAsAction(2)
            }
            setOnMenuItemClickListener { item ->
                if (item.itemId == 3) {
                    webView?.reload()
                    return@setOnMenuItemClickListener true
                }
                if (item.itemId == 4) {
                    desktop = !desktop
                    item.isChecked = desktop
                    item.title = if (desktop) "手机" else "桌面"
                    webView?.let { web ->
                        web.settings.userAgentString =
                            if (desktop)
                                BrowserMode.desktopAgent(
                                    WebSettings.getDefaultUserAgent(this@showWeb)
                                )
                            else WebSettings.getDefaultUserAgent(this@showWeb)
                        web.settings.useWideViewPort = desktop
                        web.settings.loadWithOverviewMode = desktop
                        web.setInitialScale(0)
                        web.reload()
                    }
                    val enabled = desktop
                    vm.change(com.itimetable.lab.integration.RefreshScope.NONE) {
                        setting(BrowserMode.KEY, enabled.toString())
                    }
                    return@setOnMenuItemClickListener true
                }
                if (item.itemId == 2) {
                    editTextDialog(
                        "教务系统网址",
                        webView?.url?.takeIf { it.startsWith("http") } ?: schoolUrl,
                    ) { entered ->
                        val value = entered.trim()
                        val uri = Uri.parse(value)
                        require(
                            uri.scheme in listOf("http", "https") &&
                                !uri.host.isNullOrBlank() &&
                                value.none { it.isWhitespace() }
                        ) {
                            "请输入有效的 http 或 https 教务网址"
                        }
                        schoolUrl = value
                        webView?.loadUrl(value)
                    }
                    return@setOnMenuItemClickListener true
                }
                val activeWeb = webView
                activeWeb?.evaluateJavascript(
                    assets.open("course-page.js").bufferedReader().use { it.readText() }
                ) { json ->
                    if (webView !== activeWeb || screen != "web") return@evaluateJavascript
                    runCatching { JsonParser.parseString(json).asString }
                        .onSuccess { parseText(it) }
                        .onFailure { error(it) }
                }
                true
            }
        }
    if (glassEnabled()) {
        addGlassHeader(toolbar)
        applyContentInsets(72)
    } else root.addView(toolbar, LinearLayout.LayoutParams(-1, dp(56)))
    webView?.destroy()
    val web = WebView(this)
    webView = web
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.settings.userAgentString =
        if (desktop) BrowserMode.desktopAgent(WebSettings.getDefaultUserAgent(this))
        else WebSettings.getDefaultUserAgent(this)
    web.settings.useWideViewPort = desktop
    web.settings.loadWithOverviewMode = desktop
    web.settings.allowFileAccess = false
    web.settings.allowContentAccess = false
    web.settings.builtInZoomControls = true
    web.settings.displayZoomControls = false
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
    web.webViewClient =
        object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                return request.url.scheme !in listOf("http", "https")
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) toast("网页加载失败，请检查网络或教务系统地址")
            }
        }
    root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
    if (schoolUrl.startsWith("http://") || schoolUrl.startsWith("https://")) web.loadUrl(schoolUrl)
    else {
        web.loadDataWithBaseURL(
            null,
            "<meta charset='utf-8'><p>点击上方「打开网址」，输入学校教务系统网址。登录并打开课表页面后，点击「导入」。也可使用保存的 HTML、CSV 或备份文件。</p>",
            "text/html",
            "utf-8",
            null,
        )
    }
}

internal fun MainActivity.importShareCode(code: String) {
    // Accept embedded backup/CSV data immediately; remote share protocol is handled separately.
    if (code.contains("课程名称") || code.trimStart().startsWith("{")) {
        parseText(code)
        return
    }
    val token = Regex("[A-Za-z0-9]{6,}").findAll(code).lastOrNull()?.value
    if (token == null) {
        toast("没有识别到分享口令")
        return
    }
    fetchShareCode(token)
}
