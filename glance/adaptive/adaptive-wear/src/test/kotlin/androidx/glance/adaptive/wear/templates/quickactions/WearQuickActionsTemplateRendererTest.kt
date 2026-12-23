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

package androidx.glance.adaptive.wear.templates.quickactions

import android.app.Activity
import android.content.Context
import android.os.Bundle
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.creation.compose.capture.RemoteCapturedDocument
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.capture.toCoreProfile
import androidx.compose.runtime.CompositionLocalProvider
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.quickactions.QuickActionsTemplate
import androidx.glance.adaptive.core.templates.quickactions.quickActionsTemplate
import androidx.glance.adaptive.wear.action.LocalWearWidgetActionContext
import androidx.glance.adaptive.wear.action.WearWidgetActionContext
import androidx.glance.adaptive.wear.renderer.WearWidgetRenderResult
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.wear.GlanceWearProfiles
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
@Suppress("RestrictedApi", "RestrictedApiAndroidX")
class WearQuickActionsTemplateRendererTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val templateRenderer =
        templateRenderer(WearQuickActionsSizeSelector, WearQuickActionsTemplateRenderer)

    @Test
    fun render_returnsWearWidgetRenderResultWithoutComposing() {
        val template = buildWorkoutsTemplate(actionCount = 6)
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))
        val output =
            WearQuickActionsTemplateRenderer.render(
                template,
                WearQuickActionsSizeSelector.select(template, surface),
                surface,
            )

        assertThat(output).isInstanceOf(WearWidgetRenderResult::class.java)
        assertThat(output.background).isNull()
    }

    @Test
    fun render_smallSurface_dropsHeaderAndCapturesUpToThreeActions() = runTest {
        val template = buildWorkoutsTemplate(actionCount = 6)
        val surface = WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(212, 64))

        val captured = captureWearDocument(template, surface)
        val document = captured.toCoreDocument()

        assertThat(document.mTextData.values).doesNotContain("Start a workout")
        assertThat(captured.pendingIntents.size).isEqualTo(3)
        assertThat(captured.launchedLabels()).containsExactly("Run", "Walk", "Bike").inOrder()
    }

    @Test
    fun render_largeSurfaceWithTwoActionsAndHeader_emitsHeaderTrailingAndTileLabels() = runTest {
        val template = buildWorkoutsTemplate(actionCount = 2)
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))

        val captured = captureWearDocument(template, surface)
        val document = captured.toCoreDocument()

        assertThat(document.mTextData.values).contains("Start a workout")
        assertThat(document.mTextData.values).contains("Run")
        assertThat(document.mTextData.values).contains("Walk")
        assertThat(captured.pendingIntents.size).isEqualTo(3)
        assertThat(captured.launchedLabels())
            .containsExactly("Log activity", "Run", "Walk")
            .inOrder()
    }

    @Test
    fun render_largeSurfaceWithSixActions_usesThreeByTwoOverrideWithoutHeader() = runTest {
        val template = buildWorkoutsTemplate(actionCount = 8)
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))

        val captured = captureWearDocument(template, surface)
        val document = captured.toCoreDocument()

        assertThat(document.mTextData.values).doesNotContain("Start a workout")
        assertThat(captured.pendingIntents.size).isEqualTo(6)
        assertThat(captured.launchedLabels())
            .containsExactly("Run", "Walk", "Bike", "Weights", "Treadmill", "Hike")
            .inOrder()
    }

    @Test
    fun render_largeSurfaceWithThreeActions_capturesTwoByTwoWithTrailingEmptyCell() = runTest {
        val template = buildWorkoutsTemplate(actionCount = 3)
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))

        val captured = captureWearDocument(template, surface)
        val document = captured.toCoreDocument()

        assertThat(document.mTextData.values).doesNotContain("Start a workout")
        assertThat(captured.pendingIntents.size).isEqualTo(3)
        assertThat(captured.launchedLabels()).containsExactly("Run", "Walk", "Bike").inOrder()
    }

    @Test
    fun render_callbackActionWithoutWidgetName_skipsPendingIntent() = runTest {
        val template = quickActionsTemplate {
            actions {
                action(TemplateIcon.fromResource(TEST_GLYPH), "Toggle") {
                    onClick(GlanceAdaptiveAction.CallbackAction<TestCallback>())
                }
            }
        }
        val surface = WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(212, 64))

        val withoutName = captureWearDocument(template, surface, actionContext = null)
        val withName =
            captureWearDocument(
                template,
                surface,
                actionContext = WearWidgetActionContext(widgetName = "quick_actions_test"),
            )

        assertThat(withoutName.pendingIntents.size).isEqualTo(0)
        assertThat(withName.pendingIntents.size).isEqualTo(1)
    }

    private fun buildWorkoutsTemplate(actionCount: Int): QuickActionsTemplate {
        val labels =
            listOf("Run", "Walk", "Bike", "Weights", "Treadmill", "Hike", "Spinning", "HIIT")
        return quickActionsTemplate {
            leading { icon(TemplateIcon.fromResource(TEST_GLYPH)) }
            primary { text("Start a workout") }
            secondary { text("Last: Run, 5.2 km") }
            trailing {
                iconButton(TemplateIcon.fromResource(TEST_GLYPH), "Log activity") {
                    onClick(launchAction("Log activity"))
                }
            }
            actions {
                for (i in 0 until actionCount) {
                    val label = labels[i]
                    action(TemplateIcon.fromResource(TEST_GLYPH), label) {
                        onClick(launchAction(label))
                    }
                }
            }
        }
    }

    private fun launchAction(label: String): GlanceAdaptiveAction =
        GlanceAdaptiveAction.LaunchAction<TestTargetActivity>(
            Bundle().apply { putString(EXTRA_LABEL, label) }
        )

    private suspend fun captureWearDocument(
        template: QuickActionsTemplate,
        surface: WearWidgetSurface,
        actionContext: WearWidgetActionContext? =
            WearWidgetActionContext(widgetName = "workouts_widget", widgetId = "instance_1"),
    ): RemoteCapturedDocument {
        val output = templateRenderer(template, surface)
        val wearProfile = GlanceWearProfiles.wearWidgets
        val captured =
            captureSingleRemoteDocument(context = context, profile = wearProfile) {
                if (actionContext != null) {
                    CompositionLocalProvider(LocalWearWidgetActionContext provides actionContext) {
                        output.content()
                    }
                } else {
                    output.content()
                }
            }
        assertThat(captured.bytes).isNotEmpty()
        return captured
    }

    private fun RemoteCapturedDocument.toCoreDocument(): CoreDocument {
        val coreProfile = GlanceWearProfiles.wearWidgets.toCoreProfile()
        return CoreDocument().apply {
            val buffer = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes))
            buffer.setVersion(
                coreProfile.apiLevel,
                coreProfile.operationsProfiles,
                coreProfile.supportedOperations,
            )
            initFromBuffer(buffer)
        }
    }

    private fun RemoteCapturedDocument.launchedLabels(): List<String?> =
        List(pendingIntents.size) { index ->
            shadowOf(pendingIntents[index]!!).savedIntent.getStringExtra(EXTRA_LABEL)
        }

    private class TestTargetActivity : Activity()

    private class TestCallback : GlanceAdaptiveActionCallback {
        override suspend fun onAction(
            context: Context,
            widgetName: String,
            widgetId: String?,
            parameters: Bundle,
        ) {}
    }

    private companion object {
        const val TEST_GLYPH: Int = android.R.drawable.ic_lock_power_off
        const val EXTRA_LABEL: String = "extra_label"
    }
}
