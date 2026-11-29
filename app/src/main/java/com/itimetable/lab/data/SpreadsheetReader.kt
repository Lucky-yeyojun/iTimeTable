package com.itimetable.lab.data

import com.itimetable.lab.domain.ParsedSchedule
import com.itimetable.lab.domain.Transfer
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

object SpreadsheetReader {
    fun read(bytes: ByteArray, filename: String): ParsedSchedule {
        require(bytes.size <= 20 * 1024 * 1024) { "文件过大，请选择 20 MB 以下的课表文件" }
        if (filename.endsWith(".xls", true)) {
            val book = jxl.Workbook.getWorkbook(ByteArrayInputStream(bytes))
            return try {
                val s = book.getSheet(0)
                Transfer.fromRows(
                    (0 until s.rows).map { r ->
                        (0 until s.columns).map { c -> s.getCell(c, r).contents }
                    }
                )
            } finally {
                book.close()
            }
        }
        val files = mutableMapOf<String, ByteArray>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name in listOf("xl/sharedStrings.xml", "xl/worksheets/sheet1.xml")) {
                    val content = zip.readBytesLimited(8 * 1024 * 1024)
                    total += content.size
                    require(total <= 12 * 1024 * 1024) { "表格内容过大" }
                    files[entry.name] = content
                }
                zip.closeEntry()
            }
        }
        val factory =
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            }
        fun parse(data: ByteArray) = factory.newDocumentBuilder().parse(ByteArrayInputStream(data))
        val shared =
            files["xl/sharedStrings.xml"]?.let { data ->
                val list = parse(data).getElementsByTagName("si")
                (0 until list.length).map { list.item(it).textContent }
            } ?: emptyList()
        val sheet = files["xl/worksheets/sheet1.xml"] ?: error("未找到 Excel 第一个工作表")
        val rows = parse(sheet).getElementsByTagName("row")
        val result = mutableListOf<List<String>>()
        for (i in 0 until rows.length) {
            val cells = (rows.item(i) as Element).getElementsByTagName("c")
            val row = mutableListOf<String>()
            for (j in 0 until cells.length) {
                val c = cells.item(j) as Element
                val col =
                    c.getAttribute("r")
                        .takeWhile { it.isLetter() }
                        .fold(0) { a, ch -> a * 26 + ch.code - 'A'.code + 1 } - 1
                require(col in 0..1000) { "表格列数超出范围" }
                while (row.size <= col) row.add("")
                val raw = c.getElementsByTagName("v").item(0)?.textContent.orEmpty()
                row[col] =
                    when (c.getAttribute("t")) {
                        "s" -> shared.getOrElse(raw.toInt()) { "" }
                        "inlineStr" -> c.getElementsByTagName("is").item(0)?.textContent.orEmpty()
                        else -> raw
                    }
            }
            if (row.any { it.isNotBlank() }) result.add(row)
        }
        return Transfer.fromRows(result)
    }

    private fun java.io.InputStream.readBytesLimited(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            require(out.size() + n <= max) { "解压后的表格内容过大" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
