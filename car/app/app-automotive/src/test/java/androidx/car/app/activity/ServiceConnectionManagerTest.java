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

package androidx.car.app.activity;

import static android.os.Looper.getMainLooper;

import static androidx.car.app.SessionInfo.DEFAULT_SESSION_INFO;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.RemoteException;
import android.util.Log;

import androidx.car.app.HandshakeInfo;
import androidx.car.app.SessionInfoIntentEncoder;
import androidx.car.app.activity.renderer.ICarAppActivity;
import androidx.car.app.activity.renderer.IRendererService;
import androidx.car.app.serialization.Bundleable;
import androidx.car.app.serialization.BundlerException;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.internal.DoNotInstrument;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPackageManager;

/** Tests for {@link ServiceConnectionManager}. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Config.TARGET_SDK})
@DoNotInstrument
public class ServiceConnectionManagerTest {

    private static final int TEST_DISPLAY_ID = 123;
    private static final Intent TEST_INTENT = new Intent("Test");

    private final ComponentName mRendererComponent = new ComponentName(
            ApplicationProvider.getApplicationContext(), getClass().getName());

    private final String mFakeCarAppServiceClass = "com.fake.FakeCarAppService";
    private final ComponentName mFakeCarAppServiceComponent = new ComponentName(
            ApplicationProvider.getApplicationContext(), mFakeCarAppServiceClass);
    private final IRendererService mRenderService = mock(IRendererService.class);
    private final RenderServiceDelegate mRenderServiceDelegate =
            new RenderServiceDelegate(mRenderService);
    private final CarAppViewModel mViewModel =
            new CarAppViewModel(ApplicationProvider.getApplicationContext(),
                    mFakeCarAppServiceComponent, DEFAULT_SESSION_INFO);
    private final ServiceConnectionManager mServiceConnectionManager =
            mViewModel.getServiceConnectionManager();
    private final ShadowLooper mMainLooper = shadowOf(getMainLooper());

    private void setupCarAppActivityForTesting() {
        setupCarAppActivityForTesting(true);
    }

    private void setupCarAppActivityForTesting(boolean registerHost) {
        try {
            Application app = ApplicationProvider.getApplicationContext();

            if (registerHost) {
                // Register fake renderer service which will be simulated by {@code mRenderService}.
                PackageManager packageManager = app.getPackageManager();
                ShadowPackageManager spm = shadowOf(packageManager);
                spm.addServiceIfNotPresent(mRendererComponent);
                spm.addIntentFilterForService(mRendererComponent,
                        new IntentFilter(CarAppActivity.ACTION_RENDER));
            }

            when(mRenderService.initialize(any(ICarAppActivity.class),
                    any(ComponentName.class),
                    anyInt())).thenReturn(true);
            when(mRenderService.onNewIntent(any(Intent.class), any(ComponentName.class),
                    anyInt())).thenReturn(true);
            when(mRenderService.performHandshake(any(ComponentName.class), anyInt())).thenReturn(
                    Bundleable.create(new HandshakeInfo("", CarAppApiLevels.getLatest())));

            ShadowApplication sa = shadowOf(app);
            sa.setComponentNameAndServiceForBindService(mRendererComponent, mRenderServiceDelegate);
        } catch (Exception e) {
            fail(Log.getStackTraceString(e));
        }
    }

    @Test
    public void testIsBound_serviceNotNull_returnsTrue() {
        mServiceConnectionManager.setRendererService(mock(IRendererService.class));
        assertThat(mServiceConnectionManager.isBound()).isTrue();
    }

    @Test
    public void testIsBound_serviceIsNull_returnsFalse() {
        mServiceConnectionManager.setRendererService(null);
        assertThat(mServiceConnectionManager.isBound()).isFalse();
    }

    @Test
    public void testBind_unbound_bindsToRenderer() {
        setupCarAppActivityForTesting();
        ICarAppActivity iCarAppActivity = mock(ICarAppActivity.class);
        ArgumentCaptor<Intent> intentArgumentCaptor = ArgumentCaptor.forClass(Intent.class);
        mServiceConnectionManager.bind(TEST_INTENT, iCarAppActivity, TEST_DISPLAY_ID);
        mMainLooper.idle();
        try {
            assertThat(mViewModel.getState().getValue()).isEqualTo(CarAppViewModel.State.CONNECTED);
            assertThat(mViewModel.getError().getValue()).isNull();
            verify(mRenderService).initialize(iCarAppActivity, mFakeCarAppServiceComponent,
                    TEST_DISPLAY_ID);
            verify(mRenderService).onNewIntent(intentArgumentCaptor.capture(),
                    eq(mFakeCarAppServiceComponent),
                    eq(TEST_DISPLAY_ID));
        } catch (RemoteException e) {
            fail(Log.getStackTraceString(e));
        }
        assertThat(mServiceConnectionManager.isBound()).isTrue();
        assertThat(intentArgumentCaptor.getValue()).isEqualTo(TEST_INTENT);
        assertThat(intentArgumentCaptor.getValue().getExtras()).isNotNull();

        assertThat(SessionInfoIntentEncoder.decode(intentArgumentCaptor.getValue())).isEqualTo(
                DEFAULT_SESSION_INFO);
    }

    @Test
    @Config(sdk = {Build.VERSION_CODES.UPSIDE_DOWN_CAKE, Config.TARGET_SDK})
    public void testBind_api34AndAbove_includesAllowActivityStartsFlag() {
        int capturedFlags = bindAndCaptureFlags();

        assertThat(capturedFlags)
                .isEqualTo(
                        Context.BIND_AUTO_CREATE
                                | Context.BIND_INCLUDE_CAPABILITIES
                                | Context.BIND_ALLOW_ACTIVITY_STARTS);
    }

    @Test
    @Config(sdk = {Build.VERSION_CODES.TIRAMISU})
    public void testBind_belowApi34_omitsAllowActivityStartsFlag() {
        int capturedFlags = bindAndCaptureFlags();

        assertThat(capturedFlags)
                .isEqualTo(Context.BIND_AUTO_CREATE | Context.BIND_INCLUDE_CAPABILITIES);
    }

    private int bindAndCaptureFlags() {
        setupCarAppActivityForTesting();
        int[] capturedFlags = new int[1];
        Context context =
                new ContextWrapper(ApplicationProvider.getApplicationContext()) {
                    @Override
                    public boolean bindService(Intent service, ServiceConnection conn, int flags) {
                        capturedFlags[0] = flags;
                        return super.bindService(service, conn, flags);
                    }
                };
        ServiceConnectionManager manager =
                new ServiceConnectionManager(
                        context,
                        mFakeCarAppServiceComponent,
                        DEFAULT_SESSION_INFO,
                        mock(ServiceConnectionManager.ServiceConnectionListener.class));

        manager.bind(TEST_INTENT, mock(ICarAppActivity.class), TEST_DISPLAY_ID);
        mMainLooper.idle();
        assertThat(manager.isBound()).isTrue();
        return capturedFlags[0];
    }

    @Test
    public void testBind_missingHost_errors() {
        setupCarAppActivityForTesting(false);
        ICarAppActivity iCarAppActivity = mock(ICarAppActivity.class);

        mViewModel.bind(TEST_INTENT, iCarAppActivity, TEST_DISPLAY_ID);
        mMainLooper.idle();
        assertThat(mViewModel.getState().getValue()).isEqualTo(CarAppViewModel.State.ERROR);
        assertThat(mViewModel.getError().getValue())
                .isEqualTo(ErrorHandler.ErrorType.HOST_NOT_FOUND);
        assertThat(mServiceConnectionManager.isBound()).isFalse();
    }

    @Test
    public void testBind_bound_doesNotRebound() {
        setupCarAppActivityForTesting();
        ICarAppActivity iCarAppActivity = mock(ICarAppActivity.class);

        IRendererService renderService = createMockRendererService();
        mServiceConnectionManager.setRendererService(renderService);
        mServiceConnectionManager.bind(TEST_INTENT, iCarAppActivity, TEST_DISPLAY_ID);
        mMainLooper.idle();
        try {
            assertThat(mViewModel.getState().getValue()).isEqualTo(CarAppViewModel.State.CONNECTED);
            assertThat(mViewModel.getError().getValue()).isNull();
            verify(mRenderService, never()).initialize(iCarAppActivity, mFakeCarAppServiceComponent,
                    TEST_DISPLAY_ID);
            verify(mRenderService, never()).onNewIntent(TEST_INTENT, mFakeCarAppServiceComponent,
                    TEST_DISPLAY_ID);
        } catch (RemoteException e) {
            fail(Log.getStackTraceString(e));
        }
        assertThat(mServiceConnectionManager.isBound()).isTrue();
    }

    @Test
    public void testBind_bound_initializes() {
        setupCarAppActivityForTesting();
        ICarAppActivity iCarAppActivity = mock(ICarAppActivity.class);

        IRendererService renderService = createMockRendererService();

        mServiceConnectionManager.setRendererService(renderService);
        mServiceConnectionManager.bind(TEST_INTENT, iCarAppActivity, TEST_DISPLAY_ID);
        mMainLooper.idle();

        try {
            assertThat(mViewModel.getState().getValue()).isEqualTo(CarAppViewModel.State.CONNECTED);
            assertThat(mViewModel.getError().getValue()).isNull();
            verify(renderService).initialize(iCarAppActivity, mFakeCarAppServiceComponent,
                    TEST_DISPLAY_ID);
            verify(renderService).onNewIntent(TEST_INTENT, mFakeCarAppServiceComponent,
                    TEST_DISPLAY_ID);
            verify(renderService).performHandshake(mFakeCarAppServiceComponent,
                    CarAppApiLevels.getLatest());
        } catch (RemoteException e) {
            fail(Log.getStackTraceString(e));
        }
        assertThat(mServiceConnectionManager.getHandshakeInfo().getHostCarAppApiLevel()).isEqualTo(
                CarAppApiLevels.getLatest());
        assertThat(mServiceConnectionManager.isBound()).isTrue();
    }

    @Test
    public void testBind_hostDoesNotSupportHandshake_usesMinLevel() throws RemoteException {
        setupCarAppActivityForTesting();
        ICarAppActivity iCarAppActivity = mock(ICarAppActivity.class);

        IRendererService renderService = createMockRendererService();
        when(renderService.performHandshake(any(ComponentName.class), anyInt())).thenThrow(
                new SecurityException());

        mServiceConnectionManager.setRendererService(renderService);
        mServiceConnectionManager.bind(TEST_INTENT, iCarAppActivity, TEST_DISPLAY_ID);
        mMainLooper.idle();

        try {
            assertThat(mViewModel.getState().getValue()).isEqualTo(CarAppViewModel.State.CONNECTED);
            assertThat(mViewModel.getError().getValue()).isNull();
            verify(renderService).initialize(iCarAppActivity, mFakeCarAppServiceComponent,
                    TEST_DISPLAY_ID);
            verify(renderService).onNewIntent(TEST_INTENT, mFakeCarAppServiceComponent,
                    TEST_DISPLAY_ID);
            verify(renderService).performHandshake(mFakeCarAppServiceComponent,
                    CarAppApiLevels.getLatest());
        } catch (RemoteException e) {
            fail(Log.getStackTraceString(e));
        }
        assertThat(mServiceConnectionManager.getHandshakeInfo().getHostCarAppApiLevel()).isEqualTo(
                CarAppApiLevels.getOldest());
        assertThat(mServiceConnectionManager.isBound()).isTrue();
    }

    @Test
    public void testBind_bound_noRebound() {
        setupCarAppActivityForTesting();
        ICarAppActivity iCarAppActivity = mock(ICarAppActivity.class);
        IRendererService renderService = createMockRendererService();

        mServiceConnectionManager.setRendererService(renderService);
        mServiceConnectionManager.bind(TEST_INTENT, iCarAppActivity, TEST_DISPLAY_ID);
        mMainLooper.idle();
        try {
            assertThat(mViewModel.getState().getValue()).isEqualTo(CarAppViewModel.State.CONNECTED);
            assertThat(mViewModel.getError().getValue()).isNull();
            verify(mRenderService, never()).initialize(iCarAppActivity, mFakeCarAppServiceComponent,
                    TEST_DISPLAY_ID);
            verify(mRenderService, never()).onNewIntent(TEST_INTENT, mFakeCarAppServiceComponent,
                    TEST_DISPLAY_ID);
        } catch (RemoteException e) {
            fail(Log.getStackTraceString(e));
        }
        assertThat(mServiceConnectionManager.isBound()).isTrue();
    }

    @Test
    public void testBind_unbound_failure() {
        setupCarAppActivityForTesting();
        ICarAppActivity iCarAppActivity = mock(ICarAppActivity.class);

        try {
            when(mRenderService.initialize(any(ICarAppActivity.class),
                    any(ComponentName.class),
                    anyInt())).thenReturn(false);
        } catch (RemoteException e) {
            fail(Log.getStackTraceString(e));
        }

        mServiceConnectionManager.bind(TEST_INTENT, iCarAppActivity, TEST_DISPLAY_ID);
        mMainLooper.idle();

        assertThat(mViewModel.getError().getValue())
                .isEqualTo(ErrorHandler.ErrorType.HOST_ERROR);
    }

    @Test
    public void testUnBind_bound_terminate() {
        setupCarAppActivityForTesting();

        IRendererService renderService = mock(IRendererService.class);
        mServiceConnectionManager.setRendererService(renderService);
        mServiceConnectionManager.unbind();
        mMainLooper.idle();

        try {
            verify(renderService).terminate(mFakeCarAppServiceComponent);
        } catch (RemoteException e) {
            fail(Log.getStackTraceString(e));
        }

        assertThat(mServiceConnectionManager.isBound()).isFalse();
    }

    @Test
    public void testUnBind_unbound_doNothing() {
        setupCarAppActivityForTesting();

        mServiceConnectionManager.unbind();
        mMainLooper.idle();

        try {
            verify(mRenderService, never()).terminate(mFakeCarAppServiceComponent);
        } catch (RemoteException e) {
            fail(Log.getStackTraceString(e));
        }

        assertThat(mServiceConnectionManager.isBound()).isFalse();
    }

    private IRendererService createMockRendererService() {
        IRendererService renderService = mock(IRendererService.class);
        try {
            when(renderService.initialize(any(ICarAppActivity.class),
                    any(ComponentName.class),
                    anyInt())).thenReturn(true);
            when(renderService.onNewIntent(any(Intent.class), any(ComponentName.class),
                    anyInt())).thenReturn(true);
            when(renderService.performHandshake(any(ComponentName.class), anyInt())).thenReturn(
                    Bundleable.create(new HandshakeInfo("", CarAppApiLevels.getLatest())));
        } catch (RemoteException | BundlerException e) {
            fail(Log.getStackTraceString(e));
        }
        return renderService;
    }
}
