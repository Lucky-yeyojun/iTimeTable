package com.itimetable.lab.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import com.google.gson.Gson
import com.itimetable.lab.R
import com.itimetable.lab.domain.*
import com.itimetable.lab.intelligence.*
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal const val AI_BLUE = 0xff526bdd.toInt()
internal const val AI_MUTED = 0xff838998.toInt()

internal class IntelligenceSession {
    val updates = MutableStateFlow(0L)
    var sourceText = ""
    var sourceGeometry: String? = null
    var sourceOriginalDisplay = ""
    var sourceName = ""
    var imageFile: String? = null
    var imported: SmartSchedule? = null
    var showReview = false
    var monday: LocalDate? = null
    var mondayConfirmed = false
    var token = java.util.UUID.randomUUID().toString()
    var busy = false
    var status = ""
    var question = ""
    var answer: AgentAnswer? = null
    var lastQuestion = ""
    var job: Job? = null
    var transportFactory: (() -> AiTransport)? = null
    val turns = mutableListOf<AssistantTurn>()
    var chatTableId = 0L

    fun saveDraft(context: android.content.Context) {
        runCatching {
            val value =
                com.google.gson
                    .JsonObject()
                    .apply {
                        addProperty("text", sourceText.take(SmartImport.MAX_TEXT))
                        addProperty("geometry", sourceGeometry)
                        addProperty("original", sourceOriginalDisplay)
                        addProperty("name", sourceName)
                        addProperty("image", imageFile)
                        add("schedule", Gson().toJsonTree(imported))
                        addProperty("monday", monday?.toString())
                        addProperty("confirmed", mondayConfirmed)
                        addProperty("token", token)
                    }
                    .toString()
                    .toByteArray(Charsets.UTF_8)
            require(value.size <= 512000)
            val file =
                android.util.AtomicFile(
                    java.io.File(context.noBackupFilesDir, "intelligence-draft")
                )
            val stream = file.startWrite()
            try {
                stream.write(value)
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
        }
    }

    fun restoreDraft(context: android.content.Context) {
        runCatching {
            val file = java.io.File(context.noBackupFilesDir, "intelligence-draft")
            if (!file.exists() || file.length() > 512000) return
            val value = com.google.gson.JsonParser.parseString(file.readText()).asJsonObject
            sourceText = value["text"]?.asString.orEmpty().take(SmartImport.MAX_TEXT)
            sourceGeometry = value["geometry"]?.takeUnless { it.isJsonNull }?.asString
            sourceOriginalDisplay = value["original"]?.asString.orEmpty()
            if (sourceText != sourceOriginalDisplay) sourceGeometry = null
            sourceName = value["name"]?.asString.orEmpty()
            imageFile =
                value["image"]
                    ?.takeUnless { it.isJsonNull }
                    ?.asString
                    ?.takeIf {
                        val image = java.io.File(it)
                        image.canonicalFile.parentFile == context.cacheDir.canonicalFile &&
                            image.name.startsWith("smart-source-") &&
                            image.isFile
                    }
            imported =
                value["schedule"]
                    ?.takeIf { it.isJsonObject }
                    ?.let { Gson().fromJson(it, SmartSchedule::class.java) }
            monday = value["monday"]?.takeUnless { it.isJsonNull }?.asString?.let(LocalDate::parse)
            mondayConfirmed = value["confirmed"]?.asBoolean == true
            token = value["token"]?.asString ?: token
        }
    }

    fun discardDraft(context: android.content.Context) {
        java.io.File(context.noBackupFilesDir, "intelligence-draft").delete()
        sourceText = ""
        sourceGeometry = null
        sourceOriginalDisplay = ""
        sourceName = ""
        imported = null
        showReview = false
        imageFile?.let { java.io.File(it).delete() }
        imageFile = null
        monday = null
        mondayConfirmed = false
        status = ""
    }

    fun changed() {
        updates.value++
    }

    fun review(source: SmartSchedule) {
        imported = source
        monday = SmartImport.monday(source)
        mondayConfirmed = false
        token = java.util.UUID.randomUUID().toString()
        showReview = true
        changed()
    }

    fun source(text: String, label: String) {
        val cleaned = SmartSourceText.clean(text)
        val displayed = SmartSourceText.display(cleaned)
        sourceGeometry = cleaned.takeIf { it != displayed }
        sourceText = displayed
        sourceOriginalDisplay = displayed
        sourceName = label
    }
}

internal fun MainActivity.aiCard(parent: LinearLayout, padding: Int = 18): LinearLayout =
    column().apply {
        background =
            GradientDrawable().apply {
                setColor(if (darkTheme()) 0xff252732.toInt() else Color.WHITE)
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), if (darkTheme()) 0x206d7aa2 else 0xc0ffffff.toInt())
            }
        setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }

internal fun MainActivity.aiHero(
    parent: LinearLayout,
    title: String,
    subtitle: String,
    icon: Int = R.drawable.ic_lucide_sparkles,
    compact: Boolean = false,
) {
    if (compact) {
        val card = aiCard(parent, 18)
        val heading = row()
        heading.addView(
            ImageView(this).apply {
                setImageResource(icon)
                setColorFilter(AI_BLUE)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background =
                    rounded(
                        if (darkTheme()) 0xff333d60.toInt() else 0xffedf0ff.toInt(),
                        dp(15).toFloat(),
                    )
            },
            LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(13) },
        )
        heading.addView(
            column().apply {
                addView(text(title, 18f, ink(0xff232936.toInt()), true))
                addView(
                    text(subtitle.replace('\n', ' '), 12f, AI_MUTED).apply {
                        setPadding(0, dp(5), 0, 0)
                        setLineSpacing(dp(3).toFloat(), 1f)
                    }
                )
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        card.addView(heading)
        return
    }
    val card = aiCard(parent, 22)
    val top = row()
    top.addView(
        ImageView(this).apply {
            setImageResource(icon)
            setColorFilter(AI_BLUE)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background =
                rounded(
                    if (darkTheme()) 0xff333d60.toInt() else 0xffedf0ff.toInt(),
                    dp(17).toFloat(),
                )
        },
        LinearLayout.LayoutParams(dp(48), dp(48)),
    )
    top.addView(text("iTimeTable · 智能体验", 11f, AI_MUTED).apply { setPadding(dp(13), 0, 0, 0) })
    card.addView(top)
    card.addView(
        text(title, 26f, ink(0xff232936.toInt()), true).apply {
            setPadding(0, dp(19), 0, dp(8))
            letterSpacing = -.035f
        }
    )
    card.addView(
        text(subtitle, 13f, ink(0xff798192.toInt())).apply { setLineSpacing(dp(4).toFloat(), 1f) }
    )
}

internal fun MainActivity.aiAction(label: String, action: () -> Unit) =
    button(label, action).apply {
        backgroundTintList = android.content.res.ColorStateList.valueOf(AI_BLUE)
        cornerRadius = dp(21)
        tag = "ai_action:" + label
    }

internal fun MainActivity.aiCaption(parent: LinearLayout, value: String, warning: Boolean = false) {
    parent.addView(
        text(value, 12f, if (warning) ink(0xffa76c29.toInt()) else AI_MUTED).apply {
            setPadding(dp(3), dp(2), dp(3), dp(14))
            setLineSpacing(dp(3).toFloat(), 1f)
        }
    )
}

internal fun MainActivity.aiField(
    parent: LinearLayout,
    label: String,
    value: String,
    multiline: Boolean = false,
    changed: (String) -> Unit,
): EditText {
    parent.addView(text(label, 12f, AI_MUTED).apply { setPadding(0, dp(12), 0, dp(5)) })
    return EditText(this).apply {
        contentDescription = label
        tag = "ai_input:" + label
        hint = if (multiline) "粘贴课表内容，保留已有信息即可…" else "未提供，可稍后完善"
        setText(value)
        setTextColor(ink(0xff263043.toInt()))
        setHintTextColor(0xffa6acb8.toInt())
        textSize = 14f
        setSingleLine(!multiline)
        if (multiline) {
            minLines = 4
            maxLines = 9
            gravity = Gravity.TOP
        }
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background =
            rounded(if (darkTheme()) 0xff30333f.toInt() else 0xfff4f5f9.toInt(), dp(13).toFloat())
        doAfterTextChanged { changed(it.toString()) }
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }
}

internal fun MainActivity.runIntelligence(block: suspend (DeepSeekClient) -> Unit) {
    val state = vm.intelligence
    if (state.busy) return
    val key = ApiKeyVault(this).read()
    if (state.transportFactory == null && (key == null || data.settings["aiEnabled"] != "true")) {
        LabDialogBuilder(this)
            .setTitle("开启智能体验")
            .setMessage("先在智能服务中配置自己的 DeepSeek API Key，并选择是否将所选内容发送给 AI。")
            .setNegativeButton("稍后", null)
            .setPositiveButton("去设置") { _, _ -> navigate("aiSettings") }
            .show()
        return
    }
    val usage = getSharedPreferences("intelligence_usage", android.content.Context.MODE_PRIVATE)
    val day = LocalDate.now().toString()
    val count = if (usage.getString("day", "") == day) usage.getInt("count", 0) else 0
    if (count >= 30 && state.transportFactory == null) {
        message("今日请求已达上限", "本机每天最多主动请求 30 次，明天会重置。可继续使用本地课表与导入。")
        return
    }
    usage.edit().putString("day", day).putInt("count", count + 1).apply()
    state.busy = true
    state.status = "正在整理，请稍候…"
    state.changed()
    state.job =
        vm.intelligenceScope.launch {
            try {
                val transport = state.transportFactory?.invoke() ?: DeepSeekTransport(key!!)
                block(
                    DeepSeekClient(transport) { used ->
                        usage
                            .edit()
                            .putLong("input", usage.getLong("input", 0) + used.input)
                            .putLong("output", usage.getLong("output", 0) + used.output)
                            .apply()
                    }
                )
                state.status = ""
            } catch (cancelled: CancellationException) {
                state.status = "已取消，未保存更改"
            } catch (failure: Exception) {
                state.status = failure.message ?: "请求未完成，请重试"
            } finally {
                state.busy = false
                state.changed()
            }
        }
}

internal fun MainActivity.aiProgress(parent: LinearLayout) {
    val state = vm.intelligence
    if (state.busy) {
        val row = row()
        row.addView(
            ProgressBar(this).apply {
                isIndeterminate = true
                indeterminateTintList = android.content.res.ColorStateList.valueOf(AI_BLUE)
            },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(12) },
        )
        row.addView(text(state.status, 13f, AI_MUTED), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(
            text("取消", 13f, AI_BLUE).apply {
                setPadding(dp(12), dp(12), 0, dp(12))
                setOnClickListener { state.job?.cancel() }
            }
        )
        parent.addView(row)
    } else if (state.status.isNotBlank()) aiCaption(parent, state.status, warning = true)
}

internal fun MainActivity.showAiSettings() {
    val body = page("智能服务")
    aiHero(body, "让课表更懂你", "连接你自己的 DeepSeek 服务。\n每次识别和询问，都由你主动发起。", compact = true)
    val group = aiCard(body)
    group.addView(text("DeepSeek", 17f, ink(0xff263043.toInt()), true))
    group.addView(
        text("deepseek-flash · 支持课表截图与文本", 12f, AI_MUTED).apply { setPadding(0, dp(5), 0, 0) }
    )
    val vault = ApiKeyVault(this)
    val storedKey = vault.read()
    val hasKey = storedKey != null
    val key = aiField(group, if (hasKey) "API Key（已保存，留空保留）" else "API Key", "") {}
    key.hint = "仅保存在本机，输入后自动隐藏"
    key.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    key.isSaveEnabled = false
    if (android.os.Build.VERSION.SDK_INT >= 26)
        key.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    val savedKeySummary =
        text(storedKey?.let { "已保存 · " + ApiKeyVault.masked(it) }.orEmpty(), 12f, AI_MUTED).apply {
            tag = "ai_saved_key"
            visibility = if (hasKey) View.VISIBLE else View.GONE
            setPadding(dp(3), dp(9), 0, dp(2))
        }
    group.addView(savedKeySummary)
    val consent =
        com.google.android.material.checkbox.MaterialCheckBox(this).apply {
            buttonTintList = android.content.res.ColorStateList.valueOf(AI_BLUE)
            text = "允许将我选中的内容发送至 DeepSeek"
            textSize = 12f
            setTextColor(ink(0xff626d81.toInt()))
            isChecked = data.settings["aiEnabled"] == "true"
            setPadding(0, dp(12), 0, dp(8))
        }
    group.addView(consent)
    aiCaption(group, "发送前可查看文字或裁剪截图。请勿包含账号、学号等信息；第三方可能按其政策将输入输出用于模型改进。")
    group.addView(
        text("查看 DeepSeek 开放平台隐私政策", 12f, AI_BLUE).apply {
            setPadding(0, dp(3), 0, dp(15))
            setOnClickListener {
                startActivity(
                    android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(
                            "https://cdn.deepseek.com/policies/zh-CN/deepseek-open-platform-privacy-policy.html"
                        ),
                    )
                )
            }
        }
    )
    group.addView(
        aiAction("保存配置") {
            runCatching {
                    if (key.text.isNotBlank()) vault.save(key.text.toString())
                    require(!consent.isChecked || vault.read() != null) { "请先填写 API Key" }
                    key.text.clear()
                    vault.read()?.let {
                        savedKeySummary.text = "已保存 · " + ApiKeyVault.masked(it)
                        savedKeySummary.visibility = View.VISIBLE
                    }
                    vm.change(com.itimetable.lab.integration.RefreshScope.NONE) {
                        setting("aiEnabled", consent.isChecked.toString())
                    }
                    notice("智能服务配置已保存")
                }
                .onFailure { error(it) }
        },
        LinearLayout.LayoutParams(-1, dp(46)),
    )
    val usage = getSharedPreferences("intelligence_usage", android.content.Context.MODE_PRIVATE)
    val stats = aiCard(body)
    stats.addView(text("用量与控制", 15f, ink(0xff263043.toInt()), true))
    stats.addView(
        text(
                "输入 " +
                    usage.getLong("input", 0) +
                    " · 输出 " +
                    usage.getLong("output", 0) +
                    " tokens",
                12f,
                AI_MUTED,
            )
            .apply { setPadding(0, dp(10), 0, dp(10)) }
    )
    aiCaption(stats, "本机每天最多发起 30 次请求。实际费用取决于内容与模型用量，以 DeepSeek 账单为准。")
    stats.addView(
        text("清除本机 API Key", 13f, 0xffce596b.toInt()).apply {
            setPadding(0, dp(6), 0, dp(4))
            setOnClickListener {
                LabDialogBuilder(this@showAiSettings)
                    .setTitle("清除 API Key？")
                    .setMessage("课程与日程会保留。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("清除") { _, _ ->
                        vault.clear()
                        vm.intelligence.job?.cancel()
                        vm.change(com.itimetable.lab.integration.RefreshScope.NONE) {
                            setting("aiEnabled", "false")
                        }
                    }
                    .show()
            }
        }
    )
}
