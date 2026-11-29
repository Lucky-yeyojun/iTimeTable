package com.itimetable.lab.domain

import com.google.gson.*
import org.jsoup.Jsoup

/** Local adapters for the course fields used by common teaching systems. */
object StructuredTransfer {
    private val names = setOf("kcmc", "kcm", "coursename", "name", "kchmc")
    private val starts =
        setOf(
            "ksjc",
            "startnode",
            "beginsection",
            "startunit",
            "startsection",
            "jcs",
            "jc",
            "djc",
            "sections",
            "skjc",
        )

    fun read(text: String): ParsedSchedule = tryRead(text) ?: error("没有识别到课程记录，请使用课表页面或课程文件")

    fun tryRead(text: String): ParsedSchedule? {
        require(text.length <= 20 * 1024 * 1024) { "课程数据过大" }
        val root = runCatching { JsonParser.parseString(text) }.getOrNull() ?: return null
        val records = mutableListOf<JsonObject>()
        var visited = 0
        fun visit(element: JsonElement, depth: Int) {
            require(depth <= 40 && ++visited <= 100_000) { "课程数据结构过于复杂" }
            if (element.isJsonArray) element.asJsonArray.forEach { visit(it, depth + 1) }
            else if (element.isJsonObject) {
                val obj = element.asJsonObject
                val keys = obj.keySet().map { it.lowercase() }.toSet()
                if (keys.any { it in names } && keys.any { it in starts }) records.add(obj)
                else obj.entrySet().forEach { visit(it.value, depth + 1) }
            }
        }
        visit(root, 0)
        if (records.isEmpty()) return null
        val courses =
            records.mapIndexed { index, obj ->
                try {
                    val fields = obj.entrySet().associate { it.key.lowercase() to it.value }
                    fun scalar(element: JsonElement): String =
                        when {
                            element.isJsonNull -> ""
                            element.isJsonPrimitive -> element.asString
                            element.isJsonArray ->
                                element.asJsonArray.joinToString(",") { scalar(it) }
                            element.isJsonObject ->
                                listOf("name", "xm", "teacherName")
                                    .firstNotNullOfOrNull {
                                        element.asJsonObject[it]
                                            ?.takeIf { it.isJsonPrimitive }
                                            ?.asString
                                    }
                                    .orEmpty()
                            else -> ""
                        }
                    fun value(vararg aliases: String) =
                        aliases
                            .firstNotNullOfOrNull {
                                fields[it.lowercase()]
                                    ?.let(::scalar)
                                    ?.trim()
                                    ?.takeIf(String::isNotBlank)
                            }
                            .orEmpty()
                    val name = value("kcmc", "kcm", "courseName", "kchmc", "name")
                    require(name.isNotBlank()) { "课程名称为空" }
                    val day =
                        Transfer.day(value("day", "xqj", "SKXQ", "xq", "weekday", "dayOfWeek"))
                    val first =
                        value("startNode", "KSJC", "beginSection", "startUnit", "startSection")
                    val periods =
                        if (first.isNotBlank()) {
                            val start = first.toInt()
                            val endText = value("endNode", "JSJC", "endSection", "endUnit")
                            val spanText = value("step", "continuingSection", "sectionCount")
                            val end =
                                if (endText.isNotBlank()) endText.toInt()
                                else start + (if (spanText.isBlank()) 1 else spanText.toInt()) - 1
                            require(start in 1..60 && end in start..60) { "节次范围无效" }
                            (start..end).toList()
                        } else {
                            val raw =
                                value("jcs", "jc", "djc", "sections", "skjc")
                                    .replace(Regex("[第节\\s()（）\\[\\]]"), "")
                                    .replace('～', '-')
                            if (raw.matches(Regex("(?:0[1-9]|[1-5][0-9]|60){2,}")))
                                raw.chunked(2).map(String::toInt)
                            else Rules.parseWeeks(raw).toList()
                        }
                    val bits = value("SKZC", "weekState", "weekBits")
                    val weeks =
                        if (bits.matches(Regex("[01]{4,60}")))
                            bits.mapIndexedNotNull { i, c -> (i + 1).takeIf { c == '1' } }.toSet()
                        else {
                            val raw =
                                value(
                                        "weeks",
                                        "zcd",
                                        "zcs",
                                        "zc",
                                        "SKZC",
                                        "weekDescription",
                                        "weekList",
                                        "weekIndexes",
                                    )
                                    .ifBlank {
                                        val start = value("startWeek", "beginWeek")
                                        val end = value("endWeek")
                                        require(start.isNotBlank() && end.isNotBlank()) { "缺少周数" }
                                        "$start-$end"
                                    }
                                    .replace('～', '-')
                                    .replace(Regex("(\\d+)月(\\d+)日"), "$1-$2")
                            val selected = Rules.parseWeeks(raw)
                            when (value("type", "dsz", "zctype")) {
                                "1",
                                "单",
                                "单周" -> selected.filter { it % 2 == 1 }.toSet()
                                "2",
                                "双",
                                "双周" -> selected.filter { it % 2 == 0 }.toSet()
                                else -> selected
                            }
                        }
                    require(weeks.isNotEmpty() && periods.isNotEmpty()) { "课程没有有效周次或节次" }
                    val sorted = periods.distinct().sorted()
                    require(sorted.all { it in 1..60 }) { "节次范围无效" }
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
                    CourseDraft(
                        name,
                        Transfer.palette[index % Transfer.palette.size],
                        credit = value("credit", "credits", "xf").toDoubleOrNull() ?: 0.0,
                        note = value("note", "lessonRemark"),
                        meetings =
                            ranges
                                .map { (start, last) ->
                                    CourseOperations.withWeeks(
                                        Meeting(
                                            day = day,
                                            startNode = start,
                                            step = last - start + 1,
                                            room =
                                                value(
                                                    "room",
                                                    "cdmc",
                                                    "SKDD",
                                                    "jsmc",
                                                    "croommc",
                                                    "classroomName",
                                                    "roomName",
                                                    "classroom",
                                                    "YPSJDD",
                                                ),
                                            teacher =
                                                value(
                                                    "teacher",
                                                    "xm",
                                                    "SKJS",
                                                    "rkls",
                                                    "tmc",
                                                    "teacherName",
                                                    "jsxm",
                                                    "teachers",
                                                ),
                                        ),
                                        weeks,
                                    )
                                }
                                .toMutableList(),
                    )
                } catch (failure: Exception) {
                    throw IllegalArgumentException("第 ${index + 1} 条课程：${failure.message}", failure)
                }
            }
        val meetings = courses.flatMap { it.meetings }
        return CourseImport.merge(
            listOf(
                ParsedSchedule(
                    maxWeek = maxOf(20, meetings.maxOf { it.endWeek }),
                    nodes = maxOf(20, meetings.maxOf { it.startNode + it.step - 1 }),
                    courses = courses,
                )
            )
        )
    }

    fun embedded(html: String): ParsedSchedule? {
        val parts = mutableListOf<ParsedSchedule>()
        for (script in Jsoup.parse(html).select("script")) {
            val source = script.data()
            if (script.attr("type").contains("json")) {
                tryRead(source)?.let(parts::add)
                continue
            }
            val assignments =
                Regex(
                    "(?:\\b(?:var|let|const)\\s+|\\bwindow\\.)?(?:scheduleList|kbList|kbxx|courseList|lessonList|activities|studentTableVm|studentTableVms)\\s*="
                )
            assignments.findAll(source).forEach { match ->
                val start =
                    (match.range.last + 1 until source.length).firstOrNull {
                        !source[it].isWhitespace()
                    } ?: return@forEach
                if (source[start] != '[' && source[start] != '{') return@forEach
                var depth = 0
                var quoted = false
                var escaped = false
                for (i in start until source.length) {
                    val c = source[i]
                    if (quoted) {
                        if (escaped) escaped = false
                        else if (c == '\\') escaped = true else if (c == '"') quoted = false
                        continue
                    }
                    if (c == '"') quoted = true
                    else if (c == '[' || c == '{') depth++
                    else if ((c == ']' || c == '}') && --depth == 0) {
                        tryRead(source.substring(start, i + 1))?.let(parts::add)
                        break
                    }
                }
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.let(CourseImport::merge)
    }
}
