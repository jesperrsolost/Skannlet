package com.jrs.skannlet.ui.components

import com.jrs.skannlet.app.withUserActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.jrs.skannlet.app.UserUiState

@Composable
fun UserPickerDialog(
    users: List<UserUiState>,
    onSelectUser: (String) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Bytt bruker",
    allowActiveUserSelection: Boolean = false,
    dismissible: Boolean = true,
    selectionEnabled: Boolean = true,
    errorMessage: String? = null,
) {
    AlertDialog(
        onDismissRequest = withUserActivity { if (dismissible) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (errorMessage != null) Text(errorMessage)
                if (users.isEmpty()) {
                    Text("Ingen brukere er opprettet.")
                } else {
                    users.forEach { user ->
                        TextButton(
                            enabled = selectionEnabled && (allowActiveUserSelection || !user.isActive),
                            onClick = withUserActivity { onSelectUser(user.id) },
                        ) {
                            Text(if (user.isActive) "${user.name} (aktiv)" else user.name)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            if (dismissible) {
                TextButton(onClick = withUserActivity(onDismiss)) {
                    Text("Avbryt")
                }
            }
        },
    )
}
