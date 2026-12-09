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
import androidx.photopicker.activity.PickVisualMedia
import androidx.photopicker.activity.PickVisualMediaRequest
import androidx.photopicker.activity.params.HighlightAlbumParams
import androidx.photopicker.activity.params.HighlightSearchResultsParams
import androidx.photopicker.activity.params.HighlightType
import androidx.photopicker.activity.params.SelectionParams
import androidx.photopicker.activity.params.UiCustomizationParams
import java.time.Duration

enum class Screen {
    CONFIG,
    COMPOSE_PICKER,
    ACTIVITY_RESULT,
}

/** Which photopicker integration the test app launches. */
enum class PickerType {
    /** The Compose [androidx.photopicker.embedded.compose.EmbeddedPhotoPicker], hosted in-app. */
    EMBEDDED,
    /** The activity-result based [PickVisualMedia] / PickMultipleVisualMedia contracts. */
    ACTIVITY,
}

/** HDR formats the app can declare support for when requesting transcoding (activity picker). */
enum class HdrType(val value: Int) {
    HLG10(PickVisualMedia.MediaCapabilities.TYPE_HLG10),
    HDR10(PickVisualMedia.MediaCapabilities.TYPE_HDR10),
    HDR10_PLUS(PickVisualMedia.MediaCapabilities.TYPE_HDR10_PLUS),
    DOLBY_VISION(PickVisualMedia.MediaCapabilities.TYPE_DOLBY_VISION),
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
    const val EMBEDDED_PICKER = 15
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
    var pickerType by mutableStateOf(PickerType.EMBEDDED)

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

    // Transcoding (activity picker only): HDR formats the app can play back.
    var transcodingEnabled by mutableStateOf(false)
    var supportedHdrTypes by mutableStateOf<Set<HdrType>>(emptySet())

    /** Effective selection limit; values below 1 fall back to the default. */
    val maxItems: Int
        get() =
            maxSelectionLimit.text.toString().toIntOrNull()?.takeIf { it >= 1 }
                ?: DEFAULT_MAX_SELECTION_LIMIT

    /** The activity picker uses the single-item contract when only one item may be picked. */
    val isSingleSelection: Boolean
        get() = maxItems == 1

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
        transcodingEnabled = false
        supportedHdrTypes = emptySet()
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

    /** Parsed selection filter values; null entries are not set. */
    private class SelectionFilters(
        val minVideoDuration: Duration?,
        val maxVideoDuration: Duration?,
        val minResolutionPixels: Long?,
        val maxResolutionPixels: Long?,
        val maxItemSizeBytes: Long?,
        val maxBatchSizeBytes: Long?,
    )

    /**
     * Parses the selection filter fields.
     *
     * @return the parsed values, or null when no filter is set.
     * @throws IllegalArgumentException when a value would be rejected by the platform or activity
     *   selection-params builders (non-positive limits, min above max, or an MB value that
     *   overflows when converted to bytes). The message is suitable for showing to the tester.
     */
    private fun selectionFilters(): SelectionFilters? {
        if (!hasSelectionFilters) return null
        fun TextFieldState.asLong(): Long? = text.toString().toLongOrNull()
        fun TextFieldState.positive(label: String): Long? =
            asLong()?.also { require(it > 0) { "$label must be positive." } }
        fun TextFieldState.megabytes(label: String): Long? =
            positive(label)?.let {
                try {
                    Math.multiplyExact(it, BYTES_PER_MB)
                } catch (e: ArithmeticException) {
                    throw IllegalArgumentException("$label is too large.", e)
                }
            }

        val minDuration = minVideoDurationSeconds.positive("Min video duration")
        val maxDuration = maxVideoDurationSeconds.positive("Max video duration")
        require(minDuration == null || maxDuration == null || minDuration <= maxDuration) {
            "Min video duration must not exceed max video duration."
        }
        val minResolution =
            minMediaItemResolutionPixels.asLong()?.also {
                require(it >= 0) { "Min resolution must not be negative." }
            }
        val maxResolution = maxMediaItemResolutionPixels.positive("Max resolution")
        require(minResolution == null || maxResolution == null || minResolution <= maxResolution) {
            "Min resolution must not exceed max resolution."
        }
        return SelectionFilters(
            minVideoDuration = minDuration?.let(Duration::ofSeconds),
            maxVideoDuration = maxDuration?.let(Duration::ofSeconds),
            minResolutionPixels = minResolution,
            maxResolutionPixels = maxResolution,
            maxItemSizeBytes = maxMediaItemSizeMb.megabytes("Max item size"),
            maxBatchSizeBytes = maxSelectionBatchSizeMb.megabytes("Max batch size"),
        )
    }

    /**
     * Checks every option the embedded picker would reject, without launching anything.
     *
     * Runs the same builders as [buildFeatureInfo] so the rules stay in sync with the platform:
     * selection filters, mime types, selection limit, accent colour and so on. The activity path
     * needs no equivalent because [buildPickVisualMediaRequest] runs at the launch site.
     *
     * @throws IllegalArgumentException describing the first invalid option.
     */
    fun validateEmbeddedConfig() {
        if (SdkExtensionsHelper.isAtLeast(PickerExtensions.EMBEDDED_PICKER)) {
            buildFeatureInfo()
        }
    }

    /** Builds [PhotoPickerSelectionParams] from the filter fields, or null when none is set. */
    @RequiresExtension(
        extension = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        version = PickerExtensions.SELECTION_PARAMS,
    )
    private fun buildSelectionParams(): PhotoPickerSelectionParams? {
        val f = selectionFilters() ?: return null
        val builder = PhotoPickerSelectionParams.Builder()
        f.minVideoDuration?.let(builder::setMinVideoDuration)
        f.maxVideoDuration?.let(builder::setMaxVideoDuration)
        f.minResolutionPixels?.let(builder::setMinMediaItemResolutionInPixels)
        f.maxResolutionPixels?.let(builder::setMaxMediaItemResolutionInPixels)
        f.maxItemSizeBytes?.let(builder::setMaxMediaItemSizeInBytes)
        f.maxBatchSizeBytes?.let(builder::setMaxSelectionBatchSizeInBytes)
        return builder.build()
    }

    /** The activity-library flavour of [buildSelectionParams]. */
    private fun buildActivitySelectionParams(): SelectionParams? {
        val f = selectionFilters() ?: return null
        val builder = SelectionParams.Builder()
        f.minVideoDuration?.let(builder::setMinVideoDuration)
        f.maxVideoDuration?.let(builder::setMaxVideoDuration)
        f.minResolutionPixels?.let(builder::setMinMediaItemResolutionInPixels)
        f.maxResolutionPixels?.let(builder::setMaxMediaItemResolutionInPixels)
        f.maxItemSizeBytes?.let(builder::setMaxMediaItemSizeInBytes)
        f.maxBatchSizeBytes?.let(builder::setMaxSelectionBatchSizeInBytes)
        return builder.build()
    }

    /**
     * Builds the [PickVisualMediaRequest] for the activity picker from the same options as
     * [buildFeatureInfo]. Options that only exist for the embedded picker (theme override, launch
     * expanded, collapsed-mode scrolling, selection bar) are ignored here.
     *
     * @throws IllegalArgumentException when the selection filters are invalid; see [validate].
     */
    fun buildPickVisualMediaRequest(): PickVisualMediaRequest {
        val builder =
            PickVisualMediaRequest.Builder()
                .setMediaType(visualMediaType)
                .setOrderedSelection(orderedSelection)
                .setLocationMetadataAccessRequested(requestLocationMetadata)
        if (!isSingleSelection) builder.setMaxItems(maxItems)
        accentColor?.let { builder.setAccentColor(it) }
        when (launchTab) {
            EmbeddedPhotoPickerFeatureInfo.TAB_IMAGES ->
                builder.setDefaultTab(PickVisualMedia.DefaultTab.PhotosTab)
            EmbeddedPhotoPickerFeatureInfo.TAB_ALBUMS ->
                builder.setDefaultTab(PickVisualMedia.DefaultTab.AlbumsTab)
        }
        val activityHighlightType =
            if (highlightType == MediaStore.PICK_IMAGES_HIGHLIGHT_TYPE_EXPANDED) {
                HighlightType.EXPANDED
            } else {
                HighlightType.COLLAPSED
            }
        when (highlightMode) {
            HighlightMode.SEARCH_QUERY ->
                highlightSearchQuery.text
                    .takeIf { it.isNotBlank() }
                    ?.let {
                        builder.setHighlightSearchResultsParams(
                            HighlightSearchResultsParams.Builder()
                                .setHighlightSearchTextQuery(it.toString())
                                .setHighlightType(activityHighlightType)
                                .build()
                        )
                    }
            HighlightMode.ALBUM ->
                activityHighlightAlbum
                    .takeIf { it.isNotEmpty() }
                    ?.let {
                        builder.setHighlightAlbumParams(
                            HighlightAlbumParams.Builder()
                                .setHighlightAlbum(it)
                                .setHighlightType(activityHighlightType)
                                .build()
                        )
                    }
            HighlightMode.NONE -> Unit
        }
        activityAspectRatio?.let {
            builder.setUiCustomizationParams(
                UiCustomizationParams.Builder().setAspectRatio(it).build()
            )
        }
        if (SdkExtensionsHelper.isAtLeast(PickerExtensions.SELECTION_PARAMS)) {
            builder.setSelectionParams(buildActivitySelectionParams())
        }
        // An empty HDR set is meaningful: it declares no HDR support, so HDR videos are transcoded.
        if (transcodingEnabled) {
            val capabilities = PickVisualMedia.MediaCapabilities.Builder()
            supportedHdrTypes.forEach { capabilities.addSupportedHdrType(it.value) }
            builder.setMediaCapabilitiesForTranscoding(capabilities.build())
        }
        return builder.build()
    }

    /** [mediaTypeFilter] as the activity contract's type; custom lists use their first entry. */
    private val visualMediaType: PickVisualMedia.VisualMediaType
        get() =
            when (mediaTypeFilter) {
                MediaTypeFilter.ALL -> PickVisualMedia.ImageAndVideo
                MediaTypeFilter.IMAGES -> PickVisualMedia.ImageOnly
                MediaTypeFilter.VIDEOS -> PickVisualMedia.VideoOnly
                MediaTypeFilter.CUSTOM ->
                    mimeTypes.firstOrNull()?.let(PickVisualMedia::SingleMimeType)
                        ?: PickVisualMedia.ImageAndVideo
            }

    /** [highlightAlbum] expressed with the activity library's album constants. */
    private val activityHighlightAlbum: String
        get() =
            when (highlightAlbum) {
                HighlightAlbum.CAMERA -> HighlightAlbumParams.ALBUM_CAMERA
                HighlightAlbum.FAVORITES -> HighlightAlbumParams.ALBUM_FAVORITES
                HighlightAlbum.VIDEOS -> HighlightAlbumParams.ALBUM_VIDEOS
                HighlightAlbum.SCREENSHOTS -> HighlightAlbumParams.ALBUM_SCREENSHOTS
                HighlightAlbum.DOWNLOADS -> HighlightAlbumParams.ALBUM_DOWNLOADS
                HighlightAlbum.CUSTOM -> customHighlightAlbumId.text.trim().toString()
            }

    /** [gridAspectRatio] mapped to [UiCustomizationParams] constants; null when unset. */
    private val activityAspectRatio: Int?
        get() =
            when (gridAspectRatio) {
                EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_SQUARE_1_1 ->
                    UiCustomizationParams.ASPECT_RATIO_SQUARE_1_1
                EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_PORTRAIT_9_16 ->
                    UiCustomizationParams.ASPECT_RATIO_PORTRAIT_9_16
                else -> null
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
                .setMaxSelectionLimit(maxItems)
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
                        state.pickerType.name,
                        state.transcodingEnabled,
                        state.supportedHdrTypes.map { it.name },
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
                        pickerType = PickerType.valueOf(list[27] as String)
                        transcodingEnabled = list[28] as Boolean
                        @Suppress("UNCHECKED_CAST")
                        supportedHdrTypes =
                            (list[29] as List<String>).map { HdrType.valueOf(it) }.toSet()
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
