/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.glance.wear.parcel

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.IntentCompat
import androidx.glance.wear.core.WearWidgetRawContent
import androidx.glance.wear.core.WearWidgetUpdateRequest
import androidx.glance.wear.core.WidgetInstanceId
import androidx.glance.wear.parcel.legacy.TileUpdateRequestData
import androidx.glance.wear.parcel.legacy.TileUpdateRequesterService
import androidx.glance.wear.proto.legacy.TileUpdateRequest
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowApplication
import org.robolectric.shadows.ShadowPackageManager

@RunWith(AndroidJUnit4::class)
@DoNotInstrument
@kotlinx.coroutines.ExperimentalCoroutinesApi
class WidgetUpdateClientImplTest {
    private val appContext: Context = getApplicationContext<Context>()
    private var standardSysUiFakeReceiver = LegacyUpdateService()
    private var otherSysUiFakeReceiver = LegacyUpdateService()
    private var pushSysUiFakeReceiver = standardPushUpdateService()

    @Before
    @Throws(Exception::class)
    fun setUp() {

        Settings.Global.putString(appContext.contentResolver, SYSUI_SETTINGS_KEY, null)

        // SysUiTileUpdateRequester searches PM for the service accepting
        // ACTION_BIND_UPDATE_REQUESTER; register it as a package here...
        val intentFilter = IntentFilter(WidgetUpdateClientImpl.ACTION_BIND_UPDATE_REQUESTER_LEGACY)
        val pushIntentFilter = IntentFilter(WidgetUpdateClientImpl.ACTION_BIND_UPDATE_REQUESTER)

        // Used on U when the app's target SDK is higher than U.
        val homeIntentFilter =
            IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(WidgetUpdateBinder.CATEGORY_HOME_MAIN)
                addCategory(Intent.CATEGORY_DEFAULT)
            }

        // Robolectric won't tell us what service was bound (it'll just tell us the
        // ServiceConnection, which doesn't help). Instead, use two different instances of
        // TileUpdateReceiver, and just check which one received the call.
        val spm: ShadowPackageManager = shadowOf(appContext.packageManager)
        spm.addServiceIfNotPresent(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME)
        spm.addServiceIfNotPresent(OTHER_SYSUI_RECEIVER_COMPONENT_NAME)
        spm.addIntentFilterForService(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME, intentFilter)
        spm.addIntentFilterForService(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME, pushIntentFilter)
        spm.addIntentFilterForService(OTHER_SYSUI_RECEIVER_COMPONENT_NAME, intentFilter)

        spm.addActivityIfNotPresent(HOME_ACTIVITY_COMPONENT_NAME)
        spm.addIntentFilterForActivity(HOME_ACTIVITY_COMPONENT_NAME, homeIntentFilter)

        val shadowApp = shadowOf(appContext as Application?)
        shadowApp.registerForBindService(
            STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
            standardSysUiFakeReceiver,
        )
        shadowApp.registerForBindService(
            OTHER_SYSUI_RECEIVER_COMPONENT_NAME,
            otherSysUiFakeReceiver,
        )
        shadowApp.registerForPushBindService(
            STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
            pushSysUiFakeReceiver,
        )
    }

    private fun TestScope.waitAllScopesIdle() {
        runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        runCurrent()
    }

    private fun TestScope.newTestDispatcher() = StandardTestDispatcher(testScheduler)

    @Test
    fun requestUpdate_sendsRequest() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())

        updateClient.requestUpdate(appContext, TEST_PROVIDER_COMPONENT)
        waitAllScopesIdle()

        assertThat(otherSysUiFakeReceiver.requestedComponents).isEmpty()
        assertThat(standardSysUiFakeReceiver.requestedComponents).contains(TEST_PROVIDER_COMPONENT)
    }

    @Test
    fun requestUpdate_withInstanceId_sendsRequestWithId() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val id = 1234
        val instanceId = WidgetInstanceId(WidgetInstanceId.WIDGET_CAROUSEL_NAMESPACE, id)

        updateClient.requestUpdate(appContext, TEST_PROVIDER_COMPONENT, instanceId)
        waitAllScopesIdle()

        assertThat(standardSysUiFakeReceiver.requestedComponents).contains(TEST_PROVIDER_COMPONENT)
        assertThat(standardSysUiFakeReceiver.requestedIds).contains(id)
    }

    @Test
    fun requestUpdate_queuesUpdatesWhileBinding() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())

        updateClient.requestUpdate(appContext, TEST_PROVIDER_COMPONENT)
        updateClient.requestUpdate(appContext, ANOTHER_TEST_PROVIDER_COMPONENT)
        waitAllScopesIdle()

        assertThat(standardSysUiFakeReceiver.requestedComponents).contains(TEST_PROVIDER_COMPONENT)
        assertThat(standardSysUiFakeReceiver.requestedComponents)
            .contains(ANOTHER_TEST_PROVIDER_COMPONENT)

        val shadowApp = shadowOf(appContext as Application?)
        assertThat(shadowApp.boundServiceConnections).hasSize(1)

        advanceTimeBy(WidgetUpdateBinder.IDLE_TIMEOUT_MS + 100L)
        waitAllScopesIdle()

        assertThat(shadowApp.boundServiceConnections).isEmpty()
        assertThat(shadowApp.unboundServiceConnections).hasSize(1)
    }

    @Test
    fun requestUpdate_usesGivenSysUiIfSet() = runTest {
        Settings.Global.putString(
            appContext.contentResolver,
            SYSUI_SETTINGS_KEY,
            OTHER_SYSUI_RECEIVER_COMPONENT_NAME.packageName,
        )
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())

        updateClient.requestUpdate(appContext, TEST_PROVIDER_COMPONENT)
        waitAllScopesIdle()

        assertThat(standardSysUiFakeReceiver.requestedComponents).isEmpty()
        assertThat(otherSysUiFakeReceiver.requestedComponents).hasSize(1)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
    fun requestUpdate_onU_withHigherTargetSdk_usesSysUiPackageFromHomeActivity() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())

        updateClient.requestUpdate(appContext, TEST_PROVIDER_COMPONENT)
        waitAllScopesIdle()

        assertThat(standardSysUiFakeReceiver.requestedComponents).isEmpty()
        assertThat(otherSysUiFakeReceiver.requestedComponents).hasSize(1)
    }

    @Test
    fun requestUpdate_recoversFromServiceDisconnection() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val shadowApp = shadowOf(appContext as Application?)

        // Initial request
        updateClient.requestUpdate(appContext, TEST_PROVIDER_COMPONENT)
        waitAllScopesIdle()

        assertThat(shadowApp.boundServiceConnections).hasSize(1)

        // Disconnect service
        val serviceConnection = shadowApp.boundServiceConnections.first()
        serviceConnection.onServiceDisconnected(
            ComponentName(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME.packageName, "SomeService")
        )
        waitAllScopesIdle()

        // Make another request
        updateClient.requestUpdate(appContext, ANOTHER_TEST_PROVIDER_COMPONENT)
        waitAllScopesIdle()

        assertThat(standardSysUiFakeReceiver.requestedComponents)
            .contains(ANOTHER_TEST_PROVIDER_COMPONENT)
    }

    @Test
    fun requestUpdate_failsWhenSysUiIsMissing() {
        runTest {
            val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
            val shadowApp = shadowOf(appContext as Application?)

            Settings.Global.putString(
                appContext.contentResolver,
                SYSUI_SETTINGS_KEY,
                "com.does.not.exist",
            )

            updateClient.requestUpdate(appContext, TEST_PROVIDER_COMPONENT)
            waitAllScopesIdle()

            assertThat(shadowApp.boundServiceConnections).isEmpty()
            assertThat(standardSysUiFakeReceiver.requestedComponents).isEmpty()
        }
    }

    @Test
    fun sendUpdateBroadcast_sendsBroadcast() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())

        updateClient.sendUpdateBroadcast(appContext, provider = TEST_PROVIDER_COMPONENT)

        val broadcasts = shadowOf(appContext as Application?).broadcastIntents
        assertThat(broadcasts).hasSize(1)
        val intent = broadcasts.first()
        assertThat(intent.action)
            .isEqualTo(WidgetUpdateClientImpl.ACTION_REQUEST_TILE_UPDATE_BROADCAST_LEGACY)
        assertThat(
                IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_COMPONENT_NAME,
                    ComponentName::class.java,
                )
            )
            .isEqualTo(TEST_PROVIDER_COMPONENT)
        assertThat(intent.hasExtra(WidgetUpdateClientImpl.EXTRA_WIDGET_ID)).isFalse()
    }

    @Test
    fun sendUpdateBroadcast_withInstanceId_sendsBroadcastWithId() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val id = 1234
        val instanceId = WidgetInstanceId(WidgetInstanceId.WIDGET_CAROUSEL_NAMESPACE, id)

        updateClient.sendUpdateBroadcast(appContext, TEST_PROVIDER_COMPONENT, instanceId)

        val broadcasts = shadowOf(appContext as Application?).broadcastIntents
        assertThat(broadcasts).hasSize(1)
        val intent = broadcasts.first()
        assertThat(intent.action)
            .isEqualTo(WidgetUpdateClientImpl.ACTION_REQUEST_TILE_UPDATE_BROADCAST_LEGACY)
        assertThat(
                IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_COMPONENT_NAME,
                    ComponentName::class.java,
                )
            )
            .isEqualTo(TEST_PROVIDER_COMPONENT)
        assertThat(intent.getIntExtra(WidgetUpdateClientImpl.EXTRA_WIDGET_ID, -1)).isEqualTo(id)
    }

    @Test
    fun requestUpdate_unbindsAfterIdleTimeout() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val shadowApp = shadowOf(appContext as Application?)

        updateClient.requestUpdate(appContext, TEST_PROVIDER_COMPONENT)
        waitAllScopesIdle()

        assertThat(shadowApp.boundServiceConnections).hasSize(1)
        assertThat(shadowApp.unboundServiceConnections).isEmpty()

        // Advance time to trigger disconnect.
        advanceTimeBy(WidgetUpdateBinder.IDLE_TIMEOUT_MS + 100L)
        waitAllScopesIdle()

        assertThat(shadowApp.unboundServiceConnections).hasSize(1)
    }

    @Test
    fun pushUpdate_sendsRequest() = runTest {
        val instanceId = WidgetInstanceId("ns", 1)
        val request = WearWidgetUpdateRequest(instanceId)
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())

        launch { updateClient.pushUpdate(appContext, request, content) }
        waitAllScopesIdle()

        assertThat(pushSysUiFakeReceiver.requestCount).isEqualTo(1)
    }

    @Test
    fun pushUpdate_addsCreationUptimeMillisToExtrasWithoutMutatingOriginal() = runTest {
        val instanceId = WidgetInstanceId("ns", 1)
        val request = WearWidgetUpdateRequest(instanceId)
        val originalExtras = Bundle().apply { putString("existing_key", "existing_value") }
        val content = WearWidgetRawContent(byteArrayOf(1, 2, 3), originalExtras, "Test title")
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        SystemClock.setCurrentTimeMillis(12345L)

        launch { updateClient.pushUpdate(appContext, request, content) }
        waitAllScopesIdle()

        assertThat(pushSysUiFakeReceiver.receivedContentParcels).hasSize(1)
        val receivedContent =
            WearWidgetRawContent.fromParcel(pushSysUiFakeReceiver.receivedContentParcels.single())
        assertThat(receivedContent.rcDocument).isEqualTo(byteArrayOf(1, 2, 3))
        assertThat(receivedContent.widgetTitle).isEqualTo("Test title")
        assertThat(receivedContent.extras.getString("existing_key")).isEqualTo("existing_value")
        assertThat(
                receivedContent.extras.getLong(WidgetUpdateClientImpl.CREATION_UPTIME_MILLIS_KEY)
            )
            .isEqualTo(12345L)
        assertThat(originalExtras.containsKey(WidgetUpdateClientImpl.CREATION_UPTIME_MILLIS_KEY))
            .isFalse()
    }

    @Test
    fun pushUpdate_withEmptyExtras_addsCreationUptimeMillisWithoutMutatingBundleEmpty() = runTest {
        val instanceId = WidgetInstanceId("ns", 1)
        val request = WearWidgetUpdateRequest(instanceId)
        val content = WearWidgetRawContent(byteArrayOf(1), Bundle.EMPTY)
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        SystemClock.setCurrentTimeMillis(67890L)

        launch { updateClient.pushUpdate(appContext, request, content) }
        waitAllScopesIdle()

        assertThat(pushSysUiFakeReceiver.receivedContentParcels).hasSize(1)
        val receivedContent =
            WearWidgetRawContent.fromParcel(pushSysUiFakeReceiver.receivedContentParcels.single())
        assertThat(
                receivedContent.extras.getLong(WidgetUpdateClientImpl.CREATION_UPTIME_MILLIS_KEY)
            )
            .isEqualTo(67890L)
        assertThat(Bundle.EMPTY.isEmpty).isTrue()
    }

    @Test
    fun pushUpdate_queuesUpdatesWhileBinding_recordsTimestampAtCallTime() = runTest {
        val instanceId = WidgetInstanceId("ns", 1)
        val request = WearWidgetUpdateRequest(instanceId)
        val content1 = WearWidgetRawContent(byteArrayOf(1), Bundle.EMPTY)
        val content2 = WearWidgetRawContent(byteArrayOf(2), Bundle.EMPTY)
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())

        SystemClock.setCurrentTimeMillis(1000L)
        launch { updateClient.pushUpdate(appContext, request, content1) }
        runCurrent()

        SystemClock.setCurrentTimeMillis(2500L)
        launch { updateClient.pushUpdate(appContext, request, content2) }
        waitAllScopesIdle()

        assertThat(pushSysUiFakeReceiver.receivedContentParcels).hasSize(2)
        val received1 =
            WearWidgetRawContent.fromParcel(pushSysUiFakeReceiver.receivedContentParcels[0])
        val received2 =
            WearWidgetRawContent.fromParcel(pushSysUiFakeReceiver.receivedContentParcels[1])
        assertThat(received1.extras.getLong(WidgetUpdateClientImpl.CREATION_UPTIME_MILLIS_KEY))
            .isEqualTo(1000L)
        assertThat(received2.extras.getLong(WidgetUpdateClientImpl.CREATION_UPTIME_MILLIS_KEY))
            .isEqualTo(2500L)
    }

    @Test
    fun pushUpdate_queuesUpdatesWhileBinding() = runTest {
        val instanceId = WidgetInstanceId("ns", 1)
        val request = WearWidgetUpdateRequest(instanceId)
        val content1 = WearWidgetRawContent(byteArrayOf(1), Bundle.EMPTY)
        val content2 = WearWidgetRawContent(byteArrayOf(2), Bundle.EMPTY)
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())

        launch { updateClient.pushUpdate(appContext, request, content1) }
        launch { updateClient.pushUpdate(appContext, request, content2) }
        waitAllScopesIdle()

        assertThat(pushSysUiFakeReceiver.requestCount).isEqualTo(2)

        advanceTimeBy(WidgetUpdateBinder.IDLE_TIMEOUT_MS + 100L)
        waitAllScopesIdle()

        // Ensure that there was only one connection made.
        val shadowApp = shadowOf(appContext as Application?)
        assertThat(shadowApp.boundServiceConnections).isEmpty()
        assertThat(shadowApp.unboundServiceConnections).hasSize(1)
    }

    @Test
    fun pushUpdate_unbindsAfterCallback() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val instanceId = WidgetInstanceId("tiles", 1)
        val request = WearWidgetUpdateRequest(instanceId)
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        launch { updateClient.pushUpdate(appContext, request, content) }
        waitAllScopesIdle()

        advanceTimeBy(WidgetUpdateBinder.IDLE_TIMEOUT_MS + 100L)
        waitAllScopesIdle()

        val shadowApp = shadowOf(appContext as Application?)
        assertThat(shadowApp.boundServiceConnections).isEmpty()
        assertThat(shadowApp.unboundServiceConnections).hasSize(1)
    }

    @Test
    fun pushUpdate_throwsRuntimeException_onRemoteException() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val shadowApp = shadowOf(appContext as Application?)
        shadowApp.registerForPushBindService(
            STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
            exceptionPushUpdateService(),
        )

        val instanceId = WidgetInstanceId("ns", 1)
        val request = WearWidgetUpdateRequest(instanceId)
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        launch {
            try {
                updateClient.pushUpdate(appContext, request, content)
            } catch (e: Exception) {
                thrownException = e
            }
        }

        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(RuntimeException::class.java)
        assertThat(thrownException?.message).contains("Synchronous test error")
    }

    @Test
    fun pushUpdate_throwsRuntimeException_onErrorCallback() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val shadowApp = shadowOf(appContext as Application?)
        shadowApp.registerForPushBindService(
            STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
            errorPushUpdateService(),
        )

        val instanceId = WidgetInstanceId("ns", 1)
        val request = WearWidgetUpdateRequest(instanceId)
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        launch {
            try {
                updateClient.pushUpdate(appContext, request, content)
            } catch (e: Exception) {
                thrownException = e
            }
        }
        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(RuntimeException::class.java)
    }

    @Test
    fun pushUpdate_withInvalidRequestErrorCallback_throwsIllegalArgumentException() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val shadowApp = shadowOf(appContext as Application?)
        shadowApp.registerForPushBindService(
            STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
            invalidRequestErrorPushUpdateService(),
        )
        val instanceId = WidgetInstanceId("ns", 1)
        val request = WearWidgetUpdateRequest(instanceId)
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        launch {
            try {
                updateClient.pushUpdate(appContext, request, content)
            } catch (e: Exception) {
                thrownException = e
            }
        }
        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun pushUpdate_whenCallerCancelled_propagatesCancellationException() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val shadowApp = shadowOf(appContext as Application?)
        shadowApp.registerForPushBindService(
            STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
            neverRespondingPushUpdateService(),
        )

        val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        val job = launch {
            try {
                updateClient.pushUpdate(appContext, request, content)
            } catch (e: CancellationException) {
                thrownException = e
                throw e
            }
        }

        waitAllScopesIdle()
        job.cancel()
        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(CancellationException::class.java)
    }

    @Test
    fun pushUpdate_whenSysUiMissing_failsFastAndRecoversWhenAvailable() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        Settings.Global.putString(
            appContext.contentResolver,
            SYSUI_SETTINGS_KEY,
            "com.does.not.exist",
        )

        val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        launch {
            try {
                updateClient.pushUpdate(appContext, request, content)
            } catch (e: Exception) {
                thrownException = e
            }
        }
        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(IllegalStateException::class.java)
        assertThat(testScheduler.currentTime).isEqualTo(0L)

        // Immediately restore SysUI (within IDLE_TIMEOUT_MS) and verify no stale failure is cached.
        Settings.Global.putString(appContext.contentResolver, SYSUI_SETTINGS_KEY, null)
        launch { updateClient.pushUpdate(appContext, request, content) }
        waitAllScopesIdle()

        assertThat(pushSysUiFakeReceiver.requestCount).isEqualTo(1)
    }

    @Test
    fun pushUpdate_whenBindServiceReturnsFalse_failsFastAndUnbindsWithoutRetrying() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val fakeContext = FakeBindingContext(appContext) { _, _, _ -> false }

        val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        launch {
            try {
                updateClient.pushUpdate(fakeContext, request, content)
            } catch (e: Exception) {
                thrownException = e
            }
        }
        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(IllegalStateException::class.java)
        assertThat(testScheduler.currentTime).isEqualTo(0L)
        assertThat(fakeContext.bindCalls).isEqualTo(1)
        assertThat(fakeContext.unbindCalls).isEqualTo(1)
    }

    @Test
    fun pushUpdate_whenBindServiceThrowsSecurityException_failsFastAndUnbindsWithoutRetrying() =
        runTest {
            val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
            val fakeContext =
                FakeBindingContext(appContext) { _, _, _ -> throw SecurityException("Denied") }

            val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
            val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

            var thrownException: Throwable? = null
            launch {
                try {
                    updateClient.pushUpdate(fakeContext, request, content)
                } catch (e: Exception) {
                    thrownException = e
                }
            }
            waitAllScopesIdle()

            assertThat(thrownException).isInstanceOf(SecurityException::class.java)
            assertThat(testScheduler.currentTime).isEqualTo(0L)
            assertThat(fakeContext.bindCalls).isEqualTo(1)
            assertThat(fakeContext.unbindCalls).isEqualTo(1)
        }

    @Test
    fun pushUpdate_whenOnNullBinding_failsFastAndUnbinds() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val fakeContext =
            FakeBindingContext(appContext) { _, conn, _ ->
                conn.onNullBinding(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME)
                true
            }

        val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        launch {
            try {
                updateClient.pushUpdate(fakeContext, request, content)
            } catch (e: Exception) {
                thrownException = e
            }
        }
        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(IllegalStateException::class.java)
        assertThat(testScheduler.currentTime).isEqualTo(0L)
        assertThat(fakeContext.bindCalls).isEqualTo(1)
        assertThat(fakeContext.unbindCalls).isEqualTo(1)
    }

    @Test
    fun widgetUpdateBinder_whenAsInterfaceReturnsNull_failsFastAndUnbinds() = runTest {
        val fakeContext =
            FakeBindingContext(appContext) { _, conn, _ ->
                conn.onServiceConnected(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME, Binder())
                true
            }
        val binder =
            WidgetUpdateBinder<IWearWidgetUpdateRequester, Unit>(
                context = fakeContext,
                action = WidgetUpdateClientImpl.ACTION_BIND_UPDATE_REQUESTER,
                asInterface = { null },
                dispatcher = newTestDispatcher(),
                sendRequest = { _, _ -> },
            )

        var thrownException: Throwable? = null
        launch {
            try {
                binder.requestUpdate(Unit)
            } catch (e: Exception) {
                thrownException = e
            }
        }
        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(IllegalStateException::class.java)
        assertThat(testScheduler.currentTime).isEqualTo(0L)
        assertThat(fakeContext.bindCalls).isEqualTo(1)
        assertThat(fakeContext.unbindCalls).isEqualTo(1)
    }

    @Test
    fun pushUpdate_whenBindingNeverConnectsAndCancelled_unbindsAndNextCallRebinds() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        var shouldConnect = false
        val fakeContext =
            FakeBindingContext(appContext) { _, conn, _ ->
                if (shouldConnect) {
                    conn.onServiceConnected(
                        STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
                        pushSysUiFakeReceiver.asBinder(),
                    )
                }
                true
            }

        val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        val job = launch { updateClient.pushUpdate(fakeContext, request, content) }
        waitAllScopesIdle()
        job.cancel()
        waitAllScopesIdle()

        assertThat(fakeContext.bindCalls).isEqualTo(1)
        assertThat(fakeContext.unbindCalls).isEqualTo(1)

        shouldConnect = true
        launch { updateClient.pushUpdate(fakeContext, request, content) }
        waitAllScopesIdle()

        assertThat(fakeContext.bindCalls).isEqualTo(2)
        assertThat(pushSysUiFakeReceiver.requestCount).isEqualTo(1)
    }

    @Test
    fun pushUpdate_whenBindingDiesWhileConnecting_failsFastAndNextCallRebinds() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        var attempt = 0
        val fakeContext =
            FakeBindingContext(appContext) { _, conn, _ ->
                attempt++
                if (attempt == 1) {
                    conn.onBindingDied(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME)
                } else {
                    conn.onServiceConnected(
                        STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
                        pushSysUiFakeReceiver.asBinder(),
                    )
                }
                true
            }

        val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        launch {
            try {
                updateClient.pushUpdate(fakeContext, request, content)
            } catch (e: Exception) {
                thrownException = e
            }
        }
        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(IllegalStateException::class.java)
        assertThat(testScheduler.currentTime).isEqualTo(0L)
        assertThat(fakeContext.bindCalls).isEqualTo(1)
        assertThat(fakeContext.unbindCalls).isEqualTo(1)

        launch { updateClient.pushUpdate(fakeContext, request, content) }
        waitAllScopesIdle()

        assertThat(fakeContext.bindCalls).isEqualTo(2)
        assertThat(pushSysUiFakeReceiver.requestCount).isEqualTo(1)
    }

    @Test
    fun pushUpdate_concurrentCallersOnNullBinding_bothFailFastAndUnbindOnce() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        var pendingConnection: ServiceConnection? = null
        val fakeContext =
            FakeBindingContext(appContext) { _, conn, _ ->
                pendingConnection = conn
                true
            }

        val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        val exceptions = mutableListOf<Throwable>()
        repeat(2) {
            launch {
                try {
                    updateClient.pushUpdate(fakeContext, request, content)
                } catch (e: Exception) {
                    exceptions.add(e)
                }
            }
        }
        waitAllScopesIdle()

        pendingConnection!!.onNullBinding(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME)
        waitAllScopesIdle()

        assertThat(exceptions).hasSize(2)
        assertThat(exceptions[0]).isInstanceOf(IllegalStateException::class.java)
        assertThat(exceptions[1]).isInstanceOf(IllegalStateException::class.java)
        assertThat(exceptions[0]).isNotSameInstanceAs(exceptions[1])
        // Compare unwrapped root causes because JVM coroutine stack-trace recovery clones
        // IllegalStateException with the shared original exception as its cause.
        assertThat(exceptions[0].rootCause()).isNotSameInstanceAs(exceptions[1].rootCause())
        assertThat(testScheduler.currentTime).isEqualTo(0L)
        assertThat(fakeContext.bindCalls).isEqualTo(1)
        assertThat(fakeContext.unbindCalls).isEqualTo(1)
    }

    @Test
    fun pushUpdate_concurrentCallersWhenServiceDisconnectsInFlight_throwDistinctExceptions() =
        runTest {
            val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
            val neverRespondingService = neverRespondingPushUpdateService()
            var activeConnection: ServiceConnection? = null
            val fakeContext =
                FakeBindingContext(appContext) { _, conn, _ ->
                    activeConnection = conn
                    conn.onServiceConnected(
                        STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
                        neverRespondingService.asBinder(),
                    )
                    true
                }

            val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
            val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

            val exceptions = mutableListOf<Throwable>()
            repeat(2) {
                launch {
                    try {
                        updateClient.pushUpdate(fakeContext, request, content)
                    } catch (e: Exception) {
                        exceptions.add(e)
                    }
                }
            }
            waitAllScopesIdle()
            assertThat(neverRespondingService.requestCount).isEqualTo(2)

            activeConnection!!.onServiceDisconnected(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME)
            waitAllScopesIdle()

            assertThat(exceptions).hasSize(2)
            assertThat(exceptions[0]).isInstanceOf(IllegalStateException::class.java)
            assertThat(exceptions[1]).isInstanceOf(IllegalStateException::class.java)
            assertThat(exceptions[0]).isNotSameInstanceAs(exceptions[1])
            assertThat(exceptions[0].rootCause()).isNotSameInstanceAs(exceptions[1].rootCause())
            assertThat(fakeContext.bindCalls).isEqualTo(1)
            assertThat(fakeContext.unbindCalls).isEqualTo(1)
        }

    @Test
    fun pushUpdate_whenServiceDisconnectsInFlight_failsFastAndUnbindsOffCallbackThread() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val neverRespondingService = neverRespondingPushUpdateService()
        var activeConnection: ServiceConnection? = null
        val fakeContext =
            FakeBindingContext(appContext) { _, conn, _ ->
                activeConnection = conn
                conn.onServiceConnected(
                    STANDARD_SYSUI_RECEIVER_COMPONENT_NAME,
                    neverRespondingService.asBinder(),
                )
                true
            }

        val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        launch {
            try {
                updateClient.pushUpdate(fakeContext, request, content)
            } catch (e: Exception) {
                thrownException = e
            }
        }
        waitAllScopesIdle()

        assertThat(neverRespondingService.requestCount).isEqualTo(1)
        assertThat(thrownException).isNull()

        // Disconnect while request is awaiting IExecutionCallback.
        activeConnection!!.onServiceDisconnected(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME)
        // unbindService() should be dispatched onto the background dispatcher, not run inline.
        assertThat(fakeContext.unbindCalls).isEqualTo(0)

        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(IllegalStateException::class.java)
        assertThat(testScheduler.currentTime).isEqualTo(0L)
        assertThat(fakeContext.unbindCalls).isEqualTo(1)
    }

    @Test
    fun pushUpdate_whenBindingDiesInFlight_failsFastAndNextCallRebinds() = runTest {
        val updateClient = WidgetUpdateClientImpl(newTestDispatcher())
        val neverRespondingService = neverRespondingPushUpdateService()
        var activeConnection: ServiceConnection? = null
        var attempt = 0
        val fakeContext =
            FakeBindingContext(appContext) { _, conn, _ ->
                activeConnection = conn
                attempt++
                val service = if (attempt == 1) neverRespondingService else pushSysUiFakeReceiver
                conn.onServiceConnected(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME, service.asBinder())
                true
            }

        val request = WearWidgetUpdateRequest(WidgetInstanceId("ns", 1))
        val content = WearWidgetRawContent(byteArrayOf(), Bundle.EMPTY)

        var thrownException: Throwable? = null
        launch {
            try {
                updateClient.pushUpdate(fakeContext, request, content)
            } catch (e: Exception) {
                thrownException = e
            }
        }
        waitAllScopesIdle()

        activeConnection!!.onBindingDied(STANDARD_SYSUI_RECEIVER_COMPONENT_NAME)
        waitAllScopesIdle()

        assertThat(thrownException).isInstanceOf(IllegalStateException::class.java)
        assertThat(testScheduler.currentTime).isEqualTo(0L)
        assertThat(fakeContext.bindCalls).isEqualTo(1)
        assertThat(fakeContext.unbindCalls).isEqualTo(1)

        launch { updateClient.pushUpdate(fakeContext, request, content) }
        waitAllScopesIdle()

        assertThat(fakeContext.bindCalls).isEqualTo(2)
        assertThat(pushSysUiFakeReceiver.requestCount).isEqualTo(1)
    }

    private fun Throwable.rootCause(): Throwable = generateSequence(this) { it.cause }.last()

    private fun neverRespondingPushUpdateService() = BaseTestUpdateRequester { _ ->
        // Intentionally do not invoke callback.
    }

    private class FakeBindingContext(
        base: Context,
        private val onBind: (Intent, ServiceConnection, Int) -> Boolean,
    ) : ContextWrapper(base) {
        var bindCalls = 0
        var unbindCalls = 0

        override fun getApplicationContext(): Context = this

        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
            bindCalls++
            return onBind(service, conn, flags)
        }

        override fun unbindService(conn: ServiceConnection) {
            unbindCalls++
        }
    }

    private fun standardPushUpdateService() = BaseTestUpdateRequester { callback ->
        callback.onSuccess()
    }

    private fun errorPushUpdateService() = BaseTestUpdateRequester { callback ->
        callback.onError(123, "Test error")
    }

    private fun invalidRequestErrorPushUpdateService() = BaseTestUpdateRequester { callback ->
        callback.onError(
            IWearWidgetUpdateRequester.UPDATE_ERROR_CODE_INVALID_REQUEST_ERROR,
            "Invalid request",
        )
    }

    private fun exceptionPushUpdateService() = BaseTestUpdateRequester {
        throw android.os.RemoteException("Synchronous test error")
    }

    private class BaseTestUpdateRequester(private val runnable: (IExecutionCallback) -> Unit) :
        IWearWidgetUpdateRequester.Stub() {
        var requestCount = 0
        val receivedContentParcels = mutableListOf<WearWidgetRawContentParcel>()

        override fun getApiVersion() = API_VERSION

        override fun getInterfaceVersion() = VERSION

        override fun requestUpdate(
            requestParcel: WearWidgetUpdateRequestParcel,
            contentParcel: WearWidgetRawContentParcel,
            callback: IExecutionCallback,
        ) {
            requestCount++
            receivedContentParcels.add(contentParcel)
            runnable.invoke(callback)
        }
    }

    internal class LegacyUpdateService : TileUpdateRequesterService.Stub() {
        var requestedComponents = mutableListOf<ComponentName>()
        var requestedIds = mutableListOf<Int>()

        override fun getApiVersion() = API_VERSION

        override fun requestUpdate(component: ComponentName?, updateData: TileUpdateRequestData?) {
            if (component == null || updateData == null) {
                return
            }
            requestedComponents.add(component)
            val request = TileUpdateRequest.ADAPTER.decode(updateData.contents)
            request.tile_id?.let { requestedIds.add(it) }
        }
    }

    private companion object {
        const val SYSUI_SETTINGS_KEY = "clockwork_sysui_package"

        val STANDARD_SYSUI_RECEIVER_COMPONENT_NAME =
            ComponentName(WidgetUpdateBinder.DEFAULT_TARGET_SYSUI, "TileUpdateReceiver")
        val OTHER_SYSUI_RECEIVER_COMPONENT_NAME =
            ComponentName("my.awesome.sysui", "UpdateReceiver")
        val HOME_ACTIVITY_COMPONENT_NAME =
            ComponentName(OTHER_SYSUI_RECEIVER_COMPONENT_NAME.packageName, "HomeActivity")

        val TEST_PROVIDER_COMPONENT = ComponentName("some.package", "some.package.ClassName")
        val ANOTHER_TEST_PROVIDER_COMPONENT =
            ComponentName("some.other.package", "some.other.package.ClassName")

        fun ShadowApplication.registerForBindService(
            componentName: ComponentName,
            service: TileUpdateRequesterService.Stub,
        ) {
            val bindIntent =
                Intent(WidgetUpdateClientImpl.ACTION_BIND_UPDATE_REQUESTER_LEGACY).apply {
                    `package` = componentName.packageName
                    component = componentName
                }
            this.setComponentNameAndServiceForBindServiceForIntent(
                bindIntent,
                componentName,
                service.asBinder(),
            )
        }

        fun ShadowApplication.registerForPushBindService(
            componentName: ComponentName,
            service: IWearWidgetUpdateRequester.Stub,
        ) {
            val bindIntent =
                Intent(WidgetUpdateClientImpl.ACTION_BIND_UPDATE_REQUESTER).apply {
                    `package` = componentName.packageName
                    component = componentName
                }
            this.setComponentNameAndServiceForBindServiceForIntent(
                bindIntent,
                componentName,
                service.asBinder(),
            )
        }
    }
}
