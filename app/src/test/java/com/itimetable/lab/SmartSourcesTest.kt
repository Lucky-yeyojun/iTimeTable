package com.itimetable.lab

import com.google.gson.JsonParser
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class SmartSourcesTest {
    @Test
    fun readableSourcePreviewDoesNotExposeInternalCellKeys() {
        val raw =
            SmartSourceText.html(
                "<table><tr><td rowspan='2'>数学<br>第2-17周</td><td>周一</td></tr></table>"
            )
        val display = SmartSourceText.display(raw)
        assertTrue(display.contains("数学"))
        assertTrue(display.contains("2-17"))
        assertFalse(display.contains("rowSpan"))
        assertFalse(display.contains("cells"))
    }

    @Test
    fun compactDatesRemainAvailableWhileLongIdentifiersAreMasked() {
        val safe = SmartSourceText.clean("首周周一：20261130\n学号：3026106001\n数学 1-16周")
        assertTrue(safe.contains("20261130"))
        assertFalse(safe.contains("3026106001"))
    }

    @Test
    fun htmlDisguisedAsXlsIsReadable() {
        val choices =
            SmartSpreadsheets.options(
                "<html><table><tr><td>物理</td><td>1-16周</td></tr></table></html>".toByteArray(),
                "教务导出.xls",
            )
        assertEquals(1, choices.size)
        assertTrue(SmartSourceText.display(choices.single().text).contains("物理"))
    }

    @Test
    fun xlsxUsesWorkbookNamesSharedStringsSparseColumnsAndMergedRegions() {
        val files =
            mapOf(
                "xl/workbook.xml" to
                    """<workbook xmlns:r="urn:r"><sheets><sheet name="说明" r:id="r1"/><sheet name="课程" r:id="r2"/></sheets></workbook>""",
                "xl/_rels/workbook.xml.rels" to
                    """<Relationships><Relationship Id="r1" Target="worksheets/a.xml"/><Relationship Id="r2" Target="/xl/worksheets/b.xml"/></Relationships>""",
                "xl/sharedStrings.xml" to """<sst><si><t>高等数学</t></si></sst>""",
                "xl/worksheets/a.xml" to
                    """<worksheet><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>填写说明</t></is></c></row></sheetData></worksheet>""",
                "xl/worksheets/b.xml" to
                    """<worksheet><sheetData><row r="1"><c r="C1" t="s"><v>0</v></c></row></sheetData><mergeCells><mergeCell ref="C1:C2"/></mergeCells></worksheet>""",
            )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            files.forEach { (name, data) ->
                z.putNextEntry(ZipEntry(name))
                z.write(data.toByteArray())
                z.closeEntry()
            }
        }
        val choices = SmartSpreadsheets.options(out.toByteArray(), "课表.xlsx")
        assertEquals(listOf("说明", "课程", "全部工作表"), choices.map { it.name })
        val row = JsonParser.parseString(choices[1].text).asJsonObject
        assertEquals("高等数学", row["rows"].asJsonArray[0].asJsonArray[2].asString)
        assertEquals("C1:C2", row["mergedCells"].asJsonArray[0].asString)
        assertTrue(SmartSourceText.display(choices.last().text).contains("【课程】"))
    }

    @Test
    fun xlsKeepsMultipleSheetsAndMergeGeometry() {
        val out = ByteArrayOutputStream()
        val book = jxl.Workbook.createWorkbook(out)
        book.createSheet("说明", 0).addCell(jxl.write.Label(0, 0, "填写说明"))
        book.createSheet("课程", 1).apply {
            addCell(jxl.write.Label(0, 0, "线性代数"))
            mergeCells(0, 0, 0, 1)
        }
        book.write()
        book.close()
        val choices = SmartSpreadsheets.options(out.toByteArray(), "课表.xls")
        assertEquals(3, choices.size)
        val source = JsonParser.parseString(choices[1].text).asJsonObject
        assertEquals(1, source["mergedCells"].asJsonArray[0].asJsonObject["endRow"].asInt)
        assertTrue(SmartSourceText.display(choices[1].text).contains("线性代数"))
    }

    @Test(expected = Exception::class)
    fun externalEntityXmlIsRejected() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            it.write(
                """<!DOCTYPE x [<!ENTITY secret SYSTEM "file:///unreadable-fixture">]><worksheet><sheetData><row><c r="A1"><v>&secret;</v></c></row></sheetData></worksheet>"""
                    .toByteArray()
            )
            it.closeEntry()
        }
        SmartSpreadsheets.options(out.toByteArray(), "课表.xlsx")
    }
}
