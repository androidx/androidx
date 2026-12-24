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

@file:Suppress("DEPRECATION")

package androidx.compose.material.catalog.library.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.AppBarDefaults
import androidx.compose.material.Divider
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.Text
import androidx.compose.material.TopAppBar
import androidx.compose.material.catalog.library.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow

@Composable
fun CatalogTopAppBar(
    title: String,
    showBackNavigationIcon: Boolean = false,
    onBackClick: () -> Unit = {},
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
        windowInsets = AppBarDefaults.topAppBarWindowInsets,
        title = { Text(text = title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        actions = {
            Box {
                Row {
                    IconButton(onClick = onThemeClick) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_palette_24dp),
                            contentDescription = null,
                        )
                    }
                    if (hasMoreMenuItems) {
                        IconButton(onClick = { moreMenuExpanded = true }) {
                            Icon(imageVector = Icons.Default.MoreVert, contentDescription = null)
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
        navigationIcon =
            if (showBackNavigationIcon) {
                {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                        )
                    }
                }
            } else {
                null
            },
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
                onClick = {
                    onDismissRequest()
                    onGuidelinesClick()
                }
            ) {
                Text(stringResource(id = R.string.view_design_guidelines))
            }
        }
        if (onDocsClick != null) {
            DropdownMenuItem(
                onClick = {
                    onDismissRequest()
                    onDocsClick()
                }
            ) {
                Text(stringResource(id = R.string.view_developer_docs))
            }
        }
        if (onSourceClick != null) {
            DropdownMenuItem(
                onClick = {
                    onDismissRequest()
                    onSourceClick()
                }
            ) {
                Text(stringResource(id = R.string.view_source_code))
            }
        }
        if (hasComponentItems && (hasIssueItem || hasLegalItems)) {
            Divider()
        }
        if (onIssueClick != null) {
            DropdownMenuItem(
                onClick = {
                    onDismissRequest()
                    onIssueClick()
                }
            ) {
                Text(stringResource(id = R.string.report_an_issue))
            }
        }
        if (hasIssueItem && hasLegalItems) {
            Divider()
        }
        if (onTermsClick != null) {
            DropdownMenuItem(
                onClick = {
                    onDismissRequest()
                    onTermsClick()
                }
            ) {
                Text(stringResource(id = R.string.terms_of_service))
            }
        }
        if (onPrivacyClick != null) {
            DropdownMenuItem(
                onClick = {
                    onDismissRequest()
                    onPrivacyClick()
                }
            ) {
                Text(stringResource(id = R.string.privacy_policy))
            }
        }
        if (onLicensesClick != null) {
            DropdownMenuItem(
                onClick = {
                    onDismissRequest()
                    onLicensesClick()
                }
            ) {
                Text(stringResource(id = R.string.open_source_licenses))
            }
        }
    }
}
