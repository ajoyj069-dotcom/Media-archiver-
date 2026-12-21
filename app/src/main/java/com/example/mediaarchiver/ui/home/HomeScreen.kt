package com.example.mediaarchiver.ui.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.source.PythonDownloaderTool
import com.example.mediaarchiver.ui.components.BatchLimitsCard
import com.example.mediaarchiver.ui.theme.HeroOverlayDark
import com.example.mediaarchiver.ui.theme.StatusCompleted
import com.example.mediaarchiver.ui.theme.StatusFailed
import com.example.mediaarchiver.ui.theme.StatusQueued

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToSelection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    val archivePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importArchiveUri(uri)
        }
    }

    val launchArchivePicker = {
        archivePickerLauncher.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/json",
                "text/plain",
                "application/octet-stream"
            )
        )
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                HomeEvent.NavigateToSelection -> onNavigateToSelection()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Banner
            HomeHeroCard()

            // Incoming ACTION_SEND share banner
            AnimatedVisibility(visible = state.sharedLinkBanner != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    shape = MaterialTheme.shapes.large
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_shared_banner_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = state.sharedLinkBanner.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                maxLines = 1
                            )
                        }
                        IconButton(
                            onClick = viewModel::dismissSharedBanner,
                            modifier = Modifier.testTag("dismiss_shared_banner_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_clear),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Quick jump to staged items if any exist
            AnimatedVisibility(visible = state.stagedCount > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.large
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.home_ready_items_summary, state.stagedCount),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        FilledTonalButton(
                            onClick = onNavigateToSelection,
                            modifier = Modifier.testTag("open_selection_button")
                        ) {
                            Text(text = stringResource(R.string.home_open_selection))
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Direct Media URL & Profile Sharing Link card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                shape = MaterialTheme.shapes.large
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SegmentedButton(
                            selected = state.inputMode == InputMode.DIRECT_URL,
                            onClick = { viewModel.onInputModeChanged(InputMode.DIRECT_URL) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                            icon = {
                                SegmentedButtonDefaults.Icon(active = state.inputMode == InputMode.DIRECT_URL) {
                                    Icon(
                                        imageVector = Icons.Rounded.Link,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            },
                            modifier = Modifier.testTag("mode_direct_url_button")
                        ) {
                            Text(text = stringResource(R.string.home_mode_direct))
                        }
                        SegmentedButton(
                            selected = state.inputMode == InputMode.PROFILE_LINK,
                            onClick = { viewModel.onInputModeChanged(InputMode.PROFILE_LINK) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                            icon = {
                                SegmentedButtonDefaults.Icon(active = state.inputMode == InputMode.PROFILE_LINK) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            },
                            modifier = Modifier.testTag("mode_profile_link_button")
                        ) {
                            Text(text = stringResource(R.string.home_mode_profile))
                        }
                        SegmentedButton(
                            selected = state.inputMode == InputMode.PYTHON_TOOL,
                            onClick = { viewModel.onInputModeChanged(InputMode.PYTHON_TOOL) },
                            shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                            modifier = Modifier.testTag("mode_python_tools_button")
                        ) {
                            Text(text = stringResource(R.string.home_mode_python_tools))
                        }
                    }

                    if (state.inputMode == InputMode.PYTHON_TOOL) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(R.string.home_python_tools_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = stringResource(R.string.home_python_tools_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Text(
                                    text = stringResource(R.string.home_python_tools_setup),
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = stringResource(R.string.home_python_tools_tool_label),
                                style = MaterialTheme.typography.labelLarge
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                PythonDownloaderTool.entries.forEachIndexed { index, tool ->
                                    SegmentedButton(
                                        selected = state.pythonTool == tool,
                                        onClick = { viewModel.onPythonToolChanged(tool) },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = index,
                                            count = PythonDownloaderTool.entries.size
                                        ),
                                        modifier = Modifier.testTag("python_tool_${tool.toolId}_button")
                                    ) {
                                        Text(tool.displayName)
                                    }
                                }
                            }
                            Text(
                                text = stringResource(
                                    when (state.pythonTool) {
                                        PythonDownloaderTool.INSTALOADER ->
                                            R.string.home_python_tool_instaloader_description
                                        PythonDownloaderTool.GALLERY_DL ->
                                            R.string.home_python_tool_gallery_dl_description
                                        PythonDownloaderTool.YT_DLP ->
                                            R.string.home_python_tool_yt_dlp_description
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (state.inputMode == InputMode.PROFILE_LINK) {
                                Icons.Rounded.AccountCircle
                            } else {
                                Icons.Rounded.Link
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    if (state.inputMode == InputMode.PROFILE_LINK) {
                                        R.string.home_profile_url_title
                                    } else if (state.inputMode == InputMode.PYTHON_TOOL) {
                                        R.string.home_python_source_title
                                    } else {
                                        R.string.home_direct_url_title
                                    }
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(
                                    if (state.inputMode == InputMode.PROFILE_LINK) {
                                        R.string.home_profile_url_hint
                                    } else if (state.inputMode == InputMode.PYTHON_TOOL) {
                                        R.string.home_python_source_hint
                                    } else {
                                        R.string.home_direct_url_hint
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (state.inputMode == InputMode.PROFILE_LINK) {
                            IconButton(
                                onClick = { viewModel.setProfileSourcesGuideVisible(true) },
                                modifier = Modifier.testTag("profile_sources_info_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = stringResource(R.string.home_profile_sources_button),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = viewModel::onUrlChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("url_input_field"),
                        placeholder = {
                            Text(
                                text = stringResource(
                                    if (state.inputMode == InputMode.PROFILE_LINK) {
                                        R.string.home_profile_url_placeholder
                                    } else if (state.inputMode == InputMode.PYTHON_TOOL) {
                                        R.string.home_python_source_placeholder
                                    } else {
                                        R.string.home_url_placeholder
                                    }
                                ),
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        textStyle = MaterialTheme.typography.labelMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                viewModel.inspectAndStageUrl()
                            }
                        ),
                        trailingIcon = {
                            if (state.urlInput.isNotEmpty()) {
                                IconButton(
                                    onClick = { viewModel.onUrlChanged("") },
                                    modifier = Modifier.testTag("clear_url_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.home_clear_url),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    )

                    UrlHintRow(
                        hint = state.urlHint,
                        onImportArchive = launchArchivePicker
                    )

                    if (state.errorMessage != null) {
                        Text(
                            text = state.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusFailed
                        )
                    } else if (state.feedbackMessage != null) {
                        Text(
                            text = state.feedbackMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusCompleted
                        )
                    }
                    if (state.isLoading && state.inputMode == InputMode.PYTHON_TOOL) {
                        Text(
                            text = stringResource(R.string.home_python_tools_working),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text.orEmpty()
                                if (pasted.isNotBlank()) viewModel.onUrlChanged(pasted)
                            },
                            modifier = Modifier.testTag("paste_url_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.home_paste_button))
                        }

                        Button(
                            onClick = {
                                viewModel.inspectAndStageUrl()
                            },
                            enabled = !state.isLoading && state.urlInput.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_url_button")
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text(
                                    text = stringResource(
                                        if (state.inputMode == InputMode.PROFILE_LINK) {
                                            R.string.home_inspect_profile_button
                                        } else if (state.inputMode == InputMode.PYTHON_TOOL) {
                                            R.string.home_python_tools_submit
                                        } else {
                                            R.string.home_add_url_button
                                        }
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Local Archive Import card (SAF OpenDocument)
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                shape = MaterialTheme.shapes.large
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderZip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.home_archive_section_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.home_archive_section_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = launchArchivePicker,
                            enabled = !state.isLoading,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_archive_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderZip,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.home_import_archive_button))
                        }

                        OutlinedButton(
                            onClick = { viewModel.setFormatGuideVisible(true) },
                            modifier = Modifier.testTag("format_guide_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.home_format_guide_button))
                        }
                    }
                }
            }

            // Wi-Fi constraint setting card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                shape = MaterialTheme.shapes.large
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.home_wifi_only_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.home_wifi_only_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.wifiOnly,
                        onCheckedChange = viewModel::toggleWifiOnly,
                        modifier = Modifier.testTag("wifi_only_switch")
                    )
                }
            }

            // Single-click batch download limits
            BatchLimitsCard(
                limits = state.batchLimits,
                onMaxPhotosChange = viewModel::setMaxPhotosPerBatch,
                onMaxVideosChange = viewModel::setMaxVideosPerBatch
            )

            // Notification permission prompt (Android 13+)
            AnimatedVisibility(
                visible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.large
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_notification_hint_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = stringResource(R.string.home_notification_hint_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        TextButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            modifier = Modifier.testTag("allow_notifications_button")
                        ) {
                            Text(text = stringResource(R.string.home_allow_notifications))
                        }
                    }
                }
            }

            // Policy compliance note
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(16.dp)
                )
                Text(
                    text = stringResource(R.string.home_policy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (state.showFormatGuide) {
        FormatGuideDialog(onDismiss = { viewModel.setFormatGuideVisible(false) })
    }
    if (state.showProfileSourcesGuide) {
        ProfileSourcesDialog(
            onDismiss = { viewModel.setProfileSourcesGuideVisible(false) },
            onImportArchive = launchArchivePicker
        )
    }
}

@Composable
private fun HomeHeroCard() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(RoundedCornerShape(24.dp))
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_archive_hero_1797793780642),
            contentDescription = stringResource(R.string.cd_hero_banner),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            HeroOverlayDark.copy(alpha = 0.92f),
                            HeroOverlayDark.copy(alpha = 0.64f),
                            Color.Transparent
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                color = Color.White.copy(alpha = 0.16f),
                shape = RoundedCornerShape(999.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_hero_eyebrow),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.home_hero_title),
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.home_hero_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.88f),
                modifier = Modifier.widthIn(max = 260.dp)
            )
        }
    }
}

@Composable
private fun UrlHintRow(
    hint: UrlPreviewHint,
    onImportArchive: () -> Unit
) {
    when (hint) {
        UrlPreviewHint.Idle -> Unit
        is UrlPreviewHint.ValidMedia -> {
            val kindLabel = if (hint.mediaType == MediaType.IMAGE) "Image" else "Video"
            Text(
                text = "Detected $kindLabel (${hint.extension}) — ready to inspect",
                style = MaterialTheme.typography.labelMedium,
                color = StatusCompleted
            )
        }
        UrlPreviewHint.ValidHttpUnknownType -> {
            Text(
                text = "Valid link — HEAD probe will detect MIME type when added",
                style = MaterialTheme.typography.labelMedium,
                color = StatusQueued
            )
        }
        UrlPreviewHint.ValidRemoteSource -> {
            Text(
                text = stringResource(R.string.home_python_link_valid),
                style = MaterialTheme.typography.labelMedium,
                color = StatusCompleted
            )
        }
        is UrlPreviewHint.ProfileFediverse -> {
            Text(
                text = "Fediverse profile ${hint.handle} — uses public media statuses API",
                style = MaterialTheme.typography.labelMedium,
                color = StatusCompleted
            )
        }
        is UrlPreviewHint.ProfileFeed -> {
            Text(
                text = "Public feed/manifest on ${hint.host} — ready to import media list",
                style = MaterialTheme.typography.labelMedium,
                color = StatusCompleted
            )
        }
        is UrlPreviewHint.ProfilePublicWeb -> {
            Text(
                text = "Public profile page on ${hint.host} — will check alternate feeds & OpenGraph",
                style = MaterialTheme.typography.labelMedium,
                color = StatusQueued
            )
        }
        is UrlPreviewHint.ProfileWalledPlatform -> {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = MaterialTheme.shapes.small
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${hint.platformName} blocks unauthenticated access. Use your official archive export instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onImportArchive,
                        modifier = Modifier.testTag("walled_platform_import_button")
                    ) {
                        Text(text = "Import")
                    }
                }
            }
        }
        UrlPreviewHint.Invalid -> {
            Text(
                text = "Enter a valid http:// or https:// media or profile link",
                style = MaterialTheme.typography.labelMedium,
                color = StatusFailed
            )
        }
    }
}
