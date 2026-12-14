/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.compose.material3.catalog.library.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.catalog.library.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogTopAppBar(
    title: String,
    showBackNavigationIcon: Boolean = false,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    onBackClick: () -> Unit = {},
    favorite: Boolean = false,
    onFavoriteClick: () -> Unit = {},
    onThemeClick: () -> Unit = {},
    onGuidelinesClick: (() -> Unit)? = null,
    onDocsClick: (() -> Unit)? = null,
    onSourceClick: (() -> Unit)? = null,
    onIssueClick: (() -> Unit)? = null,
    onTermsClick: (() -> Unit)? = null,
    onPrivacyClick: (() -> Unit)? = null,
    onLicensesClick: (() -> Unit)? = null,
) {
    val hasMoreMenuItems =
        onGuidelinesClick != null ||
            onDocsClick != null ||
            onSourceClick != null ||
            onIssueClick != null ||
            onTermsClick != null ||
            onPrivacyClick != null ||
            onLicensesClick != null
    var moreMenuExpanded by remember(hasMoreMenuItems) { mutableStateOf(false) }
    TopAppBar(
        title = { Text(text = title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        actions = {
            Box {
                Row {
                    IconButton(onClick = onFavoriteClick) {
                        Icon(
                            imageVector =
                                if (favorite) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            tint =
                                if (favorite) MaterialTheme.colorScheme.primary
                                else LocalContentColor.current,
                            contentDescription = stringResource(id = R.string.favorite_button),
                        )
                    }
                    IconButton(onClick = onThemeClick) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_palette_24dp),
                            contentDescription = stringResource(id = R.string.change_theme_button),
                        )
                    }
                    if (hasMoreMenuItems) {
                        IconButton(onClick = { moreMenuExpanded = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(id = R.string.more_menu_button),
                            )
                        }
                    }
                }
                if (hasMoreMenuItems) {
                    MoreMenu(
                        expanded = moreMenuExpanded,
                        onDismissRequest = { moreMenuExpanded = false },
                        onGuidelinesClick = onGuidelinesClick,
                        onDocsClick = onDocsClick,
                        onSourceClick = onSourceClick,
                        onIssueClick = onIssueClick,
                        onTermsClick = onTermsClick,
                        onPrivacyClick = onPrivacyClick,
                        onLicensesClick = onLicensesClick,
                    )
                }
            }
        },
        navigationIcon = {
            if (showBackNavigationIcon) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Default.ArrowBack,
                        contentDescription = stringResource(id = R.string.back_button),
                    )
                }
            }
        },
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun MoreMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onGuidelinesClick: (() -> Unit)?,
    onDocsClick: (() -> Unit)?,
    onSourceClick: (() -> Unit)?,
    onIssueClick: (() -> Unit)?,
    onTermsClick: (() -> Unit)?,
    onPrivacyClick: (() -> Unit)?,
    onLicensesClick: (() -> Unit)?,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        val hasComponentItems =
            onGuidelinesClick != null || onDocsClick != null || onSourceClick != null
        val hasIssueItem = onIssueClick != null
        val hasLegalItems =
            onTermsClick != null || onPrivacyClick != null || onLicensesClick != null
        if (onGuidelinesClick != null) {
            DropdownMenuItem(
                text = { Text(stringResource(id = R.string.view_design_guidelines)) },
                onClick = {
                    onDismissRequest()
                    onGuidelinesClick()
                },
            )
        }
        if (onDocsClick != null) {
            DropdownMenuItem(
                text = { Text(stringResource(id = R.string.view_developer_docs)) },
                onClick = {
                    onDismissRequest()
                    onDocsClick()
                },
            )
        }
        if (onSourceClick != null) {
            DropdownMenuItem(
                text = { Text(stringResource(id = R.string.view_source_code)) },
                onClick = {
                    onDismissRequest()
                    onSourceClick()
                },
            )
        }
        if (hasComponentItems && (hasIssueItem || hasLegalItems)) {
            HorizontalDivider()
        }
        if (onIssueClick != null) {
            DropdownMenuItem(
                text = { Text(stringResource(id = R.string.report_an_issue)) },
                onClick = {
                    onDismissRequest()
                    onIssueClick()
                },
            )
        }
        if (hasIssueItem && hasLegalItems) {
            HorizontalDivider()
        }
        if (onTermsClick != null) {
            DropdownMenuItem(
                text = { Text(stringResource(id = R.string.terms_of_service)) },
                onClick = {
                    onDismissRequest()
                    onTermsClick()
                },
            )
        }
        if (onPrivacyClick != null) {
            DropdownMenuItem(
                text = { Text(stringResource(id = R.string.privacy_policy)) },
                onClick = {
                    onDismissRequest()
                    onPrivacyClick()
                },
            )
        }
        if (onLicensesClick != null) {
            DropdownMenuItem(
                text = { Text(stringResource(id = R.string.open_source_licenses)) },
                onClick = {
                    onDismissRequest()
                    onLicensesClick()
                },
            )
        }
    }
}

@Composable
fun CatalogSearchField(
    textFieldState: TextFieldState,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val topAppBarColors = TopAppBarDefaults.topAppBarColors()
    val topAppBarTargetContainerColor by
        remember(topAppBarColors, scrollBehavior) {
            derivedStateOf {
                lerp(
                    topAppBarColors.containerColor,
                    topAppBarColors.scrolledContainerColor,
                    FastOutLinearInEasing.transform(
                        if (scrollBehavior.state.overlappedFraction > 0.01f) 1f else 0f
                    ),
                )
            }
        }
    val topAppBarContainerColor by
        animateColorAsState(
            topAppBarTargetContainerColor,
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        )

    Box(
        modifier =
            Modifier.drawBehind {
                    drawRect(color = topAppBarContainerColor)
                }
                .padding(horizontal = 16.dp)
                .padding(bottom = 4.dp)
    ) {
        TextField(
            modifier = Modifier.fillMaxWidth(),
            state = textFieldState,
            lineLimits = TextFieldLineLimits.SingleLine,
            placeholder = { Text(stringResource(id = R.string.search_samples)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (textFieldState.text.isNotEmpty()) {
                    IconButton(onClick = { textFieldState.clearText() }) {
                        Icon(
                            Icons.Filled.Clear,
                            contentDescription = stringResource(id = R.string.clear_text),
                        )
                    }
                }
            },
            shape = TextFieldDefaults.roundedShape,
            colors = TextFieldDefaults.tonalColors(),
        )
    }
}
