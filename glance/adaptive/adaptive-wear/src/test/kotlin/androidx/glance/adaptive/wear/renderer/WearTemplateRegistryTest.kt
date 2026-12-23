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

package androidx.glance.adaptive.wear.renderer

import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.runtime.Composable
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.glance.adaptive.core.selection.ArchetypeSelector
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.list.listTemplate
import androidx.glance.adaptive.core.templates.quickactions.quickActionsTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.wear.core.ContainerInfo
import com.google.common.reflect.ClassPath
import com.google.common.truth.Truth.assertThat
import java.lang.reflect.Modifier
import org.junit.After
import org.junit.Before
import org.junit.Test

@Suppress("RestrictedApi")
class WearTemplateRegistryTest {

    private data class DummyTemplate(val title: String) : GlanceAdaptiveTemplate(templateId = 1)

    private data class OtherTemplate(val label: String) : GlanceAdaptiveTemplate(templateId = 2)

    private enum class DummyArchetype : SelectedLayoutPlan<DummyTemplate> {
        SMALL_PILL,
        LARGE_CARD,
    }

    private val surface = WearWidgetSurface.LARGE

    @Before
    fun setUp() {
        WearTemplateRegistry.resetForTesting()
    }

    @After
    fun tearDown() {
        WearTemplateRegistry.resetForTesting()
    }

    /**
     * Verifies that every top-level, non-abstract [GlanceAdaptiveTemplate] subclass in
     * `androidx.glance.adaptive.core.templates` and its subpackages (nested classes are not
     * scanned) has exactly one built-in registration in [WearTemplateRegistry], and that no
     * registration targets a template outside that set.
     */
    @Test
    fun builtInTemplates_registerEveryCoreTemplateExactlyOnce() {
        val templateClassLoader = GlanceAdaptiveTemplate::class.java.classLoader
        val coreTemplates =
            ClassPath.from(ClassLoader.getSystemClassLoader())
                .getTopLevelClassesRecursive(GlanceAdaptiveTemplate::class.java.`package`!!.name)
                .map { Class.forName(it.name, false, templateClassLoader) }
                .filter {
                    GlanceAdaptiveTemplate::class.java.isAssignableFrom(it) &&
                        !Modifier.isAbstract(it.modifiers)
                }
        val registeredTemplates = WearTemplateRegistry.builtInTemplates.map { it.templateClass }

        assertThat(registeredTemplates).containsExactlyElementsIn(coreTemplates)
    }

    @Test
    fun defaultTemplates_includeTrackTemplate() {
        val template = trackTemplate {
            smallVisual(ProgressRing(progress = 0.75f))
            primary(AdaptiveText("Morning Run"))
            supporting { add(AdaptiveText("5.2 km")) }
        }
        for (targetSurface in WearWidgetSurface.ALL) {
            val output =
                WearTemplateRegistry.render(
                    template,
                    targetSurface.withDimensions(GlanceSurfaceSize(166, 60)),
                )
            assertThat(output.background).isNull()
        }
    }

    @Test
    fun defaultTemplates_includeQuickActionsTemplate() {
        val template = quickActionsTemplate {
            leading { icon(TemplateIcon.fromResource(android.R.drawable.ic_lock_power_off)) }
            primary { text("Start a workout") }
            actions {
                action(TemplateIcon.fromResource(android.R.drawable.ic_lock_power_off), "Run")
                action(TemplateIcon.fromResource(android.R.drawable.ic_lock_power_off), "Walk")
            }
        }
        for (targetSurface in WearWidgetSurface.ALL) {
            val output =
                WearTemplateRegistry.render(
                    template,
                    targetSurface.withDimensions(GlanceSurfaceSize(212, 124)),
                )
            assertThat(output).isInstanceOf(WearWidgetRenderOutput::class.java)
        }
    }

    @Test
    fun defaultTemplates_includeListTemplate() {
        val template = listTemplate {
            title { text("Oct 6, TUE") }
            items {
                item("Widget Weekly Sync") { subtitle("10:30 - 11:30") }
            }
        }
        for (targetSurface in WearWidgetSurface.ALL) {
            val output =
                WearTemplateRegistry.render(
                    template,
                    targetSurface.withDimensions(GlanceSurfaceSize(212, 124)),
                )
            assertThat(output).isInstanceOf(WearWidgetRenderOutput::class.java)
        }
    }

    @Test
    fun registerAndRender_invokesRegisteredRenderer() {
        var observedTemplate: DummyTemplate? = null
        var observedSurface: WearWidgetSurface? = null
        val expectedContent: @RemoteComposable @Composable () -> Unit = {}

        WearTemplateRegistry.registerDefault(
            DummyTemplate::class.java,
            { template, placedSurface ->
                observedTemplate = template
                observedSurface = placedSurface
                WearWidgetRenderOutput(content = expectedContent)
            },
        )

        val dummy = DummyTemplate("Test")
        val placed = surface.withDimensions(dimensions = GlanceSurfaceSize(180, 120))

        val output = WearTemplateRegistry.render(dummy, placed)

        assertThat(observedTemplate).isSameInstanceAs(dummy)
        assertThat(observedSurface).isEqualTo(surface)
        assertThat(observedSurface?.dimensions).isEqualTo(GlanceSurfaceSize(180, 120))
        assertThat(observedSurface?.containerType).isEqualTo(ContainerInfo.CONTAINER_TYPE_LARGE)
        assertThat(output.content).isSameInstanceAs(expectedContent)
        assertThat(output.background).isNull()
        output.toWearWidgetDocument()
    }

    @Test
    fun render_passesSelectedArchetypeToRenderer() {
        var observedArchetype: DummyArchetype? = null
        WearTemplateRegistry.registerDefault(
            DummyTemplate::class.java,
            templateRenderer(
                ArchetypeSelector { _, placedSurface ->
                    if (placedSurface.dimensions.widthDp >= 160) DummyArchetype.LARGE_CARD
                    else DummyArchetype.SMALL_PILL
                },
                WearRemoteComposeTemplateRenderer { _, archetype, _ ->
                    observedArchetype = archetype
                    {}
                },
            ),
        )

        WearTemplateRegistry.render(
            DummyTemplate("Test"),
            surface.withDimensions(GlanceSurfaceSize(190, 120)),
        )

        assertThat(observedArchetype).isEqualTo(DummyArchetype.LARGE_CARD)
    }

    @Test
    fun register_replacesPreviousRenderer() {
        var firstCalls = 0
        var secondCalls = 0

        WearTemplateRegistry.registerDefault(
            DummyTemplate::class.java,
            { _, _ ->
                firstCalls++
                WearWidgetRenderOutput {}
            },
        )
        WearTemplateRegistry.registerDefault(
            DummyTemplate::class.java,
            { _, _ ->
                secondCalls++
                WearWidgetRenderOutput {}
            },
        )

        WearTemplateRegistry.render(
            DummyTemplate("Test"),
            surface.withDimensions(GlanceSurfaceSize(180, 100)),
        )

        assertThat(firstCalls).isEqualTo(0)
        assertThat(secondCalls).isEqualTo(1)
    }

    @Test(expected = IllegalStateException::class)
    fun render_unregistered_throwsException() {
        WearTemplateRegistry.render(
            DummyTemplate("Unregistered"),
            surface.withDimensions(GlanceSurfaceSize(180, 100)),
        )
    }

    @Test
    fun register_defaultWithSurface_overwritesOnlyTargetSurface() {
        val smallContent: @RemoteComposable @Composable () -> Unit = {}
        val defaultContent: @RemoteComposable @Composable () -> Unit = {}

        WearTemplateRegistry.registerDefault(
            DummyTemplate::class.java,
            { _, _ -> WearWidgetRenderOutput(content = defaultContent) },
        )
        WearTemplateRegistry.registerDefault(
            DummyTemplate::class.java,
            { _, _ -> WearWidgetRenderOutput(content = smallContent) },
            surface = WearWidgetSurface.SMALL,
        )

        val largeOutput =
            WearTemplateRegistry.render(
                DummyTemplate("Test"),
                WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(180, 100)),
            )
        val smallOutput =
            WearTemplateRegistry.render(
                DummyTemplate("Test"),
                WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(140, 80)),
            )

        assertThat(largeOutput.content).isSameInstanceAs(defaultContent)
        assertThat(smallOutput.content).isSameInstanceAs(smallContent)
    }

    @Test
    fun register_byWidgetName_overridesOnlyTargetWidgetTemplateAndSurface() {
        val defaultContent: @RemoteComposable @Composable () -> Unit = {}
        val overrideContent: @RemoteComposable @Composable () -> Unit = {}
        val otherContent: @RemoteComposable @Composable () -> Unit = {}

        WearTemplateRegistry.registerDefault(
            DummyTemplate::class.java,
            { _, _ -> WearWidgetRenderOutput(content = defaultContent) },
        )
        WearTemplateRegistry.registerDefault(
            OtherTemplate::class.java,
            { _, _ -> WearWidgetRenderOutput(content = otherContent) },
        )
        WearTemplateRegistry.register(
            widgetName = "custom_widget",
            templateClass = DummyTemplate::class.java,
            renderer = { _, _ -> WearWidgetRenderOutput(content = overrideContent) },
            surface = WearWidgetSurface.LARGE,
        )

        val customLargeOutput =
            WearTemplateRegistry.render(
                DummyTemplate("Test"),
                WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(180, 100)),
                widgetName = "custom_widget",
            )
        val customSmallOutput =
            WearTemplateRegistry.render(
                DummyTemplate("Test"),
                WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(140, 80)),
                widgetName = "custom_widget",
            )
        val defaultWidgetOutput =
            WearTemplateRegistry.render(
                DummyTemplate("Test"),
                WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(180, 100)),
                widgetName = "other_widget",
            )
        val otherTemplateOnCustomWidgetOutput =
            WearTemplateRegistry.render(
                OtherTemplate("Other"),
                WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(180, 100)),
                widgetName = "custom_widget",
            )

        assertThat(customLargeOutput.content).isSameInstanceAs(overrideContent)
        assertThat(customSmallOutput.content).isSameInstanceAs(defaultContent)
        assertThat(defaultWidgetOutput.content).isSameInstanceAs(defaultContent)
        assertThat(otherTemplateOnCustomWidgetOutput.content).isSameInstanceAs(otherContent)
    }
}
