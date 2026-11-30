package com.itimetable.lab.ui

import android.content.*
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.gson.Gson
import com.itimetable.lab.R
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.ui.LabDialogBuilder as MaterialAlertDialogBuilder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

class MainActivity : AppCompatActivity() {
    internal val vm: MainViewModel by viewModels()
    internal lateinit var data: Snapshot
    internal lateinit var root: LinearLayout
    internal lateinit var glassScene: GlassScene
    internal var systemBarInsets = androidx.core.graphics.Insets.NONE
    internal var keyboardBottomInset = 0
    internal var contentTopInsetDp = 0
    internal var screen = "schedule"
    internal var settingsQuery = ""
    internal val history = mutableListOf<String>()
    internal var selectedWeek = 0
    internal var selectedDate: LocalDate? = null
    internal var draft = CourseDraft()
    internal var editingId = 0L
    internal var importMode = "backup"
    internal var pendingExport = ""
    internal var pendingFilename = ""
    internal var lastPreview: ParsedSchedule? = null
    internal var webView: android.webkit.WebView? = null
    internal var schoolName = ""
    internal var schoolUrl = ""
    internal var schoolType = ""
    internal var widgetStyleKind = "week"
    internal var clockJob: Job? = null
    internal var editorSheet: BottomSheetDialog? = null
    internal var agendaSheet: BottomSheetDialog? = null
    internal var agendaDraft = AgendaDraft()
    internal var courseDraftBaseline: String? = null
    internal var agendaDraftBaseline: String? = null
    internal var agendaEditingId = 0L
    internal var agendaDate: LocalDate = LocalDate.now()
    internal var agendaCompletedExpanded = true
    internal var agendaAnimateNext = false
    internal val agendaMovePositions = mutableMapOf<String, Int>()
    private var knownAgendaToday = LocalDate.now()
    internal var agendaPermissionRefresh: (() -> Unit)? = null
    internal val reminderRingtonePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) handlePickedReminderSound(it.data)
        }
    internal var datePopover: PopupWindow? = null
    internal val agendaNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            agendaPermissionRefresh?.invoke()
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    com.itimetable.lab.integration.AgendaScheduler.reschedule(this@MainActivity)
                }
            }
        }
    internal var themeSheet: BottomSheetDialog? = null
    internal var wallpaperSheet: BottomSheetDialog? = null
    internal var wallpaperLoading = false
    internal var preservingWallpaperDraft = false
    internal var themePickerOpen = false
    internal var themeRefresh: (() -> Unit)? = null
    internal val wallpaperLoader by lazy { WallpaperLoader(this) }
    private var renderedScreen = ""
    private var interactionUntil = 0L
    private val deferredRender = Runnable { render() }

    internal fun deferUiRefresh(milliseconds: Long) {
        interactionUntil = android.os.SystemClock.uptimeMillis() + milliseconds
    }

    private val scrollPositions = mutableMapOf<String, Int>()
    private val listScrollStates = mutableMapOf<String, android.os.Parcelable>()
    internal val chooseFile =
        registerForActivityResult(ImportDocument()) { uri -> if (uri != null) readImport(uri) }
    internal val chooseSmartImage =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) readSmartImage(uri)
        }
    internal val chooseSmartFile =
        registerForActivityResult(ImportDocument()) { uri -> if (uri != null) readSmartFile(uri) }
    internal val chooseBackground =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                editWallpaper(uri)
            }
        }
    internal val chooseEmptyImage =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                setOption("emptyImage", uri.toString())
            }
        }
    internal val createFile =
        registerForActivityResult(ExportDocument()) { uri ->
            if (uri != null)
                runCatching {
                        (contentResolver.openOutputStream(uri) ?: error("无法写入所选文件")).use {
                            it.write(pendingExport.toByteArray(Charsets.UTF_8))
                        }
                    }
                    .onSuccess { toast("已保存：$pendingFilename") }
                    .onFailure { error(it) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = column()
        glassScene = GlassScene(this, root)
        setContentView(glassScene)
        configureContinuousWindow()
        savedInstanceState?.let {
            screen = it.getString("screen", "schedule")
            it.getString("wallpaperEdit")?.let { json ->
                vm.wallpaperEdit =
                    runCatching { Gson().fromJson(json, WallpaperEdit::class.java) }.getOrNull()
            }
            selectedWeek = it.getInt("week", 0)
            selectedDate =
                it.getString("selectedDate")?.let { value ->
                    runCatching { LocalDate.parse(value) }.getOrNull()
                }
            editingId = it.getLong("courseId")
            agendaEditingId = it.getLong("agendaId")
            courseDraftBaseline = it.getString("courseDraftBaseline")
            agendaDraftBaseline = it.getString("agendaDraftBaseline")
            agendaDraft =
                runCatching {
                        Gson().fromJson(it.getString("agendaDraft"), AgendaDraft::class.java)
                    }
                    .getOrNull() ?: AgendaDraft()
            agendaDate =
                runCatching { LocalDate.parse(it.getString("agendaDate")) }
                    .getOrDefault(LocalDate.now())
            draft =
                runCatching { Gson().fromJson(it.getString("draft"), CourseDraft::class.java) }
                    .getOrDefault(CourseDraft())
            history.addAll(it.getStringArrayList("history").orEmpty())
            importMode = it.getString("importMode", "backup")
            schoolName = it.getString("schoolName", "")
            schoolUrl = it.getString("schoolUrl", "")
            schoolType = it.getString("schoolType", "")
            agendaCompletedExpanded = it.getBoolean("agendaCompletedExpanded", true)
            knownAgendaToday =
                it.getString("knownAgendaToday")?.let(LocalDate::parse) ?: LocalDate.now()
            widgetStyleKind = it.getString("widgetStyleKind", "week")
            pendingFilename = it.getString("pendingFilename", "")
            pendingExport =
                runCatching {
                        java.io
                            .File(cacheDir, "pending-export.txt")
                            .takeIf { f -> f.exists() }
                            ?.readText()
                    }
                    .getOrNull()
                    .orEmpty()
            settingsQuery = it.getString("settingsQuery", "")
            themePickerOpen = it.getBoolean("themePickerOpen", false)
        }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    back()
                }
            },
        )
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                com.itimetable.lab.integration.AgendaCompletion.changes.collect {
                    val today = LocalDate.now()
                    if (knownAgendaToday != today) {
                        if (agendaDate == knownAgendaToday) agendaDate = today
                        knownAgendaToday = today
                        if (::data.isInitialized && screen == "agenda") render()
                    }
                    vm.reload()
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                com.itimetable.lab.integration.AgendaAlarmService.state.collect {
                    if (screen == "agenda" && ::data.isInitialized) render()
                }
            }
        }
        lifecycleScope.launch {
            vm.state.collect { snapshot ->
                if (snapshot != null) {
                    data = snapshot
                    val today = LocalDate.now()
                    if (knownAgendaToday != today && agendaDate == knownAgendaToday)
                        agendaDate = today
                    knownAgendaToday = today
                    com.itimetable.lab.integration.ReminderFeedback.cache(
                        this@MainActivity,
                        snapshot.settings,
                    )
                    if (intent.hasExtra("agendaEventId")) {
                        val at = intent.getLongExtra("agendaStart", 0L)
                        if (at > 0)
                            agendaDate =
                                java.time.Instant.ofEpochMilli(at)
                                    .atZone(java.time.ZoneId.systemDefault())
                                    .toLocalDate()
                        intent.removeExtra("agendaEventId")
                        intent.removeExtra("agendaStart")
                        screen = "agenda"
                        history.clear()
                    }
                    val widgetTable = intent.getLongExtra("widgetTable", -1L)
                    if (widgetTable >= 0) {
                        intent.removeExtra("widgetTable")
                        if (
                            screen != "editor" &&
                                screen != "agendaEditor" &&
                                data.tables.any { it.id == widgetTable } &&
                                data.table.id != widgetTable
                        ) {
                            selectedWeek = 0
                            vm.change { setting("currentTable", widgetTable.toString()) }
                            return@collect
                        }
                    }
                    handleWidgetCreate(intent)
                    run {
                        val mode =
                            when (data.settings["theme"]) {
                                "浅色" -> AppCompatDelegate.MODE_NIGHT_NO
                                "深色" -> AppCompatDelegate.MODE_NIGHT_YES
                                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                            }
                        if (AppCompatDelegate.getDefaultNightMode() != mode)
                            AppCompatDelegate.setDefaultNightMode(mode)
                        val locales = LocaleListCompat.forLanguageTags(languageCode(data.settings))
                        if (AppCompatDelegate.getApplicationLocales() != locales)
                            AppCompatDelegate.setApplicationLocales(locales)
                    }
                    if (selectedWeek == 0)
                        selectedWeek =
                            Rules.week(data.table.startDate).coerceIn(1, data.table.maxWeek)
                    render()
                }
            }
        }
        lifecycleScope.launch {
            vm.error.collect {
                if (it != null) {
                    message("操作未完成", it)
                    vm.error.value = null
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.intelligence.updates.collect {
                    if (
                        ::data.isInitialized &&
                            screen in
                                listOf("smartImport", "smartReview", "assistant", "aiSettings")
                    ) {
                        if (screen == "smartImport" && vm.intelligence.showReview) {
                            vm.intelligence.showReview = false
                            navigate("smartReview")
                        } else render()
                    }
                }
            }
        }
        if (
            intent?.data != null &&
                intent.action !in listOf("itimetable.OPEN_AGENDA", "add_schedule", "add_course")
        ) {
            importMode = "backup"
            lifecycleScope.launch {
                vm.state.firstNotNull()
                readImport(intent.data!!)
            }
        }
    }

    private suspend fun kotlinx.coroutines.flow.StateFlow<Snapshot?>.firstNotNull() {
        first { it != null }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val browser = webView
        if (screen == "web" && browser != null) {
            // Keep the live document, including POST navigation, session storage and form state.
            androidx.core.view.ViewCompat.requestApplyInsets(glassScene)
            browser.requestLayout()
            browser.invalidate()
            glassScene.refreshBackdrop()
        } else {
            // Other screens retain their existing resource and saved-draft recreation behavior.
            recreate()
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        vm.intelligence.saveDraft(applicationContext)
        out.putString("screen", screen)
        out.putString("settingsQuery", settingsQuery)
        out.putInt("week", selectedWeek)
        out.putString("selectedDate", selectedDate?.toString())
        out.putBoolean("themePickerOpen", themePickerOpen)
        out.putLong("courseId", editingId)
        out.putLong("agendaId", agendaEditingId)
        out.putString("courseDraftBaseline", courseDraftBaseline)
        out.putString("agendaDraftBaseline", agendaDraftBaseline)
        out.putString("agendaDate", agendaDate.toString())
        out.putBoolean("agendaCompletedExpanded", agendaCompletedExpanded)
        out.putString("knownAgendaToday", knownAgendaToday.toString())
        out.putString("agendaDraft", Gson().toJson(agendaDraft))
        out.putString("draft", Gson().toJson(draft))
        out.putStringArrayList("history", ArrayList(history))
        out.putString("importMode", importMode)
        out.putString("schoolName", schoolName)
        out.putString("schoolUrl", schoolUrl)
        out.putString("schoolType", schoolType)
        out.putString("widgetStyleKind", widgetStyleKind)
        out.putString("pendingFilename", pendingFilename)
        vm.wallpaperEdit?.let { out.putString("wallpaperEdit", Gson().toJson(it)) }
        if (pendingExport.isNotBlank())
            java.io.File(cacheDir, "pending-export.txt").writeText(pendingExport)
    }

    override fun onDestroy() {
        preservingWallpaperDraft = !isFinishing
        wallpaperSheet?.dismiss()
        wallpaperSheet = null
        datePopover?.dismiss()
        datePopover = null
        agendaSheet?.setOnDismissListener(null)
        agendaSheet?.dismiss()
        agendaSheet = null
        agendaPermissionRefresh = null
        editorSheet?.setOnDismissListener(null)
        editorSheet?.dismiss()
        editorSheet = null
        themeSheet?.setOnDismissListener(null)
        themeSheet?.dismiss()
        themeSheet = null
        themeRefresh = null
        if (::root.isInitialized) root.removeCallbacks(deferredRender)
        clockJob?.cancel()
        webView?.destroy()
        wallpaperLoader.clear()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            com.itimetable.lab.integration.AgendaCompletion.reconcile(this@MainActivity)
        }
        vm.reload()
        agendaPermissionRefresh?.invoke()
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                com.itimetable.lab.integration.SystemRefresh.update(this@MainActivity)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::data.isInitialized) {
            val wanted = intent.getLongExtra("widgetTable", -1)
            if (
                screen != "editor" &&
                    screen != "agendaEditor" &&
                    wanted >= 0 &&
                    wanted != data.table.id &&
                    data.tables.any { it.id == wanted }
            ) {
                vm.change { setting("currentTable", wanted.toString()) }
            } else handleWidgetCreate(intent)
        }
        if (intent.hasExtra("agendaEventId")) {
            val at = intent.getLongExtra("agendaStart", 0L)
            if (at > 0)
                agendaDate =
                    java.time.Instant.ofEpochMilli(at)
                        .atZone(java.time.ZoneId.systemDefault())
                        .toLocalDate()
            intent.removeExtra("agendaEventId")
            intent.removeExtra("agendaStart")
            if (screen != "agendaEditor" && screen != "editor") {
                screen = "agenda"
                history.clear()
                render()
            }
        }
    }

    private fun handleWidgetCreate(message: Intent) {
        val agenda =
            message.action == "add_schedule" || message.getBooleanExtra("widgetCreateAgenda", false)
        val course =
            message.action == "add_course" || message.getBooleanExtra("widgetCreateCourse", false)
        if (!agenda && !course) return
        message.removeExtra("widgetCreateAgenda")
        message.removeExtra("widgetCreateCourse")
        message.action = null
        message.data = null
        // A repeated launcher action must never replace an open, unsaved form.
        if (screen == "agendaEditor" || screen == "editor") {
            message.removeExtra("widgetTable")
            return
        }
        if (agenda) newAgenda() else newCourse()
    }

    internal fun navigate(destination: String) {
        if (destination == "editor" && screen != "editor")
            courseDraftBaseline = Gson().toJson(draft)
        if (destination == "agendaEditor" && screen != "agendaEditor")
            agendaDraftBaseline = Gson().toJson(agendaDraft)
        clockJob?.cancel()
        history.add(screen)
        scrollPositions.remove(destination)
        screen = destination
        render()
    }

    internal fun back() {
        if (closeSettingsSearch()) return
        if (screen == "web" && webView?.canGoBack() == true) {
            webView?.goBack()
            return
        }
        if (screen == "editor") {
            MaterialAlertDialogBuilder(this)
                .setMessage("需要保存当前的编辑吗？")
                .setNegativeButton("离开") { _, _ -> leave() }
                .setPositiveButton("留下", null)
                .show()
            return
        }
        leave()
    }

    internal fun leave() {
        clockJob?.cancel()
        if (history.isNotEmpty()) {
            screen = history.removeAt(history.lastIndex)
            render()
        } else if (screen != "schedule") {
            screen = "schedule"
            render()
        } else finish()
    }

    internal fun render() {
        if (!::data.isInitialized) return
        // Background agenda updates must not recreate an authenticated browser page.
        if (screen == "web" && renderedScreen == "web" && webView?.isAttachedToWindow == true)
            return
        val keepSettingsFocus = screen == "settings" && glassScene.chrome.findViewWithTag<EditText>("settings_search")?.hasFocus() == true
        datePopover?.dismiss()
        datePopover = null
        if (screen != "agendaEditor") {
            agendaSheet?.setOnDismissListener(null)
            agendaSheet?.dismiss()
            agendaSheet = null
            agendaPermissionRefresh = null
        }
        if (screen != "editor") {
            editorSheet?.setOnDismissListener(null)
            editorSheet?.dismiss()
            editorSheet = null
        }
        val wait = interactionUntil - android.os.SystemClock.uptimeMillis()
        if (renderedScreen == screen && wait > 0) {
            root.removeCallbacks(deferredRender)
            root.postDelayed(deferredRender, wait)
            return
        }
        root.removeCallbacks(deferredRender)
        interactionUntil = 0L
        if (renderedScreen.isNotBlank())
            scrollPositions[renderedScreen] =
                (root.findViewWithTag<View>("page_scroll") as? ScrollView)?.scrollY ?: 0
        (root.findViewWithTag<View>("page_list") as? ListView)?.onSaveInstanceState()?.let {
            listScrollStates[renderedScreen] = it
        }
        val oldScroll = scrollPositions[screen] ?: 0
        if (renderedScreen == "agenda" && screen == "agenda") captureAgendaPositions()
        else {
            agendaAnimateNext = false
            agendaMovePositions.clear()
        }
        renderedScreen = screen
        if (screen !in listOf("web", "smartImport", "smartReview", "aiSettings")) {
            webView?.destroy()
            webView = null
        }
        wallpaperLoader.cancel(root)
        root.removeAllViews()
        glassScene.configure(
            glassEnabled(),
            data.settings["reduceTransparency"] == "true",
            data.settings["reduceMotion"] == "true",
        )
        applyContentInsets(if (glassEnabled()) 0 else 4)
        root.setBackgroundColor(pageColor())
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = !darkTheme()
        WindowCompat.getInsetsController(window, root).isAppearanceLightNavigationBars =
            !darkTheme()
        if (screen != "clock") window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        when (screen) {
            "schedule" -> showSchedule()
            "editor" -> showReferenceEditor()
            "tableSettings" -> showTableSettings()
            "appearance" -> showAppearance()
            "scheduleDisplay" -> showScheduleDisplay()
            "tables" -> showTables()
            "courses" -> showCourses()
            "times" -> showTimes()
            "settings" -> showSettings()
            "appearanceHub" -> showAppearanceHub()
            "remindersHub" -> showRemindersHub()
            "dataHub" -> showDataHub()
            "agenda" -> showAgenda()
            "agendaSettings" -> showAgendaSettings()
            "agendaEditor" -> showAgendaEditor()
            "glassSettings" -> showGlassSettings()
            "generalSettings" -> showGeneralSettings()
            "reminderSettings" -> showReminderSettings()
            "reminderFeedback" -> showReminderFeedback()
            "advanced" -> showAdvanced()
            "import" -> showImport()
            "smartImport" -> showSmartImport()
            "smartReview" -> showSmartReview()
            "smartStatus" -> showSmartStatus()
            "assistant" -> showAssistant()
            "aiSettings" -> showAiSettings()
            "fileImport" -> showReferenceImport()
            "schools" -> showSchools()
            "web" -> showWeb()
            "clock" -> showClock()
            "widget" -> showWidgetConfig()
            "widgetStyle" -> showWidgetStyle()
            "about" -> showAbout()
            "help" -> showHelp()
            "shift" -> showShift()
            else -> showSchedule()
        }
        localizeTree(root)
        updateGlassDock()
        addSettingsSearch(keepSettingsFocus)
        if (themePickerOpen) showThemePicker()
        if (vm.wallpaperEdit != null) resumeWallpaperEditor()
        if (oldScroll > 0)
            (root.findViewWithTag<View>("page_scroll") as? ScrollView)?.post {
                (root.findViewWithTag<View>("page_scroll") as? ScrollView)?.scrollTo(0, oldScroll)
            }
        listScrollStates[screen]?.let { state ->
            (root.findViewWithTag<View>("page_list") as? ListView)?.let { list ->
                list.post { list.onRestoreInstanceState(state) }
            }
        }
    }

    internal fun page(
        title: String,
        action: String? = null,
        onAction: (() -> Unit)? = null,
    ): LinearLayout = insetPage(title, action, onAction)

    internal fun clearGridSelection() {
        root.findViewWithTag<ScheduleView>("schedule_view")?.clearCreation()
    }

    internal fun previewScheduleWeek(value: Int?) {
        val current = value ?: selectedWeek
        glassScene.chrome.findViewWithTag<TextView>("schedule_header_week")?.text =
            "第 $current 周  ·  ${if(value==null)scheduleDateStatus() else "浏览中"}  ⌄"
        glassScene.chrome.findViewWithTag<TextView>("schedule_header_date")?.text =
            (if (value == null) scheduleDate() else Rules.weekStart(data.table.startDate, current))
                .format(DateTimeFormatter.ofPattern("M月d日"))
    }

    internal fun toast(text: String) {
        if (::glassScene.isInitialized) notice(text)
        else Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    internal fun saveStyle(block: Style.() -> Unit) {
        val tableId = data.table.id
        vm.change(com.itimetable.lab.integration.RefreshScope.WIDGETS) {
            updateStyle(tableId, block)
        }
    }

    internal fun setOption(key: String, value: String) {
        val refresh =
            when {
                key in
                    setOf(
                        "liquidGlass",
                        "reduceMotion",
                        "reduceTransparency",
                        "bottomSpace",
                        "showEmpty",
                        "emptyImage",
                        "clockSeconds",
                        "clock12",
                    ) -> com.itimetable.lab.integration.RefreshScope.NONE
                key == "theme" || key.startsWith("widget") ->
                    com.itimetable.lab.integration.RefreshScope.WIDGETS
                else -> com.itimetable.lab.integration.RefreshScope.ALL
            }
        vm.change(refresh) { setting(key, value) }
    }

    internal fun editTextDialog(
        title: String,
        value: String = "",
        multiline: Boolean = false,
        onSave: (String) -> Unit,
    ) {
        val (sheet, body) = iosSheet(title)
        val edit =
            EditText(this).apply {
                setText(value)
                hint = title
                textSize = 16f
                setTextColor(ink(0xff202128.toInt()))
                setSingleLine(!multiline)
                if (multiline) minLines = 3
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background =
                    rounded(
                        if (darkTheme()) 0xff25262d.toInt() else android.graphics.Color.WHITE,
                        dp(16).toFloat(),
                    )
            }
        body.addView(edit, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        body.sheetSave(this) {
            runCatching { onSave(edit.text.toString()) }
                .onSuccess { sheet.dismiss() }
                .onFailure { error(it) }
        }
        sheet.present()
    }

    internal fun select(
        title: String,
        options: List<String>,
        selected: Int = -1,
        onSelect: (Int) -> Unit,
    ) {
        val (sheet, body) = iosSheet(title)
        val list = column()
        options.forEachIndexed { index, label ->
            list.setting(label, value = if (index == selected) "✓" else "") {
                sheet.dismiss()
                onSelect(index)
            }
        }
        body.addView(
            InsetScrollView(this).apply {
                addView(list)
                isVerticalScrollBarEnabled = false
            },
            LinearLayout.LayoutParams(-1, minOf(dp(360), dp(56) * options.size)).apply {
                topMargin = dp(10)
            },
        )
        sheet.present()
    }

    internal fun showSchedule() {
        val style = data.style
        applyTimetableBackground(root, style)
        val bar = row().apply { setPadding(dp(16), 0, 0, 0) }
        val labels = column().apply { setOnClickListener { showWeekPicker() } }
        labels.addView(
            text(
                scheduleDate().format(DateTimeFormatter.ofPattern("yyyy/M/d")),
                20f,
                style.textColor,
                true,
            )
        )
        labels.addView(text("第 $selectedWeek 周  ${scheduleDateStatus()}", 14f, style.textColor))
        bar.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        listOf(
                Triple(R.drawable.ic_outline_add_24, "添加课程", { newCourse() }),
                Triple(R.drawable.ic_twotone_download_24, "导入课表", { navigate("import") }),
                Triple(R.drawable.ic_outline_share1_24, "分享课表", { showExport() }),
                Triple(R.drawable.ic_outline_more_vert_24, "更多", { showMore() }),
            )
            .forEach { (res, label, action) ->
                bar.addView(
                    icon(res, label, action).apply {
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        imageTintList =
                            android.content.res.ColorStateList.valueOf(ink(style.textColor))
                        if (label == "导入课表") setOnClickListener { showImportMenu(this) }
                        if (label == "分享课表") setOnClickListener { showExportMenu(this) }
                    },
                    LinearLayout.LayoutParams(dp(48), dp(48)),
                )
            }
        if (glassEnabled()) showGlassScheduleHeader()
        else root.addView(bar, LinearLayout.LayoutParams(-1, dp(56)))
        val grid =
            ScheduleView(
                this,
                data,
                selectedWeek,
                { courses ->
                    if (courses.size == 1) {
                        val c = courses.first()
                        if (c.course.id < 0)
                            data.agendaEvents
                                .firstOrNull { it.id == -c.course.id }
                                ?.let {
                                    agendaDate =
                                        Rules.courseDate(
                                            data.table.startDate,
                                            selectedWeek,
                                            c.sessions.first().meeting.day,
                                        )
                                    showAgendaDetail(it)
                                }
                        else showCourse(c)
                    } else
                        select("重叠课程", courses.map { it.course.name }) { i ->
                            val c = courses[i]
                            if (c.course.id < 0)
                                data.agendaEvents
                                    .firstOrNull { it.id == -c.course.id }
                                    ?.let {
                                        agendaDate =
                                            Rules.courseDate(
                                                data.table.startDate,
                                                selectedWeek,
                                                c.sessions.first().meeting.day,
                                            )
                                        showAgendaDetail(it)
                                    }
                            else showCourse(c)
                        }
                },
                { d, n -> newCourse(d, n) },
                { w ->
                    selectedWeek = w.coerceIn(1, data.table.maxWeek)
                    render()
                },
                glassEnabled(),
                selectedDate,
                { date ->
                    selectedDate = date
                    render()
                    showDateCourses(date)
                },
                { range -> newCourse(range.day, range.start, range.span) },
                { preview -> previewScheduleWeek(preview) },
            )
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        showSmartReminder()
    }

    internal fun showWeekPicker() {
        clearGridSelection()
        val body = column().apply { setPadding(dp(24), dp(16), dp(24), dp(16)) }
        val sheet = GuardedBottomSheetDialog(this)
        val heading = row()
        heading.addView(text("选择周数", 18f), LinearLayout.LayoutParams(0, -2, 1f))
        val current = text(weekLabel(selectedWeek), 14f, ink(0xff646778.toInt()))
        heading.addView(current)
        body.addView(heading)
        val slider =
            WeekSlider(this, data.table.maxWeek, selectedWeek).apply {
                onWeekChanged = { week ->
                    selectedWeek = week
                    current.text = weekLabel(week)
                }
                onTouchFinished = { sheet.dismiss() }
            }
        body.addView(slider, LinearLayout.LayoutParams(-1, dp(48)))
        body.addView(
            button("回到本周") {
                selectedWeek = Rules.week(data.table.startDate).coerceIn(1, data.table.maxWeek)
                sheet.dismiss()
                render()
            }
        )
        body.addView(
            button("修改当前周") {
                sheet.dismiss()
                editTextDialog("当前周数", Rules.week(data.table.startDate).toString()) { s ->
                    val w = s.toInt()
                    require(w in 1..data.table.maxWeek) { "周数超出学期范围" }
                    val firstDay = Rules.date(data.table.startDate).dayOfWeek
                    val date =
                        LocalDate.now()
                            .with(java.time.temporal.TemporalAdjusters.previousOrSame(firstDay))
                            .minusWeeks((w - 1).toLong())
                    vm.change { dao.update(data.table.copy(startDate = date.toString())) }
                    selectedWeek = w
                }
            }
        )
        applyGlassSheet(sheet, body)
        sheet.setOnDismissListener { render() }
        sheet.show()
    }

    internal fun showMore() {
        clearGridSelection()
        showReferenceMore()
    }

    internal fun newTable() {
        editTextDialog("新建课表", "未命名") { name ->
            require(name.isNotBlank()) { "课表名称不能为空" }
            selectedWeek = 0
            vm.change {
                val prefs = settings()
                val defaults =
                    runCatching { gson.fromJson(prefs["defaultTable"], Table::class.java) }
                        .getOrNull()
                val id =
                    dao.insert(
                        defaults?.copy(
                            id = 0,
                            name = name,
                            startDate = Rules.monday(LocalDate.now()).toString(),
                            timeTableId = data.timeTables.first().id,
                        ) ?: Table(name = name, timeTableId = data.timeTables.first().id)
                    )
                setting("currentTable", id.toString())
            }
        }
    }
}
