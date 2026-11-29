package com.itimetable.lab.domain

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.jsoup.Jsoup

/** Adapters for script-backed calendars and teaching-system cell attributes. */
object AcademicPageImport {
    fun read(html: String): ParsedSchedule? {
        val parts = mutableListOf<ParsedSchedule>()
        scriptCalendar(html)?.let(parts::add)
        val doc = Jsoup.parse(html)
        for (cell in doc.select("td[xq][jc]")) {
            if (!Regex("\\d.*周|周次").containsMatchIn(cell.text())) continue
            val day = cell.attr("xq").toInt()
            val node = cell.attr("jc").toInt()
            val span = cell.attr("rowspan").toIntOrNull() ?: 1
            require(day in 1..7 && node in 1..60 && span in 1..60 && node + span - 1 <= 60) {
                "教务课表的星期或节次无效"
            }
            val grid = buildString {
                append("<table><tr><th>节次</th>")
                Rules.dayNames.forEach { append("<th>星期$it</th>") }
                append("</tr><tr><td>第${node}节</td>")
                for (column in 1..7) append(
                    if (column == day) "<td rowspan='$span'>${cell.html()}</td>" else "<td></td>"
                )
                append("</tr></table>")
            }
            WeekGridTransfer.read(Jsoup.parse(grid))?.let(parts::add)
        }
        return parts.takeIf { it.isNotEmpty() }?.let(CourseImport::merge)
    }

    private fun scriptCalendar(html: String): ParsedSchedule? {
        val source = Jsoup.parse(html).select("script").joinToString("\n") { it.data() }
        if (!source.contains("TaskActivity")) return null
        val quoted = "\"(?:\\\\.|[^\"\\\\])*\""
        val calls =
            Regex("new\\s+TaskActivity\\s*\\(\\s*((?:$quoted\\s*,\\s*){6}$quoted)\\s*\\)")
                .findAll(source)
                .toList()
        if (calls.isEmpty()) return null
        val semester =
            Regex("\\.marshalTable\\s*\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)")
                .find(source)
        val records = JsonArray()
        calls.forEachIndexed { index, call ->
            val fields = JsonParser.parseString("[${call.groupValues[1]}]").asJsonArray
            val mask = fields[6].asString
            require(mask.matches(Regex("[01]{1,120}"))) { "课程周次位图无效" }
            val first = semester?.groupValues?.get(2)?.toInt() ?: 1
            val last = semester?.groupValues?.get(3)?.toInt() ?: mask.length.coerceAtMost(60)
            val offset = semester?.groupValues?.get(1)?.toInt() ?: 1
            require(first in 1..60 && last in first..60 && offset in 1..120) { "学期周次范围无效" }
            val weeks = (first..last).filter { mask.getOrNull(offset + it - 2) == '1' }
            require(weeks.isNotEmpty()) { "课程没有有效周次" }
            val body =
                source.substring(
                    call.range.last + 1,
                    calls.getOrNull(index + 1)?.range?.first ?: source.length,
                )
            val positions =
                Regex("\\bindex\\s*=\\s*(\\d+)\\s*\\*\\s*unitCount\\s*\\+\\s*(\\d+)\\s*;")
                    .findAll(body)
                    .toList()
            require(positions.isNotEmpty()) { "课程缺少可识别的星期与节次" }
            positions
                .groupBy { it.groupValues[1].toInt() + 1 }
                .forEach { (day, cells) ->
                    val record =
                        JsonObject().apply {
                            addProperty("name", fields[3].asString)
                            addProperty("teacher", fields[1].asString)
                            addProperty("room", fields[5].asString)
                            addProperty("day", day)
                            addProperty(
                                "jcs",
                                cells
                                    .map { it.groupValues[2].toInt() + 1 }
                                    .distinct()
                                    .sorted()
                                    .joinToString(","),
                            )
                            addProperty("weeks", weeks.joinToString(","))
                        }
                    records.add(record)
                }
        }
        return StructuredTransfer.read(records.toString())
    }
}
