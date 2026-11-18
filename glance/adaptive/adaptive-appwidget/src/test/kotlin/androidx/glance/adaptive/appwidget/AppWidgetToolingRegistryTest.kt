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

package androidx.glance.adaptive.appwidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.modifiers.HostActionOperation
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.player.core.RemoteDocument
import androidx.compose.remote.player.core.platform.AndroidRemoteContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.glance.adaptive.appwidget.components.TEST_VECTOR_GLYPH
import androidx.glance.adaptive.appwidget.renderer.RemoteComposeRenderResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.templates.track.xr.XrTrackSelector
import androidx.glance.adaptive.appwidget.templates.track.xr.XrTrackTemplateRenderer
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ChartLabel
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.list.listTemplate
import androidx.glance.adaptive.core.templates.quickactions.quickActionsTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Suppress("RestrictedApiAndroidX")
@Config(sdk = [29], qualifiers = "xhdpi")
@RunWith(RobolectricTestRunner::class)
class AppWidgetToolingRegistryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private data class DummyTemplate(val title: String) : GlanceAdaptiveTemplate(templateId = 1)

    @Test
    fun previewHelpers_reflectBuiltInRegistrations() {
        val track = trackTemplate {
            smallVisual(ProgressRing(0.55f))
            primary(AdaptiveText("Steps"))
        }
        val list = listTemplate {
            title { text("Today") }
            items { item("Weekly sync") }
        }
        val glyph = TemplateIcon.fromResource(TEST_VECTOR_GLYPH)
        val quickActions = quickActionsTemplate { actions { action(glyph, "Run") } }
        val custom = DummyTemplate("Custom")
        val homeSurface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 176))
        val xrSurface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 136))

        assertThat(AppWidgetToolingRegistry.hasBuiltInPreview(track)).isTrue()
        assertThat(AppWidgetToolingRegistry.hasBuiltInPreview(list)).isTrue()
        assertThat(AppWidgetToolingRegistry.hasBuiltInPreview(quickActions)).isFalse()
        assertThat(AppWidgetToolingRegistry.hasBuiltInPreview(custom)).isFalse()

        assertThat(AppWidgetToolingRegistry.render(track, homeSurface))
            .isInstanceOf(RemoteComposeRenderResult::class.java)
        assertThat(AppWidgetToolingRegistry.render(track, xrSurface))
            .isInstanceOf(RemoteComposeRenderResult::class.java)
        assertThat(AppWidgetToolingRegistry.render(list, homeSurface))
            .isInstanceOf(RemoteComposeRenderResult::class.java)
        assertThat(AppWidgetToolingRegistry.render(quickActions, homeSurface)).isNull()
        assertThat(AppWidgetToolingRegistry.render(custom, homeSurface)).isNull()
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun captureDocumentBytes_api29_forwardsInspectionMode() = runTest {
        var observedInspectionMode: Boolean? = null
        val output = RemoteComposeRenderResult {
            observedInspectionMode = LocalInspectionMode.current
            RemoteBox {}
        }

        val sizedBytes =
            output.captureDocumentBytes(
                context,
                GlanceSurfaceSize(264, 176),
                isInspectionMode = true,
            )
        assertThat(sizedBytes).isNotEmpty()
        assertThat(observedInspectionMode).isTrue()

        observedInspectionMode = null
        val unsizedBytes =
            output.captureDocumentBytes(context, GlanceSurfaceSize(0, 0), isInspectionMode = true)
        assertThat(unsizedBytes).isNotEmpty()
        assertThat(observedInspectionMode).isTrue()

        output.captureDocumentBytes(context, GlanceSurfaceSize(264, 176), isInspectionMode = false)
        assertThat(observedInspectionMode).isFalse()
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun captureDocumentBytes_api29_skipsPendingIntentInInspectionMode() = runTest {
        val list = listTemplate {
            title { text("Today") }
            items {
                item("Weekly sync") {
                    onClick(GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://sync")))
                }
            }
        }
        val dimensions = GlanceSurfaceSize(264, 176)
        val homeSurface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(dimensions)
        val output = AppWidgetToolingRegistry.render(list, homeSurface) as RemoteComposeRenderResult

        val previewBytes = output.captureDocumentBytes(context, dimensions, isInspectionMode = true)
        val runtimeBytes =
            output.captureDocumentBytes(context, dimensions, isInspectionMode = false)

        assertThat(hostActionsIn(previewBytes)).isEmpty()
        assertThat(hostActionsIn(runtimeBytes)).isNotEmpty()
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun captureDocumentBytes_api29_rendersAllHomeAndLockScreenBreakpoints() = runTest {
        val glyph = AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)
        val track = trackTemplate {
            smallVisual(ProgressRing(progress = 0.78f, icon = glyph))
            primary(AdaptiveText("11,056", redactedText = "--"))
            secondary(AdaptiveText("Steps"))
            heroVisual(
                BarChart(
                    bars =
                        listOf(
                            ChartBar(0.65f, "M"),
                            ChartBar(1.0f, "T", isEmphasized = true),
                            ChartBar(0.80f, "W"),
                        ),
                    startLabel = ChartLabel(AdaptiveText("7 Day Avg")),
                    endLabel =
                        ChartLabel(AdaptiveText("13,843", redactedText = "--"), icon = glyph),
                )
            )
            supporting {
                add(AdaptiveText("78%", redactedText = "--"))
                add(AdaptiveStatusTag("Z2"))
            }
        }

        val homeSizes =
            listOf(88, 176, 264, 348).flatMap { w ->
                listOf(88, 132, 176, 264).map { h -> GlanceSurfaceSize(w, h) }
            }
        for (dimensions in homeSizes) {
            val surface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(dimensions)
            val output =
                AppWidgetToolingRegistry.render(track, surface) as RemoteComposeRenderResult
            val bytes = output.captureDocumentBytes(context, dimensions, isInspectionMode = true)
            assertThat(bytes).isNotEmpty()
            assertThat(RemoteDocument(bytes).document.rootLayoutComponent).isNotNull()
        }

        val list = listTemplate {
            title { text("Today") }
            items { item("Doctor visit") { sensitive("Busy") } }
        }
        val lockSizes = listOf(GlanceSurfaceSize(56, 56), GlanceSurfaceSize(176, 56))
        for (dimensions in lockSizes) {
            val surface = AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(dimensions)
            val output =
                AppWidgetToolingRegistry.render(track, surface) as RemoteComposeRenderResult
            val bytes = output.captureDocumentBytes(context, dimensions, isInspectionMode = true)
            assertThat(bytes).isNotEmpty()
            assertThat(RemoteDocument(bytes).document.rootLayoutComponent).isNotNull()
            val texts = textsIn(bytes)
            assertThat(texts).contains("--")
            assertThat(texts).containsNoneOf("11,056", "13,843", "78%")

            val listOutput =
                AppWidgetToolingRegistry.render(list, surface) as RemoteComposeRenderResult
            val listBytes =
                listOutput.captureDocumentBytes(context, dimensions, isInspectionMode = true)
            assertThat(listBytes).isNotEmpty()
            assertThat(RemoteDocument(listBytes).document.rootLayoutComponent).isNotNull()
            assertThat(textsIn(listBytes)).doesNotContain("Doctor visit")
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun captureDocumentBytes_api29_rendersXrTrackTemplate() = runTest {
        val track = trackTemplate {
            smallVisual(
                ProgressRing(progress = 0.55f, icon = AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH))
            )
            primary(AdaptiveText("11,056"))
            secondary(AdaptiveText("Steps"))
        }
        val dimensions = GlanceSurfaceSize(420, 136)
        val xrSurface = AppWidgetSurface.XR.withDimensions(dimensions)
        val output = AppWidgetToolingRegistry.render(track, xrSurface) as RemoteComposeRenderResult
        val expectedXrOutput =
            XrTrackTemplateRenderer.render(
                track,
                XrTrackSelector.select(track, xrSurface),
                xrSurface,
            ) as RemoteComposeRenderResult
        val homeSurface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(dimensions)
        val homeOutput =
            AppWidgetToolingRegistry.render(track, homeSurface) as RemoteComposeRenderResult

        val bytes = output.captureDocumentBytes(context, dimensions, isInspectionMode = true)
        val expectedXrBytes =
            expectedXrOutput.captureDocumentBytes(context, dimensions, isInspectionMode = true)
        val homeBytes =
            homeOutput.captureDocumentBytes(context, dimensions, isInspectionMode = true)
        assertThat(bytes).isNotEmpty()
        assertThat(RemoteDocument(bytes).document.rootLayoutComponent).isNotNull()
        assertThat(bytes).isEqualTo(expectedXrBytes)
        assertThat(bytes).isNotEqualTo(homeBytes)
    }

    @Config(sdk = [24])
    @Test
    fun remoteComposeRenderResult_api24_throwsIllegalStateOnToRemoteViews() {
        val track = trackTemplate {
            smallVisual(ProgressRing(0.55f))
            primary(AdaptiveText("Steps"))
        }
        val dimensions = GlanceSurfaceSize(264, 176)
        val homeSurface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(dimensions)
        val output =
            AppWidgetToolingRegistry.render(track, homeSurface) as RemoteComposeRenderResult

        assertThrows(IllegalStateException::class.java) {
            runTest { output.toRemoteViews(context, dimensions) }
        }
    }

    private fun hostActionsIn(documentBytes: ByteArray): List<HostActionOperation> {
        val root = checkNotNull(RemoteDocument(documentBytes).document.rootLayoutComponent)
        val actions = mutableListOf<HostActionOperation>()
        fun collect(ops: List<Operation>) {
            for (op in ops) {
                if (op is HostActionOperation) actions.add(op)
                if (op is LayoutComponent) collect(op.componentModifiers.list)
                if (op is Container) collect(op.list) else if (op is Component) collect(op.list)
            }
        }
        collect(root.list)
        return actions
    }

    private fun textsIn(documentBytes: ByteArray): List<String> {
        val document = RemoteDocument(documentBytes).document
        val textContext =
            AndroidRemoteContext().apply {
                useCanvas(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
            }
        document.initializeContext(textContext)
        val root = checkNotNull(document.rootLayoutComponent)
        val texts = mutableListOf<String>()
        fun collect(ops: List<Operation>) {
            for (op in ops) {
                if (op is CoreText && !op.isGone) {
                    op.textId?.let { id -> textContext.getText(id)?.let(texts::add) }
                }
                if (op is Component && !op.isGone) collect(op.list)
            }
        }
        collect(root.list)
        return texts
    }
}
