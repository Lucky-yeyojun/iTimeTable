package com.itimetable.lab.domain

import com.google.gson.*
import java.time.*
import java.time.format.DateTimeFormatter
import org.jsoup.Jsoup

/** Independent implementation of the five-line itimetable backup and tabular import formats. */
object Transfer {
    private val gson = Gson()
    val palette =
        listOf(
            "#EF8FA7",
            "#79B4CB",
            "#A197D4",
            "#E6AF72",
            "#86BCA2",
            "#C28EAC",
            "#7F9FD2",
            "#B4B86E",
        )

    private fun JsonObject.int(key: String, default: Int = 0) =
        get(key)?.takeUnless { it.isJsonNull }?.asInt ?: default

    private fun JsonObject.str(key: String, default: String = "") =
        get(key)?.takeUnless { it.isJsonNull }?.asString ?: default

    private fun JsonObject.bool(key: String, default: Boolean = false): Boolean {
        val v = get(key) ?: return default
        return if (v.isJsonPrimitive && v.asJsonPrimitive.isBoolean) v.asBoolean else v.asInt != 0
    }

    private fun obj(text: String) = JsonParser.parseString(text).asJsonObject

    fun backup(p: ParsedSchedule): String {
        val style = p.style
        val table =
            JsonObject().apply {
                addProperty("id", 1)
                addProperty("tableName", p.name)
                addProperty("nodes", p.nodes)
                addProperty("timeTable", 1)
                addProperty("startDate", p.startDate)
                addProperty("maxWeek", p.maxWeek)
                addProperty("type", 0)
                addProperty("background", "")
                val values = gson.toJsonTree(style).asJsonObject
                values.entrySet().forEach { (k, v) -> if (k != "background") add(k, v) }
            }
        val bases = JsonArray()
        val details = JsonArray()
        p.courses.forEachIndexed { i, c ->
            bases.add(
                JsonObject().apply {
                    addProperty("id", i + 1)
                    addProperty("tableId", 1)
                    addProperty("courseName", c.name)
                    addProperty("color", c.color)
                    addProperty("note", c.note)
                    addProperty("credit", c.credit)
                }
            )
            c.meetings.forEach { m ->
                val ranges =
                    if (m.weeks.isBlank()) listOf(m)
                    else
                        Rules.parseWeeks(m.weeks).map { w ->
                            m.copy(startWeek = w, endWeek = w, type = 0, weeks = "")
                        }
                ranges.forEach { r ->
                    details.add(
                        JsonObject().apply {
                            addProperty("id", i + 1)
                            addProperty("tableId", 1)
                            addProperty("day", r.day)
                            addProperty("startNode", r.startNode)
                            addProperty("step", r.step)
                            addProperty("startWeek", r.startWeek)
                            addProperty("endWeek", r.endWeek)
                            addProperty("type", r.type)
                            addProperty("room", r.room)
                            addProperty("teacher", r.teacher)
                            addProperty("level", r.level)
                            addProperty("ownTime", r.ownTime)
                            addProperty("startTime", r.startTime)
                            addProperty("endTime", r.endTime)
                        }
                    )
                }
            }
        }
        return listOf(
                gson.toJson(
                    mapOf(
                        "id" to 1,
                        "name" to p.timeName,
                        "sameLen" to p.sameLen,
                        "courseLen" to p.courseLen,
                        "sameBreakLen" to p.sameBreakLen,
                        "theBreakLen" to p.breakLen,
                    )
                ),
                gson.toJson(
                    p.times.mapIndexed { i, t ->
                        mapOf(
                            "node" to i + 1,
                            "startTime" to t.first,
                            "endTime" to t.second,
                            "timeTable" to 1,
                        )
                    }
                ),
                gson.toJson(table),
                gson.toJson(bases),
                gson.toJson(details),
            )
            .joinToString("\n")
    }

    fun readBackup(text: String): ParsedSchedule {
        val lines = text.trim().removePrefix("\uFEFF").lines().filter { it.isNotBlank() }
        require(lines.size == 5) { "备份应包含五段 JSON 数据" }
        val table = obj(lines[2])
        val timeRows = JsonParser.parseString(lines[1]).asJsonArray
        val style = gson.fromJson(table, Style::class.java)
        // Gson constructs Style through its default constructor; absent fields retain defaults.
        val times = Rules.defaultTimes.toMutableList()
        timeRows.forEach { row ->
            val t = row.asJsonObject
            val n = t.int("node")
            require(n in 1..60) { "时间表节次无效" }
            while (times.size < n) times.add("" to "")
            times[n - 1] = t.str("startTime") to t.str("endTime")
        }
        val bases = JsonParser.parseString(lines[3]).asJsonArray
        val details = JsonParser.parseString(lines[4]).asJsonArray.map { it.asJsonObject }
        val ids = bases.map { it.asJsonObject.int("id") }.toSet()
        require(details.all { it.int("id") in ids }) { "备份包含没有对应课程的时间段" }
        val courses =
            bases.mapIndexed { i, e ->
                val b = e.asJsonObject
                CourseDraft(
                    b.str("courseName"),
                    b.str("color", palette[i % palette.size]),
                    b.str("note"),
                    b.get("credit")?.asDouble ?: 0.0,
                    details
                        .filter { it.int("id") == b.int("id") }
                        .map { m ->
                            Meeting(
                                m.int("day"),
                                m.int("startNode"),
                                m.int("step"),
                                m.int("startWeek"),
                                m.int("endWeek"),
                                m.int("type"),
                                m.str("room"),
                                m.str("teacher"),
                                m.bool("ownTime"),
                                m.str("startTime"),
                                m.str("endTime"),
                                level = m.int("level"),
                            )
                        }
                        .toMutableList(),
                )
            }
        val p =
            ParsedSchedule(
                table.str("tableName", "导入的课表"),
                table.str("startDate", "2025-02-17"),
                table.int("maxWeek", 20),
                table.int("nodes", 20),
                style,
                times,
                courses,
            )
        val timeConfig = obj(lines[0])
        p.timeName = timeConfig.str("name", "默认时间表")
        p.sameLen = timeConfig.bool("sameLen")
        p.courseLen = timeConfig.int("courseLen", 50)
        p.sameBreakLen = timeConfig.bool("sameBreakLen")
        p.breakLen = timeConfig.int("theBreakLen", 10)
        Rules.validateSchedule(p)
        return p
    }

    fun csvRows(text: String): List<List<String>> {
        val clean = text.removePrefix("\uFEFF")
        val first = clean.lineSequence().firstOrNull().orEmpty()
        val delimiter =
            when {
                first.contains(';') -> ';'
                first.contains('\t') -> '\t'
                else -> ','
            }
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < clean.length) {
            val c = clean[i]
            when {
                c == '"' && quoted && i + 1 < clean.length && clean[i + 1] == '"' -> {
                    cell.append('"')
                    i++
                }
                c == '"' -> {
                    quoted = !quoted
                }
                c == delimiter && !quoted -> {
                    row.add(cell.toString().trim())
                    cell.setLength(0)
                }
                (c == '\r' || c == '\n') && !quoted -> {
                    if (c == '\r' && i + 1 < clean.length && clean[i + 1] == '\n') i++
                    row.add(cell.toString().trim())
                    cell.setLength(0)
                    if (row.any { it.isNotBlank() }) rows.add(row.toList())
                    row.clear()
                }
                else -> cell.append(c)
            }
            i++
        }
        require(!quoted) { "CSV 引号没有闭合" }
        row.add(cell.toString().trim())
        if (row.any { it.isNotBlank() }) rows.add(row.toList())
        return rows
    }

    fun day(text: String): Int {
        val s = text.trim().replace(Regex("星期|周|礼拜"), "")
        val n =
            s.toIntOrNull()
                ?: when (s) {
                    "一",
                    "Mon",
                    "Monday" -> 1
                    "二",
                    "Tue",
                    "Tuesday" -> 2
                    "三",
                    "Wed",
                    "Wednesday" -> 3
                    "四",
                    "Thu",
                    "Thursday" -> 4
                    "五",
                    "Fri",
                    "Friday" -> 5
                    "六",
                    "Sat",
                    "Saturday" -> 6
                    "日",
                    "天",
                    "Sun",
                    "Sunday" -> 7
                    else -> 0
                }
        require(n in 1..7) { "无法识别星期：$text" }
        return n
    }

    fun readCsv(text: String) = fromRows(csvRows(text))

    fun fromRows(rows: List<List<String>>): ParsedSchedule {
        require(rows.size >= 2) { "文件中没有课程数据" }
        val head = rows[0]
        require(head.any { it.contains("课程") }) { "请使用课程表模板" }
        fun index(vararg names: String) = head.indexOfFirst { it.trim() in names }
        val ni = index("课程名称", "课程名", "名称")
        val di = index("星期", "上课星期")
        val si = index("开始节数", "开始节次", "开始节")
        val ei = index("结束节数", "结束节次", "结束节")
        val ti = index("老师", "教师", "授课教师")
        val ri = index("地点", "教室", "上课地点")
        val wi = index("周数", "周次", "上课周次")
        require(listOf(ni, di, si, ei, wi).all { it >= 0 }) { "缺少课程名称、星期、开始节数、结束节数或周数字段" }
        val grouped = linkedMapOf<String, CourseDraft>()
        var maxNode = 20
        var maxWeek = 20
        rows.drop(1).forEachIndexed { idx, r ->
            if (r.getOrElse(ni) { "" }.isNotBlank())
                try {
                    fun value(i: Int) =
                        r.getOrElse(i) { "" }.trim().let { if (it == "无") "" else it }
                    val start = value(si).toInt()
                    val end = value(ei).toInt()
                    require(start in 1..60 && end in start..60) { "节次范围无效" }
                    val weekString = value(wi).replace(Regex("(\\d+)月(\\d+)日"), "$1-$2")
                    val weeks = Rules.parseWeeks(weekString)
                    maxNode = maxOf(maxNode, end)
                    maxWeek = maxOf(maxWeek, weeks.max())
                    val c =
                        grouped.getOrPut(value(ni)) {
                            CourseDraft(
                                value(ni),
                                palette[grouped.size % palette.size],
                                meetings = mutableListOf(),
                            )
                        }
                    c.meetings.add(
                        Meeting(
                            day(value(di)),
                            start,
                            end - start + 1,
                            weeks.min(),
                            weeks.max(),
                            room = value(ri),
                            teacher = value(ti),
                            weeks = weeks.joinToString(","),
                        )
                    )
                } catch (e: Exception) {
                    throw IllegalArgumentException("第 ${idx+2} 行：${e.message}", e)
                }
        }
        require(grouped.isNotEmpty()) { "没有有效课程" }
        return ParsedSchedule(maxWeek = maxWeek, nodes = maxNode, courses = grouped.values.toList())
    }

    fun csv(p: ParsedSchedule): String {
        fun quote(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        return "\uFEFF课程名称,星期,开始节数,结束节数,老师,地点,周数\r\n" +
            p.courses
                .flatMap { c ->
                    c.meetings.map { m ->
                        listOf(
                                c.name,
                                m.day.toString(),
                                m.startNode.toString(),
                                (m.startNode + m.step - 1).toString(),
                                m.teacher.ifBlank { "无" },
                                m.room.ifBlank { "无" },
                                if (m.weeks.isNotBlank()) m.weeks
                                else
                                    "${m.startWeek}-${m.endWeek}${when(m.type){1->"单"
2->"双"
else->""}}",
                            )
                            .joinToString(",", transform = ::quote)
                    }
                }
                .joinToString("\r\n")
    }

    fun readHtml(html: String): ParsedSchedule {
        StructuredTransfer.embedded(html)?.let {
            return it
        }
        val doc = Jsoup.parse(html)
        val tables = doc.select("table")
        for (t in tables) {
            val rows =
                t.select("tr")
                    .map { tr ->
                        tr.children()
                            .filter { it.tagName() in listOf("td", "th") }
                            .map { it.text() }
                    }
                    .filter { it.isNotEmpty() }
            if (rows.firstOrNull()?.any { it == "开始节数" } == true) return fromRows(rows)
        }
        return WeekGridTransfer.read(doc) ?: error("没有识别到可兼容的课程表。请保存含星期、节次和周数的课表页面，或使用 CSV 模板。")
    }

    fun ical(p: ParsedSchedule, zone: ZoneId = ZoneId.systemDefault()): String {
        fun esc(s: String) =
            s.replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace("\r", "")
                .replace("\n", "\\n")
        val fmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
        val lines =
            mutableListOf(
                "BEGIN:VCALENDAR",
                "VERSION:2.0",
                "PRODID:-//iTimeTable//Schedule//CN",
                "CALSCALE:GREGORIAN",
                "X-WR-CALNAME:${esc(p.name)}",
            )
        p.courses.forEachIndexed { i, c ->
            c.meetings.forEachIndexed { j, m ->
                for (w in 1..p.maxWeek) if (Rules.active(m, w)) {
                    val date = Rules.courseDate(p.startDate, w, m.day)
                    val start =
                        if (m.ownTime) m.startTime
                        else p.times.getOrNull(m.startNode - 1)?.first.orEmpty()
                    val end =
                        if (m.ownTime) m.endTime
                        else p.times.getOrNull(m.startNode + m.step - 2)?.second.orEmpty()
                    require(start.isNotBlank() && end.isNotBlank()) {
                        "请先设置第 ${m.startNode} 节到第 ${m.startNode+m.step-1} 节的上课时间"
                    }
                    lines +=
                        listOf(
                            "BEGIN:VEVENT",
                            "UID:$i-$j-$date@itimetable.lab",
                            "DTSTAMP:${fmt.format(Instant.now())}",
                            "DTSTART:${fmt.format(date.atTime(LocalTime.parse(start)).atZone(zone))}",
                            "DTEND:${fmt.format(date.atTime(LocalTime.parse(end)).atZone(zone))}",
                            "SUMMARY:${esc(c.name)}",
                            "LOCATION:${esc(m.room)}",
                            "DESCRIPTION:${esc(listOf(m.teacher,c.note).filter{it.isNotBlank()}.joinToString("\n"))}",
                            "END:VEVENT",
                        )
                }
            }
        }
        lines += "END:VCALENDAR"
        return lines.joinToString("\r\n") { line ->
            val out = StringBuilder()
            var size = 0
            var index = 0
            while (index < line.length) {
                val cp = Character.codePointAt(line, index)
                val s = String(Character.toChars(cp))
                index += Character.charCount(cp)
                val bytes = s.toByteArray(Charsets.UTF_8).size
                if (size + bytes > 73) {
                    out.append("\r\n ")
                    size = 1
                }
                out.append(s)
                size += bytes
            }
            out.toString()
        } + "\r\n"
    }
}
