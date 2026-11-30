package com.itimetable.lab.data

import com.google.gson.*
import com.itimetable.lab.domain.SmartImport
import com.itimetable.lab.domain.SmartSourceText
import java.io.*
import java.net.URI
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

data class SmartSheet(val name: String, val text: String)

/** Extracts source cells without requiring the legacy CSV-template columns. */
object SmartSpreadsheets {
    fun options(bytes: ByteArray, name: String): List<SmartSheet> {
        require(bytes.size <= 20 * 1024 * 1024) { "请选择 20 MB 以下的表格" }
        val ole = bytes.take(4).map { it.toInt() and 255 } == listOf(208, 207, 17, 224)
        val zip = bytes.size >= 2 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()
        if (!ole && !zip) {
            val raw =
                bytes.toString(Charsets.UTF_8).let {
                    if ('\uFFFD' in it) bytes.toString(charset("GB18030")) else it
                }
            require('\u0000' !in raw && !raw.startsWith("%PDF")) { "无法读取这个表格，请改用截图或粘贴文字" }
            return listOf(SmartSheet(name, SmartSourceText.clean(raw)))
        }
        val sheets = if (ole) xls(bytes) else xlsx(bytes)
        require(sheets.isNotEmpty()) { "没有找到可读取的工作表" }
        val choices = sheets.map { (title, value) -> SmartSheet(title, value.toString()) }
        val all =
            JsonObject()
                .apply { add("sheets", JsonArray().apply { sheets.forEach { add(it.second) } }) }
                .toString()
        return if (sheets.size > 1 && all.length <= SmartImport.MAX_TEXT)
            choices + SmartSheet("全部工作表", all)
        else choices
    }

    private fun xls(bytes: ByteArray): List<Pair<String, JsonObject>> {
        val book = jxl.Workbook.getWorkbook(ByteArrayInputStream(bytes))
        return try {
            require(book.numberOfSheets in 1..30) { "工作表较多，请拆分后选择课表文件" }
            (0 until book.numberOfSheets).map { index ->
                val sheet = book.getSheet(index)
                require(sheet.rows.toLong() * sheet.columns <= 200000) { "工作表内容较多，请先保留课表区域" }
                val rows =
                    JsonArray().apply {
                        for (r in 0 until sheet.rows) add(
                            JsonArray().apply {
                                for (c in 0 until sheet.columns) add(sheet.getCell(c, r).contents)
                            }
                        )
                    }
                val merged =
                    JsonArray().apply {
                        sheet.mergedCells.forEach { range ->
                            add(
                                JsonObject().apply {
                                    addProperty("startRow", range.topLeft.row)
                                    addProperty("startColumn", range.topLeft.column)
                                    addProperty("endRow", range.bottomRight.row)
                                    addProperty("endColumn", range.bottomRight.column)
                                }
                            )
                        }
                    }
                sheet.name to
                    JsonObject().apply {
                        addProperty("name", sheet.name)
                        add("rows", rows)
                        add("mergedCells", merged)
                    }
            }
        } finally {
            book.close()
        }
    }

    private fun xlsx(bytes: ByteArray): List<Pair<String, JsonObject>> {
        val files = mutableMapOf<String, ByteArray>()
        var total = 0
        var count = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++count <= 2000) { "表格文件结构过大" }
                if (
                    entry.name in
                        listOf(
                            "xl/sharedStrings.xml",
                            "xl/workbook.xml",
                            "xl/_rels/workbook.xml.rels",
                        ) || entry.name.matches(Regex("xl/worksheets/[^/]+\\.xml"))
                ) {
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = zip.read(buf)
                        if (n < 0) break
                        total += n
                        require(out.size() + n <= 8 * 1024 * 1024 && total <= 16 * 1024 * 1024) {
                            "解压后的表格较大，请先保留课表区域"
                        }
                        out.write(buf, 0, n)
                    }
                    files[entry.name] = out.toByteArray()
                }
                zip.closeEntry()
            }
        }
        val factory =
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                // Android's DOM provider does not expose every desktop Xerces feature.
                // The mandatory preflight and resolver below remain active on both providers.
                runCatching {
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                }
                runCatching {
                    setFeature("http://xml.org/sax/features/external-general-entities", false)
                }
                runCatching {
                    setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                }
            }
        fun parse(bytes: ByteArray): org.w3c.dom.Document {
            // Removing NULs also detects ASCII declarations in UTF-16/32 encodings.
            val declarations = bytes.toString(Charsets.ISO_8859_1).replace("\u0000", "")
            require(!Regex("(?i)<!\\s*(?:DOCTYPE|ENTITY)\\b").containsMatchIn(declarations)) {
                "表格包含不支持的 XML 声明"
            }
            return factory
                .newDocumentBuilder()
                .apply {
                    setEntityResolver { _, _ ->
                        throw org.xml.sax.SAXException("External XML entities are disabled")
                    }
                }
                .parse(ByteArrayInputStream(bytes))
        }
        val shared =
            files["xl/sharedStrings.xml"]
                ?.let {
                    val list = parse(it).getElementsByTagName("si")
                    (0 until list.length).map { i -> list.item(i).textContent }
                }
                .orEmpty()
        val relations = mutableMapOf<String, String>()
        files["xl/_rels/workbook.xml.rels"]?.let {
            val nodes = parse(it).getElementsByTagName("Relationship")
            for (i in 0 until nodes.length) {
                val n = nodes.item(i) as Element
                if (n.getAttribute("TargetMode") != "External")
                    relations[n.getAttribute("Id")] =
                        URI("xl/").resolve(n.getAttribute("Target")).normalize().path.trimStart('/')
            }
        }
        val names = mutableMapOf<String, String>()
        files["xl/workbook.xml"]?.let {
            val nodes = parse(it).getElementsByTagName("sheet")
            for (i in 0 until nodes.length) {
                val n = nodes.item(i) as Element
                val file =
                    relations[n.getAttribute("r:id")] ?: "xl/worksheets/sheet" + (i + 1) + ".xml"
                names[file] = n.getAttribute("name")
            }
        }
        val paths = files.keys.filter { it.startsWith("xl/worksheets/") }.sorted()
        require(paths.size in 1..30) { "工作表较多，请拆分后选择课表文件" }
        return paths.mapIndexed { index, path ->
            val doc = parse(files[path]!!)
            val nodes = doc.getElementsByTagName("row")
            require(nodes.length <= 10000) { "工作表行数较多，请先保留课表区域" }
            val rows = JsonArray()
            val rowNumbers = JsonArray()
            var cellsCount = 0
            for (i in 0 until nodes.length) {
                val cells = (nodes.item(i) as Element).getElementsByTagName("c")
                cellsCount += cells.length
                require(cellsCount <= 200000)
                val values = mutableListOf<String>()
                for (j in 0 until cells.length) {
                    val cell = cells.item(j) as Element
                    val column =
                        cell.getAttribute("r").takeWhile(Char::isLetter).fold(0) { a, c ->
                            a * 26 + c.uppercaseChar().code - 'A'.code + 1
                        } - 1
                    require(column in 0..1000) { "工作表列数较多" }
                    while (values.size <= column) values.add("")
                    val raw = cell.getElementsByTagName("v").item(0)?.textContent.orEmpty()
                    values[column] =
                        when (cell.getAttribute("t")) {
                            "s" -> shared.getOrElse(raw.toInt()) { "" }
                            "inlineStr" ->
                                cell.getElementsByTagName("is").item(0)?.textContent.orEmpty()
                            else -> raw
                        }
                }
                if (values.any(String::isNotBlank)) {
                    rows.add(Gson().toJsonTree(values))
                    rowNumbers.add(
                        (nodes.item(i) as Element).getAttribute("r").toIntOrNull() ?: i + 1
                    )
                }
            }
            val merged = doc.getElementsByTagName("mergeCell")
            val title = names[path]?.takeIf(String::isNotBlank) ?: "工作表 " + (index + 1)
            title to
                JsonObject().apply {
                    addProperty("name", title)
                    add("rows", rows)
                    add("rowNumbers", rowNumbers)
                    add(
                        "mergedCells",
                        JsonArray().apply {
                            for (i in 0 until merged.length) add(
                                (merged.item(i) as Element).getAttribute("ref")
                            )
                        },
                    )
                }
        }
    }
}
