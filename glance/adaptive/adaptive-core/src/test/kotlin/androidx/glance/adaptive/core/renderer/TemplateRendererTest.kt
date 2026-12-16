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

import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.TestSurface
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TemplateRendererTest {

    private class TestTemplate(val title: String) : GlanceAdaptiveTemplate(templateId = 1)

    private class FakeRenderResult(val value: String) : TemplateRenderResult()

    private val testSurface = TestSurface("test_surface", GlanceSurfaceSize(200, 100))

    @Test
    fun render_receivesTemplateAndSurface() {
        var observedTemplate: TestTemplate? = null
        var observedSurface: GlanceSurface? = null
        val expected = FakeRenderResult("ok")

        val renderer =
            TemplateRenderer<TestTemplate> { template, surface ->
                observedTemplate = template
                observedSurface = surface
                expected
            }

        val template = TestTemplate("Morning Run")
        val result = renderer.render(template, testSurface)

        assertThat(observedTemplate).isSameInstanceAs(template)
        assertThat(observedSurface).isSameInstanceAs(testSurface)
        assertThat(result).isSameInstanceAs(expected)
    }

    @Test
    fun render_returnsSurfaceRenderResultSubclass() {
        val renderer =
            TemplateRenderer<TestTemplate> { template, surface ->
                FakeRenderResult("${template.title}@${surface.tag}")
            }

        val result = renderer.render(TestTemplate("Morning Run"), testSurface)

        assertThat((result as FakeRenderResult).value).isEqualTo("Morning Run@test_surface")
    }

    @Test
    fun render_templateTypeIsContravariant() {
        val renderer: TemplateRenderer<GlanceAdaptiveTemplate> = TemplateRenderer { _, surface ->
            FakeRenderResult(surface.tag)
        }

        // Compiles only because T is declared `in`.
        val narrowed: TemplateRenderer<TestTemplate> = renderer

        val result = narrowed.render(TestTemplate("Morning Run"), testSurface)
        assertThat((result as FakeRenderResult).value).isEqualTo("test_surface")
    }
}
