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

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.runtime.Composable
import androidx.glance.adaptive.core.renderer.TemplateRenderResult
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.wear.renderer.WearTemplateRegistry
import androidx.glance.adaptive.wear.renderer.WearWidgetRenderResult
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
@Suppress("RestrictedApi")
class GlanceAdaptiveWearWidgetManagerTest {

    private class TestTemplate : GlanceAdaptiveTemplate(templateId = 1)

    private abstract class AbstractTestTemplate : GlanceAdaptiveTemplate(templateId = 2)

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WearTemplateRegistry.resetForTesting()
    }

    @After
    fun tearDown() {
        WearTemplateRegistry.resetForTesting()
    }

    @Test
    fun registerRenderer_withWearDelegate_overridesRendererForWidget() {
        val expectedContent: @RemoteComposable @Composable () -> Unit = {}
        val manager = GlanceAdaptiveWidgetManager(context)

        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
            renderer = { _, _ -> WearWidgetRenderResult(content = expectedContent) },
        )

        val output =
            WearTemplateRegistry.render(
                TestTemplate(),
                WearWidgetSurface.LARGE,
                widgetName = "track_widget",
            )
        assertThat(output.content).isSameInstanceAs(expectedContent)

        // Other widgets and surfaces are left to the defaults, and TestTemplate has none.
        assertThrows(IllegalStateException::class.java) {
            WearTemplateRegistry.render(
                TestTemplate(),
                WearWidgetSurface.LARGE,
                widgetName = "other_widget",
            )
        }
        assertThrows(IllegalStateException::class.java) {
            WearTemplateRegistry.render(
                TestTemplate(),
                WearWidgetSurface.SMALL,
                widgetName = "track_widget",
            )
        }
    }

    @Test
    fun registerRenderer_withNonWearSurface_throwsIllegalArgumentException() {
        val expectedContent: @RemoteComposable @Composable () -> Unit = {}
        val manager = GlanceAdaptiveWidgetManager(context)
        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
            renderer = { _, _ -> WearWidgetRenderResult(content = expectedContent) },
        )

        assertThrows(IllegalArgumentException::class.java) {
            manager.registerRenderer<TestTemplate>(
                widgetName = "track_widget",
                surface = GlanceSurface.fromTag("other_surface"),
                renderer = { _, _ -> error("Never rendered") },
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.registerRenderer<TestTemplate>(
                widgetName = "track_widget",
                surface = GlanceSurface.fromTag(WearWidgetSurface.LARGE.tag),
                renderer = { _, _ -> error("Never rendered") },
            )
        }
        val rendered =
            WearTemplateRegistry.render(
                TestTemplate(),
                WearWidgetSurface.LARGE,
                widgetName = "track_widget",
            )
        assertThat(rendered.content).isSameInstanceAs(expectedContent)
    }

    @Test
    fun registerRenderer_forwardsTemplateAndSurface_andReplacesPreviousOverride() {
        val firstContent: @RemoteComposable @Composable () -> Unit = {}
        val secondContent: @RemoteComposable @Composable () -> Unit = {}
        val manager = GlanceAdaptiveWidgetManager(context)
        var observedTemplate: GlanceAdaptiveTemplate? = null
        var observedSurface: GlanceSurface? = null

        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
            renderer = { _, _ -> WearWidgetRenderResult(content = firstContent) },
        )
        val sharedRenderer =
            TemplateRenderer<GlanceAdaptiveTemplate> { template, surface ->
                observedTemplate = template
                observedSurface = surface
                WearWidgetRenderResult(content = secondContent)
            }
        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
            renderer = sharedRenderer,
        )

        val template = TestTemplate()
        val placedSurface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))
        val output =
            WearTemplateRegistry.render(template, placedSurface, widgetName = "track_widget")

        assertThat(observedTemplate).isSameInstanceAs(template)
        assertThat(observedSurface).isSameInstanceAs(placedSurface)
        assertThat(output.content).isSameInstanceAs(secondContent)
    }

    @Test
    fun registerRenderer_returningNonWearResult_throwsIllegalArgumentExceptionOnRender() {
        val manager = GlanceAdaptiveWidgetManager(context)
        val foreignResult = object : TemplateRenderResult() {}

        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
            renderer = { _, _ -> foreignResult },
        )

        assertThrows(IllegalArgumentException::class.java) {
            WearTemplateRegistry.render(
                TestTemplate(),
                WearWidgetSurface.LARGE,
                widgetName = "track_widget",
            )
        }
    }

    @Test
    fun registerRenderer_withBaseTemplateType_throwsIllegalArgumentException() {
        val manager = GlanceAdaptiveWidgetManager(context)

        assertThrows(IllegalArgumentException::class.java) {
            manager.registerRenderer(
                widgetName = "track_widget",
                surface = WearWidgetSurface.LARGE,
                renderer =
                    TemplateRenderer { _: GlanceAdaptiveTemplate, _ -> error("Never rendered") },
            )
        }
    }

    @Test
    fun registerAndUnregisterRenderer_withAbstractTemplateSubclass_succeeds() {
        // R8 full mode marks uninstantiated concrete template classes ACC_ABSTRACT, so
        // registerRenderer and unregisterRenderer must accept abstract template subclasses.
        val manager = GlanceAdaptiveWidgetManager(context)

        manager.registerRenderer<AbstractTestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
            renderer = TemplateRenderer { _, _ -> error("Never rendered") },
        )

        assertThat(
                WearTemplateRegistry.hasOverride(
                    "track_widget",
                    AbstractTestTemplate::class.java,
                    WearWidgetSurface.LARGE,
                )
            )
            .isTrue()

        manager.unregisterRenderer<AbstractTestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
        )

        assertThat(
                WearTemplateRegistry.hasOverride(
                    "track_widget",
                    AbstractTestTemplate::class.java,
                    WearWidgetSurface.LARGE,
                )
            )
            .isFalse()
    }

    @Test
    fun registerRenderer_withBlankWidgetName_throwsIllegalArgumentException() {
        val manager = GlanceAdaptiveWidgetManager(context)

        assertThrows(IllegalArgumentException::class.java) {
            manager.registerRenderer(
                widgetName = "",
                surface = WearWidgetSurface.LARGE,
                renderer = TemplateRenderer { _: TestTemplate, _ -> error("Never rendered") },
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.registerRenderer(
                widgetName = "   ",
                surface = WearWidgetSurface.LARGE,
                renderer = TemplateRenderer { _: TestTemplate, _ -> error("Never rendered") },
            )
        }
    }

    @Test
    fun unregisterRenderer_restoresDefaultOnlyForTargetWidgetAndSurface() {
        val defaultContent: @RemoteComposable @Composable () -> Unit = {}
        val customContent: @RemoteComposable @Composable () -> Unit = {}
        WearTemplateRegistry.registerDefault(
            TestTemplate::class.java,
            { _, _ -> WearWidgetRenderResult(content = defaultContent) },
        )
        val manager = GlanceAdaptiveWidgetManager(context)
        val customRenderer =
            TemplateRenderer<TestTemplate> { _, _ ->
                WearWidgetRenderResult(content = customContent)
            }
        manager.registerRenderer("track_widget", WearWidgetSurface.LARGE, customRenderer)
        manager.registerRenderer("track_widget", WearWidgetSurface.SMALL, customRenderer)
        manager.registerRenderer("other_widget", WearWidgetSurface.LARGE, customRenderer)

        manager.unregisterRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
        )

        val restoredLarge =
            WearTemplateRegistry.render(
                TestTemplate(),
                WearWidgetSurface.LARGE,
                widgetName = "track_widget",
            )
        val keptSmall =
            WearTemplateRegistry.render(
                TestTemplate(),
                WearWidgetSurface.SMALL,
                widgetName = "track_widget",
            )
        val keptOtherWidget =
            WearTemplateRegistry.render(
                TestTemplate(),
                WearWidgetSurface.LARGE,
                widgetName = "other_widget",
            )
        assertThat(restoredLarge.content).isSameInstanceAs(defaultContent)
        assertThat(keptSmall.content).isSameInstanceAs(customContent)
        assertThat(keptOtherWidget.content).isSameInstanceAs(customContent)
    }

    @Test
    fun unregisterRenderer_whenNotRegistered_isNoOp() {
        val manager = GlanceAdaptiveWidgetManager(context)

        manager.unregisterRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
        )
    }

    @Test
    fun unregisterRenderer_withNonWearSurface_throwsIllegalArgumentException() {
        val manager = GlanceAdaptiveWidgetManager(context)
        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = WearWidgetSurface.LARGE,
            renderer = { _, _ -> error("Never rendered") },
        )

        assertThrows(IllegalArgumentException::class.java) {
            manager.unregisterRenderer<TestTemplate>(
                widgetName = "track_widget",
                surface = GlanceSurface.fromTag("other_surface"),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.unregisterRenderer<TestTemplate>(
                widgetName = "track_widget",
                surface = GlanceSurface.fromTag(WearWidgetSurface.LARGE.tag),
            )
        }
        assertThat(
                WearTemplateRegistry.hasOverride(
                    "track_widget",
                    TestTemplate::class.java,
                    WearWidgetSurface.LARGE,
                )
            )
            .isTrue()
    }

    @Test
    fun unregisterRenderer_withBaseTemplateType_throwsIllegalArgumentException() {
        val manager = GlanceAdaptiveWidgetManager(context)

        assertThrows(IllegalArgumentException::class.java) {
            manager.unregisterRenderer<GlanceAdaptiveTemplate>(
                widgetName = "track_widget",
                surface = WearWidgetSurface.LARGE,
            )
        }
    }

    @Test
    fun unregisterRenderer_withBlankWidgetName_throwsIllegalArgumentException() {
        val manager = GlanceAdaptiveWidgetManager(context)

        assertThrows(IllegalArgumentException::class.java) {
            manager.unregisterRenderer<TestTemplate>(
                widgetName = "",
                surface = WearWidgetSurface.LARGE,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.unregisterRenderer<TestTemplate>(
                widgetName = "   ",
                surface = WearWidgetSurface.LARGE,
            )
        }
    }

    @Test
    fun glanceAdaptiveWidgetManager_unwrapsApplicationContext() {
        val activityLikeContext =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = context
            }

        val manager = GlanceAdaptiveWidgetManager(activityLikeContext)
        val delegate = manager.delegate as WearWidgetDelegate

        assertThat(delegate.context).isSameInstanceAs(context)
    }

    @Test
    fun glanceAdaptiveWidgetManager_whenApplicationContextIsNull_usesProvidedContext() {
        val nullAppContextWrapper =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context? = null
            }

        val manager = GlanceAdaptiveWidgetManager(nullAppContextWrapper)
        val delegate = manager.delegate as WearWidgetDelegate

        assertThat(delegate.context).isSameInstanceAs(nullAppContextWrapper)
    }

    @Test
    fun wearWidgetDelegate_unwrapsApplicationContext() {
        val activityLikeContext =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = context
            }

        val delegate = WearWidgetDelegate(activityLikeContext)

        assertThat(delegate.context).isSameInstanceAs(context)
    }
}
