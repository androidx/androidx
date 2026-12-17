/*
 * Copyright 2019 The Android Open Source Project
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

import static androidx.camera.core.impl.ImageOutputConfig.ROTATION_NOT_SPECIFIED;
import static androidx.camera.core.impl.utils.Threads.checkMainThread;
import static androidx.camera.core.impl.utils.TransformUtils.getNormalizedToBuffer;
import static androidx.core.content.ContextCompat.getMainExecutor;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Rational;
import android.util.Size;
import android.view.Display;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.AnyThread;
import androidx.annotation.ColorInt;
import androidx.annotation.ColorRes;
import androidx.annotation.MainThread;
import androidx.annotation.OptIn;
import androidx.annotation.RequiresApi;
import androidx.annotation.RestrictTo;
import androidx.annotation.UiThread;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.CameraControl;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageInfo;
import androidx.camera.core.Logger;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.MeteringPointFactory;
import androidx.camera.core.Preview;
import androidx.camera.core.SurfaceRequest;
import androidx.camera.core.UseCase;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.core.ViewPort;
import androidx.camera.core.impl.CameraInfoInternal;
import androidx.camera.core.impl.CameraInternal;
import androidx.camera.core.impl.ImageOutputConfig;
import androidx.camera.core.impl.utils.Threads;
import androidx.camera.view.internal.ScreenFlashUiInfo;
import androidx.camera.view.internal.compat.quirk.DeviceQuirks;
import androidx.camera.view.internal.compat.quirk.SurfaceViewNotCroppedByParentQuirk;
import androidx.camera.view.internal.compat.quirk.SurfaceViewNotSupportedInExtensionSessionQuirk;
import androidx.camera.view.internal.compat.quirk.SurfaceViewStretchedQuirk;
import androidx.camera.view.transform.CoordinateTransform;
import androidx.camera.view.transform.OutputTransform;
import androidx.camera.viewfinder.core.ZoomGestureDetector;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Custom View that displays the camera feed for CameraX's {@link Preview} use case.
 *
 * <p> This class manages the preview {@link Surface}'s lifecycle. It internally uses either a
 * {@link TextureView} or {@link SurfaceView} to display the camera feed, and applies required
 * transformations on them to correctly display the preview, this involves correcting their
 * aspect ratio, scale and rotation.
 *
 * <p> If {@link PreviewView} uses a {@link SurfaceView} to display the preview
 * stream, be careful when overlapping a {@link View} that's initially not visible (either
 * {@link View#INVISIBLE} or {@link View#GONE}) on top of it. When the {@link SurfaceView} is
 * attached to the display window, it calls
 * {@link android.view.ViewParent#requestTransparentRegion(View)} which requests a computation of
 * the transparent regions on the display. At this point, the {@link View} isn't visible, causing
 * the overlapped region between the {@link SurfaceView} and the {@link View} to be
 * considered transparent. Later if the {@link View} becomes {@linkplain View#VISIBLE visible}, it
 * will not be displayed on top of {@link SurfaceView}. A way around this is to call
 * {@link android.view.ViewParent#requestTransparentRegion(View)} right after making the
 * {@link View} visible, or initially hiding the {@link View} by setting its
 * {@linkplain View#setAlpha(float) opacity} to 0, then setting it to 1.0F to show it.
 *
 * <p> There are some limitations of transition animations to {@link SurfaceView} and
 * {@link TextureView}, which applies to {@link PreviewView} as well.
 *
 * @see <a href="https://developer.android.com/training/transitions#Limitations">Limitations</a>
 */
public final class PreviewView extends FrameLayout {

    private static final String TAG = "PreviewView";

    @ColorRes
    static final int DEFAULT_BACKGROUND_COLOR = android.R.color.black;
    private static final ImplementationMode DEFAULT_IMPL_MODE = ImplementationMode.PERFORMANCE;

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @NonNull ImplementationMode mImplementationMode = DEFAULT_IMPL_MODE;

    @VisibleForTesting
    @Nullable PreviewViewImplementation mImplementation;

    final @NonNull ScreenFlashView mScreenFlashView;

    final @NonNull PreviewTransformation mPreviewTransform = new PreviewTransformation();
    boolean mUseDisplayRotation = true;

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    final @NonNull MutableLiveData<StreamState> mPreviewStreamStateLiveData =
            new MutableLiveData<>(StreamState.IDLE);

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    final @Nullable AtomicReference<PreviewStreamStateObserver> mActiveStreamStateObserver =
            new AtomicReference<>();
    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    CameraController mCameraController;

    private boolean mIsAttachedToController = false;

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @Nullable OnFrameUpdateListener mOnFrameUpdateListener;
    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @Nullable Executor mOnFrameUpdateListenerExecutor;

    @NonNull PreviewViewMeteringPointFactory mPreviewViewMeteringPointFactory =
            new PreviewViewMeteringPointFactory(mPreviewTransform);

    // Detector for zoom-to-scale.
    private final @NonNull ZoomGestureDetector mZoomGestureDetector;

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @Nullable CameraInfoInternal mCameraInfoInternal;

    private @Nullable MotionEvent mTouchUpEvent;

    private final @NonNull DisplayRotationListener mDisplayRotationListener =
            new DisplayRotationListener();

    // The display rotation used to orient the preview, and the ID of its display, or
    // Display.INVALID_DISPLAY if not accepted yet. See updateAcceptedDisplayRotation().
    private int mAcceptedDisplayId = Display.INVALID_DISPLAY;
    @ImageOutputConfig.RotationValue
    private int mAcceptedDisplayRotation = Surface.ROTATION_0;
    // Whether any display rotation is accepted on the next layout pass, after a configuration
    // change. See onConfigurationChanged().
    private boolean mAcceptAnyRotationOnNextLayout = false;
    // Cache for isSecondaryBuiltInDisplay() while listening to display changes.
    private boolean mIsListeningToDisplayChange = false;
    private int mCachedBuiltInCheckDisplayId = Display.INVALID_DISPLAY;
    private boolean mCachedIsBuiltInDisplay = false;

    private final OnLayoutChangeListener mOnLayoutChangeListener =
            (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                boolean isSizeChanged =
                        right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop;
                boolean acceptAnyRotation = isSizeChanged || mAcceptAnyRotationOnNextLayout;
                mAcceptAnyRotationOnNextLayout = false;
                boolean isRotationChanged = updateAcceptedDisplayRotation(acceptAnyRotation);
                if (isSizeChanged || isRotationChanged) {
                    redrawPreview();
                }
                if (isSizeChanged || (mCameraController != null && !mIsAttachedToController)) {
                    attachToControllerIfReady(true);
                }
            };

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    final Preview.SurfaceProvider mSurfaceProvider = new Preview.SurfaceProvider() {

        @Override
        @AnyThread
        @SuppressWarnings("WrongThread") // View.getContext()
        public void onSurfaceRequested(@NonNull SurfaceRequest surfaceRequest) {
            if (!Threads.isMainThread()) {
                // Post on main thread to ensure thread safety.
                getMainExecutor(getContext()).execute(
                        () -> mSurfaceProvider.onSurfaceRequested(surfaceRequest));
                return;
            }
            Logger.d(TAG, "Surface requested by Preview.");
            CameraInternal camera = surfaceRequest.getCamera();
            mCameraInfoInternal = camera.getCameraInfoInternal();
            // PreviewViewMeteringPointFactory will convert the coordinates from previewView (x,y)
            // to sensor coordinates and then to normalized coordinates. Thus sensor rect is needed.
            mPreviewViewMeteringPointFactory.setSensorRect(
                    camera.getCameraInfoInternal().getSensorRect());
            surfaceRequest.setTransformationInfoListener(
                    getMainExecutor(getContext()),
                    transformationInfo -> {
                        Logger.d(TAG,
                                "Preview transformation info updated. " + transformationInfo);
                        // TODO(b/159127402): maybe switch to COMPATIBLE mode if target
                        //  rotation is not display rotation.
                        Integer lensFacing = camera.getCameraInfoInternal().getLensFacing();
                        // Follow the rotation convention of CameraX core (see
                        // CameraInfoInternal#getSensorRotationDegrees), which uses the front
                        // camera convention for any lens facing other than LENS_FACING_BACK,
                        // e.g. external cameras. This keeps the preview consistent with
                        // ImageCapture and VideoCapture. Mirroring is handled separately via
                        // TransformationInfo#isMirroring().
                        boolean useFrontCameraRotation;
                        if (lensFacing == null) {
                            // TODO(b/122975195): If the lens facing is null, it's probably an
                            //  external camera. We treat it as like a front camera with
                            //  unverified behaviors. Will have to define this later.
                            Logger.w(TAG, "The lens facing is null, probably an external.");
                            useFrontCameraRotation = true;
                        } else {
                            useFrontCameraRotation = lensFacing != CameraSelector.LENS_FACING_BACK;
                        }
                        mPreviewTransform.setTransformationInfo(transformationInfo,
                                surfaceRequest.getResolution(), useFrontCameraRotation);

                        // If targetRotation not specified or it's using SurfaceView, use current
                        // display rotation.
                        if (transformationInfo.getTargetRotation() == ROTATION_NOT_SPECIFIED
                                || (mImplementation != null
                                && mImplementation instanceof SurfaceViewImplementation)) {
                            mUseDisplayRotation = true;
                        } else {
                            mUseDisplayRotation = false;
                        }
                        redrawPreview();
                    });

            if (!shouldReuseImplementation(mImplementation, surfaceRequest, mImplementationMode)) {
                mImplementation = shouldUseTextureView(surfaceRequest, mImplementationMode)
                        ? new TextureViewImplementation(PreviewView.this, mPreviewTransform)
                        : new SurfaceViewImplementation(PreviewView.this, mPreviewTransform);
            }

            PreviewStreamStateObserver streamStateObserver =
                    new PreviewStreamStateObserver(camera.getCameraInfoInternal(),
                            mPreviewStreamStateLiveData, mImplementation);
            mActiveStreamStateObserver.set(streamStateObserver);

            camera.getCameraState().addObserver(
                    getMainExecutor(getContext()), streamStateObserver);
            mImplementation.onSurfaceRequested(surfaceRequest, () -> {
                // We've no longer needed this observer, if there is no new StreamStateObserver
                // (another SurfaceRequest), reset the streamState to IDLE.
                // This is needed for the case when unbinding preview while other use cases are
                // still bound.
                if (mActiveStreamStateObserver.compareAndSet(streamStateObserver, null)) {
                    streamStateObserver.updatePreviewStreamState(StreamState.IDLE);
                }
                streamStateObserver.clear();
                camera.getCameraState().removeObserver(streamStateObserver);
            });

            // PreviewViewImplementation#onSurfaceRequested may remove all child views, check if
            // ScreenFlashView needs to be re-added
            if (PreviewView.this.indexOfChild(mScreenFlashView) == -1) {
                PreviewView.this.addView(mScreenFlashView);
            }

            if (mOnFrameUpdateListener != null && mOnFrameUpdateListenerExecutor != null) {
                mImplementation.setFrameUpdateListener(mOnFrameUpdateListenerExecutor,
                        mOnFrameUpdateListener);
            }
        }
    };

    @UiThread
    public PreviewView(@NonNull Context context) {
        this(context, null);
    }

    @UiThread
    public PreviewView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    @UiThread
    public PreviewView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    @UiThread
    public PreviewView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        checkMainThread();
        final TypedArray attributes = context.getTheme().obtainStyledAttributes(attrs,
                R.styleable.PreviewView, defStyleAttr, defStyleRes);
        ViewCompat.saveAttributeDataForStyleable(this, context, R.styleable.PreviewView, attrs,
                attributes, defStyleAttr, defStyleRes);

        try {
            final int scaleTypeId = attributes.getInteger(
                    R.styleable.PreviewView_scaleType,
                    mPreviewTransform.getScaleType().getId());
            setScaleType(ScaleType.fromId(scaleTypeId));

            int implementationModeId =
                    attributes.getInteger(R.styleable.PreviewView_implementationMode,
                            DEFAULT_IMPL_MODE.getId());
            setImplementationMode(ImplementationMode.fromId(implementationModeId));
        } finally {
            attributes.recycle();
        }

        mZoomGestureDetector = new ZoomGestureDetector(context,
                zoomEvent -> {
                    if (zoomEvent instanceof ZoomGestureDetector.ZoomEvent.Move
                            && mCameraController != null) {
                        mCameraController.onPinchToZoom(
                                ((ZoomGestureDetector.ZoomEvent.Move) zoomEvent)
                                        .getIncrementalScaleFactor());
                    }
                    return true;
                });

        // Set background only if it wasn't already set. A default background prevents the content
        // behind the PreviewView from being visible before the preview starts streaming.
        if (getBackground() == null) {
            setBackgroundColor(ContextCompat.getColor(getContext(), DEFAULT_BACKGROUND_COLOR));
        }

        mScreenFlashView = new ScreenFlashView(context);
        mScreenFlashView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // registerDisplayListener call might throw an IncompatibleClassChangeError and cause that
        // the PreviewView can't be rendered in Android Studio's layout preview window. Therefore,
        // do not invoke the startListeningToDisplayChange when in edit mode. (b/429098676)
        if (!isInEditMode()) {
            startListeningToDisplayChange();
        }
        addOnLayoutChangeListener(mOnLayoutChangeListener);
        if (mImplementation != null) {
            mImplementation.onAttachedToWindow();
        }
        // The display may have rotated while detached. Before the first layout, the next layout
        // redraws the preview.
        if (updateAcceptedDisplayRotation(/* acceptAnyRotation= */ true)
                && getWidth() > 0 && getHeight() > 0) {
            redrawPreview();
        }
        attachToControllerIfReady(true);
    }

    @Override
    protected void onConfigurationChanged(@Nullable Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // A quarter turn dispatches onConfigurationChanged before the layout pass updates
        // PreviewView's bounds, and may not change the size of a square PreviewView. Schedule a
        // layout pass and accept the new rotation there so it never runs ahead of relayout.
        if (isAttachedToWindow()) {
            mAcceptAnyRotationOnNextLayout = true;
            requestLayout();
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (mCameraController != null && !mIsAttachedToController) {
            attachToControllerIfReady(true);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeOnLayoutChangeListener(mOnLayoutChangeListener);
        mAcceptedDisplayId = Display.INVALID_DISPLAY;
        mAcceptAnyRotationOnNextLayout = false;
        if (mImplementation != null) {
            mImplementation.onDetachedFromWindow();
        }
        if (mCameraController != null) {
            mCameraController.clearPreviewSurface();
        }
        mIsAttachedToController = false;
        if (!isInEditMode()) {
            stopListeningToDisplayChange();
        }
    }

    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        if (mCameraController == null) {
            // Do not consume events if controller is not set.
            return super.onTouchEvent(event);
        }
        boolean isSingleTouch = event.getPointerCount() == 1;
        boolean isUpEvent = event.getAction() == MotionEvent.ACTION_UP;
        boolean notALongPress = event.getEventTime() - event.getDownTime()
                < ViewConfiguration.getLongPressTimeout();
        if (isSingleTouch && isUpEvent && notALongPress) {
            // If the event is a click, invoke tap-to-focus and forward it to user's
            // OnClickListener#onClick.
            mTouchUpEvent = event;
            performClick();
            // A click has been detected and forwarded. Consume the event so onClick won't be
            // invoked twice.
            return true;
        }
        return mZoomGestureDetector.onTouchEvent(event) || super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        if (mCameraController != null) {
            // mTouchUpEvent == null means it's an accessibility click. Focus at the center instead.
            float x = mTouchUpEvent != null ? mTouchUpEvent.getX() : getWidth() / 2f;
            float y = mTouchUpEvent != null ? mTouchUpEvent.getY() : getHeight() / 2f;
            mCameraController.onTapToFocus(mPreviewViewMeteringPointFactory, x, y);
        }
        mTouchUpEvent = null;
        return super.performClick();
    }

    /**
     * Sets the {@link ImplementationMode} for the {@link PreviewView}.
     *
     * <p> {@link PreviewView} displays the preview with a {@link TextureView} when the
     * mode is {@link ImplementationMode#COMPATIBLE}, and tries to use a {@link SurfaceView} if
     * it is {@link ImplementationMode#PERFORMANCE} when possible, which depends on the device's
     * attributes (e.g. API level, camera hardware support level) and the camera configuration
     * (e.g. whether Extensions are enabled, since {@link SurfaceView} is not supported with
     * Extensions on API level 33 and below). If not set, the default mode is
     * {@link ImplementationMode#PERFORMANCE}.
     *
     * <p> This method needs to be called before the {@link Preview.SurfaceProvider} is set on
     * {@link Preview}. Once changed, {@link Preview.SurfaceProvider} needs to be set again. e.g.
     * {@code preview.setSurfaceProvider(previewView.getSurfaceProvider())}.
     */
    @UiThread
    public void setImplementationMode(final @NonNull ImplementationMode implementationMode) {
        checkMainThread();
        mImplementationMode = implementationMode;

        if (mImplementationMode == ImplementationMode.PERFORMANCE
                && mOnFrameUpdateListener != null) {
            throw new IllegalArgumentException(
                    "PERFORMANCE mode doesn't support frame update listener");
        }
    }

    /**
     * Returns the {@link ImplementationMode}.
     *
     * <p> If nothing is set via {@link #setImplementationMode}, the default
     * value is {@link ImplementationMode#PERFORMANCE}.
     *
     * @return The {@link ImplementationMode} for {@link PreviewView}.
     */
    @UiThread
    public @NonNull ImplementationMode getImplementationMode() {
        checkMainThread();
        return mImplementationMode;
    }

    /**
     * Gets a {@link Preview.SurfaceProvider} to be used with
     * {@link Preview#setSurfaceProvider(Executor, Preview.SurfaceProvider)}. This allows the
     * camera feed to start when the {@link Preview} use case is bound to a lifecycle.
     *
     * <p> The returned {@link Preview.SurfaceProvider} will provide a preview {@link Surface} to
     * the camera that's either managed by a {@link TextureView} or {@link SurfaceView} depending
     * on the {@link ImplementationMode} and the device's attributes (e.g. API level, camera
     * hardware support level).
     *
     * @return A {@link Preview.SurfaceProvider} to attach to a {@link Preview} use case.
     * @see ImplementationMode
     */
    @UiThread
    public Preview.@NonNull SurfaceProvider getSurfaceProvider() {
        checkMainThread();
        return mSurfaceProvider;
    }

    /**
     * Applies a {@link ScaleType} to the preview.
     *
     * <p> If a {@link CameraController} is attached to {@link PreviewView}, the change will take
     * immediate effect. It also takes immediate effect if {@link #getViewPort()} is not set in
     * the bound {@link UseCaseGroup}. Otherwise, the {@link UseCase}s need to be bound again
     * with the latest value of {@link #getViewPort()}.
     *
     * <p> This value can also be set in the layout XML file via the {@code app:scaleType}
     * attribute.
     *
     * <p> The default value is {@link ScaleType#FILL_CENTER}.
     *
     * @param scaleType A {@link ScaleType} to apply to the preview.
     * @attr name app:scaleType
     */
    @UiThread
    public void setScaleType(final @NonNull ScaleType scaleType) {
        checkMainThread();
        mPreviewTransform.setScaleType(scaleType);
        redrawPreview();
        // Notify controller to re-calculate the crop rect.
        attachToControllerIfReady(false);
    }

    /**
     * Returns the {@link ScaleType} currently applied to the preview.
     *
     * <p> The default value is {@link ScaleType#FILL_CENTER}.
     *
     * @return The {@link ScaleType} currently applied to the preview.
     */
    @UiThread
    public @NonNull ScaleType getScaleType() {
        checkMainThread();
        return mPreviewTransform.getScaleType();
    }

    /**
     * Gets the {@link MeteringPointFactory} for the camera currently connected to the
     * {@link PreviewView}, if any.
     *
     * <p> The returned {@link MeteringPointFactory} is capable of creating {@link MeteringPoint}s
     * from (x, y) coordinates in the {@link PreviewView}. This conversion takes into account its
     * {@link ScaleType}. The {@link MeteringPointFactory} is automatically adjusted if the
     * {@link PreviewView} layout or the {@link ScaleType} changes.
     *
     * <p> The {@link MeteringPointFactory} returns invalid {@link MeteringPoint} if the
     * preview is not ready, or the {@link PreviewView} dimension is zero. The invalid
     * {@link MeteringPoint} will cause
     * {@link CameraControl#startFocusAndMetering(FocusMeteringAction)} to fail but it won't
     * crash the application. Wait for the {@link StreamState#STREAMING} state to make sure the
     * preview is ready.
     *
     * @return a {@link MeteringPointFactory}
     * @see #getPreviewStreamState()
     */
    @UiThread
    public @NonNull MeteringPointFactory getMeteringPointFactory() {
        checkMainThread();
        return mPreviewViewMeteringPointFactory;
    }

    /**
     * Gets a {@link LiveData} for the preview {@link StreamState}.
     *
     * <p>There are two preview stream states, {@link StreamState#IDLE} and
     * {@link StreamState#STREAMING}. {@link StreamState#IDLE} indicates the preview is currently
     * not visible and streaming is stopped. {@link StreamState#STREAMING} means the preview is
     * streaming or is about to start streaming. This state guarantees the preview is visible
     * only when the {@link ImplementationMode} is {@link ImplementationMode#COMPATIBLE}. When in
     * {@link ImplementationMode#PERFORMANCE} mode, it is possible the preview becomes
     * visible slightly after the state changes to {@link StreamState#STREAMING}.
     *
     * <p>Apps that require a precise signal for when the preview starts should
     * {@linkplain #setImplementationMode(ImplementationMode) set} the implementation mode to
     * {@link ImplementationMode#COMPATIBLE}.
     *
     * @return A {@link LiveData} of the preview's {@link StreamState}. Apps can get the current
     * state with {@link LiveData#getValue()}, or register an observer with
     * {@link LiveData#observe} .
     */
    public @NonNull LiveData<StreamState> getPreviewStreamState() {
        return mPreviewStreamStateLiveData;
    }

    /**
     * Returns a {@link Bitmap} representation of the content displayed on the
     * {@link PreviewView}, or {@code null} if the camera preview hasn't started yet.
     * <p>
     * The returned {@link Bitmap} uses the {@link Bitmap.Config#ARGB_8888} pixel format and its
     * dimensions are the same as this view's.
     * <p>
     * <strong>Do not</strong> invoke this method from a drawing method
     * ({@link View#onDraw(Canvas)} for instance).
     * <p>
     * If an error occurs during the copy, an empty {@link Bitmap} will be returned.
     * <p>
     * If the preview hasn't started yet, the method may return null or an empty {@link Bitmap}. Use
     * {@link #getPreviewStreamState()} to get the {@link StreamState} and wait for
     * {@link StreamState#STREAMING} to make sure the preview is started.
     *
     * @return A {@link Bitmap.Config#ARGB_8888} {@link Bitmap} representing the content
     * displayed on the {@link PreviewView}, or null if the camera preview hasn't started yet.
     */
    @UiThread
    public @Nullable Bitmap getBitmap() {
        checkMainThread();
        return mImplementation == null ? null : mImplementation.getBitmap();
    }

    /**
     * Gets a {@link ViewPort} based on the current status of {@link PreviewView}.
     *
     * <p> Returns a {@link ViewPort} instance based on the {@link PreviewView}'s current width,
     * height, layout direction, scale type and display rotation. By using the {@link ViewPort}, all
     * the {@link UseCase}s in the {@link UseCaseGroup} will have the same output image that also
     * matches the aspect ratio of the {@link PreviewView}.
     *
     * @return null if the view is not currently attached or the view's width/height is zero.
     * @see ViewPort
     * @see UseCaseGroup
     */
    @UiThread
    public @Nullable ViewPort getViewPort() {
        checkMainThread();
        Display targetDisplay = getTargetDisplay();
        if (targetDisplay == null) {
            // Returns null if the layout is not ready.
            return null;
        }
        return getViewPort(targetDisplay.getRotation());
    }

    /**
     * Gets a {@link ViewPort} with custom target rotation.
     *
     * <p>Returns a {@link ViewPort} instance based on the {@link PreviewView}'s current width,
     * height, layout direction, scale type and the given target rotation.
     *
     * <p>Use this method if {@link Preview}'s desired rotation is not the default display
     * rotation. For example, when remote display is in use and the desired rotation for the
     * remote display is based on the accelerometer reading. In that case, use
     * {@link android.view.OrientationEventListener} to obtain the target rotation and create
     * {@link ViewPort} as following:
     * <p>{@link android.view.OrientationEventListener#ORIENTATION_UNKNOWN}: orientation == -1
     * <p>{@link Surface#ROTATION_0}: orientation >= 315 || orientation < 45
     * <p>{@link Surface#ROTATION_90}: orientation >= 225 && orientation < 315
     * <p>{@link Surface#ROTATION_180}: orientation >= 135 && orientation < 225
     * <p>{@link Surface#ROTATION_270}: orientation >= 45 && orientation < 135
     *
     * <p> Once the target rotation is obtained, use it with {@link Preview#setTargetRotation} to
     * update the rotation. Example:
     *
     * <pre><code>
     * Preview preview = new Preview.Builder().setTargetRotation(targetRotation).build();
     * ViewPort viewPort = previewView.getViewPort(targetRotation);
     * UseCaseGroup useCaseGroup =
     *     new UseCaseGroup.Builder().setViewPort(viewPort).addUseCase(preview).build();
     * cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, useCaseGroup);
     * </code></pre>
     *
     * <p> Note that for non-display rotation to work, the mode must be set to
     * {@link ImplementationMode#COMPATIBLE}. If a {@link androidx.camera.core.CameraEffect} is
     * applied to the preview, {@link PreviewView} may ignore the target rotation and orient the
     * preview upright relative to the display.
     *
     * @param targetRotation A rotation value, expressed as one of
     *                       {@link Surface#ROTATION_0}, {@link Surface#ROTATION_90},
     *                       {@link Surface#ROTATION_180}, or
     *                       {@link Surface#ROTATION_270}.
     * @return null if the view's width/height is zero.
     * @see ImplementationMode
     */
    @UiThread
    @SuppressLint("WrongConstant")
    public @Nullable ViewPort getViewPort(@ImageOutputConfig.RotationValue int targetRotation) {
        checkMainThread();
        if (getWidth() == 0 || getHeight() == 0) {
            return null;
        }
        return new ViewPort.Builder(new Rational(getWidth(), getHeight()), targetRotation)
                .setScaleType(getViewPortScaleType())
                .setLayoutDirection(getLayoutDirection())
                .build();
    }

    /**
     * Converts {@link PreviewView.ScaleType} to {@link ViewPort.ScaleType}.
     */
    private int getViewPortScaleType() {
        switch (getScaleType()) {
            case FILL_END:
                return ViewPort.FILL_END;
            case FILL_CENTER:
                return ViewPort.FILL_CENTER;
            case FILL_START:
                return ViewPort.FILL_START;
            case FIT_END:
                // Fallthrough
            case FIT_CENTER:
                // Fallthrough
            case FIT_START:
                return ViewPort.FIT;
            default:
                throw new IllegalStateException("Unexpected scale type: " + getScaleType());
        }
    }

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @MainThread
    @OptIn(markerClass = TransformExperimental.class)
    void redrawPreview() {
        checkMainThread();
        if (mImplementation != null) {
            updateDisplayRotationIfNeeded();
            mImplementation.redrawPreview();
        }
        mPreviewViewMeteringPointFactory.recalculate(new Size(getWidth(), getHeight()),
                getLayoutDirection());
        if (mCameraController != null) {
            mCameraController.updatePreviewViewTransform(getSensorToViewTransform());
        }
    }

    @VisibleForTesting
    static boolean shouldReuseImplementation(@Nullable PreviewViewImplementation implementation,
            @NonNull SurfaceRequest surfaceRequest, @NonNull ImplementationMode mode) {
        return implementation instanceof SurfaceViewImplementation && !shouldUseTextureView(
                surfaceRequest, mode);
    }

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    static boolean shouldUseTextureView(@NonNull SurfaceRequest surfaceRequest,
            final @NonNull ImplementationMode implementationMode) {

        // TODO(b/159127402): use TextureView if target rotation is not display rotation.
        boolean isLegacyDevice = surfaceRequest.getCamera().getCameraInfoInternal()
                .getImplementationType().equals(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2_LEGACY);
        boolean hasSurfaceViewQuirk = DeviceQuirks.get(SurfaceViewStretchedQuirk.class) != null
                || DeviceQuirks.get(SurfaceViewNotCroppedByParentQuirk.class) != null;
        SurfaceViewNotSupportedInExtensionSessionQuirk extensionQuirk =
                DeviceQuirks.get(SurfaceViewNotSupportedInExtensionSessionQuirk.class);
        boolean isSurfaceViewUnsupportedForExtension = extensionQuirk != null
                && extensionQuirk.isSurfaceViewNotSupported(
                        surfaceRequest.getCamera().getExtendedConfig());
        if (Build.VERSION.SDK_INT <= 24 || isLegacyDevice || hasSurfaceViewQuirk
                || isSurfaceViewUnsupportedForExtension) {
            // Force to use TextureView when the device is running android 7.0 and below, legacy
            // level, SurfaceView has quirks, or SurfaceView is not supported by the Camera2
            // Extensions session of the camera.
            return true;
        }
        if (!SurfaceViewImplementation.canRotateContent() && !hasCameraTransform(surfaceRequest)) {
            // The SurfaceView can't apply the remaining rotation of a stream without the camera
            // transform, e.g. after a Preview target rotation change. The decision only depends
            // on the stream, so it doesn't change with the rotation.
            return true;
        }
        switch (implementationMode) {
            case COMPATIBLE:
                return true;
            case PERFORMANCE:
                return false;
            default:
                throw new IllegalArgumentException(
                        "Invalid implementation mode: " + implementationMode);
        }
    }

    /**
     * Returns whether the stream of the {@link SurfaceRequest} has the camera transform.
     *
     * <p>A stream produced by surface processing, e.g. a {@code CameraEffect} or stream sharing,
     * has no camera transform, so {@link PreviewView} applies its remaining rotation. Assumes the
     * camera transform if the {@link SurfaceRequest.TransformationInfo} is not available yet.
     */
    static boolean hasCameraTransform(@NonNull SurfaceRequest surfaceRequest) {
        SurfaceRequest.TransformationInfo transformationInfo =
                surfaceRequest.getTransformationInfo();
        return transformationInfo == null || transformationInfo.hasCameraTransform();
    }

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    void updateDisplayRotationIfNeeded() {
        if (mUseDisplayRotation && mCameraInfoInternal != null
                && mAcceptedDisplayId != Display.INVALID_DISPLAY) {
            mPreviewTransform.overrideWithDisplayRotation(mCameraInfoInternal,
                    mAcceptedDisplayRotation);
        }
    }

    /**
     * Updates the display rotation used to orient the preview, so that it is consistent with the
     * layout of {@link PreviewView}.
     *
     * <p>The rotation of {@link #getTargetDisplay()} is accepted only when it cannot run ahead of
     * the layout:
     * <ul>
     *     <li>Any rotation is accepted on the layout pass following a configuration change, with
     *     a change of the size of {@link PreviewView}, or when {@link PreviewView} attaches,
     *     since a quarter turn relayouts the window.
     *     <li>Otherwise, such as from a {@link DisplayManager.DisplayListener} or a same-size
     *     relayout, only a half turn is accepted, since a half turn does not change the
     *     configuration or the window size.
     *     <li>Any rotation is accepted when {@link #getTargetDisplay()} differs from the view's
     *     display, e.g. on an external display, since the rotation of {@link #getTargetDisplay()}
     *     doesn't relayout its window.
     * </ul>
     *
     * @return whether the accepted display rotation changed.
     */
    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    boolean updateAcceptedDisplayRotation(boolean acceptAnyRotation) {
        return updateAcceptedDisplayRotation(acceptAnyRotation, getTargetDisplay());
    }

    private boolean updateAcceptedDisplayRotation(
            boolean acceptAnyRotation, @Nullable Display display) {
        if (display == null) {
            return false;
        }
        int displayId = display.getDisplayId();
        int rotation = display.getRotation();
        if (displayId != mAcceptedDisplayId) {
            mAcceptedDisplayId = displayId;
            mAcceptedDisplayRotation = rotation;
            return true;
        }
        int delta = ((rotation - mAcceptedDisplayRotation) % 4 + 4) % 4;
        Display viewDisplay = getDisplay();
        boolean isOtherDisplay = viewDisplay != null && displayId != viewDisplay.getDisplayId();
        if (delta == 0 || !(acceptAnyRotation || isOtherDisplay || delta == 2)) {
            return false;
        }
        mAcceptedDisplayRotation = rotation;
        return true;
    }

    /**
     * Sets a listener to receive frame update event with sensor timestamp.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public void setFrameUpdateListener(@NonNull Executor executor,
            @NonNull OnFrameUpdateListener listener) {
        // SurfaceView doesn't support frame update event.
        if (mImplementationMode == ImplementationMode.PERFORMANCE) {
            throw new IllegalArgumentException(
                    "PERFORMANCE mode doesn't support frame update listener");
        }

        mOnFrameUpdateListener = listener;
        mOnFrameUpdateListenerExecutor = executor;
        if (mImplementation != null) {
            mImplementation.setFrameUpdateListener(executor, listener);
        }
    }

    /**
     * Listener to be notified when the frame is updated.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface OnFrameUpdateListener {
        /**
         * Invoked when frame updates.
         *
         * @param timestamp sensor timestamp of this frame.
         */
        void onFrameUpdate(long timestamp);
    }

    /**
     * The implementation mode of a {@link PreviewView}.
     *
     * <p> User preference on how the {@link PreviewView} should render the preview.
     * {@link PreviewView} displays the preview with either a {@link SurfaceView} or a
     * {@link TextureView}. A {@link SurfaceView} is generally better than a {@link TextureView}
     * when it comes to certain key metrics, including power and latency. On the other hand,
     * {@link TextureView} is better supported by a wider range of devices. The option is used by
     * {@link PreviewView} to decide what is the best internal implementation given the device
     * capabilities and user configurations.
     */
    public enum ImplementationMode {

        /**
         * Use a {@link SurfaceView} for the preview when possible. If the device
         * doesn't support {@link SurfaceView}, {@link PreviewView} will fall back to use a
         * {@link TextureView} instead.
         *
         * <p>{@link PreviewView} falls back to {@link TextureView} when the API level is 24 or
         * lower, the camera hardware support level is
         * {@link CameraCharacteristics#INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY},
         * {@link Preview#getTargetRotation()} is different from {@link PreviewView}'s display
         * rotation, Extensions are enabled on API level 33 or lower, or, on API level 28 or
         * lower, a {@link androidx.camera.core.CameraEffect} is applied to the preview or the
         * preview shares a stream with other use cases.
         *
         * <p>Do not use this mode if {@link Preview.Builder#setTargetRotation(int)} is set
         * to a value different than the display's rotation, because {@link SurfaceView} does not
         * support arbitrary rotations. Do not use this mode if the {@link PreviewView}
         * needs to be animated. {@link SurfaceView} animation is not supported on API level 24
         * or lower. Also, for the preview's streaming state provided in
         * {@link #getPreviewStreamState}, the {@link StreamState#STREAMING} state might happen
         * prematurely if this mode is used.
         *
         * <p>Wide-gamut color spaces such as Display P3 are rendered natively by
         * {@link SurfaceView} without requiring additional window color mode configuration on the
         * hosting {@link android.app.Activity}.
         *
         * @see Preview.Builder#setTargetRotation(int)
         * @see Preview.Builder#getTargetRotation()
         * @see Display#getRotation()
         * @see CameraCharacteristics#INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
         * @see StreamState#STREAMING
         */
        PERFORMANCE(0),

        /**
         * Use a {@link TextureView} for the preview.
         *
         * <p>Note that if a {@link androidx.camera.core.CameraEffect} is applied to the preview,
         * {@link PreviewView} may ignore {@link Preview#setTargetRotation(int)} and orient the
         * preview upright relative to the display.
         *
         * <p>When using wide-gamut color spaces such as Display P3, the hosting
         * {@link android.app.Activity} must enable wide color gamut rendering (for example, via
         * {@code android:colorMode="wideColorGamut"} in {@code AndroidManifest.xml}); otherwise,
         * Android's UI renderer automatically gamut-maps the preview to sRGB.
         */
        COMPATIBLE(1);

        private final int mId;

        ImplementationMode(int id) {
            mId = id;
        }

        int getId() {
            return mId;
        }

        static ImplementationMode fromId(int id) {
            for (ImplementationMode implementationMode : values()) {
                if (implementationMode.mId == id) {
                    return implementationMode;
                }
            }
            throw new IllegalArgumentException("Unknown implementation mode id " + id);
        }
    }

    /** Options for scaling the preview vis-à-vis its container {@link PreviewView}. */
    public enum ScaleType {
        /**
         * Scale the preview, maintaining the source aspect ratio, so it fills the entire
         * {@link PreviewView}, and align it to the start of the view, which is the top left
         * corner in a left-to-right (LTR) layout, or the top right corner in a right-to-left
         * (RTL) layout.
         * <p>
         * This may cause the preview to be cropped if the camera preview aspect ratio does not
         * match that of its container {@link PreviewView}.
         */
        FILL_START(0),
        /**
         * Scale the preview, maintaining the source aspect ratio, so it fills the entire
         * {@link PreviewView}, and center it in the view.
         * <p>
         * This may cause the preview to be cropped if the camera preview aspect ratio does not
         * match that of its container {@link PreviewView}.
         */
        FILL_CENTER(1),
        /**
         * Scale the preview, maintaining the source aspect ratio, so it fills the entire
         * {@link PreviewView}, and align it to the end of the view, which is the bottom right
         * corner in a left-to-right (LTR) layout, or the bottom left corner in a right-to-left
         * (RTL) layout.
         * <p>
         * This may cause the preview to be cropped if the camera preview aspect ratio does not
         * match that of its container {@link PreviewView}.
         */
        FILL_END(2),
        /**
         * Scale the preview, maintaining the source aspect ratio, so it is entirely contained
         * within the {@link PreviewView}, and align it to the start of the view, which is the
         * top left corner in a left-to-right (LTR) layout, or the top right corner in a
         * right-to-left (RTL) layout. The background area not covered by the preview stream
         * will be black or the background of the {@link PreviewView}
         * <p>
         * Both dimensions of the preview will be equal or less than the corresponding dimensions
         * of its container {@link PreviewView}.
         */
        FIT_START(3),
        /**
         * Scale the preview, maintaining the source aspect ratio, so it is entirely contained
         * within the {@link PreviewView}, and center it inside the view. The background area not
         * covered by the preview stream will be black or the background of the {@link PreviewView}.
         * <p>
         * Both dimensions of the preview will be equal or less than the corresponding dimensions
         * of its container {@link PreviewView}.
         */
        FIT_CENTER(4),
        /**
         * Scale the preview, maintaining the source aspect ratio, so it is entirely contained
         * within the {@link PreviewView}, and align it to the end of the view, which is the
         * bottom right corner in a left-to-right (LTR) layout, or the bottom left corner in a
         * right-to-left (RTL) layout. The background area not covered by the preview stream
         * will be black or the background of the {@link PreviewView}.
         * <p>
         * Both dimensions of the preview will be equal or less than the corresponding dimensions
         * of its container {@link PreviewView}.
         */
        FIT_END(5);

        private final int mId;

        ScaleType(int id) {
            mId = id;
        }

        int getId() {
            return mId;
        }

        static ScaleType fromId(int id) {
            for (ScaleType scaleType : values()) {
                if (scaleType.mId == id) {
                    return scaleType;
                }
            }
            throw new IllegalArgumentException("Unknown scale type id " + id);
        }
    }

    /**
     * Definitions for the preview stream state.
     */
    public enum StreamState {
        /** Preview is not visible yet. */
        IDLE,
        /**
         * Preview is streaming.
         *
         * <p>This state only guarantees the preview is streaming when the implementation mode is
         * {@link ImplementationMode#COMPATIBLE}. When in {@link ImplementationMode#PERFORMANCE}
         * mode, it is possible that the preview becomes visible slightly after the state has
         * changed. For apps requiring a precise signal for when the preview starts, please set
         * {@link ImplementationMode#COMPATIBLE} mode via {@link #setImplementationMode}.
         */
        STREAMING
    }

    /**
     * Sets the {@link CameraController}.
     *
     * <p> Once set, the controller will use {@link PreviewView} to display camera preview feed.
     * It also uses the {@link PreviewView}'s layout dimension to set the crop rect for all the use
     * cases so that the output from other use cases match what the end user sees in
     * {@link PreviewView}. It also enables features like tap-to-focus and pinch-to-zoom.
     *
     * <p> Setting it to {@code null} or to a different {@link CameraController} stops the previous
     * {@link CameraController} from working. The previous {@link CameraController} will remain
     * detached until it's set on the {@link PreviewView} again.
     *
     * @throws IllegalArgumentException If the {@link CameraController}'s camera selector
     *                                  is unable to resolve a camera to be used for the enabled
     *                                  use cases.
     * @see CameraController
     */
    @UiThread
    public void setController(@Nullable CameraController cameraController) {
        checkMainThread();
        if (mCameraController != null && mCameraController != cameraController) {
            // If already bound to a different controller, ask the old controller to stop
            // using this PreviewView.
            mCameraController.clearPreviewSurface();
            setScreenFlashUiInfo(null);
        }
        mCameraController = cameraController;
        mIsAttachedToController = false;
        attachToControllerIfReady(/*shouldFailSilently=*/false);
        setScreenFlashUiInfo(getScreenFlashInternal());
    }

    /**
     * Get the {@link CameraController}.
     */
    @UiThread
    public @Nullable CameraController getController() {
        checkMainThread();
        return mCameraController;
    }

    /**
     * Gets the {@link OutputTransform} associated with the {@link PreviewView}.
     *
     * <p> Returns a {@link OutputTransform} object that represents the transform being applied to
     * the associated {@link Preview} use case. Returns null if the transform info is not ready.
     * For example, when the associated {@link Preview} has not been bound or the
     * {@link PreviewView}'s layout is not ready.
     *
     * <p> {@link PreviewView} needs to be in {@link ImplementationMode#COMPATIBLE} mode for the
     * transform to work correctly. For example, the returned {@link OutputTransform} may
     * not respect the value of {@link #getMatrix()} when {@link ImplementationMode#PERFORMANCE}
     * mode is used.
     *
     * @return the transform applied on the preview by this {@link PreviewView}.
     * @see CoordinateTransform
     */
    @TransformExperimental
    public @Nullable OutputTransform getOutputTransform() {
        checkMainThread();
        Matrix matrix = null;
        try {
            matrix = mPreviewTransform.getSurfaceToPreviewViewMatrix(
                    new Size(getWidth(), getHeight()), getLayoutDirection());
        } catch (IllegalStateException ex) {
            // Fall-through. It will be handled below.
        }

        Rect surfaceCropRect = mPreviewTransform.getSurfaceCropRect();
        if (matrix == null || surfaceCropRect == null) {
            Logger.d(TAG, "Transform info is not ready");
            return null;
        }
        // Map it to the normalized space (-1, -1) - (1, 1).
        matrix.preConcat(getNormalizedToBuffer(surfaceCropRect));

        // Add the custom transform applied by the app. e.g. View#setScaleX.
        if (mImplementation instanceof TextureViewImplementation) {
            matrix.postConcat(getMatrix());
        } else {
            if (!getMatrix().isIdentity()) {
                Logger.w(TAG, "PreviewView needs to be in COMPATIBLE mode for the transform"
                        + " to work correctly.");
            }
        }

        return new OutputTransform(matrix, new Size(surfaceCropRect.width(),
                surfaceCropRect.height()));
    }

    /**
     * Gets the transformation matrix from camera sensor to {@link PreviewView}.
     *
     * <p>The value is a mapping from sensor coordinates to {@link PreviewView} coordinates,
     * which is, from the rect of {@link CameraCharacteristics#SENSOR_INFO_ACTIVE_ARRAY_SIZE} to the
     * rect defined by {@code (0, 0, PreviewView#getWidth(), PreviewView#getHeight())}. The app can
     * use the matrix to map the coordinates from one {@link UseCase} to another. For example,
     * detecting face with {@link ImageAnalysis}, and then highlighting the face in
     * {@link PreviewView}.
     *
     * <p>This method returns {@code null} if the transformation is not ready. It happens when
     * {@link PreviewView} layout has not been measured, or the associated {@link Preview} use case
     * is not yet bound to a camera. For the former case, the app can listen to the layout change
     * via e.g. {@link #addOnLayoutChangeListener}. For the latter case, the app wait until the
     * {@link Preview} or {@link CameraController} is bound and the {@link LifecycleOwner} is in
     * the {@link androidx.lifecycle.Lifecycle.State#STARTED} state. The app should call this
     * method to get the latest value before performing coordinates transformation.
     *
     * <p>The return value does not include the custom transform applied by the app via methods like
     * {@link View#setScaleX(float)}.
     *
     * @see SurfaceRequest.TransformationInfo#getSensorToBufferTransform()
     * @see ImageInfo#getSensorToBufferTransformMatrix()
     */
    @UiThread
    public @Nullable Matrix getSensorToViewTransform() {
        checkMainThread();
        if (getWidth() == 0 || getHeight() == 0) {
            return null;
        }
        return mPreviewTransform.getSensorToViewTransform(
                new Size(getWidth(), getHeight()), getLayoutDirection());
    }

    @MainThread
    private void attachToControllerIfReady(boolean shouldFailSilently) {
        checkMainThread();
        ViewPort viewPort = getViewPort();
        if (mCameraController != null && viewPort != null && isAttachedToWindow()) {
            try {
                mCameraController.attachPreviewSurface(getSurfaceProvider(), viewPort);
                mIsAttachedToController = true;
            } catch (IllegalStateException ex) {
                if (shouldFailSilently) {
                    // Swallow the exception and fail silently if the method is invoked by View
                    // events.
                    Logger.e(TAG, ex.toString(), ex);
                } else {
                    throw ex;
                }
            }
        }
    }

    private void setScreenFlashUiInfo(ImageCapture.ScreenFlash control) {
        if (mCameraController == null) {
            Logger.d(TAG, "setScreenFlashUiInfo: mCameraController is null!");
            return;
        }
        mCameraController.setScreenFlashUiInfo(new ScreenFlashUiInfo(
                ScreenFlashUiInfo.ProviderType.PREVIEW_VIEW, control));
    }

    @VisibleForTesting
    void startListeningToDisplayChange() {
        DisplayManager displayManager = getDisplayManager();
        if (displayManager == null) {
            return;
        }
        mIsListeningToDisplayChange = true;
        mCachedBuiltInCheckDisplayId = Display.INVALID_DISPLAY;
        displayManager.registerDisplayListener(mDisplayRotationListener,
                new Handler(Looper.getMainLooper()));
    }

    @VisibleForTesting
    void stopListeningToDisplayChange() {
        mIsListeningToDisplayChange = false;
        mCachedBuiltInCheckDisplayId = Display.INVALID_DISPLAY;
        DisplayManager displayManager = getDisplayManager();
        if (displayManager == null) {
            return;
        }
        displayManager.unregisterDisplayListener(mDisplayRotationListener);
    }

    private @Nullable DisplayManager getDisplayManager() {
        Context context = getContext();
        if (context == null) {
            return null;
        }
        // Use context instead of context.getApplication because the DisplayManager created
        // from context.getApplication() will not contain the default display when external display
        // is connected.
        return (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
    }

    /**
     * Sets a {@link Window} instance for subsequent photo capture requests with
     * {@link ImageCapture#FLASH_MODE_SCREEN} set.
     *
     * <p>The calling of this API will take effect for {@link ImageCapture#FLASH_MODE_SCREEN} only
     * and the {@code Window} will be ignored for other flash modes. During screen flash photo
     * capture, the window is used for the purpose of changing brightness.
     *
     * <p>If the implementation provided by the user is no longer valid (e.g. due to any
     * {@link android.app.Activity} or {@link android.view.View} reference used in the
     * implementation becoming invalid), user needs to re-set a new valid window or
     * clear the previous one with {@code setScreenFlashWindow(null)}, whichever appropriate.
     *
     * <p>For most app scenarios, a {@link Window} instance can be obtained from
     * {@link Activity#getWindow()}. In case of a fragment, {@link Fragment#getActivity()} can
     * first be used to get the activity instance.
     *
     * @param screenFlashWindow A {@link Window} instance that is used to change the brightness
     *                          during screen flash photo capture.
     */
    @UiThread
    public void setScreenFlashWindow(@Nullable Window screenFlashWindow) {
        checkMainThread();
        mScreenFlashView.setScreenFlashWindow(screenFlashWindow);
        setScreenFlashUiInfo(getScreenFlashInternal());
    }


    // Workaround to expose getScreenFlash as experimental, so that other APIs already using it also
    // don't need to be annotated with experimental (e.g. PreviewView.setController)
    @UiThread
    private ImageCapture.@Nullable ScreenFlash getScreenFlashInternal() {
        return mScreenFlashView.getScreenFlash();
    }

    /**
     * Returns an {@link ImageCapture.ScreenFlash} implementation based
     * on the {@link Window} instance set via {@link #setScreenFlashWindow(Window)}.
     *
     * <p> This API uses an internally managed {@link ScreenFlashView} to provide the
     * {@link ImageCapture.ScreenFlash} implementation which can be passed to the
     * {@link ImageCapture#setScreenFlash(ImageCapture.ScreenFlash)} API. The following example
     * shows the API usage.
     * <pre>{@code
     * mPreviewView.setScreenFlashWindow(activity.getWindow());
     * mImageCapture.setScreenFlash(mPreviewView.getScreenFlash());
     * mImageCapture.setFlashMode(ImageCapture.FLASH_MODE_SCREEN);
     * mImageCapture.takePhoto(mCameraExecutor, mOnImageSavedCallback);
     * }</pre>
     *
     * @return An {@link ImageCapture.ScreenFlash} implementation provided by
     * {@link ScreenFlashView#getScreenFlash()} which can be null if a non-null {@code Window}
     * instance hasn't been set.
     *
     * @see ScreenFlashView#getScreenFlash()
     * @see ImageCapture#FLASH_MODE_SCREEN
     */
    @UiThread
    public ImageCapture.@Nullable ScreenFlash getScreenFlash() {
        return getScreenFlashInternal();
    }

    /**
     * Sets the color of the top overlay view during screen flash.
     *
     * @param color The color value of the top overlay.
     *
     * @see #getScreenFlash()
     * @see ImageCapture#FLASH_MODE_SCREEN
     */
    public void setScreenFlashOverlayColor(@ColorInt int color) {
        mScreenFlashView.setBackgroundColor(color);
    }

    /**
     * Returns the view's display if it is {@link Display#DEFAULT_DISPLAY} or (on API 36.1+)
     * another built-in display; otherwise returns {@link Display#DEFAULT_DISPLAY}, falling back
     * to the view's display if unavailable.
     *
     * <p>Returns {@code null} when {@link #getDisplay()} returns {@code null} to indicate the
     * layout is not ready.
     */
    @Nullable
    Display getTargetDisplay() {
        Display viewDisplay = getDisplay();
        if (viewDisplay == null) {
            // Let it return null to indicate layout is not ready.
            return null;
        }
        int viewDisplayId = viewDisplay.getDisplayId();
        if (viewDisplayId == Display.DEFAULT_DISPLAY) {
            return viewDisplay;
        }
        DisplayManager displayManager = getDisplayManager();
        if (isSecondaryBuiltInDisplay(displayManager, viewDisplayId)) {
            return viewDisplay;
        }
        Display display = displayManager != null
                ? displayManager.getDisplay(Display.DEFAULT_DISPLAY) : null;
        return display != null ? display : viewDisplay;
    }

    private boolean isSecondaryBuiltInDisplay(
            @Nullable DisplayManager displayManager, int displayId) {
        if (mIsListeningToDisplayChange && displayId == mCachedBuiltInCheckDisplayId) {
            return mCachedIsBuiltInDisplay;
        }
        boolean isBuiltIn = false;
        if (displayManager != null
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
                && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            for (Display builtInDisplay : Api36Point1Impl.getBuiltInDisplays(displayManager)) {
                if (builtInDisplay.getDisplayId() == displayId) {
                    isBuiltIn = true;
                    break;
                }
            }
        }
        if (mIsListeningToDisplayChange) {
            mCachedBuiltInCheckDisplayId = displayId;
            mCachedIsBuiltInDisplay = isBuiltIn;
        }
        return isBuiltIn;
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private static final class Api36Point1Impl {
        private Api36Point1Impl() {
        }

        static Display @NonNull [] getBuiltInDisplays(@NonNull DisplayManager displayManager) {
            return displayManager.getDisplays(
                    DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS);
        }
    }

    /**
     * Listener for display rotation changes.
     *
     * <p> When the device is rotated 180° from side to side, the activity is not
     * destroyed and recreated. In some foldable or large screen devices, when rotating devices
     * in multi-window mode, it's also possible that activity is not recreated. This class is
     * necessary to make sure preview's display rotation gets updated when that happens.
     */
    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    class DisplayRotationListener implements DisplayManager.DisplayListener {
        @Override
        public void onDisplayAdded(int displayId) {
            mCachedBuiltInCheckDisplayId = Display.INVALID_DISPLAY;
            if (mCameraController != null && !mIsAttachedToController) {
                attachToControllerIfReady(true);
            }
        }

        @Override
        public void onDisplayRemoved(int displayId) {
            mCachedBuiltInCheckDisplayId = Display.INVALID_DISPLAY;
        }

        @Override
        public void onDisplayChanged(int displayId) {
            Display viewDisplay = getDisplay();
            if (displayId != Display.DEFAULT_DISPLAY
                    && (viewDisplay == null || viewDisplay.getDisplayId() != displayId)) {
                return;
            }
            Display display = getTargetDisplay();
            if (display != null && display.getDisplayId() == displayId) {
                if (updateAcceptedDisplayRotation(/* acceptAnyRotation= */ false, display)) {
                    redrawPreview();
                }
                if (mCameraController != null && !mIsAttachedToController) {
                    attachToControllerIfReady(true);
                }
            }
        }
    }
}
