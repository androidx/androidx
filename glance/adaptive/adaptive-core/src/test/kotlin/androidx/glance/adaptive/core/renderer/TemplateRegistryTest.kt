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

package androidx.glance.adaptive.core.renderer

import androidx.glance.adaptive.core.selection.ArchetypeSelector
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.selection.TestSurface
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class TemplateRegistryTest {

    private class TestTemplate(val title: String) : GlanceAdaptiveTemplate(templateId = 1)

    private class BuiltInTemplate(val value: String) : GlanceAdaptiveTemplate(templateId = 2)

    private class SecondBuiltInTemplate(val label: String) : GlanceAdaptiveTemplate(templateId = 3)

    private class OtherTemplate : GlanceAdaptiveTemplate(templateId = 4)

    private abstract class AbstractTestTemplate : GlanceAdaptiveTemplate(templateId = 5)

    private val home = TestSurface("home")
    private val lock = TestSurface("lock")

    private val defaultRenderers =
        listOf(
            defaultRenderer<BuiltInTemplate, TestSurface, String> { template, placedSurface ->
                "builtIn(${placedSurface.tag}):${template.value}"
            },
            defaultRenderer<SecondBuiltInTemplate, TestSurface, String> { template, placedSurface ->
                "secondBuiltIn(${placedSurface.tag}):${template.label}"
            },
        )

    private val registry = TemplateRegistry(listOf(home, lock), defaultRenderers)

    private enum class WidthPlan(val label: String) : SelectedLayoutPlan<TestTemplate> {
        NARROW("narrow"),
        WIDE("wide"),
    }

    private val widthSelector =
        ArchetypeSelector<TestTemplate, TestSurface, WidthPlan> { _, surface ->
            if (surface.dimensions.widthDp >= 200) WidthPlan.WIDE else WidthPlan.NARROW
        }

    private fun renderer(label: String) =
        templateRenderer(
            widthSelector,
            ArchetypeRenderer<TestTemplate, TestSurface, WidthPlan, String> {
                template,
                archetype,
                surface ->
                "$label:${template.title}:${archetype.label}:${surface.tag}"
            },
        )

    @Test
    fun render_usesTheRegisteredRenderer() {
        registry.registerDefault(TestTemplate::class.java, renderer("default"))

        assertThat(
                registry.render(
                    TestTemplate("Run"),
                    TestSurface("home", GlanceSurfaceSize(300, 100)),
                )
            )
            .isEqualTo("default:Run:wide:home")
        assertThat(
                registry.render(
                    TestTemplate("Run"),
                    TestSurface("lock", GlanceSurfaceSize(120, 50)),
                )
            )
            .isEqualTo("default:Run:narrow:lock")
    }

    @Test
    fun registerDefault_withSurface_replacesOnlyThatSurface() {
        registry.registerDefault(TestTemplate::class.java, renderer("all"))
        registry.registerDefault(TestTemplate::class.java, renderer("lock"), lock)

        assertThat(registry.render(TestTemplate("Run"), home)).startsWith("all:")
        assertThat(registry.render(TestTemplate("Run"), lock)).startsWith("lock:")
    }

    @Test
    fun registerDefault_lastRegistrationWins() {
        registry.registerDefault(TestTemplate::class.java, renderer("first"))
        registry.registerDefault(TestTemplate::class.java, renderer("second"))

        assertThat(registry.render(TestTemplate("Run"), home)).startsWith("second:")
    }

    @Test
    fun registerOverride_takesPrecedenceOnlyForItsWidgetAndSurface() {
        registry.registerDefault(TestTemplate::class.java, renderer("default"))
        registry.registerOverride(
            "custom",
            TestTemplate::class.java,
            renderer("custom"),
            lock,
        )

        assertThat(registry.render(TestTemplate("Run"), lock, widgetName = "custom"))
            .startsWith("custom:")
        assertThat(registry.render(TestTemplate("Run"), home, widgetName = "custom"))
            .startsWith("default:")
        assertThat(registry.render(TestTemplate("Run"), lock, widgetName = "other"))
            .startsWith("default:")
        assertThat(registry.render(TestTemplate("Run"), lock)).startsWith("default:")
    }

    @Test
    fun render_placedSurface_findsEntriesOfItsSurfaceConstant() {
        registry.registerDefault(TestTemplate::class.java, renderer("lock"), lock)

        assertThat(
                registry.render(
                    TestTemplate("Run"),
                    TestSurface("lock", GlanceSurfaceSize(300, 100)),
                )
            )
            .isEqualTo("lock:Run:wide:lock")
    }

    @Test
    fun render_unregisteredTemplate_throwsIllegalStateException() {
        assertThrows(IllegalStateException::class.java) { registry.render(OtherTemplate(), home) }
    }

    @Test
    fun builtInDefaults_coverEveryRegisteredDefaultOnEverySurface() {
        val first = BuiltInTemplate("Steps")
        val second = SecondBuiltInTemplate("Run")

        for (surface in listOf(home, lock)) {
            assertThat(registry.render(first, surface)).isEqualTo("builtIn(${surface.tag}):Steps")
            assertThat(registry.render(second, surface))
                .isEqualTo("secondBuiltIn(${surface.tag}):Run")
        }
    }

    @Test
    fun resetForTesting_clearsTestEntriesAndRestoresBuiltInDefaults() {
        registry.registerDefault(TestTemplate::class.java, renderer("default"))
        registry.registerDefault(
            BuiltInTemplate::class.java,
            { template, _ -> "overwrittenDefault:${template.value}" },
        )
        registry.registerOverride(
            "custom",
            BuiltInTemplate::class.java,
            { template, _ -> "override:${template.value}" },
        )

        registry.resetForTesting()

        assertThrows(IllegalStateException::class.java) {
            registry.render(TestTemplate("Run"), home)
        }
        assertThat(registry.render(BuiltInTemplate("Steps"), home)).isEqualTo("builtIn(home):Steps")
        assertThat(registry.render(BuiltInTemplate("Steps"), home, widgetName = "custom"))
            .isEqualTo("builtIn(home):Steps")
    }

    @Test
    fun constructor_copiesSurfacesAndDefaultRenderersDefensively() {
        val mutableSurfaces = mutableListOf(home)
        val mutableDefaults = defaultRenderers.toMutableList()
        val isolated = TemplateRegistry(mutableSurfaces, mutableDefaults)
        mutableSurfaces.clear()
        mutableDefaults.clear()

        isolated.registerDefault(TestTemplate::class.java, renderer("default"))
        assertThat(isolated.render(TestTemplate("Run"), home)).startsWith("default:")

        isolated.resetForTesting()
        assertThat(isolated.render(BuiltInTemplate("Steps"), home)).isEqualTo("builtIn(home):Steps")
    }

    @Test
    fun constructor_duplicateDefaultRenderers_throwsIllegalArgumentException() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                TemplateRegistry(
                    listOf(home, lock),
                    listOf(
                        defaultRenderer<BuiltInTemplate, TestSurface, String> { _, _ -> "first" },
                        defaultRenderer<BuiltInTemplate, TestSurface, String> { _, _ -> "second" },
                    ),
                )
            }

        assertThat(error).hasMessageThat().contains(BuiltInTemplate::class.java.name)
    }

    @Test
    fun defaultRenderer_baseTemplateClass_throwsIllegalArgumentException() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                defaultRenderer<GlanceAdaptiveTemplate, TestSurface, String> { _, _ -> "base" }
            }

        assertThat(error).hasMessageThat().contains(GlanceAdaptiveTemplate::class.java.name)
    }

    @Test
    fun registerDefault_baseTemplateClass_throwsIllegalArgumentException() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                registry.registerDefault(
                    GlanceAdaptiveTemplate::class.java,
                    { _, _ -> "base" },
                )
            }

        assertThat(error).hasMessageThat().contains(GlanceAdaptiveTemplate::class.java.name)
    }

    @Test
    fun registerOverride_baseTemplateClass_throwsIllegalArgumentException() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                registry.registerOverride(
                    "custom",
                    GlanceAdaptiveTemplate::class.java,
                    { _, _ -> "base" },
                )
            }

        assertThat(error).hasMessageThat().contains(GlanceAdaptiveTemplate::class.java.name)
    }

    @Test
    fun registrationAndRemoval_acceptAbstractTemplateSubclass() {
        // R8 full mode marks uninstantiated concrete template classes ACC_ABSTRACT, so
        // registration and override APIs must accept template subclasses with the abstract flag.
        val registration =
            defaultRenderer<AbstractTestTemplate, TestSurface, String> { _, _ -> "r8-abstract" }
        val r8Registry = TemplateRegistry(listOf(home, lock), listOf(registration))
        r8Registry.registerDefault(
            AbstractTestTemplate::class.java,
            { _, _ -> "r8-default" },
            home,
        )
        r8Registry.registerOverride(
            "custom",
            AbstractTestTemplate::class.java,
            { _, _ -> "r8-override" },
            lock,
        )

        assertThat(r8Registry.hasOverride("custom", AbstractTestTemplate::class.java, lock))
            .isTrue()

        r8Registry.removeOverride("custom", AbstractTestTemplate::class.java, lock)

        assertThat(r8Registry.hasOverride("custom", AbstractTestTemplate::class.java, lock))
            .isFalse()
    }

    @Test
    fun registerOverride_blankWidgetName_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            registry.registerOverride("", TestTemplate::class.java, renderer("custom"), home)
        }
        assertThrows(IllegalArgumentException::class.java) {
            registry.registerOverride("   ", TestTemplate::class.java, renderer("custom"), home)
        }
    }

    @Test
    fun removeOverride_restoresDefaultOnlyForTargetWidgetAndSurface() {
        registry.registerDefault(TestTemplate::class.java, renderer("default"))
        registry.registerOverride("custom", TestTemplate::class.java, renderer("custom-lock"), lock)
        registry.registerOverride("custom", TestTemplate::class.java, renderer("custom-home"), home)
        registry.registerOverride("other", TestTemplate::class.java, renderer("other-lock"), lock)

        registry.removeOverride("custom", TestTemplate::class.java, lock)

        assertThat(registry.render(TestTemplate("Run"), lock, widgetName = "custom"))
            .startsWith("default:")
        assertThat(registry.render(TestTemplate("Run"), home, widgetName = "custom"))
            .startsWith("custom-home:")
        assertThat(registry.render(TestTemplate("Run"), lock, widgetName = "other"))
            .startsWith("other-lock:")
    }

    @Test
    fun removeOverride_withNullSurface_removesAllSurfacesForWidget() {
        registry.registerDefault(TestTemplate::class.java, renderer("default"))
        registry.registerOverride("custom", TestTemplate::class.java, renderer("custom"))

        registry.removeOverride("custom", TestTemplate::class.java)

        assertThat(registry.render(TestTemplate("Run"), home, widgetName = "custom"))
            .startsWith("default:")
        assertThat(registry.render(TestTemplate("Run"), lock, widgetName = "custom"))
            .startsWith("default:")
    }

    @Test
    fun removeOverride_whenNotRegistered_isNoOp() {
        registry.registerDefault(TestTemplate::class.java, renderer("default"))

        registry.removeOverride("missing", TestTemplate::class.java, home)

        assertThat(registry.render(TestTemplate("Run"), home, widgetName = "missing"))
            .startsWith("default:")
    }

    @Test
    fun removeOverride_blankWidgetNameOrBaseTemplateClass_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            registry.removeOverride("", TestTemplate::class.java, home)
        }
        assertThrows(IllegalArgumentException::class.java) {
            registry.removeOverride("   ", TestTemplate::class.java, home)
        }
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                registry.removeOverride("custom", GlanceAdaptiveTemplate::class.java, home)
            }
        assertThat(error).hasMessageThat().contains(GlanceAdaptiveTemplate::class.java.name)
    }

    @Test
    fun hasOverride_reflectsRegisteredAndRemovedOverrides() {
        assertThat(registry.hasOverride("custom", TestTemplate::class.java, lock)).isFalse()

        registry.registerOverride("custom", TestTemplate::class.java, renderer("custom"), lock)

        assertThat(registry.hasOverride("custom", TestTemplate::class.java, lock)).isTrue()
        assertThat(
                registry.hasOverride(
                    "custom",
                    TestTemplate::class.java,
                    TestSurface("lock", GlanceSurfaceSize(200, 100)),
                )
            )
            .isTrue()
        assertThat(registry.hasOverride("custom", TestTemplate::class.java, home)).isFalse()
        assertThat(registry.hasOverride("other", TestTemplate::class.java, lock)).isFalse()
        assertThat(registry.hasOverride("custom", OtherTemplate::class.java, lock)).isFalse()

        registry.removeOverride("custom", TestTemplate::class.java, lock)

        assertThat(registry.hasOverride("custom", TestTemplate::class.java, lock)).isFalse()
    }
}
