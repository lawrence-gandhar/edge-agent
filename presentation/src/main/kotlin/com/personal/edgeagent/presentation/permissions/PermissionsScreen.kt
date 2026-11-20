package com.personal.edgeagent.presentation.permissions

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard
import com.personal.edgeagent.presentation.components.StatusChip
import androidx.compose.material3.Text

const val GRANTED_LABEL = "Granted"
const val NOT_GRANTED_LABEL = "Not granted"
const val GRANT_LABEL = "Grant"
const val OPEN_SETTINGS_LABEL = "Open settings"

// The request is only offered when the platform can show it (API 33+, see PermissionManager.canRequestInApp).
@SuppressLint("InlinedApi")
@Composable
fun PermissionsRoute(onBack: () -> Unit, viewModel: PermissionsViewModel = hiltViewModel()) {
    val rows = viewModel.rows.collectAsStateWithLifecycle().value
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    // Only POST_NOTIFICATIONS, RECORD_AUDIO and READ_CONTACTS have an in-app dialog; refresh() re-reads the result.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refresh()
    }
    PermissionsScreen(
        rows = rows,
        onBack = onBack,
        onGrant = { launcher.launch(it.manifestName()) },
        onOpenSettings = viewModel::openSettings,
    )
}

@Composable
fun PermissionsScreen(
    rows: List<PermissionRowUi>,
    onBack: () -> Unit,
    onGrant: (AppPermission) -> Unit,
    onOpenSettings: (AppPermission) -> Unit,
) {
    ScreenScaffold(title = "Permissions", onBack = onBack) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(rows, key = { it.permission.name }) { row ->
                PermissionCard(
                    row = row,
                    onGrant = { onGrant(row.permission) },
                    onOpenSettings = { onOpenSettings(row.permission) },
                )
            }
        }
    }
}

@Composable
private fun PermissionCard(row: PermissionRowUi, onGrant: () -> Unit, onOpenSettings: () -> Unit) {
    SectionCard(title = row.title) {
        Text(row.description)
        StatusChip(text = if (row.granted) GRANTED_LABEL else NOT_GRANTED_LABEL)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (row.canRequestInApp) Button(onClick = onGrant) { Text(GRANT_LABEL) }
            OutlinedButton(onClick = onOpenSettings) { Text(OPEN_SETTINGS_LABEL) }
        }
    }
}

/** The manifest name of a permission that has an in-app dialog; the others are never asked for this way. */
@SuppressLint("InlinedApi")
private fun AppPermission.manifestName(): String = when (this) {
    AppPermission.RECORD_AUDIO -> Manifest.permission.RECORD_AUDIO
    AppPermission.READ_CONTACTS -> Manifest.permission.READ_CONTACTS
    AppPermission.CALL_PHONE -> Manifest.permission.CALL_PHONE
    else -> Manifest.permission.POST_NOTIFICATIONS
}
