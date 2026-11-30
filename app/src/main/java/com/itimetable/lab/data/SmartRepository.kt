package com.itimetable.lab.data

import androidx.room.withTransaction
import com.itimetable.lab.domain.*
import java.time.LocalDate
import java.util.UUID

private suspend fun Repository.smartFingerprint(tableId: Long): String {
    val table = dao.table(tableId) ?: return ""
    val courses =
        dao.courses(tableId).map { it.copy(sessions = it.sessions.sortedBy { s -> s.id }) }
    val value =
        gson.toJson(
            listOf(
                table,
                dao.timeTables().find { it.id == table.timeTableId },
                courses,
                dao.importNotes(tableId).sortedBy { it.courseId },
                dao.importBatches(tableId)
                    .sortedBy { it.id }
                    .map { listOf(it.id, it.mondayConfirmed, it.sourceJson) },
            )
        )
    return java.security.MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }
}

suspend fun Repository.importSmart(
    source: SmartSchedule,
    monday: LocalDate?,
    previousTableId: Long,
    token: String,
): Long =
    db.withTransaction {
        dao.importBatch(token)?.let {
            return@withTransaction it.tableId
        }
        require(source.courses.size in 1..300) { "请先识别课程" }
        require(monday == null || monday.dayOfWeek.value == 1) { "请选择首周的周一日期" }
        val nodes = SmartImport.nodes(source)
        val maxWeek = SmartImport.maxWeek(source)
        val times = SmartImport.times(source, nodes)
        val plan =
            source.timePlan?.takeIf {
                runCatching { TimePlanning.generate(it) == times.take(it.count) }
                    .getOrDefault(false)
            }
        val timeId =
            dao.insert(
                TimeTable(
                    name = "导入的上课时间",
                    timesJson = encodeTimes(times),
                    courseLen = plan?.courseMinutes ?: 50,
                    breakLen = plan?.unifiedMinutes ?: 10,
                    scheduleJson = plan?.let { gson.toJson(it) }.orEmpty(),
                )
            )
        val tableId =
            dao.insert(
                Table(
                    name = source.name?.trim()?.takeIf { it.isNotEmpty() }?.take(100) ?: "智能导入的课表",
                    startDate =
                        (monday ?: SmartImport.monday(source) ?: Rules.monday(LocalDate.now()))
                            .toString(),
                    maxWeek = maxWeek,
                    nodes = nodes,
                    timeTableId = timeId,
                    styleJson = gson.toJson(source.style ?: Style()),
                )
            )
        dao.putImportBatch(
            ImportBatch(
                token,
                tableId,
                previousTableId,
                monday != null,
                "",
                System.currentTimeMillis(),
                gson.toJson(source),
            )
        )
        source.courses.forEachIndexed { index, row ->
            val reviewed = SmartImport.review(row, index)
            val draft = reviewed.draft
            if (draft.meetings.isNotEmpty()) Rules.validate(draft, nodes, maxWeek)
            val id =
                dao.insert(
                    Course(
                        tableId = tableId,
                        name = draft.name,
                        color = draft.color,
                        note = draft.note,
                    )
                )
            dao.insert(draft.meetings.map { CourseMeeting(courseId = id, meeting = it) })
            dao.putImportNote(ImportNote(id, token, gson.toJson(row)))
        }
        val batch = dao.importBatch(token)!!
        dao.putImportBatch(batch.copy(fingerprint = smartFingerprint(tableId)))
        tableId
    }

suspend fun Repository.undoSmart(token: String): Long =
    db.withTransaction {
        val batch = dao.importBatch(token) ?: error("这次导入已撤销")
        require(smartFingerprint(batch.tableId) == batch.fingerprint) { "课表已被编辑，请在课表管理中确认后删除" }
        val table = dao.table(batch.tableId) ?: error("课表已被删除")
        require(dao.tables().size > 1) { "请至少保留一张课表" }
        dao.deleteTable(table.id)
        if (dao.tables().none { it.timeTableId == table.timeTableId })
            dao.deleteTimeTable(table.timeTableId)
        dao.table(batch.previousTableId)?.id ?: dao.tables().first().id
    }

suspend fun Repository.confirmSmartMonday(tableId: Long, date: LocalDate) =
    db.withTransaction {
        require(date.dayOfWeek.value == 1) { "请选择周一，作为第一周的开始" }
        val table = dao.table(tableId) ?: error("课表已被删除")
        dao.update(table.copy(startDate = date.toString()))
        dao.importBatches(tableId).forEach { dao.putImportBatch(it.copy(mondayConfirmed = true)) }
    }

suspend fun Repository.saveSmartCourse(table: Table, id: Long, source: SmartCourse) =
    db.withTransaction {
        val current = dao.courses(table.id).firstOrNull { it.course.id == id } ?: error("课程已被删除")
        val note = dao.importNote(id) ?: error("导入记录已更新，请重新打开")
        val review = SmartImport.review(source)
        if (review.draft.meetings.isNotEmpty())
            Rules.validate(review.draft, table.nodes, table.maxWeek)
        dao.update(current.course.copy(name = review.draft.name, note = source.note.orEmpty()))
        dao.deleteMeetings(id)
        dao.insert(review.draft.meetings.map { CourseMeeting(courseId = id, meeting = it) })
        dao.putImportNote(note.copy(payload = gson.toJson(source)))
    }

suspend fun Repository.copySmartNotes(sourceId: Long, tableId: Long, courseIds: Map<Long, Long>) {
    dao.importBatches(sourceId).forEach { batch ->
        val token = UUID.randomUUID().toString()
        dao.putImportBatch(
            batch.copy(
                id = token,
                tableId = tableId,
                fingerprint = "",
                createdAt = System.currentTimeMillis(),
            )
        )
        for ((old, new) in courseIds) dao.importNote(old)
            ?.takeIf { it.batchId == batch.id }
            ?.let { dao.putImportNote(it.copy(courseId = new, batchId = token)) }
    }
}

fun Snapshot.smartSource(): SmartSchedule {
    val original =
        importBatches.firstOrNull()?.sourceJson?.let {
            runCatching { com.google.gson.Gson().fromJson(it, SmartSchedule::class.java) }
                .getOrNull()
        }
    val actual =
        times.mapIndexedNotNull { i, p ->
            if (p.first.isBlank()) null else SmartPeriod(i + 1, p.first, p.second)
        }
    return SmartSchedule(
        name = table.name,
        firstMonday =
            if (importBatches.all { it.mondayConfirmed }) table.startDate
            else original?.firstMonday,
        maxWeek = table.maxWeek,
        nodes = table.nodes,
        style = style,
        timePlan =
            timeTables
                .firstOrNull { it.id == table.timeTableId }
                ?.scheduleJson
                ?.let {
                    runCatching { com.google.gson.Gson().fromJson(it, TimePlan::class.java) }
                        .getOrNull()
                },
        periods =
            actual + original?.periods.orEmpty().filter { p -> actual.none { it.node == p.node } },
        courses =
            courses.map { full ->
                importNotes
                    .find { it.courseId == full.course.id }
                    ?.let {
                        runCatching {
                                com.google.gson.Gson().fromJson(it.payload, SmartCourse::class.java)
                            }
                            .getOrNull()
                    }
                    ?: SmartCourse(
                            full.course.name,
                            note = full.course.note,
                            meetings =
                                full.sessions.map {
                                    val m = it.meeting
                                    SmartMeeting(
                                        m.day,
                                        m.startNode,
                                        m.startNode + m.step - 1,
                                        m.weeks.ifBlank { Rules.weekText(m) },
                                        m.startTime.takeIf { m.ownTime },
                                        m.endTime.takeIf { m.ownTime },
                                        m.room,
                                        m.teacher,
                                    )
                                },
                        )
                        .apply {
                            teacher = full.sessions.firstOrNull()?.meeting?.teacher
                            room = full.sessions.firstOrNull()?.meeting?.room
                        }
            },
    )
}
