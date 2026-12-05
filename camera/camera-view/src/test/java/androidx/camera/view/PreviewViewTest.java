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

package androidx.camera.view;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.os.Build;
import android.util.Size;
import android.view.Display;
import android.view.Surface;
import android.view.Window;
import android.widget.FrameLayout;

import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCapture.ScreenFlash;
import androidx.camera.core.SurfaceRequest;
import androidx.camera.core.impl.CameraExtensionMode;
import androidx.camera.core.impl.Identifier;
import androidx.camera.core.impl.SessionProcessor;
import androidx.camera.core.impl.utils.executor.CameraXExecutors;
import androidx.camera.testing.fakes.FakeCamera;
import androidx.camera.testing.fakes.FakeCameraInfoInternal;
import androidx.camera.testing.impl.fakes.FakeCameraConfig;
import androidx.camera.testing.impl.fakes.FakeSessionProcessor;
import androidx.camera.view.internal.compat.quirk.QuirkInjector;
import androidx.camera.view.internal.compat.quirk.SurfaceViewNotCroppedByParentQuirk;
import androidx.camera.view.internal.compat.quirk.SurfaceViewStretchedQuirk;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowWindow;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Config.ALL_SDKS})
public class PreviewViewTest {
    private final Context mAppContext = ApplicationProvider.getApplicationContext();
    private PreviewView mPreviewView;
    private Window mWindow;

    @Before
    public void setUp() {
        mPreviewView = new PreviewView(mAppContext);
        mWindow = ShadowWindow.create(mAppContext);
    }

    @After
    public void tearDown() {
        QuirkInjector.clear();
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.N_MR1)
    public void surfaceViewNormal_useSurfaceView() {
        // Assert: SurfaceView is used.
        assertThat(PreviewView.shouldUseTextureView(
                createSurfaceRequestCompatibleWithSurfaceView(),
                PreviewView.ImplementationMode.PERFORMANCE)).isFalse();
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    public void noCameraTransform_useSurfaceView() {
        // Assert: SurfaceView is used, since it can apply the remaining rotation on API 29+.
        assertThat(PreviewView.shouldUseTextureView(
                createSurfaceRequestWithoutCameraTransform(),
                PreviewView.ImplementationMode.PERFORMANCE)).isFalse();
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.N_MR1, maxSdk = Build.VERSION_CODES.P)
    public void noCameraTransformBelowApi29_useTextureView() {
        // Assert: TextureView is used, since SurfaceView can't apply the remaining rotation.
        assertThat(PreviewView.shouldUseTextureView(
                createSurfaceRequestWithoutCameraTransform(),
                PreviewView.ImplementationMode.PERFORMANCE)).isTrue();
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.N_MR1, maxSdk = Build.VERSION_CODES.P)
    public void noCameraTransformBelowApi29_notReuseSurfaceViewImplementation() {
        // Arrange:
        FrameLayout parent = new FrameLayout(ApplicationProvider.getApplicationContext());
        PreviewTransformation transformation = new PreviewTransformation();

        // Assert:
        assertThat(PreviewView.shouldReuseImplementation(
                new SurfaceViewImplementation(parent, transformation),
                createSurfaceRequestWithoutCameraTransform(),
                PreviewView.ImplementationMode.PERFORMANCE)).isFalse();
    }

    @Test
    public void surfaceViewStretchedQuirk_useTextureView() {
        // Arrange:
        QuirkInjector.inject(new SurfaceViewStretchedQuirk());

        // Assert: TextureView is used even the SurfaceRequest is compatible with SurfaceView.
        assertThat(PreviewView.shouldUseTextureView(
                createSurfaceRequestCompatibleWithSurfaceView(),
                PreviewView.ImplementationMode.PERFORMANCE)).isTrue();
    }

    @Test
    public void surfaceViewNotCroppedQuirk_useTextureView() {
        // Arrange:
        QuirkInjector.inject(new SurfaceViewNotCroppedByParentQuirk());

        // Assert: TextureView is used even the SurfaceRequest is compatible with SurfaceView.
        assertThat(PreviewView.shouldUseTextureView(
                createSurfaceRequestCompatibleWithSurfaceView(),
                PreviewView.ImplementationMode.PERFORMANCE)).isTrue();
    }

    @Test
    @Config(sdk = {Build.VERSION_CODES.TIRAMISU})
    public void surfaceViewExtensionSessionQuirk_withExtension_useTextureView() {
        // Assert: TextureView is used when Extension is enabled on API 33 where
        // SurfaceViewNotSupportedInExtensionSessionQuirk is loaded.
        assertThat(PreviewView.shouldUseTextureView(
                createSurfaceRequestCompatibleWithSurfaceView(/* isExtensionEnabled= */ true),
                PreviewView.ImplementationMode.PERFORMANCE)).isTrue();
    }

    @Test
    @Config(sdk = {Build.VERSION_CODES.TIRAMISU})
    public void surfaceViewExtensionSessionQuirk_withoutExtension_useSurfaceView() {
        // Assert: SurfaceView is still used when Extension is not enabled even if
        // SurfaceViewNotSupportedInExtensionSessionQuirk is loaded on API 33.
        assertThat(PreviewView.shouldUseTextureView(
                createSurfaceRequestCompatibleWithSurfaceView(/* isExtensionEnabled= */ false),
                PreviewView.ImplementationMode.PERFORMANCE)).isFalse();
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    public void surfaceViewNoExtensionSessionQuirk_withExtension_useSurfaceView() {
        // Assert: SurfaceView is used on API 34+ where the quirk is not loaded even when
        // Extension is enabled.
        assertThat(PreviewView.shouldUseTextureView(
                createSurfaceRequestCompatibleWithSurfaceView(/* isExtensionEnabled= */ true),
                PreviewView.ImplementationMode.PERFORMANCE)).isFalse();
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.N_MR1)
    public void surfaceView_reuseImplementation() {
        // Arrange:
        FrameLayout parent = new FrameLayout(ApplicationProvider.getApplicationContext());
        PreviewTransformation transformation = new PreviewTransformation();

        // Assert: The implementation should be reused if it is a SurfaceViewImplementation and
        //         other requirements are compatible with SurfaceView.
        assertThat(PreviewView.shouldReuseImplementation(
                new SurfaceViewImplementation(parent, transformation),
                createSurfaceRequestCompatibleWithSurfaceView(),
                PreviewView.ImplementationMode.PERFORMANCE)).isTrue();
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.N_MR1)
    public void surfaceView_notReuseImplementation_whenNull() {
        // Assert: The implementation should not be reused if it is null.
        assertThat(PreviewView.shouldReuseImplementation(
                null,
                createSurfaceRequestCompatibleWithSurfaceView(),
                PreviewView.ImplementationMode.PERFORMANCE)).isFalse();
    }

    @Test
    public void textureView_notReuseImplementation() {
        // Arrange:
        FrameLayout parent = new FrameLayout(ApplicationProvider.getApplicationContext());
        PreviewTransformation transformation = new PreviewTransformation();

        // Assert: The implementation should not be reused if it is a TextureViewImplementation.
        assertThat(PreviewView.shouldReuseImplementation(
                new TextureViewImplementation(parent, transformation),
                createSurfaceRequestCompatibleWithSurfaceView(),
                PreviewView.ImplementationMode.COMPATIBLE)).isFalse();
    }

    @Test(expected = IllegalArgumentException.class)
    public void setFrameUpdateListener_afterPerformanceModeSet() {
        PreviewView previewView = new PreviewView(ApplicationProvider.getApplicationContext());
        previewView.setImplementationMode(PreviewView.ImplementationMode.PERFORMANCE);

        previewView.setFrameUpdateListener(CameraXExecutors.mainThreadExecutor(),
                (timestamp) -> {});
    }

    @Test(expected = IllegalArgumentException.class)
    public void setFrameUpdateListener_beforePerformanceModeSet() {
        PreviewView previewView = new PreviewView(ApplicationProvider.getApplicationContext());
        previewView.setFrameUpdateListener(CameraXExecutors.mainThreadExecutor(),
                (timestamp) -> {});
        previewView.setImplementationMode(PreviewView.ImplementationMode.PERFORMANCE);
    }

    @Test
    public void canCreateValidScreenFlashImpl() {
        ScreenFlash screenFlash = createScreenFlash(false);
        assertThat(screenFlash).isNotNull();
    }

    @Test
    public void validScreenFlashSetToCameraController_whenWindowSetAndThenControllerSet() {
        CameraController cameraController = new LifecycleCameraController(mAppContext);

        mPreviewView.setScreenFlashWindow(mWindow);
        mPreviewView.setController(cameraController);

        assertThat(cameraController.getScreenFlashUiInfoByPriority()).isNotNull();
        assertThat(
                cameraController.getScreenFlashUiInfoByPriority().getScreenFlash()
        ).isNotNull();
    }

    @Test
    public void validScreenFlashSetToCameraController_whenControllerSetAndThenWindowSet() {
        CameraController cameraController = new LifecycleCameraController(mAppContext);

        mPreviewView.setController(cameraController);
        mPreviewView.setScreenFlashWindow(mWindow);

        assertThat(cameraController.getScreenFlashUiInfoByPriority()).isNotNull();
        assertThat(
                cameraController.getScreenFlashUiInfoByPriority().getScreenFlash()
        ).isNotNull();
    }

    @Test
    public void nullScreenFlashSetToCameraController_whenControllerSetButNoWindowSet() {
        CameraController cameraController = new LifecycleCameraController(mAppContext);

        mPreviewView.setController(cameraController);

        if (cameraController.getScreenFlashUiInfoByPriority() != null) {
            assertThat(
                    cameraController.getScreenFlashUiInfoByPriority().getScreenFlash()
            ).isNull();
        }
    }

    @Test
    public void getScreenFlashReturnsNull_whenControllerSetButNoWindowSet() {
        CameraController cameraController = new LifecycleCameraController(mAppContext);

        mPreviewView.setController(cameraController);

        assertThat(mPreviewView.getScreenFlash()).isNull();
    }

    @Test
    public void canSetFlashModeScreen_whenWindowSetAndThenControllerSet() {
        CameraController cameraController = new LifecycleCameraController(mAppContext);
        cameraController.setCameraSelector(CameraSelector.DEFAULT_FRONT_CAMERA);

        mPreviewView.setScreenFlashWindow(mWindow);
        mPreviewView.setController(cameraController);

        cameraController.setImageCaptureFlashMode(ImageCapture.FLASH_MODE_SCREEN);
    }

    @Test
    public void canSetFlashModeScreen_whenControllerSetAndThenWindowSet() {
        CameraController cameraController = new LifecycleCameraController(mAppContext);
        cameraController.setCameraSelector(CameraSelector.DEFAULT_FRONT_CAMERA);

        mPreviewView.setController(cameraController);
        mPreviewView.setScreenFlashWindow(mWindow);

        cameraController.setImageCaptureFlashMode(ImageCapture.FLASH_MODE_SCREEN);
    }

    @Test
    public void setFlashModeScreenThrowsException_whenControllerSetWithoutScreenFlashWindow() {
        CameraController cameraController = new LifecycleCameraController(mAppContext);
        cameraController.setCameraSelector(CameraSelector.DEFAULT_FRONT_CAMERA);

        mPreviewView.setController(cameraController);

        assertThrows(IllegalArgumentException.class,
                () -> cameraController.setImageCaptureFlashMode(ImageCapture.FLASH_MODE_SCREEN));
    }

    private SurfaceRequest createSurfaceRequestCompatibleWithSurfaceView() {
        return createSurfaceRequestCompatibleWithSurfaceView(/* isExtensionEnabled= */ false);
    }

    private SurfaceRequest createSurfaceRequestCompatibleWithSurfaceView(
            boolean isExtensionEnabled) {
        FakeCameraInfoInternal cameraInfoInternal = new FakeCameraInfoInternal();
        cameraInfoInternal.setImplementationType(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2);
        FakeCamera fakeCamera = new FakeCamera(null, cameraInfoInternal);
        if (isExtensionEnabled) {
            FakeSessionProcessor sessionProcessor = new FakeSessionProcessor(
                    /* postviewSupportedSizes= */ null,
                    /* supportedCameraOperations= */ Collections.emptySet(),
                    /* extensionSpecificChars= */ Collections.emptyList(),
                    SessionProcessor.TYPE_CAMERA2_EXTENSION);
            fakeCamera.setExtendedConfig(new FakeCameraConfig(sessionProcessor,
                    /* postviewSupported= */ false, /* captureProcessProgressSupported= */ false,
                    Identifier.create(new Object()), CameraExtensionMode.BOKEH));
        }
        return new SurfaceRequest(new Size(800, 600), fakeCamera, () -> {});
    }

    private SurfaceRequest createSurfaceRequestWithoutCameraTransform() {
        SurfaceRequest surfaceRequest = createSurfaceRequestCompatibleWithSurfaceView();
        surfaceRequest.updateTransformationInfo(SurfaceRequest.TransformationInfo.of(
                new Rect(0, 0, 800, 600), /* rotationDegrees= */ 90, Surface.ROTATION_0,
                /* hasCameraTransform= */ false, new Matrix(), /* mirroring= */ false));
        return surfaceRequest;
    }

    private ScreenFlash createScreenFlash(boolean assumeNoFailure) {
        mPreviewView.setScreenFlashWindow(mWindow);
        ScreenFlash screenFlash = mPreviewView.getScreenFlash();
        if (assumeNoFailure) {
            Assume.assumeTrue("Failed to create ScreenFlash", screenFlash != null);
        }
        return screenFlash;
    }

    @Test
    @Config(sdk = {Config.ALL_SDKS}, instrumentedPackages = {"androidx.camera.view"})
    public void registerAndUnregisterDisplayListener_notInEditMode() {
        // 1. Create a spy of the view to track method calls
        PreviewView previewViewSpy = Mockito.spy(mPreviewView);

        // 2. Override isInEditMode() method to return false to simulate the view being not in
        // edit mode
        when(previewViewSpy.isInEditMode()).thenReturn(false);

        // 3. Trigger the lifecycle onAttachedToWindow method
        previewViewSpy.onAttachedToWindow();

        // 4. Verify the startListeningToDisplayChange method was called once
        Mockito.verify(previewViewSpy, times(1)).startListeningToDisplayChange();

        // 5. Trigger the lifecycle onDetachedFromWindow method
        previewViewSpy.onDetachedFromWindow();

        // 6. Verify the stopListeningToDisplayChange method was called once
        Mockito.verify(previewViewSpy, times(1)).stopListeningToDisplayChange();
    }

    @Test
    @Config(sdk = {Config.ALL_SDKS}, instrumentedPackages = {"androidx.camera.view"})
    public void doesNotRegisterAndUnregisterDisplayListener_inEditMode() {
        // 1. Create a spy of the view to track method calls
        PreviewView previewViewSpy = Mockito.spy(mPreviewView);

        // 2. Override isInEditMode() method to return true to simulate the view being in edit mode
        when(previewViewSpy.isInEditMode()).thenReturn(true);

        // 3. Trigger the lifecycle onAttachedToWindow method
        previewViewSpy.onAttachedToWindow();

        // 4. Verify the startListeningToDisplayChange method was NEVER called
        Mockito.verify(previewViewSpy, never()).startListeningToDisplayChange();

        // 5. Trigger the lifecycle onDetachedFromWindow method
        previewViewSpy.onDetachedFromWindow();

        // 6. Verify the stopListeningToDisplayChange method was NEVER called
        Mockito.verify(previewViewSpy, never()).stopListeningToDisplayChange();
    }

    @Test
    @Config(sdk = {Config.ALL_SDKS}, instrumentedPackages = {"androidx.camera.view"})
    public void controllerAutoAttached_whenLayoutCompletes() {
        PreviewView previewViewSpy = Mockito.spy(mPreviewView);
        Display display = Mockito.mock(Display.class);
        when(previewViewSpy.getDisplay()).thenReturn(display);
        when(previewViewSpy.isAttachedToWindow()).thenReturn(true);

        CameraController cameraController = Mockito.mock(CameraController.class);

        // Set controller when dimensions are 0 (unmeasured).
        when(previewViewSpy.getWidth()).thenReturn(0);
        when(previewViewSpy.getHeight()).thenReturn(0);
        previewViewSpy.setController(cameraController);

        // Verify controller is not attached before layout pass.
        verify(cameraController, never()).attachPreviewSurface(any(), any());

        // Simulate layout pass with positive dimensions.
        when(previewViewSpy.getWidth()).thenReturn(640);
        when(previewViewSpy.getHeight()).thenReturn(480);
        previewViewSpy.onLayout(true, 0, 0, 640, 480);

        // Verify attachPreviewSurface was automatically invoked once layout completed.
        verify(cameraController, times(1)).attachPreviewSurface(any(), any());

        // Subsequent layout with same size does not trigger duplicate attachment.
        previewViewSpy.onLayout(false, 0, 0, 640, 480);
        verify(cameraController, times(1)).attachPreviewSurface(any(), any());

        // When view is detached from window, controller is cleared.
        previewViewSpy.onDetachedFromWindow();
        verify(cameraController, times(1)).clearPreviewSurface();

        // When re-attached and laid out, controller is auto-attached again.
        previewViewSpy.onLayout(false, 0, 0, 640, 480);
        verify(cameraController, times(2)).attachPreviewSurface(any(), any());
    }
}
