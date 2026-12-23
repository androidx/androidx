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

package androidx.glance.adaptive.wear.templates.track

import android.content.Context
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.DrawArc
import androidx.compose.remote.core.operations.layout.CanvasOperations
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.capture.toCoreProfile
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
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
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
@Suppress("RestrictedApi", "RestrictedApiAndroidX")
class WearTrackTemplateRendererTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val template = trackTemplate {
        smallVisual(
            ProgressRing(progress = 0.78f, icon = AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH))
        )
        primary(AdaptiveText("11,056"))
        secondary(AdaptiveText("Steps"))
        supporting {
            add(AdaptiveText("55%"))
            add(AdaptiveText("10K goal"))
            add(AdaptiveStatusTag("Z2"))
        }
    }

    private val renderer = templateRenderer(WearTrackSizeSelector, WearTrackTemplateRenderer)

    @Test
    fun render_returnsWearWidgetRenderResultWithoutComposing() {
        val surface = WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(212, 64))
        val output =
            WearTrackTemplateRenderer.render(
                template,
                WearTrackSizeSelector.select(template, surface),
                surface,
            )

        assertThat(output).isInstanceOf(WearWidgetRenderResult::class.java)
        assertThat(output.background).isNull()
    }

    @Test
    fun render_smallSurface_emitsRingPrimaryAndCaptionWithoutSupporting() = runTest {
        val surface = WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(212, 64))
        val document = captureWearDocument(template, surface)

        assertThat(document.mTextData.values).contains("11,056")
        assertThat(document.mTextData.values).contains("Steps")
        assertThat(document.mTextData.values).doesNotContain("55% \u00B7 10K goal")
        assertThat(document.collectOperations().filterIsInstance<DrawArc>()).isNotEmpty()
    }

    @Test
    fun render_largeSurfaceWithSupporting_emitsRingPrimaryAndJoinedSupportingWithoutCaption() =
        runTest {
            val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))
            val document = captureWearDocument(template, surface)

            assertThat(document.mTextData.values).contains("11,056")
            assertThat(document.mTextData.values).contains("55% \u00B7 10K goal")
            assertThat(document.mTextData.values).doesNotContain("Steps")
            assertThat(document.mTextData.values).doesNotContain("Z2")
            assertThat(document.collectOperations().filterIsInstance<DrawArc>()).isNotEmpty()
        }

    @Test
    fun render_largeSurfaceWithoutSupporting_fallsBackToCaption() = runTest {
        val noSupportingTemplate = trackTemplate {
            smallVisual(ProgressRing(progress = 0.5f))
            primary(AdaptiveText("11,056"))
            secondary(AdaptiveText("Steps"))
        }
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))
        val document = captureWearDocument(noSupportingTemplate, surface)

        assertThat(document.mTextData.values).contains("11,056")
        assertThat(document.mTextData.values).contains("Steps")
        assertThat(document.collectOperations().filterIsInstance<DrawArc>()).isNotEmpty()
    }

    @Test
    fun render_iconWithoutSecondaryOrSupporting_capturesWithoutProgressArc() = runTest {
        val iconTemplate = trackTemplate {
            smallVisual(AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH))
            primary(AdaptiveText("11,056"))
            heroVisual(BarChart(listOf(ChartBar(0.6f), ChartBar(0.9f))))
        }
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(166, 96))
        val document = captureWearDocument(iconTemplate, surface)

        assertThat(document.mTextData.values).contains("11,056")
        assertThat(document.collectOperations().filterIsInstance<DrawArc>()).isEmpty()
    }

    @Test
    fun render_withLeadingIcon_capturesWithoutProgressArc() = runTest {
        val iconTemplate = trackTemplate {
            smallVisual(AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH))
            primary(AdaptiveText("11,056"))
            heroVisual(BarChart(listOf(ChartBar(0.5f / 0.8f), ChartBar(1f))))
        }
        val surface = WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(195, 64))
        val document = captureWearDocument(iconTemplate, surface)

        assertThat(document.mTextData.values).contains("11,056")
        assertThat(document.collectOperations().filterIsInstance<DrawArc>()).isEmpty()
    }

    @Test
    fun formatSupportingText_joinsUpToMaxItemsAndSkipsUnsupportedBlocks() {
        val items =
            listOf(
                AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH),
                AdaptiveText("55%"),
                AdaptiveStatusTag("Z2"),
                AdaptiveText("3,118 to go"),
            )

        assertThat(formatSupportingText(items, maxItems = 2)).isEqualTo("55% \u00B7 Z2")
        assertThat(formatSupportingText(items, maxItems = 1)).isEqualTo("55%")
        assertThat(formatSupportingText(items, maxItems = 0)).isNull()
        assertThat(formatSupportingText(emptyList(), maxItems = 2)).isNull()
        assertThat(
                formatSupportingText(
                    listOf(AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)),
                    maxItems = 2,
                )
            )
            .isNull()
    }

    private suspend fun captureWearDocument(
        template: TrackTemplate,
        surface: WearWidgetSurface,
    ): CoreDocument {
        val output = renderer(template, surface)
        val wearProfile = GlanceWearProfiles.wearWidgets
        val captured =
            captureSingleRemoteDocument(
                context = context,
                profile = wearProfile,
                content = output.content,
            )
        assertThat(captured.bytes).isNotEmpty()
        val coreProfile = wearProfile.toCoreProfile()
        return CoreDocument().apply {
            val buffer = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(captured.bytes))
            buffer.setVersion(
                coreProfile.apiLevel,
                coreProfile.operationsProfiles,
                coreProfile.supportedOperations,
            )
            initFromBuffer(buffer)
        }
    }

    private fun CoreDocument.collectOperations(): List<Operation> {
        val root = checkNotNull(rootLayoutComponent)
        val result = mutableListOf<Operation>()
        fun collect(ops: List<Operation>) {
            for (op in ops) {
                result.add(op)
                if (op is Container) {
                    collect(op.list)
                } else if (op is Component) {
                    collect(op.list)
                } else if (op is CanvasOperations) {
                    collect(op.list)
                }
            }
        }
        collect(root.list)
        return result
    }

    private companion object {
        const val TEST_VECTOR_GLYPH: Int = android.R.drawable.ic_lock_power_off
    }
}
