package com.jrs.skannlet

import com.jrs.skannlet.data.sync.ProjectCatalog
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProjectWorkbookTest {
    @Test
    fun normalizesTheFirstMatchingSheetToCsv() {
        val actual = ProjectCatalog.parse(ProjectCatalog.validatedCsv(workbook()))
        val expected = ProjectCatalog.parse(
            "Prosjekt nr.,Navn\n00152,\"Glåmdal, \"\"tilbygg\"\"\"\n15263,Sørbyen",
        )

        assertEquals(expected, actual)
        assertEquals(expected.take(1), ProjectCatalog.suggestions(actual, "001"))
        assertEquals(expected.takeLast(1), ProjectCatalog.suggestions(actual, "sør"))
    }

    @Test
    fun rejectsWorkbooksWithoutProjectRows() {
        assertThrows(IllegalArgumentException::class.java) {
            ProjectCatalog.validatedCsv(workbook(rows = ""))
        }
    }

    @Test
    fun rejectsWorkbooksWithoutRequiredHeaders() {
        assertThrows(IllegalStateException::class.java) {
            ProjectCatalog.validatedCsv(workbook(header = "Sted"))
        }
    }

    @Test
    fun rejectsCorruptArchives() {
        assertThrows(Exception::class.java) {
            ProjectCatalog.validatedCsv(workbook().copyOf(22))
        }
    }

    @Test
    fun rejectsDocumentTypeDeclarations() {
        assertThrows(IllegalArgumentException::class.java) {
            ProjectCatalog.validatedCsv(workbook(prolog = "<!DOCTYPE worksheet SYSTEM 'file:///invalid'>"))
        }
    }

    private fun workbook(
        header: String = "Navn",
        rows: String = """
            <row r="3"><c r="A3" t="s"><v>0</v></c><c r="C3" t="inlineStr"><is><t>00152</t></is></c></row>
            <row r="4"><c r="C4"><v>1.5263E4</v></c><c r="A4" t="inlineStr"><is><t>Sørbyen</t></is></c></row>
        """.trimIndent(),
        prolog: String = "",
    ): ByteArray {
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val entries = mapOf(
            "xl/workbook.xml" to """
                <workbook xmlns:r="$rel"><sheets>
                  <sheet name="Forside" r:id="cover"/><sheet name="Prosjekter" r:id="projects"/>
                </sheets></workbook>
            """.trimIndent(),
            "xl/_rels/workbook.xml.rels" to """
                <Relationships>
                  <Relationship Id="projects" Type="$rel/worksheet" Target="/xl/worksheets/sheet1.xml"/>
                  <Relationship Id="cover" Type="$rel/worksheet" Target="worksheets/sheet2.xml"/>
                  <Relationship Id="strings" Type="$rel/sharedStrings" Target="sharedStrings.xml"/>
                </Relationships>
            """.trimIndent(),
            "xl/worksheets/sheet1.xml" to """
                $prolog<worksheet><sheetData>
                  <row r="1"><c t="inlineStr"><is><t>Prosjekt</t></is></c></row>
                  <row r="2"><c r="A2" t="inlineStr"><is><t>$header</t></is></c>
                    <c r="C2" t="inlineStr"><is><t>Prosjekt nr.</t></is></c></row>
                  $rows
                </sheetData></worksheet>
            """.trimIndent(),
            "xl/worksheets/sheet2.xml" to "<worksheet><sheetData/></worksheet>",
            "xl/sharedStrings.xml" to "<sst><si><r><t>Glåmdal, </t></r><r><t>\"tilbygg\"</t></r></si></sst>",
        )
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { archive ->
            for ((name, xml) in entries) {
                archive.putNextEntry(ZipEntry(name))
                archive.write(xml.toByteArray())
                archive.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
