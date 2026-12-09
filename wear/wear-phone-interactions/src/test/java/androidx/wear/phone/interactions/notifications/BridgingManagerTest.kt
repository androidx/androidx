/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.wear.phone.interactions.notifications

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.RemoteException
import android.support.wearable.notifications.IBridgingManagerService
import androidx.wear.phone.interactions.WearPhoneInteractionsTestRunner
import com.google.common.truth.Truth.assertThat
import java.util.Arrays
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.robolectric.annotation.internal.DoNotInstrument

/** Unit tests for [BridgingManager]. */
@RunWith(WearPhoneInteractionsTestRunner::class)
@org.robolectric.annotation.Config(sdk = [org.robolectric.annotation.Config.TARGET_SDK])
@DoNotInstrument // Needed because it is defined in the "android" package.
public class BridgingManagerTest {

    private val mContext: Context = mock(Context::class.java)
    private val packageManager: PackageManager = mock(PackageManager::class.java)

    init {
        `when`(mContext.packageName).thenReturn(PACKAGE_NAME)
        `when`(mContext.packageManager).thenReturn(packageManager)
        `when`(packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(true)
    }

    @Test
    public fun disableBridging() {
        val bridgingConfig = BridgingConfig.Builder(mContext, false).build()

        assertThat(bridgingConfig).isEqualTo(BridgingConfig(PACKAGE_NAME, false, HashSet()))

        // Test that conversion to and from bundle works as expected.
        assertThat(BridgingConfig.fromBundle(bridgingConfig.toBundle(mContext)))
            .isEqualTo(bridgingConfig)
    }

    @Test
    public fun enableBridging() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).build()

        assertThat(bridgingConfig).isEqualTo(BridgingConfig(PACKAGE_NAME, true, HashSet()))

        // Test that conversion to and from bundle works as expected.
        assertThat(BridgingConfig.fromBundle(bridgingConfig.toBundle(mContext)))
            .isEqualTo(bridgingConfig)
    }

    @Test
    public fun bridgingEnableByDefault() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).build()

        assertThat(bridgingConfig).isEqualTo(BridgingConfig(PACKAGE_NAME, true, HashSet()))

        // Test that conversion to and from bundle works as expected.
        assertThat(BridgingConfig.fromBundle(bridgingConfig.toBundle(mContext)))
            .isEqualTo(bridgingConfig)
    }

    @Test
    public fun addTagsWithoutSettingBridging() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).addExcludedTag("foo").build()

        assertThat(bridgingConfig)
            .isEqualTo(BridgingConfig(PACKAGE_NAME, true, HashSet(listOf("foo"))))

        // Test that conversion to and from bundle works as expected.
        assertThat(BridgingConfig.fromBundle(bridgingConfig.toBundle(mContext)))
            .isEqualTo(bridgingConfig)
    }

    @Test
    public fun disableBridgingWithTagsInSeparateCalls() {
        val bridgingConfig =
            BridgingConfig.Builder(mContext, false)
                .addExcludedTag("foo")
                .addExcludedTag("bar")
                .addExcludedTag("foo")
                .build()

        assertThat(bridgingConfig)
            .isEqualTo(BridgingConfig(PACKAGE_NAME, false, HashSet(Arrays.asList("foo", "bar"))))

        // Test that conversion to and from bundle works as expected.
        assertThat(BridgingConfig.fromBundle(bridgingConfig.toBundle(mContext)))
            .isEqualTo(bridgingConfig)
    }

    @Test
    public fun disableBridgingWithTagsInOneCall() {
        val bridgingConfig =
            BridgingConfig.Builder(mContext, false)
                .addExcludedTags(Arrays.asList("foo", "bar", "foo"))
                .build()

        assertThat(bridgingConfig)
            .isEqualTo(BridgingConfig(PACKAGE_NAME, false, HashSet(Arrays.asList("foo", "bar"))))

        // Test that conversion to and from bundle works as expected.
        assertThat(BridgingConfig.fromBundle(bridgingConfig.toBundle(mContext)))
            .isEqualTo(bridgingConfig)
    }

    @Test
    public fun disableBridgingWithTagsInMixOfCalls() {
        val bridgingConfig =
            BridgingConfig.Builder(mContext, false)
                .addExcludedTag("123")
                .addExcludedTags(Arrays.asList("foo", "bar", "foo"))
                .addExcludedTags(Arrays.asList("foo", "bar", "abc"))
                .addExcludedTag("aaa")
                .addExcludedTag("foo")
                .build()

        assertThat(bridgingConfig)
            .isEqualTo(
                BridgingConfig(
                    PACKAGE_NAME,
                    false,
                    HashSet(Arrays.asList("foo", "bar", "123", "aaa", "abc")),
                )
            )

        // Test that conversion to and from bundle works as expected.
        assertThat(BridgingConfig.fromBundle(bridgingConfig.toBundle(mContext)))
            .isEqualTo(bridgingConfig)
    }

    @Test
    public fun setConfig_bindsSendsConfigAndUnbinds() {
        val bridgingConfig = BridgingConfig.Builder(mContext, false).addExcludedTag("foo").build()
        val connection = bindAndCaptureConnection(bridgingConfig)
        val fakeService = FakeBridgingManagerService()

        connection.onServiceConnected(SERVICE_COMPONENT, fakeService)

        assertThat(fakeService.receivedConfig).isEqualTo(bridgingConfig)
        verify(mContext).unbindService(connection)
    }

    @Test
    public fun setConfig_onServiceConnected_unbindThrowsNoSuchElementException_doesNotThrow() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).build()
        val connection = bindAndCaptureConnection(bridgingConfig)
        val fakeService = FakeBridgingManagerService()
        doThrow(NoSuchElementException("Death link does not exist (NAME_NOT_FOUND)"))
            .`when`(mContext)
            .unbindService(connection)

        connection.onServiceConnected(SERVICE_COMPONENT, fakeService)

        assertThat(fakeService.receivedConfig).isEqualTo(bridgingConfig)
        verify(mContext).unbindService(connection)
    }

    @Test
    public fun setConfig_onServiceConnected_unbindThrowsIllegalArgumentException_doesNotThrow() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).build()
        val connection = bindAndCaptureConnection(bridgingConfig)
        val fakeService = FakeBridgingManagerService()
        doThrow(IllegalArgumentException("Service not registered"))
            .`when`(mContext)
            .unbindService(connection)

        connection.onServiceConnected(SERVICE_COMPONENT, fakeService)

        assertThat(fakeService.receivedConfig).isEqualTo(bridgingConfig)
        verify(mContext).unbindService(connection)
    }

    @Test
    public fun setConfig_onServiceConnected_unbindThrowsIllegalStateException_doesNotThrow() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).build()
        val connection = bindAndCaptureConnection(bridgingConfig)
        val fakeService = FakeBridgingManagerService()
        doThrow(IllegalStateException("Invalid state")).`when`(mContext).unbindService(connection)

        connection.onServiceConnected(SERVICE_COMPONENT, fakeService)

        assertThat(fakeService.receivedConfig).isEqualTo(bridgingConfig)
        verify(mContext).unbindService(connection)
    }

    @Test
    public fun setConfig_onServiceConnected_unbindThrowsUnexpectedException_rethrows() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).build()
        val connection = bindAndCaptureConnection(bridgingConfig)
        val fakeService = FakeBridgingManagerService()
        doThrow(SecurityException("Unexpected security failure"))
            .`when`(mContext)
            .unbindService(connection)

        assertThrows(SecurityException::class.java) {
            connection.onServiceConnected(SERVICE_COMPONENT, fakeService)
        }
    }

    @Test
    public fun setConfig_onServiceConnected_setBridgingConfigThrows_stillUnbinds() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).build()
        val connection = bindAndCaptureConnection(bridgingConfig)
        val expectedCause = IllegalStateException("Remote failure")
        val remoteException = RemoteException("Failed").apply { initCause(expectedCause) }
        val fakeService = FakeBridgingManagerService(throwOnSetConfig = remoteException)

        val thrown =
            assertThrows(IllegalStateException::class.java) {
                connection.onServiceConnected(SERVICE_COMPONENT, fakeService)
            }

        assertThat(thrown).isSameInstanceAs(expectedCause)
        verify(mContext).unbindService(connection)
    }

    @Test
    public fun setConfig_onServiceDisconnected_unbindThrowsNoSuchElementException_doesNotThrow() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).build()
        val connection = bindAndCaptureConnection(bridgingConfig)
        doThrow(NoSuchElementException("Death link does not exist (NAME_NOT_FOUND)"))
            .`when`(mContext)
            .unbindService(connection)

        connection.onServiceDisconnected(SERVICE_COMPONENT)

        verify(mContext).unbindService(connection)
    }

    @Test
    public fun setConfig_bindServiceFails_unbindThrowsIllegalArgumentException_throwsRuntimeException() {
        val bridgingConfig = BridgingConfig.Builder(mContext, true).build()
        `when`(
                mContext.bindService(
                    any<Intent>(),
                    any<ServiceConnection>(),
                    eq(Context.BIND_AUTO_CREATE),
                )
            )
            .thenReturn(false)
        doThrow(IllegalArgumentException("Service not registered"))
            .`when`(mContext)
            .unbindService(any<ServiceConnection>())

        val thrown =
            assertThrows(RuntimeException::class.java) {
                BridgingManager.fromContext(mContext).setConfig(bridgingConfig)
            }

        assertThat(thrown).hasMessageThat().isEqualTo("BridgingManager: Failed to bind service")
        verify(mContext).unbindService(any<ServiceConnection>())
    }

    private fun bindAndCaptureConnection(bridgingConfig: BridgingConfig): ServiceConnection {
        `when`(
                mContext.bindService(
                    any<Intent>(),
                    any<ServiceConnection>(),
                    eq(Context.BIND_AUTO_CREATE),
                )
            )
            .thenReturn(true)
        BridgingManager.fromContext(mContext).setConfig(bridgingConfig)
        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(mContext)
            .bindService(any<Intent>(), connectionCaptor.capture(), eq(Context.BIND_AUTO_CREATE))
        return connectionCaptor.firstValue
    }

    private class FakeBridgingManagerService(private val throwOnSetConfig: Throwable? = null) :
        IBridgingManagerService.Stub() {
        var receivedConfig: BridgingConfig? = null

        override fun getApiVersion(): Int = IBridgingManagerService.API_VERSION

        override fun setBridgingConfig(bridgingConfigBundle: Bundle) {
            throwOnSetConfig?.let { throw it }
            receivedConfig = BridgingConfig.fromBundle(bridgingConfigBundle)
        }

        override fun getInterfaceVersion(): Int = VERSION
    }

    private companion object {
        private const val PACKAGE_NAME = "foo_package"
        private val SERVICE_COMPONENT =
            ComponentName("com.google.android.wearable.app", "BridgingManagerService")
    }
}
