package com.example.mediaarchiver.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.mediaarchiver.data.preferences.BatchLimits

private val photoPresets = listOf(5, 10, 25, 50, 0)
private val videoPresets = listOf(3, 5, 10, 25, 0)

@Composable
fun BatchLimitsCard(
    limits: BatchLimits,
    onMaxPhotosChange: (Int) -> Unit,
    onMaxVideosChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = stringResource(R.string.limits_card_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.limits_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LimitControlRow(
                label = stringResource(R.string.filter_photos),
                icon = Icons.Rounded.Image,
                value = limits.maxPhotos,
                presets = photoPresets,
                step = 5,
                tagPrefix = "photo_limit",
                onValueChange = onMaxPhotosChange
            )

            LimitControlRow(
                label = stringResource(R.string.filter_videos),
                icon = Icons.Rounded.Videocam,
                value = limits.maxVideos,
                presets = videoPresets,
                step = 1,
                tagPrefix = "video_limit",
                onValueChange = onMaxVideosChange
            )
        }
    }
}

@Composable
fun BatchLimitsDialog(
    limits: BatchLimits,
    onMaxPhotosChange: (Int) -> Unit,
    onMaxVideosChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.limits_card_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.limits_card_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LimitControlRow(
                    label = stringResource(R.string.filter_photos),
                    icon = Icons.Rounded.Image,
                    value = limits.maxPhotos,
                    presets = photoPresets,
                    step = 5,
                    tagPrefix = "dialog_photo_limit",
                    onValueChange = onMaxPhotosChange
                )
                LimitControlRow(
                    label = stringResource(R.string.filter_videos),
                    icon = Icons.Rounded.Videocam,
                    value = limits.maxVideos,
                    presets = videoPresets,
                    step = 1,
                    tagPrefix = "dialog_video_limit",
                    onValueChange = onMaxVideosChange
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.limits_done_button))
            }
        }
    )
}

@Composable
private fun LimitControlRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: Int,
    presets: List<Int>,
    step: Int,
    tagPrefix: String,
    onValueChange: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        val next = if (value <= 0) 50 else (value - step).coerceAtLeast(1)
                        onValueChange(next)
                    },
                    modifier = Modifier.testTag("${tagPrefix}_dec")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease $label limit",
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = if (value <= 0) stringResource(R.string.limits_unlimited) else value.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                IconButton(
                    onClick = {
                        val next = if (value <= 0) step else (value + step).coerceAtMost(BatchLimits.MAX_ALLOWED_LIMIT)
                        onValueChange(next)
                    },
                    modifier = Modifier.testTag("${tagPrefix}_inc")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase $label limit",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(presets) { preset ->
                val chipLabel = if (preset == 0) stringResource(R.string.limits_unlimited) else preset.toString()
                FilterChip(
                    selected = value == preset,
                    onClick = { onValueChange(preset) },
                    label = { Text(chipLabel) },
                    modifier = Modifier.testTag("${tagPrefix}_preset_$preset")
                )
            }
        }
    }
}
