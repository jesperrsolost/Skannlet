package com.jrs.skannlet.ui.itemlist

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.jrs.skannlet.R
import com.jrs.skannlet.app.withUserActivity
import com.jrs.skannlet.data.itemlist.ItemListCsv
import com.jrs.skannlet.data.model.Product
import com.jrs.skannlet.data.storage.RoomStorage
import com.jrs.skannlet.ui.profile.components.ProfileSubpageHeader
import java.io.InputStreamReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ItemListRoute(
    printing: Boolean,
    onPrint: (List<Product>) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val catalog by remember(context) { RoomStorage(context).observeProducts() }
        .collectAsState(initial = emptyList())
    val preferences = remember(context) { context.getSharedPreferences("item_list", 0) }
    var entries by remember(preferences) {
        mutableStateOf(preferences.getString("entries", null)?.let {
            runCatching { ItemListCsv.decode(it) }.getOrNull()
        } ?: emptyList())
    }
    var query by rememberSaveable { mutableStateOf("") }
    var addingItem by rememberSaveable { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<List<Product>?>(null) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun runFileAction(errorMessage: String, action: suspend () -> Unit) {
        busy = true
        status = null
        scope.launch {
            try {
                action()
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                status = errorMessage
            } finally {
                busy = false
            }
        }
    }

    suspend fun save(updated: List<Product>) {
        withContext(Dispatchers.IO) {
            check(preferences.edit().putString("entries", ItemListCsv.encode(updated)).commit())
        }
        entries = updated
    }

    fun update(updated: List<Product>) {
        runFileAction("Varelisten kunne ikke lagres.") { save(updated) }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runFileAction("Import mislyktes. Kontroller CSV-formatet og at hver strekkode bare forekommer én gang.") {
            val imported = withContext(Dispatchers.IO) {
                val input = checkNotNull(context.contentResolver.openInputStream(uri))
                InputStreamReader(input, Charsets.UTF_8.newDecoder()).use { ItemListCsv.decode(it.readText()) }
            }
            if (entries.isEmpty()) {
                save(imported)
                status = "Varelisten er importert."
            } else {
                pendingImport = imported
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) runFileAction("Varelisten kunne ikke eksporteres.") {
            val exported = entries
            withContext(Dispatchers.IO) {
                val output = checkNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                output.writer(Charsets.UTF_8).use { it.write(ItemListCsv.encode(exported)) }
            }
            status = "Varelisten er eksportert."
        }
    }

    val results = remember(catalog, query) {
        val term = query.trim()
        if (term.isEmpty()) emptyList() else catalog.asSequence()
            .map { it.value }
            .filter { it.barcode.contains(term, ignoreCase = true) || it.productName.contains(term, ignoreCase = true) }
            .take(50)
            .toList()
    }
    val canEdit = !busy && !printing

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { ProfileSubpageHeader("Vareliste", onBack) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = canEdit,
                    onClick = withUserActivity { importLauncher.launch(arrayOf("*/*")) },
                ) { Text("Importer CSV") }
                OutlinedButton(
                    enabled = canEdit,
                    onClick = withUserActivity { exportLauncher.launch("vareliste.csv") },
                ) { Text("Eksporter CSV") }
            }
        }
        status?.let { message -> item { Text(message) } }
        item {
            OutlinedButton(
                enabled = canEdit,
                onClick = withUserActivity {
                    status = null
                    addingItem = true
                },
            ) { Text("Legg til vare") }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Søk etter produkt") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
        }
        if (query.isNotBlank() && results.isEmpty()) item { Text("Ingen produkter funnet.") }
        items(results) { product ->
            OutlinedButton(
                enabled = canEdit && entries.none { it.barcode == product.barcode },
                onClick = withUserActivity {
                    update(entries + product)
                    query = ""
                },
            ) {
                val action = if (entries.any { it.barcode == product.barcode }) "Lagt til" else "Legg til"
                Text("$action ${product.productName} (${product.barcode})")
            }
        }
        item {
            Button(enabled = canEdit && entries.isNotEmpty(), onClick = withUserActivity { onPrint(entries) }) {
                Text(if (printing) "Sender etiketter …" else "Skriv ut alle etiketter")
            }
        }
        if (entries.isEmpty()) item { Text("Varelisten er tom.") }
        items(entries, key = { it.barcode }) { entry ->
            Column {
                Text(entry.productName, style = MaterialTheme.typography.titleMedium)
                Text(entry.barcode)
                Row {
                    TextButton(
                        enabled = canEdit,
                        onClick = withUserActivity { onPrint(listOf(entry)) },
                    ) { Text("Skriv ut") }
                    IconButton(
                        enabled = canEdit,
                        onClick = withUserActivity { update(entries.filterNot { it.barcode == entry.barcode }) },
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.delete_24px),
                            contentDescription = "Fjern vare",
                        )
                    }
                }
            }
        }
    }

    if (addingItem) {
        var barcodeInput by rememberSaveable { mutableStateOf("") }
        var descriptionInput by rememberSaveable { mutableStateOf("") }
        val barcode = barcodeInput.trim()
        val description = descriptionInput.trim()
        val duplicateBarcode = entries.any { it.barcode == barcode }

        AlertDialog(
            onDismissRequest = { if (!busy) addingItem = false },
            title = { Text("Legg til vare") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = barcodeInput,
                        onValueChange = { barcodeInput = it },
                        enabled = !busy,
                        label = { Text("Strekkode") },
                        singleLine = true,
                        isError = duplicateBarcode,
                        supportingText = if (duplicateBarcode) {
                            { Text("Strekkoden finnes allerede i varelisten.") }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = descriptionInput,
                        onValueChange = { descriptionInput = it },
                        enabled = !busy,
                        label = { Text("Beskrivelse") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    status?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = canEdit && barcode.isNotEmpty() && description.isNotEmpty() && !duplicateBarcode,
                    onClick = withUserActivity {
                        runFileAction("Varelisten kunne ikke lagres.") {
                            save(entries + Product(barcode = barcode, productName = description))
                            addingItem = false
                        }
                    },
                ) { Text("Legg til") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { addingItem = false }) { Text("Avbryt") }
            },
        )
    }

    pendingImport?.let { imported ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Erstatt varelisten?") },
            text = { Text("Filen erstatter alle varene i den lagrede listen.") },
            confirmButton = {
                TextButton(onClick = withUserActivity {
                    pendingImport = null
                    runFileAction("Varelisten kunne ikke lagres.") {
                        save(imported)
                        status = "Varelisten er importert."
                    }
                }) { Text("Erstatt") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Avbryt") } },
        )
    }
}
