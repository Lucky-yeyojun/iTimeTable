package com.itimetable.lab.domain

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Parse semantic course cells while preserving the physical rowspan/colspan grid. */
object WeekGridTransfer {
    private val numbers =
        "\\d+(?:\\s*[-~至—～]\\s*\\d+)?(?:\\s*[,，、]\\s*\\d+(?:\\s*[-~至—～]\\s*\\d+)?)*"
    private val weekPattern =
        Regex(
            "($numbers)\\s*[（(\\[{]?\\s*(?:周(?!次|数)\\s*[）)\\]}]?\\s*([（(]?[单双](?:周)?[）)]?)?|([单双])周?\\s*[）)]?)"
        )
    private val nodePattern = Regex("(?:第)?($numbers)\\s*节(?!次)")
    private val weekdayPattern = Regex("(?:星期|周)([一二三四五六日天])")

    private fun weekday(text: String): Int? {
        val value =
            weekdayPattern.find(text)?.groupValues?.get(1)
                ?: text.trim().takeIf { it in listOf("一", "二", "三", "四", "五", "六", "日", "天") }
                ?: return null
        return Transfer.day(value)
    }

    private fun periods(text: String): Set<Int>? {
        val value =
            nodePattern.find(text)?.groupValues?.get(1)
                ?: Regex("(?:开始节次|节次)[:：]?\\s*($numbers)").find(text)?.groupValues?.get(1)
                ?: return null
        return Rules.parseWeeks(value.replace('～', '-'))
    }

    private fun weeks(text: String): Set<Int>? {
        val matches = weekPattern.findAll(text).toList()
        if (matches.isNotEmpty())
            return matches
                .flatMap { m ->
                    Rules.parseWeeks(
                        m.groupValues[1].replace('～', '-') + m.groupValues[2] + m.groupValues[3]
                    )
                }
                .toSortedSet()
        val explicit =
            Regex("(?:上课周次|周次|周数)[:：]?\\s*($numbers)\\s*([单双]?)").find(text) ?: return null
        return Rules.parseWeeks(explicit.groupValues[1].replace('～', '-') + explicit.groupValues[2])
    }

    private fun chunks(cell: Element): List<Element> {
        val blocks =
            cell.select("div.kbcontent, div.timetable_con, div.course").filter { block ->
                block.parents().none {
                    it != cell &&
                        (it.hasClass("kbcontent") ||
                            it.hasClass("timetable_con") ||
                            it.hasClass("course"))
                }
            }
        return (if (blocks.isEmpty()) listOf(cell) else blocks).flatMap { block ->
            block
                .html()
                .split(Regex("(?i)<hr[^>]*>|<br\\s*/?>\\s*<br\\s*/?>|[-－]{5,}"))
                .filter { it.isNotBlank() }
                .map { org.jsoup.Jsoup.parseBodyFragment(it).body() }
        }
    }

    private fun lines(cell: Element): List<String> {
        val copy = cell.clone()
        copy.select("div, p, li").forEach { it.appendText("\n") }
        copy.select("br").forEach { it.before("\n") }
        return copy
            .wholeText()
            .lines()
            .map { it.replace('\u00a0', ' ').trim() }
            .filter { it.isNotBlank() }
    }

    private fun meta(cell: Element, vararg markers: String): String =
        cell
            .select("[title]")
            .firstOrNull { e -> markers.any { e.attr("title").contains(it) } }
            ?.text()
            ?.replace(Regex("^(?:授课教师|任课教师|教师|老师|上课地点|地点|教室)[:：]\\s*"), "")
            .orEmpty()

    fun read(doc: Document): ParsedSchedule? {
        val courses = linkedMapOf<String, CourseDraft>()
        var skipped = 0
        var foundGrid = false
        for (table in doc.select("table")) {
            val rows =
                table.select("tr").filter {
                    it.parents().firstOrNull { parent -> parent.tagName() == "table" } == table
                }
            val header =
                rows.firstOrNull { row -> row.children().count { weekday(it.text()) != null } >= 5 }
                    ?: continue
            foundGrid = true
            val columns = mutableMapOf<Int, Int>()
            var column = 0
            for (cell in header.children()) {
                val span = (cell.attr("colspan").toIntOrNull() ?: 1).coerceIn(1, 60)
                weekday(cell.text())?.let { day -> repeat(span) { columns[column + it] = day } }
                column += span
            }
            val occupied = mutableMapOf<Int, Int>()
            var nextNode = 1
            for ((rowIndex, row) in rows.dropWhile { it != header }.drop(1).withIndex()) {
                var col = 0
                val positioned = mutableListOf<Pair<Int, Element>>()
                for (cell in row.children().filter { it.tagName() in listOf("td", "th") }) {
                    while ((occupied[col] ?: -1) >= rowIndex) col++
                    val width = (cell.attr("colspan").toIntOrNull() ?: 1).coerceIn(1, 60)
                    val height = (cell.attr("rowspan").toIntOrNull() ?: 1).coerceIn(1, 60)
                    repeat(width) { occupied[col + it] = rowIndex + height - 1 }
                    positioned += col to cell
                    col += width
                }
                if (positioned.none { it.first in columns }) continue
                val rowNumbers =
                    positioned
                        .filter { it.first !in columns }
                        .firstNotNullOfOrNull { (_, cell) ->
                            periods(cell.text())
                                ?: cell
                                    .text()
                                    .trim()
                                    .toIntOrNull()
                                    ?.takeIf { it in 1..60 }
                                    ?.let { setOf(it) }
                        }
                val firstNode = rowNumbers?.minOrNull() ?: nextNode
                val unit = rowNumbers?.size ?: 1
                nextNode = (rowNumbers?.maxOrNull() ?: firstNode) + 1
                for ((position, cell) in positioned) {
                    val day = columns[position] ?: continue
                    if (cell.text().isBlank()) continue
                    for (block in chunks(cell)) {
                        val lines = lines(block)
                        val text = lines.joinToString(" ")
                        if (text.isBlank()) continue
                        val selectedWeeks = weeks(text)
                        if (selectedWeeks == null) {
                            skipped++
                            continue
                        }
                        val rawName =
                            meta(block, "课程名称", "课程名").ifBlank { lines.firstOrNull().orEmpty() }
                        val name = rawName.replace(Regex("^(?:课程名称|课程名)[:：]\\s*"), "").trim()
                        require(name.isNotBlank() && !weekPattern.matches(name)) { "课表单元缺少课程名称" }
                        val span = (cell.attr("rowspan").toIntOrNull() ?: 1).coerceIn(1, 60)
                        val nodes =
                            periods(text)
                                ?: if (span == 1 && rowNumbers != null) rowNumbers
                                else (firstNode until firstNode + unit * span).toSet()
                        require(nodes.all { it in 1..60 }) { "课程节次超出范围" }
                        val teacher =
                            meta(block, "老师", "教师")
                                .ifBlank {
                                    Regex("(?:授课教师|任课教师|教师|老师)[:：]\\s*([^\\s]+)")
                                        .find(text)
                                        ?.groupValues
                                        ?.get(1)
                                        .orEmpty()
                                }
                                .ifBlank {
                                    lines
                                        .getOrNull(1)
                                        ?.takeUnless { it.contains("周") || it.contains("节") }
                                        .orEmpty()
                                }
                        val room =
                            meta(block, "教室", "地点").ifBlank {
                                Regex("(?:上课地点|地点|教室)[:：]\\s*([^\\s]+)")
                                    .find(text)
                                    ?.groupValues
                                    ?.get(1)
                                    .orEmpty()
                            }
                        val course =
                            courses.getOrPut(name) {
                                CourseDraft(
                                    name,
                                    Transfer.palette[courses.size % Transfer.palette.size],
                                    meetings = mutableListOf(),
                                )
                            }
                        val sorted = nodes.sorted()
                        var begin = sorted.first()
                        var end = begin
                        fun add() {
                            val m =
                                CourseOperations.withWeeks(
                                    Meeting(
                                        day = day,
                                        startNode = begin,
                                        step = end - begin + 1,
                                        room = room,
                                        teacher = teacher,
                                    ),
                                    selectedWeeks,
                                )
                            if (m !in course.meetings) course.meetings.add(m)
                        }
                        for (n in sorted.drop(1)) {
                            if (n == end + 1) end = n
                            else {
                                add()
                                begin = n
                                end = n
                            }
                        }
                        add()
                    }
                }
            }
        }
        if (!foundGrid) return null
        require(courses.isNotEmpty()) { "没有识别到含周次的课程记录，请选择实际课表页面" }
        val all = courses.values.flatMap { it.meetings }
        return ParsedSchedule(
                maxWeek = maxOf(20, all.maxOf { it.endWeek }),
                nodes = maxOf(20, all.maxOf { it.startNode + it.step - 1 }),
                courses = courses.values.toList(),
                warnings =
                    if (skipped > 0) listOf("有 $skipped 个非空课表单元未识别，请对照原课表检查是否漏课。") else emptyList(),
            )
            .also { Rules.validateSchedule(it) }
    }
}
