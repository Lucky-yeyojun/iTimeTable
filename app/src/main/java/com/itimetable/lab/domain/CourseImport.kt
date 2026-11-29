package com.itimetable.lab.domain

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.time.LocalDate

/** Shared validation and deduplication for file and school-page imports. */
object CourseImport {
    fun merge(parts: List<ParsedSchedule>): ParsedSchedule {
        require(parts.isNotEmpty()) { "没有识别到课程，请打开学期课表页面后重试" }
        val grouped = linkedMapOf<String, CourseDraft>()
        parts.forEach { part ->
            Rules.validateSchedule(part)
            part.courses.forEach { course ->
                val target =
                    grouped.getOrPut(course.name.trim()) {
                        course.copy(name = course.name.trim(), meetings = mutableListOf())
                    }
                course.meetings.forEach { meeting ->
                    val weeks = (1..60).filter { Rules.active(meeting, it) }
                    val normalized =
                        CourseOperations.withWeeks(meeting, weeks)
                            .copy(weeks = weeks.joinToString(","))
                    if (normalized !in target.meetings) target.meetings.add(normalized)
                }
            }
        }
        require(grouped.isNotEmpty()) { "没有有效课程" }
        return parts
            .first()
            .copy(
                startDate = Rules.monday(LocalDate.now()).toString(),
                nodes = parts.maxOf { it.nodes },
                maxWeek = parts.maxOf { it.maxWeek },
                courses = grouped.values.toList(),
                warnings = parts.flatMap { it.warnings }.distinct(),
            )
            .also { Rules.validateSchedule(it) }
    }

    private val columns =
        linkedMapOf(
            "name" to listOf("课程名称", "课程名", "名称", "coursename", "kcmc"),
            "day" to listOf("星期", "上课星期", "星期几", "周几", "weekday", "dayofweek", "xqj"),
            "startNode" to
                listOf("开始节数", "开始节次", "开始节", "起始节次", "起始节", "startnode", "beginsection"),
            "endNode" to listOf("结束节数", "结束节次", "结束节", "endnode", "endsection"),
            "jcs" to listOf("节次", "上课节次", "上课节数", "节数", "periods", "sections", "jcs"),
            "weeks" to listOf("周数", "周次", "上课周次", "上课周数", "weeks", "zcd"),
            "teacher" to listOf("老师", "教师", "授课教师", "任课教师", "教师姓名", "teacher", "teachername"),
            "room" to listOf("地点", "教室", "上课地点", "教学地点", "上课教室", "room", "classroom"),
        )

    private fun heading(value: String) =
        value.trim().trimStart('\uFEFF').lowercase().replace(Regex("\\s+"), "")

    fun tabular(rows: List<List<String>>): ParsedSchedule? {
        fun mapping(row: List<String>) =
            columns.mapValues { (_, aliases) -> row.indexOfFirst { heading(it) in aliases } }
        val header =
            rows.indices.take(100).firstOrNull { index ->
                val fields = mapping(rows[index])
                fields.getValue("name") >= 0 &&
                    fields.getValue("day") >= 0 &&
                    fields.getValue("weeks") >= 0 &&
                    (fields.getValue("startNode") >= 0 || fields.getValue("jcs") >= 0)
            } ?: return null
        val fields = mapping(rows[header])
        val records = JsonArray()
        rows.drop(header + 1).forEachIndexed { index, row ->
            if (row.all { it.isBlank() } || row.map(::heading) == rows[header].map(::heading))
                return@forEachIndexed
            val record = JsonObject()
            fields.forEach { (key, column) ->
                if (column >= 0)
                    record.addProperty(
                        key,
                        row.getOrElse(column) { "" }
                            .trim()
                            .let { if (key in listOf("room", "teacher") && it == "无") "" else it },
                    )
            }
            if (
                listOf("day", "startNode", "jcs", "weeks").all {
                    record[it]?.asString.isNullOrBlank()
                }
            )
                return@forEachIndexed
            require(!record["name"]?.asString.isNullOrBlank()) { "第 ${header + index + 2} 行缺少课程名称" }
            if (fields.getValue("startNode") >= 0 && fields.getValue("endNode") < 0)
                record.addProperty("endNode", record["startNode"].asString)
            records.add(record)
        }
        require(records.size() > 0) { "表格中没有课程数据" }
        return StructuredTransfer.read(records.toString())
    }
}
