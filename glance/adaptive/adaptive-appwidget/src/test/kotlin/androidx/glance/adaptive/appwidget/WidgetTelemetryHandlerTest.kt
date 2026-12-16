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

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.widget.RemoteViews
import androidx.glance.adaptive.appwidget.renderer.RemoteViewsRenderOutput
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Tests [WidgetTelemetryHandler]: which extras it writes into the options bundle, when it skips the
 * write, and how failures stay contained to one [RenderTarget] or one widget.
 *
 * That [BaseWidgetDelegate.pushUpdate] feeds it the composer's render targets, and that the
 * reported archetype matches the rendered one, is covered by [BaseWidgetDelegateTest].
 */
@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class WidgetTelemetryHandlerTest {

    private class TestTemplate(templateId: Int = 1) :
        GlanceAdaptiveTemplate(templateId = templateId)

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var handler: WidgetTelemetryHandler

    @Before
    fun setUp() {
        AppWidgetTemplateRegistry.resetForTesting()
        appWidgetManager = spy(AppWidgetManager.getInstance(context))
        handler = WidgetTelemetryHandler(appWidgetManager)
        WidgetOptionsCache.clear()
    }

    @After
    fun tearDown() {
        AppWidgetTemplateRegistry.resetForTesting()
    }

    @Test
    fun ensureTelemetryOptions_writesExtrasUnderPlatformContractKeys() {
        bindWidget(701)

        handler.ensureTelemetryOptions(
            mapOf(HOME_SCREEN_TARGET to listOf(701)),
            TestTemplate(templateId = 7),
        )

        // Platform AppWidgetServiceImpl reads these keys by literal value, so assert the strings
        // directly.
        val options = appWidgetManager.getAppWidgetOptions(701)
        assertThat(options.getBoolean("android.appwidget.option.ADAPTIVE_WIDGET_ENABLED")).isTrue()
        assertThat(options.getInt("android.appwidget.option.ADAPTIVE_WIDGET_TEMPLATE_TYPE"))
            .isEqualTo(7)
        assertThat(options.getInt("android.appwidget.option.ADAPTIVE_WIDGET_SDK_VERSION_CODE"))
            .isEqualTo(WidgetTelemetryHandler.XFF_SDK_VERSION_CODE)
        assertThat(
                options.containsKey("android.appwidget.option.ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS")
            )
            .isTrue()
        assertThat(options.getBoolean("android.appwidget.option.ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS"))
            .isFalse()
        assertThat(options.containsKey("android.appwidget.option.ADAPTIVE_WIDGET_CUSTOM_RENDERER"))
            .isTrue()
        assertThat(options.getBoolean("android.appwidget.option.ADAPTIVE_WIDGET_CUSTOM_RENDERER"))
            .isFalse()
    }

    @Test
    fun ensureTelemetryOptions_sendsOnlyTelemetryKeys_andPreservesExistingOptions() {
        bindWidget(
            702,
            Bundle().apply {
                putString(GlanceAdaptiveWidgetReceiver.EXTRA_WIDGET_ID, "instance_custom_id")
                putInt(
                    AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD,
                )
                putString("custom_developer_key", "custom_value")
            },
        )

        handler.ensureTelemetryOptions(mapOf(LOCK_SCREEN_TARGET to listOf(702)), TestTemplate())

        // updateAppWidgetOptions merges with Bundle.putAll(), so any host-owned key sent here
        // would overwrite a concurrent host update.
        val delta = argumentCaptor<Bundle>()
        verify(appWidgetManager).updateAppWidgetOptions(eq(702), delta.capture())
        assertThat(delta.firstValue.keySet())
            .containsExactly(
                WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_ENABLED,
                WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_TEMPLATE_TYPE,
                WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_SDK_VERSION_CODE,
                WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS,
                WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER,
            )
        val options = appWidgetManager.getAppWidgetOptions(702)
        assertThat(options.getString(GlanceAdaptiveWidgetReceiver.EXTRA_WIDGET_ID))
            .isEqualTo("instance_custom_id")
        assertThat(options.getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY))
            .isEqualTo(AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD)
        assertThat(options.getString("custom_developer_key")).isEqualTo("custom_value")
        assertThat(options.getInt(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_TEMPLATE_TYPE))
            .isEqualTo(1)
    }

    @Test
    fun ensureTelemetryOptions_whenExtrasAlreadyMatch_skipsUpdateAppWidgetOptions() {
        bindWidget(
            703,
            Bundle().apply {
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_ENABLED, true)
                putInt(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_TEMPLATE_TYPE, 1)
                putInt(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_SDK_VERSION_CODE,
                    WidgetTelemetryHandler.XFF_SDK_VERSION_CODE,
                )
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS, false)
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER, false)
            },
        )

        handler.ensureTelemetryOptions(mapOf(HOME_SCREEN_TARGET to listOf(703)), TestTemplate())

        verify(appWidgetManager, never()).updateAppWidgetOptions(eq(703), any())
    }

    @Test
    fun ensureTelemetryOptions_whenCustomRendererKeyIsMissing_updatesOptions() {
        // Placements written by an older library version carry the other keys but not this one.
        bindWidget(
            705,
            Bundle().apply {
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_ENABLED, true)
                putInt(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_TEMPLATE_TYPE, 1)
                putInt(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_SDK_VERSION_CODE,
                    WidgetTelemetryHandler.XFF_SDK_VERSION_CODE,
                )
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS, false)
            },
        )

        handler.ensureTelemetryOptions(mapOf(HOME_SCREEN_TARGET to listOf(705)), TestTemplate())

        val options = appWidgetManager.getAppWidgetOptions(705)
        assertThat(
                options.containsKey(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER)
            )
            .isTrue()
        assertThat(
                options.getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER)
            )
            .isFalse()
    }

    @Test
    fun ensureTelemetryOptions_whenTemplateTypeChanges_updatesOptions() {
        bindWidget(
            704,
            Bundle().apply {
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_ENABLED, true)
                putInt(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_TEMPLATE_TYPE, 1)
                putInt(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_SDK_VERSION_CODE,
                    WidgetTelemetryHandler.XFF_SDK_VERSION_CODE,
                )
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS, false)
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER, false)
            },
        )

        handler.ensureTelemetryOptions(
            mapOf(HOME_SCREEN_TARGET to listOf(704)),
            TestTemplate(templateId = 2),
        )

        assertThat(
                appWidgetManager
                    .getAppWidgetOptions(704)
                    .getInt(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_TEMPLATE_TYPE)
            )
            .isEqualTo(2)
    }

    @Test
    fun ensureTelemetryOptions_forTrackTemplate_writesHasDroppedSlotsPerTargetSize() {
        bindWidget(710)
        bindWidget(711)
        val compactTarget =
            RenderTarget(AppWidgetSurface.MOBILE_LOCK_SCREEN, GlanceSurfaceSize(168, 28))
        val fullTarget =
            RenderTarget(AppWidgetSurface.MOBILE_HOME_SCREEN, GlanceSurfaceSize(348, 264))
        val template =
            TrackTemplate(
                leading = Ring(0.8f),
                primary = TemplateText("7,922"),
                secondary = TemplateText("steps"),
                supporting = listOf(TemplateText("Goal: 10,000")),
            )

        handler.ensureTelemetryOptions(
            mapOf(compactTarget to listOf(710), fullTarget to listOf(711)),
            template,
        )

        assertThat(
                appWidgetManager
                    .getAppWidgetOptions(710)
                    .getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS)
            )
            .isTrue()
        assertThat(
                appWidgetManager
                    .getAppWidgetOptions(711)
                    .getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS)
            )
            .isFalse()
    }

    @Test
    fun ensureTelemetryOptions_whenHasDroppedSlotsChangesAfterResize_updatesOptions() {
        bindWidget(
            712,
            Bundle().apply {
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_ENABLED, true)
                putInt(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_TEMPLATE_TYPE,
                    TrackTemplate.TEMPLATE_ID,
                )
                putInt(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_SDK_VERSION_CODE,
                    WidgetTelemetryHandler.XFF_SDK_VERSION_CODE,
                )
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS, false)
                putBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER, false)
            },
        )
        val compactTarget =
            RenderTarget(AppWidgetSurface.MOBILE_HOME_SCREEN, GlanceSurfaceSize(88, 88))

        handler.ensureTelemetryOptions(
            mapOf(compactTarget to listOf(712)),
            TrackTemplate(
                leading = Ring(0.8f),
                primary = TemplateText("7,922"),
                secondary = TemplateText("steps"),
            ),
        )

        assertThat(
                appWidgetManager
                    .getAppWidgetOptions(712)
                    .getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS)
            )
            .isTrue()
    }

    @Test
    fun ensureTelemetryOptions_whenCustomRendererOverrideIsActive_skipsDroppedSlotTelemetry() {
        bindWidget(713)
        bindWidget(714)
        val compactTarget =
            RenderTarget(AppWidgetSurface.MOBILE_LOCK_SCREEN, GlanceSurfaceSize(168, 28))
        val template =
            TrackTemplate(
                leading = Ring(0.8f),
                primary = TemplateText("7,922"),
                secondary = TemplateText("steps"),
                supporting = listOf(TemplateText("Goal: 10,000")),
            )
        AppWidgetTemplateRegistry.register(
            widgetName = "custom_widget",
            templateClass = TrackTemplate::class.java,
            renderer =
                TemplateRenderer { _, _ ->
                    RemoteViewsRenderOutput(
                        RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
                    )
                },
            surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
        )

        handler.ensureTelemetryOptions(
            mapOf(compactTarget to listOf(713)),
            template,
            widgetName = "custom_widget",
        )
        handler.ensureTelemetryOptions(
            mapOf(compactTarget to listOf(714)),
            template,
            widgetName = "default_widget",
        )

        val customOptions = appWidgetManager.getAppWidgetOptions(713)
        assertThat(
                customOptions.containsKey(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS
                )
            )
            .isTrue()
        assertThat(
                customOptions.getBoolean(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS
                )
            )
            .isFalse()
        assertThat(
                appWidgetManager
                    .getAppWidgetOptions(714)
                    .getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS)
            )
            .isTrue()
        assertThat(
                customOptions.getBoolean(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER
                )
            )
            .isTrue()
        assertThat(
                appWidgetManager
                    .getAppWidgetOptions(714)
                    .getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER)
            )
            .isFalse()
    }

    @Test
    fun ensureTelemetryOptions_customRendererOnLockScreenOnly_reportsItPerSurface() {
        bindWidget(715)
        bindWidget(716)
        val lockTarget =
            RenderTarget(AppWidgetSurface.MOBILE_LOCK_SCREEN, GlanceSurfaceSize(168, 28))
        val homeTarget =
            RenderTarget(AppWidgetSurface.MOBILE_HOME_SCREEN, GlanceSurfaceSize(88, 88))
        registerCustomTrackRenderer(AppWidgetSurface.MOBILE_LOCK_SCREEN)

        handler.ensureTelemetryOptions(
            mapOf(lockTarget to listOf(715), homeTarget to listOf(716)),
            droppingTrackTemplate(),
            widgetName = CUSTOM_WIDGET,
        )

        val lockOptions = appWidgetManager.getAppWidgetOptions(715)
        assertThat(
                lockOptions.getBoolean(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER
                )
            )
            .isTrue()
        assertThat(
                lockOptions.getBoolean(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS
                )
            )
            .isFalse()
        val homeOptions = appWidgetManager.getAppWidgetOptions(716)
        assertThat(
                homeOptions.getBoolean(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER
                )
            )
            .isFalse()
        assertThat(
                homeOptions.getBoolean(
                    WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS
                )
            )
            .isTrue()
    }

    @Test
    fun ensureTelemetryOptions_afterUnregisteringCustomRenderer_reportsBuiltInLayoutAgain() {
        bindWidget(717)
        val lockTarget =
            RenderTarget(AppWidgetSurface.MOBILE_LOCK_SCREEN, GlanceSurfaceSize(168, 28))
        registerCustomTrackRenderer(AppWidgetSurface.MOBILE_LOCK_SCREEN)
        handler.ensureTelemetryOptions(
            mapOf(lockTarget to listOf(717)),
            droppingTrackTemplate(),
            widgetName = CUSTOM_WIDGET,
        )

        AppWidgetTemplateRegistry.unregister(
            widgetName = CUSTOM_WIDGET,
            templateClass = TrackTemplate::class.java,
            surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
        )
        handler.ensureTelemetryOptions(
            mapOf(lockTarget to listOf(717)),
            droppingTrackTemplate(),
            widgetName = CUSTOM_WIDGET,
        )

        val options = appWidgetManager.getAppWidgetOptions(717)
        assertThat(
                options.getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER)
            )
            .isFalse()
        assertThat(
                options.getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS)
            )
            .isTrue()
        verify(appWidgetManager, times(2)).updateAppWidgetOptions(eq(717), any())
    }

    @Test
    fun ensureTelemetryOptions_whenOnlyCustomRendererChanges_updatesOptions() {
        bindWidget(718)
        // At this size the built-in layout drops no slots, so only the custom renderer key changes.
        val fullTarget =
            RenderTarget(AppWidgetSurface.MOBILE_HOME_SCREEN, GlanceSurfaceSize(348, 264))
        handler.ensureTelemetryOptions(
            mapOf(fullTarget to listOf(718)),
            droppingTrackTemplate(),
            widgetName = CUSTOM_WIDGET,
        )
        assertThat(
                appWidgetManager
                    .getAppWidgetOptions(718)
                    .getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS)
            )
            .isFalse()

        registerCustomTrackRenderer(AppWidgetSurface.MOBILE_HOME_SCREEN)
        handler.ensureTelemetryOptions(
            mapOf(fullTarget to listOf(718)),
            droppingTrackTemplate(),
            widgetName = CUSTOM_WIDGET,
        )

        val options = appWidgetManager.getAppWidgetOptions(718)
        assertThat(
                options.getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_CUSTOM_RENDERER)
            )
            .isTrue()
        assertThat(
                options.getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_HAS_DROPPED_SLOTS)
            )
            .isFalse()
        verify(appWidgetManager, times(2)).updateAppWidgetOptions(eq(718), any())
    }

    @Test
    fun parseSdkVersionCode_parsesSemanticVersionStrings() {
        assertThat(WidgetTelemetryHandler.parseSdkVersionCode("1.0.0-alpha01")).isEqualTo(10_000)
        assertThat(WidgetTelemetryHandler.parseSdkVersionCode("1.2.3")).isEqualTo(10_203)
        assertThat(WidgetTelemetryHandler.parseSdkVersionCode("2.5.0-beta02")).isEqualTo(20_500)
        assertThat(WidgetTelemetryHandler.parseSdkVersionCode("0.0.0")).isEqualTo(0)
        assertThat(WidgetTelemetryHandler.parseSdkVersionCode("1.100.0")).isNull()
        assertThat(WidgetTelemetryHandler.parseSdkVersionCode("1.0.100")).isNull()
        assertThat(WidgetTelemetryHandler.parseSdkVersionCode("invalid")).isNull()
    }

    @Test
    fun ensureTelemetryOptions_whenOptionsReadFailsForOneWidget_stillWritesOtherWidgets() {
        bindWidget(707)
        bindWidget(708)
        doThrow(RuntimeException("Simulated IPC failure"))
            .whenever(appWidgetManager)
            .getAppWidgetOptions(eq(707))

        handler.ensureTelemetryOptions(
            mapOf(HOME_SCREEN_TARGET to listOf(707, 708)),
            TestTemplate(),
        )

        verify(appWidgetManager, never()).updateAppWidgetOptions(eq(707), any())
        assertThat(
                appWidgetManager
                    .getAppWidgetOptions(708)
                    .getBoolean(WidgetTelemetryHandler.OPTION_ADAPTIVE_WIDGET_ENABLED)
            )
            .isTrue()
    }

    @Test
    fun ensureTelemetryOptions_preCachesReceiverOptions_soOptionsChangedDoesNotTriggerOnUpdate() {
        bindWidget(
            709,
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 200)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 100)
            },
        )

        handler.ensureTelemetryOptions(mapOf(HOME_SCREEN_TARGET to listOf(709)), TestTemplate())

        // Simulate system_server delivering ACTION_APPWIDGET_OPTIONS_CHANGED with the merged
        // bundle, which now also carries the generated EXTRA_WIDGET_ID.
        val mergedOptions = appWidgetManager.getAppWidgetOptions(709)
        assertThat(mergedOptions.getString(GlanceAdaptiveWidgetReceiver.EXTRA_WIDGET_ID))
            .isNotEmpty()
        var onUpdateCalled = false
        val receiver =
            object : GlanceAdaptiveWidgetReceiver() {
                override val widgetName: String = "test_widget"

                override suspend fun onUpdate(context: Context) {}

                override fun onUpdate(
                    context: Context,
                    appWidgetManager: AppWidgetManager,
                    appWidgetIds: IntArray,
                ) {
                    onUpdateCalled = true
                }
            }
        receiver.onAppWidgetOptionsChanged(context, appWidgetManager, 709, mergedOptions)

        assertThat(onUpdateCalled).isFalse()
    }

    /** A [TrackTemplate] whose built-in layout drops slots at the compact test targets. */
    private fun droppingTrackTemplate() =
        TrackTemplate(
            leading = Ring(0.8f),
            primary = TemplateText("7,922"),
            secondary = TemplateText("steps"),
            supporting = listOf(TemplateText("Goal: 10,000")),
        )

    private fun registerCustomTrackRenderer(surface: AppWidgetSurface) {
        AppWidgetTemplateRegistry.register(
            widgetName = CUSTOM_WIDGET,
            templateClass = TrackTemplate::class.java,
            renderer =
                TemplateRenderer { _, _ ->
                    RemoteViewsRenderOutput(
                        RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
                    )
                },
            surface = surface,
        )
    }

    /** Binds [appWidgetId] with [options] already stored, as a host would have left them. */
    private fun bindWidget(appWidgetId: Int, options: Bundle = Bundle()) {
        val realManager = AppWidgetManager.getInstance(context)
        val info =
            AppWidgetProviderInfo().apply {
                provider = ComponentName(context.packageName, TEST_PROVIDER_CLASS)
            }
        shadowOf(realManager).addBoundWidget(appWidgetId, info)
        if (!options.isEmpty) {
            // Seeded through the real instance so the spy records only the handler's calls.
            realManager.updateAppWidgetOptions(appWidgetId, options)
        }
    }

    private companion object {
        const val TEST_PROVIDER_CLASS = "androidx.glance.adaptive.appwidget.TestProvider"

        val HOME_SCREEN_TARGET =
            RenderTarget(AppWidgetSurface.MOBILE_HOME_SCREEN, GlanceSurfaceSize(0, 0))
        val LOCK_SCREEN_TARGET =
            RenderTarget(AppWidgetSurface.MOBILE_LOCK_SCREEN, GlanceSurfaceSize(0, 0))
        const val CUSTOM_WIDGET = "custom_widget"
    }
}
