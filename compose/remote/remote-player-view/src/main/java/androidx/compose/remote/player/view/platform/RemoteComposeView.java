/*
 * Copyright (C) 2023 The Android Open Source Project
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
package androidx.compose.remote.player.view.platform;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.LayoutCallback;
import androidx.compose.remote.core.Limiter;
import androidx.compose.remote.core.Limits;
import androidx.compose.remote.core.RcResolver;
import androidx.compose.remote.core.RemoteClock;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.SystemClock;
import androidx.compose.remote.core.input.PointerInputRouter;
import androidx.compose.remote.core.operations.ColorTheme;
import androidx.compose.remote.core.operations.Header;
import androidx.compose.remote.core.operations.RootContentBehavior;
import androidx.compose.remote.core.operations.Theme;
import androidx.compose.remote.core.operations.Utils;
import androidx.compose.remote.core.operations.loom.PatternCallback;
import androidx.compose.remote.player.core.RemoteDocument;
import androidx.compose.remote.player.core.platform.AndroidCustomContext;
import androidx.compose.remote.player.core.platform.AndroidRemoteContext;
import androidx.compose.remote.player.core.platform.FloatsToPath;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;

/**
 * Internal view handling the actual painting / interactions
 *
 * <p>Its role is to paint a document as an AndroidView as well as handling user interactions
 * (touch/click).
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteComposeView extends FrameLayout
        implements View.OnAttachStateChangeListener, LayoutCallback {

    static final boolean USE_VIEW_AREA_CLICK = true; // Use views to represent click areas
    static final float POST_TO_NEXT_FRAME_THRESHOLD = 60f;
    private String mErrorMessage = "";

    RemoteClock mClock;

    RemoteDocument mDocument = null;
    int mTheme = Theme.SYSTEM;
    boolean mInActionDown = false;
    int mDebug = 0;
    boolean mHasClickAreas = false;
    boolean mUseGestureDetector = false;
    Point mActionDownPoint = new Point(0, 0);
    Point mActionCurrentPoint = new Point(0, 0);
    int mTouchSlop;
    int mDoubleTapSlop;
    int mDoubleTapSlopSquare;
    long mLongPressTimeout;
    long mDoubleTapTimeout;

    AndroidCustomContext mAndroidCustomContext = null;
    private @Nullable AndroidTextInputSupport mTextInputSupport = null;
    @Nullable RcResolver mRcResolver = null;
    AndroidRemoteContext mARContext;
    Map<Integer, Object> mResolvedData = null;
    PatternCallback mPatternCallback = null;

    float mDensity = Float.NaN;
    long mStart;
    long mFrameTimeNanos = 0;

    private final Limiter mLimiter = new Limiter();
    long mLastFrameDelay = 1;
    float mMaxFrameRate = Limits.DEFAULT_MAX_FPS; // frames per seconds
    long mMaxFrameDelay = (long) (1000 / mMaxFrameRate);

    long mLastFrameCall;

    private long mDownTime;
    private float mDownX, mDownY;
    private long mLastUpTime;
    private float mLastUpX, mLastUpY;
    private boolean mIsDoubleTap = false;
    private boolean mHasMoved = false;
    private boolean mIsLongPressPerformed = false;

    private void init(@NonNull Context context) {
        ViewConfiguration vc = ViewConfiguration.get(context);
        mTouchSlop = vc.getScaledTouchSlop();
        mDoubleTapSlop = vc.getScaledDoubleTapSlop();
        mDoubleTapSlopSquare = mDoubleTapSlop * mDoubleTapSlop;
        mLongPressTimeout = ViewConfiguration.getLongPressTimeout();
        mDoubleTapTimeout = ViewConfiguration.getDoubleTapTimeout();

        addOnAttachStateChangeListener(this);
        setClock(RemoteClock.SYSTEM);
    }

    @SuppressWarnings("ReferenceEquality") // mClock == RemoteClock.SYSTEM
    private long computeFrameMillis(long clockNano) {
        long frameMillis = mClock.millis();
        if (mClock == RemoteClock.SYSTEM && mFrameTimeNanos > 0) {
            frameMillis += (mFrameTimeNanos - clockNano) / 1_000_000L;
        }
        return frameMillis;
    }

    private Choreographer mChoreographer;
    final Choreographer.FrameCallback mFrameCallback =
            new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    mFrameTimeNanos = frameTimeNanos;
                    mARContext.currentTime = computeFrameMillis(mClock.nanoTime());
                    mARContext.setDebug(mDebug);
                    postInvalidateOnAnimation();
                }
            };

    private final ViewTreeObserver.OnGlobalLayoutListener mGlobalLayoutListener =
            new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    updateOrigin();
                }
            };

    int[] mLocationCache = new int[2];
    private ViewTreeObserver mRegisteredObserver;
    private boolean mIsAttached = false;

    private void updateOrigin() {
        if (mDocument != null) {
            getLocationOnScreen(mLocationCache);
            mDocument.getDocument().setOrigin(mLocationCache[0], mLocationCache[1]);
        }
    }

    private void updateGlobalLayoutListener() {
        if (mRegisteredObserver != null && mRegisteredObserver.isAlive()) {
            mRegisteredObserver.removeOnGlobalLayoutListener(mGlobalLayoutListener);
        }
        mRegisteredObserver = null;

        if (mIsAttached
                && mDocument != null
                && mDocument.getDocument().useFeature(Header.FEATURE_LT_RESIZE)) {
            mRegisteredObserver = getViewTreeObserver();
            mRegisteredObserver.addOnGlobalLayoutListener(mGlobalLayoutListener);
            updateOrigin();
        }
    }

    /**
     * Constructor for RemoteComposeView.
     *
     * @param context The Context the view is running in.
     */
    public RemoteComposeView(@NonNull Context context) {
        super(context);
        init(context);
    }

    /**
     * Constructor for RemoteComposeView.
     *
     * @param context The Context the view is running in.
     * @param attrs   The attributes of the XML tag that is inflating the view.
     */
    public RemoteComposeView(@NonNull Context context, @NonNull AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    /**
     * Constructor for RemoteComposeView.
     *
     * @param context      The Context the view is running in.
     * @param attrs        The attributes of the XML tag that is inflating the view.
     * @param defStyleAttr An attribute in the current theme that contains a reference to a style
     *                     resource that supplies default values for the view.
     */
    public RemoteComposeView(
            @NonNull Context context, @NonNull AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
        setBackgroundColor(Color.WHITE);
    }

    /**
     * Constructor for RemoteComposeView.
     *
     * @param context      The Context the view is running in.
     * @param attrs        The attributes of the XML tag that is inflating the view.
     * @param defStyleAttr An attribute in the current theme that contains a reference to a style
     *                     resource that supplies default values for the view.
     * @param clock        The {@link Clock} to use for timing.
     */
    public RemoteComposeView(
            @NonNull Context context,
            @NonNull AttributeSet attrs,
            int defStyleAttr,
            @NonNull Clock clock) {
        super(context, attrs, defStyleAttr);
        init(context);
        setBackgroundColor(Color.WHITE);
        setClock(new SystemClock(clock));
    }

    /**
     * Sets the {@link Clock} for the view. This will also reset the start time, last frame call
     * time, and create a new {@link AndroidRemoteContext} with the given clock.
     *
     * @param clock The {@link Clock} to set.
     */
    private void setClock(@NonNull RemoteClock clock) {
        this.mClock = clock;
        mStart = clock.nanoTime();
        mFrameTimeNanos = 0;
        mLastFrameCall = clock.millis();
        mARContext = new AndroidRemoteContext(clock);
        mARContext.setAndroidContext(getContext());
        mARContext.setEdgeEffectBuilder(() -> new EdgeEffect(getContext()));
        mARContext.setRcResolver(mRcResolver);
        // The platform values for the handlers reached through the PointerInputRouter.
        mARContext.setTouchSlop(mTouchSlop);
        mARContext.setDoubleTapSlop(mDoubleTapSlop);
        mARContext.setLongPressTimeoutMillis(mLongPressTimeout);
        mARContext.setDoubleTapTimeoutMillis(mDoubleTapTimeout);
    }

    /** Sets the debug mode for the view. */
    public void setDebug(int value) {
        if (mDebug != value) {
            mDebug = value;
            if (USE_VIEW_AREA_CLICK) {
                for (int i = 0; i < getChildCount(); i++) {
                    View child = getChildAt(i);
                    if (child instanceof ClickAreaView) {
                        ((ClickAreaView) child).setDebug(mDebug == 1);
                    }
                }
            }
            invalidate();
        }
    }

    /**
     * Sets the {@link RemoteDocument} for the view to render. This will also reset the clock and
     * frame rate, initialize the context, and update click areas.
     *
     * @param value The {@link RemoteDocument} to set.
     */
    @SuppressWarnings("ReferenceEquality") // newClock != mClock
    public void setDocument(@NonNull RemoteDocument value) {
        RemoteClock newClock = value.getClock();
        if (newClock != mClock) {
            mClock = newClock;
            mStart = mClock.nanoTime();
            mFrameTimeNanos = 0;
            mLastFrameCall = mClock.millis();
            mARContext.setClock(mClock);
        }

        if (mTextInputSupport != null && mTextInputSupport.isEditing()) {
            mTextInputSupport.stopTextInput();
        }
        mDocument = value;
        mARContext.setPaintContext(null);
        if (mPatternCallback != null) {
            mDocument.getDocument().setMacroCallback(mPatternCallback);
        }
        mLimiter.setMaxFps(Limits.DEFAULT_MAX_FPS);
        mLimiter.setMaxAvgFps(Limits.DEFAULT_MAX_AVG_FPS);
        mLimiter.setWindow(Limits.DEFAULT_WINDOW_SEC);
        mMaxFrameRate = Limits.DEFAULT_MAX_FPS;
        mMaxFrameDelay = (long) (1000 / mMaxFrameRate);
        mDocument.initializeContext(mARContext, mResolvedData);
        mDisable = false;
        if (mDocument.getDocument().bitmapMemory() > Limits.MAX_BITMAP_MEMORY) {
            mDisable = true;
            mErrorMessage =
                    "Bitmap memory "
                            + mDocument.getDocument().bitmapMemory() / (1024 * 1024)
                            + "MB!";
        }
        mARContext.setDocLoadTime();
        mARContext.setAnimationEnabled(true);
        mDensity = getContext().getResources().getDisplayMetrics().density;
        mARContext.setDensity(mDensity);
        mARContext.setUseChoreographer(true);
        setContentDescription(mDocument.getDocument().getContentDescription());

        mDocument.getDocument().setLayoutCallback(this);
        mUseGestureDetector =
                !(mDocument.getDocument().featureIntValue(Header.FEATURE_CLICK_VERSION) == 1);
        updateGlobalLayoutListener();
        updateClickAreas();
        requestLayout();
        mARContext.loadFloat(RemoteContext.ID_TOUCH_EVENT_TIME, -Float.MAX_VALUE);
        mARContext.loadFloat(RemoteContext.ID_FONT_SIZE, getDefaultTextSize());
        try {
            mDocument.applyDataOperations(mARContext);
        } catch (Exception e) {
            e.printStackTrace();
            mDisable = true;
            mErrorMessage = e.getMessage();
            invalidate();
        }
        mFocusSupport.onDocumentChanged(getActiveDocument(), mARContext);
        invalidate();
        Integer debug = (Integer) mDocument.getDocument().getProperty(Header.DEBUG);
        if (debug != null) {
            if (debug > 0) {
                System.out.println("Debug level set to " + debug);
                setDebug(debug);
            }
        }
        Integer fps = (Integer) mDocument.getDocument().getProperty(Header.DOC_DESIRED_FPS);
        if (fps != null && fps > 0) {
            setMaxFps(Math.min(fps, Limits.MAX_FPS));
        }
        mLimiter.reset();
    }

    @Override
    public void onViewAttachedToWindow(@NonNull View view) {
        mIsAttached = true;
        mLimiter.reset();
        if (mChoreographer == null) {
            mChoreographer = Choreographer.getInstance();
            mChoreographer.postFrameCallback(mFrameCallback);
        }
        updateGlobalLayoutListener();
        mDensity = getContext().getResources().getDisplayMetrics().density;
        mARContext.setDensity(mDensity);
        if (mDocument == null) {
            return;
        }
        mFocusSupport.onAttachedToWindow(getActiveDocument(), mARContext);
        updateClickAreas();
    }

    private void updateClickAreas() {
        if (USE_VIEW_AREA_CLICK && mDocument != null) {
            mHasClickAreas = false;
            Set<CoreDocument.ClickAreaRepresentation> clickAreas =
                    mDocument.getDocument().getClickAreas();
            removeAllViews();
            for (CoreDocument.ClickAreaRepresentation area : clickAreas) {
                ClickAreaView viewArea =
                        new ClickAreaView(
                                getContext(),
                                mDebug == 1,
                                area.getId(),
                                area.getContentDescription(),
                                area.getMetadata());
                int w = (int) area.width();
                int h = (int) area.height();
                FrameLayout.LayoutParams param = new FrameLayout.LayoutParams(w, h);
                param.width = w;
                param.height = h;
                param.leftMargin = (int) area.getLeft();
                param.topMargin = (int) area.getTop();
                viewArea.setOnClickListener(
                        view1 ->
                                mDocument
                                        .getDocument()
                                        .performClick(
                                                mARContext, area.getId(), area.getMetadata()));
                addView(viewArea, param);
            }
            if (!clickAreas.isEmpty()) {
                mHasClickAreas = true;
            }
        }
    }

    /**
     * Sets the haptic engine for the view
     *
     * @param engine the HapticEngine
     */
    public void setHapticEngine(CoreDocument.@NonNull HapticEngine engine) {
        mDocument.getDocument().setHapticEngine(engine);
    }

    /**
     * Sets the sound engine for the view. Used by {@link SoundSupport} to enable
     * low-latency sound-effect playback.
     *
     * @param engine the SoundEngine
     */
    public void setSoundEngine(CoreDocument.@NonNull SoundEngine engine) {
        mDocument.getDocument().setSoundEngine(engine);
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull View view) {
        mIsAttached = false;
        mFrameTimeNanos = 0;
        mLimiter.reset();
        updateGlobalLayoutListener();
        if (mChoreographer != null) {
            mChoreographer.removeFrameCallback(mFrameCallback);
            mChoreographer = null;
        }
        mFocusSupport.onDetachedFromWindow();
        removeAllViews();
    }

    /**
     * Get a array of the names of the "named colors" defined in the loaded doc
     *
     * @return array of names or null
     */
    public String @Nullable [] getNamedColors() {
        return mDocument.getNamedColors();
    }

    /**
     * Get a array of the names of the "Themed Colors" defined in the loaded doc
     *
     * @return array of names or null
     */
    public @NonNull ArrayList<ColorTheme> getThemedColors() {
        return mDocument.getThemedColors();
    }

    /**
     * Gets a array of Names of the named variables of a specific type defined in the loaded doc.
     *
     * @param type the type of variable NamedVariable.COLOR_TYPE, STRING_TYPE, etc
     * @return array of name or null
     */
    public String @NonNull [] getNamedVariables(int type) {
        return mDocument.getNamedVariables(type);
    }

    /**
     * set the color associated with this name.
     *
     * @param colorName  Name of color typically "android.xxx"
     * @param colorValue "the argb value"
     */
    public void setColor(@NonNull String colorName, int colorValue) {
        mARContext.setNamedColorOverride(colorName, colorValue);
    }

    /**
     * set the value of a long associated with this name.
     *
     * @param name  Name of color typically "android.xxx"
     * @param value the long value
     */
    public void setLong(@NonNull String name, long value) {
        mARContext.setNamedLong(name, value);
    }

    /**
     * Get the document associated with this RemoteComposeView
     *
     * @return the document
     */
    public @NonNull RemoteDocument getDocument() {
        return mDocument;
    }

    /**
     * Set a local named string
     *
     * @param name    name of the string
     * @param content value of the string
     */
    public void setLocalString(@NonNull String name, @NonNull String content) {
        mARContext.setNamedStringOverride(name, content);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    /**
     * Clear a local named string
     *
     * @param name name to clear
     */
    public void clearLocalString(@NonNull String name) {
        mARContext.clearNamedStringOverride(name);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    /**
     * Set a local named int
     *
     * @param name    name of the int
     * @param content value of the int
     */
    public void setLocalInt(@NonNull String name, int content) {
        mARContext.setNamedIntegerOverride(name, content);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    /**
     * Clear a local named int
     *
     * @param name name to clear
     */
    public void clearLocalInt(@NonNull String name) {
        mARContext.clearNamedIntegerOverride(name);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    /** Set a local named color */
    public void setLocalColor(@NonNull String name, int content) {
        mARContext.setNamedColorOverride(name, content);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    /** Clear a local named color */
    public void clearLocalColor(@NonNull String name) {
        mARContext.clearNamedDataOverride(name);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    /**
     * Get the animation time
     *
     * @return the animation time
     */
    public float getAnimationTime() {
        return mARContext.getAnimationTime();
    }

    /**
     * Set a local named float
     *
     * @param name    name of the float
     * @param content value of the float
     */
    public void setLocalFloat(@NonNull String name, @NonNull Float content) {
        mARContext.setNamedFloatOverride(name, content);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    /**
     * Clear a local named float
     *
     * @param name name to clear
     */
    public void clearLocalFloat(@NonNull String name) {
        mARContext.clearNamedFloatOverride(name);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    /**
     * Set a local named bitmap
     *
     * @param name    name of the bitmap
     * @param content value of the bitmap
     */
    public void setLocalBitmap(@NonNull String name, @NonNull Bitmap content) {
        mARContext.setNamedDataOverride(name, content);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    /**
     * Clear a local named bitmap
     *
     * @param name name to clear.
     */
    public void clearLocalBitmap(@NonNull String name) {
        mARContext.clearNamedDataOverride(name);
        if (mDocument != null) {
            mDocument.invalidate();
        }
    }

    int copySensorListeners(int @NonNull [] ids) {
        int count = 0;
        for (int id = RemoteContext.ID_ACCELERATION_X; id <= RemoteContext.ID_LIGHT; id++) {
            if (mARContext.mRemoteComposeState.hasListener(id)) {
                ids[count++] = id;
            }
        }
        return count;
    }

    /** set a float externally */
    public void setExternalFloat(int id, float value) {
        mARContext.loadFloat(id, value);
    }

    /**
     * Returns true if the document supports drag touch events
     *
     * @return true if draggable content, false otherwise
     */
    public boolean isDraggable() {
        if (mDocument == null) {
            return false;
        }
        return mDocument.getDocument().hasTouchListener();
    }

    /**
     * Returns true if the document declares vertical scrolling.
     *
     * <p>See {@link CoreDocument#hasVerticalScroll()}.
     *
     * @return true if the document contains a vertical scroll container, or its header declares
     *     vertical scrolling, false otherwise
     */
    public boolean isVerticallyScrollable() {
        if (mDocument == null) {
            return false;
        }
        return mDocument.getDocument().hasVerticalScroll();
    }

    /**
     * Returns true if the document declares horizontal scrolling.
     *
     * <p>See {@link CoreDocument#hasHorizontalScroll()}.
     *
     * @return true if the document contains a horizontal scroll container, or its header declares
     *     horizontal scrolling, false otherwise
     */
    public boolean isHorizontallyScrollable() {
        if (mDocument == null) {
            return false;
        }
        return mDocument.getDocument().hasHorizontalScroll();
    }

    /**
     * Check shaders and disable them
     *
     * @param shaderControl the callback to validate the shader
     */
    public void checkShaders(CoreDocument.@NonNull ShaderControl shaderControl) {
        mDocument.getDocument().checkShaders(mARContext, shaderControl);
    }

    /** Set to true to use the choreographer */
    public void setUseChoreographer(boolean value) {
        mARContext.setUseChoreographer(value);
    }

    /** Set the instantaneous maximum frame rate (e.g. 60 or 120 fps). */
    public void setMaxFps(int maxFps) {
        mLimiter.setMaxFps(maxFps);
        mMaxFrameRate = mLimiter.getMaxFps();
        mMaxFrameDelay = (long) (1000 / mMaxFrameRate);
    }

    /** Returns the instantaneous maximum frame rate. */
    public int getMaxFps() {
        return mLimiter.getMaxFps();
    }

    /** Set the sustained average frame rate limit over the sliding window (e.g. 10 fps). */
    public void setMaxAvgFps(int maxAvgFps) {
        mLimiter.setMaxAvgFps(maxAvgFps);
    }

    /** Returns the sustained average frame rate limit. */
    public int getMaxAvgFps() {
        return mLimiter.getMaxAvgFps();
    }

    /** Set the duration of the rolling average window in seconds. */
    public void setFpsWindow(int windowSeconds) {
        mLimiter.setWindow(windowSeconds);
    }

    /** Returns the duration of the rolling average window in seconds. */
    public int getFpsWindow() {
        return mLimiter.getWindow();
    }

    /** Temporarily boost the frame rate back to maxFps (clears window throttling). */
    public void touchBoost() {
        mLimiter.touchBoost();
    }

    /** Returns the current RemoteContext */
    public @NonNull RemoteContext getRemoteContext() {
        return mARContext;
    }

    /**
     * Get a named float value.
     *
     * @param name name of the float
     * @return the value
     */
    public float getNamedFloat(@NonNull String name) {
        int id = mARContext.getVariableId(name);
        if (id == -1) {
            return Float.NaN;
        }
        return mARContext.getFloat(id);
    }

    /**
     * Get a named string value.
     *
     * @param name name of the string
     * @return the value
     */
    public @Nullable String getNamedString(@NonNull String name) {
        int id = mARContext.getVariableId(name);
        if (id == -1) {
            return null;
        }
        return mARContext.getText(id);
    }

    /**
     * Get a named path value.
     *
     * @param name name of the path
     * @param path path to set
     * @return true if the path was set
     */
    public boolean getNamedPath(@NonNull String name, @NonNull Path path) {
        int id = mARContext.getVariableId(name);
        if (id == -1) {
            return false;
        }
        Path preComputed = (Path) mARContext.mRemoteComposeState.getPath(id);
        if (preComputed != null) {
            path.set(preComputed);
            return true;
        }
        float[] pathData = mARContext.mRemoteComposeState.getPathData(id);
        FloatsToPath.genPath(path, pathData, 0, 1);

        return true;
    }

    /**
     * Update the current document with the data contained in the passed document
     *
     * @param document document containing updates
     */
    public void applyUpdate(@NonNull RemoteDocument document) {
        if (mDisable || mDocument == null) {
            return;
        }
        try {
            mDocument.getDocument().applyUpdate(document.getDocument());
        } catch (Throwable t) {
            mErrorMessage = t.getMessage();
            mDisable = true;
        }
    }

    @Override
    public void onRequestLayout() {
        requestLayout();
    }

    /**
     * Set a custom support object
     *
     * @param androidCustomSupport the custom support object
     */
    public void setCustomSupport(@Nullable AndroidCustomContext androidCustomSupport) {
        mAndroidCustomContext = androidCustomSupport;
    }

    /**
     * Returns the text input support used to edit strings declared editable by a text input
     * modifier, creating it on first use.
     */
    public @NonNull AndroidTextInputSupport getTextInputSupport() {
        if (mTextInputSupport == null) {
            mTextInputSupport = new AndroidTextInputSupport(this);
        }
        return mTextInputSupport;
    }

    /**
     * Set the host {@link RcResolver} plugin used to resolve embedded RemoteCompose document URLs
     * into serialized {@code byte[]} buffers.
     *
     * @param resolver the {@link RcResolver} plugin, or {@code null} to disable resolution
     */
    public void setRcResolver(@Nullable RcResolver resolver) {
        if (mRcResolver == resolver) {
            return;
        }
        mRcResolver = resolver;
        if (mARContext != null) {
            mARContext.setRcResolver(resolver);
        }
        if (mDocument != null) {
            mDocument.invalidate();
            requestLayout();
            invalidate();
        }
    }

    /**
     * Return the current {@link RcResolver} plugin used to resolve embedded RemoteCompose document
     * URLs.
     *
     * @return the {@link RcResolver} plugin, or {@code null}
     */
    public @Nullable RcResolver getRcResolver() {
        return mRcResolver;
    }

    /** Interface to receive click events on components. */
    public interface ClickCallbacks {
        /**
         * Called to notify the document that something has been clicked on.
         *
         * @param id       The id for component clicked on.
         * @param metadata Optional metadata for the event.
         */
        void click(int id, @NonNull String metadata);
    }

    /**
     * Add a listener to events sent from this document, with an id and optional metadata.
     *
     * @param callback the callback to process events.
     */
    public void addIdActionListener(@NonNull ClickCallbacks callback) {
        if (mDocument == null) {
            return;
        }
        mDocument.getDocument().addIdActionListener((id, metadata) -> callback.click(id, metadata));
    }

    public int getTheme() {
        return mTheme;
    }

    public void setTheme(int theme) {
        this.mTheme = theme;
    }

    private VelocityTracker mVelocityTracker = null;

    private boolean useDisallowInterceptTouch() {
        if (mDocument != null) {
            return mDocument.useFeature(Header.FEATURE_DISALLOW_INTERCEPT_TOUCH);
        }
        return true;
    }

    PointerInputManager mPointerInputManager = new PointerInputManager();
    private final @NonNull FocusSupport mFocusSupport = new FocusSupport(this);

    private @Nullable RemoteDocument getActiveDocument() {
        return mDisable ? null : mDocument;
    }

    /**
     * Returns {@code true} if the loaded document contains at least one visible focusable
     * component.
     */
    public boolean hasFocusableComponents() {
        return mFocusSupport.hasFocusableComponents(getActiveDocument());
    }

    /**
     * Synchronizes accessibility virtual view keyboard focus with the currently focused component.
     */
    public void syncAccessibilityFocus() {
        mFocusSupport.syncAccessibilityFocus(getActiveDocument(), mARContext);
    }

    /** Unregisters this view's owner focus callback from the active document's focus manager. */
    public void detachFocusCallback() {
        mFocusSupport.onDocumentCleared(getActiveDocument(), mARContext);
    }

    boolean requestOwnerFocus() {
        return super.requestFocus();
    }

    boolean requestOwnerFocusFromTouch() {
        return super.requestFocusFromTouch();
    }

    void clearOwnerFocus() {
        super.clearFocus();
    }

    @Override
    protected void onFocusChanged(
            boolean gainFocus, int direction, @Nullable Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        mFocusSupport.onFocusChanged(
                getActiveDocument(), mARContext, gainFocus, direction, previouslyFocusedRect);
    }

    @Override
    public void getFocusedRect(@NonNull Rect r) {
        if (!mFocusSupport.getFocusedRect(getActiveDocument(), mARContext, r)) {
            super.getFocusedRect(r);
        }
    }

    @Override
    public boolean dispatchKeyEvent(@NonNull KeyEvent event) {
        return mFocusSupport.dispatchKeyEvent(getActiveDocument(), mARContext, event)
                || super.dispatchKeyEvent(event);
    }

    /**
     * Dispatches touch events through the unified pointer input manager when enabled.
     *
     * @param event motion event to dispatch
     * @return true if event was consumed, false otherwise
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {

        if (!mDocument.useFeature(Header.FEATURE_UNIFIED_POINTER_INPUT)) {
            return super.dispatchTouchEvent(event);
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                // Like the legacy touch path, do not limit the frame rate during a touch.
                mLimiter.touchBoost();
                break;
            default:
                break;
        }

        int eventStatus = mPointerInputManager.dispatchTouchEvent(mARContext, mDocument, event);
        // Like Compose, claim the stream whenever it reached a pointer handler, even if nothing
        // consumed it yet: a scroll container observes the down without consuming it and would
        // otherwise never see the subsequent moves.
        boolean handled =
                (eventStatus
                                & (PointerInputRouter.POINTER_STATUS_CONSUMED
                                        | PointerInputRouter.POINTER_STATUS_DISPATCHED))
                        != 0;
        if (handled) {
            invalidate();
        }
        return handled;
    }

    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        int index = event.getActionIndex();
        int pointerId = event.getPointerId(index);
        if (USE_VIEW_AREA_CLICK && mHasClickAreas) {
            return super.onTouchEvent(event);
        }
        if (mDisable || mDocument == null) {
            return false;
        }
        try {
            CoreDocument doc = mDocument.getDocument();
            float x = event.getX();
            float y = event.getY();
            long time = event.getEventTime();

            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (mTextInputSupport != null) {
                        mTextInputSupport.onTouchDown(x, y);
                    }
                    mLimiter.touchBoost();
                    mDownTime = time;
                    mDownX = x;
                    mDownY = y;
                    mInActionDown = true;
                    mHasMoved = false;
                    mIsLongPressPerformed = false;

                    if (mUseGestureDetector) {
                        if (time - mLastUpTime < mDoubleTapTimeout) {
                            float dx = x - mLastUpX;
                            float dy = y - mLastUpY;
                            if (dx * dx + dy * dy < mDoubleTapSlopSquare) {
                                mIsDoubleTap = true;
                            } else {
                                mIsDoubleTap = false;
                            }
                        } else {
                            mIsDoubleTap = false;
                        }
                    }

                    if (doc.hasTouchListener()) {
                        mARContext.loadFloat(
                                RemoteContext.ID_TOUCH_EVENT_TIME, mARContext.getAnimationTime());
                        boolean handled = doc.touchDown(mARContext, x, y);
                        if (handled) {
                            if (mVelocityTracker == null) {
                                mVelocityTracker = VelocityTracker.obtain();
                            } else {
                                mVelocityTracker.clear();
                            }
                            mVelocityTracker.addMovement(event);
                            if (useDisallowInterceptTouch() && doc.hasAppliedTouchOperations()) {
                                requestDisallowInterceptTouchEvent(true);
                            }
                            invalidate();
                            return true;
                        }
                    }
                    mInActionDown = false;
                    return false;

                case MotionEvent.ACTION_CANCEL:
                    mInActionDown = false;
                    if (useDisallowInterceptTouch()) {
                        requestDisallowInterceptTouchEvent(false);
                    }
                    if (doc.hasTouchListener()) {
                        if (mVelocityTracker == null) {
                            // No down was ever handled by the document: nothing to cancel.
                            return false;
                        }
                        mVelocityTracker.computeCurrentVelocity(1000);
                        float dx = mVelocityTracker.getXVelocity(pointerId);
                        float dy = mVelocityTracker.getYVelocity(pointerId);
                        doc.touchCancel(mARContext, x, y, dx, dy);
                        invalidate();
                        return true;
                    }
                    return false;

                case MotionEvent.ACTION_UP:
                    mLimiter.touchBoost();
                    mInActionDown = false;
                    if (useDisallowInterceptTouch()) {
                        requestDisallowInterceptTouchEvent(false);
                    }
                    mActionCurrentPoint.x = (int) x;
                    mActionCurrentPoint.y = (int) y;
                    boolean handled = false;
                    if (!mHasMoved) {
                        if (mIsDoubleTap) {
                            boolean handledDouble = doc.onDoubleClick(mARContext, x, y);
                            if (useDisallowInterceptTouch() && !handledDouble) {
                                performClick();
                            }
                            mLastUpTime = 0;
                            mIsDoubleTap = false;
                            handled = true;
                        } else if (!mIsLongPressPerformed) {
                            long duration = time - mDownTime;
                            if (mUseGestureDetector && duration >= mLongPressTimeout) {
                                doc.onLongPress(mARContext, x, y);
                                mLastUpTime = 0;
                            } else {
                                performClick();
                                mLastUpTime = time;
                                mLastUpX = x;
                                mLastUpY = y;
                                handled = true;
                            }
                        }
                        invalidate();
                    }
                    if (doc.hasTouchListener()) {
                        if (mVelocityTracker == null) {
                            // No down was ever handled by the document: nothing to release.
                            return false;
                        }
                        mARContext.loadFloat(
                                RemoteContext.ID_TOUCH_EVENT_TIME, mARContext.getAnimationTime());
                        mVelocityTracker.computeCurrentVelocity(1000);
                        float dx = mVelocityTracker.getXVelocity(pointerId);
                        float dy = mVelocityTracker.getYVelocity(pointerId);
                        doc.touchUp(mARContext, x, y, dx, dy);
                        invalidate();
                        handled = true;
                    }
                    return handled;

                case MotionEvent.ACTION_MOVE:
                    mLimiter.touchBoost();
                    float dx = x - mDownX;
                    float dy = y - mDownY;
                    if (!mHasMoved) {
                        if (dx * dx + dy * dy > mTouchSlop * mTouchSlop) {
                            mHasMoved = true;
                        }
                    }
                    if (mInActionDown) {
                        if (useDisallowInterceptTouch() && mHasMoved) {
                            boolean isHorizontalDrag = Math.abs(dx) > Math.abs(dy);
                            boolean isVerticalDrag = Math.abs(dy) > Math.abs(dx);

                            if (isHorizontalDrag && doc.canScrollHorizontally()) {
                                requestDisallowInterceptTouchEvent(true);
                            } else if (isVerticalDrag && doc.canScrollVertically()) {
                                requestDisallowInterceptTouchEvent(true);
                            } else if (isHorizontalDrag || isVerticalDrag) {
                                mInActionDown = false;
                                requestDisallowInterceptTouchEvent(false);
                                return false;
                            }
                        }
                        mActionCurrentPoint.x = (int) x;
                        mActionCurrentPoint.y = (int) y;
                        if (mVelocityTracker != null) {
                            mARContext.loadFloat(
                                    RemoteContext.ID_TOUCH_EVENT_TIME,
                                    mARContext.getAnimationTime());
                            mVelocityTracker.addMovement(event);
                            boolean repaint = doc.touchDrag(mARContext, x, y);
                            if (repaint) {
                                invalidate();
                            }
                        }
                        return true;
                    }
                    return false;
            }
            return false;
        } catch (Throwable e) {
            mErrorMessage = e.getMessage();
            mDisable = true;
            return false;
        }
    }

    @Override
    public boolean performClick() {
        if (USE_VIEW_AREA_CLICK && mHasClickAreas) {
            return super.performClick();
        }
        if (mDisable || mDocument == null) {
            return super.performClick();
        }
        boolean handled = false;
        try {
            handled =
                    mDocument
                            .getDocument()
                            .onClick(
                                    mARContext,
                                    (float) mActionCurrentPoint.x,
                                    (float) mActionCurrentPoint.y);
        } catch (Throwable e) {
            mErrorMessage = e.getMessage();
            mDisable = true;
        }
        if (useDisallowInterceptTouch()) {
            if (!handled) {
                ViewParent parent = getParent();
                if (parent instanceof View) {
                    ((View) parent).performClick();
                }
            }
            requestDisallowInterceptTouchEvent(false);
        }
        super.performClick();
        invalidate();
        return true;
    }

    @Override
    public boolean performLongClick() {
        if (!useDisallowInterceptTouch()) {
            return super.performLongClick();
        }
        if (USE_VIEW_AREA_CLICK && mHasClickAreas) {
            return super.performLongClick();
        }
        if (mDisable || mDocument == null) {
            return super.performLongClick();
        }
        boolean handled = false;
        try {
            handled =
                    mDocument
                            .getDocument()
                            .onLongPress(
                                    mARContext,
                                    (float) mActionCurrentPoint.x,
                                    (float) mActionCurrentPoint.y);
        } catch (Throwable e) {
            mErrorMessage = e.getMessage();
            mDisable = true;
        }
        if (!handled) {
            ViewParent parent = getParent();
            if (parent instanceof View) {
                ((View) parent).performLongClick();
            }
        }
        requestDisallowInterceptTouchEvent(false);
        super.performLongClick();
        invalidate();
        return true;
    }

    private int measureDimension(int measureSpec, int intrinsicSize) {
        int result = intrinsicSize;
        int mode = MeasureSpec.getMode(measureSpec);
        int size = MeasureSpec.getSize(measureSpec);
        switch (mode) {
            case MeasureSpec.EXACTLY:
                result = size;
                break;
            case MeasureSpec.AT_MOST:
                result = Integer.min(size, intrinsicSize);
                break;
            case MeasureSpec.UNSPECIFIED:
                result = intrinsicSize;
        }
        return result;
    }

    private static final float[] sScaleOutput = new float[2];

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (mDocument == null || mDisable) {
            int w =
                    mDocument == null
                            ? 0
                            : measureDimension(widthMeasureSpec, mDocument.getWidth());
            int h =
                    mDocument == null
                            ? 0
                            : measureDimension(heightMeasureSpec, mDocument.getHeight());
            setMeasuredDimension(w, h);
            return;
        }
        try {
            int preWidth = getWidth();
            int preHeight = getHeight();

            int w;
            int h;

            if (!mDocument.useFeature(Header.FEATURE_PAINT_MEASURE)) {
                int widthMode = MeasureSpec.getMode(widthMeasureSpec);
                int heightMode = MeasureSpec.getMode(heightMeasureSpec);
                int widthSize = MeasureSpec.getSize(widthMeasureSpec);
                int heightSize = MeasureSpec.getSize(heightMeasureSpec);
                float maxWidth = Float.MAX_VALUE;
                float maxHeight = Float.MAX_VALUE;
                switch (widthMode) {
                    case MeasureSpec.EXACTLY:
                        maxWidth = widthSize;
                        break;
                    case MeasureSpec.AT_MOST:
                        maxWidth = widthSize;
                        break;
                    case MeasureSpec.UNSPECIFIED:
                        break;
                }
                switch (heightMode) {
                    case MeasureSpec.EXACTLY:
                        maxHeight = heightSize;
                        break;
                    case MeasureSpec.AT_MOST:
                        maxHeight = heightSize;
                        break;
                    case MeasureSpec.UNSPECIFIED:
                        break;
                }

                if (mARContext.getPaintContext() != null) {
                    mARContext.currentTime = computeFrameMillis(mClock.nanoTime());
                    mDocument.getDocument().measure(mARContext, 0, maxWidth, 0, maxHeight);
                }

                w = measureDimension(widthMeasureSpec, mDocument.getWidth());
                h = measureDimension(heightMeasureSpec, mDocument.getHeight());

                if (mARContext.getPaintContext() == null) {
                    if (w == 0) {
                        w = (int) maxWidth;
                    }
                    if (h == 0) {
                        h = (int) maxHeight;
                    }
                }
            } else {
                w = measureDimension(widthMeasureSpec, mDocument.getWidth());
                h = measureDimension(heightMeasureSpec, mDocument.getHeight());
            }

            if (!USE_VIEW_AREA_CLICK) {
                if (mDocument.getDocument().getContentSizing()
                        == RootContentBehavior.SIZING_SCALE) {
                    mDocument.getDocument().computeScale(w, h, sScaleOutput);
                    w = (int) (mDocument.getWidth() * sScaleOutput[0]);
                    h = (int) (mDocument.getHeight() * sScaleOutput[1]);
                }
            }
            setMeasuredDimension(w, h);
            if (preWidth != w || preHeight != h) {
                mLimiter.touchBoost();
                mDocument.getDocument().invalidateMeasure();
            }
        } catch (Throwable t) {
            mDisable = true;
            mErrorMessage = t.getMessage();
            int w = measureDimension(widthMeasureSpec, mDocument.getWidth());
            int h = measureDimension(heightMeasureSpec, mDocument.getHeight());
            setMeasuredDimension(w, h);
        }
    }

    private int mCount;
    private long mTime = System.nanoTime();
    private long mDuration;
    private boolean mEvalTime = false; // turn on to measure eval time
    private float mLastAnimationTime = 0.1f; // set to random non 0 number
    private boolean mDisable = false;

    /**
     * This returns the amount of time in ms the player used to evaluate a pass it is averaged over
     * a number of evaluations.
     *
     * @return time in ms
     */
    public float getEvalTime() {
        if (!mEvalTime) {
            mEvalTime = true;
            return 0.0f;
        }
        double avg = mDuration / (double) mCount;
        if (mCount > 100) {
            mDuration /= 2;
            mCount /= 2;
        }
        return (float) (avg * 1E-6); // ms
    }

    @SuppressWarnings("ReferenceEquality") // mClock == RemoteClock.SYSTEM
    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (mDocument == null) {
            return;
        }
        if (mDisable) {
            drawDisable(canvas, mErrorMessage);
            return;
        }
        int theme = (mTheme == Theme.SYSTEM) ? Theme.LIGHT : mTheme;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { // REMOVE IN PLATFORM
            if (mTheme == Theme.SYSTEM) {
                int mode =
                        getResources().getConfiguration().isNightModeActive()
                                ? Theme.DARK
                                : Theme.LIGHT;
                theme = mode;
            }
        } // REMOVE IN PLATFORM
        try {
            long clockNano = mClock.nanoTime();
            long nanoStart =
                    (mClock == RemoteClock.SYSTEM && mFrameTimeNanos > 0)
                            ? mFrameTimeNanos
                            : clockNano;
            mLimiter.recordDrawStart(nanoStart);
            long start = mEvalTime ? clockNano : 0; // measure execution of commands
            float animationTime = (nanoStart - mStart) * 1E-9f;
            mARContext.setAnimationTime(animationTime);
            mARContext.loadFloat(RemoteContext.ID_ANIMATION_TIME, animationTime);
            float loopTime = animationTime - mLastAnimationTime;
            mARContext.loadFloat(RemoteContext.ID_ANIMATION_DELTA_TIME, loopTime);
            mLastAnimationTime = animationTime;
            mARContext.setAnimationEnabled(true);
            mARContext.currentTime = computeFrameMillis(clockNano);
            mARContext.setDebug(mDebug);
            mARContext.useCanvas(canvas);
            if (mARContext.getPaintContext() != null && mAndroidCustomContext != null) {
                mARContext.getPaintContext().setCustomSupport(mAndroidCustomContext);
            }
            if (mARContext.getPaintContext() != null) {
                mARContext.getPaintContext().setTextInputSupport(getTextInputSupport());
            }
            mARContext.mWidth = getWidth();
            mARContext.mHeight = getHeight();
            mDocument.paint(mARContext, theme);
            if (mDebug == 1) {
                mCount++;
                long nanoEnd = mClock.nanoTime();
                if (nanoEnd - mTime > 1000000000L) {
                    System.out.println(" count " + mCount + " fps");
                    mCount = 0;
                    mTime = nanoEnd;
                }
            }
            int nextFrame = mDocument.needsRepaint();

            if (mUseGestureDetector) {
                if (mInActionDown && !mIsLongPressPerformed && !mHasMoved && !mIsDoubleTap) {
                    long elapsed = android.os.SystemClock.uptimeMillis() - mDownTime;
                    if (elapsed >= mLongPressTimeout) {
                        mIsLongPressPerformed = true;
                        mActionCurrentPoint.x = (int) mDownX;
                        mActionCurrentPoint.y = (int) mDownY;
                        if (useDisallowInterceptTouch()) {
                            // b/546006609: it needs to be deferred as otherwise it causes
                            // IllegalStateException in ShortcutAndWidgetContainer.
                            post(this::performLongClick);
                        } else {
                            mDocument.getDocument().onLongPress(mARContext, mDownX, mDownY);
                        }
                        nextFrame = 1;
                    } else {
                        int remaining = (int) (mLongPressTimeout - elapsed);
                        if (nextFrame <= 0 || remaining < nextFrame) {
                            nextFrame = remaining;
                        }
                    }
                }
            }

            if (nextFrame > 0) {

                long actualDelayNs = mLimiter.computeDelay(nextFrame, nanoStart);
                // if it is faster than we want just use the next frame
                if (actualDelayNs <= mLimiter.getMinIntervalNs()
                        && mLimiter.getMaxFps() >= POST_TO_NEXT_FRAME_THRESHOLD) {
                    mLastFrameDelay = nextFrame;
                } else { // otherwise use the actual delay
                    mLastFrameDelay = (actualDelayNs + 999_999L) / 1_000_000L;
                }
                if (mChoreographer != null) {
                    if (mDebug == 1) {
                        System.err.println(
                                "RC : POST CHOREOGRAPHER WITH "
                                        + mLastFrameDelay
                                        + " (nextFrame was "
                                        + nextFrame
                                        + ", max delay "
                                        + mMaxFrameDelay
                                        + ", "
                                        + " max framerate is "
                                        + mMaxFrameRate
                                        + ", avg limit "
                                        + mLimiter.getMaxAvgFps()
                                        + ")");
                    }
                    mChoreographer.removeFrameCallback(mFrameCallback);
                    if (mLastFrameDelay <= 1) {
                        mChoreographer.postFrameCallback(mFrameCallback);
                    } else {
                        mChoreographer.postFrameCallbackDelayed(mFrameCallback, mLastFrameDelay);
                    }
                }
                if (!mARContext.getUseChoreographer()) {
                    if (mLastFrameDelay > 1) {
                        postInvalidateDelayed(mLastFrameDelay);
                    } else {
                        invalidate();
                    }
                }
            } else {
                mFrameTimeNanos = 0;
                if (mChoreographer != null) {
                    mChoreographer.removeFrameCallback(mFrameCallback);
                }
            }
            if (mEvalTime) {
                mDuration += mClock.nanoTime() - start;
                mCount++;
            }
        } catch (Exception ex) {
            int count = mARContext.getLastOpCount();
            mDisable = true;
            invalidate();
            int errorId = mDocument.getDocument().getHostExceptionID();
            System.err.println("Exception in draw " + count);
            System.err.println("\"" + ex.getMessage() + "\"");
            mErrorMessage = ex.getMessage();
            ex.printStackTrace();
            Utils.log(ex.toString());
            if (errorId != 0) {
                Utils.log("calling exception handler " + errorId);
                mDocument.getDocument().notifyOfException(errorId, ex.toString());
            }
        }
        if (mDebug == 1) {
            long frameDelay = mClock.millis() - mLastFrameCall;
            System.err.println(
                    "RC : Delay since last frame "
                            + frameDelay
                            + " ms ("
                            + (1000f / (float) frameDelay)
                            + " fps)");
            mLastFrameCall = System.currentTimeMillis();
        }
    }

    private void drawDisable(@NonNull Canvas canvas, String message) {
        Rect rect = new Rect();
        canvas.drawColor(Color.BLACK);
        Paint paint = new Paint();
        paint.setTextSize(128f);
        paint.setColor(Color.RED);
        int w = getWidth();
        int h = getHeight();

        String str = "⚠";
        paint.getTextBounds(str, 0, 1, rect);

        float x = w / 2f - rect.width() / 2f - rect.left;
        float y = h / 2f + rect.height() / 2f - rect.bottom;

        canvas.drawText(str, x, y, paint);
        paint.setTextSize(48f);
        y += rect.height();
        if (message != null) {
            paint.getTextBounds(message, 0, message.length(), rect);
            x = w / 2f - rect.width() / 2f - rect.left;
            canvas.drawText(message, x, y, paint);
        }
    }

    private float getDefaultTextSize() {
        float density = getContext().getResources().getDisplayMetrics().density;
        return 14f * density * getContext().getResources().getConfiguration().fontScale;
    }

    /**
     * Set a callback to be called when a macro is found in the document
     *
     * @param callback the callback
     */
    public void setMacroCallback(@Nullable PatternCallback callback) {
        mPatternCallback = callback;
        if (mDocument != null) {
            mDocument.getDocument().setMacroCallback(mPatternCallback);
        }
    }

    /**
     * Set the resolved data for the document
     *
     * @param resolvedData the resolved data
     */
    public void setResolvedData(@Nullable Map<Integer, Object> resolvedData) {
        mResolvedData = resolvedData;
    }
}
