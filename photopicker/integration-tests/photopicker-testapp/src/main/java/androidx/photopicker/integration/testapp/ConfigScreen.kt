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
import android.provider.MediaStore
import android.widget.Toast
import android.widget.photopicker.EmbeddedPhotoPickerFeatureInfo
import android.widget.photopicker.EmbeddedPhotoPickerUiCustomizationParams
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.photopicker.activity.PickMultipleVisualMedia
import androidx.photopicker.activity.PickVisualMedia

/** Custom accent colors offered by the config screen, in addition to the system default. */
private val ACCENT_COLORS: LongArray = longArrayOf(0xFF007AFF, 0xFF34C759, 0xFFFF3B30, 0xFFAF52DE)

/**
 * The configuration screen. Options are grouped by what they affect (selection, appearance, ...)
 * rather than by the SDK extension that introduced them; unsupported options stay visible but
 * disabled with a chip naming the extension they need.
 */
@Composable
fun ConfigScreen(state: TestAppState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val onActivityResult: (List<Uri>) -> Unit = { uris ->
        if (uris.isEmpty()) {
            Toast.makeText(context, R.string.toast_nothing_picked, Toast.LENGTH_SHORT).show()
        } else {
            state.selectedUris = uris
            state.currentScreen = Screen.ACTIVITY_RESULT
        }
    }
    val pickSingle =
        rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
            onActivityResult(listOfNotNull(uri))
        }
    val pickMultiple =
        rememberLauncherForActivityResult(PickMultipleVisualMedia(), onActivityResult)
    val invalidConfigFormat = stringResource(R.string.toast_invalid_config)

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PickerTypeGroup(state)
            SelectionGroup(state)
            SelectionFiltersGroup(state)
            AppearanceGroup(state)
            LaunchBehaviourGroup(state)
            ExpandedModeUiGroup(state)
            TranscodingGroup(state)
        }
        ConfigBottomBar(
            summary = configSummary(state),
            buttonText =
                when (state.pickerType) {
                    PickerType.EMBEDDED -> stringResource(R.string.btn_launch_embedded_picker)
                    PickerType.ACTIVITY -> stringResource(R.string.btn_launch_activity_picker)
                },
            onLaunchClicked = {
                try {
                    when (state.pickerType) {
                        PickerType.EMBEDDED -> {
                            state.validateEmbeddedConfig()
                            state.prepareSelectionForLaunch()
                            state.currentScreen = Screen.COMPOSE_PICKER
                        }
                        PickerType.ACTIVITY -> {
                            val request = state.buildPickVisualMediaRequest()
                            if (state.isSingleSelection) pickSingle.launch(request)
                            else pickMultiple.launch(request)
                        }
                    }
                } catch (e: IllegalArgumentException) {
                    // Surface builder validation failures (e.g. a zero size limit or a bad mime
                    // type) instead of crashing the tool.
                    Toast.makeText(
                            context,
                            invalidConfigFormat.format(e.message),
                            Toast.LENGTH_LONG,
                        )
                        .show()
                }
            },
        )
    }
}

/** Chooses between the embedded Compose picker and the activity-result contracts. */
@Composable
private fun PickerTypeGroup(state: TestAppState) {
    val context = LocalContext.current
    val systemPickerAvailable =
        remember(context) { PickVisualMedia.isPhotoPickerAvailable(context) }
    val pickerType = state.pickerType
    OptionGroup(
        title = stringResource(R.string.group_picker_type),
        summary = stringResource(pickerTypeLabelRes(pickerType)),
        initiallyExpanded = true,
        prominent = true,
    ) {
        SegmentedRow(
            title = stringResource(R.string.label_picker_type),
            description =
                when (pickerType) {
                    PickerType.EMBEDDED -> stringResource(R.string.desc_picker_type_embedded)
                    PickerType.ACTIVITY ->
                        if (systemPickerAvailable) {
                            stringResource(R.string.desc_picker_type_activity)
                        } else {
                            stringResource(R.string.desc_picker_type_activity_fallback)
                        }
                },
            options = PickerType.entries.map { it to stringResource(pickerTypeLabelRes(it)) },
            selected = state.pickerType,
            onSelected = { state.pickerType = it },
        )
    }
}

/** Max selection limit, ordered selection and media type filter. */
@Composable
private fun SelectionGroup(state: TestAppState) {
    val isEmbedded = state.pickerType == PickerType.EMBEDDED
    val embeddedOnly = stringResource(R.string.badge_embedded_only)
    val mediaTypeLabel = stringResource(mediaTypeLabelRes(state.mediaTypeFilter))
    OptionGroup(
        title = stringResource(R.string.group_selection),
        summary =
            listOfNotNull(
                    stringResource(R.string.summary_limit, state.maxSelectionLimit.text.toString()),
                    mediaTypeLabel,
                    if (state.orderedSelection) stringResource(R.string.summary_ordered) else null,
                )
                .joinToString(SUMMARY_SEPARATOR),
        initiallyExpanded = true,
    ) {
        OutlinedTextField(
            state = state.maxSelectionLimit,
            label = { Text(stringResource(R.string.label_max_selection_limit)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            inputTransformation = DigitsOnlyTransformation,
            lineLimits = TextFieldLineLimits.SingleLine,
            supportingText =
                if (isEmbedded) null
                else {
                    { Text(stringResource(R.string.desc_max_items_activity)) }
                },
            modifier = Modifier.fillMaxWidth(),
        )
        SwitchRow(
            title = stringResource(R.string.label_ordered_selection),
            description = stringResource(R.string.desc_ordered_selection),
            checked = state.orderedSelection,
            onCheckedChange = { state.orderedSelection = it },
        )
        SegmentedRow(
            title = stringResource(R.string.label_media_types),
            options = MediaTypeFilter.entries.map { it to stringResource(mediaTypeLabelRes(it)) },
            selected = state.mediaTypeFilter,
            onSelected = { state.mediaTypeFilter = it },
        )
        AnimatedVisibility(visible = state.mediaTypeFilter == MediaTypeFilter.CUSTOM) {
            OutlinedTextField(
                state = state.customMimeTypes,
                label = { Text(stringResource(R.string.label_custom_mime_types)) },
                placeholder = { Text(stringResource(R.string.placeholder_custom_mime_types)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                supportingText =
                    if (isEmbedded) null
                    else {
                        { Text(stringResource(R.string.desc_custom_mime_activity)) }
                    },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SwitchRow(
            title = stringResource(R.string.label_pre_select_previous, state.selectedUris.size),
            description = stringResource(R.string.desc_pre_select_previous),
            checked = state.preSelectPreviousItems && state.selectedUris.isNotEmpty(),
            onCheckedChange = { state.preSelectPreviousItems = it },
            enabled = isEmbedded && state.selectedUris.isNotEmpty(),
            badge = if (isEmbedded) null else embeddedOnly,
        )
        SwitchRow(
            title = stringResource(R.string.label_request_location_metadata),
            description = stringResource(R.string.desc_request_location_metadata),
            checked = state.requestLocationMetadata,
            onCheckedChange = { state.requestLocationMetadata = it },
            // Both libraries drop this option below Ext 23.
            requiredExtension = PickerExtensions.LOCATION_METADATA,
        )
    }
}

/** Media property filters sent through PhotoPickerSelectionParams. */
@Composable
private fun SelectionFiltersGroup(state: TestAppState) {
    OptionGroup(
        title = stringResource(R.string.group_selection_filters),
        summary =
            if (state.hasSelectionFilters) stringResource(R.string.summary_filters_active) else "",
        requiredExtension = PickerExtensions.SELECTION_PARAMS,
    ) {
        SwitchRow(
            title = stringResource(R.string.label_apply_selection_filters),
            description = stringResource(R.string.desc_apply_selection_filters),
            checked = state.selectionFiltersEnabled,
            onCheckedChange = { state.selectionFiltersEnabled = it },
        )
        AnimatedVisibility(visible = state.selectionFiltersEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField(
                        state = state.minVideoDurationSeconds,
                        label = stringResource(R.string.label_min_video_duration),
                        modifier = Modifier.weight(1f),
                    )
                    NumberField(
                        state = state.maxVideoDurationSeconds,
                        label = stringResource(R.string.label_max_video_duration),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField(
                        state = state.minMediaItemResolutionPixels,
                        label = stringResource(R.string.label_min_resolution),
                        modifier = Modifier.weight(1f),
                    )
                    NumberField(
                        state = state.maxMediaItemResolutionPixels,
                        label = stringResource(R.string.label_max_resolution),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField(
                        state = state.maxMediaItemSizeMb,
                        label = stringResource(R.string.label_max_item_size),
                        modifier = Modifier.weight(1f),
                    )
                    NumberField(
                        state = state.maxSelectionBatchSizeMb,
                        label = stringResource(R.string.label_max_batch_size),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** A single-line, digits-only text field; an empty field means "not set". */
@Composable
private fun NumberField(state: TextFieldState, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        state = state,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        inputTransformation = DigitsOnlyTransformation,
        lineLimits = TextFieldLineLimits.SingleLine,
        modifier = modifier,
    )
}

/** Accent color and theme night mode. */
@Composable
private fun AppearanceGroup(state: TestAppState) {
    val isEmbedded = state.pickerType == PickerType.EMBEDDED
    val embeddedOnly = stringResource(R.string.badge_embedded_only)
    val themeLabel = stringResource(themeLabelRes(state.themeNightMode))
    OptionGroup(
        title = stringResource(R.string.group_appearance),
        summary =
            listOf(
                    if (state.accentColor == null) stringResource(R.string.accent_system_default)
                    else stringResource(R.string.accent_custom),
                    themeLabel,
                )
                .joinToString(SUMMARY_SEPARATOR),
    ) {
        AccentColorRow(selected = state.accentColor, onSelected = { state.accentColor = it })
        SegmentedRow(
            title = stringResource(R.string.label_theme),
            options =
                listOf(
                    Configuration.UI_MODE_NIGHT_UNDEFINED to stringResource(R.string.theme_system),
                    Configuration.UI_MODE_NIGHT_NO to stringResource(R.string.theme_light),
                    Configuration.UI_MODE_NIGHT_YES to stringResource(R.string.theme_dark),
                ),
            selected = state.themeNightMode,
            onSelected = { state.themeNightMode = it },
            enabled = isEmbedded,
            badge = if (isEmbedded) null else embeddedOnly,
        )
        SegmentedRow(
            title = stringResource(R.string.label_grid_aspect_ratio),
            options =
                listOf(
                    EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_UNDEFINED to
                        stringResource(R.string.aspect_ratio_default),
                    EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_SQUARE_1_1 to
                        stringResource(R.string.aspect_ratio_1_1),
                    EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_PORTRAIT_9_16 to
                        stringResource(R.string.aspect_ratio_9_16),
                ),
            selected = state.gridAspectRatio,
            onSelected = { state.gridAspectRatio = it },
            // Both libraries drop UI customization params below Ext 22.
            requiredExtension = PickerExtensions.LEGACY_UI_CUSTOMIZATION,
        )
    }
}

@Composable
private fun AccentColorRow(selected: Long?, onSelected: (Long?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.label_accent_color),
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccentSwatch(color = Color.Gray, isSelected = selected == null) { onSelected(null) }
            ACCENT_COLORS.forEach { colorLong ->
                AccentSwatch(color = Color(colorLong), isSelected = selected == colorLong) {
                    onSelected(colorLong)
                }
            }
        }
    }
}

@Composable
private fun AccentSwatch(color: Color, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        modifier =
            Modifier.size(36.dp).clip(CircleShape).background(color).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = stringResource(R.string.content_desc_selected),
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** How the picker opens: expanded or collapsed, and what it highlights first. */
@Composable
private fun LaunchBehaviourGroup(state: TestAppState) {
    val isEmbedded = state.pickerType == PickerType.EMBEDDED
    val embeddedOnly = stringResource(R.string.badge_embedded_only)
    val summary = buildList {
        if (state.launchExpanded) add(stringResource(R.string.summary_launch_expanded))
        if (state.launchTab != EmbeddedPhotoPickerFeatureInfo.TAB_UNSET) {
            add(stringResource(launchTabLabelRes(state.launchTab)))
        }
        if (state.highlightMode != HighlightMode.NONE) {
            add(stringResource(highlightModeLabelRes(state.highlightMode)))
        }
    }
    OptionGroup(
        title = stringResource(R.string.group_launch_behaviour),
        summary = summary.joinToString(SUMMARY_SEPARATOR),
        initiallyExpanded = true,
    ) {
        SwitchRow(
            title = stringResource(R.string.label_launch_expanded),
            description = stringResource(R.string.desc_launch_expanded),
            checked = state.launchExpanded,
            onCheckedChange = { state.launchExpanded = it },
            requiredExtension = PickerExtensions.LAUNCH_EXPANDED,
            enabled = isEmbedded,
            badge = if (isEmbedded) null else embeddedOnly,
        )
        SegmentedRow(
            title = stringResource(R.string.label_launch_tab),
            options =
                listOf(
                    EmbeddedPhotoPickerFeatureInfo.TAB_UNSET to
                        stringResource(R.string.tab_default),
                    EmbeddedPhotoPickerFeatureInfo.TAB_IMAGES to
                        stringResource(R.string.tab_photos),
                    EmbeddedPhotoPickerFeatureInfo.TAB_ALBUMS to
                        stringResource(R.string.tab_albums),
                ),
            selected = state.launchTab,
            onSelected = { state.launchTab = it },
            // The activity library sends the launch tab as a plain intent extra on every level.
            requiredExtension = if (isEmbedded) PickerExtensions.UI_CUSTOMIZATION else null,
        )
        SwitchRow(
            title = stringResource(R.string.label_collapsed_mode_scrolling),
            description = stringResource(R.string.desc_collapsed_mode_scrolling),
            checked = state.collapsedModeScrollingEnabled,
            onCheckedChange = { state.collapsedModeScrollingEnabled = it },
            requiredExtension = PickerExtensions.UI_CUSTOMIZATION,
            enabled = isEmbedded,
            badge = if (isEmbedded) null else embeddedOnly,
        )
        SegmentedRow(
            title = stringResource(R.string.label_highlight),
            description = stringResource(R.string.desc_highlight),
            options = HighlightMode.entries.map { it to stringResource(highlightModeLabelRes(it)) },
            selected = state.highlightMode,
            onSelected = { state.highlightMode = it },
            // Both libraries drop highlight params below Ext 19.
            requiredExtension = PickerExtensions.HIGHLIGHTS,
        )
        AnimatedVisibility(visible = state.highlightMode == HighlightMode.SEARCH_QUERY) {
            OutlinedTextField(
                state = state.highlightSearchQuery,
                label = { Text(stringResource(R.string.label_highlight_search_query)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        AnimatedVisibility(visible = state.highlightMode == HighlightMode.ALBUM) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HighlightAlbumDropdown(
                    selected = state.highlightAlbum,
                    onSelected = { state.highlightAlbum = it },
                )
                AnimatedVisibility(visible = state.highlightAlbum == HighlightAlbum.CUSTOM) {
                    OutlinedTextField(
                        state = state.customHighlightAlbumId,
                        label = { Text(stringResource(R.string.label_custom_highlight_album_id)) },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        AnimatedVisibility(visible = state.highlightMode != HighlightMode.NONE) {
            SegmentedRow(
                title = stringResource(R.string.label_highlight_type),
                description = stringResource(R.string.desc_highlight_type),
                options =
                    listOf(
                        MediaStore.PICK_IMAGES_HIGHLIGHT_TYPE_COLLAPSED to
                            stringResource(R.string.highlight_type_section),
                        MediaStore.PICK_IMAGES_HIGHLIGHT_TYPE_EXPANDED to
                            stringResource(R.string.highlight_type_grid),
                    ),
                selected = state.highlightType,
                onSelected = { state.highlightType = it },
                requiredExtension = PickerExtensions.HIGHLIGHT_TYPE,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HighlightAlbumDropdown(
    selected: HighlightAlbum,
    onSelected: (HighlightAlbum) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = stringResource(highlightAlbumLabelRes(selected))
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            // Read-only anchor; recreated whenever the selection changes.
            state = remember(selectedLabel) { TextFieldState(selectedLabel) },
            readOnly = true,
            label = { Text(stringResource(R.string.label_highlight_album)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier =
                Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            HighlightAlbum.entries.forEach { album ->
                DropdownMenuItem(
                    text = { Text(stringResource(highlightAlbumLabelRes(album))) },
                    onClick = {
                        onSelected(album)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** Which picker chrome is shown while expanded (EmbeddedPhotoPickerUiCustomizationParams). */
@Composable
private fun ExpandedModeUiGroup(state: TestAppState) {
    val isEmbedded = state.pickerType == PickerType.EMBEDDED
    OptionGroup(
        title = stringResource(R.string.group_expanded_mode_ui),
        summary =
            if (state.selectionBarVisibleInExpandedMode) ""
            else stringResource(R.string.summary_selection_bar_hidden),
        requiredExtension = PickerExtensions.UI_CUSTOMIZATION,
        enabled = isEmbedded,
        badge = if (isEmbedded) null else stringResource(R.string.badge_embedded_only),
    ) {
        SwitchRow(
            title = stringResource(R.string.label_show_selection_bar),
            description = stringResource(R.string.desc_show_selection_bar),
            checked = state.selectionBarVisibleInExpandedMode,
            onCheckedChange = { state.selectionBarVisibleInExpandedMode = it },
        )
    }
}

/** HDR capabilities declared via PickVisualMedia.MediaCapabilities (activity picker only). */
@Composable
private fun TranscodingGroup(state: TestAppState) {
    val isActivity = state.pickerType == PickerType.ACTIVITY
    val transcodingEnabled = state.transcodingEnabled
    val supportedHdrTypes = state.supportedHdrTypes
    val hdrLabels = HdrType.entries.associateWith { stringResource(hdrTypeLabelRes(it)) }
    OptionGroup(
        title = stringResource(R.string.group_transcoding),
        summary =
            when {
                !transcodingEnabled -> ""
                // No HDR types declared: every HDR video is transcoded to SDR.
                supportedHdrTypes.isEmpty() -> stringResource(R.string.summary_sdr_only)
                else ->
                    HdrType.entries
                        .filter { it in supportedHdrTypes }
                        .joinToString(SUMMARY_SEPARATOR) { hdrLabels.getValue(it) }
            },
        enabled = isActivity,
        badge = if (isActivity) null else stringResource(R.string.badge_activity_only),
    ) {
        SwitchRow(
            title = stringResource(R.string.label_request_transcoding),
            description = stringResource(R.string.desc_request_transcoding),
            checked = transcodingEnabled,
            onCheckedChange = { state.transcodingEnabled = it },
        )
        AnimatedVisibility(visible = transcodingEnabled) {
            // Wrap onto extra lines on narrow screens / large font scales.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HdrType.entries.forEach { type ->
                    val isSelected = type in supportedHdrTypes
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            state.supportedHdrTypes =
                                if (isSelected) supportedHdrTypes - type
                                else supportedHdrTypes + type
                        },
                        label = { Text(hdrLabels.getValue(type)) },
                    )
                }
            }
        }
    }
}

/** Fixed bottom bar with a one-line summary of the configuration and the launch button. */
@Composable
private fun ConfigBottomBar(
    summary: String,
    buttonText: String,
    onLaunchClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
        Button(onClick = onLaunchClicked, modifier = Modifier.fillMaxWidth()) {
            Text(buttonText)
        }
    }
}

/** A compact description of every non-default option, shown above the launch button. */
@Composable
private fun configSummary(state: TestAppState): String {
    val pickerType = state.pickerType
    val isEmbedded = pickerType == PickerType.EMBEDDED
    val parts = mutableListOf<String>()
    parts += stringResource(pickerTypeLabelRes(pickerType))
    parts += stringResource(R.string.summary_limit, state.maxSelectionLimit.text.toString())
    parts += stringResource(mediaTypeLabelRes(state.mediaTypeFilter))
    if (state.orderedSelection) parts += stringResource(R.string.summary_ordered)
    if (isEmbedded && state.preSelectPreviousItems && state.selectedUris.isNotEmpty()) {
        parts += stringResource(R.string.summary_pre_selected, state.selectedUris.size)
    }
    if (state.requestLocationMetadata) parts += stringResource(R.string.summary_location)
    if (state.hasSelectionFilters) parts += stringResource(R.string.summary_filters_active)
    if (state.accentColor != null) parts += stringResource(R.string.summary_accent)
    if (isEmbedded && state.themeNightMode != Configuration.UI_MODE_NIGHT_UNDEFINED) {
        parts += stringResource(themeLabelRes(state.themeNightMode))
    }
    if (isEmbedded && state.launchExpanded) {
        parts += stringResource(R.string.summary_launch_expanded)
    }
    if (state.launchTab != EmbeddedPhotoPickerFeatureInfo.TAB_UNSET) {
        parts += stringResource(launchTabLabelRes(state.launchTab))
    }
    if (isEmbedded && state.collapsedModeScrollingEnabled) {
        parts += stringResource(R.string.summary_collapsed_scrolling)
    }
    if (state.highlightMode != HighlightMode.NONE) {
        parts += stringResource(highlightModeLabelRes(state.highlightMode))
        if (state.highlightType == MediaStore.PICK_IMAGES_HIGHLIGHT_TYPE_EXPANDED) {
            parts += stringResource(R.string.highlight_type_grid)
        }
    }
    if (state.gridAspectRatio != EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_UNDEFINED) {
        parts += stringResource(aspectRatioLabelRes(state.gridAspectRatio))
    }
    if (isEmbedded && !state.selectionBarVisibleInExpandedMode) {
        parts += stringResource(R.string.summary_selection_bar_hidden)
    }
    if (!isEmbedded && state.transcodingEnabled) {
        parts += stringResource(R.string.summary_transcoding)
    }
    return parts.joinToString(SUMMARY_SEPARATOR)
}

private const val SUMMARY_SEPARATOR = " · "

private fun pickerTypeLabelRes(type: PickerType): Int =
    when (type) {
        PickerType.EMBEDDED -> R.string.picker_type_embedded
        PickerType.ACTIVITY -> R.string.picker_type_activity
    }

private fun hdrTypeLabelRes(type: HdrType): Int =
    when (type) {
        HdrType.HLG10 -> R.string.hdr_hlg10
        HdrType.HDR10 -> R.string.hdr_hdr10
        HdrType.HDR10_PLUS -> R.string.hdr_hdr10_plus
        HdrType.DOLBY_VISION -> R.string.hdr_dolby_vision
    }

private fun launchTabLabelRes(tab: Int): Int =
    when (tab) {
        EmbeddedPhotoPickerFeatureInfo.TAB_IMAGES -> R.string.tab_photos
        EmbeddedPhotoPickerFeatureInfo.TAB_ALBUMS -> R.string.tab_albums
        else -> R.string.tab_default
    }

private fun aspectRatioLabelRes(aspectRatio: Int): Int =
    when (aspectRatio) {
        EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_SQUARE_1_1 ->
            R.string.aspect_ratio_1_1
        EmbeddedPhotoPickerUiCustomizationParams.ASPECT_RATIO_PORTRAIT_9_16 ->
            R.string.aspect_ratio_9_16
        else -> R.string.aspect_ratio_default
    }

private fun highlightModeLabelRes(mode: HighlightMode): Int =
    when (mode) {
        HighlightMode.NONE -> R.string.highlight_none
        HighlightMode.SEARCH_QUERY -> R.string.highlight_search_query
        HighlightMode.ALBUM -> R.string.highlight_album
    }

private fun highlightAlbumLabelRes(album: HighlightAlbum): Int =
    when (album) {
        HighlightAlbum.CAMERA -> R.string.album_camera
        HighlightAlbum.FAVORITES -> R.string.album_favorites
        HighlightAlbum.VIDEOS -> R.string.album_videos
        HighlightAlbum.SCREENSHOTS -> R.string.album_screenshots
        HighlightAlbum.DOWNLOADS -> R.string.album_downloads
        HighlightAlbum.CUSTOM -> R.string.album_custom
    }

private fun mediaTypeLabelRes(filter: MediaTypeFilter): Int =
    when (filter) {
        MediaTypeFilter.ALL -> R.string.media_type_all
        MediaTypeFilter.IMAGES -> R.string.media_type_images
        MediaTypeFilter.VIDEOS -> R.string.media_type_videos
        MediaTypeFilter.CUSTOM -> R.string.media_type_custom
    }

private fun themeLabelRes(nightMode: Int): Int =
    when (nightMode) {
        Configuration.UI_MODE_NIGHT_NO -> R.string.theme_light
        Configuration.UI_MODE_NIGHT_YES -> R.string.theme_dark
        else -> R.string.theme_system
    }
