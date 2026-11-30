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

import android.os.Build
import android.os.DeadObjectException
import android.widget.Toast
import android.widget.photopicker.EmbeddedPhotoPickerProviderFactory
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresExtension
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.photopicker.embedded.compose.EmbeddedPhotoPicker
import androidx.photopicker.embedded.compose.rememberEmbeddedPhotoPickerState
import kotlinx.coroutines.CancellationException

/** Fraction of the window height the collapsed picker sheet occupies. */
private const val PEEK_HEIGHT_FRACTION = 0.40f

/**
 * Hosts the Compose [EmbeddedPhotoPicker] inside a Material3 [BottomSheetScaffold], keeping the
 * sheet's expanded state and the picker's expanded state in sync in both directions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RequiresExtension(extension = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, version = 15)
// Lint cannot resolve the extension requirement of the compose picker APIs and reports them as
// requiring "version 34 of the -1 SDK"; the @RequiresExtension above is the real gate.
@Suppress("NewApi")
@Composable
fun ComposePickerScreen(state: TestAppState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val featureInfo = remember(state) { state.buildFeatureInfo() }
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val sheetPeekHeight =
        remember(windowInfo.containerSize, density) {
            with(density) { (windowInfo.containerSize.height * PEEK_HEIGHT_FRACTION).toDp() }
        }
    val sessionErrorFormat = stringResource(R.string.toast_session_error)

    BackHandler { state.currentScreen = Screen.CONFIG }

    val pickerState =
        rememberEmbeddedPhotoPickerState(
            initialExpandedValue = state.launchExpanded,
            initialMediaSelection = state.selectedUris.toSet(),
            onError = { throwable ->
                // Ignore errors raised while leaving the screen or during normal teardown.
                val isTeardown =
                    throwable is CancellationException ||
                        throwable is DeadObjectException ||
                        throwable.cause is DeadObjectException
                if (state.currentScreen == Screen.COMPOSE_PICKER && !isTeardown) {
                    Toast.makeText(
                            context,
                            sessionErrorFormat.format(throwable.message),
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                }
            },
            onUriPermissionGranted = { uris ->
                state.selectedUris = (state.selectedUris + uris).distinct()
            },
            onUriPermissionRevoked = { uris ->
                state.selectedUris = state.selectedUris.filterNot { it in uris }
            },
            onSelectionComplete = {
                Toast.makeText(context, R.string.toast_selection_complete, Toast.LENGTH_SHORT)
                    .show()
                state.currentScreen = Screen.CONFIG
            },
        )
    val provider = remember {
        EmbeddedPhotoPickerProviderFactory.create(context.applicationContext)
    }

    val sheetState =
        rememberBottomSheetState(
            initialValue =
                if (state.launchExpanded) SheetValue.Expanded else SheetValue.PartiallyExpanded,
            // The picker sheet is never dismissed; back / close navigates away instead.
            enabledValues = setOf(SheetValue.PartiallyExpanded, SheetValue.Expanded),
        )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)

    // Sheet -> picker
    LaunchedEffect(sheetState.currentValue) {
        val isSheetExpanded = sheetState.currentValue == SheetValue.Expanded
        if (pickerState.isExpanded != isSheetExpanded) {
            pickerState.isExpanded = isSheetExpanded
        }
    }
    // Picker -> sheet
    LaunchedEffect(pickerState.isExpanded) {
        if (pickerState.isExpanded) sheetState.expand() else sheetState.partialExpand()
    }

    BottomSheetScaffold(
        scaffoldState = scaffoldState,
        sheetContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        containerColor = MaterialTheme.colorScheme.background,
        sheetPeekHeight = sheetPeekHeight,
        sheetContent = {
            Box(modifier = Modifier.fillMaxSize()) {
                EmbeddedPhotoPicker(
                    state = pickerState,
                    provider = provider,
                    embeddedPhotoPickerFeatureInfo = featureInfo,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        // The preview is only useful while the sheet is collapsed; hide it when expanded.
        AnimatedVisibility(visible = sheetState.currentValue == SheetValue.PartiallyExpanded) {
            Column(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(top = innerPadding.calculateTopPadding() + 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.hint_swipe_up),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
                PreviewPager(uris = state.selectedUris)
            }
        }
    }
}
