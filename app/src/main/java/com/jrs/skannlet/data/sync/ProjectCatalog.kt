package com.jrs.skannlet.data.sync

import com.jrs.skannlet.data.importer.parseCsvRecords

internal data class CatalogProject(val number: String, val name: String) {
    val title: String get() = "$number – $name"
}

internal object ProjectCatalog {
    fun parse(csv: String): List<CatalogProject> {
        val records = parseCsvRecords(csv.removePrefix("\uFEFF"), ',')
        val headerIndex = records.indexOfFirst { row ->
            row.map(String::trim).let { "Prosjekt nr." in it && "Navn" in it }
        }
        require(headerIndex >= 0) { "CSV-filen mangler kolonnene Prosjekt nr. og Navn." }
        val header = records[headerIndex].map(String::trim)
        val numberIndex = header.indexOf("Prosjekt nr.")
        val nameIndex = header.indexOf("Navn")
        val projects = records.drop(headerIndex + 1).mapNotNull { row ->
            val number = row.getOrNull(numberIndex)?.trim().orEmpty()
            val name = row.getOrNull(nameIndex)?.trim().orEmpty()
            if (number.isBlank() || name.isBlank()) null else CatalogProject(number, name)
        }.distinct()
        require(projects.isNotEmpty()) { "CSV-filen inneholder ingen prosjekter." }
        return projects
    }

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
