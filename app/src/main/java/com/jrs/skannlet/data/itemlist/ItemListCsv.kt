package com.jrs.skannlet.data.itemlist

import com.jrs.skannlet.data.importer.parseCsvRecords
import com.jrs.skannlet.data.model.Product

internal object ItemListCsv {
    private val header = listOf("barcode", "productName")

    fun decode(text: String): List<Product> {
        val records = parseCsvRecords(text.removePrefix("\uFEFF"), ',')
        val columns = records.firstOrNull()
        require(columns == header || columns == header + "quantity")
        val barcodes = mutableSetOf<String>()
        return records.drop(1).filterNot { it == listOf("") }.map { record ->
            require(record.size == columns.size)
            val (barcode, name) = record
            require(barcode.isNotBlank() && name.isNotBlank())
            require(barcodes.add(barcode))
            Product(barcode, name)
        }
    }

    fun encode(items: List<Product>): String = buildString {
        append(header.joinToString(","))
        append("\r\n")
        for (item in items) {
            append(quote(item.barcode))
            append(',')
            append(quote(item.productName))
            append("\r\n")
        }
    }

    private fun quote(value: String): String = "\"${value.replace("\"", "\"\"")}\""
}
