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

package androidx.glance.adaptive.appwidget.components.searchbar

import android.content.Context
import android.net.Uri
import androidx.compose.remote.core.operations.layout.modifiers.HostActionOperation
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.AndroidSystemColorMap
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.TestNoOpActionCallback
import androidx.glance.adaptive.appwidget.components.assertSemantics
import androidx.glance.adaptive.appwidget.components.captureAndRender
import androidx.glance.adaptive.appwidget.components.dpToPx
import androidx.glance.adaptive.appwidget.components.layoutChildren
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Suppress("RestrictedApiAndroidX")
@Config(sdk = [37], qualifiers = "xhdpi")
@RunWith(RobolectricTestRunner::class)
class RemoteComposeSearchBarTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun fullSearchBar_renders40dpPillIn48dpTargetWithDynamicPaletteAndClick() = runTest {
        val rendered =
            captureAndRender(context, widthDp = 320, heightDp = 48) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    SearchBarContent(
                        hint = "Search devices",
                        action = ACTION,
                        taps = RemoteComposeActions(),
                        showHint = true,
                    )
                }
            }

        val target = rendered.firstLayoutChild().layoutChildren().single()
        val pill = target.layoutChildren().single()
        val pillChildren = pill.layoutChildren()
        val glyph = pillChildren[0]
        val gap = pillChildren[1]

        assertThat(target.width).isWithin(1f).of(320.dpToPx(context))
        assertThat(target.height).isWithin(1f).of(48.dpToPx(context))
        assertThat(pill.width).isWithin(1f).of(320.dpToPx(context))
        assertThat(pill.height).isWithin(1f).of(40.dpToPx(context))
        assertThat(pill.y).isWithin(1f).of(4.dpToPx(context))
        assertThat(pill.paddingLeft).isWithin(1f).of(14.dpToPx(context))
        assertThat(pill.paddingRight).isWithin(1f).of(14.dpToPx(context))
        assertThat(glyph.width).isWithin(1f).of(20.dpToPx(context))
        assertThat(glyph.height).isWithin(1f).of(20.dpToPx(context))
        assertThat(gap.width).isWithin(1f).of(8.dpToPx(context))
        assertThat(rendered.texts()).containsExactly("Search devices")

        val lightColorRes =
            checkNotNull(rendered.document.themedColors).map {
                AndroidSystemColorMap.getResourceId(it.mLightModeIndex.toInt())
            }
        assertThat(lightColorRes)
            .containsAtLeast(
                android.R.color.system_accent1_100, // primaryContainer
                android.R.color.system_accent1_700, // onPrimaryContainer
            )

        assertThat(rendered.captured.pendingIntents.size).isEqualTo(1)
        assertThat(shadowOf(rendered.captured.pendingIntents[0]!!).savedIntent.dataString)
            .isEqualTo("app://search")
        assertThat(rendered.operationsOfType<HostActionOperation>()).hasSize(1)

        rendered
            .accessibilityNodes()
            .single()
            .assertSemantics(
                clickable = true,
                role = "Button",
                contentDescription = "Search devices",
            )
    }

    @Test
    fun iconOnlySearchBar_centersGlyphHidesHintAndKeepsAccessibilityDescription() = runTest {
        val rendered =
            captureAndRender(context, widthDp = 72, heightDp = 48) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    SearchBarContent(
                        hint = "Search",
                        action = ACTION,
                        taps = RemoteComposeActions(),
                        showHint = false,
                    )
                }
            }

        assertThat(rendered.texts()).isEmpty()
        val target = rendered.firstLayoutChild().layoutChildren().single()
        val pill = target.layoutChildren().single()
        val glyph = pill.layoutChildren().single()

        assertThat(target.height).isWithin(1f).of(48.dpToPx(context))
        assertThat(pill.height).isWithin(1f).of(40.dpToPx(context))
        assertThat(glyph.width).isWithin(1f).of(20.dpToPx(context))
        assertThat(glyph.height).isWithin(1f).of(20.dpToPx(context))
        val centerX = pill.paddingLeft + glyph.x + glyph.width / 2f
        val centerY = pill.paddingTop + glyph.y + glyph.height / 2f
        assertThat(centerX).isWithin(1.5f).of(pill.width / 2f)
        assertThat(centerY).isWithin(1.5f).of(pill.height / 2f)

        assertThat(rendered.operationsOfType<HostActionOperation>()).hasSize(1)
        rendered
            .accessibilityNodes()
            .single()
            .assertSemantics(clickable = true, role = "Button", contentDescription = "Search")
    }

    @Test
    fun narrowWidth_constrainsLongHintWithinRemainingPillWidth() = runTest {
        val longHint = "Search all connected smart home devices and scenes"
        val rendered =
            captureAndRender(context, widthDp = 153, heightDp = 48) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    SearchBarContent(
                        hint = longHint,
                        action = ACTION,
                        taps = RemoteComposeActions(),
                        showHint = true,
                    )
                }
            }

        val hintText = rendered.coreText(longHint)
        // 153 - 2*14 (horizontal padding) - 20 (glyph) - 8 (gap) = 97 dp.
        assertThat(hintText.width).isAtMost(97.dpToPx(context) + 1f)
    }

    @Test
    fun inertAndCallbackActions_wireClicksOnlyWhenDeliverable() = runTest {
        val renderedInert =
            captureAndRender(context, widthDp = 240, heightDp = 48) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    SearchBarContent(
                        hint = "Search",
                        action = null,
                        taps = RemoteComposeActions(widgetName = "smart_home"),
                        showHint = true,
                    )
                }
            }
        assertThat(renderedInert.operationsOfType<HostActionOperation>()).isEmpty()
        renderedInert
            .accessibilityNodes()
            .single()
            .assertSemantics(clickable = false, role = null, contentDescription = "Search")

        val callback = GlanceAdaptiveAction.CallbackAction<TestNoOpActionCallback>()
        val unnamedCallback =
            captureAndRender(context, widthDp = 240, heightDp = 48) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    SearchBarContent(
                        hint = "Search",
                        action = callback,
                        taps = RemoteComposeActions(widgetName = null),
                        showHint = true,
                    )
                }
            }
        assertThat(unnamedCallback.operationsOfType<HostActionOperation>()).isEmpty()
        assertThat(unnamedCallback.hasButtonRole()).isFalse()

        val namedCallback =
            captureAndRender(context, widthDp = 240, heightDp = 48) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    SearchBarContent(
                        hint = "Search",
                        action = callback,
                        taps = RemoteComposeActions(widgetName = "smart_home"),
                        showHint = true,
                    )
                }
            }
        assertThat(namedCallback.operationsOfType<HostActionOperation>()).hasSize(1)
        assertThat(namedCallback.hasButtonRole()).isTrue()
    }

    companion object {
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://search"))
    }
}
