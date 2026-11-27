package com.wakeup.lab.domain

import com.google.gson.*
import org.jsoup.Jsoup

/** Field-level adapters inferred from the supplied APK; no school credentials are stored here. */
object StructuredTransfer {
    fun read(text: String): ParsedSchedule = tryRead(text) ?: error("没有识别到课程记录，请使用支持的课表页面或 CSV 模板")

    fun tryRead(text: String): ParsedSchedule? {
        val root = runCatching { JsonParser.parseString(text) }.getOrNull() ?: return null
        val records = mutableListOf<JsonObject>()
        fun visit(element: JsonElement, depth: Int) {
            require(depth <= 40 && records.size < 100_000) { "课程数据结构过于复杂" }
            if (element.isJsonArray) element.asJsonArray.forEach { visit(it, depth + 1) }
            else if (element.isJsonObject) {
                val obj = element.asJsonObject
                val keys = obj.keySet().map { it.lowercase() }.toSet()
                if (
                    keys.any { it in setOf("kcmc", "kcm", "coursename", "name") } &&
                        keys.any { it in setOf("ksjc", "startnode", "jcs", "jc", "djc") }
                )
                    records.add(obj)
                else obj.entrySet().forEach { visit(it.value, depth + 1) }
            }
        }
        visit(root, 0)
        if (records.isEmpty()) return null
        val grouped = linkedMapOf<String, CourseDraft>()
        for ((index, obj) in records.withIndex()) try {
            val fields = obj.entrySet().associate { it.key.lowercase() to it.value }
            fun value(vararg names: String): String =
                names
                    .firstNotNullOfOrNull { key ->
                        fields[key.lowercase()]
                            ?.takeUnless { it.isJsonNull }
                            ?.let {
                                if (it.isJsonArray)
                                    it.asJsonArray.joinToString(",") { v -> v.asString }
                                else if (it.isJsonPrimitive) it.asString else null
                            }
                    }
                    ?.trim()
                    .orEmpty()
            val name = value("kcmc", "KCM", "courseName", "name")
            require(name.isNotBlank()) { "课程名称为空" }
            val day = Transfer.day(value("day", "xqj", "SKXQ", "xq"))
            val starts = value("startNode", "KSJC")
            val periods =
                if (starts.isNotBlank()) {
                    val first = starts.toInt()
                    val end =
                        value("endNode", "JSJC").toIntOrNull()
                            ?: (first + (value("step").toIntOrNull() ?: 1) - 1)
                    require(first in 1..60 && end in first..60) { "节次范围无效" }
                    (first..end).toList()
                } else {
                    val raw = value("jcs", "jc", "djc").replace(Regex("[第节\\s()（）]"), "")
                    if (raw.matches(Regex("(?:0[1-9]|[1-5][0-9]|60){2,}")))
                        raw.chunked(2).map { it.toInt() }
                    else Rules.parseWeeks(raw).toList()
                }
            val bitWeeks = value("SKZC")
            val weeks =
                if (bitWeeks.matches(Regex("[01]{4,60}")))
                    bitWeeks.mapIndexedNotNull { i, c -> if (c == '1') i + 1 else null }.toSet()
                else {
                    val raw =
                        value("weeks", "zcd", "zcs", "zc", "SKZC").ifBlank {
                            val start = value("startWeek")
                            val end = value("endWeek")
                            require(start.isNotBlank() && end.isNotBlank()) { "缺少周数" }
                            "$start-$end"
                        }
                    val all = Rules.parseWeeks(raw)
                    when (value("type", "dsz", "zctype")) {
                        "1",
                        "单",
                        "单周" -> all.filter { it % 2 == 1 }.toSet()
                        "2",
                        "双",
                        "双周" -> all.filter { it % 2 == 0 }.toSet()
                        else -> all
                    }
                }
            require(weeks.isNotEmpty() && periods.isNotEmpty()) { "课程没有有效周次或节次" }
            val course =
                grouped.getOrPut(name) {
                    CourseDraft(
                        name,
                        Transfer.palette[grouped.size % Transfer.palette.size],
                        credit = value("credit", "xf").toDoubleOrNull() ?: 0.0,
                        meetings = mutableListOf(),
                    )
                }
            val sorted = periods.distinct().sorted()
            val ranges = mutableListOf<Pair<Int, Int>>()
            var begin = sorted.first()
            var end = begin
            sorted.drop(1).forEach {
                if (it == end + 1) end = it
                else {
                    ranges += begin to end
                    begin = it
                    end = it
                }
            }
            ranges += begin to end
            ranges.forEach { (first, last) ->
                course.meetings +=
                    CourseOperations.withWeeks(
                        Meeting(
                            day = day,
                            startNode = first,
                            step = last - first + 1,
                            room =
                                value("room", "cdmc", "SKDD", "jsmc", "croommc").ifBlank {
                                    value("YPSJDD")
                                },
                            teacher = value("teacher", "xm", "SKJS", "rkls", "tmc"),
                        ),
                        weeks,
                    )
            }
        } catch (e: Exception) {
            throw IllegalArgumentException("第 ${index+1} 条课程：${e.message}", e)
        }
        val all = grouped.values.flatMap { it.meetings }
        return ParsedSchedule(
                maxWeek = maxOf(20, all.maxOf { it.endWeek }),
                nodes = maxOf(20, all.maxOf { it.startNode + it.step - 1 }),
                courses = grouped.values.toList(),
            )
            .also { Rules.validateSchedule(it) }
    }

    fun embedded(html: String): ParsedSchedule? {
        val doc = Jsoup.parse(html)
        for (script in doc.select("script")) {
            if (script.attr("type").contains("json"))
                tryRead(script.data())?.let {
                    return it
                }
            val source = script.data()
            val match = Regex("(?:var|let|const)\\s+scheduleList\\s*=").find(source) ?: continue
            val start = source.indexOf('[', match.range.last + 1)
            if (start < 0) continue
            var depth = 0
            var quoted = false
            var escaped = false
            for (i in start until source.length) {
                val c = source[i]
                if (quoted) {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true else if (c == '\"') quoted = false
                    continue
                }
                if (c == '\"') quoted = true
                else if (c == '[') depth++
                else if (c == ']' && --depth == 0) {
                    tryRead(source.substring(start, i + 1))?.let {
                        return it
                    }
                    break
                }
            }
        }
        return null
    }
}
