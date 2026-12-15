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
package androidx.compose.remote.core.operations.layout;

import static androidx.compose.remote.core.operations.layout.PropertyBundleLookupOperation.SELF_COMPONENT_ID;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.PaintOperation;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.SerializableToString;
import androidx.compose.remote.core.TouchListener;
import androidx.compose.remote.core.VariableProvider;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.operations.BitmapData;
import androidx.compose.remote.core.operations.ComponentData;
import androidx.compose.remote.core.operations.ComponentValue;
import androidx.compose.remote.core.operations.ConditionalOperations;
import androidx.compose.remote.core.operations.TextData;
import androidx.compose.remote.core.operations.TouchExpression;
import androidx.compose.remote.core.operations.layout.animation.AnimateMeasure;
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec;
import androidx.compose.remote.core.operations.layout.animation.ComponentAnimation;
import androidx.compose.remote.core.operations.layout.managers.CollapsibleColumnLayout;
import androidx.compose.remote.core.operations.layout.managers.CollapsibleRowLayout;
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.layout.managers.StateLayout;
import androidx.compose.remote.core.operations.layout.managers.policies.MeasurePolicy;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool;
import androidx.compose.remote.core.operations.layout.measure.Measurable;
import androidx.compose.remote.core.operations.layout.measure.MeasurePass;
import androidx.compose.remote.core.operations.layout.modifiers.ComponentModifiers;
import androidx.compose.remote.core.operations.layout.modifiers.LayoutComputeOperation;
import androidx.compose.remote.core.operations.layout.modifiers.RunActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation2;
import androidx.compose.remote.core.operations.paint.PaintBundle;
import androidx.compose.remote.core.operations.utilities.StringSerializer;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.Serializable;
import androidx.compose.remote.core.serialize.SerializeTags;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Generic Component class */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class Component extends PaintOperation
        implements Container, Measurable, SerializableToString, Serializable, VariableProvider {

    private static final boolean DEBUG = false;

    protected int mComponentId = -1;
    protected float mX;
    protected float mY;
    protected float mWidth;
    protected float mHeight;
    @Nullable protected Component mParent;
    @Nullable protected RootLayoutComponent mRoot = null;
    @Nullable private StateLayout mSharedStateLayout = null;
    private Component @Nullable [] mSharedStateSlots = null;
    private byte mHasDynamicComputesCache = -1;
    private byte mHasChildWithComputedLayoutCache = -1;
    private byte mHasHorizontalMainFillCache = -1;
    private byte mHasVerticalMainFillCache = -1;
    protected int mAnimationId = -1;
    public int mVisibility = Visibility.VISIBLE;
    protected int mAncestorVisibility = Visibility.VISIBLE;
    public int mInternalLayoutIndex = -1; // index used by FlatMeasurePass
    public int mScheduledVisibility = Visibility.VISIBLE;
    @NonNull public ArrayList<Operation> mList = new ArrayList<>();
    public @Nullable PaintOperation
            mPreTranslate; // todo, can we initialize this here and make it NonNull?
    public boolean mNeedsMeasure = true;
    public boolean mNeedsRepaint = false;
    @Nullable public AnimateMeasure mAnimateMeasure;
    @Nullable public ComponentAnimation mComponentAnimation;
    private @Nullable ComponentAnimation mCachedComponentAnimation;
    @NonNull public AnimationSpec mAnimationSpec = AnimationSpec.DEFAULT;
    public boolean mFirstLayout = true;

    // Authoritative compositional layout snapshot (never mutated by animations).
    protected float mLayoutX = 0f;
    protected float mLayoutY = 0f;
    protected float mLayoutWidth = 0f;
    protected float mLayoutHeight = 0f;
    protected int mLayoutVisibility = Visibility.VISIBLE;
    protected boolean mLayoutSelfHidden = false;

    // Cached incoming measure constraints for Compose-style dynamic relayout boundaries.
    protected boolean mHasLastMeasureConstraints = false;
    protected float mLastMinW = 0f;
    protected float mLastMaxW = 0f;
    protected float mLastMinH = 0f;
    protected float mLastMaxH = 0f;
    protected float mLastViewportWidth = 0f;
    protected float mLastViewportHeight = 0f;

    /**
     * Returns true if either the compositional ({@link #mComponentAnimation}) or legacy ({@link
     * #mAnimateMeasure}) layout animation controller is currently attached to this component.
     */
    public boolean hasActiveAnimation() {
        return mComponentAnimation != null || mAnimateMeasure != null;
    }

    /** Returns the authoritative (un-animated) layout X under compositional measure. */
    public float getLayoutX() {
        return mLayoutX;
    }

    /** Returns the authoritative (un-animated) layout Y under compositional measure. */
    public float getLayoutY() {
        return mLayoutY;
    }

    /** Returns the authoritative (un-animated) layout width under compositional measure. */
    public float getLayoutWidth() {
        return mLayoutWidth;
    }

    /** Returns the authoritative (un-animated) layout height under compositional measure. */
    public float getLayoutHeight() {
        return mLayoutHeight;
    }

    /** Returns the authoritative (un-animated) layout visibility under compositional measure. */
    public int getLayoutVis() {
        return mLayoutVisibility;
    }

    /** Returns whether this container self-hid on the last compositional layout pass. */
    public boolean isLayoutSelfHidden() {
        return mLayoutSelfHidden;
    }

    /** Records the incoming measure constraints used to measure this component. */
    public void recordLastMeasureConstraints(
            float minW, float maxW, float minH, float maxH) {
        mLastMinW = minW;
        mLastMaxW = maxW;
        mLastMinH = minH;
        mLastMaxH = maxH;
        mHasLastMeasureConstraints = true;
    }

    /** Returns true when cached incoming measure constraints are available for dynamic relayout. */
    public boolean hasLastMeasureConstraints() {
        return mHasLastMeasureConstraints;
    }

    public float getLastMinW() {
        return mLastMinW;
    }

    public float getLastMaxW() {
        return mLastMaxW;
    }

    public float getLastMinH() {
        return mLastMinH;
    }

    /** Records the incoming scroll viewport dimensions active when measuring this component. */
    public void recordLastViewport(float viewportWidth, float viewportHeight) {
        mLastViewportWidth = viewportWidth;
        mLastViewportHeight = viewportHeight;
    }

    public float getLastViewportWidth() {
        return mLastViewportWidth;
    }

    public float getLastViewportHeight() {
        return mLastViewportHeight;
    }

    public float getLastMaxH() {
        return mLastMaxH;
    }
    /** Paint used by the visual-debug outlines only; allocated on first use. */
    @Nullable private PaintBundle mDebugPaint;

    /**
     * {@link ComponentValue} observers of this component's dimensions, {@code null} until the
     * first one is added (most components never get one).
     */
    @Nullable protected HashSet<ComponentValue> mComponentValues;

    @Nullable protected PropertyBundleModifierOperation mPropertyBundle;

    protected float mZIndex = 0f;

    private boolean mNeedsBoundsAnimation = false;

    /**
     * Returns the {@link PropertyBundleModifierOperation} attached to this component, or {@code
     * null} if none.
     */
    public @Nullable PropertyBundleModifierOperation getPropertyBundle() {
        return mPropertyBundle;
    }

    /**
     * Returns the {@link PropertyBundleModifierOperation} attached to this component. If the
     * document did not give this component one, an empty one is created and attached. A created
     * bundle is not one of the operations of this component, so it is not written with the
     * document.
     */
    public @NonNull PropertyBundleModifierOperation getOrCreatePropertyBundle() {
        PropertyBundleModifierOperation bundle = mPropertyBundle;
        if (bundle == null) {
            bundle = new PropertyBundleModifierOperation(0, 0, new int[0], new int[0]);
            mPropertyBundle = bundle;
        }
        return bundle;
    }

    /**
     * Attaches {@link PropertyBundleListenerOperation}s in {@code operations} to this component.
     *
     * <p>Walks operations belonging to this component: canvas operations, loops, conditionals,
     * impulses, run-action blocks, nested property listeners, and {@link CanvasContent} wrappers.
     * Descending into {@link ConditionalOperations} during {@code inflate()} registers listeners
     * unconditionally regardless of whether the conditional branch is active (matching DATA-pass
     * behavior). Does not descend into child {@link Component}s, modifier action containers (whose
     * children do not run {@link #apply}), or shared {@link
     * androidx.compose.remote.core.operations.ReferencedOperations} bodies.
     *
     * <p>Subclasses that only wrap a parent layout's operations ({@link LayoutComponentContent},
     * {@link CanvasContent}) override this to no-op so operations attach to the enclosing layout
     * instead.
     *
     * @param operations operations belonging to this component
     */
    protected void attachPropertyBundleOperations(@NonNull List<?> operations) {
        for (int i = 0; i < operations.size(); i++) {
            Object op = operations.get(i);
            if (op instanceof PropertyBundleListenerOperation) {
                ((PropertyBundleListenerOperation) op).attachToComponent(this);
            }
            if (op instanceof Component) {
                if (op instanceof CanvasContent) {
                    attachPropertyBundleOperations(((CanvasContent) op).mList);
                }
            } else if (holdsOperationsOfThisComponent(op)) {
                attachPropertyBundleOperations(((Container) op).getList());
            }
        }
    }

    private static boolean holdsOperationsOfThisComponent(@NonNull Object op) {
        if (!(op instanceof Container)) {
            return false;
        }
        return op instanceof CanvasOperations
                || op instanceof LoopOperation
                || op instanceof ConditionalOperations
                || op instanceof ImpulseOperation
                || op instanceof ImpulseProcess
                || op instanceof RunActionOperation
                || op instanceof PropertyBundleListenerOperation;
    }

    /** Mark the component as needing a bounds animation pass */
    public void markNeedsBoundsAnimation() {
        mNeedsBoundsAnimation = true;
        if (mParent != null && !mParent.mNeedsBoundsAnimation) {
            mParent.markNeedsBoundsAnimation();
        }
    }

    /** Clear the bounds animation pass flag */
    public void clearNeedsBoundsAnimation() {
        mNeedsBoundsAnimation = false;
    }

    /**
     * True if needs a bounds animation
     *
     * @return true if needs a bounds animation pass
     */
    public boolean needsBoundsAnimation() {
        return mNeedsBoundsAnimation;
    }

    public float getZIndex() {
        return mZIndex;
    }

    /**
     * Returns the evaluated z-index of this component (for compositional measure Frame-1 sorting
     * and hit-testing).
     */
    float getZIndex(@NonNull RemoteContext context) {
        return getZIndex();
    }

    @Override
    @NonNull
    public ArrayList<Operation> getList() {
        return mList;
    }

    /**
     * Returns true if this component has horizontal scroll enabled.
     *
     * @return true if horizontal scroll is enabled
     */
    public boolean hasHorizontalScroll() {
        for (Operation op : mList) {
            if (op instanceof ScrollModifierOperation) {
                if (((ScrollModifierOperation) op).isHorizontalScroll()) {
                    return true;
                }
            } else if (op instanceof ScrollModifierOperation2) {
                if (((ScrollModifierOperation2) op).isHorizontalScroll()) {
                    return true;
                }
            } else if (op instanceof ComponentModifiers) {
                if (((ComponentModifiers) op).hasHorizontalScroll()) {
                    return true;
                }
            } else if (op instanceof Component) {
                if (((Component) op).hasHorizontalScroll()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns true if this component has vertical scroll enabled.
     *
     * @return true if vertical scroll is enabled
     */
    public boolean hasVerticalScroll() {
        for (Operation op : mList) {
            if (op instanceof ScrollModifierOperation) {
                if (((ScrollModifierOperation) op).isVerticalScroll()) {
                    return true;
                }
            } else if (op instanceof ScrollModifierOperation2) {
                if (((ScrollModifierOperation2) op).isVerticalScroll()) {
                    return true;
                }
            } else if (op instanceof ComponentModifiers) {
                if (((ComponentModifiers) op).hasVerticalScroll()) {
                    return true;
                }
            } else if (op instanceof Component) {
                if (((Component) op).hasVerticalScroll()) {
                    return true;
                }
            }
        }
        return false;
    }

    public float getX() {
        return mX;
    }

    public float getY() {
        return mY;
    }

    public float getWidth() {
        return mWidth;
    }

    public float getHeight() {
        return mHeight;
    }

    public int getComponentId() {
        return mComponentId;
    }

    public int getAnimationId() {
        return mAnimationId;
    }

    @Nullable
    public Component getParent() {
        return mParent;
    }

    public void setX(float value) {
        mX = value;
    }

    public void setY(float value) {
        mY = value;
    }

    public void setWidth(float value) {
        mWidth = value;
    }

    public void setHeight(float value) {
        mHeight = value;
    }

    @Override
    public void apply(@NonNull RemoteContext context) {
        for (Operation op : mList) {
            if (op instanceof VariableSupport && op.isDirty()) {
                op.markNotDirty();
                ((VariableSupport) op).updateVariables(context);
            }
        }
        super.apply(context);
    }

    /**
     * Utility function to update variables referencing this component dimensions
     *
     * @param context the current context
     */
    protected void updateComponentValues(
            @NonNull RemoteContext context, float width, float height) {
        if (mComponentValues == null || mComponentValues.isEmpty()) {
            return;
        }
        if (DEBUG) {
            System.out.println(
                    "UPDATE COMPONENT VALUES ("
                            + mComponentValues.size()
                            + ") FOR "
                            + mComponentId);
        }
        for (ComponentValue v : mComponentValues) {
            if (context.getMode() == RemoteContext.ContextMode.DATA) {
                context.loadFloat(v.getValueId(), 1f);
            } else {
                switch (v.getType()) {
                    case ComponentValue.WIDTH:
                        context.loadFloat(v.getValueId(), width);
                        if (DEBUG) {
                            System.out.println(
                                    "Updating WIDTH("
                                            + v.getValueId()
                                            + ") for "
                                            + mComponentId
                                            + " to "
                                            + width);
                        }
                        break;
                    case ComponentValue.HEIGHT:
                        context.loadFloat(v.getValueId(), height);
                        if (DEBUG) {
                            System.out.println(
                                    "Updating HEIGHT("
                                            + v.getValueId()
                                            + ") for "
                                            + mComponentId
                                            + " to "
                                            + height);
                        }
                        break;
                    case ComponentValue.POS_X:
                        context.loadFloat(v.getValueId(), mX);
                        break;
                    case ComponentValue.POS_Y:
                        context.loadFloat(v.getValueId(), mY);
                        break;
                    case ComponentValue.POS_ROOT_X:
                        mLocation[0] = 0f;
                        mLocation[1] = 0f;
                        getLocationInWindow(context, mLocation);
                        context.loadFloat(v.getValueId(), mLocation[0]);
                        break;
                    case ComponentValue.POS_ROOT_Y:
                        mLocation[0] = 0f;
                        mLocation[1] = 0f;
                        getLocationInWindow(context, mLocation);
                        context.loadFloat(v.getValueId(), mLocation[1]);
                        break;
                    case ComponentValue.CONTENT_WIDTH:
                        float contentWidth = width;
                        if (this instanceof LayoutComponent) {
                            LayoutComponent layoutComponent = (LayoutComponent) this;
                            if (layoutComponent.mHorizontalScrollDelegate != null) {
                                contentWidth =
                                        layoutComponent.mHorizontalScrollDelegate.contentWidth();
                            }
                        }
                        context.loadFloat(v.getValueId(), contentWidth);
                        break;
                    case ComponentValue.CONTENT_HEIGHT:
                        float contentHeight = height;
                        if (this instanceof LayoutComponent) {
                            LayoutComponent layoutComponent = (LayoutComponent) this;
                            if (layoutComponent.mVerticalScrollDelegate != null) {
                                contentHeight =
                                        layoutComponent.mVerticalScrollDelegate.contentHeight();
                            }
                        }
                        context.loadFloat(v.getValueId(), contentHeight);
                        break;
                }
            }
        }
    }

    public void setComponentId(int id) {
        mComponentId = id;
    }

    public void setAnimationId(int id) {
        mAnimationId = id;
    }

    @Override
    public int getId() {
        return mComponentId;
    }

    @Override
    public void setId(int id) {
        mComponentId = id;
    }

    public Component(
            @Nullable Component parent,
            int componentId,
            int animationId,
            float x,
            float y,
            float width,
            float height) {
        this.mComponentId = componentId;
        this.mX = x;
        this.mY = y;
        this.mWidth = width;
        this.mHeight = height;
        this.mParent = parent;
        if (parent != null) {
            this.mAncestorVisibility = parent.computeEffectiveVisibility();
        }
        if (parent instanceof RootLayoutComponent) {
            this.mRoot = (RootLayoutComponent) parent;
        } else if (parent != null && parent.mRoot != null) {
            this.mRoot = parent.mRoot;
        }
        this.mAnimationId = animationId;
    }

    public Component(
            int componentId,
            float x,
            float y,
            float width,
            float height,
            @Nullable Component parent) {
        this(parent, componentId, -1, x, y, width, height);
    }

    public Component(@NonNull Component component) {
        this(
                component.mParent,
                component.mComponentId,
                component.mAnimationId,
                component.mX,
                component.mY,
                component.mWidth,
                component.mHeight);
        mList.addAll(component.mList);
        finalizeCreation();
    }

    /** Callback on component creation TODO: replace with inflate() */
    public void finalizeCreation() {
        for (Operation op : mList) {
            if (op instanceof Component) {
                ((Component) op).setParent(this);
            }
            if (op instanceof AnimationSpec) {
                mAnimationSpec = (AnimationSpec) op;
                mAnimationId = mAnimationSpec.getAnimationId();
            }
        }
    }

    @Override
    public boolean needsMeasure() {
        return mNeedsMeasure;
    }

    public void setParent(@Nullable Component parent) {
        mParent = parent;
        clearCachedAncestors();
        syncAncestorVisibilityFromParent();
    }

    private void clearCachedAncestors() {
        mRoot = null;
        for (int i = 0; i < mList.size(); i++) {
            Operation op = mList.get(i);
            if (op instanceof Component) {
                Component child = (Component) op;
                if (child.mRoot != null) {
                    child.clearCachedAncestors();
                }
            }
        }
    }

    /**
     * Associates this component with its enclosing {@link StateLayout} shared-element slot array
     * so visibility and paint checks avoid upward tree walks and map lookups.
     */
    public void setSharedStateLayout(
            @Nullable StateLayout stateLayout, Component @Nullable [] slots) {
        mSharedStateLayout = stateLayout;
        mSharedStateSlots = slots;
    }

    /** Returns the shared-element slot array stamped by {@link StateLayout}, or {@code null}. */
    public Component @Nullable [] getSharedStateSlots() {
        return mSharedStateSlots;
    }

    /** Caches structural flags computed once for the fixed inflated component tree. */
    void cacheFixedTreeFlags(boolean hasDynamicComputes, boolean hasChildWithComputedLayout) {
        mHasDynamicComputesCache = hasDynamicComputes ? (byte) 1 : (byte) 0;
        mHasChildWithComputedLayoutCache = hasChildWithComputedLayout ? (byte) 1 : (byte) 0;
    }

    /**
     * This traverses the component tree and make sure to update variables referencing the component
     * dimensions as needed.
     *
     * @param context the current context
     */
    public void updateVariables(@NonNull RemoteContext context) {
        Component prev = context.mLastComponent;
        context.mLastComponent = this;

        if (hasComponentValues()) {
            updateComponentValues(context, mWidth, mHeight);
        }
        context.mLastComponent = prev;
    }

    /** Add a component value to the component */
    public void addComponentValue(@NonNull ComponentValue v) {
        if (mComponentValues == null) {
            mComponentValues = new HashSet<>();
        }
        mComponentValues.add(v);
    }

    /** Returns true if any {@link ComponentValue} observers are attached to this component. */
    public boolean hasComponentValues() {
        return mComponentValues != null && !mComponentValues.isEmpty();
    }

    /**
     * Returns the min intrinsic width of the layout
     *
     * @return the width in pixels
     */
    public float minIntrinsicWidth(@NonNull RemoteContext context) {
        return getWidth();
    }

    /**
     * Returns the max intrinsic width of the layout
     *
     * @return the width in pixels
     */
    public float maxIntrinsicWidth(@NonNull RemoteContext context) {
        return getWidth();
    }

    /**
     * Returns the min intrinsic height of the layout
     *
     * @return the height in pixels
     */
    public float minIntrinsicHeight(@NonNull RemoteContext context) {
        return getHeight();
    }

    /**
     * Returns the max intrinsic height of the layout
     *
     * @return the height in pixels
     */
    public float maxIntrinsicHeight(@NonNull RemoteContext context) {
        return getHeight();
    }

    /**
     * This function is called after a component is created, with its mList initialized. This let
     * the component a chance to do some post-initialization work on its children ops.
     */
    public void inflate() {
        mPropertyBundle = null;
        for (Operation op : mList) {
            if (op instanceof TouchListener) {
                // Make sure to set the component of a touch expression that belongs to us!
                TouchListener touchListener = (TouchListener) op;
                touchListener.setComponent(this);
            }
            if (op instanceof PropertyBundleModifierOperation) {
                mPropertyBundle = (PropertyBundleModifierOperation) op;
            }
            if (op instanceof PropertyBundleLookupOperation) {
                PropertyBundleLookupOperation lookupOp = (PropertyBundleLookupOperation) op;
                if (lookupOp.getComponentId() == SELF_COMPONENT_ID) {
                    lookupOp.setComponentId(getComponentId());
                }
            }
        }
        attachPropertyBundleOperations(mList);
    }

    /** Returns {@code mAnimationSpec}. */
    public @NonNull AnimationSpec getAnimationSpec() {
        return mAnimationSpec;
    }

    protected void setAnimationSpec(@NonNull AnimationSpec animationSpec) {
        mAnimationSpec = animationSpec;
    }

    /** If the component contains variables beside mList, make sure to register them here */
    public void registerVariables(@NonNull RemoteContext context) {
        // Nothing here
    }

    /**
     * Returns the value for the given alignment line
     *
     * @param line type of line
     */
    public float getAlignValue(@NonNull PaintContext context, float line) {
        return 0f;
    }

    /** Returns true if the component contains computed modifiers */
    public boolean hasComputedLayout() {
        return false;
    }

    /** Returns true if any child component contains computed layout modifiers */
    public boolean hasChildWithComputedLayout() {
        if (mHasChildWithComputedLayoutCache != -1) {
            return mHasChildWithComputedLayoutCache == 1;
        }
        for (int i = 0; i < mList.size(); i++) {
            Operation op = mList.get(i);
            if (op instanceof Component) {
                Component child = (Component) op;
                if (child.hasComputedLayout() || child.hasChildWithComputedLayout()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Apply computed modifiers */
    public boolean applyComputedLayout(
            int type,
            @NonNull PaintContext context,
            @NonNull ComponentMeasure m,
            @NonNull ComponentMeasure parent) {
        // nothing here
        return false;
    }

    public static class Visibility {

        public static final int GONE = 0;
        public static final int VISIBLE = 1;
        public static final int INVISIBLE = 2;
        public static final int OVERRIDE_GONE = 16;
        public static final int OVERRIDE_VISIBLE = 32;
        public static final int OVERRIDE_INVISIBLE = 64;
        public static final int CLEAR_OVERRIDE = 128;

        private Visibility() {}

        /** Returns a string representation of the field */
        public static @NonNull String toString(int value) {
            switch (value) {
                case GONE:
                    return "GONE";
                case VISIBLE:
                    return "VISIBLE";
                case INVISIBLE:
                    return "INVISIBLE";
            }
            if ((value >> 4) > 0) {
                if ((value & OVERRIDE_GONE) == OVERRIDE_GONE) {
                    return "OVERRIDE_GONE";
                }
                if ((value & OVERRIDE_VISIBLE) == OVERRIDE_VISIBLE) {
                    return "OVERRIDE_VISIBLE";
                }
                if ((value & OVERRIDE_INVISIBLE) == OVERRIDE_INVISIBLE) {
                    return "OVERRIDE_INVISIBLE";
                }
            }
            return "" + value;
        }

        /** Returns true if gone */
        public static boolean isGone(int value) {
            if ((value >> 4) > 0) {
                return (value & OVERRIDE_GONE) == OVERRIDE_GONE;
            }
            return value == GONE;
        }

        /** Returns true if visible */
        public static boolean isVisible(int value) {
            if ((value >> 4) > 0) {
                return (value & OVERRIDE_VISIBLE) == OVERRIDE_VISIBLE;
            }
            return value == VISIBLE;
        }

        /** Returns true if invisible */
        public static boolean isInvisible(int value) {
            if ((value >> 4) > 0) {
                return (value & OVERRIDE_INVISIBLE) == OVERRIDE_INVISIBLE;
            }
            return value == INVISIBLE;
        }

        /** Returns true if the field has an override */
        public static boolean hasOverride(int value) {
            return (value >> 4) > 0;
        }

        /** Clear the override values */
        public static int clearOverride(int value) {
            return value & 15;
        }

        /** Add an override value */
        public static int add(int value, int visibility) {
            int base = value & 15;
            int override = visibility & ~15;
            if ((override & CLEAR_OVERRIDE) == CLEAR_OVERRIDE) {
                return base;
            }
            return base | override;
        }

        /**
         * Combines two visibility values under the semilattice
         * {@code VISIBLE < INVISIBLE < GONE}.
         */
        public static int combine(int parentVisibility, int childVisibility) {
            if (isGone(parentVisibility) || isGone(childVisibility)) {
                return GONE;
            }
            if (isInvisible(parentVisibility) || isInvisible(childVisibility)) {
                return INVISIBLE;
            }
            return VISIBLE;
        }
    }

    /**
     * Returns this component's effective visibility combined with its ancestors under the
     * semilattice {@code VISIBLE < INVISIBLE < GONE}.
     */
    private int computeEffectiveVisibility() {
        return Visibility.combine(mAncestorVisibility, mVisibility);
    }

    /**
     * Updates this component's active visibility and propagates effective visibility to
     * descendants if the combined state changed.
     */
    public void setCurrentVisibility(int visibility) {
        int oldEffective = computeEffectiveVisibility();
        mVisibility = visibility;
        int newEffective = computeEffectiveVisibility();
        if (newEffective != oldEffective) {
            propagateAncestorVisibilityToChildren(newEffective);
        }
    }

    /** Syncs cached ancestor visibility from the effective visibility parent. */
    public void syncAncestorVisibilityFromParent() {
        Component visibilityParent = getEffectiveVisibilityParent();
        int nextAncestor =
                visibilityParent != null
                        ? visibilityParent.computeEffectiveVisibility()
                        : Visibility.VISIBLE;
        if (nextAncestor != mAncestorVisibility) {
            int oldEffective = computeEffectiveVisibility();
            mAncestorVisibility = nextAncestor;
            int newEffective = computeEffectiveVisibility();
            if (newEffective != oldEffective) {
                propagateAncestorVisibilityToChildren(newEffective);
            }
        }
    }

    /**
     * Updates this component's cached ancestor visibility when notified by {@code source}, and
     * propagates further down if this component's effective visibility changed.
     */
    public void updateAncestorVisibility(
            int parentEffectiveVisibility, @NonNull Component source) {
        if (getEffectiveVisibilityParent() != source) {
            return;
        }
        if (mAncestorVisibility == parentEffectiveVisibility) {
            return;
        }
        int oldEffective = computeEffectiveVisibility();
        mAncestorVisibility = parentEffectiveVisibility;
        int newEffective = computeEffectiveVisibility();
        if (newEffective != oldEffective) {
            propagateAncestorVisibilityToChildren(newEffective);
        }
    }

    /** Propagates this component's effective visibility to direct child components. */
    protected void propagateAncestorVisibilityToChildren(int effectiveVisibility) {
        for (int i = 0; i < mList.size(); i++) {
            Operation op = mList.get(i);
            if (op instanceof Component) {
                ((Component) op).updateAncestorVisibility(effectiveVisibility, this);
            }
        }
    }

    /** Returns true if the component is visible */
    public boolean isVisible() {
        return Visibility.isVisible(mVisibility) && Visibility.isVisible(mAncestorVisibility);
    }

    /** Returns the cached top-level {@link RootLayoutComponent}, or {@code null} if detached. */
    public @Nullable RootLayoutComponent getRootOrNull() {
        if (this instanceof RootLayoutComponent) {
            return (RootLayoutComponent) this;
        }
        if (mRoot != null) {
            return mRoot;
        }
        Component current = mParent;
        while (current != null) {
            if (current instanceof RootLayoutComponent) {
                mRoot = (RootLayoutComponent) current;
                return mRoot;
            }
            if (current.mRoot != null) {
                mRoot = current.mRoot;
                return mRoot;
            }
            current = current.mParent;
        }
        return null;
    }

    /** Returns true if this component belongs to a document using compositional measure. */
    public boolean isCompositionalMeasure() {
        RootLayoutComponent root = getRootOrNull();
        return root != null && LayoutManager.isCompositionalMeasure(root.getDocument());
    }

    private @Nullable Component getEffectiveVisibilityParent() {
        if (mSharedStateLayout != null && mSharedStateSlots != null) {
            int index = mSharedStateLayout.measuredLayoutIndex;
            if (index >= 0
                    && index < mSharedStateSlots.length
                    && mSharedStateSlots[index] != null) {
                return mSharedStateLayout;
            }
        }
        return mParent;
    }

    /** Returns true if the component is gone */
    public boolean isGone() {
        return Visibility.isGone(mVisibility) || Visibility.isGone(mAncestorVisibility);
    }

    /** Returns true if the component is invisible */
    public boolean isInvisible() {
        return !isGone()
                && (Visibility.isInvisible(mVisibility)
                        || Visibility.isInvisible(mAncestorVisibility));
    }

    /**
     * Returns true if this component is currently holding its pre-change layout space while
     * playing a BEFORE visibility animation.
     */
    public boolean isHoldingLayoutForBeforeAnimation(@Nullable RemoteContext context) {
        if (mFirstLayout
                || context == null
                || !context.isAnimationEnabled()
                || !mAnimationSpec.isAnimationEnabled()) {
            return false;
        }
        if (mVisibility != mScheduledVisibility) {
            if (Visibility.isVisible(mVisibility)
                    && (Visibility.isGone(mScheduledVisibility)
                            || Visibility.isInvisible(mScheduledVisibility))) {
                return mAnimationSpec.getExitSequence() == AnimationSpec.SEQUENCE.BEFORE;
            }
            boolean compositional =
                    context.getDocument() != null
                            ? LayoutManager.isCompositionalMeasure(context.getDocument())
                            : isCompositionalMeasure();
            if (compositional
                    && Visibility.isInvisible(mVisibility)
                    && Visibility.isVisible(mScheduledVisibility)) {
                return mAnimationSpec.getEnterSequence() == AnimationSpec.SEQUENCE.BEFORE;
            }
        }
        return false;
    }

    /**
     * Returns the effective visibility to use during measure passes.
     */
    public int getMeasureVisibility(@Nullable RemoteContext context) {
        if (isHoldingLayoutForBeforeAnimation(context)) {
            return mVisibility;
        }
        return mScheduledVisibility;
    }

    /**
     * Set the visibility of the component
     *
     * @param visibility can be VISIBLE, INVISIBLE or GONE
     */
    public void setVisibility(int visibility) {
        int baseVisibility = Visibility.clearOverride(visibility);
        int currentBaseScheduled = Visibility.clearOverride(mScheduledVisibility);
        mScheduledVisibility = baseVisibility;
        if (baseVisibility != currentBaseScheduled) {
            invalidateMeasure();
            if (mParent != null) {
                mParent.invalidateMeasure();
            }
        }
    }

    @Override
    public boolean suitableForTransition(@NonNull Operation o) {
        if (!(o instanceof Component)) {
            return false;
        }
        if (mList.size() != ((Component) o).mList.size()) {
            return false;
        }
        for (int i = 0; i < mList.size(); i++) {
            Operation o1 = mList.get(i);
            Operation o2 = ((Component) o).mList.get(i);
            if (o1 instanceof Component && o2 instanceof Component) {
                if (!((Component) o1).suitableForTransition(o2)) {
                    return false;
                }
            }
            if (o1 instanceof PaintOperation && !((PaintOperation) o1).suitableForTransition(o2)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void measure(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure) {
        ComponentMeasure m = measure.get(this);
        boolean useLayout = !mFirstLayout && LayoutManager.isCompositionalMeasure(context);
        m.setW(useLayout ? mLayoutWidth : mWidth);
        m.setH(useLayout ? mLayoutHeight : mHeight);
    }

    /** Returns true if the component has dynamic position computed modifiers. */
    public boolean hasDynamicPosition() {
        for (Operation op : mList) {
            if (op instanceof LayoutComputeOperation) {
                if (((LayoutComputeOperation) op).getType()
                        == LayoutComputeOperation.TYPE_POSITION) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Returns true if the component has dynamic size computed modifiers. */
    public boolean hasDynamicSize() {
        for (Operation op : mList) {
            if (op instanceof LayoutComputeOperation) {
                if (((LayoutComputeOperation) op).getType()
                        == LayoutComputeOperation.TYPE_MEASURE) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Apply the measurement to the component.
     *
     * @param m the ComponentMeasure to apply
     */
    public void applyMeasure(@NonNull ComponentMeasure m) {
        mX = m.getX();
        mY = m.getY();
        mWidth = m.getW();
        mHeight = m.getH();
        syncAncestorVisibilityFromParent();
        setCurrentVisibility(m.getVisibility());
    }

    @Override
    public void layout(@NonNull RemoteContext context, @NonNull MeasurePass measure) {
        LayoutManager.getMeasurePolicy(context).applyLayout(this, context, measure);
    }

    /** Legacy (pre-v5) layout application invoked by default {@link MeasurePolicy#applyLayout}. */
    public void applyLegacyLayout(@NonNull RemoteContext context, @NonNull MeasurePass measure) {
        ComponentMeasure m = measure.get(this);
        int targetVisibility =
                isHoldingLayoutForBeforeAnimation(context)
                        ? mScheduledVisibility
                        : m.getVisibility();
        if (!mFirstLayout
                && context.isAnimationEnabled()
                && mAnimationSpec.isAnimationEnabled()
                && m.getAllowsAnimation()
                && !(this instanceof LayoutComponentContent)
                && !(Visibility.isGone(mVisibility) && Visibility.isGone(targetVisibility))) {
            if (mAnimateMeasure == null) {
                ComponentMeasurePool pool = context.getComponentMeasurePool();
                ComponentMeasure origin =
                        pool.obtain(mComponentId, mX, mY, mWidth, mHeight, mVisibility);
                ComponentMeasure target =
                        pool.obtain(
                                mComponentId,
                                m.getX(),
                                m.getY(),
                                m.getW(),
                                m.getH(),
                                targetVisibility);
                if (!target.same(origin)) {
                    mAnimateMeasure =
                            new AnimateMeasure(
                                    context.currentTime,
                                    this,
                                    origin,
                                    target,
                                    mAnimationSpec.getMotionDuration(),
                                    mAnimationSpec.getVisibilityDuration(),
                                    mAnimationSpec.getEnterAnimation(),
                                    mAnimationSpec.getExitAnimation(),
                                    mAnimationSpec.getMotionEasingType(),
                                    mAnimationSpec.getVisibilityEasingType(),
                                    mAnimationSpec.getEnterFunctionId(),
                                    mAnimationSpec.getExitFunctionId(),
                                    mAnimationSpec.getEnterSequence(),
                                    mAnimationSpec.getExitSequence());
                } else {
                    pool.recycle(origin);
                    pool.recycle(target);
                }
            } else {
                int savedVis = m.getVisibility();
                m.setVisibility(targetVisibility);
                mAnimateMeasure.updateTarget(context, m, context.currentTime);
                m.setVisibility(savedVis);
            }
        }
        if (mAnimateMeasure == null) {
            applyMeasure(m);
            updateComponentValues(context, mWidth, mHeight);
            if (mParent != null) {
                clearNeedsBoundsAnimation();
            }
        } else {
            mAnimateMeasure.apply(context);
            updateComponentValues(context, mWidth, mHeight);
            markNeedsBoundsAnimation();
        }
        mFirstLayout = false;
    }

    private @NonNull ComponentAnimation obtainComponentAnimation() {
        if (mCachedComponentAnimation != null) {
            ComponentAnimation animation = mCachedComponentAnimation;
            mCachedComponentAnimation = null;
            animation.resetFromComponent(this);
            return animation;
        }
        return new ComponentAnimation(this);
    }

    private void recycleComponentAnimation() {
        if (mComponentAnimation != null) {
            mCachedComponentAnimation = mComponentAnimation;
            mComponentAnimation = null;
        }
    }

    /**
     * Seeds this component's compositional layout/presented origin from {@code source}'s current
     * presented bounds at {@code nowMs} before a cross-state transition (e.g. {@code StateLayout}
     * switching from an active state's component to a counterpart in a newly selected state).
     *
     * <p>Clears any stale animation track on {@code this} and clears {@link #mFirstLayout} so the
     * upcoming {@link #applyCompositionalLayout} animates smoothly from {@code source}'s live
     * position and size instead of from uninitialized {@code (0, 0, 0, 0)} coordinates.
     */
    public void seedCompositionalTransitionOrigin(@NonNull Component source, long nowMs) {
        float srcX;
        float srcY;
        float srcW;
        float srcH;
        if (source.mComponentAnimation != null) {
            source.mComponentAnimation.evaluate(nowMs);
            srcX = source.mComponentAnimation.getPresentedX();
            srcY = source.mComponentAnimation.getPresentedY();
            srcW = source.mComponentAnimation.getPresentedW();
            srcH = source.mComponentAnimation.getPresentedH();
        } else {
            srcX = source.mLayoutX;
            srcY = source.mLayoutY;
            srcW = source.mLayoutWidth;
            srcH = source.mLayoutHeight;
        }
        int srcVis = source.mLayoutVisibility;
        recycleComponentAnimation();
        mFirstLayout = false;
        mLayoutX = srcX;
        mLayoutY = srcY;
        mLayoutWidth = srcW;
        mLayoutHeight = srcH;
        mLayoutVisibility = srcVis;
        mX = srcX;
        mY = srcY;
        mWidth = srcW;
        mHeight = srcH;
    }

    private void snapToAuthoritativeLayout(
            @NonNull RemoteContext context, boolean triggerLayout, boolean syncDecorators) {
        recycleComponentAnimation();
        mX = mLayoutX;
        mY = mLayoutY;
        mWidth = mLayoutWidth;
        mHeight = mLayoutHeight;
        setCurrentVisibility(mLayoutVisibility);
        updateComponentValues(context, mWidth, mHeight);
        if (syncDecorators) {
            syncDecoratorsCompositional(context);
        }
        if (mParent != null) {
            clearNeedsBoundsAnimation();
        }
        if (triggerLayout) {
            invalidateMeasure();
            if (mParent != null) {
                mParent.invalidateMeasure();
            }
        }
    }

    /**
     * Dual-box compositional layout application invoked by {@code
     * CompositionalMeasurePolicy#applyLayout}:
     *
     * <ul>
     *   <li>Authoritative layout state ({@code mLayoutX/Y/Width/Height/Visibility/SelfHidden}) is
     *       ALWAYS updated to exact {@code m} and NEVER overwritten by animations.
     *   <li>Presented state ({@code mX/Y/Width/Height}) is driven by {@link ComponentAnimation}
     *       while active, and snapped to {@code mLayout*} when idle or animations disabled.
     * </ul>
     */
    public void applyCompositionalLayout(
            @NonNull RemoteContext context, @NonNull MeasurePass measure) {
        ComponentMeasure m = measure.get(this);
        boolean holdingBefore = isHoldingLayoutForBeforeAnimation(context);
        int targetVisibility = holdingBefore ? mScheduledVisibility : m.getVisibility();

        float oldX = mLayoutX;
        float oldY = mLayoutY;
        float oldW = mLayoutWidth;
        float oldH = mLayoutHeight;
        int oldVis = mLayoutVisibility;

        // Always update authoritative layout snapshot first (immutable during animation).
        mLayoutX = m.getX();
        mLayoutY = m.getY();
        mLayoutWidth = m.getW();
        mLayoutHeight = m.getH();
        mLayoutVisibility = targetVisibility;
        mLayoutSelfHidden = m.isSelfHidden();

        // Flush dirty ComponentData VariableSupport operations (e.g. PropertyBundleLookupOperation)
        // when measure() was skipped for a GONE component or subtree.
        syncAncestorVisibilityFromParent();
        if (!(this instanceof RootLayoutComponent)
                && (Visibility.isGone(targetVisibility) || isGone())) {
            flushDirtyComponentData(context);
        }

        boolean canAnimate =
                !mFirstLayout
                        && context.isAnimationEnabled()
                        && mAnimationSpec.isAnimationEnabled()
                        && m.getAllowsAnimation()
                        && !(this instanceof LayoutComponentContent);
        if (!canAnimate) {
            snapToAuthoritativeLayout(
                    context, /* triggerLayout= */ false, /* syncDecorators= */ false);
            if (holdingBefore) {
                m.setVisibility(mLayoutVisibility);
            }
            mFirstLayout = false;
            return;
        }

        if (mComponentAnimation == null) {
            if (!ComponentAnimation.hasAnimatableChange(
                    oldX,
                    oldY,
                    oldW,
                    oldH,
                    oldVis,
                    mLayoutX,
                    mLayoutY,
                    mLayoutWidth,
                    mLayoutHeight,
                    targetVisibility)) {
                snapToAuthoritativeLayout(
                        context, /* triggerLayout= */ false, /* syncDecorators= */ false);
                if (holdingBefore) {
                    m.setVisibility(mLayoutVisibility);
                }
                mFirstLayout = false;
                return;
            }
            mComponentAnimation = obtainComponentAnimation();
        }

        boolean active =
                mComponentAnimation.onLayoutChanged(
                        oldX,
                        oldY,
                        oldW,
                        oldH,
                        oldVis,
                        mLayoutX,
                        mLayoutY,
                        mLayoutWidth,
                        mLayoutHeight,
                        mLayoutVisibility,
                        mAnimationSpec,
                        holdingBefore,
                        context.currentTime);
        if (active) {
            mX = mComponentAnimation.getPresentedX();
            mY = mComponentAnimation.getPresentedY();
            mWidth = mComponentAnimation.getPresentedW();
            mHeight = mComponentAnimation.getPresentedH();
            // Keep mVisibility at VISIBLE while an exit animation is running (including BEFORE
            // exits) so descendants continue painting inside the exit layer; for entering
            // animations (including INVISIBLE -> VISIBLE with BEFORE), propagate VISIBLE right away
            // so child components render inside the enter layer instead of popping in at
            // completion, and sync MeasurePass visibility so cached ancestor relayouts do not
            // observe stale pre-enter INVISIBLE after holdingBefore becomes false.
            if (!mComponentAnimation.isExiting()) {
                setCurrentVisibility(mLayoutVisibility);
                if (holdingBefore) {
                    m.setVisibility(mLayoutVisibility);
                }
            }
            updateComponentValues(context, mWidth, mHeight);
            markNeedsBoundsAnimation();
        } else {
            snapToAuthoritativeLayout(
                    context, mComponentAnimation.isHoldingLayout(), /* syncDecorators= */ false);
            if (holdingBefore) {
                m.setVisibility(mLayoutVisibility);
            }
        }
        mFirstLayout = false;
    }

    protected void flushDirtyComponentData(@NonNull RemoteContext context) {
        Component prev = context.mLastComponent;
        context.mLastComponent = this;
        for (int i = 0; i < mList.size(); i++) {
            Operation op = mList.get(i);
            if (op.isDirty() && op instanceof ComponentData && op instanceof VariableSupport) {
                op.markNotDirty();
                ((VariableSupport) op).updateVariables(context);
                op.apply(context);
            }
        }
        context.mLastComponent = prev;
    }

    /**
     * Flushes dirty {@link ComponentData} operations and refreshes any live {@link ComponentValue}
     * publications across this component's descendants without running {@link #layout} on
     * unmeasured {@code GONE} subtrees.
     */
    protected void flushDirtyComponentDataSubtree(@NonNull RemoteContext context) {
        for (int i = 0; i < mList.size(); i++) {
            Operation op = mList.get(i);
            if (op instanceof Component) {
                Component child = (Component) op;
                child.flushDirtyComponentData(context);
                if (child.hasComponentValues()) {
                    child.updateComponentValues(context, child.mWidth, child.mHeight);
                }
                child.flushDirtyComponentDataSubtree(context);
            }
        }
    }

    /**
     * Resets compositional first-layout / stale animation state across this container's child
     * subtrees when this container transitions from {@code GONE} to {@code VISIBLE}, so descendants
     * snap cleanly to their newly measured coordinates inside the container's enter animation
     * rather than sliding from stale bounds captured at a previous container size.
     */
    protected void prepareChildrenForAncestorEnterFromGone() {
        for (int i = 0; i < mList.size(); i++) {
            Operation op = mList.get(i);
            if (op instanceof Component) {
                ((Component) op).prepareSubtreeForAncestorEnterFromGone();
            }
        }
    }

    private void prepareSubtreeForAncestorEnterFromGone() {
        recycleComponentAnimation();
        mFirstLayout = true;
        for (int i = 0; i < mList.size(); i++) {
            Operation op = mList.get(i);
            if (op instanceof Component) {
                ((Component) op).prepareSubtreeForAncestorEnterFromGone();
            }
        }
    }

    /**
     * Top-down pre-paint animation tick for compositional measure: evaluates presented bounds,
     * refreshes decorators, and publishes live {@code ComponentValue}s — including {@code
     * POS_ROOT_X/Y} on non-animating descendants of an animating ancestor — without ever modifying
     * authoritative {@code mLayout*} fields.
     */
    public void tickAnimationsCompositional(@NonNull RemoteContext context, boolean ancestorMoved) {
        if (mParent != null
                && !needsBoundsAnimation()
                && mComponentAnimation == null
                && !ancestorMoved) {
            return;
        }
        boolean moved = false;
        if (mComponentAnimation != null) {
            long now = context.currentTime;
            mComponentAnimation.evaluate(now);
            mX = mComponentAnimation.getPresentedX();
            mY = mComponentAnimation.getPresentedY();
            mWidth = mComponentAnimation.getPresentedW();
            mHeight = mComponentAnimation.getPresentedH();
            syncDecoratorsCompositional(context);
            updateComponentValues(context, mWidth, mHeight);
            moved = true;

            if (mComponentAnimation.isDone(now)) {
                snapToAuthoritativeLayout(
                        context, mComponentAnimation.isHoldingLayout(), /* syncDecorators= */ true);
            } else {
                markNeedsBoundsAnimation();
            }
        } else {
            if (mParent != null) {
                clearNeedsBoundsAnimation();
            }
            if (ancestorMoved && hasComponentValues()) {
                updateComponentValues(context, mWidth, mHeight);
            }
        }

        boolean childAncestorMoved = ancestorMoved || moved;
        for (int i = 0; i < mList.size(); i++) {
            Operation op = mList.get(i);
            if (op instanceof Component) {
                ((Component) op).tickAnimationsCompositional(context, childAncestorMoved);
            }
        }
    }

    private void syncDecoratorsCompositional(@NonNull RemoteContext context) {
        updateVariables(context);
        if (this instanceof LayoutComponent) {
            ((LayoutComponent) this)
                    .getComponentModifiers()
                    .layout(context, this, mWidth, mHeight);
        }
    }

    /**
     * Animate the bounds of the component as needed
     *
     * @param context the context
     */
    @Override
    public void animatingBounds(@NonNull RemoteContext context) {
        LayoutManager.getMeasurePolicy(context).animatingBounds(this, context);
    }

    /** Legacy (pre-v5) bounds animation tick invoked by {@link MeasurePolicy#animatingBounds}. */
    public void animatingBoundsLegacy(@NonNull RemoteContext context) {
        if (mAnimateMeasure != null) {
            mAnimateMeasure.apply(context);
            updateComponentValues(context, mWidth, mHeight);
            if (mAnimateMeasure.isDone()) {
                boolean triggerLayout = mAnimateMeasure.isBeforeLayout();
                setCurrentVisibility(mAnimateMeasure.getTarget().getVisibility());
                ComponentMeasurePool pool = context.getComponentMeasurePool();
                pool.recycle(mAnimateMeasure.getOriginal());
                pool.recycle(mAnimateMeasure.getTarget());
                mAnimateMeasure = null;
                if (mParent != null) {
                    clearNeedsBoundsAnimation();
                }
                if (triggerLayout) {
                    invalidateMeasure();
                    if (mParent != null) {
                        mParent.invalidateMeasure();
                    }
                }
            } else {
                markNeedsBoundsAnimation();
            }
        } else {
            if (mParent != null) {
                clearNeedsBoundsAnimation();
            }
        }
        for (Operation op : mList) {
            if (op instanceof Measurable) {
                Measurable m = (Measurable) op;
                m.animatingBounds(context);
            }
        }
    }

    protected float @NonNull [] mLocation = new float[2];

    /** Hit detection -- returns true if the point (x, y) is inside the component */
    public boolean contains(@NonNull RemoteContext context, float x, float y) {
        mLocation[0] = 0f;
        mLocation[1] = 0f;
        getLocationInWindow(context, mLocation, true);
        float lx1 = mLocation[0];
        float ly1 = mLocation[1];
        float lx2 = lx1 + mWidth;
        float ly2 = ly1 + mHeight;
        return x >= lx1 && x < lx2 && y >= ly1 && y < ly2;
    }

    /**
     * Returns the horizontal scroll value of the content of this component
     *
     * @return 0 if no scroll
     */
    public float getScrollX() {
        return 0;
    }

    /**
     * Returns the vertical scroll value of the content of this component
     *
     * @return 0 if no scroll
     */
    public float getScrollY() {
        return 0;
    }

    private @Nullable ArrayList<Component> getZOrderedChildren(
            @NonNull RemoteContext context, @NonNull CoreDocument document) {
        if (!LayoutManager.isCompositionalMeasure(document)
                || !(this instanceof LayoutComponent)
                || !((LayoutComponent) this).mChildrenHaveZIndex) {
            return null;
        }
        return ((LayoutComponent) this).getSortedZIndexChildren(context);
    }

    /**
     * Click handler
     *
     * @param context the current context
     * @param document the current document
     * @param x x location on screen or -1 if unconditional click
     * @param y y location on screen or -1 if unconditional click
     * @return true if the click was handled
     */
    public boolean onClick(
            @NonNull RemoteContext context, @NonNull CoreDocument document, float x, float y) {
        boolean isUnconditional = x == -1 && y == -1;
        if (!isUnconditional && !contains(context, x, y)) {
            return false;
        }
        if (context.getTouchVersion() == LayoutManager.FIX_TOUCH_EVENT) {
            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, true);
            float lx = isUnconditional ? -1 : x - mLocation[0];
            float ly = isUnconditional ? -1 : y - mLocation[1];

            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, false);

            // Under compositional measure, when children use z-index, hit-test child components in
            // reverse z-index paint order so the visually topmost child handles the click first.
            ArrayList<Component> zOrderedChildren = getZOrderedChildren(context, document);
            if (zOrderedChildren != null) {
                for (int i = zOrderedChildren.size() - 1; i >= 0; i--) {
                    if (zOrderedChildren.get(i).onClick(context, document, x, y)) {
                        return true;
                    }
                }
            }
            // Iterate backwards so the top-most component handles the click first
            for (int i = mList.size() - 1; i >= 0; i--) {
                Operation op = mList.get(i);
                if (op instanceof Component) {
                    if (zOrderedChildren != null) {
                        continue;
                    }
                    if (((Component) op).onClick(context, document, x, y)) {
                        return true;
                    }
                }
                if (op instanceof ClickHandler) {
                    if (((ClickHandler) op).onClick(context, document, this, lx, ly)) {
                        return true;
                    }
                }
            }
        } else {
            float cx = isUnconditional ? -1 : x - getScrollX();
            float cy = isUnconditional ? -1 : y - getScrollY();
            for (Operation op : mList) {
                if (op instanceof Component) {
                    ((Component) op).onClick(context, document, cx, cy);
                }
                if (op instanceof ClickHandler) {
                    ((ClickHandler) op).onClick(context, document, this, cx, cy);
                }
            }
        }
        return false;
    }

    /**
     * Long press handler
     *
     * @param context the current context
     * @param document the current document
     * @param x x location on screen or -1 if unconditional click
     * @param y y location on screen or -1 if unconditional click
     * @return true if the long press was handled
     */
    public boolean onLongPress(
            @NonNull RemoteContext context, @NonNull CoreDocument document, float x, float y) {
        boolean isUnconditional = x == -1 && y == -1;
        if (!isUnconditional && !contains(context, x, y)) {
            return false;
        }

        mLocation[0] = 0f;
        mLocation[1] = 0f;
        getLocationInWindow(context, mLocation, true);
        float lx = isUnconditional ? -1 : x - mLocation[0];
        float ly = isUnconditional ? -1 : y - mLocation[1];

        mLocation[0] = 0f;
        mLocation[1] = 0f;
        getLocationInWindow(context, mLocation, false);

        ArrayList<Component> zOrderedChildren = getZOrderedChildren(context, document);
        if (zOrderedChildren != null) {
            for (int i = zOrderedChildren.size() - 1; i >= 0; i--) {
                if (zOrderedChildren.get(i).onLongPress(context, document, x, y)) {
                    return true;
                }
            }
        }

        // Iterate backwards
        for (int i = mList.size() - 1; i >= 0; i--) {
            Operation op = mList.get(i);
            if (op instanceof Component) {
                if (zOrderedChildren != null) {
                    continue;
                }
                if (((Component) op).onLongPress(context, document, x, y)) {
                    return true;
                }
            }
            if (op instanceof ClickHandler) {
                if (((ClickHandler) op).onLongPress(context, document, this, lx, ly)) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Double click handler
     *
     * @param context the current context
     * @param document the current document
     * @param x x location on screen or -1 if unconditional click
     * @param y y location on screen or -1 if unconditional click
     * @return true if the double click was handled
     */
    public boolean onDoubleClick(
            @NonNull RemoteContext context, @NonNull CoreDocument document, float x, float y) {
        boolean isUnconditional = x == -1 && y == -1;
        if (!isUnconditional && !contains(context, x, y)) {
            return false;
        }

        mLocation[0] = 0f;
        mLocation[1] = 0f;
        getLocationInWindow(context, mLocation, true);
        float lx = isUnconditional ? -1 : x - mLocation[0];
        float ly = isUnconditional ? -1 : y - mLocation[1];

        mLocation[0] = 0f;
        mLocation[1] = 0f;
        getLocationInWindow(context, mLocation, false);

        ArrayList<Component> zOrderedChildren = getZOrderedChildren(context, document);
        if (zOrderedChildren != null) {
            for (int i = zOrderedChildren.size() - 1; i >= 0; i--) {
                if (zOrderedChildren.get(i).onDoubleClick(context, document, x, y)) {
                    return true;
                }
            }
        }

        // Iterate backwards
        for (int i = mList.size() - 1; i >= 0; i--) {
            Operation op = mList.get(i);
            if (op instanceof Component) {
                if (zOrderedChildren != null) {
                    continue;
                }
                if (((Component) op).onDoubleClick(context, document, x, y)) {
                    return true;
                }
            }
            if (op instanceof ClickHandler) {
                if (((ClickHandler) op).onDoubleClick(context, document, this, lx, ly)) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Touch down handler
     *
     * @param context the current context
     * @param document the current document
     * @return true if handled
     */
    public boolean onTouchDown(
            @NonNull RemoteContext context, @NonNull CoreDocument document, float x, float y) {
        if (!contains(context, x, y)) {
            return false;
        }
        if (context.getTouchVersion() == LayoutManager.FIX_TOUCH_EVENT) {
            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, true);
            float lx = x - mLocation[0];
            float ly = y - mLocation[1];

            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, false);

            boolean handled = false;
            boolean componentHandled = false;
            ArrayList<Component> zOrderedChildren = getZOrderedChildren(context, document);
            if (zOrderedChildren != null) {
                for (int i = zOrderedChildren.size() - 1; i >= 0; i--) {
                    if (zOrderedChildren.get(i).onTouchDown(context, document, x, y)) {
                        componentHandled = true;
                        break;
                    }
                }
            }
            // Iterate backwards so the top-most component handles the touch first
            for (int i = mList.size() - 1; i >= 0; i--) {
                Operation op = mList.get(i);
                if (op instanceof Component) {
                    if (zOrderedChildren != null || componentHandled) continue;
                    if (((Component) op).onTouchDown(context, document, x, y)) {
                        componentHandled = true;
                    }
                } else if (op instanceof TouchHandler) {
                    if (((TouchHandler) op).onTouchDown(context, document, this, lx, ly)) {
                        handled = true;
                    }
                // ClickHandler handles high-level click-responsiveness and consumes the down event
                // structurally, positioned after custom pointers/TouchHandlers.
                } else if (op instanceof ClickHandler) {
                    handled = true;
                } else if (op instanceof TouchExpression) {
                    TouchExpression touchExpression = (TouchExpression) op;
                    touchExpression.updateVariables(context);
                    touchExpression.touchDown(context, lx, ly);
                    document.appliedTouchOperation(this);
                    handled = true;
                }
            }
            return componentHandled || handled;
        } else {
            float cx = x - getScrollX();
            float cy = y - getScrollY();
            for (Operation op : mList) {
                if (op instanceof Component) {
                    ((Component) op).onTouchDown(context, document, cx, cy);
                }
                if (op instanceof TouchHandler) {
                    ((TouchHandler) op).onTouchDown(context, document, this, cx, cy);
                }
                if (op instanceof TouchExpression) {
                    TouchExpression touchExpression = (TouchExpression) op;
                    touchExpression.updateVariables(context);
                    touchExpression.touchDown(context, cx, cy);
                    document.appliedTouchOperation(this);
                }
            }
            return false;
        }
    }

    /**
     * Touch Up handler
     *
     * @return true if handled
     */
    public boolean onTouchUp(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            float x,
            float y,
            float dx,
            float dy,
            boolean force) {
        if (!force && !contains(context, x, y)) {
            return false;
        }

        if (context.getTouchVersion() == LayoutManager.FIX_TOUCH_EVENT) {
            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, true);
            float lx = x - mLocation[0];
            float ly = y - mLocation[1];

            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, false);

            boolean handled = false;
            boolean componentHandled = false;
            // Iterate backwards
            for (int i = mList.size() - 1; i >= 0; i--) {
                Operation op = mList.get(i);
                if (op instanceof Component) {
                    if (componentHandled) continue;
                    if (((Component) op).onTouchUp(context, document, x, y, dx, dy, force)) {
                        componentHandled = true;
                    }
                } else if (op instanceof TouchHandler) {
                    if (((TouchHandler) op).onTouchUp(context, document, this, lx, ly, dx, dy)) {
                        handled = true;
                    }
                } else if (op instanceof TouchExpression) {
                    TouchExpression touchExpression = (TouchExpression) op;
                    touchExpression.updateVariables(context);
                    touchExpression.touchUp(context, lx, ly, dx, dy);
                    handled = true;
                }
            }
            return componentHandled || handled;
        } else {
            float cx = x - getScrollX();
            float cy = y - getScrollY();
            for (Operation op : mList) {
                if (op instanceof Component) {
                    ((Component) op).onTouchUp(context, document, cx, cy, dx, dy, force);
                }
                if (op instanceof TouchHandler) {
                    ((TouchHandler) op).onTouchUp(context, document, this, cx, cy, dx, dy);
                }
                if (op instanceof TouchExpression) {
                    TouchExpression touchExpression = (TouchExpression) op;
                    touchExpression.updateVariables(context);
                    touchExpression.touchUp(context, cx, cy, dx, dy);
                }
            }
            return false;
        }
    }

    /**
     * Touch Cancel handler
     *
     * @return true if handled
     */
    public boolean onTouchCancel(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            float x,
            float y,
            boolean force) {
        if (!force && !contains(context, x, y)) {
            return false;
        }
        if (context.getTouchVersion() == LayoutManager.FIX_TOUCH_EVENT) {
            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, true);
            float lx = x - mLocation[0];
            float ly = y - mLocation[1];

            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, false);

            boolean handled = false;
            boolean componentHandled = false;
            // Iterate backwards
            for (int i = mList.size() - 1; i >= 0; i--) {
                Operation op = mList.get(i);
                if (op instanceof Component) {
                    if (componentHandled) continue;
                    if (((Component) op).onTouchCancel(context, document, x, y, force)) {
                        componentHandled = true;
                    }
                } else if (op instanceof TouchHandler) {
                    if (((TouchHandler) op).onTouchCancel(context, document, this, lx, ly)) {
                        handled = true;
                    }
                } else if (op instanceof TouchExpression) {
                    TouchExpression touchExpression = (TouchExpression) op;
                    touchExpression.updateVariables(context);
                    touchExpression.touchUp(context, lx, ly, 0, 0);
                    handled = true;
                }
            }
            return componentHandled || handled;
        } else {
            float cx = x - getScrollX();
            float cy = y - getScrollY();
            for (Operation op : mList) {
                if (op instanceof Component) {
                    ((Component) op).onTouchCancel(context, document, cx, cy, force);
                }
                if (op instanceof TouchHandler) {
                    ((TouchHandler) op).onTouchCancel(context, document, this, cx, cy);
                }
                if (op instanceof TouchExpression) {
                    TouchExpression touchExpression = (TouchExpression) op;
                    touchExpression.updateVariables(context);
                    touchExpression.touchUp(context, cx, cy, 0, 0);
                }
            }
            return false;
        }
    }

    /**
     * Touch Drag handler
     *
     * @return true if handled
     */
    public boolean onTouchDrag(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            float x,
            float y,
            boolean force) {
        if (!force && !contains(context, x, y)) {
            return false;
        }
        if (context.getTouchVersion() == LayoutManager.FIX_TOUCH_EVENT) {
            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, true);
            float lx = x - mLocation[0];
            float ly = y - mLocation[1];

            mLocation[0] = 0f;
            mLocation[1] = 0f;
            getLocationInWindow(context, mLocation, false);

            boolean handled = false;
            boolean componentHandled = false;
            // Iterate backwards
            for (int i = mList.size() - 1; i >= 0; i--) {
                Operation op = mList.get(i);
                if (op instanceof Component) {
                    if (componentHandled) continue;
                    if (((Component) op).onTouchDrag(context, document, x, y, force)) {
                        componentHandled = true;
                    }
                } else if (op instanceof TouchHandler) {
                    if (((TouchHandler) op).onTouchDrag(context, document, this, lx, ly)) {
                        handled = true;
                    }
                } else if (op instanceof TouchExpression) {
                    TouchExpression touchExpression = (TouchExpression) op;
                    touchExpression.updateVariables(context);
                    touchExpression.touchDrag(context, lx, ly);
                    handled = true;
                }
            }
            return componentHandled || handled;
        } else {
            float cx = x - getScrollX();
            float cy = y - getScrollY();
            for (Operation op : mList) {
                if (op instanceof Component) {
                    ((Component) op).onTouchDrag(context, document, cx, cy, force);
                }
                if (op instanceof TouchHandler) {
                    ((TouchHandler) op).onTouchDrag(context, document, this, cx, cy);
                }
                if (op instanceof TouchExpression) {
                    TouchExpression touchExpression = (TouchExpression) op;
                    touchExpression.updateVariables(context);
                    touchExpression.touchDrag(context, x, y);
                }
            }
            return false;
        }
    }

    /**
     * Returns the location of the component relative to the root component
     *
     * @param value a 2 dimension float array that will receive the horizontal and vertical position
     *     of the component.
     * @param forSelf whether the location is for this container or a child, relevant for scrollable
     *     items.
     */
    public void getLocationInWindow(
            @NonNull RemoteContext context, float @NonNull [] value, boolean forSelf) {
        value[0] += mX;
        value[1] += mY;
        if (context.getTouchVersion() == LayoutManager.FIX_TOUCH_EVENT) {
            if (!forSelf) {
                value[0] += getScrollX();
                value[1] += getScrollY();
            }
        }
        if (mParent != null) {
            mParent.getLocationInWindow(context, value, false);
        }
    }

    /**
     * Returns the location of the component relative to the root component
     *
     * @param value a 2 dimension float array that will receive the horizontal and vertical position
     *     of the component.
     */
    public void getLocationInWindow(@NonNull RemoteContext context, float @NonNull [] value) {
        getLocationInWindow(context, value, true);
    }

    /**
     * Calculates the bounding box of this component relative to a specific ancestor component
     * (semantic parent).
     *
     * <p>This method traverses up the component tree, accumulating coordinates and accounting for
     * layout offsets such as padding and scroll positions if the intermediate components are {@link
     * LayoutComponent}s.
     *
     * @param bounds A 4-element array that will receive the bounds: [left, top, right, bottom].
     * @param parentId The ID of the ancestor component to calculate the bounds relative to. If
     *     {@code null}, the coordinates will be relative to the root component.
     */
    public void getBoundsInSemanticParent(int @NonNull [] bounds, @Nullable Integer parentId) {
        float x = 0;
        float y = 0;
        boolean compositional = isCompositionalMeasure();

        Component currentComponent = this;
        while (currentComponent != null) {
            if (compositional
                    && parentId != null
                    && currentComponent.getComponentId() == parentId) {
                if (currentComponent instanceof LayoutComponent && currentComponent != this) {
                    LayoutComponent layoutComponent = (LayoutComponent) currentComponent;
                    x += layoutComponent.getPaddingLeft() + layoutComponent.getScrollX();
                    y += layoutComponent.getPaddingTop() + layoutComponent.getScrollY();
                }
                break;
            }
            // Add offset from parent origin
            x += currentComponent.getX();
            y += currentComponent.getY();

            if (currentComponent instanceof LayoutComponent && currentComponent != this) {
                LayoutComponent layoutComponent = (LayoutComponent) currentComponent;
                x += layoutComponent.getPaddingLeft() + layoutComponent.getScrollX();
                y += layoutComponent.getPaddingTop() + layoutComponent.getScrollY();
            }

            if (!compositional
                    && parentId != null
                    && currentComponent.getComponentId() == parentId) {
                break;
            }

            currentComponent = currentComponent.getParent();
        }

        bounds[0] = (int) x;
        bounds[1] = (int) y;
        bounds[2] = (int) (x + getWidth());
        bounds[3] = (int) (y + getHeight());
    }

    @NonNull
    @Override
    public String toString() {
        return "COMPONENT(<"
                + mComponentId
                + "> "
                + getClass().getSimpleName()
                + ") ["
                + mX
                + ","
                + mY
                + " - "
                + mWidth
                + " x "
                + mHeight
                + "] "
                + textContent()
                + " Visibility ("
                + Visibility.toString(mVisibility)
                + ") ";
    }

    @NonNull
    protected String getSerializedName() {
        return "COMPONENT";
    }

    @Override
    public void serializeToString(int indent, @NonNull StringSerializer serializer) {
        String content =
                getSerializedName()
                        + " ["
                        + mComponentId
                        + ":"
                        + mAnimationId
                        + "] = "
                        + "["
                        + mX
                        + ", "
                        + mY
                        + ", "
                        + mWidth
                        + ", "
                        + mHeight
                        + "] "
                        + Visibility.toString(mVisibility);
        //        + " [" + mNeedsMeasure + ", " + mNeedsRepaint + "]"
        serializer.append(indent, content);
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        // nothing
    }

    /** Returns the top-level RootLayoutComponent */
    @NonNull
    public RootLayoutComponent getRoot() throws Exception {
        RootLayoutComponent root = getRootOrNull();
        if (root == null) {
            throw new Exception("No RootLayoutComponent found");
        }
        return root;
    }

    @NonNull
    @Override
    public String deepToString(@NonNull String indent) {
        StringBuilder builder = new StringBuilder();
        builder.append(indent);
        builder.append(toString());
        builder.append("\n");
        String indent2 = "  " + indent;
        for (Operation op : mList) {
            builder.append(op.deepToString(indent2));
            builder.append("\n");
        }
        return builder.toString();
    }

    /**
     * Returns true if this component's own fields reference dynamic variables that should disable
     * parent constraints caching. Subclasses implementing {@link VariableSupport} whose fields are
     * static constants may override this to return {@code false}.
     */
    public boolean hasDirectVariableReference() {
        return this instanceof VariableSupport;
    }

    /**
     * Returns true if this component or any descendant contains a {@code FILL}, {@code WEIGHT}, or
     * {@code FILL_PARENT_MAX_*} modifier on the requested axis. Cached lazily per fixed tree.
     */
    public boolean hasMainFillInSubtree(boolean horizontal) {
        byte cached = horizontal ? mHasHorizontalMainFillCache : mHasVerticalMainFillCache;
        if (cached != -1) {
            return cached == 1;
        }
        boolean result = false;
        if (this instanceof LayoutComponent) {
            ComponentModifiers mods = ((LayoutComponent) this).getComponentModifiers();
            result =
                    horizontal
                            ? mods.hasHorizontalFillModifier()
                            : mods.hasVerticalFillModifier();
        }
        if (!result) {
            for (int i = 0; i < mList.size(); i++) {
                Operation op = mList.get(i);
                if (op instanceof Component && ((Component) op).hasMainFillInSubtree(horizontal)) {
                    result = true;
                    break;
                }
            }
        }
        if (horizontal) {
            mHasHorizontalMainFillCache = (byte) (result ? 1 : 0);
        } else {
            mHasVerticalMainFillCache = (byte) (result ? 1 : 0);
        }
        return result;
    }

    /**
     * Returns true if this component contains dynamic computed operations or variable expressions.
     */
    public boolean hasDynamicComputes() {
        if (mHasDynamicComputesCache != -1) {
            return mHasDynamicComputesCache == 1;
        }
        for (int i = 0; i < mList.size(); i++) {
            Operation op = mList.get(i);
            if (op instanceof androidx.compose.remote.core.VariableSupport) {
                if (!(op instanceof Component) || ((Component) op).hasDirectVariableReference()) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean isRelayoutBoundary() {
        return isRelayoutBoundary((CoreDocument) null);
    }

    /**
     * Returns true if this node acts as a relayout boundary, meaning changes inside this node
     * do not affect the size or position of its parent.
     */
    public boolean isRelayoutBoundary(@Nullable CoreDocument document) {
        boolean enabled = document == null || document.isRelayoutBoundaryEnabled();
        if (!enabled) {
            return false;
        }
        if (hasComputedLayout()) {
            return false;
        }
        boolean compositional = LayoutManager.isCompositionalMeasure(document);
        if (compositional
                && (this instanceof FitBoxLayout
                        || this instanceof CollapsibleRowLayout
                        || this instanceof CollapsibleColumnLayout)) {
            // Child changes can flip these containers' own visibility (VISIBLE <-> GONE),
            // altering sibling positions in their parent.
            return false;
        }
        if (this instanceof LayoutComponent) {
            LayoutComponent layoutComponent = (LayoutComponent) this;
            if (layoutComponent.getWidthModifier() != null
                    && layoutComponent.getHeightModifier() != null) {
                if (layoutComponent.getWidthModifier().isExact()
                        && layoutComponent.getHeightModifier().isExact()) {
                    return true;
                }
                if (layoutComponent.getWidthModifier().isFill()
                        && layoutComponent.getHeightModifier().isFill()) {
                    if (!compositional) {
                        return true;
                    }
                    float widthFraction = layoutComponent.getWidthModifier().getValue();
                    float heightFraction = layoutComponent.getHeightModifier().getValue();
                    boolean unfractionedWidth = Float.isNaN(widthFraction) || widthFraction == 1f;
                    boolean unfractionedHeight =
                            Float.isNaN(heightFraction) || heightFraction == 1f;
                    if (!unfractionedWidth || !unfractionedHeight) {
                        return false;
                    }
                    if (mParent instanceof LayoutComponent) {
                        LayoutComponent parentLayout = (LayoutComponent) mParent;
                        if ((parentLayout.getWidthModifier() != null
                                        && parentLayout.getWidthModifier().isWrap())
                                || (parentLayout.getHeightModifier() != null
                                        && parentLayout.getHeightModifier().isWrap())) {
                            return false;
                        }
                    }
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns true when this component has already been laid out as {@code GONE}, is scheduled to
     * remain {@code GONE}, and has no active animation. Under {@code COMPOSITIONAL_MEASURE}, such
     * subtrees are skipped during measure and paint, so invalidations inside them must not dirty
     * visible ancestors or trigger repaints.
     */
    private boolean isStablyGoneForMeasure() {
        return !mFirstLayout
                && Visibility.isGone(mVisibility)
                && Visibility.isGone(mScheduledVisibility)
                && Visibility.isGone(mLayoutVisibility)
                && mComponentAnimation == null
                && mAnimateMeasure == null;
    }

    /**
     * Mark itself as needing to be remeasured, and walk back up the tree to mark each parents as
     * well.
     */
    public void invalidateMeasure() {
        mNeedsMeasure = true;

        try {
            RootLayoutComponent root = getRoot();
            if (root != null) {
                CoreDocument doc = root.getDocument();
                MeasurePolicy policy = LayoutManager.getMeasurePolicy(doc);
                if (LayoutManager.isCompositionalMeasure(doc)) {
                    if (isStablyGoneForMeasure()) {
                        return;
                    }
                    Component check = mParent;
                    while (check != null) {
                        if (check.isStablyGoneForMeasure()) {
                            Component p = mParent;
                            while (p != null) {
                                p.mNeedsMeasure = true;
                                if (p == check) {
                                    break;
                                }
                                p = p.mParent;
                            }
                            return;
                        }
                        check = check.mParent;
                    }
                }
                needsRepaint();
                Component p = mParent;
                while (p != null) {
                    p.mNeedsMeasure = true;
                    if (policy.isRelayoutBoundary(p, doc)) {
                        root.registerDirtyBoundary(p);
                        break;
                    }
                    p = p.mParent;
                }
                return;
            }
        } catch (Exception e) {
            // Fallback during inflation/setup
        }

        needsRepaint();
        Component p = mParent;
        while (p != null) {
            p.mNeedsMeasure = true;
            p = p.mParent;
        }
    }

    /** Mark the tree as needing a repaint */
    public void needsRepaint() {
        try {
            getRoot().mNeedsRepaint = true;
        } catch (Exception e) {
            // nothing
        }
    }

    /**
     * Debugging function returning the list of child operations
     *
     * @return a formatted string with the list of operations
     */
    @NonNull
    public String content() {
        StringBuilder builder = new StringBuilder();
        for (Operation op : mList) {
            builder.append("- ");
            builder.append(op);
            builder.append("\n");
        }
        return builder.toString();
    }

    /** Returns a string containing the text operations if any */
    @NonNull
    public String textContent() {
        StringBuilder builder = new StringBuilder();
        for (Operation ignored : mList) {
            String letter = "";
            // if (op instanceof DrawTextRun) {
            //   letter = "[" + ((DrawTextRun) op).text + "]";
            // }
            builder.append(letter);
        }
        return builder.toString();
    }

    private @NonNull PaintBundle debugPaint() {
        if (mDebugPaint == null) {
            mDebugPaint = new PaintBundle();
        }
        return mDebugPaint;
    }

    /** Utility debug function */
    public void debugBox(@NonNull Component component, @NonNull PaintContext context) {
        float width = component.mWidth;
        float height = component.mHeight;

        context.savePaint();
        PaintBundle paint = debugPaint();
        paint.reset();
        paint.setColor(0, 0, 255, 255); // Blue color
        context.applyPaint(paint);
        context.drawLine(0f, 0f, width, 0f);
        context.drawLine(width, 0f, width, height);
        context.drawLine(width, height, 0f, height);
        context.drawLine(0f, height, 0f, 0f);
        //        context.setColor(255, 0, 0, 255)
        //        context.drawLine(0f, 0f, width, height)
        //        context.drawLine(0f, height, width, 0f)
        context.restorePaint();
    }

    /**
     * Set the position of this component relative to its parent
     *
     * @param x horizontal position
     * @param y vertical position
     */
    public void setLayoutPosition(float x, float y) {
        this.mX = x;
        this.mY = y;
    }

    /** The vertical position of this component relative to its parent */
    public float getTranslateX() {
        if (mParent != null) {
            return mX - mParent.mX;
        }
        return 0f;
    }

    /** The horizontal position of this component relative to its parent */
    public float getTranslateY() {
        if (mParent != null) {
            return mY - mParent.mY;
        }
        return 0f;
    }

    /** Paint the component itself. */
    public void paintingComponent(@NonNull PaintContext context) {
        if (mPreTranslate != null) {
            mPreTranslate.paint(context);
        }
        Component prev = context.getContext().mLastComponent;
        context.getContext().mLastComponent = this;
        context.save();
        context.translate(mX, mY);
        if (context.isVisualDebug()) {
            debugBox(this, context);
        }
        for (Operation op : mList) {
            if (op.isDirty() && op instanceof VariableSupport) {
                ((VariableSupport) op).updateVariables(context.getContext());
                op.markNotDirty();
            }
            if (op instanceof PaintOperation) {
                ((PaintOperation) op).paint(context);
                context.getContext().incrementOpCount();
            } else {
                op.apply(context.getContext());
                context.getContext().incrementOpCount();
            }
        }
        context.restore();
        context.getContext().mLastComponent = prev;
    }

    /** If animation is turned on and we need to be animated, we'll apply it. */
    public boolean applyAnimationAsNeeded(@NonNull PaintContext context) {
        return LayoutManager.getMeasurePolicy(context).applyAnimationAsNeeded(this, context);
    }

    /** Compositional animation paint invoked by {@code CompositionalMeasurePolicy}. */
    public boolean applyCompositionalAnimationAsNeeded(@NonNull PaintContext context) {
        if (context.isAnimationEnabled() && mComponentAnimation != null) {
            RemoteContext rc = context.getContext();
            mComponentAnimation.paint(context);
            if (mComponentAnimation.isDone(rc.currentTime)) {
                snapToAuthoritativeLayout(
                        rc, mComponentAnimation.isHoldingLayout(), /* syncDecorators= */ true);
                needsRepaint();
            } else {
                markNeedsBoundsAnimation();
                needsRepaint();
            }
            return true;
        }
        return applyLegacyAnimationAsNeeded(context);
    }

    /** Legacy (pre-v5) animation paint invoked by {@link MeasurePolicy#applyAnimationAsNeeded}. */
    public boolean applyLegacyAnimationAsNeeded(@NonNull PaintContext context) {
        if (context.isAnimationEnabled() && mAnimateMeasure != null) {
            mAnimateMeasure.paint(context);
            if (mAnimateMeasure.isDone()) {
                boolean triggerLayout = mAnimateMeasure.isBeforeLayout();
                setCurrentVisibility(mAnimateMeasure.getTarget().getVisibility());
                ComponentMeasurePool pool = context.getContext().getComponentMeasurePool();
                pool.recycle(mAnimateMeasure.getOriginal());
                pool.recycle(mAnimateMeasure.getTarget());
                mAnimateMeasure = null;
                if (mParent != null) {
                    clearNeedsBoundsAnimation();
                }
                if (triggerLayout) {
                    invalidateMeasure();
                    if (mParent != null) {
                        mParent.invalidateMeasure();
                    }
                }
                needsRepaint();
            } else {
                markNeedsBoundsAnimation();
                needsRepaint();
            }
            return true;
        }
        return false;
    }

    /**
     * Find an ancestor component of the specified class.
     *
     * @param clazz the target component class
     * @param <T> the type of component
     * @return the ancestor component instance if found, or null
     */
    public <T extends Component> @Nullable T findAncestor(@NonNull Class<T> clazz) {
        Component p = mParent;
        while (p != null) {
            if (clazz.isInstance(p)) {
                return clazz.cast(p);
            }
            p = p.mParent;
        }
        return null;
    }

    @Override
    public void paint(@NonNull PaintContext context) {
        if (context.isVisualDebug()) {
            context.save();
            context.translate(mX, mY);
            context.savePaint();
            PaintBundle paint = debugPaint();
            paint.reset();
            paint.setColor(0, 255, 0, 255); // Green
            context.applyPaint(paint);
            context.drawLine(0f, 0f, mWidth, 0f);
            context.drawLine(mWidth, 0f, mWidth, mHeight);
            context.drawLine(mWidth, mHeight, 0f, mHeight);
            context.drawLine(0f, mHeight, 0f, 0f);
            paint.setColor(255, 0, 0, 255); // Red
            context.applyPaint(paint);
            context.drawLine(0f, 0f, mWidth, mHeight);
            context.drawLine(0f, mHeight, mWidth, 0f);
            context.restorePaint();
            context.restore();
        }
        if (applyAnimationAsNeeded(context)) {
            return;
        }
        if (mSharedStateLayout != null && mSharedStateSlots != null) {
            int index = mSharedStateLayout.measuredLayoutIndex;
            if (index >= 0 && index < mSharedStateSlots.length) {
                Component shared = mSharedStateSlots[index];
                if (shared != null && shared != this) {
                    shared.paint(context);
                    return;
                }
            }
        }
        if (!isVisible()) {
            return;
        }
        paintingComponent(context);
    }

    /**
     * Extract child components
     *
     * @param components an ArrayList that will be populated by child components (if any)
     */
    public void getComponents(@NonNull ArrayList<Component> components) {
        for (Operation op : mList) {
            if (op instanceof Component) {
                components.add((Component) op);
            }
        }
    }

    /**
     * Extract child Data elements
     *
     * @param data an ArrayList that will be populated with the Data elements (if any)
     */
    public void getData(@NonNull ArrayList<Operation> data) {
        getData(data, false);
    }

    /**
     * Extract child data elements
     *
     * @param data an ArrayList that will be populated with the Data elements (if any)
     * @param allButComponents if true, all elements other than components will be added.
     */
    public void getData(@NonNull ArrayList<Operation> data, boolean allButComponents) {
        for (Operation op : mList) {
            if (allButComponents) {
                if (!(op instanceof Component)) {
                    data.add(op);
                }
            } else {
                if (op instanceof TextData
                        || op instanceof BitmapData
                        || op instanceof ComponentData) {
                    data.add(op);
                }
            }
        }
    }

    /** Returns the number of children components */
    public int getComponentCount() {
        int count = 0;
        for (Operation op : mList) {
            if (op instanceof Component) {
                count += 1 + ((Component) op).getComponentCount();
            }
        }
        return count;
    }

    /**
     * Return the id used for painting the component -- either its component id or its animation id
     * (if set)
     */
    public int getPaintId() {
        if (mAnimationId != -1) {
            return mAnimationId;
        }
        return mComponentId;
    }

    /** Return true if the needsRepaint flag is set on this component */
    public boolean doesNeedsRepaint() {
        return mNeedsRepaint;
    }

    /** Utility function to return a component from its id */
    @Nullable
    public Component getComponent(int cid) {
        if (mComponentId == cid || mAnimationId == cid) {
            return this;
        }
        for (Operation c : mList) {
            if (c instanceof Component) {
                Component search = ((Component) c).getComponent(cid);
                if (search != null) {
                    return search;
                }
            }
        }
        return null;
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        serializer.addTags(SerializeTags.COMPONENT);
        serializer.addType(getSerializedName());
        serializer.add("id", mComponentId);
        serializer.add("x", mX);
        serializer.add("y", mY);
        serializer.add("width", mWidth);
        serializer.add("height", mHeight);
        serializer.add("visibility", Visibility.toString(mVisibility));
        serializer.add("list", mList);
    }

    /** Return ourself or a matching modifier. Used by the semantics / accessibility layer. */
    public <T> @Nullable T selfOrModifier(@NonNull Class<T> operationClass) {
        if (operationClass.isInstance(this)) {
            return operationClass.cast(this);
        }

        for (Operation op : mList) {
            if (operationClass.isInstance(op)) {
                return operationClass.cast(op);
            }
        }

        return null;
    }
}
