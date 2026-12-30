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
package androidx.compose.remote.core;

import static androidx.compose.remote.core.operations.utilities.NanMap.ID_REGION_ARRAY;
import static androidx.compose.remote.core.operations.utilities.NanMap.START_VARIABLE_ID;

import androidx.annotation.RestrictTo;
import androidx.annotation.VisibleForTesting;
import androidx.compose.remote.core.focus.FocusManager;
import androidx.compose.remote.core.operations.BitmapData;
import androidx.compose.remote.core.operations.ColorTheme;
import androidx.compose.remote.core.operations.ComponentData;
import androidx.compose.remote.core.operations.ComponentValue;
import androidx.compose.remote.core.operations.DataDynamicListFloat;
import androidx.compose.remote.core.operations.DataListFloat;
import androidx.compose.remote.core.operations.DataListIds;
import androidx.compose.remote.core.operations.DrawContent;
import androidx.compose.remote.core.operations.FloatConstant;
import androidx.compose.remote.core.operations.FloatExpression;
import androidx.compose.remote.core.operations.FloatFunctionDefine;
import androidx.compose.remote.core.operations.Header;
import androidx.compose.remote.core.operations.IntegerExpression;
import androidx.compose.remote.core.operations.NamedVariable;
import androidx.compose.remote.core.operations.ReferencedOperations;
import androidx.compose.remote.core.operations.RootContentBehavior;
import androidx.compose.remote.core.operations.ShaderData;
import androidx.compose.remote.core.operations.TextData;
import androidx.compose.remote.core.operations.Theme;
import androidx.compose.remote.core.operations.Utils;
import androidx.compose.remote.core.operations.layout.CanvasOperations;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.Container;
import androidx.compose.remote.core.operations.layout.ContainerEnd;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.LoopOperation;
import androidx.compose.remote.core.operations.layout.PropertyBundleModifierOperation;
import androidx.compose.remote.core.operations.layout.PropertyKeys;
import androidx.compose.remote.core.operations.layout.RootLayoutComponent;
import androidx.compose.remote.core.operations.layout.TouchOperation;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.layout.managers.RcDocLayout;
import androidx.compose.remote.core.operations.layout.modifiers.ComponentModifiers;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation2;
import androidx.compose.remote.core.operations.loom.LoomManager;
import androidx.compose.remote.core.operations.loom.PatternCallback;
import androidx.compose.remote.core.operations.utilities.ArrayAccess;
import androidx.compose.remote.core.operations.utilities.IntMap;
import androidx.compose.remote.core.operations.utilities.StringSerializer;
import androidx.compose.remote.core.semantics.ScrollableComponent;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.Serializable;
import androidx.compose.remote.core.types.IntegerConstant;
import androidx.compose.remote.core.types.LongConstant;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Represents a platform independent RemoteCompose document, containing RemoteCompose operations +
 * state
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class CoreDocument implements Serializable {

    private static final boolean DEBUG = false;

    // Semantic version
    public static final int MAJOR_VERSION = 1;
    public static final int MINOR_VERSION = 1;
    public static final int PATCH_VERSION = 0;

    // Internal version level
    public static final int DOCUMENT_API_LEVEL = 8;
    static final int PROFILE_WIDGETS = 0x100;
    static final int PROFILE_ANDROIDX = 0x200; // REMOVE IN PLATFORM
    public static final int PROFILE = PROFILE_ANDROIDX;

    // We also keep a more fine-grained BUILD number, exposed as
    // ID_API_LEVEL = DOCUMENT_API_LEVEL + BUILD
    static final float BUILD = 0.0f;

    private static final boolean UPDATE_VARIABLES_BEFORE_LAYOUT = false;


    /** Legacy density behavior */
    public static final int DENSITY_BEHAVIOR_LEGACY = 0;

    /** Values are interpreted as pixels, no density applied by default. */
    public static final int DENSITY_BEHAVIOR_PIXELS = 1;

    /** Values are interpreted as dp, density applied by default. */
    public static final int DENSITY_BEHAVIOR_DP = 2;

    // -------------------------------------- //
    // Default feature values
    // -------------------------------------- //

    private static final int DEFAULT_FEATURE_PAINT_MEASURE = 1;
    private static final int DEFAULT_FEATURE_PRIORITY_FIX = 1;
    private static final int DEFAULT_FEATURE_LT_RESIZE = 1;
    private static final int DEFAULT_FEATURE_ARRAY_LISTENERS = 1;
    private static final int DEFAULT_FEATURE_DISALLOW_INTERCEPT_TOUCH = 1;
    private static final int DEFAULT_FEATURE_DATA_PASS_CANVAS_OPS = 1;
    private static final int DEFAULT_FEATURE_UNIFIED_POINTER_INPUT = 0;
    public static final int OPTIMIZATION_NONE = 0;
    public static final int OPTIMIZATION_MEASURE_CACHE = 1;
    public static final int OPTIMIZATION_LAYOUT_BOUNDARIES = 2;
    public static final int OPTIMIZATION_FLAT_MEASURE_PASS = 4;
    public static final int OPTIMIZATION_CONSTRAINTS_CACHE = 8;
    public static final int OPTIMIZATION_ALL =
            OPTIMIZATION_MEASURE_CACHE
                    | OPTIMIZATION_LAYOUT_BOUNDARIES
                    | OPTIMIZATION_FLAT_MEASURE_PASS
                    | OPTIMIZATION_CONSTRAINTS_CACHE;

    private static final int DEFAULT_FEATURE_MEASURE_VERSION = LayoutManager.DEFAULT_MEASURE_TYPE;
    private static final int DEFAULT_FEATURE_OPTIMIZATION_LEVEL = OPTIMIZATION_ALL;
    private static final int DEFAULT_FEATURE_TOUCH_VERSION = LayoutManager.DEFAULT_TOUCH_VERSION;
    private static final int DEFAULT_DENSITY_BEHAVIOR = DENSITY_BEHAVIOR_LEGACY;

    /// /////////////////////////////////////////////////////////////////////////////////////////

    @NonNull ArrayList<Operation> mOperations = new ArrayList<>();

    @Nullable RootLayoutComponent mRootLayoutComponent = null;

    @Nullable Header mHeader = null;

    boolean mUseFeaturePaintMeasure;
    boolean mUseFeaturePriorityFix;
    boolean mUseFeatureLTResize;
    boolean mUseFeatureDataPassCanvasOps;

    int mMeasureVersion = DEFAULT_FEATURE_MEASURE_VERSION;
    int mTouchVersion = DEFAULT_FEATURE_TOUCH_VERSION;
    int mDensityBehavior = DEFAULT_DENSITY_BEHAVIOR;

    boolean mNeedsInitialMeasure = true;

    @NonNull RemoteComposeState mRemoteComposeState = new RemoteComposeState();

    private final @NonNull FocusManager mFocusManager = new FocusManager(this);

    /** Returns the document's {@link FocusManager}. */
    public @NonNull FocusManager getFocusManager() {
        return mFocusManager;
    }

    @VisibleForTesting
    @NonNull
    public TimeVariables mTimeVariables;

    public int mCurrentId;

    // Semantic version of the document
    @NonNull Version mVersion = new Version(MAJOR_VERSION, MINOR_VERSION, PATCH_VERSION);

    // text description of the document (used for accessibility)
    @Nullable String mContentDescription;

    long mRequiredCapabilities = 0L; // bitmask indicating needed capabilities of the player(unused)
    int mWidth = 0; // horizontal dimension of the document in pixels
    int mHeight = 0; // vertical dimension of the document in pixels
    float mOriginX = 0f;
    float mOriginY = 0f;

    int mContentScroll = RootContentBehavior.NONE;
    int mContentSizing = RootContentBehavior.NONE;
    int mContentMode = RootContentBehavior.NONE;

    int mContentAlignment = RootContentBehavior.ALIGNMENT_CENTER;

    private final HashMap<Long, IntegerExpression> mIntegerExpressions = new HashMap<>();

    private final HashMap<Integer, FloatExpression> mFloatExpressions = new HashMap<>();

    public final HashMap<Integer, String> mTextData = new HashMap<>();

    public final HashMap<Integer, ReferencedOperations> mReferencedOperations = new HashMap<>();

    private @Nullable ArrayList<ColorTheme> mThemeColors = null;

    private final @NonNull RemoteClock mClock;

    private final HashSet<Component> mAppliedTouchOperations = new HashSet<>();

    private int mLastId = 1; // last component id when inflating the file

    private @Nullable IntMap<Object> mDocProperties;

    boolean mFirstPaint = true;

    private boolean mIsUpdateDoc = false;
    private int mHostExceptionID = 0;
    private long mBitmapMemory = 0;

    @Nullable
    public PatternCallback mPatternCallback;

    /** Set a callback to be called when a macro is found in the document */
    public void setMacroCallback(@Nullable PatternCallback callback) {
        mPatternCallback = callback;
    }

    /** Returns the text data associated with the given ID. */
    public @Nullable String getText(int id) {
        return mTextData.get(id);
    }

    /** Returns the array associated with the given ID. */
    public @Nullable ArrayAccess getArray(int id) {
        return mRemoteComposeState.getArray(id);
    }

    /** Returns the next available unique ID. */
    public int getNextId() {
        return ++mCurrentId;
    }

    /** Returns the profile mask of the document. */
    public int getProfileMask() {
        return mProfileMask;
    }

    /** Called when a macro definition is found. */
    public void onMacroFound(@NonNull String name, @NonNull RemoteComposeBuffer buffer) {
        if (mPatternCallback != null) {
            mPatternCallback.patternFound(name, buffer);
        }
    }

    /** Returns the ReferencedOperations object for a given ID. */
    public @Nullable Operation getReferencedOperationsObject(int id) {
        return mReferencedOperations.get(id);
    }


    /** Keep track of components */
    public void onComponentId(int id) {
        if (id < mLastId) {
            mLastId = id;
        }
    }

    /** Keep track of referenced operations */
    public void onReferencedOperations(@NonNull ReferencedOperations referencedOps) {
        mReferencedOperations.put(referencedOps.getId(), referencedOps);
    }

    private @Nullable LayoutCallback mLayoutCallback;

    /** Set a layout callback for integration in the host platform measure/layout cycle */
    public void setLayoutCallback(@NonNull LayoutCallback layoutCallback) {
        mLayoutCallback = layoutCallback;
    }

    public CoreDocument() {
        this(RemoteClock.SYSTEM);
    }

    public CoreDocument(@NonNull RemoteClock clock) {
        this.mClock = clock;
        mTimeVariables = new TimeVariables(clock);
    }

    public @NonNull RemoteClock getClock() {
        return mClock;
    }

    /** Returns a version number that is monotonically increasing. */
    public static int getDocumentApiLevel() {
        return DOCUMENT_API_LEVEL;
    }

    private int mOptimizationLevel = OPTIMIZATION_ALL;

    /** Set the layout optimization level for this document instance. */
    public void setOptimizationLevel(int mask) {
        mOptimizationLevel = mask;
    }

    /** Get the layout optimization level for this document instance. */
    public int getOptimizationLevel() {
        return mOptimizationLevel;
    }

    /** Returns whether relayout boundary optimizations are enabled for this document instance. */
    public boolean isRelayoutBoundaryEnabled() {
        return (mOptimizationLevel & OPTIMIZATION_LAYOUT_BOUNDARIES) != 0;
    }

    /** Returns whether component measure constraint caching is enabled for this document
     * instance. */
    public boolean isMeasureCacheEnabled() {
        return (mOptimizationLevel & OPTIMIZATION_MEASURE_CACHE) != 0;
    }

    /** Returns whether FlatMeasurePass optimizations are enabled for this document instance. */
    public boolean isFlatMeasurePassEnabled() {
        return (mOptimizationLevel & OPTIMIZATION_FLAT_MEASURE_PASS) != 0;
    }

    /** Returns whether constraints cache optimizations are enabled for this document instance. */
    public boolean isConstraintsCacheEnabled() {
        return (mOptimizationLevel & OPTIMIZATION_CONSTRAINTS_CACHE) != 0;
    }

    /** Set the measure policy version (0 = Legacy, 1 = Modern). */
    public void setMeasureVersion(int version) {
        mMeasureVersion = version;
    }

    /** Get the current measure policy version. */
    public int getMeasureVersion() {
        return mMeasureVersion;
    }

    @Nullable
    public String getContentDescription() {
        return mContentDescription;
    }

    public void setContentDescription(@Nullable String contentDescription) {
        this.mContentDescription = contentDescription;
    }

    public long getRequiredCapabilities() {
        return mRequiredCapabilities;
    }

    public void setRequiredCapabilities(long requiredCapabilities) {
        this.mRequiredCapabilities = requiredCapabilities;
    }

    public int getWidth() {
        if (mUseFeaturePaintMeasure || mRootLayoutComponent == null) {
            return mWidth;
        }
        return (int) mRootLayoutComponent.getWidth();
    }

    /**
     * Set the viewport width of the document
     *
     * @param width document width
     */
    public void setWidth(int width) {
        this.mWidth = width;
        mRemoteComposeState.setWindowWidth(width);
    }

    public int getHeight() {
        if (mUseFeaturePaintMeasure || mRootLayoutComponent == null) {
            return mHeight;
        }
        return (int) mRootLayoutComponent.getHeight();
    }

    /**
     * Returns the density of the document
     *
     * @return the density
     */
    public float getDensity() {
        if (mHeader != null) {
            return mHeader.getDensity();
        }
        return 1f;
    }

    /**
     * Set the viewport height of the document
     *
     * @param height document height
     */
    public void setHeight(int height) {
        this.mHeight = height;
        mRemoteComposeState.setWindowHeight(height);
    }

    /**
     * Set the viewport origin
     */
    public void setOrigin(float x, float y) {
        mOriginX = x;
        mOriginY = y;
    }

    /**
     * Return the viewport horizontal origin
     */
    public float getOriginX() {
        return mOriginX;
    }

    /**
     * Return the viewport vertical origin
     */
    public float getOriginY() {
        return mOriginY;
    }

    @NonNull
    public RemoteComposeState getRemoteComposeState() {
        return mRemoteComposeState;
    }

    public void setRemoteComposeState(@NonNull RemoteComposeState remoteComposeState) {
        this.mRemoteComposeState = remoteComposeState;
    }

    public int getContentScroll() {
        return mContentScroll;
    }

    public int getContentSizing() {
        return mContentSizing;
    }

    public int getContentMode() {
        return mContentMode;
    }

    /** Returns {@code mContentAlignment}, the document's RootContentBehavior alignment. */
    public int getContentAlignment() {
        return mContentAlignment;
    }

    /**
     * Returns the density behavior of the document. 0: Current behavior (mixed) 1: Values are
     * interpreted as pixels, no density applied by default 2: Values are interpreted as dp, density
     * applied by default
     */
    public int getDensityBehavior() {
        return mDensityBehavior;
    }

    /**
     * Sets the density behavior of the document.
     */
    public void setDensityBehavior(int behavior) {
        mDensityBehavior = behavior;
    }

    /**
     * Sets the way the player handles the content
     *
     * @param scroll    set the horizontal behavior (NONE|SCROLL_HORIZONTAL|SCROLL_VERTICAL)
     * @param alignment set the alignment of the content (TOP|CENTER|BOTTOM|START|END)
     * @param sizing    set the type of sizing for the content (NONE|SIZING_LAYOUT|SIZING_SCALE)
     * @param mode      set the mode of sizing, either LAYOUT modes or SCALE modes the LAYOUT
     *                  modes are:
     *                  - LAYOUT_MATCH_PARENT - LAYOUT_WRAP_CONTENT or adding an horizontal mode
     *                  and a vertical
     *                  mode: - LAYOUT_HORIZONTAL_MATCH_PARENT - LAYOUT_HORIZONTAL_WRAP_CONTENT -
     *                  LAYOUT_HORIZONTAL_FIXED - LAYOUT_VERTICAL_MATCH_PARENT -
     *                  LAYOUT_VERTICAL_WRAP_CONTENT -
     *                  LAYOUT_VERTICAL_FIXED The LAYOUT_*_FIXED modes will use the intrinsic
     *                  document size
     */
    public void setRootContentBehavior(int scroll, int alignment, int sizing, int mode) {
        this.mContentScroll = scroll;
        this.mContentAlignment = alignment;
        this.mContentSizing = sizing;
        this.mContentMode = mode;
    }

    /**
     * Given dimensions w x h of where to paint the content, returns the corresponding scale factor
     * according to the contentSizing information
     *
     * @param w           horizontal dimension of the rendering area
     * @param h           vertical dimension of the rendering area
     * @param scaleOutput will contain the computed scale factor
     */
    public void computeScale(float w, float h, float @NonNull [] scaleOutput) {
        float contentScaleX = 1f;
        float contentScaleY = 1f;
        if (mContentSizing == RootContentBehavior.SIZING_SCALE) {
            // we need to add canvas transforms ops here
            float scaleX = 1f;
            float scaleY = 1f;
            float scale = 1f;
            switch (mContentMode) {
                case RootContentBehavior.SCALE_INSIDE:
                    scaleX = w / mWidth;
                    scaleY = h / mHeight;
                    scale = Math.min(1f, Math.min(scaleX, scaleY));
                    contentScaleX = scale;
                    contentScaleY = scale;
                    break;
                case RootContentBehavior.SCALE_FIT:
                    scaleX = w / mWidth;
                    scaleY = h / mHeight;
                    scale = Math.min(scaleX, scaleY);
                    contentScaleX = scale;
                    contentScaleY = scale;
                    break;
                case RootContentBehavior.SCALE_FILL_WIDTH:
                    scale = w / mWidth;
                    contentScaleX = scale;
                    contentScaleY = scale;
                    break;
                case RootContentBehavior.SCALE_FILL_HEIGHT:
                    scale = h / mHeight;
                    contentScaleX = scale;
                    contentScaleY = scale;
                    break;
                case RootContentBehavior.SCALE_CROP:
                    scaleX = w / mWidth;
                    scaleY = h / mHeight;
                    scale = Math.max(scaleX, scaleY);
                    contentScaleX = scale;
                    contentScaleY = scale;
                    break;
                case RootContentBehavior.SCALE_FILL_BOUNDS:
                    scaleX = w / mWidth;
                    scaleY = h / mHeight;
                    contentScaleX = scaleX;
                    contentScaleY = scaleY;
                    break;
                default:
                    // nothing
            }
        }
        scaleOutput[0] = contentScaleX;
        scaleOutput[1] = contentScaleY;
    }

    /**
     * Given dimensions w x h of where to paint the content, returns the corresponding translation
     * according to the contentAlignment information
     *
     * @param w               horizontal dimension of the rendering area
     * @param h               vertical dimension of the rendering area
     * @param contentScaleX   the horizontal scale we are going to use for the content
     * @param contentScaleY   the vertical scale we are going to use for the content
     * @param translateOutput will contain the computed translation
     */
    private void computeTranslate(
            float w,
            float h,
            float contentScaleX,
            float contentScaleY,
            float @NonNull [] translateOutput) {
        int horizontalContentAlignment = mContentAlignment & 0xF0;
        int verticalContentAlignment = mContentAlignment & 0xF;
        float translateX = 0f;
        float translateY = 0f;
        float contentWidth = mWidth * contentScaleX;
        float contentHeight = mHeight * contentScaleY;

        switch (horizontalContentAlignment) {
            case RootContentBehavior.ALIGNMENT_START:
                // nothing
                break;
            case RootContentBehavior.ALIGNMENT_HORIZONTAL_CENTER:
                translateX = (w - contentWidth) / 2f;
                break;
            case RootContentBehavior.ALIGNMENT_END:
                translateX = w - contentWidth;
                break;
            default:
                // nothing (same as alignment_start)
        }
        switch (verticalContentAlignment) {
            case RootContentBehavior.ALIGNMENT_TOP:
                // nothing
                break;
            case RootContentBehavior.ALIGNMENT_VERTICAL_CENTER:
                translateY = (h - contentHeight) / 2f;
                break;
            case RootContentBehavior.ALIGNMENT_BOTTOM:
                translateY = h - contentHeight;
                break;
            default:
                // nothing (same as alignment_top)
        }

        translateOutput[0] = translateX;
        translateOutput[1] = translateY;
    }

    /**
     * Returns the list of click areas
     *
     * @return set of click areas in document coordinates
     */
    @NonNull
    public Set<ClickAreaRepresentation> getClickAreas() {
        return mClickAreas;
    }

    /**
     * Returns the root layout component
     *
     * @return returns the root component if it exists, null otherwise
     */
    @Nullable
    public RootLayoutComponent getRootLayoutComponent() {
        return mRootLayoutComponent;
    }

    /**
     * Get the map of integer expressions
     *
     * @return map of expressions
     */
    @NonNull
    @VisibleForTesting
    HashMap<Long, IntegerExpression> getIntegerExpressions() {
        return mIntegerExpressions;
    }

    /** Invalidate the document for layout measures. This will trigger a layout remeasure pass. */
    public void invalidateMeasure() {
        if (mRootLayoutComponent != null) {
            mRootLayoutComponent.invalidateMeasure();
        }
    }

    /**
     * Returns the component with the given id
     *
     * @param id component id
     * @return the component if it exists, null otherwise
     */
    @Nullable
    public Component getComponent(int id) {
        if (mRootLayoutComponent != null) {
            return mRootLayoutComponent.getComponent(id);
        }
        return null;
    }

    /**
     * Returns the number of components in the document
     * @return number of components
     */
    public int getComponentCount() {
        return mComponentMap.size();
    }

    /**
     * Returns a string representation of the component hierarchy of the document
     *
     * @return a standardized string representation of the component hierarchy
     */
    @NonNull
    public String displayHierarchy() {
        StringSerializer serializer = new StringSerializer();
        for (Operation op : mOperations) {
            if (op instanceof RootLayoutComponent) {
                ((RootLayoutComponent) op).displayHierarchy((Component) op, 0, serializer);
            } else if (op instanceof SerializableToString) {
                ((SerializableToString) op).serializeToString(0, serializer);
            }
        }
        return serializer.toString();
    }

    /**
     * Execute an integer expression with the given id and put its value on the targetId
     *
     * @param expressionId the id of the integer expression
     * @param targetId     the id of the value to update with the expression
     * @param context      the current context
     */
    public void evaluateIntExpression(
            long expressionId, int targetId, @NonNull RemoteContext context) {
        IntegerExpression expression = mIntegerExpressions.get(expressionId);
        if (expression == null) {
            expression = mIntegerExpressions.get((long) Utils.idFromLong(expressionId));
        }
        if (expression == null) {
            expression = mIntegerExpressions.get(expressionId & 0xFFFFFFFFL);
        }
        if (expression != null) {
            int v = expression.evaluate(context);
            context.overrideInteger(targetId, v);
        }
    }

    /**
     * Execute an integer expression with the given id and put its value on the targetId
     *
     * @param expressionId the id of the integer expression
     * @param targetId     the id of the value to update with the expression
     * @param context      the current context
     */
    public void evaluateFloatExpression(
            int expressionId, int targetId, @NonNull RemoteContext context) {
        FloatExpression expression = mFloatExpressions.get(expressionId);
        if (expression != null) {
            float v = expression.evaluate(context);
            context.overrideFloat(targetId, v);
        }
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        serializer
                .addType("CoreDocument")
                .add("width", mWidth)
                .add("height", mHeight)
                .add("operations", mOperations);
    }

    /**
     * Set the properties of the document
     *
     * @param properties the properties to set
     */
    public void setProperties(@Nullable IntMap<Object> properties) {
        mDocProperties = properties;
    }

    /**
     * @param key the key
     * @return the value associated with the key
     */
    public @Nullable Object getProperty(short key) {
        if (mDocProperties == null) {
            return null;
        }
        return mDocProperties.get(key);
    }

    /**
     * Apply a collection of operations to the document
     *
     * @param delta the delta to apply
     */
    public void applyUpdate(@NonNull CoreDocument delta) {
        HashMap<Integer, TextData> txtData = new HashMap<Integer, TextData>();
        HashMap<Integer, BitmapData> imgData = new HashMap<Integer, BitmapData>();
        HashMap<Integer, FloatConstant> fltData = new HashMap<Integer, FloatConstant>();
        HashMap<Integer, IntegerConstant> intData = new HashMap<Integer, IntegerConstant>();
        HashMap<Integer, LongConstant> longData = new HashMap<Integer, LongConstant>();
        HashMap<Integer, DataListFloat> floatListData = new HashMap<Integer, DataListFloat>();
        recursiveTraverse(
                mOperations,
                (op) -> {
                    if (op instanceof TextData) {
                        TextData d = (TextData) op;
                        txtData.put(d.mTextId, d);
                    } else if (op instanceof BitmapData) {
                        BitmapData d = (BitmapData) op;
                        imgData.put(d.mImageId, d);
                    } else if (op instanceof FloatConstant) {
                        FloatConstant d = (FloatConstant) op;
                        fltData.put(d.mId, d);
                    } else if (op instanceof IntegerConstant) {
                        IntegerConstant d = (IntegerConstant) op;
                        intData.put(d.mId, d);
                    } else if (op instanceof LongConstant) {
                        LongConstant d = (LongConstant) op;
                        longData.put(d.mId, d);
                    } else if (op instanceof DataListFloat) {
                        DataListFloat d = (DataListFloat) op;
                        floatListData.put(d.mId, d);
                    }
                });

        recursiveTraverse(
                delta.mOperations,
                (op) -> {
                    if (op instanceof TextData) {
                        TextData t = (TextData) op;
                        TextData txtInDoc = txtData.get(t.mTextId);
                        if (txtInDoc != null) {
                            txtInDoc.update(t);
                            txtInDoc.markDirty();
                        }
                    } else if (op instanceof BitmapData) {
                        BitmapData b = (BitmapData) op;
                        BitmapData imgInDoc = imgData.get(b.mImageId);
                        if (imgInDoc != null) {
                            imgInDoc.update(b);
                            imgInDoc.markDirty();
                        }
                    } else if (op instanceof FloatConstant) {
                        FloatConstant f = (FloatConstant) op;
                        FloatConstant fltInDoc = fltData.get(f.mId);
                        if (fltInDoc != null) {
                            fltInDoc.update(f);
                            fltInDoc.markDirty();
                        }
                    } else if (op instanceof IntegerConstant) {
                        IntegerConstant ic = (IntegerConstant) op;
                        IntegerConstant intInDoc = intData.get(ic.mId);
                        if (intInDoc != null) {
                            intInDoc.update(ic);
                            intInDoc.markDirty();
                        }
                    } else if (op instanceof LongConstant) {
                        LongConstant lc = (LongConstant) op;
                        LongConstant longInDoc = longData.get(lc.mId);
                        if (longInDoc != null) {
                            longInDoc.update(lc);
                            longInDoc.markDirty();
                        }
                    } else if (op instanceof DataListFloat) {
                        DataListFloat lc = (DataListFloat) op;
                        DataListFloat longInDoc = floatListData.get(lc.mId);
                        if (longInDoc != null) {
                            longInDoc.update(lc);
                            longInDoc.markDirty();
                        }
                    }
                });
    }

    /**
     * Set the host Action id to call if an exception occurs
     *
     * @param exceptionID host action id
     */
    public void setHostExceptionID(int exceptionID) {
        mHostExceptionID = exceptionID;
    }

    /**
     * Get the host Action id to call if an exception occurs
     *
     * @return the host Action id to call if an exception occurs
     */
    public int getHostExceptionID() {
        return mHostExceptionID;
    }

    /**
     * Get the bitmap memory used by the document
     *
     * @return the bitmap memory used by the document
     */
    public long bitmapMemory() {
        return mBitmapMemory;
    }

    /** Check if the feature is enabled */
    public boolean useFeature(short featureId, int defaultValue) {
        if (mHeader == null) {
            return false;
        }
        return mHeader.getInt(featureId, defaultValue) == 1;
    }

    /** Check if the feature is enabled */
    public boolean useFeature(short featureId) {
        if (featureId == Header.FEATURE_PAINT_MEASURE) {
            return useFeature(featureId, DEFAULT_FEATURE_PAINT_MEASURE);
        }
        if (featureId == Header.FEATURE_PRIORITY_FIX) {
            return useFeature(featureId, DEFAULT_FEATURE_PRIORITY_FIX);
        }
        if (featureId == Header.FEATURE_LT_RESIZE) {
            return useFeature(featureId, DEFAULT_FEATURE_LT_RESIZE);
        }
        if (featureId == Header.FEATURE_ARRAY_LISTENERS) {
            return useFeature(featureId, DEFAULT_FEATURE_ARRAY_LISTENERS);
        }
        if (featureId == Header.FEATURE_DISALLOW_INTERCEPT_TOUCH) {
            return useFeature(featureId, DEFAULT_FEATURE_DISALLOW_INTERCEPT_TOUCH);
        }
        if (featureId == Header.FEATURE_DATA_PASS_CANVAS_OPS) {
            return useFeature(featureId, DEFAULT_FEATURE_DATA_PASS_CANVAS_OPS);
        }
        if (featureId == Header.FEATURE_UNIFIED_POINTER_INPUT) {
            return useFeature(featureId, DEFAULT_FEATURE_UNIFIED_POINTER_INPUT);
        }
        return useFeature(featureId, 0);
    }

    /** Returns the feature value */
    public int featureIntValue(short featureId) {
        if (mHeader == null) {
            return -1;
        }
        if (featureId == Header.FEATURE_MEASURE_VERSION) {
            return mHeader.getInt(featureId, DEFAULT_FEATURE_MEASURE_VERSION);
        }
        if (featureId == Header.FEATURE_OPTIMIZATION_LEVEL) {
            return mHeader.getInt(featureId, DEFAULT_FEATURE_OPTIMIZATION_LEVEL);
        }
        if (featureId == Header.FEATURE_TOUCH_VERSION) {
            return mHeader.getInt(featureId, DEFAULT_FEATURE_TOUCH_VERSION);
        }
        if (featureId == Header.DOC_DENSITY_BEHAVIOR) {
            return mHeader.getInt(featureId, DEFAULT_DENSITY_BEHAVIOR);
        }
        return mHeader.getInt(featureId, -1);
    }

    private interface Visitor {
        void visit(Operation op);
    }

    private void recursiveTraverse(ArrayList<Operation> mOperations, Visitor visitor) {
        for (Operation op : mOperations) {
            if (op instanceof Container) {
                recursiveTraverse(((Container) op).getList(), visitor);
            }
            visitor.visit(op);
        }
    }

    private void calculateBitmapMemory() {
        mBitmapMemory = 0;
        recursiveTraverse(mOperations, (op) -> {
            if (op instanceof BitmapData) {
                BitmapData bitmap = (BitmapData) op;
                mBitmapMemory += (long) bitmap.getHeight() * bitmap.getWidth() * 4;
            }
        });
    }

    // ============== Sound support ==================
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface SoundEngine {
        /**
         * Load sound data under the given sound ID. Accepts WAV bytes (from
         * {@link androidx.compose.remote.core.operations.utilities.ToneSynthesizer}) or
         * SC-format bytes (from {@link androidx.compose.remote.core.operations.SoundData}).
         *
         * @param soundId the ID to register
         * @param data    WAV or SC-format audio bytes
         */
        void loadSound(int soundId, byte @NonNull [] data);

        /**
         * Trigger playback of a previously loaded sound.
         *
         * @param soundId the ID of the sound to play
         */
        void playSound(int soundId);
    }

    private @Nullable SoundEngine mSoundEngine;
    /** cache sound so data can come before engine */
    private IntMap<byte[]> mSoundDataPreloadCache = null;

    /** Set the sound engine to use for playback. */
    public void setSoundEngine(@NonNull SoundEngine engine) {
        mSoundEngine = engine;
        IntMap<byte[]> cache = mSoundDataPreloadCache;
        if (cache != null) {
            for (int soundId : cache.keySet()) {
                byte[] data = mSoundDataPreloadCache.get(soundId);
                if (data != null) {
                    mSoundEngine.loadSound(soundId, data);
                }
                mSoundDataPreloadCache.remove(soundId);
            }
            mSoundDataPreloadCache = null;
        }
    }

    /** Dispatch loadSound to the SoundEngine if one is set. */
    public void loadSound(int soundId, byte @NonNull [] data) {
        if (mSoundEngine != null) {
            mSoundEngine.loadSound(soundId, data);
        } else {
            if (mSoundDataPreloadCache == null) {
                mSoundDataPreloadCache = new IntMap<>();
            }
            mSoundDataPreloadCache.put(soundId, data);
        }
    }

    /** Dispatch playSound to the SoundEngine if one is set. */
    public void playSound(int soundId) {
        if (mSoundEngine != null) {
            mSoundEngine.playSound(soundId);
        }
    }

    // ============== Sound support ==================

    // ============== Haptic support ==================
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface HapticEngine {
        /**
         * Implements a haptic effect
         *
         * @param type the type of effect
         */
        void haptic(int type);
    }

    @Nullable HapticEngine mHapticEngine;

    public void setHapticEngine(@NonNull HapticEngine engine) {
        mHapticEngine = engine;
    }

    /**
     * Execute an haptic command
     *
     * @param type the type of haptic pre-defined effect
     */
    public void haptic(int type) {
        if (mHapticEngine != null && Limits.ENABLE_HAPTIC_FEEDBACK) {
            mHapticEngine.haptic(type);
        }
    }

    // ============== Haptic support ==================

    /**
     * To signal that the given component will apply the touch operation
     *
     * @param component the component applying the touch
     */
    public void appliedTouchOperation(@NonNull Component component) {
        mAppliedTouchOperations.add(component);
    }

    /** Callback interface for host actions */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface ActionCallback {
        /**
         * Callback for actions
         *
         * @param name  the action name
         * @param value the payload of the action
         */
        void onAction(@NonNull String name, @Nullable Object value);
    }

    @NonNull HashSet<ActionCallback> mActionListeners = new HashSet<ActionCallback>();

    /**
     * Warn action listeners for the given named action
     *
     * @param name  the action name
     * @param value a parameter to the action
     */
    public void runNamedAction(@NonNull String name, @Nullable Object value) {
        // TODO: we might add an interface to group all valid parameter types
        for (ActionCallback callback : mActionListeners) {
            callback.onAction(name, value);
        }
    }

    /**
     * Add a callback for handling the named host actions
     *
     * @param callback action callback
     */
    public void addActionCallback(@NonNull ActionCallback callback) {
        mActionListeners.add(callback);
    }

    /** Clear existing callbacks for named host actions */
    public void clearActionCallbacks() {
        mActionListeners.clear();
    }

    /** Id Actions */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface IdActionCallback {
        /**
         * Callback on Id Actions
         *
         * @param id       the actio id triggered
         * @param metadata optional metadata
         */
        void onAction(int id, @Nullable String metadata);
    }

    @NonNull HashSet<IdActionCallback> mIdActionListeners = new HashSet<>();
    @NonNull HashSet<TouchListener> mTouchListeners = new HashSet<>();
    @NonNull HashSet<ClickAreaRepresentation> mClickAreas = new HashSet<>();

    static class Version {
        public final int major;
        public final int minor;
        public final int patchLevel;

        Version(int major, int minor, int patchLevel) {
            this.major = major;
            this.minor = minor;
            this.patchLevel = patchLevel;
        }

        /**
         * Returns true if the document has been encoded for at least the given version MAJOR.MINOR
         *
         * @param major major version number
         * @param minor minor version number
         * @param patch patch version number
         * @return true if the document was written at least with the given version
         */
        public boolean supportsVersion(int major, int minor, int patch) {
            if (major > this.major) {
                return false;
            }
            if (major < this.major) {
                return true;
            }
            // major is the same
            if (minor > this.minor) {
                return false;
            }
            if (minor < this.minor) {
                return true;
            }
            // minor is the same
            return patch <= this.patchLevel;
        }
    }

    public static class ClickAreaRepresentation {
        int mId;
        @Nullable
        final String mContentDescription;
        float mLeft;
        float mTop;
        float mRight;
        float mBottom;
        @Nullable
        final String mMetadata;

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ClickAreaRepresentation)) return false;
            ClickAreaRepresentation that = (ClickAreaRepresentation) o;
            return mId == that.mId
                    && Objects.equals(mContentDescription, that.mContentDescription)
                    && Objects.equals(mMetadata, that.mMetadata);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mId, mContentDescription, mMetadata);
        }

        public ClickAreaRepresentation(
                int id,
                @Nullable String contentDescription,
                float left,
                float top,
                float right,
                float bottom,
                @Nullable String metadata) {
            this.mId = id;
            this.mContentDescription = contentDescription;
            this.mLeft = left;
            this.mTop = top;
            this.mRight = right;
            this.mBottom = bottom;
            this.mMetadata = metadata;
        }

        /**
         * Returns true if x,y coordinate is within bounds
         *
         * @param x x-coordinate
         * @param y y-coordinate
         * @return x, y coordinate is within bounds
         */
        public boolean contains(float x, float y) {
            return x >= mLeft && x < mRight && y >= mTop && y < mBottom;
        }

        public float getLeft() {
            return mLeft;
        }

        public float getTop() {
            return mTop;
        }

        /**
         * Returns the width of the click area
         *
         * @return the width of the click area
         */
        public float width() {
            return Math.max(0, mRight - mLeft);
        }

        /**
         * Returns the height of the click area
         *
         * @return the height of the click area
         */
        public float height() {
            return Math.max(0, mBottom - mTop);
        }

        public int getId() {
            return mId;
        }

        public @Nullable String getContentDescription() {
            return mContentDescription;
        }

        @Nullable
        public String getMetadata() {
            return mMetadata;
        }
    }

    public final LoomManager mLoomManager = new LoomManager();

    /** Collects collections from the given operations and adds them to the state. */
    public void collectCollections(
            @NonNull ArrayList<Operation> operations, @NonNull RemoteComposeState state) {
        for (Operation op : operations) {
            if (op instanceof DataListIds) {
                DataListIds data = (DataListIds) op;
                state.addCollection(((VariableProvider) data).getId(), data);
            } else if (op instanceof DataListFloat) {
                DataListFloat data = (DataListFloat) op;
                state.addCollection(data.mId, data);
            } else if (op instanceof DataDynamicListFloat) {
                DataDynamicListFloat data = (DataDynamicListFloat) op;
                state.addCollection(data.mId, data);
            }
            if (op instanceof Container) {
                collectCollections(((Container) op).getList(), state);
            } else if (op instanceof ComponentModifiers) {
                collectCollections(((ComponentModifiers) op).getList(), state);
            }
        }
    }

    private @NonNull ArrayList<Operation> expandMacros(@NonNull ArrayList<Operation> operations) {
        mRemoteComposeState = new RemoteComposeState();
        collectCollections(mOperations, mRemoteComposeState);
        ArrayList<Operation> expanded = mLoomManager.expandAll(operations, this);
        return nestContainers(expanded, false);
    }

    public int mProfileMask = 0;

    private static final int INFLATION_HAS_TOUCH_OPERATIONS = 1;
    private static final int INFLATION_HAS_FOCUSABLE_CONTENT = 1 << 1;

    private int finishInflation(
            @NonNull ArrayList<Operation> operations,
            @Nullable Component parent,
            @Nullable LayoutComponent lastLayout) {
        LayoutComponent currentLastLayout = lastLayout;
        int inflationFlags = 0;
        for (Operation o : operations) {
            if (o instanceof Component) {
                Component component = (Component) o;
                component.setParent(parent);
                inflationFlags |=
                        finishInflation(
                                component.getList(),
                                component,
                                (component instanceof LayoutComponent)
                                        ? (LayoutComponent) component
                                        : currentLastLayout);
                component.inflate();
                PropertyBundleModifierOperation bundle = component.getPropertyBundle();
                if (bundle != null && bundle.hasProperty(PropertyKeys.FOCUSED)) {
                    inflationFlags |= INFLATION_HAS_FOCUSABLE_CONTENT;
                }
                if (component instanceof LayoutComponent) {
                    currentLastLayout = (LayoutComponent) component;
                }
            } else if (o instanceof Container) {
                if (o instanceof FloatFunctionDefine) {
                    inflationFlags |= finishInflation(((Container) o).getList(), null, null);
                } else {
                    inflationFlags |=
                            finishInflation(((Container) o).getList(), parent, currentLastLayout);
                    if (o instanceof CanvasOperations) {
                        ((CanvasOperations) o).setComponent(currentLastLayout);
                    }
                }
            } else if (o instanceof DrawContent) {
                ((DrawContent) o).setComponent(currentLastLayout);
            }
            if (o instanceof TouchOperation) {
                inflationFlags |= INFLATION_HAS_TOUCH_OPERATIONS;
            }
        }
        return inflationFlags;
    }

    /** Load operations from the given buffer */
    public void initFromBuffer(@NonNull RemoteComposeBuffer buffer) {
        mOperations = new ArrayList<Operation>();
        buffer.inflateFromBuffer(mOperations);
        int maxId = START_VARIABLE_ID + 1;
        for (Operation op : mOperations) {
            if (op instanceof VariableProvider) {
                int id = ((VariableProvider) op).getId();
                if (id < ID_REGION_ARRAY && id > maxId) {
                    maxId = id;
                }
            }
        }
        maxId += 10;
        boolean hasTouchOperations = false;
        mIntegerExpressions.clear();
        mFloatExpressions.clear();
        mTextData.clear();
        for (Operation op : mOperations) {
            if (op instanceof Header) {
                // Make sure we parse the version at init time...
                Header header = (Header) op;
                header.setVersion(this);
                mHeader = header;
                mProfileMask = header.getProfiles();
            }
            if (op instanceof TouchOperation) {
                hasTouchOperations = true;
            }
            if (op instanceof TextData) {
                TextData textData = (TextData) op;
                mTextData.put(textData.mTextId, textData.mText);
            }
            if (op instanceof ReferencedOperations) {
                ReferencedOperations referencedOps = (ReferencedOperations) op;
                mReferencedOperations.put(referencedOps.getId(), referencedOps);
            }
        }
        mUseFeaturePaintMeasure = useFeature(Header.FEATURE_PAINT_MEASURE);
        mUseFeaturePriorityFix = useFeature(Header.FEATURE_PRIORITY_FIX);
        mUseFeatureLTResize = useFeature(Header.FEATURE_LT_RESIZE);
        mUseFeatureDataPassCanvasOps = useFeature(Header.FEATURE_DATA_PASS_CANVAS_OPS);

        int measureVersion = featureIntValue(Header.FEATURE_MEASURE_VERSION);
        if (measureVersion != -1) {
            mMeasureVersion = measureVersion;
        }
        int optLevel = featureIntValue(Header.FEATURE_OPTIMIZATION_LEVEL);
        if (optLevel != -1) {
            mOptimizationLevel = optLevel;
            setOptimizationLevel(optLevel);
        }
        mTouchVersion = featureIntValue(Header.FEATURE_TOUCH_VERSION);
        mDensityBehavior = featureIntValue(Header.DOC_DENSITY_BEHAVIOR);
        mOperations = nestContainers(mOperations, true);
        mCurrentId = maxId;
        mOperations = expandMacros(mOperations);
        int inflationFlags = finishInflation(mOperations, null, null);
        hasTouchOperations |= (inflationFlags & INFLATION_HAS_TOUCH_OPERATIONS) != 0;
        boolean hasFocusableContent = (inflationFlags & INFLATION_HAS_FOCUSABLE_CONTENT) != 0;
        mFocusManager.reset();
        mFocusManager.setHasFocusableContent(hasFocusableContent);
        calculateBitmapMemory();

        for (Operation op : mOperations) {
            if (op instanceof RootLayoutComponent) {
                mRootLayoutComponent = (RootLayoutComponent) op;
                break;
            }
        }
        if (mRootLayoutComponent != null) {
            mRootLayoutComponent.setDocument(this);
            mRootLayoutComponent.setHasTouchListeners(hasTouchOperations);
            mRootLayoutComponent.assignIds(mLastId);
        }
        assignAllLayoutIndices();
        collectExpressionsRecursive(mOperations);
    }

    private int mNextLayoutIndex = 0;

    /**
     * Assigns layout indices to all components in the document tree.
     */
    public void assignAllLayoutIndices() {
        for (int i = 0; i < mOperations.size(); i++) {
            Operation op = mOperations.get(i);
            if (op instanceof Component) {
                assignLayoutIndices((Component) op, 0);
            }
        }
    }

    /**
     * Assigns a layout index to the given component if unassigned.
     *
     * @param component the Component to assign an index to
     * @return the assigned layout index
     */
    public int assignLayoutIndex(@NonNull Component component) {
        if (component.mInternalLayoutIndex < 0) {
            component.mInternalLayoutIndex = mNextLayoutIndex++;
        }
        return component.mInternalLayoutIndex;
    }

    /**
     * Recursively assigns layout indices starting from the specified component.
     *
     * @param component the root Component of the subtree
     * @param index     the starting index
     * @return the next available layout index
     */
    public int assignLayoutIndices(@Nullable Component component, int index) {
        if (component == null) {
            return mNextLayoutIndex;
        }
        if (component.mInternalLayoutIndex < 0) {
            component.mInternalLayoutIndex = mNextLayoutIndex++;
        }
        for (Operation op : component.getList()) {
            if (op instanceof Component) {
                assignLayoutIndices((Component) op, 0);
            }
        }
        return mNextLayoutIndex;
    }

    private void collectExpressionsRecursive(@NonNull ArrayList<Operation> operations) {
        for (Operation op : operations) {
            if (op instanceof IntegerExpression) {
                IntegerExpression expression = (IntegerExpression) op;
                mIntegerExpressions.put((long) expression.mId, expression);
            } else if (op instanceof FloatExpression) {
                FloatExpression expression = (FloatExpression) op;
                mFloatExpressions.put(expression.mId, expression);
            }
            if (op instanceof Container) {
                collectExpressionsRecursive(((Container) op).getList());
            }
            // Draw operations (e.g. drawWithContent) are held by the component rather than in its
            // list once inflated, so expressions first defined there must be collected too.
            if (op instanceof LayoutComponent) {
                CanvasOperations canvasOperations = ((LayoutComponent) op).getCanvasOperations();
                if (canvasOperations != null) {
                    collectExpressionsRecursive(canvasOperations.getList());
                }
            }
        }
    }

    /**
     * Nest containers from a flat list of operations.
     *
     * @param operations         the flat list of operations
     * @param skipComponentLogic if true, skip parent/child component linking and inflate()
     * @param document           the document for recording side effects
     * @return a nested list of operations
     */
    public static @NonNull ArrayList<Operation> nestContainers(
            @NonNull ArrayList<Operation> operations,
            boolean skipComponentLogic,
            @Nullable CoreDocument document) {
        ArrayList<Operation> finalOperationsList = new ArrayList<>();
        ArrayList<Operation> ops = finalOperationsList;

        ArrayList<Container> containers = new ArrayList<>();
        LayoutComponent lastLayoutComponent = null;

        for (Operation o : operations) {
            if (o instanceof Container) {
                if (containers.size() >= Limits.MAX_NESTING_DEPTH) {
                    throw new RuntimeException("Maximum container nesting depth of "
                            + Limits.MAX_NESTING_DEPTH + " exceeded");
                }
                Container container = (Container) o;
                if (container instanceof Component) {
                    Component component = (Component) container;
                    if (document != null) {
                        document.onComponentId(component.getComponentId());
                    }
                    if (!skipComponentLogic) {
                        // Make sure to set the parent when a component is first found, so that
                        // the inflate when closing the component is in a state where the hierarchy
                        // is already existing.
                        if (!containers.isEmpty()) {
                            Container parentContainer = containers.get(containers.size() - 1);
                            if (parentContainer instanceof Component) {
                                component.setParent((Component) parentContainer);
                            }
                        }
                        if (component instanceof LayoutComponent) {
                            lastLayoutComponent = (LayoutComponent) component;
                        }
                    }
                }
                ops.add((Operation) container);
                containers.add(container);
                ops = container.getList();
            } else if (o instanceof ContainerEnd) {
                // check if we have a parent container
                Container container = null;
                // pop the container
                if (!containers.isEmpty()) {
                    container = containers.remove(containers.size() - 1);
                }
                Container parentContainer = null;
                if (!containers.isEmpty()) {
                    parentContainer = containers.get(containers.size() - 1);
                }
                if (parentContainer != null) {
                    ops = parentContainer.getList();
                } else {
                    ops = finalOperationsList;
                }
                if (container != null) {
                    if (!skipComponentLogic && container instanceof Component) {
                        Component component = (Component) container;
                        component.inflate();
                    }
                    if (document != null && container instanceof ReferencedOperations) {
                        document.onReferencedOperations((ReferencedOperations) container);
                    }
                }
                if (!skipComponentLogic && container instanceof CanvasOperations) {
                    ((CanvasOperations) container).setComponent(lastLayoutComponent);
                }
            } else {
                if (!skipComponentLogic && o instanceof DrawContent) {
                    ((DrawContent) o).setComponent(lastLayoutComponent);
                }
                ops.add(o);
            }
        }
        return finalOperationsList;
    }

    private ArrayList<Operation> nestContainers(
            ArrayList<Operation> operations, boolean skipComponentLogic) {
        mLastId = -1;
        return nestContainers(operations, skipComponentLogic, this);
    }

    @NonNull
    private final HashMap<Integer, Component> mComponentMap = new HashMap<Integer, Component>();

    @NonNull
    private final HashSet<LayoutCompute> mLayoutComputeOperations = new HashSet<>();

    /**
     * Register all the operations recursively
     *
     * @param context the context
     * @param list    list of operations
     */
    public void registerVariables(
            @NonNull RemoteContext context, @NonNull ArrayList<Operation> list) {
        for (Operation op : list) {
            if (op instanceof DimensionModifierOperation) {
                DimensionModifierOperation dim = (DimensionModifierOperation) op;
                if (LayoutManager.isCompositionalMeasure(context) && dim.hasDynamicVariable()) {
                    registerLayoutCompute(dim);
                }
            } else if (op instanceof LayoutCompute) {
                registerLayoutCompute((LayoutCompute) op);
            }
            if (op instanceof VariableSupport) {
                ((VariableSupport) op).registerListening(context);
            }
            if (op instanceof Component) {
                mComponentMap.put(((Component) op).getComponentId(), (Component) op);
                ((Component) op).registerVariables(context);
            }
            if (op instanceof LayoutComponent) {
                LayoutComponent layoutComponent = (LayoutComponent) op;
                if (layoutComponent.getCanvasOperations() != null) {
                    layoutComponent.getCanvasOperations().registerListening(context);
                }
            }
            if (op instanceof Container) {
                registerVariables(context, ((Container) op).getList());
            }
            if (op instanceof ComponentValue) {
                ComponentValue v = (ComponentValue) op;
                Component component = mComponentMap.get(v.getComponentId());
                if (component != null) {
                    component.addComponentValue(v);
                } else {
                    System.out.println("=> Component not found for id " + v.getComponentId());
                }
            }
            if (op instanceof ComponentModifiers) {
                for (ModifierOperation modifier : ((ComponentModifiers) op).getModifiersList()) {
                    if (modifier instanceof VariableSupport) {
                        ((VariableSupport) modifier).registerListening(context);
                    }
                    if (modifier instanceof DimensionModifierOperation) {
                        DimensionModifierOperation dim = (DimensionModifierOperation) modifier;
                        if (LayoutManager.isCompositionalMeasure(context)
                                && dim.hasDynamicVariable()) {
                            registerLayoutCompute(dim);
                        }
                    } else if (modifier instanceof LayoutCompute) {
                        registerLayoutCompute((LayoutCompute) modifier);
                    }
                }
            }
        }
    }

    private void registerLayoutCompute(@NonNull LayoutCompute operation) {
        mLayoutComputeOperations.add(operation);
    }

    /**
     * Apply the operations recursively, for the original initialization pass with mode == DATA
     *
     * @param context the context
     * @param list    list of operations
     */
    public void applyOperations(
            @NonNull RemoteContext context, @NonNull ArrayList<Operation> list) {
        for (Operation op : list) {
            if (op instanceof VariableSupport) {
                ((VariableSupport) op).updateVariables(context);
            }
            if (op instanceof Component) { // for componentvalues...
                ((Component) op).updateVariables(context);
            }
            op.markNotDirty();
            context.incrementOpCount();
            if (op instanceof Container) {
                if (op instanceof ComponentData) {
                    op.apply(context);
                }
                if (mUseFeatureDataPassCanvasOps && op instanceof LayoutComponent) {
                    LayoutComponent layoutComponent = (LayoutComponent) op;
                    CanvasOperations canvasOperations = layoutComponent.getCanvasOperations();
                    if (canvasOperations != null) {
                        applyOperations(context, canvasOperations.getList());
                    }
                }
                applyOperations(context, ((Container) op).getList());
            } else {
                op.apply(context);
            }
        }
    }

    /**
     * Called when an initialization is needed, allowing the document to eg load resources / cache
     * them.
     *
     * @param context the context
     */
    public void initializeContext(@NonNull RemoteContext context) {
        initializeContext(context, null);
        applyDataOperations(context);
    }

    /**
     * Called when an initialization is needed, allowing the document to eg load resources / cache
     * them.
     *
     * @param context   the context
     * @param bitmapMap bitmap map
     */
    public void initializeContext(
            @NonNull RemoteContext context, @Nullable Map<Integer, Object> bitmapMap) {
        context.clearVariables();
        mRemoteComposeState.reset();
        mRemoteComposeState.setContext(context);
        mClickAreas.clear();
        mFocusManager.reset();
        mRemoteComposeState.setNextId(RemoteComposeState.START_ID);
        if (bitmapMap != null) {
            for (Integer i : bitmapMap.keySet()) {
                mRemoteComposeState.cacheData(i, bitmapMap.get(i));
            }
        }
        context.mDocument = this;
        context.mRemoteComposeState = mRemoteComposeState;
    }

    /** Apply operations in data mode. Used in the initialization phase. */
    public void applyDataOperations(@NonNull RemoteContext context) {
        // mark context to be in DATA mode, which will skip the painting ops.
        context.mMode = RemoteContext.ContextMode.DATA;
        mTimeVariables.updateTime(context);

        registerVariables(context, mOperations);
        applyOperations(context, mOperations);
        context.mMode = RemoteContext.ContextMode.UNSET;

        if (UPDATE_VARIABLES_BEFORE_LAYOUT) {
            mFirstPaint = true;
        }
    }

    // -------------------------------------- //
    // Document infos
    // -------------------------------------- //

    /**
     * Returns true if the document can be displayed given this version of the player
     *
     * @param playerMajorVersion the max major version supported by the player
     * @param playerMinorVersion the max minor version supported by the player
     * @param capabilities       a bitmask of capabilities the player supports (unused for now)
     */
    public boolean canBeDisplayed(
            int playerMajorVersion, int playerMinorVersion, long capabilities) {
        if (mVersion.major < playerMajorVersion) {
            return true;
        }
        if (mVersion.major > playerMajorVersion) {
            return false;
        }
        // same major version
        return mVersion.minor <= playerMinorVersion;
    }

    /**
     * Set the document version, following semantic versioning.
     *
     * @param majorVersion major version number, increased upon changes breaking the compatibility
     * @param minorVersion minor version number, increased when adding new features
     * @param patch        patch level, increased upon bugfixes
     */
    public void setVersion(int majorVersion, int minorVersion, int patch) {
        mVersion = new Version(majorVersion, minorVersion, patch);
    }

    // -------------------------------------- //
    // Click handling
    // -------------------------------------- //

    /**
     * Add a click area to the document, in root coordinates. We are not doing any specific sorting
     * through the declared areas on click detections, which means that the first one containing the
     * click coordinates will be the one reported; the order of addition of those click areas is
     * therefore meaningful.
     *
     * @param id                 the id of the area, which will be reported on click
     * @param contentDescription the content description (used for accessibility)
     * @param left               the left coordinate of the click area (in pixels)
     * @param top                the top coordinate of the click area (in pixels)
     * @param right              the right coordinate of the click area (in pixels)
     * @param bottom             the bottom coordinate of the click area (in pixels)
     * @param metadata           arbitrary metadata associated with the are, also reported on click
     */
    public void addClickArea(
            int id,
            @Nullable String contentDescription,
            float left,
            float top,
            float right,
            float bottom,
            @Nullable String metadata) {

        ClickAreaRepresentation car =
                new ClickAreaRepresentation(
                        id, contentDescription, left, top, right, bottom, metadata);

        mClickAreas.remove(car);
        mClickAreas.add(car);
    }

    /**
     * Called by commands to listen to touch events
     *
     * @param listener touch listener
     */
    public void addTouchListener(@NonNull TouchListener listener) {
        mTouchListeners.add(listener);
    }

    /**
     * Add an id action listener. This will get called when e.g. a click is detected on the document
     *
     * @param callback called when an action is executed, passing the id and metadata.
     */
    public void addIdActionListener(@NonNull IdActionCallback callback) {
        mIdActionListeners.add(callback);
    }

    /**
     * Returns the list of set click listeners
     *
     * @return set of click listeners
     */
    @NonNull
    public HashSet<IdActionCallback> getIdActionListeners() {
        return mIdActionListeners;
    }

    /**
     * Passing a click event to the document. This will possibly result in calling the click
     * listeners.
     *
     * @return true if the event was handled
     */
    public boolean onClick(@NonNull RemoteContext context, float x, float y) {
        if (context.isBasicDebug()) {
            System.out.println("[RC] Click at " + x + ", " + y);
        }
        boolean handled = false;
        for (ClickAreaRepresentation clickArea : mClickAreas) {
            if (clickArea.contains(x, y)) {
                warnClickListeners(clickArea);
                handled = true;
            }
        }
        if (mRootLayoutComponent != null) {
            if (mRootLayoutComponent.onClick(context, this, x, y)) {
                handled = true;
            }
        }
        return handled;
    }

    /**
     * Passing a long click event to the document.
     *
     * @return true if the event was handled
     */
    public boolean onLongPress(@NonNull RemoteContext context, float x, float y) {
        if (context.isBasicDebug()) {
            System.out.println("[RC] LongPress at " + x + ", " + y);
        }
        boolean handled = false;
        if (mRootLayoutComponent != null) {
            if (mRootLayoutComponent.onLongPress(context, this, x, y)) {
                handled = true;
            }
        }
        return handled;
    }

    /**
     * Passing a double click event to the document.
     *
     * @return true if the event was handled
     */
    public boolean onDoubleClick(@NonNull RemoteContext context, float x, float y) {
        if (context.isBasicDebug()) {
            System.out.println("[RC] DoubleClick at " + x + ", " + y);
        }
        boolean handled = false;
        if (mRootLayoutComponent != null) {
            if (mRootLayoutComponent.onDoubleClick(context, this, x, y)) {
                handled = true;
            }
        }
        return handled;
    }

    private int mClickReentrancyDepth = 0;
    private static final int MAX_CLICK_REENTRANCY_DEPTH = 128;

    /**
     * Programmatically trigger the click response for the given id
     *
     * @param context  the context
     * @param id       the click area id
     * @param metadata the metadata of the click event
     * @return true if handled
     */
    public boolean performClick(@NonNull RemoteContext context, int id, @NonNull String metadata) {
        if (mClickReentrancyDepth > MAX_CLICK_REENTRANCY_DEPTH) {
            throw new RuntimeException("Maximum click re-entrancy depth exceeded");
        }
        mClickReentrancyDepth++;
        try {
            if (context.isBasicDebug()) {
                System.out.println("[RC] performClick for " + id);
            }
            for (ClickAreaRepresentation clickArea : mClickAreas) {
                if (clickArea.mId == id) {
                    warnClickListeners(clickArea);
                    return true;
                }
            }

            notifyOfException(id, metadata);

            Component component = getComponent(id);
            if (component != null) {
                return component.onClick(context, this, -1, -1);
            }
            return false;
        } finally {
            mClickReentrancyDepth--;
        }
    }

    /**
     * trigger host Actions on exception. Exception handler should be registered in header
     *
     * @param id       id of the exception
     * @param metadata the exception string
     */
    public void notifyOfException(int id, @Nullable String metadata) {
        for (IdActionCallback listener : mIdActionListeners) {
            listener.onAction(id, metadata);
        }
    }

    /** Warn click listeners when a click area is activated */
    private void warnClickListeners(@NonNull ClickAreaRepresentation clickArea) {
        notifyOfException(clickArea.mId, clickArea.mMetadata);
    }

    /**
     * Returns true if the document has touch listeners
     *
     * @return true if the document needs to react to touch events
     */
    public boolean hasTouchListener() {
        boolean hasComponentsTouchListeners =
                mRootLayoutComponent != null && mRootLayoutComponent.getHasTouchListeners();
        return hasComponentsTouchListeners || !mTouchListeners.isEmpty();
    }

    /**
     * Returns true if the document declares vertical scrolling.
     *
     * <p>Checks the {@link Header#DOC_SCROLL} header property and the {@link RootContentBehavior}
     * scroll mode, then every {@link ScrollableComponent}, {@link ScrollModifierOperation} and
     * {@link ComponentModifiers} in the operations tree. The header property can only add vertical
     * scrolling: a document with a vertical scroll container returns true whatever it says.
     *
     * <p>Note: this is a structural check that ignores layout and visibility. It returns true even
     * if the scrollable content currently fits in its container, or is hidden.
     *
     * @return true if the document contains a vertical scroll container, or its header declares
     *     vertical scrolling
     */
    public boolean hasVerticalScroll() {
        if ((declaredScroll() & Header.SCROLL_VERTICAL) != 0) {
            return true;
        }
        if ((mContentScroll & RootContentBehavior.SCROLL_VERTICAL) != 0) {
            return true;
        }
        return hasVerticalScroll(mOperations);
    }

    private static boolean hasVerticalScroll(@Nullable List<Operation> operations) {
        if (operations == null) {
            return false;
        }
        for (Operation op : operations) {
            if (op instanceof ScrollableComponent
                    && ((ScrollableComponent) op).scrollDirection()
                            == ScrollableComponent.SCROLL_VERTICAL) {
                return true;
            }
            if (op instanceof ScrollModifierOperation
                    && ((ScrollModifierOperation) op).isVerticalScroll()) {
                return true;
            }
            if (op instanceof ScrollModifierOperation2
                    && ((ScrollModifierOperation2) op).isVerticalScroll()) {
                return true;
            }
            if (op instanceof ComponentModifiers
                    && ((ComponentModifiers) op).hasVerticalScroll()) {
                return true;
            }
            if (op instanceof Container && hasVerticalScroll(((Container) op).getList())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns true if the document declares horizontal scrolling.
     *
     * <p>Checks the {@link Header#DOC_SCROLL} header property and the {@link RootContentBehavior}
     * scroll mode, then every {@link ScrollableComponent}, {@link ScrollModifierOperation} and
     * {@link ComponentModifiers} in the operations tree. The header property can only add
     * horizontal scrolling: a document with a horizontal scroll container returns true whatever it
     * says.
     *
     * <p>Note: this is a structural check that ignores layout and visibility. It returns true even
     * if the scrollable content currently fits in its container, or is hidden.
     *
     * @return true if the document contains a horizontal scroll container, or its header declares
     *     horizontal scrolling
     */
    public boolean hasHorizontalScroll() {
        if ((declaredScroll() & Header.SCROLL_HORIZONTAL) != 0) {
            return true;
        }
        if ((mContentScroll & RootContentBehavior.SCROLL_HORIZONTAL) != 0) {
            return true;
        }
        return hasHorizontalScroll(mOperations);
    }

    private static boolean hasHorizontalScroll(@Nullable List<Operation> operations) {
        if (operations == null) {
            return false;
        }
        for (Operation op : operations) {
            if (op instanceof ScrollableComponent
                    && ((ScrollableComponent) op).scrollDirection()
                            == ScrollableComponent.SCROLL_HORIZONTAL) {
                return true;
            }
            if (op instanceof ScrollModifierOperation
                    && ((ScrollModifierOperation) op).isHorizontalScroll()) {
                return true;
            }
            if (op instanceof ScrollModifierOperation2
                    && ((ScrollModifierOperation2) op).isHorizontalScroll()) {
                return true;
            }
            if (op instanceof ComponentModifiers
                    && ((ComponentModifiers) op).hasHorizontalScroll()) {
                return true;
            }
            if (op instanceof Container && hasHorizontalScroll(((Container) op).getList())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the scroll directions declared by the {@link Header#DOC_SCROLL} header property, or 0
     * if there is none. The header is read when the document is loaded, so this doesn't need an
     * initialized context. A value that isn't an INT declares nothing.
     */
    private int declaredScroll() {
        Object value = mHeader == null ? null : mHeader.get(Header.DOC_SCROLL);
        return value instanceof Integer ? (Integer) value : 0;
    }

    /**
     * Returns true if there are active applied touch operations (e.g. scroll or drag).
     *
     * @return true if there are applied touch operations
     */
    public boolean hasAppliedTouchOperations() {
        return !mAppliedTouchOperations.isEmpty() || !mTouchListeners.isEmpty();
    }

    /**
     * Returns true if any active applied touch operation can consume horizontal drag.
     *
     * @return true if horizontal scrolling or drag is supported
     */
    public boolean canScrollHorizontally() {
        if (!mTouchListeners.isEmpty()) {
            return true;
        }
        for (Component component : mAppliedTouchOperations) {
            if (component.hasHorizontalScroll()) {
                return true;
            }
            if (!component.hasVerticalScroll()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns true if any active applied touch operation can consume vertical drag.
     *
     * @return true if vertical scrolling or drag is supported
     */
    public boolean canScrollVertically() {
        if (!mTouchListeners.isEmpty()) {
            return true;
        }
        for (Component component : mAppliedTouchOperations) {
            if (component.hasVerticalScroll()) {
                return true;
            }
            if (!component.hasHorizontalScroll()) {
                return true;
            }
        }
        return false;
    }

    // TODO support velocity estimate support, support regions

    /**
     * Support touch drag events on commands supporting touch
     *
     * @param context the context
     * @param x       position of touch
     * @param y       position of touch
     * @return true if handled
     */
    public boolean touchDrag(@NonNull RemoteContext context, float x, float y) {
        context.loadFloat(RemoteContext.ID_TOUCH_POS_X, x);
        context.loadFloat(RemoteContext.ID_TOUCH_POS_Y, y);
        for (TouchListener clickArea : mTouchListeners) {
            clickArea.touchDrag(context, x, y);
        }
        boolean handled = !mTouchListeners.isEmpty();
        if (mRootLayoutComponent != null) {
            for (Component component : mAppliedTouchOperations) {
                if (component.onTouchDrag(context, this, x, y, true)) {
                    handled = true;
                }
            }
        }
        if (handled) {
            mRepaintNext = 1;
        }
        return handled;
    }

    /**
     * Support touch down events on commands supporting touch
     *
     * @param context the context
     * @param x       position of touch
     * @param y       position of touch
     * @return true if handled
     */
    public boolean touchDown(@NonNull RemoteContext context, float x, float y) {
        context.loadFloat(RemoteContext.ID_TOUCH_POS_X, x);
        context.loadFloat(RemoteContext.ID_TOUCH_POS_Y, y);
        for (TouchListener clickArea : mTouchListeners) {
            clickArea.touchDown(context, x, y);
        }
        boolean handled = !mTouchListeners.isEmpty();
        if (mRootLayoutComponent != null) {
            if (mRootLayoutComponent.onTouchDown(context, this, x, y)) {
                handled = true;
            }
        }
        mRepaintNext = 1;
        return handled;
    }

    /**
     * Support touch up events on commands supporting touch
     *
     * @param context the context
     * @param x       position of touch
     * @param y       position of touch
     * @param dx      the x component of the drag vector
     * @param dy      the y component of the drag vector
     * @return true if handled
     */
    public boolean touchUp(@NonNull RemoteContext context, float x, float y, float dx, float dy) {
        context.loadFloat(RemoteContext.ID_TOUCH_POS_X, x);
        context.loadFloat(RemoteContext.ID_TOUCH_POS_Y, y);
        for (TouchListener clickArea : mTouchListeners) {
            clickArea.touchUp(context, x, y, dx, dy);
        }
        boolean handled = !mTouchListeners.isEmpty();
        if (mRootLayoutComponent != null) {
            for (Component component : mAppliedTouchOperations) {
                if (component.onTouchUp(context, this, x, y, dx, dy, true)) {
                    handled = true;
                }
            }
            mAppliedTouchOperations.clear();
        }
        mRepaintNext = 1;
        return handled;
    }

    /**
     * Support touch cancel events on commands supporting touch
     *
     * @param context the context
     * @param x       position of touch
     * @param y       position of touch
     * @param dx      the x component of the drag vector
     * @param dy      the y component of the drag vector
     * @return true if handled
     */
    public boolean touchCancel(
            @NonNull RemoteContext context, float x, float y, float dx, float dy) {
        if (mRootLayoutComponent != null) {
            boolean handled = false;
            for (Component component : mAppliedTouchOperations) {
                if (component.onTouchCancel(context, this, x, y, true)) {
                    handled = true;
                }
            }
            mAppliedTouchOperations.clear();
            mRepaintNext = 1;
            return handled;
        }
        mRepaintNext = 1;
        return false;
    }

    @NonNull
    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder();
        for (Operation op : mOperations) {
            builder.append(op.toString());
            builder.append("\n");
        }
        return builder.toString();
    }

    /**
     * Gets the names of all named colors.
     *
     * @return array of named colors or null
     */
    @Nullable
    public String[] getNamedColors() {
        return getNamedVariables(NamedVariable.COLOR_TYPE);
    }

    /** Gets all colors theme objects */
    @Nullable
    public ArrayList<ColorTheme> getThemedColors() {
        if (mThemeColors == null) {
            ArrayList<ColorTheme> newColors = new ArrayList<>();
            IntMap<String> strings = new IntMap<>();
            getColorThemes(mOperations, newColors, strings);
            mThemeColors = newColors;
        }
        return mThemeColors;
    }

    /** Gets all colors theme */
    private void getColorThemes(
            @NonNull ArrayList<Operation> ops,
            @NonNull List<ColorTheme> list,
            IntMap<String> strings) {
        for (Operation op : ops) {
            if (op instanceof ColorTheme) {
                ColorTheme colorTheme = (ColorTheme) op;
                String groupName = strings.get(colorTheme.mColorGroupId);
                if (groupName == null) {
                    groupName = getText(colorTheme.mColorGroupId);
                }
                colorTheme.mColorGroupName = groupName;
                list.add(colorTheme);
            } else if (op instanceof TextData) {
                strings.put(((TextData) op).mTextId, ((TextData) op).mText);
            } else if (op instanceof Container) {
                getColorThemes(((Container) op).getList(), list, strings);
            }
        }
    }

    /**
     * Gets the names of all named Variables.
     *
     * @return array of named variables or null
     */
    @NonNull
    public String[] getNamedVariables(int type) {
        ArrayList<String> ret = new ArrayList<>();
        getNamedVars(type, mOperations, ret);
        return ret.toArray(new String[0]);
    }

    private void getNamedVars(int type, ArrayList<Operation> ops, ArrayList<String> list) {
        for (Operation op : ops) {
            if (op instanceof NamedVariable) {
                NamedVariable n = (NamedVariable) op;
                if (n.mVarType == type) {
                    list.add(n.mVarName);
                }
            }
            if (op instanceof Container) {
                getNamedVars(type, ((Container) op).getList(), list);
            }
            if (op instanceof LayoutComponent) {
                CanvasOperations canvasOperations = ((LayoutComponent) op).getCanvasOperations();
                if (canvasOperations != null) {
                    getNamedVars(type, canvasOperations.getList(), list);
                }
            }
        }
    }

    // -------------------------------------- //
    // Painting
    // -------------------------------------- //

    private final float[] mScaleOutput = new float[2];
    private final float[] mTranslateOutput = new float[2];
    private int mRepaintNext = -1; // delay to next repaint -1 = don't 1 = asap
    private int mLastOpCount;

    /**
     * This is the number of ops used to calculate the last frame.
     *
     * @return number of ops
     */
    public int getOpsPerFrame() {
        return mLastOpCount;
    }

    /**
     * Returns > 0 if it needs to repaint
     *
     * @return 0 if needs to repaint
     */
    public int needsRepaint() {
        if (mRepaintNext == 0 && needsMeasure()) {
            return 1;
        }
        return mRepaintNext;
    }

    /** Returns true if the document needs to be measured */
    public boolean needsMeasure() {
        if (mRootLayoutComponent != null) {
            return mRootLayoutComponent.needsMeasure();
        }
        return false;
    }

    /**
     * Traverse the list of operations to update the variables. TODO: this should walk the
     * dependency tree instead
     *
     * @param context    the context
     * @param operations list of operations
     */
    public void updateVariables(
            @NonNull RemoteContext context, int theme, @NonNull List<Operation> operations) {
        for (int i = 0; i < operations.size(); i++) {
            Operation op = operations.get(i);
            if (op.isDirty() && op instanceof VariableSupport) {
                op.markNotDirty();
                ((VariableSupport) op).updateVariables(context);
                op.apply(context);
            }
            if (op instanceof Container) {
                updateVariables(context, theme, ((Container) op).getList());
            }
        }
    }

    /** Measure the document */
    public void measure(
            @NonNull RemoteContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight) {
        int h = getHeight();
        int w = getWidth();
        assignAllLayoutIndices();
        if (mRootLayoutComponent != null) {
            if (context.getPaintContext() != null) {
                context.getPaintContext().setMeasureVersion(mMeasureVersion);
            }
            context.mWidth = maxWidth;
            context.mHeight = maxHeight;

            boolean rootDirty =
                    mRootLayoutComponent.mNeedsMeasure
                            || needsRootMeasure(maxWidth, maxHeight, /* checkLastTarget= */ true);

            if (rootDirty) {
                mRootLayoutComponent.invalidateMeasure();
                mRootLayoutComponent.measure(context, minWidth, maxWidth, minHeight, maxHeight);
            } else {
                mRootLayoutComponent.performPartialLayoutPass(context);
            }

            if ((getHeight() != h || getWidth() != w) && mLayoutCallback != null) {
                mLayoutCallback.onRequestLayout();
            }
        }
    }

    private boolean needsRootMeasure(float width, float height, boolean checkLastTarget) {
        if (mRootLayoutComponent == null) {
            return false;
        }
        if (mMeasureVersion >= LayoutManager.COMPOSITIONAL_MEASURE) {
            if (checkLastTarget && mRootLayoutComponent.hasLastRootTargetSize()) {
                return width != mRootLayoutComponent.getLastRootTargetWidth()
                        || height != mRootLayoutComponent.getLastRootTargetHeight();
            }
            return width != mRootLayoutComponent.getLayoutWidth()
                    || height != mRootLayoutComponent.getLayoutHeight();
        }
        return width != mRootLayoutComponent.getWidth()
                || height != mRootLayoutComponent.getHeight();
    }

    /**
     * Paint the document
     *
     * @param context the provided PaintContext
     * @param theme   the theme we want to use for this document.
     */
    public void paint(@NonNull RemoteContext context, int theme) {
        if (theme != context.getPaintTheme() && mThemeColors != null) {
            for (ColorTheme themeColor : mThemeColors) {
                themeColor.setTheme(context, theme);
            }
            context.setPaintTheme(theme);
        }
        context.clearLastOpCount();
        assert context.getPaintContext() != null;
        context.getPaintContext().clearNeedsRepaint();
        context.getPaintContext().setMeasureVersion(mMeasureVersion);
        context.setTouchVersion(mTouchVersion);
        context.mMode = RemoteContext.ContextMode.UNSET;
        // current theme starts as UNSPECIFIED, until a Theme setter
        // operation gets executed and modify it.
        context.setTheme(Theme.UNSPECIFIED);

        context.mRemoteComposeState = mRemoteComposeState;
        context.mRemoteComposeState.setContext(context);

        // Load density after context.mRemoteComposeState is replaced, otherwise it won't be
        // available in the current context.mRemoteComposeState when expressions are evaluated.
        context.loadFloat(RemoteContext.ID_DENSITY, context.getDensity());

        if (UPDATE_VARIABLES_BEFORE_LAYOUT) {
            // Update any dirty variables
            if (mFirstPaint) {
                mFirstPaint = false;
            } else {
                updateVariables(context, theme, mOperations);
            }
        }

        // If we have a content sizing set, we are going to take the original document
        // dimension into account and apply scale+translate according to the RootContentBehavior
        // rules.
        if (mContentSizing == RootContentBehavior.SIZING_SCALE) {
            // we need to add canvas transforms ops here
            computeScale(context.mWidth, context.mHeight, mScaleOutput);
            float sw = mScaleOutput[0];
            float sh = mScaleOutput[1];
            computeTranslate(context.mWidth, context.mHeight, sw, sh, mTranslateOutput);
            context.getPaintContext().translate(mTranslateOutput[0], mTranslateOutput[1]);
            context.getPaintContext().scale(sw, sh);
        } else {
            // If not, we set the document width and height to be the current context width and
            // height.
            setWidth((int) context.mWidth);
            setHeight((int) context.mHeight);
            if (context.getFloat(RemoteContext.ID_WINDOW_WIDTH) != context.mWidth) {
                context.loadFloat(RemoteContext.ID_WINDOW_WIDTH, context.mWidth);
            }
            if (context.getFloat(RemoteContext.ID_WINDOW_HEIGHT) != context.mHeight) {
                context.loadFloat(RemoteContext.ID_WINDOW_HEIGHT, context.mHeight);
            }
        }
        mTimeVariables.updateTime(context);
        mRepaintNext = context.updateOps();

        // Ensure that variables that are dirty are updated before we do the layout pass
        for (Operation operation : mOperations) {
            if (operation.isDirty() && operation instanceof VariableSupport) {
                ((VariableSupport) operation).updateVariables(context);
                operation.apply(context);
            }
            if (operation == mRootLayoutComponent) {
                break;
            }
        }

        if (mRootLayoutComponent != null) {
            if (needsRootMeasure(context.mWidth, context.mHeight, /* checkLastTarget= */ false)) {
                mRootLayoutComponent.invalidateMeasure();
            }
            if (!mLayoutComputeOperations.isEmpty()) {
                int nbEvaluations = 0;
                int maxEvaluations = 2;
                boolean needsEvaluate = true;
                while (needsEvaluate && nbEvaluations < maxEvaluations) {
                    needsEvaluate = false;
                    for (LayoutCompute operation : mLayoutComputeOperations) {
                        if (operation.evaluateInLayout(context)) {
                            needsEvaluate = true;
                        }
                    }
                    nbEvaluations++;
                }
            }
            if (mRootLayoutComponent.needsMeasure()) {
                if (mUseFeaturePaintMeasure) {
                    mRootLayoutComponent.layout(context);
                } else {
                    if (mNeedsInitialMeasure || mLayoutCallback == null) {
                        mRootLayoutComponent.layout(context);
                        mNeedsInitialMeasure = false;
                    }
                    if (mLayoutCallback != null) {
                        mLayoutCallback.onRequestLayout();
                    }
                }
            }
            if (mRootLayoutComponent.needsBoundsAnimation()) {
                mRepaintNext = 1;
                mRootLayoutComponent.clearNeedsBoundsAnimation();
                mRootLayoutComponent.animatingBounds(context);
                if (mRootLayoutComponent.needsMeasure()) {
                    mRootLayoutComponent.layout(context);
                    if (mLayoutCallback != null) {
                        mLayoutCallback.onRequestLayout();
                    }
                }
            }
            if (DEBUG) {
                String hierarchy = mRootLayoutComponent.displayHierarchy();
                System.out.println(hierarchy);
            }
            if (mRootLayoutComponent.doesNeedsRepaint()) {
                mRepaintNext = 1;
            }
        }
        context.mMode = RemoteContext.ContextMode.PAINT;
        for (int i = 0; i < mOperations.size(); i++) {
            Operation op = mOperations.get(i);
            // operations will only be executed if no theme is set (ie UNSPECIFIED)
            // or the theme is equal as the one passed in argument to paint.
            boolean apply = true;
            if (theme != Theme.UNSPECIFIED) {
                int currentTheme = context.getTheme();
                apply =
                        currentTheme == theme
                                || currentTheme == Theme.UNSPECIFIED
                                || op instanceof Theme; // always apply a theme setter
            }
            if (apply) {
                boolean opIsDirty = op.isDirty();
                if (opIsDirty || op instanceof PaintOperation) {
                    if (opIsDirty && op instanceof VariableSupport) {
                        op.markNotDirty();
                        ((VariableSupport) op).updateVariables(context);
                    }
                    context.incrementOpCount();
                    op.apply(context);
                }
            }
        }
        context.getPaintContext().endFrame();
        if (context.getPaintContext().doesNeedsRepaint()
                || (mRootLayoutComponent != null
                && (mRootLayoutComponent.doesNeedsRepaint()
                || mRootLayoutComponent.needsBoundsAnimation()))) {
            mRepaintNext = 1;
        }
        context.mMode = RemoteContext.ContextMode.UNSET;
        if (DEBUG && mRootLayoutComponent != null) {
            System.out.println(mRootLayoutComponent.displayHierarchy());
        }
        mLastOpCount = context.getLastOpCount();
    }

    /**
     * Get an estimated number of operations executed in a paint
     *
     * @return number of operations
     */
    public int getNumberOfOps() {
        int count = mOperations.size();

        for (Operation mOperation : mOperations) {
            if (mOperation instanceof Container) {
                count += getChildOps((Container) mOperation);
            }
        }
        return count;
    }

    private int getChildOps(@NonNull Container base) {
        int count = base.getList().size();
        for (Operation operation : base.getList()) {
            if (operation instanceof Container) {
                int mult = 1;
                if (operation instanceof LoopOperation) {
                    mult = ((LoopOperation) operation).estimateIterations();
                }
                count += mult * getChildOps((Container) operation);
            }
        }
        return count;
    }

    // -------------------------------------- //
    // Stats

    // -------------------------------------- //
    public static class DocInfo {
        public int mNumberOfOps = 0;
        public int mNumberOfImages = 0;
        public int mSizeOfImages = 0;

        /**
         * Get the number of operations
         *
         * @return number of operations
         */
        public int getNumberOfOps() {
            return mNumberOfOps;
        }

        /**
         * Get the number of images
         *
         * @return number of images
         */
        public int getNumberOfImages() {
            return mNumberOfImages;
        }

        /**
         * Get the size of images
         *
         * @return size of images
         */
        public int getSizeOfImages() {
            return mSizeOfImages;
        }
    }

    /**
     * Returns the list of bitmap data operations
     *
     * @return array of bitmap data operations
     */
    public @NonNull BitmapData[] getBitmapDataSet() {
        ArrayList<BitmapData> ret = new ArrayList<>();
        getBitmapDataSet(mOperations, ret);
        return ret.toArray(new BitmapData[0]);
    }

    private void getBitmapDataSet(
            @NonNull ArrayList<Operation> operations, @NonNull ArrayList<BitmapData> ret) {
        for (Operation operation : operations) {
            if (operation instanceof BitmapData) {
                ret.add((BitmapData) operation);
            }
            if (operation instanceof Container) {
                getBitmapDataSet(((Container) operation).getList(), ret);
            }
        }
    }

    /**
     * Returns the size of the document
     *
     * @return size of the document
     */
    public @NonNull DocInfo getDocInfo() {
        DocInfo docInfo = new DocInfo();
        getDocInfo(mOperations, docInfo);
        return docInfo;
    }

    private void getDocInfo(@NonNull ArrayList<Operation> operations, @NonNull DocInfo docInfo) {
        int count = operations.size();
        docInfo.mNumberOfOps += count;
        for (Operation operation : operations) {
            if (operation instanceof Container) {
                getDocInfo(((Container) operation).getList(), docInfo);
            }
            if (operation instanceof BitmapData) {
                docInfo.mNumberOfImages++;
                BitmapData b = ((BitmapData) operation);
                docInfo.mSizeOfImages += b.getWidth() * b.getHeight();
            }
        }
    }

    /**
     * Returns a list of useful statistics for the runtime document
     *
     * @return array of strings representing some useful statistics
     */
    @NonNull
    public String[] getStats() {
        ArrayList<String> ret = new ArrayList<>();
        WireBuffer buffer = new WireBuffer();
        int count = mOperations.size();
        HashMap<String, int[]> map = new HashMap<>();
        for (Operation operation : mOperations) {
            Class<? extends Operation> c = operation.getClass();
            int[] values;
            if (map.containsKey(c.getSimpleName())) {
                values = map.get(c.getSimpleName());
            } else {
                values = new int[2];
                map.put(c.getSimpleName(), values);
            }

            values[0] += 1;
            values[1] += sizeOfComponent(operation, buffer);
            if (operation instanceof Container) {
                Container com = (Container) operation;
                count += addChildren(com, map, buffer);
            }
        }

        ret.add(0, "number of operations : " + count);

        for (String s : map.keySet()) {
            int[] v = map.get(s);
            ret.add(s + " : " + v[0] + ":" + v[1]);
        }
        return ret.toArray(new String[0]);
    }

    private int sizeOfComponent(@NonNull Operation com, @NonNull WireBuffer tmp) {
        tmp.reset(100);
        com.write(tmp);
        int size = tmp.getSize();
        tmp.reset(100);
        return size;
    }

    private int addChildren(
            @NonNull Container base, @NonNull HashMap<String, int[]> map, @NonNull WireBuffer tmp) {
        int count = base.getList().size();
        for (Operation mOperation : base.getList()) {
            Class<? extends Operation> c = mOperation.getClass();
            int[] values;
            if (map.containsKey(c.getSimpleName())) {
                values = map.get(c.getSimpleName());
            } else {
                values = new int[2];
                map.put(c.getSimpleName(), values);
            }
            values[0] += 1;
            values[1] += sizeOfComponent(mOperation, tmp);
            if (mOperation instanceof Container) {
                count += addChildren((Container) mOperation, map, tmp);
            }
        }
        return count;
    }

    /**
     * Returns a string representation of the operations, traversing the list of operations &
     * containers
     *
     * @return representation of operations
     */
    @NonNull
    public String toNestedString() {
        StringBuilder ret = new StringBuilder();
        for (Operation mOperation : mOperations) {
            ret.append(mOperation.toString());
            ret.append("\n");
            if (mOperation instanceof Container) {
                toNestedString((Container) mOperation, ret, "  ");
            }
        }
        return ret.toString();
    }

    private void toNestedString(
            @NonNull Container base, @NonNull StringBuilder ret, String indent) {
        for (Operation mOperation : base.getList()) {
            for (String line : mOperation.toString().split("\n")) {
                ret.append(indent);
                ret.append(line);
                ret.append("\n");
            }
            if (mOperation instanceof Container) {
                toNestedString((Container) mOperation, ret, indent + "  ");
            }
        }
    }

    @NonNull
    public List<Operation> getOperations() {
        return mOperations;
    }

    /** defines if a shader can be run */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface ShaderControl {
        /**
         * validate if a shader can run in the document
         *
         * @param shader the source of the shader
         * @return true if the shader is allowed to run
         */
        boolean isShaderValid(@NonNull String shader);
    }

    private @Nullable ShaderControl mShaderControl;

    /** Return the current {@link ShaderControl} callback, if one has been registered. */
    public @Nullable ShaderControl getShaderControl() {
        return mShaderControl;
    }

    /**
     * validate the shaders.
     *
     * @param context the remote context
     * @param ctl     the call back to allow evaluation of shaders
     */
    public void checkShaders(@NonNull RemoteContext context, @NonNull ShaderControl ctl) {
        mShaderControl = ctl;
        checkShaders(context, ctl, mOperations);
    }

    /**
     * Recursive private version that checks the shaders
     *
     * @param context    the remote context
     * @param ctl        the call back to allow evaluation of shaders
     * @param operations the operations to check
     */
    private void checkShaders(
            RemoteContext context, ShaderControl ctl, List<Operation> operations) {
        for (Operation op : operations) {
            if (op instanceof TextData) {
                if (op.isDirty()) {
                    op.markNotDirty();
                    op.apply(context);
                }
            }
            if (op instanceof RcDocLayout) {
                ((RcDocLayout) op).checkShaders(ctl);
            }
            if (op instanceof Container) {
                checkShaders(context, ctl, ((Container) op).getList());
            }
            if (op instanceof ShaderData) {
                ShaderData sd = (ShaderData) op;
                int id = sd.getShaderTextId();
                String str = context.getText(id);
                if (str != null) {
                    sd.enable(ctl.isShaderValid(str));
                    sd.apply(context);
                }
            }
        }
    }

    /**
     * Set if this is an update doc
     *
     * @param isUpdateDoc true if the doc represents update operations rather than a normal doc
     */
    public void setUpdateDoc(boolean isUpdateDoc) {
        mIsUpdateDoc = isUpdateDoc;
    }

    /**
     * @return if this is an update doc
     */
    public boolean isUpdateDoc() {
        return mIsUpdateDoc;
    }

    /** Returns {@code mFloatExpressions}. */
    public @NonNull HashMap<Integer, FloatExpression> getFloatExpressions() {
        return mFloatExpressions;
    }

    /** Updates the time variables for the document. */
    public void updateTime(@NonNull RemoteContext context) {
        mTimeVariables.updateTime(context);
    }
}
