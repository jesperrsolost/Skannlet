package com.jrs.skannlet

import com.jrs.skannlet.data.itemlist.ItemListCsv
import com.jrs.skannlet.data.model.Product
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ItemListCsvTest {
    @Test
    fun roundTripsLeadingZerosNorwegianTextAndQuotedFields() {
        val entries = listOf(
            Product("00123", "Blå, \"stor\"\nfestebrakett"),
            Product("00456", "Rør"),
        )

        assertEquals(entries, ItemListCsv.decode("\uFEFF" + ItemListCsv.encode(entries)))
        assertEquals(emptyList<Product>(), ItemListCsv.decode(ItemListCsv.encode(emptyList())))
    }

    @Test
    fun rejectsDuplicateBarcodes() {
        val csv = "barcode,productName\n001,Rør\n001,Skap"
        assertThrows(IllegalArgumentException::class.java) { ItemListCsv.decode(csv) }
    }

    @Test
    fun readsPreviouslySavedListsWithAQuantityColumn() {
        val csv = "barcode,productName,quantity\n001,Rør,3"
        assertEquals(listOf(Product("001", "Rør")), ItemListCsv.decode(csv))
    }
}
