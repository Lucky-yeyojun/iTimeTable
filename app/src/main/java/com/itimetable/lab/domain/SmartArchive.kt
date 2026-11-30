package com.itimetable.lab.domain

import com.google.gson.*
import org.jsoup.Jsoup

/** The legacy format remains readable; this envelope also preserves incomplete source facts. */
object SmartArchive {
    private const val FORMAT = "itimetable.smart.v2"

    fun write(source: SmartSchedule): String =
        JsonObject()
            .apply {
                addProperty("format", FORMAT)
                add("schedule", Gson().toJsonTree(source))
            }
            .toString()

    fun read(text: String): SmartSchedule? {
        if (!text.trimStart().startsWith("{")) return null
        val obj =
            runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return null
        if (obj["format"]?.takeIf { it.isJsonPrimitive }?.asString != FORMAT) return null
        val raw = obj["schedule"]?.takeIf { it.isJsonObject }?.asJsonObject ?: error("备份缺少课表信息")
        val source = SmartImport.read(raw.toString())
        source.style =
            raw["style"]?.takeIf { it.isJsonObject }?.let { Gson().fromJson(it, Style::class.java) }
        source.timePlan =
            raw["timePlan"]
                ?.takeIf { it.isJsonObject }
                ?.let { Gson().fromJson(it, TimePlan::class.java) }
        source.timePlan?.let { TimePlanning.generate(it) }
        Rules.validateSchedule(
            ParsedSchedule(
                name = source.name.orEmpty(),
                nodes = SmartImport.nodes(source),
                maxWeek = SmartImport.maxWeek(source),
                style = source.style ?: Style(),
                times = SmartImport.times(source, SmartImport.nodes(source)),
            )
        )
        return source
    }
}

object SmartSourceText {
    fun clean(text: String): String {
        val plain = if (text.contains(Regex("(?i)<(?:html|table|!doctype)"))) html(text) else text
        val safe =
            if (plain.trimStart().startsWith("{")) plain
            else plain.replace(Regex("(?im)^.*(?:学号|账号|身份证|手机号|姓名)\\s*[:：].*$"), "")
        return safe.replace(Regex("(?<!\\d)\\d{9,20}(?!\\d)"), "[已隐藏编号]").trim()
    }

    fun display(text: String): String {
        val root =
            runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return text
        fun rows(list: JsonArray): String =
            list
                .mapNotNull { row ->
                    val cells =
                        if (row.isJsonArray) row.asJsonArray
                        else row.asJsonObject["cells"]?.asJsonArray
                    cells
                        ?.map { cell ->
                            if (cell.isJsonPrimitive) cell.asString
                            else cell.asJsonObject["text"]?.asString.orEmpty()
                        }
                        ?.filter(String::isNotBlank)
                        ?.joinToString("  |  ")
                }
                .filter(String::isNotBlank)
                .joinToString("\n")
        return runCatching {
                when {
                    root["tables"]?.isJsonArray == true ->
                        root["tables"].asJsonArray.joinToString("\n\n") { rows(it.asJsonArray) }
                    root["rows"]?.isJsonArray == true -> rows(root["rows"].asJsonArray)
                    root["sheets"]?.isJsonArray == true ->
                        root["sheets"].asJsonArray.joinToString("\n\n") {
                            val sheet = it.asJsonObject
                            "【" + sheet["name"].asString + "】\n" + rows(sheet["rows"].asJsonArray)
                        }
                    else -> text
                }
            }
            .getOrDefault(text)
            .trim()
    }

    fun html(text: String): String {
        val doc = Jsoup.parse(text)
        doc.select("script,style,form,input,select,textarea,button,iframe").remove()
        val tables = JsonArray()
        for (table in doc.select("table")) {
            val rows = JsonArray()
            table.select("tr").forEachIndexed { r, row ->
                val cells = JsonArray()
                row.children()
                    .filter { it.tagName() in listOf("td", "th") }
                    .forEachIndexed { c, cell ->
                        cells.add(
                            JsonObject().apply {
                                addProperty("column", c)
                                addProperty("rowSpan", cell.attr("rowspan").toIntOrNull() ?: 1)
                                addProperty("colSpan", cell.attr("colspan").toIntOrNull() ?: 1)
                                addProperty("text", cell.wholeText().trim())
                            }
                        )
                    }
                if (cells.size() > 0)
                    rows.add(
                        JsonObject().apply {
                            addProperty("row", r)
                            add("cells", cells)
                        }
                    )
            }
            if (rows.size() > 0) tables.add(rows)
        }
        return if (tables.size() > 0) JsonObject().apply { add("tables", tables) }.toString()
        else doc.body().wholeText()
    }
}
