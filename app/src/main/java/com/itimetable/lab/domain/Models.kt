package com.itimetable.lab.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

data class Style(
    var itemHeight: Int = 63,
    var itemAlpha: Int = 75,
    var itemTextSize: Int = 13,
    var headerTextSize: Int = 12,
    var radius: Int = 6,
    var textColor: Int = 0xff000000.toInt(),
    var courseTextColor: Int = -1,
    var strokeColor: Int = 0x80ffffff.toInt(),
    var strokeColorCompose: Boolean = false,
    var textColorCompose: Boolean = false,
    var showSat: Boolean = true,
    var showSun: Boolean = true,
    var sundayFirst: Boolean = false,
    var showOtherWeekCourse: Boolean = true,
    var otherWeekCourseAlpha: Int = 50,
    var showTime: Boolean = false,
    var showTeacher: Boolean = true,
    var showLocation: Boolean = true,
    var showTimeBar: Boolean = true,
    var hideUntimedRows: Boolean = false,
    var showGrid: Boolean = false,
    var useDottedLine: Boolean = false,
    var itemCenterHorizontal: Boolean = true,
    var itemCenterVertical: Boolean = true,
    var background: String = "#FFFFFF",
    var wallpaperX: Float = .5f,
    var wallpaperY: Float = .5f,
    var wallpaperZoom: Float = 1f,
)

/** Only these card parameters change when applying the recommended appearance. */
fun Style.applyCardAppearance(source: Style) {
    itemHeight = source.itemHeight
    radius = source.radius
    itemAlpha = source.itemAlpha
    otherWeekCourseAlpha = source.otherWeekCourseAlpha
    itemTextSize = source.itemTextSize
    itemCenterHorizontal = source.itemCenterHorizontal
    itemCenterVertical = source.itemCenterVertical
    showTime = source.showTime
}

fun Style.applyRecommendedCardAppearance() = applyCardAppearance(Style())

data class Meeting(
    var day: Int = 1,
    var startNode: Int = 1,
    var step: Int = 2,
    var startWeek: Int = 1,
    var endWeek: Int = 20,
    var type: Int = 0,
    var room: String = "",
    var teacher: String = "",
    var ownTime: Boolean = false,
    var startTime: String = "",
    var endTime: String = "",
    var weeks: String = "",
    var level: Int = 0,
)

data class CourseDraft(
    var name: String = "",
    var color: String = "#EF8FA7",
    var note: String = "",
    var credit: Double = 0.0,
    var meetings: MutableList<Meeting> = mutableListOf(Meeting()),
)

data class ParsedSchedule(
    var name: String = "导入的课表",
    var startDate: String = "2025-02-17",
    var maxWeek: Int = 20,
    var nodes: Int = 20,
    var style: Style = Style(),
    var times: List<Pair<String, String>> = Rules.defaultTimes,
    var courses: List<CourseDraft> = emptyList(),
    var warnings: List<String> = emptyList(),
    var timeName: String = "默认时间表",
    var sameLen: Boolean = false,
    var courseLen: Int = 50,
    var sameBreakLen: Boolean = false,
    var breakLen: Int = 10,
)

object Rules {
    fun validateSchedule(p: ParsedSchedule) {
        require(p.nodes in 1..60 && p.maxWeek in 1..60) { "课表节数和周数应在 1–60 范围内" }
        date(p.startDate)
        require(p.courseLen in 1..240 && p.breakLen in 0..180) { "课程或课间时长无效" }
        require(
            p.style.itemHeight in 1..500 &&
                p.style.itemAlpha in 0..100 &&
                p.style.itemTextSize in 1..96 &&
                p.style.headerTextSize in 1..96 &&
                p.style.radius in 0..200 &&
                p.style.otherWeekCourseAlpha in 0..100
        ) {
            "课表外观配置超出有效范围"
        }
        require(p.times.size in 1..60) { "时间表节数无效" }
        p.times.forEach { (start, end) ->
            require(start.isBlank() == end.isBlank()) { "上课和下课时间必须同时填写" }
            if (start.isNotBlank())
                require(LocalTime.parse(start) < LocalTime.parse(end)) { "下课时间必须晚于上课时间" }
        }
        p.courses.forEach { validate(it, p.nodes, p.maxWeek) }
    }

    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
    val defaultTimes =
        listOf(
                "08:00",
                "09:00",
                "10:10",
                "11:10",
                "13:30",
                "14:30",
                "15:40",
                "16:40",
                "18:30",
                "19:30",
                "20:30",
                "21:30",
            )
            .map { it to LocalTime.parse(it).plusMinutes(50).toString() } + List(8) { "" to "" }

    fun date(text: String): LocalDate {
        val parts = text.trim().split(Regex("[-/.]"))
        require(parts.size == 3) { "日期格式应为 yyyy-MM-dd" }
        return LocalDate.of(parts[0].toInt(), parts[1].toInt(), parts[2].toInt())
    }

    fun monday(date: LocalDate) = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun week(start: String, today: LocalDate = LocalDate.now()): Int =
        Math.floorDiv(ChronoUnit.DAYS.between(date(start), today), 7).toInt() + 1

    fun weekStart(start: String, week: Int) = date(start).plusWeeks((week - 1).toLong())

    fun courseDate(start: String, week: Int, day: Int): LocalDate {
        val anchor = weekStart(start, week)
        return anchor.plusDays(Math.floorMod(day - anchor.dayOfWeek.value, 7).toLong())
    }

    fun active(m: Meeting, week: Int): Boolean {
        if (m.weeks.isNotBlank()) return week in parseWeeks(m.weeks)
        return week in m.startWeek..m.endWeek &&
            (m.type == 0 || m.type == 1 && week % 2 == 1 || m.type == 2 && week % 2 == 0)
    }

    fun parseWeeks(text: String): Set<Int> {
        val odd = text.contains("单")
        val even = text.contains("双")
        if (odd && even) {
            val pieces = text.replace('，', ',').replace('、', ',').split(',')
            require(pieces.size > 1 && pieces.none { it.contains("单") && it.contains("双") }) {
                "单双周格式不正确"
            }
            return pieces.flatMap { parseWeeks(it) }.toSortedSet()
        }
        val cleaned =
            text
                .replace(Regex("[第周\\s()（）单双]"), "")
                .replace('，', ',')
                .replace('、', ',')
                .replace('至', '-')
                .replace('—', '-')
                .replace('~', '-')
        require(cleaned.isNotBlank()) { "请输入周数" }
        val result = sortedSetOf<Int>()
        for (part in cleaned.split(',')) {
            val pieces = part.split('-')
            require(pieces.size in 1..2) { "周数格式不正确" }
            val start = pieces[0].toIntOrNull() ?: error("周数格式不正确")
            val end = pieces.getOrElse(1) { pieces[0] }.toIntOrNull() ?: error("周数格式不正确")
            require(start in 1..60 && end in start..60) { "周数范围应为 1–60" }
            result += (start..end).filter { (!odd || it % 2 == 1) && (!even || it % 2 == 0) }
        }
        require(result.isNotEmpty()) { "至少选择一周" }
        return result
    }

    fun weekText(m: Meeting): String =
        if (m.weeks.isNotBlank()) "${m.weeks}周"
        else
            "${m.startWeek} - ${m.endWeek}周${when(m.type){1->"（单周）"
2->"（双周）"
else->""}}"

    fun validate(d: CourseDraft, nodes: Int, maxWeek: Int) {
        require(d.name.isNotBlank()) { "课程名称不能为空" }
        require(d.credit.isFinite() && d.credit >= 0) { "学分不能为负数" }
        require(d.meetings.isNotEmpty()) { "请添加至少一个时间段" }
        d.meetings.forEach { m ->
            require(
                m.day in 1..7 &&
                    m.startNode in 1..nodes &&
                    m.step > 0 &&
                    m.startNode + m.step - 1 <= nodes
            ) {
                "上课节次超出课表范围"
            }
            require(
                m.startWeek >= 1 &&
                    m.endWeek >= m.startWeek &&
                    m.endWeek <= maxWeek &&
                    m.type in 0..2
            ) {
                "上课周数超出学期范围"
            }
            if (m.weeks.isNotBlank())
                require(parseWeeks(m.weeks).all { it <= maxWeek }) { "上课周数超出学期范围" }
            if (m.ownTime)
                require(LocalTime.parse(m.startTime) < LocalTime.parse(m.endTime)) {
                    "下课时间必须晚于上课时间"
                }
        }
    }

    fun overlaps(a: Meeting, b: Meeting, maxWeek: Int): Boolean =
        a.day == b.day &&
            a.startNode < b.startNode + b.step &&
            b.startNode < a.startNode + a.step &&
            (1..maxWeek).any { active(a, it) && active(b, it) }
}
