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

package androidx.compose.ui.draganddrop

import android.content.ClipData
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.TestActivity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies that the drag decoration of a Compose-started drag is drawn with the owner's [Density]
 * (`AndroidComposeView.density`), which is the density the composition uses.
 */
@MediumTest
@RunWith(AndroidJUnit4::class)
class ComposeDragShadowFontScaleTest {
    @Suppress("DEPRECATION")
    @get:Rule
    val rule = androidx.test.rule.ActivityTestRule(TestActivity::class.java)

    @Test
    fun dragDecoration_atFontScale2_usesOwnerDensity() {
        val activity = rule.activity
        val context =
            ContextThemeWrapper(activity, activity.theme).apply {
                applyOverrideConfiguration(
                    Configuration(activity.resources.configuration).apply { fontScale = 2f }
                )
            }
        val composition = startComposition(ComposeView(context))

        startDragAndCancel()

        assertThat(composition.fontScale).isEqualTo(2f)
        assertThat(decorationFontScale).isEqualTo(2f)
        assertThat(decorationTextSizePx).isEqualTo(composition.textSizePx)
        // Non-linear font scaling: 16.sp at fontScale 2 is smaller than 2 * 16dp.
        val displayDensity = context.resources.displayMetrics.density
        assertThat(decorationTextSizePx).isLessThan(32f * displayDensity)
    }

    // The owner's density follows the configuration dispatched to the View, which can differ from
    // the configuration of the View's context resources. The decoration must use the owner's.
    @Test
    fun dragDecoration_afterConfigurationChange_usesOwnerDensity() {
        val activity = rule.activity
        val composeView = ComposeView(activity)
        startComposition(composeView)
        val contextFontScale = activity.resources.configuration.fontScale
        val newFontScale = if (contextFontScale == 2f) 1.5f else 2f
        val newConfig =
            Configuration(activity.resources.configuration).apply { fontScale = newFontScale }
        val expectedTextSizePx =
            Density(activity.createConfigurationContext(newConfig)).run { 16.sp.toPx() }

        rule.runOnUiThread {
            composeView.dispatchConfigurationChanged(newConfig)
            // Start the drag before the next global layout: on API 32-33,
            // AndroidComposeView.onGlobalLayout re-reads context.resources.configuration
            // (workaround for b/247013643) and overwrites the dispatched configuration.
            node.requestDragAndDropTransfer(Offset.Unspecified)
            activity.window.decorView.cancelDragAndDrop()
        }

        assertThat(activity.resources.configuration.fontScale).isEqualTo(contextFontScale)
        assertThat(decorationFontScale).isEqualTo(newFontScale)
        assertThat(decorationTextSizePx).isEqualTo(expectedTextSizePx)
    }

    private class CompositionDensity {
        @Volatile var fontScale = 0f
        @Volatile var textSizePx = 0f
        val laidOut = CountDownLatch(1)
    }

    private val node =
        DragAndDropNode(
            onStartTransfer = {
                startDragAndDropTransfer(
                    DragAndDropTransferData(ClipData.newPlainText("label", "text")),
                    Size(100f, 100f),
                ) {
                    decorationFontScale = fontScale
                    decorationTextSizePx = 16.sp.toPx()
                }
            }
        )

    private fun startComposition(composeView: ComposeView): CompositionDensity {
        val composition = CompositionDensity()
        rule.runOnUiThread {
            rule.activity.setContentView(
                composeView,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            composeView.setContent {
                val density = LocalDensity.current
                SideEffect {
                    composition.textSizePx = with(density) { 16.sp.toPx() }
                    composition.fontScale = density.fontScale
                }
                Box(
                    Modifier.size(50.dp).then(NodeElement(node)).onGloballyPositioned {
                        composition.laidOut.countDown()
                    }
                )
            }
        }
        assertThat(composition.laidOut.await(5, TimeUnit.SECONDS)).isTrue()
        return composition
    }

    private fun startDragAndCancel() {
        rule.runOnUiThread {
            // The platform draws the shadow synchronously inside View.startDragAndDrop.
            node.requestDragAndDropTransfer(Offset.Unspecified)
        }
        rule.runOnUiThread { rule.activity.window.decorView.cancelDragAndDrop() }
    }

    private var decorationFontScale = 0f
    private var decorationTextSizePx = 0f

    private class NodeElement(private val node: DragAndDropNode) :
        ModifierNodeElement<DragAndDropNode>() {
        override fun create() = node

        override fun update(node: DragAndDropNode) = Unit

        override fun InspectorInfo.inspectableProperties() {
            name = "testDragAndDropNode"
        }

        override fun hashCode(): Int = node.hashCode()

        override fun equals(other: Any?) = other is NodeElement && other.node === node
    }
}
