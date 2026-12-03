/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.ui.platform

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.testutils.waitForConfigurationChange
import androidx.compose.ui.test.ConfigChangeActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ConfigChangeActivityLocaleTest {
    private lateinit var defaultLocaleListCompat: LocaleListCompat
    private lateinit var defaultConfigurationLocales: LocaleListCompat

    @get:Rule val composeTestRule = createAndroidComposeRule<ConfigChangeActivity>()

    @Before
    fun setup() {
        defaultLocaleListCompat = AppCompatDelegate.getApplicationLocales()
        defaultConfigurationLocales = composeTestRule.runOnUiThread {
            ConfigurationCompat.getLocales(composeTestRule.activity.resources.configuration)
        }
    }

    @After
    fun teardown() {
        if (AppCompatDelegate.getApplicationLocales() != defaultLocaleListCompat) {
            val currentConfigurationLocales = composeTestRule.runOnUiThread {
                ConfigurationCompat.getLocales(composeTestRule.activity.resources.configuration)
            }
            if (currentConfigurationLocales != defaultConfigurationLocales) {
                composeTestRule.activity.waitForConfigurationChange(
                    predicate = { newConfig ->
                        ConfigurationCompat.getLocales(newConfig) == defaultConfigurationLocales
                    }
                ) {
                    AppCompatDelegate.setApplicationLocales(defaultLocaleListCompat)
                }
            } else {
                composeTestRule.runOnUiThread {
                    AppCompatDelegate.setApplicationLocales(defaultLocaleListCompat)
                }
            }
        }
    }

    @Test
    fun defaultLocalesAreCorrect() {
        lateinit var localeList: LocaleList
        lateinit var locale: Locale

        composeTestRule.setContent {
            locale = LocalLocale.current
            localeList = LocalLocaleList.current
        }

        composeTestRule.runOnIdle {
            assertEquals(LocaleListCompat.getDefault().toComposeLocaleList(), localeList)
            assertEquals(Locale(java.util.Locale.getDefault()), locale)
        }
    }

    @Test
    fun localeIsCorrectWhenSetBeforeSetContent() {
        val spanishLocales = LocaleListCompat.forLanguageTags("es-MX")
        composeTestRule.activity.waitForConfigurationChange(
            predicate = { newConfig ->
                ConfigurationCompat.getLocales(newConfig)[0] == spanishLocales[0]
            }
        ) {
            AppCompatDelegate.setApplicationLocales(spanishLocales)
        }

        lateinit var localeList: LocaleList
        lateinit var locale: Locale

        composeTestRule.setContent {
            locale = LocalLocale.current
            localeList = LocalLocaleList.current
        }

        composeTestRule.runOnIdle {
            assertEquals(LocaleListCompat.getDefault().toComposeLocaleList(), localeList)
            assertEquals(Locale("es-MX"), locale)
        }
    }

    @Test
    fun localeIsCorrectWhenSetAfterSetContent() {
        lateinit var localeList: LocaleList
        lateinit var locale: Locale

        composeTestRule.setContent {
            locale = LocalLocale.current
            localeList = LocalLocaleList.current
        }

        val spanishLocales = LocaleListCompat.forLanguageTags("es-MX")
        composeTestRule.activity.waitForConfigurationChange(
            predicate = { newConfig ->
                ConfigurationCompat.getLocales(newConfig)[0] == spanishLocales[0]
            }
        ) {
            AppCompatDelegate.setApplicationLocales(spanishLocales)
        }

        composeTestRule.runOnIdle {
            assertEquals(LocaleListCompat.getDefault().toComposeLocaleList(), localeList)
            assertEquals(Locale("es-MX"), locale)
        }
    }
}

private fun LocaleListCompat.toComposeLocaleList(): LocaleList =
    LocaleList(List(size()) { Locale(get(it)!!) })
