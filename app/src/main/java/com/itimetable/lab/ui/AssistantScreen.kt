package com.itimetable.lab.ui

import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import com.itimetable.lab.R
import com.itimetable.lab.domain.*
import com.itimetable.lab.intelligence.*
import java.time.LocalDate

internal data class AssistantTurn(val question: String, val answer: AgentAnswer)

internal fun MainActivity.showAssistant() {
    val state = vm.intelligence
    val body = page("课表助手", "设置") { navigate("aiSettings") }
    if (state.chatTableId != data.table.id) {
        if (state.busy) state.job?.cancel()
        state.turns.clear()
        state.answer = null
        state.chatTableId = data.table.id
    }
    if (state.turns.isEmpty()) {
        aiHero(body, "腾出时间，做喜欢的事", "问问课程安排，找一段空闲时间，\n或用一句话记下新的日程。")
        val quick = aiCard(body)
        quick.addView(text("从这里开始", 12f, AI_MUTED))
        for (question in listOf("明天有哪些课？", "帮我找明天下午一小时的空闲", "下周三19点开组会，提前30分钟提醒")) {
            quick.addView(
                text(question + "  ↗", 14f, ink(0xff546480.toInt())).apply {
                    setPadding(0, dp(13), 0, dp(13))
                    isEnabled = !state.busy
                    setOnClickListener {
                        state.question = question
                        state.changed()
                    }
                }
            )
        }
        val local = aiCard(body, 16)
        local.addView(text("今日速览", 14f, ink(0xff263043.toInt()), true))
        val day = TimetableTools(data).day(LocalDate.now())
        val warning = day["warning"].asString
        local.addView(
            text(
                    if (warning.isNotBlank()) warning
                    else {
                        val lines =
                            day["courses"]
                                .asJsonArray
                                .map { it.asJsonObject }
                                .map {
                                    it["name"].asString +
                                        "  ·  第 " +
                                        it["nodes"].asString +
                                        " 节" +
                                        if (it["start"].isJsonNull) "  ·  时间待设置"
                                        else "  ·  " + it["start"].asString
                                }
                        lines.joinToString("\n").ifBlank { "今天没有已排入的课程，留一点时间给自己。" }
                    },
                    12f,
                    AI_MUTED,
                )
                .apply {
                    setPadding(0, dp(9), 0, 0)
                    setLineSpacing(dp(5).toFloat(), 1f)
                }
        )
    }
    for (turn in state.turns) {
        val question = aiCard(body, 15)
        question.background =
            rounded(if (darkTheme()) 0xff333d60.toInt() else 0xffe9edff.toInt(), dp(20).toFloat())
        question.addView(text(turn.question, 14f, ink(0xff364775.toInt())))
        val answer = aiCard(body, 18)
        answer.addView(text("课表助手", 11f, AI_BLUE, true).apply { setPadding(0, 0, 0, dp(10)) })
        answer.addView(
            text("", 14f, ink(0xff374254.toInt())).apply {
                val plain =
                    turn.answer.text
                        .replace(Regex("(?m)^#{1,6}\\s+"), "")
                        .replace(Regex("(?m)^\\s*- "), "• ")
                text =
                    androidx.core.text.HtmlCompat.fromHtml(
                        android.text.TextUtils.htmlEncode(plain)
                            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "<b>$1</b>")
                            .replace("\n", "<br>"),
                        androidx.core.text.HtmlCompat.FROM_HTML_MODE_COMPACT,
                    )
                setLineSpacing(dp(5).toFloat(), 1f)
                setTextIsSelectable(true)
            }
        )
        turn.answer.agenda?.let { draft ->
            answer.addView(View(this), LinearLayout.LayoutParams(-1, dp(12)))
            answer.addView(text(draft.title, 16f, ink(0xff263043.toInt()), true))
            answer.addView(
                text(draft.startDate + "  " + draft.startTime + "–" + draft.endTime, 12f, AI_MUTED)
                    .apply { setPadding(0, dp(6), 0, dp(12)) }
            )
            answer.addView(
                aiAction("校对日程") {
                    agendaEditingId = 0
                    agendaDraft = draft.copy()
                    agendaDate = LocalDate.parse(draft.startDate)
                    navigate("agendaEditor")
                },
                LinearLayout.LayoutParams(-1, dp(44)),
            )
            aiCaption(answer, "尚未保存，确认日期、时间与提醒后再添加。")
        }
    }
    if (state.busy) {
        if (state.lastQuestion.isNotBlank()) {
            val waiting = aiCard(body, 15)
            waiting.addView(text(state.lastQuestion, 14f, ink(0xff364775.toInt())))
        }
    }
    aiProgress(body)
    aiCaption(body, "基于「" + data.table.name + "」。发送后，所需课程与日程信息将交由 DeepSeek 处理。")
    val composer =
        row().apply {
            setPadding(dp(16), dp(8), dp(16), dp(12))
            setBackgroundColor(pageColor())
        }
    val field =
        EditText(this).apply {
            contentDescription = "问问课表助手"
            hint = "问问安排，或记下一个日程…"
            setText(state.question)
            textSize = 14f
            maxLines = 3
            setTextColor(ink(0xff263043.toInt()))
            setHintTextColor(0xff969daa.toInt())
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background =
                rounded(
                    if (darkTheme()) 0xff2b2f3b.toInt() else android.graphics.Color.WHITE,
                    dp(22).toFloat(),
                )
            doAfterTextChanged { state.question = it.toString() }
            isEnabled = !state.busy
        }
    composer.addView(field, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) })
    composer.addView(
        ImageButton(this).apply {
            setImageResource(R.drawable.ic_ai_send)
            contentDescription = "发送给课表助手"
            setColorFilter(android.graphics.Color.WHITE)
            background = rounded(AI_BLUE, dp(24).toFloat())
            setPadding(dp(14), dp(14), dp(14), dp(14))
            isEnabled = !state.busy
            alpha = if (state.busy) .5f else 1f
            setOnClickListener {
                val question = state.question.trim()
                if (question.isBlank()) return@setOnClickListener
                if (question.length > 2000) {
                    notice("问题较长，请缩短到 2000 字以内")
                    return@setOnClickListener
                }
                val snapshot = data
                val previous = state.turns.takeLast(3).map { it.question to it.answer.text }
                (getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                        as InputMethodManager)
                    .hideSoftInputFromWindow(field.windowToken, 0)
                field.clearFocus()
                state.lastQuestion = question
                runIntelligence { client ->
                    val answer = TimetableAgent(client).ask(question, snapshot, previous = previous)
                    require(vm.state.value?.table?.id == snapshot.table.id) { "课表已切换，请重新提问" }
                    state.answer = answer
                    state.question = ""
                    state.turns.add(AssistantTurn(question, answer))
                    while (state.turns.size > 8) state.turns.removeAt(0)
                }
            }
        },
        LinearLayout.LayoutParams(dp(48), dp(48)),
    )
    root.addView(composer, LinearLayout.LayoutParams(-1, -2))
    if (state.turns.isNotEmpty())
        (body.parent as? ScrollView)?.post {
            (body.parent as? ScrollView)?.fullScroll(View.FOCUS_DOWN)
        }
}
