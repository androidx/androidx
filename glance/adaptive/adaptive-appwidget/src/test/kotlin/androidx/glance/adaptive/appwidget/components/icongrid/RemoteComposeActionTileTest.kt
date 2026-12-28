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

package androidx.glance.adaptive.appwidget.components.icongrid

import android.content.Context
import android.net.Uri
import androidx.compose.remote.core.operations.layout.modifiers.HostActionOperation
import androidx.compose.remote.core.semantics.CoreSemantics
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.AndroidSystemColorMap
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.TEST_VECTOR_GLYPH
import androidx.glance.adaptive.appwidget.components.TestNoOpActionCallback
import androidx.glance.adaptive.appwidget.components.assertSemantics
import androidx.glance.adaptive.appwidget.components.captureAndRender
import androidx.glance.adaptive.appwidget.components.dpToPx
import androidx.glance.adaptive.appwidget.components.layoutChildren
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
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
class RemoteComposeActionTileTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun activeTile_rendersGlyphLabelCaptionAndDynamicPalette() = runTest {
        val tile =
            IconTile(
                icon = TEST_VECTOR_GLYPH,
                label = "Garage Door",
                action = ACTION,
                subtitle = TemplateText("Open"),
                isActive = true,
            )

        val rendered =
            captureAndRender(context, widthDp = 80, heightDp = 108) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    ActionTileContent(
                        tile = tile,
                        taps = RemoteComposeActions(),
                        textLines = 3,
                        modifier = RemoteModifier.fillMaxSize(),
                    )
                }
            }

        val tileColumn = rendered.firstLayoutChild().layoutChildren().single()
        val glyphBox = tileColumn.layoutChildren().first()
        assertThat(glyphBox.width).isWithin(1f).of(24.dpToPx(context))
        assertThat(glyphBox.height).isWithin(1f).of(24.dpToPx(context))
        assertThat(rendered.texts()).containsExactly("Garage Door", "Open").inOrder()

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
            .isEqualTo("app://action-tile")
        assertThat(rendered.operationsOfType<HostActionOperation>()).hasSize(1)

        val a11yNode = rendered.accessibilityNodes().single()
        a11yNode.assertSemantics(
            clickable = true,
            role = "Button",
            contentDescription = "Garage Door, Open",
        )
    }

    @Test
    fun inactiveTile_usesSurfaceContainerHighestOnSurfaceAndOnSurfaceVariant() = runTest {
        val tile =
            IconTile(
                icon = TEST_VECTOR_GLYPH,
                label = "Bedroom",
                action = ACTION,
                subtitle = TemplateText("Off"),
                isActive = false,
            )

        val rendered =
            captureAndRender(context, widthDp = 80, heightDp = 108) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    ActionTileContent(
                        tile = tile,
                        taps = RemoteComposeActions(),
                        textLines = 3,
                        modifier = RemoteModifier.fillMaxSize(),
                    )
                }
            }

        assertThat(rendered.texts()).containsExactly("Bedroom", "Off").inOrder()
        val lightColorRes =
            checkNotNull(rendered.document.themedColors).map {
                AndroidSystemColorMap.getResourceId(it.mLightModeIndex.toInt())
            }
        assertThat(lightColorRes)
            .containsAtLeast(
                android.R.color.system_neutral1_100, // surfaceContainerHighest
                android.R.color.system_neutral1_900, // onSurface
                android.R.color.system_neutral2_700, // onSurfaceVariant
            )
    }

    @Test
    fun glyphOnlyTile_centersGlyphHidesTextAndKeepsAccessibilityDescription() = runTest {
        val tile =
            IconTile(
                icon = TEST_VECTOR_GLYPH,
                label = "Garage Door",
                action = ACTION,
                subtitle = TemplateText("Open"),
                isActive = true,
            )

        val rendered =
            captureAndRender(context, widthDp = 80, heightDp = 64) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    ActionTileContent(
                        tile = tile,
                        taps = RemoteComposeActions(),
                        textLines = 0,
                        modifier = RemoteModifier.fillMaxSize(),
                    )
                }
            }

        assertThat(rendered.texts()).isEmpty()
        val tileBox = rendered.firstLayoutChild().layoutChildren().single()
        val glyphBox = tileBox.layoutChildren().single()
        val expectedPaddingPx = 6.dpToPx(context)
        assertThat(tileBox.paddingLeft).isWithin(1f).of(expectedPaddingPx)
        assertThat(tileBox.paddingTop).isWithin(1f).of(expectedPaddingPx)
        assertThat(glyphBox.width).isWithin(1f).of(24.dpToPx(context))
        assertThat(glyphBox.height).isWithin(1f).of(24.dpToPx(context))
        // Child coordinates in LayoutComponent are relative to the padded content area.
        val centerX = tileBox.paddingLeft + glyphBox.x + glyphBox.width / 2f
        val centerY = tileBox.paddingTop + glyphBox.y + glyphBox.height / 2f
        assertThat(centerX).isWithin(1.5f).of(tileBox.width / 2f)
        assertThat(centerY).isWithin(1.5f).of(tileBox.height / 2f)

        val a11yNode = rendered.accessibilityNodes().single()
        a11yNode.assertSemantics(
            clickable = true,
            role = "Button",
            contentDescription = "Garage Door, Open",
        )
    }

    @Test
    fun textLineBudget_dropsCaptionAtOneLineAndPreservesStrikethrough() = runTest {
        val withCaption =
            IconTile(
                icon = TEST_VECTOR_GLYPH,
                label = "Front Lock",
                subtitle = TemplateText("Offline", isStruckThrough = true),
                isActive = false,
            )

        val twoLines =
            captureAndRender(context, widthDp = 80, heightDp = 96) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    ActionTileContent(
                        tile = withCaption,
                        taps = RemoteComposeActions(),
                        textLines = 2,
                        modifier = RemoteModifier.fillMaxSize(),
                    )
                }
            }
        assertThat(twoLines.texts()).containsExactly("Front Lock", "Offline").inOrder()
        assertThat(twoLines.struckThroughTexts()).containsExactly("Offline")

        val oneLine =
            captureAndRender(context, widthDp = 80, heightDp = 76) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    ActionTileContent(
                        tile = withCaption,
                        taps = RemoteComposeActions(),
                        textLines = 1,
                        modifier = RemoteModifier.fillMaxSize(),
                    )
                }
            }
        assertThat(oneLine.texts()).containsExactly("Front Lock")
    }

    @Test
    fun emptyCell_reservesBoundsWithoutClickOrSemantics() = runTest {
        val rendered =
            captureAndRender(context, widthDp = 80, heightDp = 108) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    ActionTileContent(
                        tile = null,
                        taps = RemoteComposeActions(),
                        textLines = 3,
                        modifier = RemoteModifier.fillMaxSize(),
                    )
                }
            }

        val spacer = rendered.firstLayoutChild().layoutChildren().single()
        assertThat(spacer.width).isWithin(1f).of(80.dpToPx(context))
        assertThat(spacer.height).isWithin(1f).of(108.dpToPx(context))
        assertThat(rendered.texts()).isEmpty()
        assertThat(rendered.operationsOfType<HostActionOperation>()).isEmpty()
        assertThat(rendered.operationsOfType<CoreSemantics>()).isEmpty()
    }

    @Test
    fun inertAndCallbackActions_wireClicksOnlyWhenDeliverable() = runTest {
        val inert = IconTile(icon = TEST_VECTOR_GLYPH, label = "Front Lock", action = null)
        val renderedInert =
            captureAndRender(context, widthDp = 80, heightDp = 108) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    ActionTileContent(
                        tile = inert,
                        taps = RemoteComposeActions(widgetName = "smart_home"),
                        textLines = 3,
                        modifier = RemoteModifier.fillMaxSize(),
                    )
                }
            }
        assertThat(renderedInert.operationsOfType<HostActionOperation>()).isEmpty()
        renderedInert
            .accessibilityNodes()
            .single()
            .assertSemantics(clickable = false, role = null, contentDescription = "Front Lock")

        val callbackTile =
            IconTile(
                icon = TEST_VECTOR_GLYPH,
                label = "Lights",
                action = GlanceAdaptiveAction.CallbackAction<TestNoOpActionCallback>(),
            )
        val unnamedCallback =
            captureAndRender(context, widthDp = 80, heightDp = 108) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    ActionTileContent(
                        tile = callbackTile,
                        taps = RemoteComposeActions(widgetName = null),
                        textLines = 3,
                        modifier = RemoteModifier.fillMaxSize(),
                    )
                }
            }
        assertThat(unnamedCallback.operationsOfType<HostActionOperation>()).isEmpty()
        assertThat(unnamedCallback.hasButtonRole()).isFalse()

        val namedCallback =
            captureAndRender(context, widthDp = 80, heightDp = 108) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    ActionTileContent(
                        tile = callbackTile,
                        taps = RemoteComposeActions(widgetName = "smart_home"),
                        textLines = 3,
                        modifier = RemoteModifier.fillMaxSize(),
                    )
                }
            }
        assertThat(namedCallback.operationsOfType<HostActionOperation>()).hasSize(1)
        assertThat(namedCallback.hasButtonRole()).isTrue()
    }

    companion object {
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://action-tile"))
    }
}
