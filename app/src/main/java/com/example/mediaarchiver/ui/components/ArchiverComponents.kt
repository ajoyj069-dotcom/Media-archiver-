package com.example.mediaarchiver.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.mediaarchiver.data.model.DownloadStatus
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.ui.theme.StatusCancelled
import com.example.mediaarchiver.ui.theme.StatusCompleted
import com.example.mediaarchiver.ui.theme.StatusDownloading
import com.example.mediaarchiver.ui.theme.StatusFailed
import com.example.mediaarchiver.ui.theme.StatusQueued
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "Unknown size"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

fun formatTimestamp(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "—"
    return SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(epochMs))
}

fun DownloadStatus.accentColor(): Color = when (this) {
    DownloadStatus.QUEUED -> StatusQueued
    DownloadStatus.DOWNLOADING -> StatusDownloading
    DownloadStatus.COMPLETED -> StatusCompleted
    DownloadStatus.FAILED -> StatusFailed
    DownloadStatus.CANCELLED -> StatusCancelled
}

@Composable
fun StatusPill(
    status: DownloadStatus,
    modifier: Modifier = Modifier
) {
    val accent = status.accentColor()
    val label = when (status) {
        DownloadStatus.QUEUED -> stringResource(R.string.queue_status_queued)
        DownloadStatus.DOWNLOADING -> stringResource(R.string.queue_status_downloading)
        DownloadStatus.COMPLETED -> stringResource(R.string.queue_status_completed)
        DownloadStatus.FAILED -> stringResource(R.string.queue_status_failed)
        DownloadStatus.CANCELLED -> stringResource(R.string.queue_status_cancelled)
    }

    Surface(
        modifier = modifier,
        color = accent.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
fun MediaTypeBadge(
    mediaType: MediaType,
    modifier: Modifier = Modifier,
    darkOverlay: Boolean = false
) {
    val container = if (darkOverlay) {
        Color.Black.copy(alpha = 0.62f)
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val content = if (darkOverlay) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    val icon = if (mediaType == MediaType.IMAGE) Icons.Rounded.Image else Icons.Rounded.Videocam
    val label = if (mediaType == MediaType.IMAGE) "IMG" else "VID"

    Surface(
        modifier = modifier,
        color = container,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = content
            )
        }
    }
}

@Composable
fun EmptyArchiveState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_archive_1797793781758),
            contentDescription = stringResource(R.string.cd_empty_illustration),
            modifier = Modifier
                .widthIn(max = 260.dp)
                .fillMaxWidth()
                .height(176.dp)
                .clip(RoundedCornerShape(20.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(20.dp))
            Button(onClick = onAction) {
                Text(text = actionLabel)
            }
        }
    }
}
