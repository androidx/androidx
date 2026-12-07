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
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RequiresExtension
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat

class PhotoPickerTestToolActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    @RequiresExtension(extension = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, version = 15)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)

        setContent {
            val state = rememberSaveable(saver = TestAppState.Saver) { TestAppState() }
            val systemDark = isSystemInDarkTheme()
            val isDark =
                when (state.themeNightMode) {
                    Configuration.UI_MODE_NIGHT_YES -> true
                    Configuration.UI_MODE_NIGHT_NO -> false
                    else -> systemDark
                }

            MaterialTheme(colorScheme = if (isDark) darkColorScheme() else lightColorScheme()) {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text =
                                        when (state.currentScreen) {
                                            Screen.CONFIG ->
                                                when (state.pickerType) {
                                                    PickerType.EMBEDDED ->
                                                        stringResource(
                                                            R.string.title_config_embedded
                                                        )
                                                    PickerType.ACTIVITY ->
                                                        stringResource(
                                                            R.string.title_config_activity
                                                        )
                                                }
                                            Screen.COMPOSE_PICKER ->
                                                stringResource(R.string.title_compose_picker)
                                            Screen.ACTIVITY_RESULT ->
                                                stringResource(R.string.title_activity_result)
                                        }
                                )
                            },
                            navigationIcon = {
                                if (state.currentScreen != Screen.CONFIG) {
                                    IconButton(onClick = { state.currentScreen = Screen.CONFIG }) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription =
                                                stringResource(R.string.content_desc_back),
                                        )
                                    }
                                }
                            },
                            actions = {
                                if (state.currentScreen == Screen.CONFIG) {
                                    IconButton(onClick = { state.resetToDefaults() }) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription =
                                                stringResource(R.string.action_reset_defaults),
                                        )
                                    }
                                }
                            },
                        )
                    },
                    modifier = Modifier.fillMaxSize(),
                ) { innerPadding ->
                    Surface(
                        modifier = Modifier.fillMaxSize().padding(innerPadding).imePadding(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        when (state.currentScreen) {
                            Screen.CONFIG -> ConfigScreen(state = state)
                            Screen.COMPOSE_PICKER -> ComposePickerScreen(state = state)
                            Screen.ACTIVITY_RESULT -> ActivityResultScreen(state = state)
                        }
                    }
                }
            }
        }
    }
}
