package com.jrs.skannlet

import com.jrs.skannlet.data.sync.ProjectCatalog
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectCatalogTest {
    @Test
    fun parsesSharePointExport() {
        val projects = ProjectCatalog.parse(
            "\uFEFFProsjekt,\r\nProsjekt nr.,Navn\r\n00152,\"Glåmdal, tilbygg\"\r\n",
        )

        assertEquals("00152 – Glåmdal, tilbygg", projects.single().title)
    }

    @Test
    fun ranksPrefixesBeforeOtherMatchesAndLimitsResults() {
        val projects = ProjectCatalog.parse(
            """
            Prosjekt nr.,Navn
            91,Bygg Sør
            10,Sørbyen
            12,Sørenga
            14,Sørli
            15,Sørstrand
            16,Sørmarka
            17,Sørskogen
            """.trimIndent(),
        )

        assertEquals(listOf("10", "12", "14", "15", "16"), ProjectCatalog.suggestions(projects, " SØR ").map { it.number })
        assertEquals(listOf("10", "12", "14", "15", "16"), ProjectCatalog.suggestions(projects, "1").map { it.number })
        assertEquals(listOf("91"), ProjectCatalog.suggestions(projects, "91").map { it.number })
        assertEquals(emptyList<String>(), ProjectCatalog.suggestions(projects, " ").map { it.number })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnrelatedCsv() {
        ProjectCatalog.parse("Kode,Beskrivelse\n123,Et produkt")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCatalogWithoutProjects() {
        ProjectCatalog.parse("Prosjekt nr.,Navn\n123,\n,Uten nummer")
    }
}
