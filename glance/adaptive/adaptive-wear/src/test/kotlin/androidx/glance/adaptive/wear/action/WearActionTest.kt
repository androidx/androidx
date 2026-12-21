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

package androidx.glance.adaptive.wear.action

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.os.BundleCompat
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import androidx.glance.adaptive.core.action.toPendingIntent
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.wear.GlanceAdaptiveWearWidget
import androidx.glance.adaptive.wear.WearAdaptiveStore
import androidx.glance.adaptive.wear.renderer.WearTemplateRegistry
import androidx.glance.adaptive.wear.renderer.WearWidgetRenderResult
import androidx.glance.wear.WearWidgetDocument
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WidgetInstanceId
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
@Suppress("RestrictedApi")
class WearActionTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        WearTemplateRegistry.resetForTesting()
        WearAdaptiveStore.clearForTesting()
    }

    @After
    fun tearDown() {
        WearTemplateRegistry.resetForTesting()
        WearAdaptiveStore.clearForTesting()
    }

    @Test
    fun toWearAction_callbackAction_capturesBroadcastPendingIntent() = runTest {
        val params = Bundle().apply { putString("step", "pause") }
        val action = GlanceAdaptiveAction.CallbackAction<TestActionCallback>(params)

        val captured =
            captureSingleRemoteDocument(context) {
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(
                            action.toWearAction(
                                widgetName = "workout_widget",
                                widgetId = "instance_1",
                            )
                        )
                )
            }

        assertThat(captured.pendingIntents.size).isEqualTo(1)
        val pendingIntent = captured.pendingIntents[0]!!
        assertThat(pendingIntent)
            .isEqualTo(action.toPendingIntent(context, "workout_widget", "instance_1"))

        val savedIntent = shadowOf(pendingIntent).savedIntent
        assertThat(savedIntent.component?.className)
            .isEqualTo("androidx.glance.adaptive.core.action.ActionCallbackBroadcastReceiver")
    }

    @Test
    fun toWearAction_callbackActionWithDefaultArgs_readsLocalWearWidgetActionContext() = runTest {
        val action = GlanceAdaptiveAction.CallbackAction<TestActionCallback>()

        val captured =
            captureSingleRemoteDocument(context) {
                CompositionLocalProvider(
                    LocalWearWidgetActionContext provides
                        WearWidgetActionContext(
                            widgetName = "workout_widget",
                            widgetId = "instance_1",
                        )
                ) {
                    RemoteBox(modifier = RemoteModifier.clickable(action.toWearAction()))
                }
            }

        assertThat(captured.pendingIntents.size).isEqualTo(1)
        assertThat(captured.pendingIntents[0])
            .isEqualTo(action.toPendingIntent(context, "workout_widget", "instance_1"))
    }

    @Test
    fun toWearAction_launchActivityAction_capturesActivityPendingIntent() = runTest {
        val params = Bundle().apply { putInt("workout_id", 42) }
        val action = GlanceAdaptiveAction.LaunchAction<TestTargetActivity>(params)

        val captured =
            captureSingleRemoteDocument(context) {
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(
                            action.toWearAction(
                                widgetName = "workout_widget",
                                widgetId = "instance_1",
                            )
                        )
                )
            }

        assertThat(captured.pendingIntents.size).isEqualTo(1)
        val pendingIntent = captured.pendingIntents[0]!!
        assertThat(pendingIntent)
            .isEqualTo(action.toPendingIntent(context, "workout_widget", "instance_1"))

        val savedIntent = shadowOf(pendingIntent).savedIntent
        assertThat(savedIntent.component?.className).isEqualTo(TestTargetActivity::class.java.name)
        assertThat(savedIntent.getIntExtra("workout_id", -1)).isEqualTo(42)
    }

    @Test
    fun toWearAction_launchDeeplinkAction_capturesViewPendingIntent() = runTest {
        val action =
            GlanceAdaptiveAction.DeeplinkAction(Uri.parse("https://example.com/workout/42"))

        val captured =
            captureSingleRemoteDocument(context) {
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(action.toWearAction(widgetName = "workout_widget"))
                )
            }

        assertThat(captured.pendingIntents.size).isEqualTo(1)
        val pendingIntent = captured.pendingIntents[0]!!
        assertThat(pendingIntent).isEqualTo(action.toPendingIntent(context, "workout_widget", null))

        val savedIntent = shadowOf(pendingIntent).savedIntent
        assertThat(savedIntent.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(savedIntent.dataString).isEqualTo("https://example.com/workout/42")
    }

    @Test
    fun wearWidgetDocument_captureRawContent_packsIndexedPendingIntentsIntoExtras() = runTest {
        val callbackAction =
            GlanceAdaptiveAction.CallbackAction<TestActionCallback>(
                Bundle().apply { putString("step", "resume") }
            )
        val activityAction =
            GlanceAdaptiveAction.LaunchAction<TestTargetActivity>(
                Bundle().apply { putInt("workout_id", 7) }
            )
        val deeplinkAction =
            GlanceAdaptiveAction.DeeplinkAction(Uri.parse("https://example.com/workout/7"))

        val document = WearWidgetDocument {
            RemoteColumn {
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(
                            callbackAction.toWearAction("workout_widget", "instance_1")
                        )
                )
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(
                            activityAction.toWearAction("workout_widget", "instance_1")
                        )
                )
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(
                            deeplinkAction.toWearAction("workout_widget", "instance_1")
                        )
                )
            }
        }

        val rawContent =
            document.captureRawContent(
                context = context,
                params =
                    WearWidgetParams(
                        instanceId = WidgetInstanceId("carousel", 1),
                        containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
                        widthDp = 180f,
                        heightDp = 110f,
                        horizontalPaddingDp = 8f,
                        verticalPaddingDp = 8f,
                        cornerRadiusDp = 16f,
                    ),
            )

        val pendingIntentsBundle = rawContent.extras.getBundle("pending_intents")
        assertThat(pendingIntentsBundle).isNotNull()
        assertThat(
                BundleCompat.getParcelable(pendingIntentsBundle!!, "0", PendingIntent::class.java)
            )
            .isEqualTo(callbackAction.toPendingIntent(context, "workout_widget", "instance_1"))
        assertThat(BundleCompat.getParcelable(pendingIntentsBundle, "1", PendingIntent::class.java))
            .isEqualTo(activityAction.toPendingIntent(context, "workout_widget", "instance_1"))
        assertThat(BundleCompat.getParcelable(pendingIntentsBundle, "2", PendingIntent::class.java))
            .isEqualTo(deeplinkAction.toPendingIntent(context, "workout_widget", "instance_1"))
    }

    @Test
    fun toWearAction_callbackActionWithNullWidgetName_throwsIllegalArgumentException() {
        val action = GlanceAdaptiveAction.CallbackAction<TestActionCallback>()

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                captureSingleRemoteDocument(context) {
                    RemoteBox(modifier = RemoteModifier.clickable(action.toWearAction()))
                }
            }
        }
    }

    @Test
    fun toWearAction_callbackActionWithBlankWidgetName_throwsIllegalArgumentException() {
        val action = GlanceAdaptiveAction.CallbackAction<TestActionCallback>()

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                captureSingleRemoteDocument(context) {
                    RemoteBox(
                        modifier = RemoteModifier.clickable(action.toWearAction(widgetName = "   "))
                    )
                }
            }
        }
    }

    @Test
    fun wearClickable_nullAction_isNotTappableAndSkipsPendingIntent() = runTest {
        var tappable: Boolean? = null
        var resultModifier: RemoteModifier? = null

        val captured =
            captureSingleRemoteDocument(context) {
                CompositionLocalProvider(
                    LocalWearWidgetActionContext provides
                        WearWidgetActionContext(
                            widgetName = "workout_widget",
                            widgetId = "instance_1",
                        )
                ) {
                    tappable = isWearActionTappable(null)
                    val modifier = RemoteModifier.wearClickable(null)
                    resultModifier = modifier
                    RemoteBox(modifier = modifier)
                }
            }

        assertThat(tappable).isFalse()
        assertThat(resultModifier).isSameInstanceAs(RemoteModifier)
        assertThat(captured.pendingIntents.size).isEqualTo(0)
    }

    @Test
    fun wearClickable_withoutWidgetName_ignoresCallbackButKeepsLaunchAndDeeplink() = runTest {
        ShadowLog.clear()
        val callbackAction =
            GlanceAdaptiveAction.CallbackAction<TestActionCallback>(
                Bundle().apply { putString("token", "secret_payload") }
            )
        val launchAction = GlanceAdaptiveAction.LaunchAction<TestTargetActivity>()
        val deeplinkAction =
            GlanceAdaptiveAction.DeeplinkAction(Uri.parse("https://example.com/workout/7"))
        var callbackTappable: Boolean? = null
        var launchTappable: Boolean? = null
        var deeplinkTappable: Boolean? = null
        var callbackModifier: RemoteModifier? = null

        val captured =
            captureSingleRemoteDocument(context) {
                callbackTappable = isWearActionTappable(callbackAction)
                launchTappable = isWearActionTappable(launchAction)
                deeplinkTappable = isWearActionTappable(deeplinkAction)
                RemoteColumn {
                    val modifier = RemoteModifier.wearClickable(callbackAction)
                    callbackModifier = modifier
                    RemoteBox(modifier = modifier)
                    RemoteBox(modifier = RemoteModifier.wearClickable(launchAction))
                    RemoteBox(modifier = RemoteModifier.wearClickable(deeplinkAction))
                }
            }

        assertThat(callbackTappable).isFalse()
        assertThat(callbackModifier).isSameInstanceAs(RemoteModifier)
        assertThat(launchTappable).isTrue()
        assertThat(deeplinkTappable).isTrue()
        assertThat(captured.pendingIntents.size).isEqualTo(2)
        assertThat(captured.pendingIntents[0]).isEqualTo(launchAction.toPendingIntent(context, ""))
        assertThat(captured.pendingIntents[1])
            .isEqualTo(deeplinkAction.toPendingIntent(context, ""))
        val logs = ShadowLog.getLogsForTag("WearAction").map { it.msg }
        assertThat(logs).isNotEmpty()
        assertThat(logs.first()).contains(TestActionCallback::class.java.name)
        assertThat(logs.first()).doesNotContain("secret_payload")
    }

    @Test
    fun wearClickable_withBlankWidgetName_ignoresCallback() = runTest {
        val callbackAction = GlanceAdaptiveAction.CallbackAction<TestActionCallback>()
        var callbackTappable: Boolean? = null
        var callbackModifier: RemoteModifier? = null

        val captured =
            captureSingleRemoteDocument(context) {
                CompositionLocalProvider(
                    LocalWearWidgetActionContext provides
                        WearWidgetActionContext(widgetName = "   ", widgetId = "instance_1")
                ) {
                    callbackTappable = isWearActionTappable(callbackAction)
                    val modifier = RemoteModifier.wearClickable(callbackAction)
                    callbackModifier = modifier
                    RemoteBox(modifier = modifier)
                }
            }

        assertThat(callbackTappable).isFalse()
        assertThat(callbackModifier).isSameInstanceAs(RemoteModifier)
        assertThat(captured.pendingIntents.size).isEqualTo(0)
    }

    @Test
    fun wearClickable_insideGlanceAdaptiveWearWidget_capturesWidgetNameAndInstanceId() = runTest {
        val paramsBundle = Bundle().apply { putString("step", "pause") }
        val callbackAction = GlanceAdaptiveAction.CallbackAction<TestActionCallback>(paramsBundle)
        var callbackTappable: Boolean? = null

        WearTemplateRegistry.registerDefault(
            ActionTestTemplate::class.java,
            { template, _ ->
                WearWidgetRenderResult {
                    callbackTappable = isWearActionTappable(template.action)
                    RemoteBox(modifier = RemoteModifier.wearClickable(template.action))
                }
            },
        )

        val widget =
            object : GlanceAdaptiveWearWidget() {
                override val widgetName: String = "workout_widget"

                override suspend fun provideTemplate(
                    context: Context,
                    params: WearWidgetParams,
                ): GlanceAdaptiveTemplate = ActionTestTemplate(callbackAction)
            }
        val instanceId = WidgetInstanceId(WidgetInstanceId.WIDGET_CAROUSEL_NAMESPACE, 42)
        val wearParams =
            WearWidgetParams(
                instanceId = instanceId,
                containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
                widthDp = 180f,
                heightDp = 110f,
                horizontalPaddingDp = 8f,
                verticalPaddingDp = 8f,
                cornerRadiusDp = 16f,
            )

        val rawContent =
            widget
                .provideWidgetData(context, wearParams)
                .captureRawContent(
                    context = context,
                    params = wearParams,
                )

        assertThat(callbackTappable).isTrue()
        val pendingIntentsBundle = rawContent.extras.getBundle("pending_intents")
        assertThat(pendingIntentsBundle).isNotNull()
        val capturedIntent =
            BundleCompat.getParcelable(pendingIntentsBundle!!, "0", PendingIntent::class.java)
        assertThat(capturedIntent)
            .isEqualTo(
                callbackAction.toPendingIntent(
                    context = context,
                    widgetName = "workout_widget",
                    widgetId = instanceId.flattenToString(),
                )
            )
        val savedIntent = shadowOf(capturedIntent).savedIntent
        assertThat(savedIntent.getStringExtra("androidx.glance.adaptive.core.extra.WIDGET_NAME"))
            .isEqualTo("workout_widget")
        assertThat(savedIntent.getStringExtra("androidx.glance.adaptive.core.extra.WIDGET_ID"))
            .isEqualTo(instanceId.flattenToString())
    }

    @Test
    fun wearClickable_insideRenderResultBackground_receivesActionContext() = runTest {
        val callbackAction = GlanceAdaptiveAction.CallbackAction<TestActionCallback>()
        var backgroundTappable: Boolean? = null
        val output =
            WearWidgetRenderResult(
                background = {
                    backgroundTappable = isWearActionTappable(callbackAction)
                    RemoteBox(modifier = RemoteModifier.wearClickable(callbackAction))
                },
                content = {},
            )
        val wearParams =
            WearWidgetParams(
                instanceId = WidgetInstanceId(WidgetInstanceId.WIDGET_CAROUSEL_NAMESPACE, 9),
                containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
                widthDp = 180f,
                heightDp = 110f,
                horizontalPaddingDp = 8f,
                verticalPaddingDp = 8f,
                cornerRadiusDp = 16f,
            )

        val rawContent =
            output
                .toWearWidgetDocument(widgetName = "workout_widget", widgetId = "tiles:9")
                .captureRawContent(context = context, params = wearParams)

        assertThat(backgroundTappable).isTrue()
        val pendingIntentsBundle = rawContent.extras.getBundle("pending_intents")
        assertThat(pendingIntentsBundle).isNotNull()
        val capturedIntent =
            BundleCompat.getParcelable(pendingIntentsBundle!!, "0", PendingIntent::class.java)
        assertThat(capturedIntent)
            .isEqualTo(callbackAction.toPendingIntent(context, "workout_widget", "tiles:9"))
    }

    private class ActionTestTemplate(val action: GlanceAdaptiveAction?) :
        GlanceAdaptiveTemplate(templateId = 99)

    class TestActionCallback : GlanceAdaptiveActionCallback {
        override suspend fun onAction(
            context: Context,
            widgetName: String,
            widgetId: String?,
            parameters: Bundle,
        ) = Unit
    }

    class TestTargetActivity : Activity()
}
