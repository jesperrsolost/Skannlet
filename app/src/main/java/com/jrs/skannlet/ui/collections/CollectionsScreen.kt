package com.jrs.skannlet.ui.collections

import com.jrs.skannlet.app.rememberUserListState
import com.jrs.skannlet.app.withUserActivity
import com.jrs.skannlet.app.LocalUserActivity

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jrs.skannlet.R
import com.jrs.skannlet.app.CollectionListItemUiState
import com.jrs.skannlet.app.CollectionsUiState
import com.jrs.skannlet.app.UserUiState
import com.jrs.skannlet.data.sync.CatalogProject
import com.jrs.skannlet.data.sync.ProjectCatalog
import com.jrs.skannlet.data.sync.ProjectSync
import com.jrs.skannlet.ui.components.AppHeader
import com.jrs.skannlet.ui.components.UserPickerDialog
import com.jrs.skannlet.util.formatDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CollectionsRoute(
    uiState: CollectionsUiState,
    activeUserName: String?,
    users: List<UserUiState>,
    onCreateCollection: (String, Boolean) -> Unit,
    onOpenCollection: (String) -> Unit,
    onSetActiveCollection: (String) -> Unit,
    onSetCollectionReturnStatus: (String, Boolean) -> Unit,
    onLockCollection: (String) -> Unit,
    onUnlockCollection: (String) -> Unit,
    onDeleteCollection: (String) -> Unit,
    onSetActiveUser: (String) -> Unit,
    onSelectUserForNewCollection: suspend (String) -> String?,
    modifier: Modifier = Modifier,
) {
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var pendingCollectionName by rememberSaveable { mutableStateOf<String?>(null) }
    var showUserPicker by rememberSaveable { mutableStateOf(false) }
    var showNewCollectionUserPicker by rememberSaveable { mutableStateOf(false) }
    var pendingUserId by rememberSaveable { mutableStateOf<String?>(null) }
    var userSelectionError by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteCollectionId by rememberSaveable { mutableStateOf<String?>(null) }
    val deleteCollection = uiState.items.firstOrNull { it.id == deleteCollectionId }

    CollectionsScreen(
        uiState = uiState,
        activeUserName = activeUserName,
        onCreateClick = { showNewCollectionUserPicker = true },
        onChangeUserClick = { showUserPicker = true },
        onOpenCollection = onOpenCollection,
        onSetActiveCollection = onSetActiveCollection,
        onSetCollectionReturnStatus = onSetCollectionReturnStatus,
        onLockCollection = onLockCollection,
        onUnlockCollection = onUnlockCollection,
        onDeleteCollection = { collectionId -> deleteCollectionId = collectionId },
        modifier = modifier,
    )

    LaunchedEffect(pendingUserId) {
        val userId = pendingUserId ?: return@LaunchedEffect
        val error = onSelectUserForNewCollection(userId)
        pendingUserId = null
        if (error == null) {
            showNewCollectionUserPicker = false
            showCreateDialog = true
        } else {
            userSelectionError = error
        }
    }

    if (showNewCollectionUserPicker) {
        UserPickerDialog(
            users = users,
            title = "Velg aktiv bruker",
            allowActiveUserSelection = true,
            selectionEnabled = pendingUserId == null,
            errorMessage = userSelectionError,
            onSelectUser = { userId ->
                userSelectionError = null
                pendingUserId = userId
            },
            onDismiss = {
                pendingUserId = null
                userSelectionError = null
                showNewCollectionUserPicker = false
            },
        )
    }

    if (showCreateDialog) {
        CreateCollectionDialog(
            onConfirm = { name ->
                showCreateDialog = false
                pendingCollectionName = name
            },
            onDismiss = { showCreateDialog = false },
        )
    }

    pendingCollectionName?.let { name ->
        AlertDialog(
            onDismissRequest = withUserActivity { pendingCollectionName = null },
            title = { Text("Velg prosjekttype") },
            confirmButton = {
                Button(onClick = withUserActivity {
                    pendingCollectionName = null
                    onCreateCollection(name, false)
                }) { Text("Utlevering") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = withUserActivity { pendingCollectionName = null }) {
                        Text("Avbryt")
                    }
                    TextButton(onClick = withUserActivity {
                        pendingCollectionName = null
                        onCreateCollection(name, true)
                    }) { Text("Retur") }
                }
            },
        )
    }

    if (showUserPicker) {
        UserPickerDialog(
            users = users,
            onSelectUser = { userId ->
                showUserPicker = false
                onSetActiveUser(userId)
            },
            onDismiss = { showUserPicker = false },
        )
    }

    if (deleteCollectionId != null) {
        AlertDialog(
            onDismissRequest = withUserActivity { deleteCollectionId = null },
            title = { Text("Slett prosjekt") },
            text = {
                Text(
                    "Prosjektet \"${deleteCollection?.name ?: "valgt prosjekt"}\" og alle scannede rader slettes lokalt.",
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    onClick = withUserActivity {
                        val collectionId = deleteCollectionId ?: return@withUserActivity
                        deleteCollectionId = null
                        onDeleteCollection(collectionId)
                    },
                ) {
                    Text("Slett")
                }
            },
            dismissButton = {
                TextButton(onClick = withUserActivity { deleteCollectionId = null }) {
                    Text("Avbryt")
                }
            },
        )
    }
}

@Composable
private fun CreateCollectionDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val recordUserActivity = LocalUserActivity.current
    var name by rememberSaveable { mutableStateOf("") }
    var showSuggestions by rememberSaveable { mutableStateOf(true) }
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { ProjectSync.preferences(context) }
    var catalogRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == ProjectSync.CATALOG_KEY) catalogRevision++
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val projects by produceState(emptyList<CatalogProject>(), context, catalogRevision) {
        value = withContext(Dispatchers.IO) { ProjectSync.loadCatalog(context) }
    }
    val suggestions = remember(projects, name, showSuggestions) {
        if (showSuggestions) ProjectCatalog.suggestions(projects, name) else emptyList()
    }

    AlertDialog(
        onDismissRequest = withUserActivity(onDismiss),
        title = { Text("Nytt prosjekt") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        recordUserActivity()
                        name = it
                        showSuggestions = true
                    },
                    label = { Text("Navn på prosjekt") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                suggestions.forEach { project ->
                    TextButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = withUserActivity {
                            name = project.title
                            showSuggestions = false
                        },
                    ) {
                        Text(project.title, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.trim().isNotEmpty(),
                onClick = withUserActivity { onConfirm(name.trim()) },
            ) {
                Text("Neste")
            }
        },
        dismissButton = {
            TextButton(onClick = withUserActivity(onDismiss)) {
                Text("Avbryt")
            }
        },
    )
}

@Composable
fun CollectionsScreen(
    uiState: CollectionsUiState,
    activeUserName: String?,
    onCreateClick: () -> Unit,
    onChangeUserClick: () -> Unit,
    onOpenCollection: (String) -> Unit,
    onSetActiveCollection: (String) -> Unit,
    onSetCollectionReturnStatus: (String, Boolean) -> Unit,
    onLockCollection: (String) -> Unit,
    onUnlockCollection: (String) -> Unit,
    onDeleteCollection: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val normalizedSearchQuery = searchQuery.trim()
    val filteredItems = remember(uiState.items, normalizedSearchQuery) {
        if (normalizedSearchQuery.isBlank()) {
            uiState.items
        } else {
            uiState.items.filter { item ->
                item.name.contains(normalizedSearchQuery, ignoreCase = true)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AppHeader(
            title = "Prosjekter",
            activeUserName = activeUserName,
            onChangeUserClick = onChangeUserClick,
            modifier = Modifier.fillMaxWidth(),
        )

        if (uiState.items.isEmpty()) {
            EmptyCollections(onCreateClick = onCreateClick)
        } else {
            CollectionSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
            )
            CreateCollectionButton(
                text = "Nytt prosjekt",
                onClick = onCreateClick,
                modifier = Modifier.fillMaxWidth(),
            )

            if (filteredItems.isEmpty()) {
                EmptySearchResults(
                    query = normalizedSearchQuery,
                    onClearSearch = { searchQuery = "" },
                )
            } else {
                LazyColumn(
                    state = rememberUserListState(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        CollectionListItem(
                            item = item,
                            onOpen = { onOpenCollection(item.id) },
                            onSetActive = { onSetActiveCollection(item.id) },
                            onSetReturnStatus = { isReturn ->
                                onSetCollectionReturnStatus(item.id, isReturn)
                            },
                            onLock = { onLockCollection(item.id) },
                            onUnlock = { onUnlockCollection(item.id) },
                            onDelete = { onDeleteCollection(item.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val recordUserActivity = LocalUserActivity.current
    OutlinedTextField(
        value = query,
        onValueChange = { recordUserActivity(); onQueryChange(it) },
        label = { Text("Søk i prosjekter") },
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun EmptyCollections(
    onCreateClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Ingen prosjekter ennå",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Opprett et prosjekt før scanning.",
                style = MaterialTheme.typography.bodyMedium,
            )
            CreateCollectionButton(
                text = "Opprett prosjekt",
                onClick = onCreateClick,
            )
        }
    }
}

@Composable
private fun CreateCollectionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = withUserActivity(onClick),
        modifier = modifier,
    ) {
        Icon(
            painter = painterResource(R.drawable.add_24px),
            contentDescription = null,
        )
        Text(
            text = text,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun EmptySearchResults(
    query: String,
    onClearSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Ingen prosjekter funnet",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Ingen prosjekter matcher \"$query\".",
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = withUserActivity(onClearSearch)) {
                Text("Tøm søk")
            }
        }
    }
}

@Composable
private fun CollectionListItem(
    item: CollectionListItemUiState,
    onOpen: () -> Unit,
    onSetActive: () -> Unit,
    onSetReturnStatus: (Boolean) -> Unit,
    onLock: () -> Unit,
    onUnlock: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by rememberSaveable { mutableStateOf(false) }

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = withUserActivity(onOpen)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.isReturn) ReturnTag()
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = "${item.scanCount} skanninger",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Sist endret: ${formatDateTime(item.updatedAt)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.isActive) {
                        AssistChip(
                            onClick = {},
                            label = { Text("Aktiv") },
                        )
                    }
                    IconButton(onClick = withUserActivity { menuExpanded = true }) {
                        Icon(
                            painter = painterResource(R.drawable.more_vert_24px),
                            contentDescription = "Flere valg",
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = withUserActivity { menuExpanded = false },
                    ) {
                        if (item.isLocked) {
                            DropdownMenuItem(
                                text = { Text("Lås opp prosjekt") },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.lock_open_right_24px),
                                        contentDescription = null,
                                    )
                                },
                                onClick = withUserActivity {
                                    menuExpanded = false
                                    onUnlock()
                                },
                            )
                        } else {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (item.isReturn) {
                                            "Fjern returmerking"
                                        } else {
                                            "Merk som retur"
                                        },
                                    )
                                },
                                trailingIcon = {
                                    Checkbox(
                                        checked = item.isReturn,
                                        onCheckedChange = null,
                                    )
                                },
                                onClick = withUserActivity {
                                    menuExpanded = false
                                    onSetReturnStatus(!item.isReturn)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Lås prosjekt") },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.lock_24px),
                                        contentDescription = null,
                                    )
                                },
                                onClick = withUserActivity {
                                    menuExpanded = false
                                    onLock()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Slett prosjekt") },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.delete_24px),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = withUserActivity {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = withUserActivity(onOpen)) {
                    Text("Åpne")
                }
                if (item.isLocked) {
                    OutlinedButton(
                        enabled = false,
                        onClick = {},
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.lock_24px),
                            contentDescription = "Prosjekt låst",
                        )
                    }
                } else {
                    OutlinedButton(
                        enabled = !item.isActive,
                        onClick = withUserActivity(onSetActive),
                    ) {
                        Text("Sett aktiv")
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CollectionsScreenPreview() {
    CollectionsScreen(
        uiState = CollectionsUiState(
            items = listOf(
                CollectionListItemUiState(
                    id = "1",
                    projectNumber = 1,
                    name = "Varetelling juni",
                    isReturn = true,
                    scanCount = 3,
                    updatedAt = System.currentTimeMillis(),
                    isActive = true,
                    isLocked = false,
                ),
            ),
            activeCollectionId = "1",
        ),
        activeUserName = "Ola Nordmann",
        onCreateClick = {},
        onChangeUserClick = {},
        onOpenCollection = {},
        onSetActiveCollection = {},
        onSetCollectionReturnStatus = { _, _ -> },
        onLockCollection = {},
        onUnlockCollection = {},
        onDeleteCollection = {},
    )
}
