package com.personal.edgeagent.presentation.privacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.presentation.components.EmptyState
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

const val PRIVACY_TITLE = "Privacy Dashboard"
const val PRIVACY_NETWORK_TITLE = "Network"
const val PRIVACY_STORAGE_TITLE = "Stored data"
const val PRIVACY_RETENTION_TITLE = "How long things are kept"
const val PRIVACY_ENCRYPTION_TITLE = "Encryption"
const val PRIVACY_PERMISSIONS_TITLE = "Permissions the app asks for"
const val PRIVACY_LOADING = "Reading the phone..."

@Composable
fun PrivacyRoute(onBack: () -> Unit, viewModel: PrivacyViewModel = hiltViewModel()) {
    PrivacyScreen(viewModel.report.collectAsStateWithLifecycle().value, onBack)
}

@Composable
fun PrivacyScreen(report: PrivacyReport?, onBack: () -> Unit) {
    ScreenScaffold(title = PRIVACY_TITLE, onBack = onBack) { padding ->
        if (report == null) {
            EmptyState(PRIVACY_LOADING, "", Modifier.padding(padding))
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(report.verdict, style = MaterialTheme.typography.titleLarge)
                Block(PRIVACY_NETWORK_TITLE, report.network)
                Block(PRIVACY_STORAGE_TITLE, report.storage)
                Block(PRIVACY_RETENTION_TITLE, report.retention)
                Block(PRIVACY_ENCRYPTION_TITLE, report.encryption)
                Block(PRIVACY_PERMISSIONS_TITLE, report.permissions)
            }
        }
    }
}

@Composable
private fun Block(title: String, lines: List<String>) {
    SectionCard(title) { lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) } }
}
