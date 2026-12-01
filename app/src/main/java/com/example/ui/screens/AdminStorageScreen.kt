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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.util.StorageAsset
import com.example.util.StorageAssetKind
import com.example.util.StorageInventory
import com.example.util.formatStorageBytes

/**
 * Moderator-only view of the media Kindred still keeps in Firebase Storage, derived from the posts
 * and reels that reference it. Regular members never see this screen: it is only reachable from the
 * admin dashboard route, which is gated on the admin claim.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminStorageScreen(
    inventory: StorageInventory,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Storage") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("admin_storage_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .testTag("admin_storage_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "summary") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Firebase Storage",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        StorageStatRow(
                            label = "Tracked size",
                            value = formatStorageBytes(inventory.trackedBytes),
                            testTag = "admin_storage_total"
                        )
                        StorageStatRow(
                            label = "Files referenced",
                            value = inventory.assets.size.toString(),
                            testTag = "admin_storage_files"
                        )
                        StorageStatRow(
                            label = "Duplicate references",
                            value = inventory.duplicateReferences.toString(),
                            testTag = "admin_storage_duplicates"
                        )
                        StorageStatRow(
                            label = "Embedded in Firestore",
                            value = inventory.embeddedMediaCount.toString(),
                            testTag = "admin_storage_embedded"
                        )
                        if (inventory.unknownSizeCount > 0) {
                            StorageStatRow(
                                label = "Files with unknown size",
                                value = inventory.unknownSizeCount.toString(),
                                testTag = "admin_storage_unknown_size"
                            )
                        }
                    }
                }
            }

            item(key = "note") {
                Text(
                    text = "Files are counted from the posts and reels that reference them. " +
                        "Firebase Storage cannot be listed from the app, so objects that no " +
                        "member content points at are not shown here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("admin_storage_note")
                )
            }

            if (inventory.assets.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No stored media is referenced by current posts or reels.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                item(key = "list_header") {
                    Text(
                        text = "Largest files",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                itemsIndexed(
                    items = inventory.assets,
                    key = { index, asset -> "${asset.path}_$index" }
                ) { index, asset ->
                    StorageAssetRow(asset = asset, index = index)
                }
            }
        }
    }
}

@Composable
private fun StorageStatRow(label: String, value: String, testTag: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun StorageAssetRow(asset: StorageAsset, index: Int) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_storage_asset_$index"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = asset.ownerName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (asset.sizeBytes > 0L) formatStorageBytes(asset.sizeBytes) else "size unknown",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = "${asset.source} · ${if (asset.kind == StorageAssetKind.THUMBNAIL) "thumbnail" else "media"}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = asset.path,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (asset.duplicateReference) {
            Text(
                text = "Duplicate reference",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error
            )
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}
