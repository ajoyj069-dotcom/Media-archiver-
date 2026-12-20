package com.example.mediaarchiver.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R

@Composable
internal fun FormatGuideDialog(onDismiss: () -> Unit) {
    val sampleJson = remember {
        """
        {
          "source": "My Export",
          "items": [
            {
              "url": "https://example.org/photo.jpg",
              "title": "Sample photo",
              "type": "image"
            },
            {
              "url": "https://example.org/clip.mp4",
              "title": "Sample clip",
              "type": "video"
            }
          ]
        }
        """.trimIndent()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.home_format_guide_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "ZIP archives: Place photos (.jpg, .png, .webp, .gif, .heic) or videos (.mp4, .mov, .webm, .mkv) inside a standard .zip. Unsafe traversal paths are rejected automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "JSON manifests (standalone or inside a ZIP):",
                    style = MaterialTheme.typography.titleSmall
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = sampleJson,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.home_format_guide_dismiss))
            }
        }
    )
}

@Composable
internal fun ProfileSourcesDialog(
    onDismiss: () -> Unit,
    onImportArchive: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.home_profile_sources_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "• Mastodon / Fediverse profiles (e.g., https://mastodon.social/@creator) — uses the official public unauthenticated media statuses API.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "• RSS 2.0, Atom & JSON Feed 1.1 URLs — imports photo and video enclosures directly into the Selection Grid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "• Public creator / portfolio pages — auto-discovers alternate RSS/JSON feeds and standard OpenGraph (og:image / og:video) tags.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = "Closed platforms (Instagram, TikTok, X, Facebook, Threads, LinkedIn) require login and prohibit scraping. Download your official data export from those apps and open it with \"Pick ZIP or JSON\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onImportArchive()
                }
            ) {
                Text(text = stringResource(R.string.home_pick_export_instead))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.home_format_guide_dismiss))
            }
        }
    )
}
