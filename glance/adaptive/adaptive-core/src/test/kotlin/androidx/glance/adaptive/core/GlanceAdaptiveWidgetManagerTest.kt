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

package androidx.glance.adaptive.core

import androidx.glance.adaptive.core.renderer.TemplateRenderResult
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.selection.TestSurface
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class GlanceAdaptiveWidgetManagerTest {

    private class TestTemplate : GlanceAdaptiveTemplate(templateId = 1)

    private class FakeWidgetDelegate : GlanceAdaptiveWidgetDelegate {
        var lastWidgetName: String? = null
        var lastWidgetIds: Set<String>? = null
        var lastData: GlanceAdaptiveTemplate? = null
        var lastActiveInstancesWidgetName: String? = null
        var activeInstances: List<WidgetInstanceInfo> = emptyList()
        var lastRegisteredWidgetName: String? = null
        var lastRegisteredSurface: GlanceSurface? = null
        var lastRegisteredClass: Class<out GlanceAdaptiveTemplate>? = null
        var lastRegisteredRenderer: TemplateRenderer<*>? = null
        var lastUnregisteredWidgetName: String? = null
        var lastUnregisteredSurface: GlanceSurface? = null
        var lastUnregisteredClass: Class<out GlanceAdaptiveTemplate>? = null

        override suspend fun pushUpdate(
            widgetName: String,
            currentData: GlanceAdaptiveTemplate,
            widgetIds: Set<String>?,
        ) {
            lastWidgetName = widgetName
            lastWidgetIds = widgetIds
            lastData = currentData
        }

        override suspend fun getActiveInstances(widgetName: String): List<WidgetInstanceInfo> {
            lastActiveInstancesWidgetName = widgetName
            return activeInstances
        }

        override fun <T : GlanceAdaptiveTemplate> registerRenderer(
            widgetName: String,
            surface: GlanceSurface,
            templateClass: Class<T>,
            renderer: TemplateRenderer<T>,
        ) {
            lastRegisteredWidgetName = widgetName
            lastRegisteredSurface = surface
            lastRegisteredClass = templateClass
            lastRegisteredRenderer = renderer
        }

        override fun <T : GlanceAdaptiveTemplate> unregisterRenderer(
            widgetName: String,
            surface: GlanceSurface,
            templateClass: Class<T>,
        ) {
            lastUnregisteredWidgetName = widgetName
            lastUnregisteredSurface = surface
            lastUnregisteredClass = templateClass
        }
    }

    @Test
    fun pushUpdate_broadcast_delegatesToDelegate() = runTest {
        val fakeDelegate = FakeWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(fakeDelegate)
        val testTemplate = TestTemplate()

        manager.pushUpdate(widgetName = "test_widget", currentData = testTemplate)

        assertThat(fakeDelegate.lastWidgetName).isEqualTo("test_widget")
        assertThat(fakeDelegate.lastWidgetIds).isNull()
        assertThat(fakeDelegate.lastData).isSameInstanceAs(testTemplate)
    }

    @Test
    fun pushUpdate_withWidgetIds_delegatesToDelegate() = runTest {
        val fakeDelegate = FakeWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(fakeDelegate)
        val testTemplate = TestTemplate()

        manager.pushUpdate(
            widgetName = "test_widget",
            widgetIds = setOf("widget_123", "widget_456"),
            currentData = testTemplate,
        )

        assertThat(fakeDelegate.lastWidgetName).isEqualTo("test_widget")
        assertThat(fakeDelegate.lastWidgetIds).containsExactly("widget_123", "widget_456")
        assertThat(fakeDelegate.lastData).isSameInstanceAs(testTemplate)
    }

    @Test
    fun getActiveInstances_delegatesToDelegate() = runTest {
        val fakeDelegate = FakeWidgetDelegate()
        val expected =
            listOf(WidgetInstanceInfo(widgetName = "profile_widget", widgetId = "instance_1"))
        fakeDelegate.activeInstances = expected
        val manager = GlanceAdaptiveWidgetManager(fakeDelegate)

        val result = manager.getActiveInstances(widgetName = "profile_widget")

        assertThat(fakeDelegate.lastActiveInstancesWidgetName).isEqualTo("profile_widget")
        assertThat(result).isEqualTo(expected)
    }

    @Test
    fun getActiveInstances_withNoActiveInstances_returnsEmptyList() = runTest {
        val fakeDelegate = FakeWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(fakeDelegate)

        val result = manager.getActiveInstances(widgetName = "profile_widget")

        assertThat(fakeDelegate.lastActiveInstancesWidgetName).isEqualTo("profile_widget")
        assertThat(result).isEmpty()
    }

    @Test
    fun registerRenderer_delegatesToDelegate() {
        val fakeDelegate = FakeWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(fakeDelegate)
        val surface = TestSurface("home")
        val renderer = TemplateRenderer<TestTemplate> { _, _ -> object : TemplateRenderResult() {} }

        manager.registerRenderer(
            widgetName = "track_widget",
            surface = surface,
            renderer = renderer,
        )

        assertThat(fakeDelegate.lastRegisteredWidgetName).isEqualTo("track_widget")
        assertThat(fakeDelegate.lastRegisteredSurface).isSameInstanceAs(surface)
        assertThat(fakeDelegate.lastRegisteredClass).isEqualTo(TestTemplate::class.java)
        assertThat(fakeDelegate.lastRegisteredRenderer).isSameInstanceAs(renderer)
    }

    @Test
    fun unregisterRenderer_delegatesToDelegate() {
        val fakeDelegate = FakeWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(fakeDelegate)
        val surface = TestSurface("home")

        manager.unregisterRenderer<TestTemplate>(widgetName = "track_widget", surface = surface)

        assertThat(fakeDelegate.lastUnregisteredWidgetName).isEqualTo("track_widget")
        assertThat(fakeDelegate.lastUnregisteredSurface).isSameInstanceAs(surface)
        assertThat(fakeDelegate.lastUnregisteredClass).isEqualTo(TestTemplate::class.java)
    }
}
