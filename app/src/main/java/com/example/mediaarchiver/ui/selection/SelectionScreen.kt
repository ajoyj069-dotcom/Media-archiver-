package com.example.mediaarchiver.ui.selection

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.mediaarchiver.data.model.MediaFilter
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind
import com.example.mediaarchiver.ui.components.BatchLimitsDialog
import com.example.mediaarchiver.ui.components.EmptyArchiveState
import com.example.mediaarchiver.ui.components.MediaTypeBadge
import com.example.mediaarchiver.ui.components.formatByteSize

@Composable
fun SelectionScreen(
    viewModel: SelectionViewModel,
    onNavigateToHome: () -> Unit,
    onNavigateToQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                SelectionEvent.NavigateToQueue -> onNavigateToQueue()
            }
        }
    }

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeMessage()
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header & filters
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.select_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (state.allItems.isEmpty()) {
                                stringResource(R.string.app_tagline)
                            } else {
                                "${stringResource(R.string.select_subtitle, state.selectedCount, state.allItems.size)} · ${state.batchLimits.formatCompact()}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.allItems.isNotEmpty()) {
                        IconButton(
                            onClick = viewModel::discardStagedBatch,
                            modifier = Modifier.testTag("discard_batch_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = stringResource(R.string.action_clear_staged),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (state.allItems.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item {
                            FilterChip(
                                selected = state.activeFilter == MediaFilter.ALL,
                                onClick = { viewModel.setFilter(MediaFilter.ALL) },
                                label = { Text("${stringResource(R.string.filter_all)} (${state.allItems.size})") },
                                modifier = Modifier.testTag("filter_all_chip")
                            )
                        }
                        item {
                            FilterChip(
                                selected = state.activeFilter == MediaFilter.PHOTOS,
                                onClick = { viewModel.setFilter(MediaFilter.PHOTOS) },
                                label = { Text("${stringResource(R.string.filter_photos)} (${state.photoCount})") },
                                modifier = Modifier.testTag("filter_photos_chip")
                            )
                        }
                        item {
                            FilterChip(
                                selected = state.activeFilter == MediaFilter.VIDEOS,
                                onClick = { viewModel.setFilter(MediaFilter.VIDEOS) },
                                label = { Text("${stringResource(R.string.filter_videos)} (${state.videoCount})") },
                                modifier = Modifier.testTag("filter_videos_chip")
                            )
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { viewModel.setLimitsDialogVisible(true) },
                                label = {
                                    Text(
                                        text = stringResource(
                                            R.string.limits_chip_label,
                                            state.batchLimits.formatCompact()
                                        )
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier.testTag("selection_limits_chip")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.sourceSummary.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Row {
                            TextButton(
                                onClick = viewModel::selectUpToBatchLimits,
                                modifier = Modifier.testTag("select_up_to_limit_button")
                            ) {
                                Text(text = stringResource(R.string.limits_apply_button))
                            }
                            TextButton(
                                onClick = viewModel::clearSelection,
                                enabled = state.selectedCount > 0,
                                modifier = Modifier.testTag("clear_selection_button")
                            ) {
                                Text(text = stringResource(R.string.action_clear))
                            }
                        }
                    }
                }
            }

            if (state.allItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyArchiveState(
                        title = stringResource(R.string.select_empty_title),
                        body = stringResource(R.string.select_empty_body),
                        actionLabel = stringResource(R.string.select_go_import),
                        onAction = onNavigateToHome
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 156.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = state.visibleItems,
                        key = { it.id }
                    ) { item ->
                        SelectionMediaCard(
                            item = item,
                            selected = item.id in state.selectedIds,
                            onToggle = { viewModel.toggleItem(item.id) }
                        )
                    }
                }

                // Sticky bottom action bar
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilterChip(
                            selected = state.wifiOnly,
                            onClick = { viewModel.toggleWifiOnly(!state.wifiOnly) },
                            label = { Text(stringResource(R.string.queue_wifi_badge)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier.testTag("selection_wifi_chip")
                        )

                        Button(
                            onClick = viewModel::downloadSelected,
                            enabled = state.singleClickPreviewCount > 0 && !state.isEnqueueing,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("download_selected_button")
                        ) {
                            if (state.isEnqueueing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        R.string.action_download_selected,
                                        state.singleClickPreviewCount
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 84.dp, start = 16.dp, end = 16.dp)
        )
    }

    if (state.showLimitsDialog) {
        BatchLimitsDialog(
            limits = state.batchLimits,
            onMaxPhotosChange = viewModel::setMaxPhotosPerBatch,
            onMaxVideosChange = viewModel::setMaxVideosPerBatch,
            onDismiss = { viewModel.setLimitsDialogVisible(false) }
        )
    }
}

@Composable
private fun SelectionMediaCard(
    item: MediaItem,
    selected: Boolean,
    onToggle: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        },
        animationSpec = spring(),
        label = "selectionBorder"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("media_item_card_${item.id}")
            .clickable(onClick = onToggle),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLowest
            }
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.1f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (item.thumbnailUrl != null && item.sourceKind == SourceKind.DIRECT_URL) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = stringResource(R.string.cd_media_preview, item.title),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    val icon = when {
                        item.sourceKind == SourceKind.ZIP_ENTRY -> Icons.Rounded.FolderZip
                        item.mediaType == MediaType.VIDEO -> Icons.Rounded.Videocam
                        else -> Icons.Rounded.Image
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = stringResource(R.string.cd_media_preview, item.title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        modifier = Modifier.size(38.dp)
                    )
                }

                // Media type badge top-left
                MediaTypeBadge(
                    mediaType = item.mediaType,
                    darkOverlay = true,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )

                // Selection checkmark top-right
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.cd_selected_check),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when (item.sourceKind) {
                            SourceKind.ZIP_ENTRY -> "ZIP"
                            SourceKind.LOCAL_FILE -> "DEVICE"
                            SourceKind.DIRECT_URL -> "URL"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = item.sizeBytes?.let(::formatByteSize) ?: item.mimeType.substringAfter('/'),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
