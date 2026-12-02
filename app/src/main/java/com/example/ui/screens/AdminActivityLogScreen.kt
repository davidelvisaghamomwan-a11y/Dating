package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AdminActivityLogRecord
import com.example.ui.theme.CoralRose
import com.example.ui.theme.EmeraldMint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AdminLogFilter(val label: String) {
    ALL("All"),
    CONTENT("Removals"),
    REPORTS("Reports"),
    MEMBERS("Members"),
    BLUE_TICK("Blue Tick")
}

private fun AdminActivityLogRecord.matchesFilter(filter: AdminLogFilter): Boolean = when (filter) {
    AdminLogFilter.ALL -> true
    AdminLogFilter.CONTENT -> action.startsWith("DELETE_")
    AdminLogFilter.REPORTS -> action.endsWith("_REPORT")
    AdminLogFilter.MEMBERS -> action == "SUSPEND_USER" || action == "REINSTATE_USER"
    AdminLogFilter.BLUE_TICK -> action == "GRANT_VERIFICATION" || action == "REVOKE_VERIFICATION"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminActivityLogScreen(
    logEntries: List<AdminActivityLogRecord>,
    profilesByUid: Map<String, com.example.model.PublicProfile>,
    onBack: () -> Unit
) {
    var selectedFilter by remember { mutableStateOf(AdminLogFilter.ALL) }
    val filteredEntries = remember(logEntries, selectedFilter) {
        logEntries.filter { it.matchesFilter(selectedFilter) }
    }
    val timeFormat = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Moderator Activity Log") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("admin_log_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .testTag("admin_activity_log_screen")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AdminLogFilter.entries.forEach { filter ->
                    val selected = selectedFilter == filter
                    androidx.compose.material3.FilterChip(
                        selected = selected,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) },
                        modifier = Modifier.testTag("admin_log_filter_${filter.name.lowercase()}")
                    )
                }
            }

            if (filteredEntries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (logEntries.isEmpty()) {
                            "No moderator activity recorded yet"
                        } else {
                            "Nothing in this category yet"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredEntries, key = { it.id.ifBlank { it.hashCode().toString() } }) { entry ->
                        val actorName = profilesByUid[entry.actorUid]?.displayName
                            ?.takeIf { it.isNotBlank() }
                            ?: entry.actorEmail.substringBefore("@").ifBlank { "Moderator" }
                        val targetName = profilesByUid[entry.targetUid]?.displayName
                            ?.takeIf { it.isNotBlank() }
                            ?: entry.targetUid.takeIf { it.isNotBlank() }

                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_log_entry_${entry.id}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(end = 4.dp)
                                    )
                                    Text(
                                        text = actorName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = entry.createdAt?.let { timeFormat.format(it.toDate()) }
                                            ?: "Pending",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = buildString {
                                        append(entry.actionLabel())
                                        targetName?.let { append(" • $it") }
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (entry.reason.isNotBlank()) {
                                    Text(
                                        text = "Reason: ${entry.reason}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!entry.details.isNullOrBlank()) {
                                    Text(
                                        text = entry.details,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (entry.relatedReportId.isNullOrBlank().not()) {
                                    Text(
                                        text = "Linked report: ${entry.relatedReportId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CoralRose
                                    )
                                }
                                if (entry.action.startsWith("DELETE_")) {
                                    Text(
                                        text = entry.contentType.lowercase().ifBlank { "content" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldMint
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
