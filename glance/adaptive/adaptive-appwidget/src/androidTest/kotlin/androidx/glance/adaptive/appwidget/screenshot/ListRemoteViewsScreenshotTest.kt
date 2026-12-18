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

package androidx.glance.adaptive.appwidget.screenshot

import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.templates.list.ListMatrixSelector
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Screenshots of [androidx.glance.adaptive.core.templates.list.ListTemplate] rendered through
 * [ListMatrixSelector] and [RemoteViewsMatrixRenderer] across representative density-matrix
 * transitions, all four canonical use cases (Calendar, Morning Brief, Notes, Checklist), dark
 * theme, large font scale, and lock-screen redaction.
 *
 * Uses static non-scrollable slicing (`isScrollable = false`) because `RemoteViews.apply` inside a
 * plain `FrameLayout` cannot host a `ListView` remote adapter outside `AppWidgetHostView`.
 */
@LargeTest
// Goldens are drawn on the API 35 emulator, as the screenshot rule requires.
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class ListRemoteViewsScreenshotTest(private val case: ListScreenshotCase) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        screenshotRule.assertTemplateAgainstGolden(
            case.template,
            ListRenderer,
            case.size,
            golden = case.golden,
            surface = case.surface ?: case.size.surface,
            nightMode = case.nightMode,
            fontScale = case.fontScale,
        )
    }

    companion object {
        private val ListRenderer = templateRenderer(ListMatrixSelector, RemoteViewsMatrixRenderer)

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<ListScreenshotCase> =
            ListScreenshotFixtures.buildCases(prefix = "list_remoteviews", isScrollable = false)
    }
}
