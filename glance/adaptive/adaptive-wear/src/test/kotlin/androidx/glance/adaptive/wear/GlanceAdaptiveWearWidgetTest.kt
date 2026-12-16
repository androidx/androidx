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

package androidx.glance.adaptive.wear

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.glance.adaptive.wear.renderer.WearTemplateRegistry
import androidx.glance.adaptive.wear.renderer.WearWidgetRenderOutput
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.wear.WearWidgetDocument
import androidx.glance.wear.core.ActiveWearWidgetHandle
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WidgetInstanceId
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
@Suppress("RestrictedApi")
class GlanceAdaptiveWearWidgetTest {

    private lateinit var context: Context
    private var renderedTemplate: TrackTemplate? = null
    private var renderedSurface: WearWidgetSurface? = null

    private fun testTrackTemplate(title: String): TrackTemplate = trackTemplate {
        leading { progressRing(progress = 0.5f) }
        primary { text(title) }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WearAdaptiveStore.clearForTesting()
        WearTemplateRegistry.resetForTesting()
        renderedTemplate = null
        renderedSurface = null

        WearTemplateRegistry.registerDefault(
            TrackTemplate::class.java,
            TemplateRenderer { template, surface ->
                renderedTemplate = template
                renderedSurface = surface
                WearWidgetRenderOutput {}
            },
        )
    }

    @Test
    fun provideWidgetData_usesInitialTemplateWhenNoPushStateCached() = runTest {
        val initial = testTrackTemplate("Initial")
        val widget =
            object : GlanceAdaptiveWearWidget() {
                override val widgetName: String = "fitness_widget"
                override val initialTemplate: GlanceAdaptiveTemplate = initial
            }
        val params = createParams(instanceId = 1, widthDp = 180f, heightDp = 110f)

        val data = widget.provideWidgetData(context, params)

        assertThat(data).isInstanceOf(WearWidgetDocument::class.java)
        assertThat(renderedTemplate).isSameInstanceAs(initial)
        assertThat(renderedSurface).isEqualTo(WearWidgetSurface.LARGE)
        assertThat(renderedSurface?.dimensions).isEqualTo(GlanceSurfaceSize(180, 110))
        assertThat(renderedSurface?.containerType).isEqualTo(ContainerInfo.CONTAINER_TYPE_LARGE)
    }

    @Test
    fun provideWidgetData_prioritizesInstanceOverWidgetNameAndProvideTemplate() = runTest {
        val fallback = testTrackTemplate("Fallback")
        val allInstances = testTrackTemplate("AllInstances")
        val targeted = testTrackTemplate("Targeted")
        val subsequentBroadcast = testTrackTemplate("SubsequentBroadcast")
        val widget =
            object : GlanceAdaptiveWearWidget() {
                override val widgetName: String = "fitness_widget"

                override suspend fun provideTemplate(
                    context: Context,
                    params: WearWidgetParams,
                ): GlanceAdaptiveTemplate = fallback
            }
        val instance1 = WidgetInstanceId("carousel", 1)

        // 1. All-instances template pushed -> both instances render it
        WearAdaptiveStore.putWidgetNameTemplate("fitness_widget", allInstances)
        widget.provideWidgetData(context, createParams(instanceId = 1))
        assertThat(renderedTemplate).isSameInstanceAs(allInstances)

        // 2. Targeted template pushed for instance 1 -> instance 1 renders targeted, instance 2
        // renders all-instances template
        WearAdaptiveStore.putInstanceTemplate("fitness_widget", instance1, targeted)
        widget.provideWidgetData(context, createParams(instanceId = 1))
        assertThat(renderedTemplate).isSameInstanceAs(targeted)

        widget.provideWidgetData(context, createParams(instanceId = 2))
        assertThat(renderedTemplate).isSameInstanceAs(allInstances)

        // 3. Subsequent broadcast push clears targeted override so instance 1 renders the new
        // broadcast template
        WearAdaptiveStore.putWidgetNameTemplate("fitness_widget", subsequentBroadcast)
        widget.provideWidgetData(context, createParams(instanceId = 1))
        assertThat(renderedTemplate).isSameInstanceAs(subsequentBroadcast)
    }

    @Test(expected = IllegalStateException::class)
    fun provideWidgetData_neitherInitialTemplateNorProvideTemplateOverridden_throws() = runTest {
        val widget =
            object : GlanceAdaptiveWearWidget() {
                override val widgetName: String = "broken_widget"
            }

        widget.provideWidgetData(context, createParams(instanceId = 1))
    }

    @Test
    fun onRemoved_cleansUpInstanceFromStore() = runTest {
        val widget =
            object : GlanceAdaptiveWearWidget() {
                override val widgetName: String = "fitness_widget"
                override val initialTemplate: GlanceAdaptiveTemplate = testTrackTemplate("Initial")
            }
        val instanceId = WidgetInstanceId("carousel", 42)
        WearAdaptiveStore.putInstanceTemplate(
            "fitness_widget",
            instanceId,
            testTrackTemplate("Pushed"),
        )

        val handle =
            ActiveWearWidgetHandle(
                provider = ComponentName(context, "test.FakeService"),
                instanceId = instanceId,
                containerType = ContainerInfo.CONTAINER_TYPE_SMALL,
            )
        widget.onRemoved(context, handle)

        assertThat(WearAdaptiveStore.getInstanceTemplate("fitness_widget", instanceId)).isNull()
    }

    @Test
    fun provideWidgetData_passesApplicationContextToProvideTemplate() = runTest {
        var observedContext: Context? = null
        val widget =
            object : GlanceAdaptiveWearWidget() {
                override val widgetName: String = "fitness_widget"

                override suspend fun provideTemplate(
                    context: Context,
                    params: WearWidgetParams,
                ): GlanceAdaptiveTemplate {
                    observedContext = context
                    return testTrackTemplate("Fresh")
                }
            }
        val wrappedContext = ContextWrapper(context)

        widget.provideWidgetData(wrappedContext, createParams(instanceId = 1))

        assertThat(observedContext).isSameInstanceAs(context)
    }

    private fun createParams(
        instanceId: Int,
        widthDp: Float = 180f,
        heightDp: Float = 110f,
    ): WearWidgetParams =
        WearWidgetParams(
            instanceId = WidgetInstanceId("carousel", instanceId),
            containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
            widthDp = widthDp,
            heightDp = heightDp,
            horizontalPaddingDp = 8f,
            verticalPaddingDp = 8f,
            cornerRadiusDp = 16f,
        )
}
