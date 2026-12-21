package com.example.mediaarchiver.ui.home

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mediaarchiver.data.model.MediaClassifier
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.preferences.ArchiverPreferences
import com.example.mediaarchiver.data.preferences.BatchLimits
import com.example.mediaarchiver.data.queue.StagingRepository
import com.example.mediaarchiver.data.source.ArchiveImportAdapter
import com.example.mediaarchiver.data.source.DirectUrlAdapter
import com.example.mediaarchiver.data.source.ProfileLinkAdapter
import com.example.mediaarchiver.data.source.ProfileLinkKind
import com.example.mediaarchiver.data.source.ProfileLinkParsers
import com.example.mediaarchiver.data.source.PythonDownloaderClient
import com.example.mediaarchiver.data.source.PythonDownloaderTool
import com.example.mediaarchiver.data.source.SourceParseResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class InputMode {
    DIRECT_URL,
    PROFILE_LINK,
    PYTHON_TOOL
}

sealed interface UrlPreviewHint {
    data object Idle : UrlPreviewHint
    data class ValidMedia(val mediaType: MediaType, val extension: String) : UrlPreviewHint
    data object ValidHttpUnknownType : UrlPreviewHint
    data object ValidRemoteSource : UrlPreviewHint
    data class ProfileFediverse(val handle: String) : UrlPreviewHint
    data class ProfileFeed(val host: String) : UrlPreviewHint
    data class ProfilePublicWeb(val host: String) : UrlPreviewHint
    data class ProfileWalledPlatform(val platformName: String) : UrlPreviewHint
    data object Invalid : UrlPreviewHint
}

data class HomeUiState(
    val inputMode: InputMode = InputMode.DIRECT_URL,
    val urlInput: String = "",
    val urlHint: UrlPreviewHint = UrlPreviewHint.Idle,
    val isLoading: Boolean = false,
    val sharedLinkBanner: String? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null,
    val showFormatGuide: Boolean = false,
    val showProfileSourcesGuide: Boolean = false,
    val wifiOnly: Boolean = true,
    val batchLimits: BatchLimits = BatchLimits(),
    val stagedCount: Int = 0,
    val pythonTool: PythonDownloaderTool = PythonDownloaderTool.INSTALOADER
)

sealed interface HomeEvent {
    data object NavigateToSelection : HomeEvent
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val directUrlAdapter: DirectUrlAdapter,
    private val profileLinkAdapter: ProfileLinkAdapter,
    private val archiveImportAdapter: ArchiveImportAdapter,
    private val stagingRepository: StagingRepository,
    private val preferences: ArchiverPreferences,
    private val contentResolver: ContentResolver,
    private val pythonDownloaderClient: PythonDownloaderClient
) : ViewModel() {

    private val localState = MutableStateFlow(HomeUiState())

    val uiState: StateFlow<HomeUiState> = combine(
        localState,
        preferences.wifiOnlyFlow,
        preferences.batchLimitsFlow,
        stagingRepository.state
    ) { local, wifiOnly, batchLimits, staged ->
        local.copy(
            wifiOnly = wifiOnly,
            batchLimits = batchLimits,
            stagedCount = staged.items.size
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    private val _events = MutableSharedFlow<HomeEvent>()
    val events: SharedFlow<HomeEvent> = _events.asSharedFlow()

    fun onInputModeChanged(mode: InputMode) {
        localState.update { current ->
            current.copy(
                inputMode = mode,
                urlHint = evaluateUrlHint(current.urlInput, mode),
                errorMessage = null,
                feedbackMessage = null
            )
        }
    }

    fun onPythonToolChanged(tool: PythonDownloaderTool) {
        localState.update { it.copy(pythonTool = tool, errorMessage = null) }
    }

    fun onUrlChanged(value: String) {
        val currentMode = localState.value.inputMode
        val detectedMode = autoDetectModeIfClear(value, currentMode)
        val hint = evaluateUrlHint(value, detectedMode)
        localState.update {
            it.copy(
                inputMode = detectedMode,
                urlInput = value,
                urlHint = hint,
                errorMessage = null,
                feedbackMessage = null
            )
        }
    }

    fun onSharedTextReceived(sharedText: String) {
        val extracted = MediaClassifier.extractFirstHttpUrl(sharedText) ?: sharedText.trim()
        if (extracted.isBlank()) return
        val detectedMode = autoDetectModeIfClear(extracted, localState.value.inputMode)
        localState.update {
            it.copy(
                inputMode = detectedMode,
                urlInput = extracted,
                urlHint = evaluateUrlHint(extracted, detectedMode),
                sharedLinkBanner = extracted,
                errorMessage = null
            )
        }
    }

    fun dismissSharedBanner() {
        localState.update { it.copy(sharedLinkBanner = null) }
    }

    fun toggleWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setWifiOnly(enabled)
        }
    }

    fun setMaxPhotosPerBatch(limit: Int) {
        viewModelScope.launch {
            preferences.setMaxPhotos(limit)
        }
    }

    fun setMaxVideosPerBatch(limit: Int) {
        viewModelScope.launch {
            preferences.setMaxVideos(limit)
        }
    }

    fun setFormatGuideVisible(visible: Boolean) {
        localState.update { it.copy(showFormatGuide = visible) }
    }

    fun setProfileSourcesGuideVisible(visible: Boolean) {
        localState.update { it.copy(showProfileSourcesGuide = visible) }
    }

    fun clearFeedback() {
        localState.update { it.copy(feedbackMessage = null, errorMessage = null) }
    }

    fun inspectAndStageUrl() {
        val mode = localState.value.inputMode
        val input = localState.value.urlInput.trim()
        if (input.isEmpty()) {
            localState.update {
                it.copy(
                    errorMessage = if (mode == InputMode.PROFILE_LINK) {
                        "Paste a public profile or feed URL first."
                    } else if (mode == InputMode.PYTHON_TOOL) {
                        "Paste a supported profile, gallery, or video URL first."
                    } else {
                        "Paste a direct authorized media URL first."
                    }
                )
            }
            return
        }

        viewModelScope.launch {
            localState.update { it.copy(isLoading = true, errorMessage = null, feedbackMessage = null) }
            val result = when (mode) {
                InputMode.DIRECT_URL -> directUrlAdapter.parse(input)
                InputMode.PROFILE_LINK -> profileLinkAdapter.parse(input)
                InputMode.PYTHON_TOOL -> null
            }

            if (mode == InputMode.PYTHON_TOOL) {
                try {
                    val tool = localState.value.pythonTool
                    val items = pythonDownloaderClient.downloadItems(
                        sourceUrl = input,
                        tool = tool
                    )
                    val summary = "${items.size} media item(s) ready from ${tool.displayName}"
                    stagingRepository.stageItems(
                        items = items,
                        sourceSummary = summary,
                        replaceExisting = false
                    )
                    localState.update {
                        it.copy(
                            isLoading = false,
                            urlInput = "",
                            urlHint = UrlPreviewHint.Idle,
                            sharedLinkBanner = null,
                            feedbackMessage = summary
                        )
                    }
                    _events.emit(HomeEvent.NavigateToSelection)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    localState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "The on-device downloader failed."
                        )
                    }
                }
                return@launch
            }

            when (result) {
                null -> Unit
                is SourceParseResult.Success -> {
                    stagingRepository.stageItems(
                        items = result.items,
                        sourceSummary = result.sourceSummary,
                        skippedCount = result.skippedCount,
                        replaceExisting = false
                    )
                    localState.update {
                        it.copy(
                            isLoading = false,
                            urlInput = "",
                            urlHint = UrlPreviewHint.Idle,
                            sharedLinkBanner = null,
                            feedbackMessage = result.sourceSummary
                        )
                    }
                    _events.emit(HomeEvent.NavigateToSelection)
                }
                is SourceParseResult.Error -> {
                    localState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun importArchiveUri(uri: Uri) {
        // Persist read access so WorkManager can stream ZIP entries even after process death.
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        viewModelScope.launch {
            localState.update { it.copy(isLoading = true, errorMessage = null, feedbackMessage = null) }
            when (val result = archiveImportAdapter.parse(uri.toString())) {
                is SourceParseResult.Success -> {
                    stagingRepository.stageItems(
                        items = result.items,
                        sourceSummary = result.sourceSummary,
                        skippedCount = result.skippedCount,
                        replaceExisting = false
                    )
                    val extra = if (result.skippedCount > 0) {
                        " (${result.skippedCount} unsupported/duplicate skipped)"
                    } else {
                        ""
                    }
                    localState.update {
                        it.copy(
                            isLoading = false,
                            feedbackMessage = result.sourceSummary + extra
                        )
                    }
                    _events.emit(HomeEvent.NavigateToSelection)
                }
                is SourceParseResult.Error -> {
                    localState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    private fun autoDetectModeIfClear(raw: String, currentMode: InputMode): InputMode {
        if (currentMode == InputMode.PYTHON_TOOL) return currentMode
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return currentMode
        val extracted = MediaClassifier.extractFirstHttpUrl(trimmed) ?: trimmed
        val normalized = MediaClassifier.normalizeHttpUrl(extracted) ?: return currentMode
        if (MediaClassifier.classify(normalized) != null) {
            return InputMode.DIRECT_URL
        }
        val profile = ProfileLinkParsers.classifyProfileUrl(normalized) ?: return currentMode
        return when (profile.kind) {
            ProfileLinkKind.FEDIVERSE_MASTODON,
            ProfileLinkKind.FEED_OR_MANIFEST,
            ProfileLinkKind.WALLED_SOCIAL_PLATFORM -> InputMode.PROFILE_LINK
            ProfileLinkKind.PUBLIC_WEB_PROFILE -> currentMode
        }
    }

    private fun evaluateUrlHint(input: String, mode: InputMode): UrlPreviewHint {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return UrlPreviewHint.Idle
        val extracted = MediaClassifier.extractFirstHttpUrl(trimmed) ?: trimmed
        val normalized = MediaClassifier.normalizeHttpUrl(extracted) ?: return UrlPreviewHint.Invalid

        if (mode == InputMode.PYTHON_TOOL) {
            return UrlPreviewHint.ValidRemoteSource
        }

        if (mode == InputMode.DIRECT_URL) {
            val classified = MediaClassifier.classify(normalized)
            return if (classified != null) {
                UrlPreviewHint.ValidMedia(classified.mediaType, classified.extension.uppercase())
            } else {
                UrlPreviewHint.ValidHttpUnknownType
            }
        }

        val profile = ProfileLinkParsers.classifyProfileUrl(normalized) ?: return UrlPreviewHint.Invalid
        return when (profile.kind) {
            ProfileLinkKind.FEDIVERSE_MASTODON -> UrlPreviewHint.ProfileFediverse(profile.label)
            ProfileLinkKind.FEED_OR_MANIFEST -> UrlPreviewHint.ProfileFeed(profile.host)
            ProfileLinkKind.PUBLIC_WEB_PROFILE -> UrlPreviewHint.ProfilePublicWeb(profile.host)
            ProfileLinkKind.WALLED_SOCIAL_PLATFORM -> UrlPreviewHint.ProfileWalledPlatform(profile.label)
        }
    }
}
