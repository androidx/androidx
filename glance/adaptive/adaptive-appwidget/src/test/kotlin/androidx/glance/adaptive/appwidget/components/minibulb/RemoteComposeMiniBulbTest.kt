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

package androidx.glance.adaptive.appwidget.components.minibulb

import android.content.Context
import android.net.Uri
import androidx.compose.remote.core.operations.layout.modifiers.HostActionOperation
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.state.AndroidSystemColorMap
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.ui.unit.dp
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
class RemoteComposeMiniBulbTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun activeBulb_56dp_rendersCircle26dpGlyphAndDynamicPrimaryPalette() = runTest {
        val tile =
            IconTile(
                icon = TEST_VECTOR_GLYPH,
                label = "Living Room",
                action = ACTION,
                subtitle = TemplateText("On"),
                isActive = true,
            )

        val rendered =
            captureAndRender(context, widthDp = 56, heightDp = 56) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    MiniBulbContent(
                        tile = tile,
                        taps = RemoteComposeActions(),
                        containerSize = MiniBulbDefaults.DesignSize,
                    )
                }
            }

        val bulbBox = rendered.firstLayoutChild().layoutChildren().single()
        val glyphBox = bulbBox.layoutChildren().single()
        assertThat(bulbBox.width).isWithin(1f).of(56.dpToPx(context))
        assertThat(bulbBox.height).isWithin(1f).of(56.dpToPx(context))
        assertThat(glyphBox.width).isWithin(1f).of(26.dpToPx(context))
        assertThat(glyphBox.height).isWithin(1f).of(26.dpToPx(context))

        val themedColors = checkNotNull(rendered.document.themedColors)
        val lightColorRes = themedColors.map {
            AndroidSystemColorMap.getResourceId(it.mLightModeIndex.toInt())
        }
        val darkColorRes = themedColors.map {
            AndroidSystemColorMap.getResourceId(it.mDarkModeIndex.toInt())
        }
        assertThat(lightColorRes)
            .containsAtLeast(
                android.R.color.system_accent1_100, // primaryContainer
                android.R.color.system_accent1_700, // onPrimaryContainer
            )
        assertThat(darkColorRes)
            .containsAtLeast(
                android.R.color.system_accent1_700, // primaryContainer (dark)
                android.R.color.system_accent1_100, // onPrimaryContainer (dark)
            )

        assertThat(rendered.captured.pendingIntents.size).isEqualTo(1)
        assertThat(shadowOf(rendered.captured.pendingIntents[0]!!).savedIntent.dataString)
            .isEqualTo("app://mini-bulb")
        assertThat(rendered.operationsOfType<HostActionOperation>()).hasSize(1)

        rendered
            .accessibilityNodes()
            .single()
            .assertSemantics(
                clickable = true,
                role = "Button",
                contentDescription = "Living Room, On",
            )
    }

    @Test
    fun inactiveBulb_56dp_usesSurfaceContainerHighestAndOnSurfaceVariant() = runTest {
        val tile =
            IconTile(
                icon = TEST_VECTOR_GLYPH,
                label = "Bedroom",
                action = ACTION,
                isActive = false,
            )

        val rendered =
            captureAndRender(context, widthDp = 56, heightDp = 56) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    MiniBulbContent(
                        tile = tile,
                        taps = RemoteComposeActions(),
                        containerSize = MiniBulbDefaults.DesignSize,
                    )
                }
            }

        val bulbBox = rendered.firstLayoutChild().layoutChildren().single()
        val glyphBox = bulbBox.layoutChildren().single()
        assertThat(bulbBox.width).isWithin(1f).of(56.dpToPx(context))
        assertThat(bulbBox.height).isWithin(1f).of(56.dpToPx(context))
        assertThat(glyphBox.width).isWithin(1f).of(26.dpToPx(context))
        assertThat(glyphBox.height).isWithin(1f).of(26.dpToPx(context))

        val themedColors = checkNotNull(rendered.document.themedColors)
        val lightColorRes = themedColors.map {
            AndroidSystemColorMap.getResourceId(it.mLightModeIndex.toInt())
        }
        val darkColorRes = themedColors.map {
            AndroidSystemColorMap.getResourceId(it.mDarkModeIndex.toInt())
        }
        assertThat(lightColorRes)
            .containsAtLeast(
                android.R.color.system_neutral1_100, // surfaceContainerHighest
                android.R.color.system_neutral2_700, // onSurfaceVariant
            )
        assertThat(darkColorRes)
            .containsAtLeast(
                android.R.color.system_neutral1_800, // surfaceContainerHighest (dark)
                android.R.color.system_neutral2_200, // onSurfaceVariant (dark)
            )

        rendered
            .accessibilityNodes()
            .single()
            .assertSemantics(
                clickable = true,
                role = "Button",
                contentDescription = "Bedroom",
            )
    }

    @Test
    fun largeBulb_90dp_scalesCircleUses44dpGlyphAndForwardsModifier() = runTest {
        val tile =
            IconTile(
                icon = TEST_VECTOR_GLYPH,
                label = "Garage Door",
                action = ACTION,
                isActive = true,
            )

        val rendered =
            captureAndRender(context, widthDp = 100, heightDp = 100) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    MiniBulbContent(
                        tile = tile,
                        taps = RemoteComposeActions(),
                        containerSize = MiniBulbDefaults.LargeSize,
                    )
                }
            }

        val bulbBox = rendered.firstLayoutChild().layoutChildren().single()
        val glyphBox = bulbBox.layoutChildren().single()
        assertThat(bulbBox.width).isWithin(1f).of(90.dpToPx(context))
        assertThat(bulbBox.height).isWithin(1f).of(90.dpToPx(context))
        assertThat(glyphBox.width).isWithin(1f).of(44.dpToPx(context))
        assertThat(glyphBox.height).isWithin(1f).of(44.dpToPx(context))

        // Render in an unconstrained viewport (100x100 dp) so 4 dp top padding adds to the 90 dp
        // bulb height (94 dp) instead of being clamped by the host bounds.
        val padded =
            captureAndRender(context, widthDp = 100, heightDp = 100) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    MiniBulbContent(
                        tile = tile,
                        taps = RemoteComposeActions(),
                        modifier = RemoteModifier.padding(top = 4.dp.rdp),
                        containerSize = MiniBulbDefaults.LargeSize,
                    )
                }
            }

        val paddedBulb = padded.firstLayoutChild().layoutChildren().single()
        assertThat(paddedBulb.width).isWithin(1f).of(90.dpToPx(context))
        assertThat(paddedBulb.height).isWithin(1f).of(94.dpToPx(context))
        assertThat(paddedBulb.paddingTop).isWithin(1f).of(4.dpToPx(context))
    }

    @Test
    fun smallAndNonPositiveContainerSizes_clampDiameterAndGlyph() = runTest {
        val tile =
            IconTile(icon = TEST_VECTOR_GLYPH, label = "Lights", action = ACTION, isActive = true)

        val small =
            captureAndRender(context, widthDp = 56, heightDp = 56) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    MiniBulbContent(
                        tile = tile,
                        taps = RemoteComposeActions(),
                        containerSize = 20.dp,
                    )
                }
            }
        val smallBulb = small.firstLayoutChild().layoutChildren().single()
        val smallGlyph = smallBulb.layoutChildren().single()
        assertThat(smallBulb.width).isWithin(1f).of(20.dpToPx(context))
        assertThat(smallBulb.height).isWithin(1f).of(20.dpToPx(context))
        assertThat(smallGlyph.width).isWithin(1f).of(20.dpToPx(context))
        assertThat(smallGlyph.height).isWithin(1f).of(20.dpToPx(context))

        val zero =
            captureAndRender(context, widthDp = 56, heightDp = 56) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    MiniBulbContent(
                        tile = tile,
                        taps = RemoteComposeActions(),
                        containerSize = 0.dp,
                    )
                }
            }
        val zeroBulb = zero.firstLayoutChild().layoutChildren().single()
        val zeroGlyph = zeroBulb.layoutChildren().single()
        assertThat(zeroBulb.width).isWithin(1f).of(1.dpToPx(context))
        assertThat(zeroBulb.height).isWithin(1f).of(1.dpToPx(context))
        assertThat(zeroGlyph.width).isWithin(1f).of(1.dpToPx(context))
        assertThat(zeroGlyph.height).isWithin(1f).of(1.dpToPx(context))
    }

    @Test
    fun inertAndCallbackActions_wireClicksOnlyWhenDeliverable() = runTest {
        val inertTile =
            IconTile(icon = TEST_VECTOR_GLYPH, label = "Front Lock", action = null, isActive = true)
        val renderedInert =
            captureAndRender(context, widthDp = 56, heightDp = 56) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    MiniBulbContent(
                        tile = inertTile,
                        taps = RemoteComposeActions(widgetName = "smart_home"),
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
                label = "Toggle",
                action = GlanceAdaptiveAction.CallbackAction<TestNoOpActionCallback>(),
                isActive = true,
            )
        val unnamedCallback =
            captureAndRender(context, widthDp = 56, heightDp = 56) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    MiniBulbContent(
                        tile = callbackTile,
                        taps = RemoteComposeActions(widgetName = null),
                    )
                }
            }
        assertThat(unnamedCallback.operationsOfType<HostActionOperation>()).isEmpty()
        assertThat(unnamedCallback.hasButtonRole()).isFalse()

        val namedCallback =
            captureAndRender(context, widthDp = 56, heightDp = 56) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    MiniBulbContent(
                        tile = callbackTile,
                        taps = RemoteComposeActions(widgetName = "smart_home"),
                    )
                }
            }
        assertThat(namedCallback.operationsOfType<HostActionOperation>()).hasSize(1)
        assertThat(namedCallback.hasButtonRole()).isTrue()
    }

    companion object {
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://mini-bulb"))
    }
}
