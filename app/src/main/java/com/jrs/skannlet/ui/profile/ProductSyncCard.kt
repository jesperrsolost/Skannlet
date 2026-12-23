package com.jrs.skannlet.ui.profile

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jrs.skannlet.data.sync.ProductSync
import com.jrs.skannlet.data.sync.ProjectSync
import java.net.URI
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ProductSyncCard() {
    val context = LocalContext.current
    CsvSyncCard(
        title = "Automatisk produktliste",
        description = "Bruk en offentlig nedlastingslenke til produktliste.csv. Alle med lenken kan lese filen.",
        preferences = ProductSync::preferences,
        onSave = { url, enabled -> ProductSync.configure(context, url, enabled) },
        onRefresh = { ProductSync.enqueue(context, replace = true) },
    )
}

@Composable
internal fun ProjectSyncCard() {
    val context = LocalContext.current
    CsvSyncCard(
        title = "Automatisk prosjektliste",
        description = "Bruk en direkte nedlastingslenke til Prosjektliste.csv som fungerer uten innlogging.",
        preferences = ProjectSync::preferences,
        onSave = { url, enabled -> ProjectSync.configure(context, url, enabled) },
        onRefresh = { ProjectSync.enqueue(context, replace = true) },
    )
}

@Composable
private fun CsvSyncCard(
    title: String,
    description: String,
    preferences: (Context) -> SharedPreferences,
    onSave: (String, Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember(context, preferences) { preferences(context) }
    var url by rememberSaveable { mutableStateOf(prefs.getString("url", "").orEmpty()) }
    var enabled by rememberSaveable { mutableStateOf(prefs.getBoolean("enabled", false)) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val validUrl = remember(url) {
        runCatching { URI(url.trim()).let { it.scheme.equals("https", true) && !it.host.isNullOrBlank() } }.getOrDefault(false)
    }
    // Read on every preference change to include updates made by background work.
    val lastSuccess = remember(revision) { prefs.getLong("last_success", 0) }
    val savedEnabled = remember(revision) { prefs.getBoolean("enabled", false) }
    val error = remember(revision) { prefs.getString("error", null) }
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description)
            OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("Sharepoint-Lenke") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = enabled, onCheckedChange = { enabled = it })
                Text(if (enabled) "Automatisk oppdatering på" else "Automatisk oppdatering av")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !enabled || validUrl, onClick = { onSave(url.trim(), enabled) }) { Text("Lagre") }
                OutlinedButton(enabled = savedEnabled, onClick = onRefresh) { Text("Oppdater nå") }
            }
            if (lastSuccess > 0) Text("Sist oppdatert: ${DateFormat.getDateTimeInstance().format(Date(lastSuccess))}")
            if (error != null) Text("Oppdatering feilet: $error", color = MaterialTheme.colorScheme.error)
        }
    }
}
