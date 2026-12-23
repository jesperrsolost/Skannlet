package com.jrs.skannlet.data.sync

import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException

internal object ProjectWorkbook {
    private const val MAX_EXPANDED_BYTES = 20 * 1024 * 1024
    private const val MAX_ENTRIES = 1024

    fun parse(bytes: ByteArray): List<CatalogProject> {
        val files = readArchive(bytes)
        val workbook = files.xml("xl/workbook.xml")
        val relationships = files.xml("xl/_rels/workbook.xml.rels").children("Relationship")
            .filter { it.getAttribute("TargetMode") != "External" }
            .associateBy { it.getAttribute("Id") }
        val strings = relationships.values.firstOrNull { it.getAttribute("Type").endsWith("/sharedStrings") }
            ?.let { relation -> files.xml(target(relation)).children("si").map(::stringValue).toList() }
            .orEmpty()

        val sheets = workbook.children("sheets").firstOrNull()?.children("sheet").orEmpty()
        for (sheet in sheets) {
            val id = sheet.attributes.let { attributes ->
                (0 until attributes.length).asSequence().map { attributes.item(it) }
                    .firstOrNull { it.localName == "id" && it.namespaceURI?.endsWith("/relationships") == true }
                    ?.nodeValue
            }
            val relation = relationships[id] ?: continue
            if (!relation.getAttribute("Type").endsWith("/worksheet")) continue
            val rows = files.xml(target(relation)).children("sheetData").firstOrNull()?.children("row").orEmpty()
            val projects = ProjectCatalog.parseRows(rows.map { readRow(it, strings) })
            if (projects != null) return projects
        }
        error("Excel-filen mangler et ark med kolonnene Prosjekt nr. og Navn.")
    }

    private fun readArchive(bytes: ByteArray): Map<String, ByteArray> {
        val files = mutableMapOf<String, ByteArray>()
        var expandedBytes = 0
        var entries = 0
        ZipInputStream(bytes.inputStream()).use { archive ->
            val buffer = ByteArray(8192)
            while (true) {
                val entry = archive.nextEntry ?: break
                require(++entries <= MAX_ENTRIES) { "Excel-filen inneholder for mange deler." }
                val xml = !entry.isDirectory && entry.name.startsWith("xl/") &&
                    (entry.name.endsWith(".xml") || entry.name == "xl/_rels/workbook.xml.rels")
                val output = if (xml) ByteArrayOutputStream() else null
                while (true) {
                    val count = archive.read(buffer)
                    if (count < 0) break
                    expandedBytes += count
                    require(expandedBytes <= MAX_EXPANDED_BYTES) { "Excel-filen er for stor etter utpakking." }
                    output?.write(buffer, 0, count)
                }
                if (output != null) {
                    require(files.put(entry.name, output.toByteArray()) == null) { "Excel-filen har dupliserte deler." }
                }
            }
        }
        return files
    }

    private fun Map<String, ByteArray>.xml(path: String): Element {
        val bytes = requireNotNull(get(path)) { "Excel-filen mangler en nødvendig del." }
        val text = bytes.inputStream().bufferedReader().use { it.readText() }.removePrefix("\uFEFF")
        require(!text.contains("<!DOCTYPE")) { "Excel-filen inneholder en dokumenttypedefinisjon." }
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> throw SAXException("Eksterne XML-referanser er ikke tillatt.") }
        return builder.parse(InputSource(StringReader(text))).documentElement
    }

    private fun target(relation: Element): String {
        val value = relation.getAttribute("Target")
        require(value.isNotBlank()) { "Excel-filen inneholder en ugyldig arkreferanse." }
        val target = java.net.URI("/xl/workbook.xml").resolve(value).normalize()
        require(target.scheme == null && target.authority == null && target.path.startsWith("/xl/")) {
            "Excel-filen inneholder en ugyldig arkreferanse."
        }
        return target.path.removePrefix("/")
    }

    private fun readRow(row: Element, strings: List<String>): Map<Int, String> = buildMap {
        var nextColumn = 0
        for (cell in row.children("c")) {
            val reference = cell.getAttribute("r")
            val column = if (reference.isEmpty()) nextColumn else {
                val letters = reference.takeWhile { it in 'A'..'Z' }
                require(letters.length in 1..3) { "Excel-filen inneholder en ugyldig cellereferanse." }
                letters.fold(0) { index, letter -> index * 26 + (letter - 'A' + 1) } - 1
            }
            require(column in 0 until 16384) { "Excel-filen inneholder en ugyldig kolonne." }
            nextColumn = column + 1

            val value = cell.children("v").firstOrNull()?.textContent.orEmpty()
            val text = when (cell.getAttribute("t")) {
                "s" -> requireNotNull(value.toIntOrNull()?.let(strings::getOrNull)) {
                    "Excel-filen inneholder en ugyldig tekstreferanse."
                }
                "inlineStr" -> cell.children("is").firstOrNull()?.let(::stringValue).orEmpty()
                "str" -> value
                "", "n" -> numberText(value)
                else -> ""
            }
            if (text.isNotEmpty()) put(column, text)
        }
    }

    private fun numberText(value: String): String {
        val number = value.toBigDecimalOrNull() ?: return ""
        val normalized = number.stripTrailingZeros()
        // Avoid expanding arbitrary exponents while retaining ordinary Excel project numbers.
        return if (normalized.scale() in -308..308) normalized.toPlainString() else number.toString()
    }

    private fun stringValue(element: Element): String = buildString {
        for (child in element.elements()) {
            when (child.localName) {
                "t" -> append(child.textContent)
                "r" -> child.children("t").forEach { append(it.textContent) }
            }
        }
    }

    private fun Element.children(name: String): Sequence<Element> = elements().filter { it.localName == name }

    private fun Element.elements(): Sequence<Element> =
        generateSequence(firstChild) { it.nextSibling }.filterIsInstance<Element>()
}
