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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Alpha applied to options that are not supported on the current device. */
private const val DISABLED_ALPHA = 0.38f

/** Rejects any edit that would leave non-digit characters in a numeric field. */
val DigitsOnlyTransformation = InputTransformation {
    if (!asCharSequence().all(Char::isDigit)) revertAllChanges()
}

/**
 * A collapsible card that groups related picker options.
 *
 * The header shows the [title], a one-line [summary] of the current configuration and, when
 * [requiredExtension] is set, a chip describing the minimum SDK extension needed. Groups whose
 * extension is not available on the device render disabled and cannot be expanded, so testers can
 * see which options exist but are unavailable. [prominent] enlarges the header and bolds the
 * summary, for the top-level choice that drives the rest of the screen.
 */
@Composable
fun OptionGroup(
    title: String,
    summary: String,
    modifier: Modifier = Modifier,
    requiredExtension: Int? = null,
    initiallyExpanded: Boolean = false,
    enabled: Boolean = true,
    badge: String? = null,
    prominent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val extensionSupported = SdkExtensionsHelper.isAtLeast(requiredExtension)
    val isEnabled = enabled && extensionSupported
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    val chevronRotation by animateFloatAsState(if (expanded && isEnabled) 180f else 0f)

    OutlinedCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .clickable(enabled = isEnabled) { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .alpha(if (isEnabled) 1f else DISABLED_ALPHA),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style =
                        if (prominent) MaterialTheme.typography.titleLarge
                        else MaterialTheme.typography.titleMedium,
                )
                if (summary.isNotEmpty()) {
                    Text(
                        text = summary,
                        style =
                            if (prominent) MaterialTheme.typography.bodyLarge
                            else MaterialTheme.typography.bodySmall,
                        fontWeight = if (prominent) FontWeight.Bold else null,
                        color =
                            if (prominent) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (badge != null) InfoChip(text = badge)
            if (requiredExtension != null) {
                // Only reflect the device's extension level here; a group disabled for the
                // selected picker type is explained by [badge] instead.
                ExtensionChip(
                    requiredExtension = requiredExtension,
                    isSupported = extensionSupported,
                )
            }
            Icon(
                imageVector = Icons.Default.ExpandMore,
                contentDescription =
                    if (expanded) stringResource(R.string.content_desc_collapse)
                    else stringResource(R.string.content_desc_expand),
                modifier = Modifier.rotate(chevronRotation),
            )
        }
        AnimatedVisibility(visible = expanded && isEnabled) {
            Column(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

/** A small pill indicating the SDK extension level an option requires. */
@Composable
fun ExtensionChip(requiredExtension: Int, isSupported: Boolean, modifier: Modifier = Modifier) {
    InfoChip(
        text =
            if (isSupported) stringResource(R.string.chip_ext_level, requiredExtension)
            else stringResource(R.string.chip_requires_ext_level, requiredExtension),
        modifier = modifier,
        isWarning = !isSupported,
    )
}

/** A small informational pill, e.g. "Embedded only"; [isWarning] uses the error palette. */
@Composable
fun InfoChip(text: String, modifier: Modifier = Modifier, isWarning: Boolean = false) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color =
            if (isWarning) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.secondaryContainer,
        contentColor =
            if (isWarning) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** Title (and optional description / extension chip) shown above or beside an option control. */
@Composable
private fun OptionLabel(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    requiredExtension: Int? = null,
    badge: String? = null,
) {
    val isSupported = SdkExtensionsHelper.isAtLeast(requiredExtension)
    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (badge != null) InfoChip(text = badge)
            if (requiredExtension != null) {
                ExtensionChip(requiredExtension = requiredExtension, isSupported = isSupported)
            }
        }
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A boolean option rendered as a full-width row with a trailing [Switch]. The whole row toggles.
 * When [requiredExtension] is not available on the device, the row is disabled.
 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    requiredExtension: Int? = null,
    enabled: Boolean = true,
    badge: String? = null,
) {
    val isEnabled = enabled && SdkExtensionsHelper.isAtLeast(requiredExtension)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .toggleable(
                    value = checked,
                    enabled = isEnabled,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .alpha(if (isEnabled) 1f else DISABLED_ALPHA),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OptionLabel(
            title = title,
            description = description,
            requiredExtension = requiredExtension,
            badge = badge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = isEnabled)
    }
}

/**
 * A single-choice option rendered as a labelled [SingleChoiceSegmentedButtonRow]. Use for choices
 * with up to four short options. When [requiredExtension] is not available on the device, the row
 * is disabled.
 */
@Composable
fun <T> SegmentedRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    requiredExtension: Int? = null,
    enabled: Boolean = true,
    badge: String? = null,
) {
    val isEnabled = enabled && SdkExtensionsHelper.isAtLeast(requiredExtension)
    Column(
        modifier = modifier.fillMaxWidth().alpha(if (isEnabled) 1f else DISABLED_ALPHA),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OptionLabel(
            title = title,
            description = description,
            requiredExtension = requiredExtension,
            badge = badge,
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = value == selected,
                    onClick = { onSelected(value) },
                    enabled = isEnabled,
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    label = { Text(text = label, maxLines = 1) },
                )
            }
        }
    }
}
