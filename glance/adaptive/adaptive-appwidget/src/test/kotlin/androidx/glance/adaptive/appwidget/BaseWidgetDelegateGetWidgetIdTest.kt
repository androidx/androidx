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
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import androidx.glance.adaptive.appwidget.BaseWidgetDelegateTestRule.TestReceiver
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Tests [BaseWidgetDelegate.getWidgetId]. */
@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class BaseWidgetDelegateGetWidgetIdTest {

    @get:Rule val rule = BaseWidgetDelegateTestRule()

    /** A provider of this app that is not a [GlanceAdaptiveWidgetReceiver]. */
    private class PlainAppWidgetProvider : AppWidgetProvider()

    @Test
    fun getWidgetId_withoutAppWidgetIdExtra_throws() {
        val activity =
            Robolectric.buildActivity(
                    Activity::class.java,
                    Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE),
                )
                .get()

        assertThrows(IllegalArgumentException::class.java) {
            rule.delegate().getWidgetId(activity = activity)
        }

        verify(rule.appWidgetManager, never()).getAppWidgetOptions(any())
    }

    @Test
    fun getWidgetId_withInvalidAppWidgetIdExtra_throws() {
        val activity = configurationActivity(AppWidgetManager.INVALID_APPWIDGET_ID)

        assertThrows(IllegalArgumentException::class.java) {
            rule.delegate().getWidgetId(activity = activity)
        }

        verify(rule.appWidgetManager, never()).getAppWidgetOptions(any())
    }

    @Test
    fun getWidgetId_forWidgetOfAnotherApp_throwsBeforeReadingOptions() {
        val otherProvider = ComponentName("com.example.other", "com.example.other.WidgetReceiver")
        bindWidget(801, otherProvider)
        val activity = configurationActivity(801)

        assertThrows(IllegalArgumentException::class.java) {
            rule.delegate().getWidgetId(activity = activity)
        }

        verify(rule.appWidgetManager, never()).getAppWidgetOptions(any())
    }

    @Test
    fun getWidgetId_forWidgetOfReceiverThatIsNotGlanceAdaptive_throws() {
        bindWidget(802, rule.componentOf(PlainAppWidgetProvider::class.java.name))
        val activity = configurationActivity(802)

        assertThrows(IllegalArgumentException::class.java) {
            rule.delegate().getWidgetId(activity = activity)
        }

        verify(rule.appWidgetManager, never()).getAppWidgetOptions(any())
    }

    @Test
    fun getWidgetId_forWidgetOfMissingReceiverClass_throws() {
        bindWidget(803, rule.componentOf("${rule.context.packageName}.RemovedWidgetReceiver"))
        val activity = configurationActivity(803)

        assertThrows(IllegalArgumentException::class.java) {
            rule.delegate().getWidgetId(activity = activity)
        }

        verify(rule.appWidgetManager, never()).getAppWidgetOptions(any())
    }

    @Test
    fun getWidgetId_forUnboundAppWidgetId_throws() {
        val activity = configurationActivity(804)

        assertThrows(IllegalArgumentException::class.java) {
            rule.delegate().getWidgetId(activity = activity)
        }

        verify(rule.appWidgetManager, never()).getAppWidgetOptions(any())
    }

    @Test
    fun getWidgetId_whenNoWidgetIdStoredYet_returnsNull() {
        rule.setupBoundWidget(805, TestReceiver::class.java.name)
        val activity = configurationActivity(805)

        val widgetId = rule.delegate().getWidgetId(activity = activity)

        assertThat(widgetId).isNull()
        verify(rule.appWidgetManager, never()).updateAppWidgetOptions(any(), any())
        assertThat(shadowOf(activity).resultCode).isEqualTo(Activity.RESULT_CANCELED)
    }

    @Test
    fun getWidgetId_whenStoredWidgetIdIsBlank_returnsNull() {
        rule.setupBoundWidget(806, TestReceiver::class.java.name, widgetId = "   ")
        val activity = configurationActivity(806)

        val widgetId = rule.delegate().getWidgetId(activity = activity)

        assertThat(widgetId).isNull()
    }

    @Test
    fun getWidgetId_whenWidgetIdStored_returnsStoredWidgetId() {
        rule.setupBoundWidget(807, TestReceiver::class.java.name, widgetId = "bucharest_weather")
        val activity = configurationActivity(807)

        val widgetId = rule.delegate().getWidgetId(activity = activity)

        assertThat(widgetId).isEqualTo("bucharest_weather")
        verify(rule.appWidgetManager, never()).updateAppWidgetOptions(any(), any())
    }

    @Test
    fun getWidgetId_withMultiplePlacedWidgets_returnsWidgetIdOfTargetedPlacement() {
        rule.setupBoundWidget(808, TestReceiver::class.java.name, widgetId = "bucharest_weather")
        rule.setupBoundWidget(809, TestReceiver::class.java.name, widgetId = "london_weather")

        assertThat(rule.delegate().getWidgetId(configurationActivity(808)))
            .isEqualTo("bucharest_weather")
        assertThat(rule.delegate().getWidgetId(configurationActivity(809)))
            .isEqualTo("london_weather")
    }

    @Test
    fun getWidgetId_afterSetConfigurationResult_returnsUpdatedWidgetId() {
        rule.setupBoundWidget(810, TestReceiver::class.java.name, widgetId = "bucharest_weather")
        val delegate = rule.delegate()

        assertThat(delegate.getWidgetId(configurationActivity(810))).isEqualTo("bucharest_weather")

        delegate.setConfigurationResult(configurationActivity(810), widgetId = "zurich_weather")

        assertThat(delegate.getWidgetId(configurationActivity(810))).isEqualTo("zurich_weather")
    }

    @Test
    fun getWidgetId_whenReadingOptionsFails_propagatesException() {
        rule.setupBoundWidget(811, TestReceiver::class.java.name, widgetId = "bucharest_weather")
        val activity = configurationActivity(811)
        val failure = RuntimeException("Simulated IPC read failure")
        doThrow(failure).whenever(rule.appWidgetManager).getAppWidgetOptions(811)

        val thrown =
            assertThrows(RuntimeException::class.java) {
                rule.delegate().getWidgetId(activity = activity)
            }

        assertThat(thrown).isSameInstanceAs(failure)
    }

    private fun bindWidget(appWidgetId: Int, provider: ComponentName) {
        val info = AppWidgetProviderInfo().apply { this.provider = provider }
        shadowOf(AppWidgetManager.getInstance(rule.context)).addBoundWidget(appWidgetId, info)
    }

    private fun configurationActivity(appWidgetId: Int): Activity =
        Robolectric.buildActivity(
                Activity::class.java,
                Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            )
            .get()
}
