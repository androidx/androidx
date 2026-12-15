/*
 * Copyright (C) 2024 The Android Open Source Project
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
package androidx.compose.remote.player.view;

import static androidx.annotation.RestrictTo.Scope.LIBRARY_GROUP;
import static androidx.compose.remote.core.CoreDocument.MAJOR_VERSION;
import static androidx.compose.remote.core.CoreDocument.MINOR_VERSION;
import static androidx.compose.remote.core.input.PointerInputRouter.EVENT_TYPE_POINTER;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;

import androidx.annotation.RestrictTo;
import androidx.annotation.VisibleForTesting;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.CoreDocument.ShaderControl;
import androidx.compose.remote.core.Limits;
import androidx.compose.remote.core.RcResolver;
import androidx.compose.remote.core.RemoteComposeBuffer;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.RemoteContextActions;
import androidx.compose.remote.core.input.PointerInputRouter;
import androidx.compose.remote.core.operations.Header;
import androidx.compose.remote.core.operations.NamedVariable;
import androidx.compose.remote.core.operations.RootContentBehavior;
import androidx.compose.remote.core.operations.Theme;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.loom.PatternCallback;
import androidx.compose.remote.core.semantics.ScrollableComponent;
import androidx.compose.remote.player.core.RemoteDocument;
import androidx.compose.remote.player.core.platform.AndroidCustomContext;
import androidx.compose.remote.player.core.platform.AndroidRemoteContext;
import androidx.compose.remote.player.core.platform.BitmapLoader;
import androidx.compose.remote.player.core.platform.SettingsRetriever;
import androidx.compose.remote.player.core.platform.TypefaceResolver;
import androidx.compose.remote.player.core.state.StateUpdater;
import androidx.compose.remote.player.core.state.StateUpdaterImpl;
import androidx.compose.remote.player.view.accessibility.platform.RemoteComposeTouchHelper;
import androidx.compose.remote.player.view.platform.AndroidFloatSystemVariables;
import androidx.compose.remote.player.view.platform.HapticSupport;
import androidx.compose.remote.player.view.platform.RemoteComposeView;
import androidx.compose.remote.player.view.platform.RemotePreparedDocument;
import androidx.compose.remote.player.view.platform.SensorSupport;
import androidx.compose.remote.player.view.platform.SoundSupport;
import androidx.compose.remote.player.view.platform.ThemeSupport;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * This is a player for a RemoteComposeDocument.
 *
 * <p>It displays the document as well as providing the integration with the Android system (e.g.
 * passing sensor values, etc.). It also exposes player APIs that allows to control how the document
 * is displayed as well as reacting to document events.
 */
@RestrictTo(LIBRARY_GROUP)
public class RemoteComposePlayer extends FrameLayout implements RemoteContextActions {

    private static final int MAX_SUPPORTED_MAJOR_VERSION = MAJOR_VERSION;
    private static final int MAX_SUPPORTED_MINOR_VERSION = MINOR_VERSION;

    // Theme constants
    @RestrictTo(LIBRARY_GROUP)
    public static final int THEME_UNSPECIFIED = Theme.UNSPECIFIED;

    @RestrictTo(LIBRARY_GROUP)
    public static final int THEME_LIGHT = Theme.LIGHT;

    @RestrictTo(LIBRARY_GROUP)
    public static final int THEME_DARK = Theme.DARK;

    // Expose to subclasses to enable player extensibility.
    @NonNull
    protected RemoteComposeView mInner;
    private StateUpdater mStateUpdater;

    private final @NonNull ThemeSupport mThemeSupport = new ThemeSupport();
    private final @NonNull SensorSupport mSensorsSupport = new SensorSupport();
    private final @NonNull HapticSupport mHapticSupport = new HapticSupport();
    private final @NonNull SoundSupport mSoundSupport = new SoundSupport();
    private @Nullable FloatSystemVariables mFloatSystemVariables =
            new AndroidFloatSystemVariables();

    private @NonNull ShaderControl mShaderControl = (shader) -> false;

    private final HashMap<String, RemoteComposeBuffer> mLoadedMacros = new HashMap<>();

    private final PatternCallback mPatternCallbackInternal =
            new PatternCallback() {
                @Override
                public void patternFound(
                        @NonNull String name, @NonNull RemoteComposeBuffer buffer) {
                    saveMacro(name, buffer);
                }
            };

    private void saveMacro(@NonNull String name, @NonNull RemoteComposeBuffer buffer) {
        File folder = new File(getContext().getFilesDir(), "macros");
        if (!folder.exists()) {
            folder.mkdirs();
        }
        File file = new File(folder, name + ".mrc");
        try {
            String canonicalFolderPath = folder.getCanonicalPath();
            String canonicalFilePath = file.getCanonicalPath();
            if (!canonicalFilePath.startsWith(canonicalFolderPath + File.separator)) {
                Log.e("RemoteComposePlayer", "Invalid macro name (path traversal detected)");
                return;
            }
        } catch (IOException e) {
            Log.e("RemoteComposePlayer", "Failed to resolve canonical path for macro", e);
            return;
        }
        mLoadedMacros.put(name, buffer);
        if (mInner.getDocument() != null) {
            // mInner.getDocument().getDocument().addMacro(name, buffer);
        }
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(buffer.getBuffer().cloneBytes());
        } catch (IOException e) {
            Log.e("RemoteComposePlayer", "Error saving macro " + name, e);
        }
    }

    /** Load macros from the internal storage */
    public void loadMacros() {
        if (isInEditMode()) {
            return;
        }
        // Temporarily disabled.
        if (true) {
            return;
        }
        try {
            File filesDir = getContext().getFilesDir();
            if (filesDir == null) {
                return;
            }
            File folder = new File(filesDir, "macros");
            if (!folder.exists()) {
                return;
            }
            File[] files = folder.listFiles();
            if (files == null) {
                return;
            }
            for (File file : files) {
                if (file.getName().endsWith(".mrc")) {
                    String name = file.getName().substring(0, file.getName().length() - 4);
                    try (FileInputStream fis = new FileInputStream(file)) {
                        RemoteComposeBuffer buffer = RemoteComposeBuffer.fromInputStream(fis);
                        mLoadedMacros.put(name, buffer);
                        if (mInner.getDocument() != null) {
                            CoreDocument doc = mInner.getDocument().getDocument();
                            doc.mLoomManager.addMacroFromBuffer(name, buffer);
                        }
                    } catch (IOException e) {
                        Log.e("RemoteComposePlayer", "Error loading macro " + file.getName(), e);
                    }
                }
            }
        } catch (Exception e) {
            Log.e("RemoteComposePlayer", "Error loading macros", e);
        }
    }

    public RemoteComposePlayer(@NonNull Context context) {
        super(context);
        init(context, null, 0);
    }

    public RemoteComposePlayer(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context, attrs, 0);
    }

    public RemoteComposePlayer(
            @NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context, attrs, defStyleAttr);
    }

    /**
     * Sets the maximum number of operations that can be executed in a single frame.
     *
     * @param maxOpCount the maximum number of operations
     */
    public void setMaxOpCount(int maxOpCount) {
        Limits.MAX_OP_COUNT = maxOpCount;
    }

    /**
     * Sets the maximum dimension (width or height) of an image that can be loaded.
     *
     * @param maxImageDimension the maximum dimension
     */
    public void setMaxImageDimension(int maxImageDimension) {
        Limits.MAX_IMAGE_DIMENSION = maxImageDimension;
    }

    /**
     * Sets the maximum bitmap memory allowed for a single player instance.
     *
     * @param maxBitmapMemory the maximum memory in bytes
     */
    public void setMaxBitmapMemory(int maxBitmapMemory) {
        Limits.MAX_BITMAP_MEMORY = maxBitmapMemory;
    }

    /**
     * Sets the default maximum frames per second for the player.
     *
     * @param defaultMaxFps the default maximum fps
     */
    public void setDefaultMaxFps(int defaultMaxFps) {
        Limits.DEFAULT_MAX_FPS = defaultMaxFps;
        mInner.setMaxFps(defaultMaxFps);
    }

    /**
     * Sets the default sustained average frames per second for the player.
     *
     * @param defaultMaxAvgFps the default maximum average fps
     */
    public void setDefaultMaxAvgFps(int defaultMaxAvgFps) {
        Limits.DEFAULT_MAX_AVG_FPS = defaultMaxAvgFps;
        mInner.setMaxAvgFps(defaultMaxAvgFps);
    }

    /**
     * Sets the default duration of the averaging window in seconds.
     *
     * @param defaultWindowSec the default window in seconds
     */
    public void setDefaultFpsWindow(int defaultWindowSec) {
        Limits.DEFAULT_WINDOW_SEC = defaultWindowSec;
        mInner.setFpsWindow(defaultWindowSec);
    }

    /**
     * Sets the maximum frames per second for the player.
     *
     * @param maxFps the maximum fps
     */
    public void setMaxFps(int maxFps) {
        Limits.MAX_FPS = maxFps;
        mInner.setMaxFps(maxFps);
    }

    private @NonNull RemoteContext getRemoteContext() {
        return mInner.getRemoteContext();
    }

    public @NonNull StateUpdater getStateUpdater() {
        return mStateUpdater;
    }

    @RestrictTo(LIBRARY_GROUP)
    @Override
    public boolean showOnScreen(@NonNull Component component) {
        ScrollableComponent scrollable = findScrollable(component);

        if (scrollable != null) {
            return scrollable.showOnScreen(getRemoteContext(), component);
        }

        return false;
    }

    @RestrictTo(LIBRARY_GROUP)
    @Nullable
    private static ScrollableComponent findScrollable(Component component) {
        Component parent = component.getParent();

        while (parent != null) {
            ScrollableComponent scrollable = parent.selfOrModifier(ScrollableComponent.class);

            if (scrollable != null) {
                return scrollable;
            } else {
                parent = parent.getParent();
            }
        }

        return null;
    }

    @RestrictTo(LIBRARY_GROUP)
    @Override
    public int scrollByOffset(@NonNull Component component, int offset) {
        ScrollableComponent scrollable = component.selfOrModifier(ScrollableComponent.class);

        if (scrollable != null) {
            return scrollable.scrollByOffset(getRemoteContext(), offset);
        }

        return 0;
    }

    @RestrictTo(LIBRARY_GROUP)
    @Override
    public boolean scrollDirection(
            @NonNull Component component, ScrollableComponent.@NonNull ScrollDirection direction) {
        ScrollableComponent scrollable = component.selfOrModifier(ScrollableComponent.class);

        if (scrollable != null) {
            return scrollable.scrollDirection(getRemoteContext(), direction);
        }

        return false;
    }

    @RestrictTo(LIBRARY_GROUP)
    @Override
    public boolean performClick(
            @NonNull CoreDocument document,
            @NonNull Component component,
            @NonNull String metadata) {
        document.performClick(getRemoteContext(), component.getComponentId(), metadata);
        return true;
    }

    /**
     * @inheritDoc
     */
    @Override
    public void requestLayout() {
        super.requestLayout();

        if (mInner != null) {
            mInner.requestLayout();
        }
    }

    /**
     * @inheritDoc
     */
    @Override
    public void invalidate() {
        super.invalidate();

        if (mInner != null) {
            mInner.invalidate();
        }
    }

    /**
     * Returns true if the document supports drag touch events. This is used in platform.
     *
     * @return true if draggable content, false otherwise
     */
    @RestrictTo(LIBRARY_GROUP)
    public boolean isDraggable() {
        return mInner.isDraggable();
    }

    /**
     * Returns true if the document declares vertical scrolling.
     *
     * <p>Note: this is a structural check that ignores layout and visibility. It returns true even
     * if the scrollable content currently fits in its container, or is hidden. See {@link
     * CoreDocument#hasVerticalScroll()}.
     *
     * @return true if the document contains a vertical scroll container, or its header declares
     *     vertical scrolling, false otherwise
     */
    @RestrictTo(LIBRARY_GROUP)
    public boolean isVerticallyScrollable() {
        return mInner.isVerticallyScrollable();
    }

    /**
     * Returns true if the document declares horizontal scrolling.
     *
     * <p>Note: this is a structural check that ignores layout and visibility. It returns true even
     * if the scrollable content currently fits in its container, or is hidden. See {@link
     * CoreDocument#hasHorizontalScroll()}.
     *
     * @return true if the document contains a horizontal scroll container, or its header declares
     *     horizontal scrolling, false otherwise
     */
    @RestrictTo(LIBRARY_GROUP)
    public boolean isHorizontallyScrollable() {
        return mInner.isHorizontallyScrollable();
    }

    /**
     * Turn on debug information
     *
     * @param debugFlags 1 to set debug on
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setDebug(int debugFlags) {
        mInner.setDebug(debugFlags);
    }

    /** Returns the document */
    public @NonNull RemoteDocument getDocument() {
        return mInner.getDocument();
    }

    /**
     * This will update values in the already loaded document.
     *
     * @param value the document to update variables in the current document width
     */
    @RestrictTo(LIBRARY_GROUP)
    public void updateDocument(@NonNull RemoteDocument value) {
        try {
            AndroidRemoteContext tmpContext = new AndroidRemoteContext(value.getClock());
            tmpContext.setAccessibilityAnimationEnabled(
                    SettingsRetriever.animationsEnabled(getContext()));
            value.initializeContext(tmpContext);
            float density = getContext().getResources().getDisplayMetrics().density;
            tmpContext.setAnimationEnabled(true);
            tmpContext.setDensity(density);
            tmpContext.setUseChoreographer(false);
            mInner.applyUpdate(value);
            mInner.invalidate();
        } catch (Throwable t) {
            Log.e("RemoteComposePlayer", "Error updating document", t);
        }
    }

    /**
     * This will update values in the already loaded document.
     *
     * @param buffer the document to update variables in the current document width
     */
    @RestrictTo(LIBRARY_GROUP)
    public void updateDocument(byte @NonNull [] buffer) {
        try {
            RemoteDocument document = new RemoteDocument(buffer);
            updateDocument(document);
        } catch (Throwable t) {
            Log.e("RemoteComposePlayer", "Error loading update document", t);
        }
    }

    /** Set a document on the player */
    @RestrictTo(LIBRARY_GROUP)
    public void setDocument(byte @NonNull [] buffer) {
        try {
            RemoteDocument document = new RemoteDocument(buffer);
            setDocument(document);
        } catch (Throwable t) {
            Log.e("RemoteComposePlayer", "Error loading document", t);
        }
    }

    /** Set a document on the player */
    @RestrictTo(LIBRARY_GROUP)
    public void setDocument(@NonNull InputStream inputStream) {
        try {
            RemoteDocument document = new RemoteDocument(inputStream);
            setDocument(document);
        } catch (Throwable t) {
            Log.e("RemoteComposePlayer", "Error loading document", t);
        }
    }

    /** Set a document on the player */
    public void setDocument(@Nullable RemoteDocument value) {
        try {
            if (value != null) {
                for (Map.Entry<String, RemoteComposeBuffer> entry : mLoadedMacros.entrySet()) {
                    value.getDocument()
                            .mLoomManager
                            .addMacroFromBuffer(entry.getKey(), entry.getValue());
                }

                if (value.canBeDisplayed(
                        MAX_SUPPORTED_MAJOR_VERSION, MAX_SUPPORTED_MINOR_VERSION, 0L)) {
                    if (value.isUpdateDoc()) {
                        updateDocument(value);
                        return;
                    }
                    mInner.setDocument(value);
                    int contentBehavior = value.getDocument().getContentScroll();
                    applyContentBehavior(contentBehavior);
                } else {
                    Log.e("RemoteComposePlayer", "Unsupported document ");
                }

                RemoteComposeTouchHelper.REGISTRAR
                        .setAccessibilityDelegate(this, value.getDocument());
                mInner.syncAccessibilityFocus();

            } else {
                // TODO discuss with Nico
                //            mInner.setDocument(null);
                mInner.detachFocusCallback();

                RemoteComposeTouchHelper.REGISTRAR
                        .clearAccessibilityDelegate(this);
            }

            FloatSystemVariables sysVar = mFloatSystemVariables;
            if (sysVar != null) {
                sysVar.loadSystemVariables(mInner,
                        mInner.getNamedVariables(NamedVariable.FLOAT_TYPE));
            }

            mThemeSupport.mapColors(getContext(), mInner);
            mSensorsSupport.setupSensors(getContext().getApplicationContext(), mInner);
            mHapticSupport.setupHaptics(mInner);
            mInner.setSoundEngine(mSoundSupport.buildEngine());
            mInner.checkShaders(mShaderControl);
        } catch (Throwable t) {
            Log.e("RemoteComposePlayer", "Error setting document", t);
        }
    }

    @Override
    public boolean dispatchHoverEvent(MotionEvent event) {
        return RemoteComposeTouchHelper.REGISTRAR.dispatchHoverEvent(this, event)
                || super.dispatchHoverEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (isFocusEnabled()) {
            return super.dispatchKeyEvent(event);
        }
        return RemoteComposeTouchHelper.REGISTRAR.dispatchKeyEvent(this, event)
                || super.dispatchKeyEvent(event);
    }

    private boolean isFocusEnabled() {
        return mInner != null && mInner.hasFocusableComponents();
    }

    @Override
    public void onFocusChanged(
            boolean gainFocus, int direction, @Nullable Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        if (!isFocusEnabled()) {
            RemoteComposeTouchHelper.REGISTRAR.onFocusChanged(
                    this, gainFocus, direction, previouslyFocusedRect);
        }
    }

    private boolean useDisallowInterceptTouch() {
        if (mInner != null && mInner.getDocument() != null) {
            return mInner.getDocument().useFeature(Header.FEATURE_DISALLOW_INTERCEPT_TOUCH);
        }
        return true;
    }

    @Override
    public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
        super.requestDisallowInterceptTouchEvent(disallowIntercept);
        if (!useDisallowInterceptTouch()) {
            return;
        }
        if (!disallowIntercept) {
            ViewParent parent = getParent();
            ViewParent scrollingAncestor = null;
            while (parent != null) {
                if (isScrollingAncestor(parent)) {
                    scrollingAncestor = parent;
                    break;
                }
                parent = parent.getParent();
            }
            if (scrollingAncestor != null && scrollingAncestor.getParent() != null) {
                scrollingAncestor.getParent().requestDisallowInterceptTouchEvent(true);
            }
        }
    }

    private static boolean isScrollingAncestor(@NonNull ViewParent parent) {
        if (parent instanceof View) {
            View view = (View) parent;
            return view.canScrollHorizontally(1)
                    || view.canScrollHorizontally(-1)
                    || view.canScrollVertically(1)
                    || view.canScrollVertically(-1);
        }
        return false;
    }

    @Override
    public void addFocusables(
            @NonNull ArrayList<View> views, int direction, int focusableMode) {
        if (!isFocusEnabled() && !useDisallowInterceptTouch()) {
            super.addFocusables(views, direction, focusableMode);
            return;
        }
        final int count = getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = getChildAt(i);
            if (child.getVisibility() == VISIBLE) {
                child.addFocusables(views, direction, focusableMode);
            }
        }
    }

    @Override
    public boolean requestFocus(int direction, @Nullable Rect previouslyFocusedRect) {
        if (!isFocusEnabled() && !useDisallowInterceptTouch()) {
            return super.requestFocus(direction, previouslyFocusedRect);
        }
        return onRequestFocusInDescendants(direction, previouslyFocusedRect);
    }

    /**
     * Apply the content behavior (NONE|SCROLL_HORIZONTAL|SCROLL_VERTICAL) to the player, adding or
     * removing scrollviews as needed.
     *
     * @param contentBehavior document content behavior (NONE|SCROLL_HORIZONTAL|SCROLL_VERTICAL)
     */
    private void applyContentBehavior(int contentBehavior) {
        switch (contentBehavior) {
            case RootContentBehavior.SCROLL_HORIZONTAL:
                if (!(mInner.getParent() instanceof HorizontalScrollView)) {
                    ((ViewGroup) mInner.getParent()).removeView(mInner);
                    removeAllViews();
                    LayoutParams layoutParamsInner =
                            new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
                    HorizontalScrollView horizontalScrollView =
                            new HorizontalScrollView(getContext());
                    horizontalScrollView.setBackgroundColor(Color.TRANSPARENT);
                    horizontalScrollView.setFillViewport(true);
                    horizontalScrollView.addView(mInner, layoutParamsInner);
                    LayoutParams layoutParams =
                            new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
                    addView(horizontalScrollView, layoutParams);
                }
                break;
            case RootContentBehavior.SCROLL_VERTICAL:
                if (!(mInner.getParent() instanceof ScrollView)) {
                    ((ViewGroup) mInner.getParent()).removeView(mInner);
                    removeAllViews();
                    LayoutParams layoutParamsInner =
                            new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                    ScrollView scrollView = new ScrollView(getContext());
                    scrollView.setBackgroundColor(Color.TRANSPARENT);
                    scrollView.setFillViewport(true);
                    scrollView.addView(mInner, layoutParamsInner);
                    LayoutParams layoutParams =
                            new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
                    addView(scrollView, layoutParams);
                }
                break;
            default:
                if (mInner.getParent() != this) {
                    ((ViewGroup) mInner.getParent()).removeView(mInner);
                    removeAllViews();
                    LayoutParams layoutParams =
                            new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
                    addView(mInner, layoutParams);
                }
        }
    }

    private void init(@NonNull Context context, @NonNull AttributeSet attrs, int defStyleAttr) {
        if (!isInEditMode()) {
            mSoundSupport.init(context);
        }
        LayoutParams layoutParams =
                new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        setBackgroundColor(Color.TRANSPARENT);
        mInner = new RemoteComposeView(context, attrs, defStyleAttr);
        loadMacros();
        // TODO(b/585249842): AndroidRemoteContext should be defined here and passed to
        //  RemoteComposeView instead of it being created within RemoteComposeView.setClock.
        //  Then we would not need this cast. It might also be better for tests.
        if (mInner.getRemoteContext() instanceof AndroidRemoteContext) {
            ((AndroidRemoteContext) mInner.getRemoteContext())
                    .setAccessibilityAnimationEnabled(
                            SettingsRetriever.animationsEnabled(getContext()));
        }
        mInner.setBackgroundColor(Color.TRANSPARENT);
        addView(mInner, layoutParams);
        mInner.setMacroCallback(mPatternCallbackInternal);
        mStateUpdater = new StateUpdaterImpl(getRemoteContext());

        mInner.getRemoteContext().getEventManager().registerRouter(EVENT_TYPE_POINTER,
                new PointerInputRouter());
    }

    /**
     * Sets a BitmapLoader on the RemoteContext.
     *
     * @param bitmapLoader new bitmap loader.
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setBitmapLoader(@NonNull BitmapLoader bitmapLoader) {
        ((AndroidRemoteContext) mInner.getRemoteContext()).setBitmapLoader(bitmapLoader);
    }

    /**
     * Sets a custom support on the RemoteContext.
     *
     * @param androidCustomSupport new custom support handler
     */
    public void setCustomSupport(@Nullable AndroidCustomContext androidCustomSupport) {
        mInner.setCustomSupport(androidCustomSupport);
    }

    /**
     * Sets the {@link RcResolver} plugin used to resolve embedded RemoteCompose document URLs into
     * serialized {@code byte[]} buffers.
     *
     * @param resolver the {@link RcResolver} plugin, or {@code null} to disable resolution
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setRcResolver(@Nullable RcResolver resolver) {
        mInner.setRcResolver(resolver);
    }

    /**
     * Gets the current {@link RcResolver} plugin used to resolve embedded RemoteCompose document
     * URLs.
     *
     * @return the current {@link RcResolver}, or {@code null} if none is set
     */
    @RestrictTo(LIBRARY_GROUP)
    public @Nullable RcResolver getRcResolver() {
        return mInner.getRcResolver();
    }

    /**
     * Sets the TypefaceResolver to be used by the PaintContext.
     *
     * @param typefaceResolver The TypefaceResolver to be used.
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setTypefaceResolver(@NonNull TypefaceResolver typefaceResolver) {
        ((AndroidRemoteContext) mInner.getRemoteContext()).setTypefaceResolver(typefaceResolver);
    }

    /**
     * Gets the current TypefaceResolver used by the PaintContext.
     *
     * @return The current TypefaceResolver.
     */
    @RestrictTo(LIBRARY_GROUP)
    public @NonNull TypefaceResolver getTypefaceResolver() {
        return ((AndroidRemoteContext) mInner.getRemoteContext()).getTypefaceResolver();
    }

    /** Sets a FloatSystemVariables on the RemoteContext. */
    @RestrictTo(LIBRARY_GROUP)
    public interface FloatSystemVariables {
        /**
         * Called to load system variables.
         *
         * @param rcView the view to setValues on
         * @param var    list of strings
         */
        @RestrictTo(LIBRARY_GROUP)
        void loadSystemVariables(@NonNull RemoteComposeView rcView, String @NonNull [] var);
    }

    /**
     * Sets the class to override system variables
     *
     * @param floatSystemVariables class to set system variables.
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setFloatSystemVariables(@Nullable FloatSystemVariables floatSystemVariables) {
        mFloatSystemVariables = floatSystemVariables;
    }

    /**
     * Set an override for a string resource
     *
     * @param domain  domain (SYSTEM or USER)
     * @param name    name of the string
     * @param content content of the string
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setLocalString(
            @NonNull String domain, @NonNull String name, @NonNull String content) {
        mInner.setLocalString(domain + ":" + name, content);
    }

    /**
     * Clear the override of the given string
     *
     * @param domain domain (SYSTEM or USER)
     * @param name   name of the string
     */
    @RestrictTo(LIBRARY_GROUP)
    public void clearLocalString(@NonNull String domain, @NonNull String name) {
        mInner.clearLocalString(domain + ":" + name);
    }

    /**
     * Set an override for a user domain string resource
     *
     * @param name    name of the string
     * @param content content of the string
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setUserLocalString(@NonNull String name, @NonNull String content) {
        mInner.setLocalString("USER:" + name, content);
    }

    /**
     * Set an override for a user domain int resource
     *
     * @param name  name of the int
     * @param value value of the int
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setUserLocalInt(@NonNull String name, int value) {
        mInner.setLocalInt("USER:" + name, value);
    }

    /**
     * Set an override for a user domain int resource
     *
     * @param name  name of the int
     * @param value value of the int
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setUserLocalColor(@NonNull String name, int value) {
        mInner.setLocalColor("USER:" + name, value);
    }

    /**
     * Set an override for a user domain float resource
     *
     * @param name  name of the float
     * @param value value of the float
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setUserLocalFloat(@NonNull String name, float value) {
        mInner.setLocalFloat("USER:" + name, value);
    }

    /**
     * Set an override for a user domain float resource
     *
     * @param name  name of the float
     * @param value value of the float
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setLocalFloat(@NonNull String name, float value) {
        mInner.setLocalFloat(name, value);
    }

    /** Get the animation time. This is used in many */
    @RestrictTo(LIBRARY_GROUP)
    public float getAnimationTime() {
        return mInner.getAnimationTime();
    }

    /**
     * Set an override for a user domain int resource
     *
     * @param name  name of the int
     * @param value value of the int
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setUserLocalBitmap(@NonNull String name, @NonNull Bitmap value) {
        mInner.setLocalBitmap("USER:" + name, value);
    }

    /**
     * Clear the override of the given user bitmap
     *
     * @param name name of the bitmap
     */
    @RestrictTo(LIBRARY_GROUP)
    public void clearUserLocalBitmap(@NonNull String name) {
        mInner.clearLocalBitmap("USER:" + name);
    }

    /**
     * Clear the override of the given user string
     *
     * @param name name of the string
     */
    @RestrictTo(LIBRARY_GROUP)
    public void clearUserLocalString(@NonNull String name) {
        mInner.clearLocalString("USER:" + name);
    }

    /**
     * Clear the override of the given user int
     *
     * @param name name of the int
     */
    @RestrictTo(LIBRARY_GROUP)
    public void clearUserLocalInt(@NonNull String name) {
        mInner.clearLocalInt("USER:" + name);
    }

    /**
     * Clear the override of the given user color
     *
     * @param name name of the color
     */
    @RestrictTo(LIBRARY_GROUP)
    public void clearUserLocalColor(@NonNull String name) {
        mInner.clearLocalColor("USER:" + name);
    }

    /**
     * Clear the override of the given user int
     *
     * @param name name of the int
     */
    @RestrictTo(LIBRARY_GROUP)
    public void clearUserLocalFloat(@NonNull String name) {
        mInner.clearLocalFloat("USER:" + name);
    }

    /**
     * Set an override for a system domain string resource
     *
     * @param name    name of the string
     * @param content content of the string
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setSystemLocalString(@NonNull String name, @NonNull String content) {
        mInner.setLocalString("SYSTEM:" + name, content);
    }

    /**
     * Clear the override of the given system string
     *
     * @param name name of the string
     */
    @RestrictTo(LIBRARY_GROUP)
    public void clearSystemLocalString(@NonNull String name) {
        mInner.clearLocalString("SYSTEM:" + name);
    }

    /**
     * This is the number of ops used to calculate the last frame.
     *
     * @return number of ops
     */
    @RestrictTo(LIBRARY_GROUP)
    public int getOpsPerFrame() {
        return mInner.getDocument().getDocument().getOpsPerFrame();
    }

    /** Set to use the choreographer */
    @VisibleForTesting
    @RestrictTo(LIBRARY_GROUP)
    public void setUseChoreographer(boolean value) {
        mInner.setUseChoreographer(value);
    }

    /** Returns the instantaneous maximum frame rate. */
    public int getMaxFps() {
        return mInner.getMaxFps();
    }

    /** Set the sustained average frame rate limit over the sliding window (e.g. 10 fps). */
    public void setMaxAvgFps(int maxAvgFps) {
        mInner.setMaxAvgFps(maxAvgFps);
    }

    /** Returns the sustained average frame rate limit. */
    public int getMaxAvgFps() {
        return mInner.getMaxAvgFps();
    }

    /** Set the duration of the rolling average window in seconds. */
    public void setFpsWindow(int windowSeconds) {
        mInner.setFpsWindow(windowSeconds);
    }

    /** Returns the duration of the rolling average window in seconds. */
    public int getFpsWindow() {
        return mInner.getFpsWindow();
    }

    /** Temporarily boost the frame rate back to maxFps (clears window throttling). */
    public void touchBoost() {
        mInner.touchBoost();
    }

    /** Reload the palette colors */
    public void reloadPalette() {
        mThemeSupport.mapColors(getContext(), mInner);
        invalidate();
    }

    /** Id action callback interface */
    @RestrictTo(LIBRARY_GROUP)
    public interface IdActionCallbacks {
        /**
         * Callback for on action
         *
         * @param id       the id of the action
         * @param metadata the metadata of the action
         */
        void onAction(int id, @Nullable String metadata);
    }

    /**
     * Add a callback for handling id actions events on the document. Can only be added after the
     * document has been loaded.
     *
     * @param callback the callback lambda that will be used when a action is executed
     *                 <p>The parameter of the callback are:
     *                 <ul>
     *                   <li>id : the id of the action
     *                   <li>metadata: a client provided unstructured string associated with that
     *                   id action
     *                 </ul>
     */
    @RestrictTo(LIBRARY_GROUP)
    public void addIdActionListener(@NonNull IdActionCallbacks callback) {
        mInner.addIdActionListener((id, metadata) -> callback.onAction(id, metadata));
    }

    /**
     * Set the playback theme for the document. This allows to filter operations in order to have
     * the document adapt to the given theme. This method is intended to be used to support
     * night/light themes (system or app level), not custom themes.
     *
     * @param theme the theme used for playing the document. Possible values for theme are: -
     *              Theme.UNSPECIFIED -- all instructions in the document will be executed -
     *              Theme.DARK --
     *              only executed NON Light theme instructions - Theme.LIGHT -- only executed NON
     *              Dark theme
     *              instructions
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setTheme(int theme) {
        if (mInner.getTheme() != theme) {
            mInner.setTheme(theme);
            mInner.invalidate();
        }
    }

    /**
     * This returns a list of colors that have names in the Document.
     *
     * @return the names of named Strings or null
     */
    @RestrictTo(LIBRARY_GROUP)
    public @NonNull String @NonNull [] getNamedColors() {
        return mInner.getNamedColors();
    }

    /**
     * This returns a list of floats that have names in the Document.
     *
     * @return return the names of named floats in the document
     */
    @RestrictTo(LIBRARY_GROUP)
    public @NonNull String @NonNull [] getNamedFloats() {
        return mInner.getNamedVariables(NamedVariable.FLOAT_TYPE);
    }

    /**
     * This returns a list of string name that have names in the Document.
     *
     * @return the name of named string (not the string itself)
     */
    @RestrictTo(LIBRARY_GROUP)
    public @NonNull String @NonNull [] getNamedStrings() {
        return mInner.getNamedVariables(NamedVariable.STRING_TYPE);
    }

    /**
     * This returns a list of images that have names in the Document.
     *
     * @return the name of named images in the document
     */
    @RestrictTo(LIBRARY_GROUP)
    public @NonNull String @NonNull [] getNamedImages() {
        return mInner.getNamedVariables(NamedVariable.IMAGE_TYPE);
    }

    /**
     * This sets a color based on its name. Overriding the color set in the document.
     *
     * @param colorName  Name of the color
     * @param colorValue The new color value
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setColor(@NonNull String colorName, int colorValue) {
        mInner.setColor(colorName, colorValue);
    }

    /**
     * This sets long based on its name.
     *
     * @param name  Name of the color
     * @param value The new long value
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setLong(@NonNull String name, long value) {
        mInner.setLong(name, value);
    }

    @Override
    public boolean performClick() {
        if (useDisallowInterceptTouch()) {
            ViewParent parent = getParent();
            if (parent instanceof View) {
                ((View) parent).performClick();
            }
        }
        return super.performClick();
    }

    @Override
    public boolean performLongClick() {
        if (useDisallowInterceptTouch()) {
            ViewParent parent = getParent();
            if (parent instanceof View) {
                ((View) parent).performLongClick();
            }
        }
        return super.performLongClick();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        mSensorsSupport.unregisterListener();
    }

    /**
     * This returns the amount of time in ms the player used to evaluate a pass it is averaged over
     * a number of evaluations.
     *
     * @return time in ms
     */
    @RestrictTo(LIBRARY_GROUP)
    public float getEvalTime() {
        return mInner.getEvalTime();
    }

    /**
     * Sets the controller for shaders. Note: set before loading the document. The default is to not
     * accept shaders.
     *
     * @param ctl the controller
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setShaderControl(@NonNull ShaderControl ctl) {
        mShaderControl = ctl;
        if (mInner != null && mInner.getDocument() != null) {
            mInner.checkShaders(mShaderControl);
            mInner.invalidate();
        }
    }

    /** This is a prepared document. */
    @RestrictTo(LIBRARY_GROUP)
    public interface PreparedDocument {
        /**
         * Get the original document
         *
         * @return the original document
         */
        @NonNull RemoteDocument getOriginalDoc();
    }

    /**
     * determine whether it is worth it to prepare the document or not.
     *
     * @param doc the document to prepare
     * @return true if the document needs to be prepared
     */
    @RestrictTo(LIBRARY_GROUP)
    public boolean shouldPrepare(@NonNull RemoteDocument doc) {
        int size_small_enough_to_inline = 1_000;
        return doc.getDocument().getDocInfo().getSizeOfImages() > size_small_enough_to_inline;
    }

    private boolean isCompatible(@NonNull RemoteDocument doc) {
        if (doc.canBeDisplayed(MAX_SUPPORTED_MAJOR_VERSION, MAX_SUPPORTED_MINOR_VERSION, 0L)) {
            return true;
        } else {
            Log.e("RemoteComposePlayer", "Unsupported document ");
        }
        return false;
    }

    /**
     * Prepare the document.
     *
     * @param doc the document to prepare
     * @return the prepared document
     */
    @RestrictTo(LIBRARY_GROUP)
    public @Nullable PreparedDocument prepareDocument(@NonNull RemoteDocument doc) {
        if (isCompatible(doc)) {
            AndroidRemoteContext context = (AndroidRemoteContext) mInner.getRemoteContext();
            return new RemotePreparedDocument(doc, context.getBitmapLoader());
        }
        return null;
    }

    /**
     * Set the document that was prepared.
     *
     * @param doc the document to prepare
     */
    @RestrictTo(LIBRARY_GROUP)
    public void setPreparedDocument(@NonNull PreparedDocument doc) {
        if (doc instanceof RemotePreparedDocument) {
            RemotePreparedDocument remoteDoc = (RemotePreparedDocument) doc;
            mInner.setResolvedData(remoteDoc.getResolvedData());
        }
        setDocument(doc.getOriginalDoc());
    }

    /**
     * Get a named float value.
     *
     * @param name name of the float
     * @return the value
     */
    @RestrictTo(LIBRARY_GROUP)
    public float getNamedFloat(@NonNull String name) {
        return mInner.getNamedFloat(name);
    }

    /**
     * Get a named string value.
     *
     * @param name name of the string
     * @return the value
     */
    @RestrictTo(LIBRARY_GROUP)
    public @Nullable String getNamedString(@NonNull String name) {
        return mInner.getNamedString(name);
    }

    /**
     * Get a named path value.
     *
     * @param name name of the path
     * @param path path to set
     * @return true if the path was set
     */
    @RestrictTo(LIBRARY_GROUP)
    public boolean getNamedPath(@NonNull String name, @NonNull Path path) {
        return mInner.getNamedPath(name, path);
    }

}
