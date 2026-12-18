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

import android.app.Activity
import android.content.Context
import android.widget.RemoteViews
import androidx.glance.adaptive.appwidget.renderer.AppWidgetRenderResult
import androidx.glance.adaptive.appwidget.renderer.RemoteViewsRenderResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.GlanceAdaptiveWidgetDelegate
import androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager
import androidx.glance.adaptive.core.WidgetInstanceInfo
import androidx.glance.adaptive.core.renderer.TemplateRenderResult
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class GlanceAdaptiveAppWidgetManagerTest {

    private class TestTemplate : GlanceAdaptiveTemplate(templateId = 1)

    private abstract class AbstractTestTemplate : GlanceAdaptiveTemplate(templateId = 2)

    /**
     * Delegate for a surface without AppWidgets, and therefore without dynamic previews, pinning,
     * or configuration activities.
     */
    private class OtherSurfaceDelegate : GlanceAdaptiveWidgetDelegate {
        var callCount = 0

        override suspend fun pushUpdate(
            widgetName: String,
            currentData: GlanceAdaptiveTemplate,
            widgetIds: Set<String>?,
        ) {
            callCount++
        }

        override suspend fun getActiveInstances(widgetName: String): List<WidgetInstanceInfo> {
            callCount++
            return emptyList()
        }

        override fun <T : GlanceAdaptiveTemplate> registerRenderer(
            widgetName: String,
            surface: GlanceSurface,
            templateClass: Class<T>,
            renderer: TemplateRenderer<T>,
        ) {
            callCount++
        }

        override fun <T : GlanceAdaptiveTemplate> unregisterRenderer(
            widgetName: String,
            surface: GlanceSurface,
            templateClass: Class<T>,
        ) {
            callCount++
        }
    }

    /** Arguments of one [GlanceAdaptiveAppWidgetDelegate.requestPin] call. */
    private data class RequestPinCall(
        val widgetName: String,
        val widgetId: String?,
        val initialData: GlanceAdaptiveTemplate?,
    )

    /** Arguments of one [GlanceAdaptiveAppWidgetDelegate.setConfigurationResult] call. */
    private data class SetConfigurationResultCall(
        val activity: Activity,
        val widgetId: String?,
    )

    /** AppWidget delegate that records the previews, pin requests, and configuration calls. */
    private class FakeAppWidgetDelegate : GlanceAdaptiveAppWidgetDelegate {
        val setPreviewCalls = mutableListOf<Pair<String, GlanceAdaptiveTemplate>>()
        val requestPinCalls = mutableListOf<RequestPinCall>()
        val getWidgetIdCalls = mutableListOf<Activity>()
        var widgetIdToReturn: String? = null
        val setConfigurationResultCalls = mutableListOf<SetConfigurationResultCall>()

        override suspend fun pushUpdate(
            widgetName: String,
            currentData: GlanceAdaptiveTemplate,
            widgetIds: Set<String>?,
        ) {}

        override suspend fun getActiveInstances(widgetName: String): List<WidgetInstanceInfo> =
            emptyList()

        override fun <T : GlanceAdaptiveTemplate> registerRenderer(
            widgetName: String,
            surface: GlanceSurface,
            templateClass: Class<T>,
            renderer: TemplateRenderer<T>,
        ) {}

        override fun <T : GlanceAdaptiveTemplate> unregisterRenderer(
            widgetName: String,
            surface: GlanceSurface,
            templateClass: Class<T>,
        ) {}

        override suspend fun setPreview(widgetName: String, previewData: GlanceAdaptiveTemplate) {
            setPreviewCalls += widgetName to previewData
        }

        override suspend fun requestPin(
            widgetName: String,
            widgetId: String?,
            initialData: GlanceAdaptiveTemplate?,
        ): Boolean {
            requestPinCalls += RequestPinCall(widgetName, widgetId, initialData)
            return true
        }

        override fun getWidgetId(activity: Activity): String? {
            getWidgetIdCalls += activity
            return widgetIdToReturn
        }

        override fun setConfigurationResult(activity: Activity, widgetId: String?) {
            setConfigurationResultCalls += SetConfigurationResultCall(activity, widgetId)
        }
    }

    @Before
    fun setUp() {
        AppWidgetTemplateRegistry.resetForTesting()
        WidgetInstanceRepository.resetForTesting()
    }

    @After
    fun tearDown() {
        AppWidgetTemplateRegistry.resetForTesting()
        WidgetInstanceRepository.resetForTesting()
    }

    @Test
    fun glanceAdaptiveWidgetManager_withContext_createsManagerWithBaseWidgetDelegate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)

        assertThat(manager.delegate).isInstanceOf(BaseWidgetDelegate::class.java)
    }

    @Test
    fun setPreview_withAppWidgetDelegate_forwardsToDelegate() = runTest {
        val delegate = FakeAppWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(delegate)
        val previewData = TestTemplate()

        manager.setPreview(widgetName = "test_widget", previewData = previewData)

        assertThat(delegate.setPreviewCalls).containsExactly("test_widget" to previewData)
    }

    @Test
    fun setPreview_withNonAppWidgetDelegate_throwsIllegalStateException() {
        val delegate = OtherSurfaceDelegate()
        val manager = GlanceAdaptiveWidgetManager(delegate)

        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                manager.setPreview(widgetName = "test_widget", previewData = TestTemplate())
            }
        }
        assertThat(delegate.callCount).isEqualTo(0)
    }

    @Test
    fun requestPin_withAppWidgetDelegate_forwardsToDelegate() = runTest {
        val delegate = FakeAppWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(delegate)
        val initialData = TestTemplate()

        val result =
            manager.requestPin(
                widgetName = "test_widget",
                widgetId = "instance_1",
                initialData = initialData,
            )

        assertThat(result).isTrue()
        assertThat(delegate.requestPinCalls)
            .containsExactly(RequestPinCall("test_widget", "instance_1", initialData))
    }

    @Test
    fun requestPin_withOnlyWidgetName_forwardsDefaultsToDelegate() = runTest {
        val delegate = FakeAppWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(delegate)

        manager.requestPin(widgetName = "test_widget")

        assertThat(delegate.requestPinCalls)
            .containsExactly(
                RequestPinCall(widgetName = "test_widget", widgetId = null, initialData = null)
            )
    }

    @Test
    fun requestPin_withNonAppWidgetDelegate_throwsIllegalStateException() {
        val delegate = OtherSurfaceDelegate()
        val manager = GlanceAdaptiveWidgetManager(delegate)

        assertThrows(IllegalStateException::class.java) {
            runBlocking { manager.requestPin(widgetName = "test_widget") }
        }
        assertThat(delegate.callCount).isEqualTo(0)
    }

    @Test
    fun getWidgetId_withAppWidgetDelegate_forwardsToDelegate() {
        val delegate = FakeAppWidgetDelegate().apply { widgetIdToReturn = "window_lunch" }
        val manager = GlanceAdaptiveWidgetManager(delegate)
        val activity = Robolectric.buildActivity(Activity::class.java).get()

        val result = manager.getWidgetId(activity = activity)

        assertThat(result).isEqualTo("window_lunch")
        assertThat(delegate.getWidgetIdCalls).containsExactly(activity)
    }

    @Test
    fun getWidgetId_withAppWidgetDelegateReturningNull_returnsNull() {
        val delegate = FakeAppWidgetDelegate().apply { widgetIdToReturn = null }
        val manager = GlanceAdaptiveWidgetManager(delegate)
        val activity = Robolectric.buildActivity(Activity::class.java).get()

        val result = manager.getWidgetId(activity = activity)

        assertThat(result).isNull()
        assertThat(delegate.getWidgetIdCalls).containsExactly(activity)
    }

    @Test
    fun getWidgetId_withNonAppWidgetDelegate_throwsIllegalStateException() {
        val delegate = OtherSurfaceDelegate()
        val manager = GlanceAdaptiveWidgetManager(delegate)
        val activity = Robolectric.buildActivity(Activity::class.java).get()

        assertThrows(IllegalStateException::class.java) { manager.getWidgetId(activity = activity) }
        assertThat(delegate.callCount).isEqualTo(0)
    }

    @Test
    fun setConfigurationResult_withAppWidgetDelegate_forwardsToDelegate() {
        val delegate = FakeAppWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(delegate)
        val activity = Robolectric.buildActivity(Activity::class.java).get()

        manager.setConfigurationResult(activity = activity, widgetId = "window_lunch")

        assertThat(delegate.setConfigurationResultCalls)
            .containsExactly(SetConfigurationResultCall(activity, "window_lunch"))
    }

    @Test
    fun setConfigurationResult_withOnlyActivity_forwardsDefaultsToDelegate() {
        val delegate = FakeAppWidgetDelegate()
        val manager = GlanceAdaptiveWidgetManager(delegate)
        val activity = Robolectric.buildActivity(Activity::class.java).get()

        manager.setConfigurationResult(activity = activity)

        assertThat(delegate.setConfigurationResultCalls)
            .containsExactly(SetConfigurationResultCall(activity = activity, widgetId = null))
    }

    @Test
    fun setConfigurationResult_withNonAppWidgetDelegate_throwsIllegalStateException() {
        val delegate = OtherSurfaceDelegate()
        val manager = GlanceAdaptiveWidgetManager(delegate)
        val activity = Robolectric.buildActivity(Activity::class.java).get()

        assertThrows(IllegalStateException::class.java) {
            manager.setConfigurationResult(activity = activity, widgetId = "window_lunch")
        }
        assertThat(delegate.callCount).isEqualTo(0)
    }

    @Test
    fun registerRenderer_withAppWidgetDelegate_overridesRendererForWidget() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val remoteViews = RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
        val manager = GlanceAdaptiveWidgetManager(context)

        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
            renderer = { _, _ -> AppWidgetRenderResult.fromRemoteViews { _, _ -> remoteViews } },
        )

        val output =
            AppWidgetTemplateRegistry.render(
                TestTemplate(),
                AppWidgetSurface.MOBILE_LOCK_SCREEN,
                widgetName = "track_widget",
            )
        assertThat(output).isInstanceOf(RemoteViewsRenderResult::class.java)
        assertThat(output.toRemoteViews(context, GlanceSurfaceSize(0, 0)))
            .isSameInstanceAs(remoteViews)
        // Other widgets and surfaces are left to the defaults, and TestTemplate has none.
        assertThrows(IllegalStateException::class.java) {
            AppWidgetTemplateRegistry.render(
                TestTemplate(),
                AppWidgetSurface.MOBILE_LOCK_SCREEN,
                widgetName = "other_widget",
            )
        }
        assertThrows(IllegalStateException::class.java) {
            AppWidgetTemplateRegistry.render(
                TestTemplate(),
                AppWidgetSurface.MOBILE_HOME_SCREEN,
                widgetName = "track_widget",
            )
        }
    }

    @Test
    fun registerRenderer_withNonAppWidgetSurface_throwsIllegalArgumentException() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)
        val existingViews = RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
            renderer = { _, _ -> AppWidgetRenderResult.fromRemoteViews { _, _ -> existingViews } },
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
                surface = GlanceSurface.fromTag(AppWidgetSurface.MOBILE_HOME_SCREEN.tag),
                renderer = { _, _ -> error("Never rendered") },
            )
        }
        val rendered =
            AppWidgetTemplateRegistry.render(
                TestTemplate(),
                AppWidgetSurface.MOBILE_HOME_SCREEN,
                widgetName = "track_widget",
            )
        assertThat(rendered.toRemoteViews(context, GlanceSurfaceSize(0, 0)))
            .isSameInstanceAs(existingViews)
    }

    @Test
    fun registerRenderer_forwardsTemplateAndSurface_andReplacesPreviousOverride() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)
        val firstViews = RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
        val secondViews = RemoteViews(context.packageName, android.R.layout.simple_list_item_2)
        var observedTemplate: GlanceAdaptiveTemplate? = null
        var observedSurface: GlanceSurface? = null

        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
            renderer = { _, _ -> AppWidgetRenderResult.fromRemoteViews { _, _ -> firstViews } },
        )
        val sharedRenderer =
            TemplateRenderer<GlanceAdaptiveTemplate> { template, surface ->
                observedTemplate = template
                observedSurface = surface
                AppWidgetRenderResult.fromRemoteViews { _, _ -> secondViews }
            }
        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
            renderer = sharedRenderer,
        )

        val template = TestTemplate()
        val placedSurface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(200, 100))
        val output =
            AppWidgetTemplateRegistry.render(template, placedSurface, widgetName = "track_widget")

        assertThat(observedTemplate).isSameInstanceAs(template)
        assertThat(observedSurface).isSameInstanceAs(placedSurface)
        assertThat(output.toRemoteViews(context, GlanceSurfaceSize(200, 100)))
            .isSameInstanceAs(secondViews)
    }

    @Test
    fun registerRenderer_returningNonAppWidgetResult_throwsIllegalArgumentExceptionOnRender() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)
        val foreignResult = object : TemplateRenderResult() {}

        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
            renderer = { _, _ -> foreignResult },
        )

        assertThrows(IllegalArgumentException::class.java) {
            AppWidgetTemplateRegistry.render(
                TestTemplate(),
                AppWidgetSurface.MOBILE_HOME_SCREEN,
                widgetName = "track_widget",
            )
        }
    }

    @Test
    fun registerRenderer_withBaseTemplateType_throwsIllegalArgumentException() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)

        assertThrows(IllegalArgumentException::class.java) {
            manager.registerRenderer(
                widgetName = "track_widget",
                surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
                renderer =
                    TemplateRenderer { _: GlanceAdaptiveTemplate, _ -> error("Never rendered") },
            )
        }
    }

    @Test
    fun registerAndUnregisterRenderer_withAbstractTemplateSubclass_succeeds() {
        // R8 full mode marks uninstantiated concrete template classes ACC_ABSTRACT, so
        // registerRenderer and unregisterRenderer must accept abstract template subclasses.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)

        manager.registerRenderer<AbstractTestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
            renderer = TemplateRenderer { _, _ -> error("Never rendered") },
        )

        assertThat(
                AppWidgetTemplateRegistry.hasOverride(
                    "track_widget",
                    AbstractTestTemplate::class.java,
                    AppWidgetSurface.MOBILE_HOME_SCREEN,
                )
            )
            .isTrue()

        manager.unregisterRenderer<AbstractTestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
        )

        assertThat(
                AppWidgetTemplateRegistry.hasOverride(
                    "track_widget",
                    AbstractTestTemplate::class.java,
                    AppWidgetSurface.MOBILE_HOME_SCREEN,
                )
            )
            .isFalse()
    }

    @Test
    fun registerRenderer_withBlankWidgetName_throwsIllegalArgumentException() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)

        assertThrows(IllegalArgumentException::class.java) {
            manager.registerRenderer(
                widgetName = "",
                surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
                renderer = TemplateRenderer { _: TestTemplate, _ -> error("Never rendered") },
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.registerRenderer(
                widgetName = "   ",
                surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
                renderer = TemplateRenderer { _: TestTemplate, _ -> error("Never rendered") },
            )
        }
    }

    @Test
    fun unregisterRenderer_restoresDefaultOnlyForTargetWidgetAndSurface() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaultViews = RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
        val customViews = RemoteViews(context.packageName, android.R.layout.simple_list_item_2)
        AppWidgetTemplateRegistry.registerDefault(
            TestTemplate::class.java,
            { _, _ -> RemoteViewsRenderResult(defaultViews) },
        )
        val manager = GlanceAdaptiveWidgetManager(context)
        val customRenderer =
            TemplateRenderer<TestTemplate> { _, _ ->
                RemoteViewsRenderResult(customViews)
            }
        manager.registerRenderer(
            "track_widget",
            AppWidgetSurface.MOBILE_LOCK_SCREEN,
            customRenderer,
        )
        manager.registerRenderer(
            "track_widget",
            AppWidgetSurface.MOBILE_HOME_SCREEN,
            customRenderer,
        )
        manager.registerRenderer(
            "other_widget",
            AppWidgetSurface.MOBILE_LOCK_SCREEN,
            customRenderer,
        )

        manager.unregisterRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
        )

        val restoredLock =
            AppWidgetTemplateRegistry.render(
                TestTemplate(),
                AppWidgetSurface.MOBILE_LOCK_SCREEN,
                widgetName = "track_widget",
            )
        val keptHome =
            AppWidgetTemplateRegistry.render(
                TestTemplate(),
                AppWidgetSurface.MOBILE_HOME_SCREEN,
                widgetName = "track_widget",
            )
        val keptOtherWidget =
            AppWidgetTemplateRegistry.render(
                TestTemplate(),
                AppWidgetSurface.MOBILE_LOCK_SCREEN,
                widgetName = "other_widget",
            )
        val size = GlanceSurfaceSize(0, 0)
        assertThat(restoredLock.toRemoteViews(context, size)).isSameInstanceAs(defaultViews)
        assertThat(keptHome.toRemoteViews(context, size)).isSameInstanceAs(customViews)
        assertThat(keptOtherWidget.toRemoteViews(context, size)).isSameInstanceAs(customViews)
    }

    @Test
    fun unregisterRenderer_whenNotRegistered_isNoOp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)

        manager.unregisterRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
        )
    }

    @Test
    fun unregisterRenderer_withNonAppWidgetSurface_throwsIllegalArgumentException() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)
        manager.registerRenderer<TestTemplate>(
            widgetName = "track_widget",
            surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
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
                surface = GlanceSurface.fromTag(AppWidgetSurface.MOBILE_HOME_SCREEN.tag),
            )
        }
        assertThat(
                AppWidgetTemplateRegistry.hasOverride(
                    "track_widget",
                    TestTemplate::class.java,
                    AppWidgetSurface.MOBILE_HOME_SCREEN,
                )
            )
            .isTrue()
    }

    @Test
    fun unregisterRenderer_withBaseTemplateType_throwsIllegalArgumentException() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)

        assertThrows(IllegalArgumentException::class.java) {
            manager.unregisterRenderer<GlanceAdaptiveTemplate>(
                widgetName = "track_widget",
                surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
            )
        }
    }

    @Test
    fun unregisterRenderer_withBlankWidgetName_throwsIllegalArgumentException() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = GlanceAdaptiveWidgetManager(context)

        assertThrows(IllegalArgumentException::class.java) {
            manager.unregisterRenderer<TestTemplate>(
                widgetName = "",
                surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.unregisterRenderer<TestTemplate>(
                widgetName = "   ",
                surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
            )
        }
    }

    @Test
    fun glanceAdaptiveWidgetManager_doesNotDeclareAppWidgetOnlyMembers() {
        // A member would always win over the extension of the same name, silently shadowing it
        // and making the operation callable without depending on adaptive-appwidget.
        val memberNames = GlanceAdaptiveWidgetManager::class.java.methods.map { it.name }

        assertThat(memberNames)
            .containsNoneOf("setPreview", "requestPin", "getWidgetId", "setConfigurationResult")
    }
}
