package com.jrs.skannlet.data.sync

import com.jrs.skannlet.data.importer.parseCsvRecords

internal data class CatalogProject(val number: String, val name: String) {
    val title: String get() = "$number – $name"
}

internal object ProjectCatalog {
    fun parse(csv: String): List<CatalogProject> {
        val rows = parseCsvRecords(csv.removePrefix("\uFEFF"), ',').asSequence().map { row ->
            row.withIndex().associate { it.index to it.value }
        }
        return requireNotNull(parseRows(rows)) { "CSV-filen mangler kolonnene Prosjekt nr. og Navn." }
    }

    fun parseRows(rows: Sequence<Map<Int, String>>): List<CatalogProject>? {
        val remaining = rows.iterator()
        while (remaining.hasNext()) {
            val headers = remaining.next().mapValues { it.value.trim() }
            val numberColumn = headers.entries.firstOrNull { it.value == "Prosjekt nr." }?.key ?: continue
            val nameColumn = headers.entries.firstOrNull { it.value == "Navn" }?.key ?: continue
            val projects = remaining.asSequence().mapNotNull { row ->
                val number = row[numberColumn]?.trim().orEmpty()
                val name = row[nameColumn]?.trim().orEmpty()
                if (number.isBlank() || name.isBlank()) null else CatalogProject(number, name)
            }.distinct().toList()
            require(projects.isNotEmpty()) { "Prosjektlisten inneholder ingen prosjekter." }
            return projects
        }
        return null
    }

    fun validatedCsv(bytes: ByteArray): String {
        if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte() &&
            bytes[2] == 3.toByte() && bytes[3] == 4.toByte()
        ) {
            val projects = ProjectWorkbook.parse(bytes)
            return buildString {
                appendLine("Prosjekt nr.,Navn")
                for (project in projects) {
                    append(quote(project.number))
                    append(',')
                    appendLine(quote(project.name))
                }
            }
        }
        return bytes.decodeToString(throwOnInvalidSequence = true).also { parse(it) }
    }

    private fun quote(value: String) = "\"${value.replace("\"", "\"\"")}\""

    fun suggestions(projects: List<CatalogProject>, query: String): List<CatalogProject> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return projects.filter {
            it.number.contains(term, ignoreCase = true) || it.name.contains(term, ignoreCase = true)
        }.sortedByDescending {
            it.number.startsWith(term, ignoreCase = true) || it.name.startsWith(term, ignoreCase = true)
        }.take(5)
    }
}
