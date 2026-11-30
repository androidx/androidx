/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.photopicker.integration.testapp

import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import android.widget.photopicker.EmbeddedPhotoPickerFeatureInfo
import android.widget.photopicker.EmbeddedPhotoPickerUiCustomizationParams
import android.widget.photopicker.PhotoPickerSelectionParams
import android.widget.photopicker.PhotoPickerUiCustomizationParams
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresExtension
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import java.time.Duration

enum class Screen {
    CONFIG,
    COMPOSE_PICKER,
}

/** Media type filter presets offered by the config screen. */
enum class MediaTypeFilter {
    ALL,
    IMAGES,
    VIDEOS,
    CUSTOM,
}

/** What, if anything, the picker should highlight when it opens (SDK extension 19+). */
enum class HighlightMode {
    NONE,
    SEARCH_QUERY,
    ALBUM,
}

/** Well-known highlight album IDs plus a free-form custom entry. */
enum class HighlightAlbum(val albumId: String) {
    CAMERA("android.provider.media.PICK_IMAGES_HIGHLIGHT_ALBUM_CAMERA"),
    FAVORITES("android.provider.media.PICK_IMAGES_HIGHLIGHT_ALBUM_FAVORITES"),
    VIDEOS("android.provider.media.PICK_IMAGES_HIGHLIGHT_ALBUM_VIDEOS"),
    SCREENSHOTS("android.provider.media.PICK_IMAGES_HIGHLIGHT_ALBUM_SCREENSHOTS"),
    DOWNLOADS("android.provider.media.PICK_IMAGES_HIGHLIGHT_ALBUM_DOWNLOADS"),
    CUSTOM(""),
}

/** SDK extension levels (on UPSIDE_DOWN_CAKE) that gate optional picker features. */
object PickerExtensions {
    const val HIGHLIGHTS = 19
    const val LAUNCH_EXPANDED = 21
    const val HIGHLIGHT_TYPE = 21
    const val SELECTION_PARAMS = 22
    const val LEGACY_UI_CUSTOMIZATION = 22
    const val UI_CUSTOMIZATION = 23
    const val LOCATION_METADATA = 23
}

/**
 * Holds every option the config screen exposes and builds the matching
 * [EmbeddedPhotoPickerFeatureInfo]. Survives configuration changes via [Saver].
 */
class TestAppState {
    var currentScreen by mutableStateOf(Screen.CONFIG)

    // Selection
    val maxSelectionLimit = TextFieldState(DEFAULT_MAX_SELECTION_LIMIT.toString())
    var orderedSelection by mutableStateOf(false)
    var mediaTypeFilter by mutableStateOf(MediaTypeFilter.ALL)
    val customMimeTypes = TextFieldState()
    var requestLocationMetadata by mutableStateOf(false) // Ext 23+

    // Selection filters (PhotoPickerSelectionParams, Ext 22+). Empty text means "not set".
    var selectionFiltersEnabled by mutableStateOf(false)
    val minVideoDurationSeconds = TextFieldState()
    val maxVideoDurationSeconds = TextFieldState()
    val minMediaItemResolutionPixels = TextFieldState()
    val maxMediaItemResolutionPixels = TextFieldState()
    val maxMediaItemSizeMb = TextFieldState()
    val maxSelectionBatchSizeMb = TextFieldState()

    // Appearance
    var accentColor by mutableStateOf<Long?>(null) // null means default system accent
    var themeNightMode by mutableIntStateOf(Configuration.UI_MODE_NIGHT_UNDEFINED)
    var gridAspectRatio by // Ext 22+ (legacy params) / Ext 23+ (embedded params)
        mutableIntStateOf(EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_UNDEFINED)

    // Launch behaviour
    var launchExpanded by mutableStateOf(false) // Ext 21+
    var launchTab by mutableIntStateOf(EmbeddedPhotoPickerFeatureInfo.TAB_UNSET) // Ext 23+
    var collapsedModeScrollingEnabled by mutableStateOf(false) // Ext 23+
    var highlightMode by mutableStateOf(HighlightMode.NONE) // Ext 19+
    val highlightSearchQuery = TextFieldState()
    var highlightAlbum by mutableStateOf(HighlightAlbum.CAMERA)
    val customHighlightAlbumId = TextFieldState()
    var highlightType by
        mutableIntStateOf(MediaStore.PICK_IMAGES_HIGHLIGHT_TYPE_COLLAPSED) // Ext 21+

    // Expanded-mode UI (Ext 23+)
    var selectionBarVisibleInExpandedMode by mutableStateOf(true)

    /** The album ID to highlight, honouring the custom entry. */
    val highlightAlbumId: String
        get() =
            if (highlightAlbum == HighlightAlbum.CUSTOM)
                customHighlightAlbumId.text.trim().toString()
            else highlightAlbum.albumId

    // Media the user picked in the current / previous session.
    var selectedUris by mutableStateOf<List<Uri>>(emptyList())

    /** When true, the next session starts with [selectedUris] already selected. */
    var preSelectPreviousItems by mutableStateOf(false)

    /** Restores every option to its default value. Picked media is kept. */
    fun resetToDefaults() {
        maxSelectionLimit.setTextAndPlaceCursorAtEnd(DEFAULT_MAX_SELECTION_LIMIT.toString())
        orderedSelection = false
        mediaTypeFilter = MediaTypeFilter.ALL
        customMimeTypes.clearText()
        accentColor = null
        themeNightMode = Configuration.UI_MODE_NIGHT_UNDEFINED
        preSelectPreviousItems = false
        launchExpanded = false
        launchTab = EmbeddedPhotoPickerFeatureInfo.TAB_UNSET
        collapsedModeScrollingEnabled = false
        highlightMode = HighlightMode.NONE
        highlightSearchQuery.clearText()
        highlightAlbum = HighlightAlbum.CAMERA
        customHighlightAlbumId.clearText()
        gridAspectRatio = EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_UNDEFINED
        selectionBarVisibleInExpandedMode = true
        requestLocationMetadata = false
        selectionFiltersEnabled = false
        minVideoDurationSeconds.clearText()
        maxVideoDurationSeconds.clearText()
        minMediaItemResolutionPixels.clearText()
        maxMediaItemResolutionPixels.clearText()
        maxMediaItemSizeMb.clearText()
        maxSelectionBatchSizeMb.clearText()
        highlightType = MediaStore.PICK_IMAGES_HIGHLIGHT_TYPE_COLLAPSED
    }

    /** True when at least one selection filter has a usable value. */
    val hasSelectionFilters: Boolean
        get() =
            selectionFiltersEnabled &&
                listOf(
                        minVideoDurationSeconds,
                        maxVideoDurationSeconds,
                        minMediaItemResolutionPixels,
                        maxMediaItemResolutionPixels,
                        maxMediaItemSizeMb,
                        maxSelectionBatchSizeMb,
                    )
                    .any { it.text.toString().toLongOrNull() != null }

    /** Builds [PhotoPickerSelectionParams] from the filter fields, or null when none is set. */
    @RequiresExtension(
        extension = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        version = PickerExtensions.SELECTION_PARAMS,
    )
    private fun buildSelectionParams(): PhotoPickerSelectionParams? {
        if (!hasSelectionFilters) return null
        val builder = PhotoPickerSelectionParams.Builder()
        minVideoDurationSeconds.text.toString().toLongOrNull()?.let {
            builder.setMinVideoDuration(Duration.ofSeconds(it))
        }
        maxVideoDurationSeconds.text.toString().toLongOrNull()?.let {
            builder.setMaxVideoDuration(Duration.ofSeconds(it))
        }
        minMediaItemResolutionPixels.text.toString().toLongOrNull()?.let {
            builder.setMinMediaItemResolutionInPixels(it)
        }
        maxMediaItemResolutionPixels.text.toString().toLongOrNull()?.let {
            builder.setMaxMediaItemResolutionInPixels(it)
        }
        maxMediaItemSizeMb.text.toString().toLongOrNull()?.let {
            builder.setMaxMediaItemSizeInBytes(it * BYTES_PER_MB)
        }
        maxSelectionBatchSizeMb.text.toString().toLongOrNull()?.let {
            builder.setMaxSelectionBatchSizeInBytes(it * BYTES_PER_MB)
        }
        return builder.build()
    }

    /** Prepares [selectedUris] for a new session according to [preSelectPreviousItems]. */
    fun prepareSelectionForLaunch() {
        if (!preSelectPreviousItems) {
            selectedUris = emptyList()
        }
    }

    /** The MIME types to request, derived from [mediaTypeFilter]. */
    val mimeTypes: List<String>
        get() =
            when (mediaTypeFilter) {
                MediaTypeFilter.ALL -> listOf("image/*", "video/*")
                MediaTypeFilter.IMAGES -> listOf("image/*")
                MediaTypeFilter.VIDEOS -> listOf("video/*")
                MediaTypeFilter.CUSTOM ->
                    customMimeTypes.text.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            }

    @RequiresExtension(extension = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, version = 15)
    fun buildFeatureInfo(): EmbeddedPhotoPickerFeatureInfo {
        val builder =
            EmbeddedPhotoPickerFeatureInfo.Builder()
                .setMaxSelectionLimit(
                    maxSelectionLimit.text.toString().toIntOrNull() ?: DEFAULT_MAX_SELECTION_LIMIT
                )
                .setOrderedSelection(orderedSelection)
                .setThemeNightMode(themeNightMode)
                .setMimeTypes(mimeTypes)
        accentColor?.let { builder.setAccentColor(it) }

        if (SdkExtensionsHelper.isAtLeast(PickerExtensions.HIGHLIGHTS)) {
            when (highlightMode) {
                HighlightMode.SEARCH_QUERY ->
                    highlightSearchQuery.text
                        .takeIf { it.isNotBlank() }
                        ?.let {
                            builder.setHighlightSearchMediaTextQuery(it.toString())
                        }
                HighlightMode.ALBUM ->
                    highlightAlbumId
                        .takeIf { it.isNotEmpty() }
                        ?.let {
                            builder.setHighlightAlbumId(it)
                        }
                HighlightMode.NONE -> Unit
            }
        }
        if (SdkExtensionsHelper.isAtLeast(PickerExtensions.LAUNCH_EXPANDED)) {
            builder.setPickerLaunchedInExpandedState(launchExpanded)
        }
        if (
            SdkExtensionsHelper.isAtLeast(PickerExtensions.HIGHLIGHT_TYPE) &&
                highlightMode != HighlightMode.NONE
        ) {
            builder.setHighlightType(highlightType)
        }
        // Below Ext 23 the deprecated PhotoPickerUiCustomizationParams is the only way to set the
        // aspect ratio. The platform ignores it when embedded params are also set, so it is only
        // used when the embedded variant is unavailable.
        if (SdkExtensionsHelper.isAtLeast(PickerExtensions.SELECTION_PARAMS)) {
            builder.setSelectionParams(buildSelectionParams())
            if (!SdkExtensionsHelper.isAtLeast(PickerExtensions.UI_CUSTOMIZATION)) {
                @Suppress("DEPRECATION")
                builder.setUiCustomizationParams(
                    PhotoPickerUiCustomizationParams.Builder()
                        .setAspectRatio(gridAspectRatio)
                        .build()
                )
            }
        }
        if (SdkExtensionsHelper.isAtLeast(PickerExtensions.UI_CUSTOMIZATION)) {
            builder.setLaunchTab(launchTab)
            builder.setCollapsedModeScrollingEnabled(collapsedModeScrollingEnabled)
            builder.setRequestLocationMetadata(requestLocationMetadata)
            builder.setEmbeddedUiCustomizationParams(
                EmbeddedPhotoPickerUiCustomizationParams.Builder()
                    .setAspectRatio(gridAspectRatio)
                    .setSelectionBarVisibleInExpandedMode(selectionBarVisibleInExpandedMode)
                    .build()
            )
        }
        return builder.build()
    }

    companion object {
        const val DEFAULT_MAX_SELECTION_LIMIT = 5
        private const val BYTES_PER_MB = 1024L * 1024L

        val Saver: Saver<TestAppState, Any> =
            listSaver(
                save = { state ->
                    listOf(
                        state.currentScreen.name,
                        state.maxSelectionLimit.text.toString(),
                        state.orderedSelection,
                        state.mediaTypeFilter.name,
                        state.customMimeTypes.text.toString(),
                        state.accentColor,
                        state.themeNightMode,
                        state.selectedUris.map { it.toString() },
                        state.preSelectPreviousItems,
                        state.launchExpanded,
                        state.highlightMode.name,
                        state.highlightSearchQuery.text.toString(),
                        state.highlightAlbum.name,
                        state.customHighlightAlbumId.text.toString(),
                        state.launchTab,
                        state.collapsedModeScrollingEnabled,
                        state.gridAspectRatio,
                        state.selectionBarVisibleInExpandedMode,
                        state.requestLocationMetadata,
                        state.selectionFiltersEnabled,
                        state.minVideoDurationSeconds.text.toString(),
                        state.maxVideoDurationSeconds.text.toString(),
                        state.minMediaItemResolutionPixels.text.toString(),
                        state.maxMediaItemResolutionPixels.text.toString(),
                        state.maxMediaItemSizeMb.text.toString(),
                        state.maxSelectionBatchSizeMb.text.toString(),
                        state.highlightType,
                    )
                },
                restore = { list ->
                    TestAppState().apply {
                        currentScreen = Screen.valueOf(list[0] as String)
                        maxSelectionLimit.setTextAndPlaceCursorAtEnd(list[1] as String)
                        orderedSelection = list[2] as Boolean
                        mediaTypeFilter = MediaTypeFilter.valueOf(list[3] as String)
                        customMimeTypes.setTextAndPlaceCursorAtEnd(list[4] as String)
                        accentColor = list[5] as Long?
                        themeNightMode = list[6] as Int
                        @Suppress("UNCHECKED_CAST")
                        selectedUris = (list[7] as List<String>).map { Uri.parse(it) }
                        preSelectPreviousItems = list[8] as Boolean
                        launchExpanded = list[9] as Boolean
                        highlightMode = HighlightMode.valueOf(list[10] as String)
                        highlightSearchQuery.setTextAndPlaceCursorAtEnd(list[11] as String)
                        highlightAlbum = HighlightAlbum.valueOf(list[12] as String)
                        customHighlightAlbumId.setTextAndPlaceCursorAtEnd(list[13] as String)
                        launchTab = list[14] as Int
                        collapsedModeScrollingEnabled = list[15] as Boolean
                        gridAspectRatio = list[16] as Int
                        selectionBarVisibleInExpandedMode = list[17] as Boolean
                        requestLocationMetadata = list[18] as Boolean
                        selectionFiltersEnabled = list[19] as Boolean
                        minVideoDurationSeconds.setTextAndPlaceCursorAtEnd(list[20] as String)
                        maxVideoDurationSeconds.setTextAndPlaceCursorAtEnd(list[21] as String)
                        minMediaItemResolutionPixels.setTextAndPlaceCursorAtEnd(list[22] as String)
                        maxMediaItemResolutionPixels.setTextAndPlaceCursorAtEnd(list[23] as String)
                        maxMediaItemSizeMb.setTextAndPlaceCursorAtEnd(list[24] as String)
                        maxSelectionBatchSizeMb.setTextAndPlaceCursorAtEnd(list[25] as String)
                        highlightType = list[26] as Int
                    }
                },
            )
    }
}

/** Helpers for gating options on the SDK extension level of the device. */
object SdkExtensionsHelper {
    private val extensionVersion: Int by lazy {
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    }

    /** Returns true when the device's U extension level is at least [requiredExtension]. */
    @ChecksSdkIntAtLeast(parameter = 0, extension = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun isAtLeast(requiredExtension: Int): Boolean = extensionVersion >= requiredExtension

    /** Returns true when [requiredExtension] is null or the device is at least at that level. */
    fun isAtLeast(requiredExtension: Int?): Boolean =
        requiredExtension == null || isAtLeast(requiredExtension)
}
