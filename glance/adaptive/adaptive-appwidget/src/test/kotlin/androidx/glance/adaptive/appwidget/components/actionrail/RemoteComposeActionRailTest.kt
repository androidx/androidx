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

package androidx.glance.adaptive.appwidget.components.actionrail

import android.content.Context
import android.net.Uri
import androidx.compose.remote.core.operations.layout.modifiers.HostActionOperation
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.TEST_VECTOR_GLYPH
import androidx.glance.adaptive.appwidget.components.captureAndRender
import androidx.glance.adaptive.appwidget.components.dpToPx
import androidx.glance.adaptive.appwidget.components.layoutChildren
import androidx.glance.adaptive.appwidget.components.resolvedHeight
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.slots.IconButton
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tests for [TrailingActionRail] in RemoteCompose. */
@Suppress("RestrictedApiAndroidX")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK], qualifiers = "xhdpi")
class RemoteComposeActionRailTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun trailingActionRail_showsFiveAtH4TruncatesToThreeAtH3AndRestoresOnLiveGrow() = runTest {
        val actions = sampleActions(5)
        val rendered =
            captureAndRender(context, widthDp = 48, heightDp = 264) {
                TrailingActionRail(actions, RemoteComposeActions(widgetName = "keep"))
            }

        assertThat(rendered.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1", "Action 2", "Action 3", "Action 4")
        val primaryTarget = rendered.firstLayoutChild().layoutChildren().first()
        assertThat(primaryTarget.width).isWithin(1f).of(48.dpToPx(context))
        assertThat(primaryTarget.height).isWithin(1f).of(48.dpToPx(context))
        val primaryVisual = primaryTarget.layoutChildren().single()
        assertThat(primaryVisual.width).isWithin(1f).of(38.dpToPx(context))
        assertThat(primaryVisual.height).isWithin(1f).of(38.dpToPx(context))

        // Live shrink into H3 (< 220dp): actions 3..4 collapse cleanly.
        rendered.resize(widthDp = 48, heightDp = 176)
        assertThat(rendered.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1", "Action 2")

        // Live grow back into H4 (>= 220dp): actions 3..4 return.
        rendered.resize(widthDp = 48, heightDp = 264)
        assertThat(rendered.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1", "Action 2", "Action 3", "Action 4")
    }

    @Test
    fun trailingActionRail_tightHeightDropsOverflowingIconsWithoutCrushing() = runTest {
        val actions = sampleActions(5)
        // At 120dp (< H4), actions 3..4 collapse by height tier, leaving 3 candidates.
        // Primary (48dp) + 1 secondary (48dp) = 96dp fits, while a 2nd secondary needs 144dp >
        // 120dp — RemoteCollapsibleColumn must drop it cleanly without crushing visible slots
        // below 48dp.
        val rendered =
            captureAndRender(context, widthDp = 48, heightDp = 120) {
                TrailingActionRail(actions, RemoteComposeActions(widgetName = "keep"))
            }

        assertThat(rendered.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1")
            .inOrder()
        val secondaryColumn =
            rendered.firstLayoutChild().layoutChildren()[1].layoutChildren().single()
        val visibleSlot = secondaryColumn.layoutChildren().single()
        assertThat(visibleSlot.resolvedHeight).isWithin(1f).of(48.dpToPx(context))
    }

    @Test
    fun trailingActionRail_handlesSingleActionCapsAboveFiveAndInertButtons() = runTest {
        // Single action emits only the primary target without a secondary RemoteCollapsibleColumn.
        val single =
            captureAndRender(context, widthDp = 48, heightDp = 240) {
                TrailingActionRail(sampleActions(1), RemoteComposeActions(widgetName = "keep"))
            }
        assertThat(single.semanticsDescriptions()).containsExactly("Action 0")
        assertThat(single.firstLayoutChild().layoutChildren()).hasSize(1)

        // More than MAX_ACTIONS_H4 (5) actions are capped cleanly at 5.
        val six =
            captureAndRender(context, widthDp = 48, heightDp = 300) {
                TrailingActionRail(sampleActions(6), RemoteComposeActions(widgetName = "keep"))
            }
        assertThat(six.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1", "Action 2", "Action 3", "Action 4")

        // Inert rail buttons (action = null) emit no HostActionOperation or Button role.
        val inertButton =
            IconButton(
                icon = TEST_VECTOR_GLYPH,
                contentDescription = "Inert",
                action = null,
                contained = true,
            )
        val inertRail =
            captureAndRender(context, widthDp = 48, heightDp = 120) {
                TrailingActionRail(listOf(inertButton), RemoteComposeActions(widgetName = "keep"))
            }
        assertThat(inertRail.operationsOfType<HostActionOperation>()).isEmpty()
        assertThat(inertRail.hasButtonRole()).isFalse()
    }

    private fun sampleActions(count: Int): List<IconButton> =
        List(count) { i ->
            IconButton(
                icon = TEST_VECTOR_GLYPH,
                contentDescription = "Action $i",
                action = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("keep://action/$i")),
                contained = i == 0,
            )
        }
}
