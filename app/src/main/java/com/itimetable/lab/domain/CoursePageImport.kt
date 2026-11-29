package com.itimetable.lab.domain

import com.google.gson.JsonParser

object CoursePageImport {
    fun read(snapshot: String): ParsedSchedule {
        require(snapshot.length <= 20 * 1024 * 1024) { "页面内容过大，请切换至课表所在页面" }
        val envelope = JsonParser.parseString(snapshot).asJsonObject
        val parts = mutableListOf<ParsedSchedule>()
        envelope.getAsJsonArray("pages")?.forEach { page ->
            val obj = page.asJsonObject
            val before = parts.size
            obj.getAsJsonArray("records")?.forEach {
                StructuredTransfer.tryRead(it.toString())?.let(parts::add)
            }
            val html = obj["html"]?.asString.orEmpty()
            if (html.isNotBlank() && parts.size == before)
                Transfer.tryReadHtml(html)?.let(parts::add)
        }
        return CourseImport.merge(parts).also { parsed ->
            if ((envelope["blockedFrames"]?.asInt ?: 0) > 0)
                parsed.warnings += "部分嵌入页面无法读取；如有漏课，请直接打开课表页面或使用导出的文件。"
        }
    }
}
