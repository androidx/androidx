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
import static androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation.HORIZONTAL_CONSTRAINTS;
import static androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS;
import static androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation.REQUIRED_VERTICAL_CONSTRAINTS;
import static androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation.VERTICAL_CONSTRAINTS;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.OperationInterface;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.ScrollingEdgeEffect;
import androidx.compose.remote.core.TouchListener;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.operations.BitmapData;
import androidx.compose.remote.core.operations.ComponentData;
import androidx.compose.remote.core.operations.ComponentValue;
import androidx.compose.remote.core.operations.MatrixRestore;
import androidx.compose.remote.core.operations.MatrixSave;
import androidx.compose.remote.core.operations.MatrixTranslate;
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec;
import androidx.compose.remote.core.operations.layout.managers.CanvasLayout;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure;
import androidx.compose.remote.core.operations.layout.modifiers.AlignByModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ComponentModifiers;
import androidx.compose.remote.core.operations.layout.modifiers.ComponentVisibilityOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.GraphicsLayerModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HeightInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.LayoutComputeOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.OffsetModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation2;
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ZIndexModifierOperation;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.SerializeTags;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Component with modifiers and children */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class LayoutComponent extends Component {

    @Nullable protected WidthModifierOperation mWidthModifier = null;
    @Nullable protected HeightModifierOperation mHeightModifier = null;
    @Nullable protected ZIndexModifierOperation mZIndexModifier = null;
    @Nullable protected GraphicsLayerModifierOperation mGraphicsLayerModifier = null;

    protected float mPaddingLeft = 0f;
    protected float mPaddingRight = 0f;
    protected float mPaddingTop = 0f;
    protected float mPaddingBottom = 0f;

    float mScrollX = 0f;
    float mScrollY = 0f;

    @Nullable protected ScrollDelegate mHorizontalScrollDelegate = null;
    @Nullable protected ScrollDelegate mVerticalScrollDelegate = null;

    @NonNull protected ComponentModifiers mComponentModifiers = new ComponentModifiers();

    @NonNull
    protected ArrayList<Component> mChildrenComponents = new ArrayList<>(); // members are not null

    protected boolean mChildrenHaveZIndex = false;
    private CanvasOperations mDrawContentOperations;

    /** Get the horizontal scroll delegate */
    public @Nullable ScrollDelegate getHorizontalScrollDelegate() {
        return mHorizontalScrollDelegate;
    }

    /** Get the vertical scroll delegate */
    public @Nullable ScrollDelegate getVerticalScrollDelegate() {
        return mVerticalScrollDelegate;
    }

    @Override
    public boolean hasHorizontalScroll() {
        if (mHorizontalScrollDelegate != null || mComponentModifiers.hasHorizontalScroll()) {
            return true;
        }
        if (super.hasHorizontalScroll()) {
            return true;
        }
        for (Component c : mChildrenComponents) {
            if (c.hasHorizontalScroll()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean hasVerticalScroll() {
        if (mVerticalScrollDelegate != null || mComponentModifiers.hasVerticalScroll()) {
            return true;
        }
        if (super.hasVerticalScroll()) {
            return true;
        }
        for (Component c : mChildrenComponents) {
            if (c.hasVerticalScroll()) {
                return true;
            }
        }
        return false;
    }

    public LayoutComponent(
            @Nullable Component parent,
            int componentId,
            int animationId,
            float x,
            float y,
            float width,
            float height) {
        super(parent, componentId, animationId, x, y, width, height);
    }

    public float getPaddingLeft() {
        return mPaddingLeft;
    }

    public float getPaddingTop() {
        return mPaddingTop;
    }

    public float getPaddingRight() {
        return mPaddingRight;
    }

    public float getPaddingBottom() {
        return mPaddingBottom;
    }

    @Nullable ArrayList<LayoutComputeOperation> mComputedLayoutModifiers = null;
    private boolean mHasDynamicPosition = false;
    private boolean mHasDynamicSize = false;
    @Nullable private ArrayList<Component> mSortedZIndexChildren = null;
    private float @Nullable [] mLastZIndices = null;
    private boolean mZIndexSortDirty = true;
    private boolean mChildrenHaveDynamicZIndex = true;

    @Override
    protected void propagateAncestorVisibilityToChildren(int effectiveVisibility) {
        for (int i = 0; i < mChildrenComponents.size(); i++) {
            mChildrenComponents.get(i).updateAncestorVisibility(effectiveVisibility, this);
        }
    }

    @Override
    public boolean hasComputedLayout() {
        return mComputedLayoutModifiers != null;
    }

    @Override
    public boolean hasDynamicPosition() {
        return mHasDynamicPosition || super.hasDynamicPosition();
    }

    @Override
    public boolean hasDynamicSize() {
        return mHasDynamicSize || super.hasDynamicSize();
    }

    private void addComputedLayoutModifier(@NonNull LayoutComputeOperation modifier) {
        if (mComputedLayoutModifiers == null) {
            mComputedLayoutModifiers = new ArrayList<>();
        }
        modifier.setParent(this);
        mComputedLayoutModifiers.add(modifier);
        if (modifier.getType() == LayoutComputeOperation.TYPE_POSITION) {
            mHasDynamicPosition = true;
        } else if (modifier.getType() == LayoutComputeOperation.TYPE_MEASURE) {
            mHasDynamicSize = true;
        }
    }

    /**
     * Returns children in paint order: stably sorted by evaluated z-index when any child has a
     * z-index modifier, or the raw child list otherwise. Reuses cached z-index ordering with zero
     * per-call allocations.
     */
    @NonNull
    public ArrayList<Component> getPaintOrderChildren(@NonNull RemoteContext context) {
        return mChildrenHaveZIndex ? getSortedZIndexChildren(context) : mChildrenComponents;
    }

    /**
     * Returns children sorted stably by evaluated z-index without per-frame allocations. Reuses
     * the cached order when no child's z-index has changed since the last query.
     */
    @NonNull
    ArrayList<Component> getSortedZIndexChildren(@NonNull RemoteContext context) {
        int count = mChildrenComponents.size();
        if (!mChildrenHaveDynamicZIndex
                && !mZIndexSortDirty
                && mSortedZIndexChildren != null
                && mSortedZIndexChildren.size() == count) {
            return mSortedZIndexChildren;
        }
        boolean needsRebuild =
                mSortedZIndexChildren == null
                        || (mChildrenHaveDynamicZIndex
                                && (mLastZIndices == null || mLastZIndices.length != count))
                        || (!mChildrenHaveDynamicZIndex && mSortedZIndexChildren.size() != count);
        boolean valuesChanged = needsRebuild || mZIndexSortDirty;
        if (needsRebuild) {
            mSortedZIndexChildren = new ArrayList<>(count);
            if (mChildrenHaveDynamicZIndex) {
                mLastZIndices = new float[count];
            }
        }
        if (mChildrenHaveDynamicZIndex) {
            for (int i = 0; i < count; i++) {
                float zIndex = mChildrenComponents.get(i).getZIndex(context);
                if (!valuesChanged && Float.compare(zIndex, mLastZIndices[i]) != 0) {
                    valuesChanged = true;
                }
                mLastZIndices[i] = zIndex;
            }
        }
        if (valuesChanged) {
            mSortedZIndexChildren.clear();
            for (int i = 0; i < count; i++) {
                mSortedZIndexChildren.add(mChildrenComponents.get(i));
            }
            stableSortByZIndex(mSortedZIndexChildren);
            mZIndexSortDirty = false;
        }
        return mSortedZIndexChildren;
    }

    /** In-place stable insertion sort by {@link Component#getZIndex()} with zero allocations. */
    private static void stableSortByZIndex(@NonNull ArrayList<Component> children) {
        int count = children.size();
        for (int i = 1; i < count; i++) {
            Component key = children.get(i);
            float keyZIndex = key.getZIndex();
            int j = i - 1;
            while (j >= 0 && Float.compare(children.get(j).getZIndex(), keyZIndex) > 0) {
                children.set(j + 1, children.get(j));
                j--;
            }
            children.set(j + 1, key);
        }
    }

    @Override
    public boolean applyComputedLayout(
            int type,
            @NonNull PaintContext context,
            @NonNull ComponentMeasure m,
            @NonNull ComponentMeasure parent) {
        if (mComputedLayoutModifiers != null) {
            boolean needsMeasure = false;
            for (LayoutComputeOperation modifier : mComputedLayoutModifiers) {
                if (modifier.getType() == type) {
                    needsMeasure |= modifier.applyToMeasure(context, m, parent);
                }
            }
            return needsMeasure;
        }
        return false;
    }

    @Nullable
    public WidthModifierOperation getWidthModifier() {
        return mWidthModifier;
    }

    @Nullable
    public HeightModifierOperation getHeightModifier() {
        return mHeightModifier;
    }

    @Override
    public float getZIndex() {
        if (mZIndexModifier != null) {
            return mZIndexModifier.getValue();
        }
        return mZIndex;
    }

    @Override
    float getZIndex(@NonNull RemoteContext context) {
        if (mZIndexModifier != null) {
            return mZIndexModifier.evaluateValue(context);
        }
        return mZIndex;
    }

    @Nullable protected LayoutComponentContent mContent = null;

    // Should be removed after ImageLayout is in
    private static final boolean USE_IMAGE_TEMP_FIX = false;

    /** Set canvas operations op on this component */
    public void setCanvasOperations(@Nullable CanvasOperations operations) {
        mDrawContentOperations = operations;
    }

    /** Returns the canvas operations for draw content if defined */
    public @Nullable CanvasOperations getCanvasOperations() {
        return mDrawContentOperations;
    }

    /** Allow override of the behavior */
    protected void getComponentsData(
            @NonNull LayoutComponentContent content, @NonNull ArrayList<Operation> data) {
        content.getData(data);
    }

    @Override
    public void inflate() {
        for (Operation op : mList) {
            if (op instanceof ComponentModifiers) {
                return;
            }
        }
        ArrayList<Operation> data = new ArrayList<>();
        ArrayList<Operation> supportedOperations = new ArrayList<>();

        mChildrenComponents.clear();
        mComponentModifiers.clear();
        mWidthModifier = null;
        mHeightModifier = null;
        mZIndexModifier = null;
        mGraphicsLayerModifier = null;
        mPropertyBundle = null;
        mComputedLayoutModifiers = null;
        mHasDynamicPosition = false;
        mHasDynamicSize = false;
        mZIndexSortDirty = true;
        mHorizontalScrollDelegate = null;
        mVerticalScrollDelegate = null;

        for (Operation op : mList) {
            if (op instanceof LayoutComponentContent) {
                mContent = (LayoutComponentContent) op;
                mContent.mParent = this;
                LayoutComponentContent content = (LayoutComponentContent) op;
                content.getComponents(mChildrenComponents);
                if (USE_IMAGE_TEMP_FIX) {
                    if (mChildrenComponents.isEmpty() && !mContent.mList.isEmpty()) {
                        CanvasContent canvasContent =
                                new CanvasContent(-1, 0f, 0f, 0f, 0f, this, -1);
                        for (Operation opc : mContent.mList) {
                            if (opc instanceof BitmapData) {
                                canvasContent.mList.add(opc);
                                int w = ((BitmapData) opc).getWidth();
                                int h = ((BitmapData) opc).getHeight();
                                canvasContent.setWidth(w);
                                canvasContent.setHeight(h);
                            } else {
                                if (!((opc instanceof MatrixTranslate)
                                        || (opc instanceof MatrixSave)
                                        || (opc instanceof MatrixRestore))) {
                                    canvasContent.mList.add(opc);
                                }
                            }
                        }
                        if (!canvasContent.mList.isEmpty()) {
                            mContent.mList.clear();
                            mChildrenComponents.add(canvasContent);
                            canvasContent.inflate();
                        }
                    } else {
                        getComponentsData(content, data);
                    }
                } else {
                    getComponentsData(content, data);
                }
            } else if (op instanceof ModifierOperation) {
                // TODO: refactor to introduce a common interface
                // for the setParent() calls
                if (op instanceof ComponentVisibilityOperation) {
                    ((ComponentVisibilityOperation) op).setParent(this);
                }
                if (op instanceof PaddingModifierOperation) {
                    ((PaddingModifierOperation) op).setParent(this);
                }
                if (op instanceof DimensionInModifierOperation) {
                    ((DimensionInModifierOperation) op).setParent(this);
                }
                if (op instanceof DimensionModifierOperation) {
                    ((DimensionModifierOperation) op).setParent(this);
                }
                if (op instanceof AlignByModifierOperation) {
                    ((AlignByModifierOperation) op).setParent(this);
                }
                if (op instanceof LayoutComputeOperation) {
                    addComputedLayoutModifier((LayoutComputeOperation) op);
                }
                if (op instanceof ScrollModifierOperation) {
                    ((ScrollModifierOperation) op).inflate(this);
                }
                if (op instanceof ScrollModifierOperation2) {
                    ((ScrollModifierOperation2) op).inflate(this);
                }
                mComponentModifiers.add((ModifierOperation) op);
            } else if (op instanceof ComponentModifiers) {
                ComponentModifiers collapsedModifiers = (ComponentModifiers) op;
                for (ModifierOperation modifier : collapsedModifiers.getModifiersList()) {
                    if (modifier instanceof ComponentVisibilityOperation) {
                        ((ComponentVisibilityOperation) modifier).setParent(this);
                    }
                    if (modifier instanceof PaddingModifierOperation) {
                        ((PaddingModifierOperation) modifier).setParent(this);
                    }
                    if (modifier instanceof DimensionInModifierOperation) {
                        ((DimensionInModifierOperation) modifier).setParent(this);
                    }
                    if (modifier instanceof DimensionModifierOperation) {
                        ((DimensionModifierOperation) modifier).setParent(this);
                    }
                    if (modifier instanceof AlignByModifierOperation) {
                        ((AlignByModifierOperation) modifier).setParent(this);
                    }
                    if (modifier instanceof LayoutComputeOperation) {
                        addComputedLayoutModifier((LayoutComputeOperation) modifier);
                    }
                    if (modifier instanceof ScrollModifierOperation) {
                        ((ScrollModifierOperation) modifier).inflate(this);
                    }
                    if (modifier instanceof ScrollModifierOperation2) {
                        ((ScrollModifierOperation2) modifier).inflate(this);
                    }
                    mComponentModifiers.add(modifier);
                }
            } else if (op instanceof ComponentData) {
                supportedOperations.add(op);
                // TODO: remove
                if (op instanceof TouchListener) {
                    ((TouchListener) op).setComponent(this);
                }
                if (op instanceof LayoutComputeOperation) {
                    ((LayoutComputeOperation) op).setParent(this);
                }
            } else if (op instanceof Component) {
                if (!mChildrenComponents.contains(op)) {
                    mChildrenComponents.add((Component) op);
                }
            } else {
                // nothing
            }
        }

        mList.clear();
        mList.addAll(data);
        mList.addAll(supportedOperations);
        for (Operation op : mList) {
            // TODO: this probably should be moved to a setParent call
            if (op instanceof ComponentValue) {
                ComponentValue componentValue = (ComponentValue) op;
                componentValue.setComponentId(getComponentId());
            }
            if (op instanceof PropertyBundleLookupOperation) {
                PropertyBundleLookupOperation lookupOp = (PropertyBundleLookupOperation) op;
                if (lookupOp.getComponentId() == SELF_COMPONENT_ID
                        || (mContent != null
                                && lookupOp.getComponentId() == mContent.getComponentId())) {
                    lookupOp.setComponentId(getComponentId());
                }
            }
            if (op instanceof TouchListener) {
                ((TouchListener) op).setComponent(this);
            }
            if (op instanceof LayoutComputeOperation) {
                ((LayoutComputeOperation) op).setParent(this);
            }
        }
        mList.add(mComponentModifiers);
        mChildrenHaveZIndex = false;
        mChildrenHaveDynamicZIndex = false;
        for (Component c : mChildrenComponents) {
            c.mParent = this;
            mList.add(c);
            if (c instanceof LayoutComponent && ((LayoutComponent) c).mZIndexModifier != null) {
                mChildrenHaveZIndex = true;
                if (((LayoutComponent) c).mZIndexModifier.isVariable()) {
                    mChildrenHaveDynamicZIndex = true;
                }
            }
        }
        if (mChildrenHaveZIndex) {
            int count = mChildrenComponents.size();
            mSortedZIndexChildren = new ArrayList<>(mChildrenComponents);
            if (mChildrenHaveDynamicZIndex) {
                mLastZIndices = new float[count];
                mZIndexSortDirty = true;
            } else {
                mLastZIndices = null;
                stableSortByZIndex(mSortedZIndexChildren);
                mZIndexSortDirty = false;
            }
        } else {
            mSortedZIndexChildren = null;
            mLastZIndices = null;
            mZIndexSortDirty = false;
        }

        mX = 0f;
        mY = 0f;
        mPaddingLeft = 0f;
        mPaddingTop = 0f;
        mPaddingRight = 0f;
        mPaddingBottom = 0f;

        DimensionInModifierOperation widthInConstraints = null;
        DimensionInModifierOperation heightInConstraints = null;

        for (OperationInterface op : mComponentModifiers.getModifiersList()) {
            if (op instanceof PaddingModifierOperation) {
                // We are accumulating padding modifiers to compute the margin
                // until we hit a dimension; the computed padding for the
                // content simply accumulate all the padding modifiers.
                float left = ((PaddingModifierOperation) op).getLeft();
                float right = ((PaddingModifierOperation) op).getRight();
                float top = ((PaddingModifierOperation) op).getTop();
                float bottom = ((PaddingModifierOperation) op).getBottom();
                mPaddingLeft += left;
                mPaddingTop += top;
                mPaddingRight += right;
                mPaddingBottom += bottom;
            } else if (op instanceof WidthModifierOperation && mWidthModifier == null) {
                mWidthModifier = (WidthModifierOperation) op;
            } else if (op instanceof HeightModifierOperation && mHeightModifier == null) {
                mHeightModifier = (HeightModifierOperation) op;
            } else if (op instanceof WidthInModifierOperation) {
                widthInConstraints = (WidthInModifierOperation) op;
            } else if (op instanceof HeightInModifierOperation) {
                heightInConstraints = (HeightInModifierOperation) op;
            } else if (op instanceof DimensionConstraintsModifierOperation) {
                DimensionConstraintsModifierOperation dc =
                        (DimensionConstraintsModifierOperation) op;
                if (dc.getType() == HORIZONTAL_CONSTRAINTS
                        || dc.getType() == REQUIRED_HORIZONTAL_CONSTRAINTS) {
                    widthInConstraints = dc;
                } else if (dc.getType() == VERTICAL_CONSTRAINTS
                        || dc.getType() == REQUIRED_VERTICAL_CONSTRAINTS) {
                    heightInConstraints = dc;
                }
            } else if (op instanceof ZIndexModifierOperation) {
                mZIndexModifier = (ZIndexModifierOperation) op;
            } else if (op instanceof GraphicsLayerModifierOperation) {
                mGraphicsLayerModifier = (GraphicsLayerModifierOperation) op;
            } else if (op instanceof AnimationSpec) {
                mAnimationSpec = (AnimationSpec) op;
                mAnimationId = mAnimationSpec.getAnimationId();
            } else if (op instanceof ScrollDelegate) {
                ScrollDelegate scrollDelegate = (ScrollDelegate) op;
                if (scrollDelegate.handlesHorizontalScroll()) {
                    mHorizontalScrollDelegate = scrollDelegate;
                }
                if (scrollDelegate.handlesVerticalScroll()) {
                    mVerticalScrollDelegate = scrollDelegate;
                }
            } else if (op instanceof PropertyBundleModifierOperation) {
                mPropertyBundle = (PropertyBundleModifierOperation) op;
            }
        }
        // Attach property bundle listener modifiers after mPropertyBundle is resolved
        // from mComponentModifiers so listeners register on the declared bundle if present.
        for (ModifierOperation op : mComponentModifiers.getModifiersList()) {
            if (op instanceof PropertyBundleListenerOperation) {
                ((PropertyBundleListenerOperation) op).attachToComponent(this);
            }
        }
        if (mWidthModifier == null) {
            mWidthModifier = new WidthModifierOperation(DimensionModifierOperation.Type.WRAP);
        }
        if (mHeightModifier == null) {
            mHeightModifier = new HeightModifierOperation(DimensionModifierOperation.Type.WRAP);
        }
        if (widthInConstraints != null) {
            mWidthModifier.setWidthIn(widthInConstraints);
        }
        if (heightInConstraints != null) {
            mHeightModifier.setHeightIn(heightInConstraints);
        }

        if (mAnimationSpec != AnimationSpec.DEFAULT) {
            for (int i = 0; i < mChildrenComponents.size(); i++) {
                Component c = mChildrenComponents.get(i);
                if (c != null && c.getAnimationSpec() == AnimationSpec.DEFAULT) {
                    c.setAnimationSpec(mAnimationSpec);
                }
            }
        }

        setWidth(computeModifierDefinedWidth(null, true));
        setHeight(computeModifierDefinedHeight(null, true));
    }

    @NonNull
    @Override
    public String toString() {
        return "UNKNOWN LAYOUT_COMPONENT";
    }

    private final float @NonNull [] mContentFrameScratch = new float[4];

    /**
     * Resolves this component's live content frame into the reusable scratch array
     * {@code [originX, originY, contentWidth, contentHeight]}, honoring compositional modifier
     * frames when present and falling back to padding-inset bounds otherwise.
     */
    public float @NonNull [] resolveContentFrame(@NonNull RemoteContext context) {
        if (mComponentModifiers.hasLayoutFrames()) {
            mComponentModifiers.getContentLiveOrigin(context, mContentFrameScratch);
            mContentFrameScratch[2] = mComponentModifiers.getLayoutContentWidth();
            mContentFrameScratch[3] = mComponentModifiers.getLayoutContentHeight();
        } else {
            mContentFrameScratch[0] = mPaddingLeft;
            mContentFrameScratch[1] = mPaddingTop;
            mContentFrameScratch[2] = mWidth - mPaddingLeft - mPaddingRight;
            mContentFrameScratch[3] = mHeight - mPaddingTop - mPaddingBottom;
        }
        return mContentFrameScratch;
    }

    @Override
    public boolean contains(@NonNull RemoteContext context, float x, float y) {
        if (!mComponentModifiers.hasLayoutFrames()) {
            return super.contains(context, x, y);
        }
        mLocation[0] = 0f;
        mLocation[1] = 0f;
        getLocationInWindow(context, mLocation, true);
        float localX = x - mLocation[0];
        float localY = y - mLocation[1];
        if (localX >= 0f && localX < mWidth && localY >= 0f && localY < mHeight) {
            return true;
        }
        return mComponentModifiers.containsInteractiveFrame(context, localX, localY);
    }

    @Override
    public void getLocationInWindow(
            @NonNull RemoteContext context, float @NonNull [] value, boolean forSelf) {
        if (context.getTouchVersion() == LayoutManager.FIX_TOUCH_EVENT) {
            value[0] += mX;
            value[1] += mY;
            if (mComponentModifiers.hasLayoutFrames()) {
                if (!forSelf) {
                    mComponentModifiers.getContentLiveOrigin(context, mContentFrameScratch);
                    value[0] += mContentFrameScratch[0] + getScrollX();
                    value[1] += mContentFrameScratch[1] + getScrollY();
                }
            } else {
                if (LayoutManager.isCompositionalMeasure(context)
                        && mComponentModifiers.hasOffsetModifier()) {
                    ArrayList<ModifierOperation> modifiers = mComponentModifiers.getModifiersList();
                    for (int i = 0; i < modifiers.size(); i++) {
                        ModifierOperation op = modifiers.get(i);
                        if (op instanceof OffsetModifierOperation) {
                            OffsetModifierOperation offsetModifier = (OffsetModifierOperation) op;
                            value[0] += offsetModifier.getResolvedX(context);
                            value[1] += offsetModifier.getResolvedY(context);
                        }
                    }
                }
                if (!forSelf) {
                    value[0] += mPaddingLeft + getScrollX();
                    value[1] += mPaddingTop + getScrollY();
                }
            }
        } else {
            value[0] += mX + mPaddingLeft;
            value[1] += mY + mPaddingTop;
        }
        if (mParent != null) {
            mParent.getLocationInWindow(context, value, false);
        }
    }

    @Override
    public float getScrollX() {
        if (mHorizontalScrollDelegate != null) {
            return mHorizontalScrollDelegate.getScrollX(mScrollX);
        }
        return mScrollX;
    }

    public void setScrollX(float value) {
        mScrollX = value;
    }

    @Override
    public float getScrollY() {
        if (mVerticalScrollDelegate != null) {
            return mVerticalScrollDelegate.getScrollY(mScrollY);
        }
        return mScrollY;
    }

    public void setScrollY(float value) {
        mScrollY = value;
    }

    /**
     * Paint the component content. Used by the DrawContent operation. (back out mX/mY -- TODO:
     * refactor paintingComponent instead, to not include mX/mY etc.)
     *
     * @param context painting context
     */
    public void drawContent(@NonNull PaintContext context) {
        context.save();
        context.translate(-mX, -mY);
        // Skip modifiers here because they are already applied in paintingComponent
        // before calling mDrawContentOperations.
        internalPaintingComponent(context, /* skipModifiers= */ true);
        context.restore();
    }

    /** Scratch map for graphics-layer attributes; allocated on first use. */
    @Nullable private HashMap<Integer, Object> mCachedAttributes;

    /** Returns the (lazily created) scratch map used to pass graphics-layer attributes. */
    protected final @NonNull HashMap<Integer, Object> cachedAttributes() {
        if (mCachedAttributes == null) {
            mCachedAttributes = new HashMap<>();
        }
        return mCachedAttributes;
    }

    /** This allow subclasses to handle the list of operations differently */
    protected void handleOperations(
            @NonNull RemoteContext context, @NonNull ArrayList<Operation> operations) {
        // nothing here
    }

    @Override
    public void paintingComponent(@NonNull PaintContext context) {
        if (mDrawContentOperations != null) {
            context.save();
            context.translate(mX, mY);
            mComponentModifiers.paint(context);
            if (mComponentModifiers.hasLayoutFrames() && mComponentModifiers.hasOffsetModifier()) {
                mComponentModifiers.getOffsetBeforeDrawContent(
                        context.getContext(), mContentFrameScratch);
                float offX = mContentFrameScratch[0];
                float offY = mContentFrameScratch[1];
                if (offX != 0f || offY != 0f) {
                    context.translate(offX, offY);
                }
            }
            mDrawContentOperations.paint(context);
            context.restore();
            return;
        }
        internalPaintingComponent(context, /* skipModifiers= */ false);
    }

    private void internalPaintingComponent(@NonNull PaintContext context, boolean skipModifiers) {
        Component prev = context.getContext().mLastComponent;
        RemoteContext remoteContext = context.getContext();

        remoteContext.mLastComponent = this;
        context.save();
        context.translate(mX, mY);
        if (context.isVisualDebug()) {
            debugBox(this, context);
        }
        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        if (mGraphicsLayerModifier != null) {
            if (compositional) {
                // Evaluate variable-bound attributes before filling in Frame-1 layer attributes.
                mGraphicsLayerModifier.paint(context);
            }
            context.startGraphicsLayer((int) getWidth(), (int) getHeight());
            HashMap<Integer, Object> attributes = cachedAttributes();
            attributes.clear();
            mGraphicsLayerModifier.fillInAttributes(attributes);
            context.setGraphicsLayer(attributes);
        }
        mComponentModifiers.layout(remoteContext, this, getWidth(), getHeight());
        // Canvas already does its own handling of internal operations
        if (!(this instanceof CanvasLayout)) {
            for (Operation op : mList) {
                if (op instanceof ComponentModifiers) {
                    continue;
                }
                if (!(op instanceof ComponentData)) {
                    continue;
                }
                if (op instanceof VariableSupport && op.isDirty()) {
                    ((VariableSupport) op).updateVariables(remoteContext);
                }
                op.apply(remoteContext);
            }
        }
        if (!skipModifiers) {
            mComponentModifiers.paint(context);
        }
        float[] contentFrame = resolveContentFrame(remoteContext);
        float tx = contentFrame[0] + getScrollX();
        float ty = contentFrame[1] + getScrollY();
        if (skipModifiers
                && mComponentModifiers.hasLayoutFrames()
                && mComponentModifiers.hasOffsetModifier()) {
            mComponentModifiers.getOffsetBeforeDrawContent(remoteContext, mContentFrameScratch);
            tx -= mContentFrameScratch[0];
            ty -= mContentFrameScratch[1];
        }
        context.translate(tx, ty);
        handleOperations(remoteContext, mList);
        if (mHorizontalScrollDelegate != null) {
            context.save();
            mHorizontalScrollDelegate.applyEdgeEffect(context, this, ScrollingEdgeEffect.PRE_DRAW);
        }
        if (mVerticalScrollDelegate != null) {
            context.save();
            mVerticalScrollDelegate.applyEdgeEffect(context, this, ScrollingEdgeEffect.PRE_DRAW);
        }
        if (mChildrenHaveZIndex) {
            ArrayList<Component> sorted;
            if (compositional) {
                sorted = getSortedZIndexChildren(remoteContext);
            } else {
                sorted = new ArrayList<Component>(mChildrenComponents);
                sorted.sort((a, b) -> (int) (a.getZIndex() - b.getZIndex()));
            }
            for (int i = 0; i < sorted.size(); i++) {
                Component child = sorted.get(i);
                if (child.isDirty() && child instanceof VariableSupport) {
                    child.updateVariables(context.getContext());
                    child.markNotDirty();
                }
                remoteContext.incrementOpCount();
                child.paint(context);
            }
        } else {
            for (Component child : mChildrenComponents) {
                if (child.isDirty() && child instanceof VariableSupport) {
                    child.updateVariables(context.getContext());
                    child.markNotDirty();
                }
                remoteContext.incrementOpCount();
                child.paint(context);
            }
        }
        if (!compositional && mGraphicsLayerModifier != null) {
            context.endGraphicsLayer();
        }
        if (mHorizontalScrollDelegate != null) {
            mHorizontalScrollDelegate.applyEdgeEffect(context, this, ScrollingEdgeEffect.POST_DRAW);
            context.restore();
        }
        if (mVerticalScrollDelegate != null) {
            mVerticalScrollDelegate.applyEdgeEffect(context, this, ScrollingEdgeEffect.POST_DRAW);
            context.restore();
        }
        if (compositional && mGraphicsLayerModifier != null) {
            // End graphics layer after restoring inner scroll save() frames (LIFO nesting).
            context.endGraphicsLayer();
        }
        context.translate(-tx, -ty);
        context.restore();
        context.getContext().mLastComponent = prev;
    }

    @Override
    public void updateVariables(@NonNull RemoteContext context) {
        Component prev = context.mLastComponent;
        context.mLastComponent = this;
        super.updateVariables(context);
        for (ModifierOperation op : mComponentModifiers.getModifiersList()) {
            if (op.isDirty() && op instanceof VariableSupport) {
                ((VariableSupport) op).updateVariables(context);
            }
        }
        updatePadding();
        context.mLastComponent = prev;
    }

    /** Recomputes aggregated padding and invalidates layout on dynamic padding changes. */
    public void onPaddingUpdated() {
        updatePadding();
        invalidateMeasure();
    }

    /** Recomputes aggregated padding from current modifier values without invalidating. */
    public void updatePaddingFromModifiers() {
        updatePadding();
    }

    private void updatePadding() {
        mPaddingLeft = 0f;
        mPaddingTop = 0f;
        mPaddingRight = 0f;
        mPaddingBottom = 0f;
        for (ModifierOperation op : mComponentModifiers.getModifiersList()) {
            if (op instanceof PaddingModifierOperation) {
                PaddingModifierOperation padding = (PaddingModifierOperation) op;
                mPaddingLeft += padding.getLeft();
                mPaddingTop += padding.getTop();
                mPaddingRight += padding.getRight();
                mPaddingBottom += padding.getBottom();
            }
        }
    }

    /** Traverse the modifiers to compute indicated dimension */
    public float computeModifierDefinedWidth(@Nullable RemoteContext context) {
        return computeModifierDefinedWidth(context, false);
    }

    /** Traverse the modifiers to compute indicated dimension */
    public float computeModifierDefinedWidth(@Nullable RemoteContext context, boolean isMin) {
        float s = 0f;
        float e = 0f;
        float w = 0f;
        boolean dirty = false;
        for (OperationInterface c : mComponentModifiers.getModifiersList()) {
            if (context != null && c.isDirty() && c instanceof VariableSupport) {
                ((VariableSupport) c).updateVariables(context);
                c.markNotDirty();
                dirty = true;
            }
            if (c instanceof WidthModifierOperation) {
                WidthModifierOperation o = (WidthModifierOperation) c;
                if (o.getType() == DimensionModifierOperation.Type.EXACT
                        || o.getType() == DimensionModifierOperation.Type.EXACT_DP) {
                    float value = o.getValue();
                    w = Float.isFinite(value) ? value : 0f;
                } else if (o.getType() == DimensionModifierOperation.Type.FILL
                        || o.getType() == DimensionModifierOperation.Type.FILL_PARENT_MAX_WIDTH) {
                    w = isMin ? 0f : Float.MAX_VALUE;
                }
                DimensionInModifierOperation widthIn = o.getWidthIn();
                if (widthIn != null && !LayoutManager.isCompositionalMeasure(context)) {
                    float min = widthIn.getMin();
                    if (Float.isFinite(min)) {
                        w = Math.max(w, min);
                    }
                }
                break;
            }
            if (c instanceof PaddingModifierOperation) {
                PaddingModifierOperation pop = (PaddingModifierOperation) c;
                s += pop.getLeft();
                e += pop.getRight();
            }
        }
        if (dirty) {
            updatePadding();
        }
        return s + w + e;
    }

    /** Applies width constraints from modifiers to the specified width dimension. */
    public float applyWidthConstraints(float width) {
        if (mWidthModifier == null) {
            return width;
        }
        DimensionInModifierOperation widthIn = mWidthModifier.getWidthIn();
        if (widthIn == null) {
            return width;
        }
        return widthIn.applyWidthConstraint(width);
    }

    /** Applies height constraints from modifiers to the specified height dimension. */
    public float applyHeightConstraints(float height) {
        if (mHeightModifier == null) {
            return height;
        }
        DimensionInModifierOperation heightIn = mHeightModifier.getHeightIn();
        if (heightIn == null) {
            return height;
        }
        return heightIn.applyHeightConstraint(height);
    }

    /**
     * Traverse the modifiers to compute padding width
     *
     * @param padding output start and end padding values
     * @return padding width
     */
    public float computeModifierDefinedPaddingWidth(float @NonNull [] padding) {
        float s = 0f;
        float e = 0f;
        for (OperationInterface c : mComponentModifiers.getModifiersList()) {
            if (c instanceof PaddingModifierOperation) {
                PaddingModifierOperation pop = (PaddingModifierOperation) c;
                s += pop.getLeft();
                e += pop.getRight();
            }
        }
        padding[0] = s;
        padding[1] = e;
        return s + e;
    }

    /** Traverse the modifiers to compute indicated dimension */
    public float computeModifierDefinedHeight(@Nullable RemoteContext context) {
        return computeModifierDefinedHeight(context, false);
    }

    /** Traverse the modifiers to compute indicated dimension */
    public float computeModifierDefinedHeight(@Nullable RemoteContext context, boolean isMin) {
        float t = 0f;
        float b = 0f;
        float h = 0f;
        boolean dirty = false;
        for (OperationInterface c : mComponentModifiers.getModifiersList()) {
            if (context != null && c.isDirty() && c instanceof VariableSupport) {
                ((VariableSupport) c).updateVariables(context);
                c.markNotDirty();
                dirty = true;
            }
            if (c instanceof HeightModifierOperation) {
                HeightModifierOperation o = (HeightModifierOperation) c;
                if (o.getType() == DimensionModifierOperation.Type.EXACT
                        || o.getType() == DimensionModifierOperation.Type.EXACT_DP) {
                    float value = o.getValue();
                    h = Float.isFinite(value) ? value : 0f;
                } else if (o.getType() == DimensionModifierOperation.Type.FILL
                        || o.getType() == DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT) {
                    h = isMin ? 0f : Float.MAX_VALUE;
                }
                DimensionInModifierOperation heightIn = o.getHeightIn();
                if (heightIn != null && !LayoutManager.isCompositionalMeasure(context)) {
                    float min = heightIn.getMin();
                    if (Float.isFinite(min)) {
                        h = Math.max(h, min);
                    }
                }
                break;
            }
            if (c instanceof PaddingModifierOperation) {
                PaddingModifierOperation pop = (PaddingModifierOperation) c;
                t += pop.getTop();
                b += pop.getBottom();
            }
        }
        if (dirty) {
            updatePadding();
        }
        return t + h + b;
    }

    /**
     * Traverse the modifiers to compute padding height
     *
     * @param padding output top and bottom padding values
     * @return padding height
     */
    public float computeModifierDefinedPaddingHeight(float @NonNull [] padding) {
        float t = 0f;
        float b = 0f;
        for (OperationInterface c : mComponentModifiers.getModifiersList()) {
            if (c instanceof PaddingModifierOperation) {
                PaddingModifierOperation pop = (PaddingModifierOperation) c;
                t += pop.getTop();
                b += pop.getBottom();
            }
        }
        padding[0] = t;
        padding[1] = b;
        return t + b;
    }

    @NonNull
    public ComponentModifiers getComponentModifiers() {
        return mComponentModifiers;
    }

    @NonNull
    public ArrayList<Component> getChildrenComponents() {
        return mChildrenComponents;
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        super.serialize(serializer);
        serializer
                .addTags(SerializeTags.LAYOUT_COMPONENT)
                .add("paddingLeft", mPaddingLeft)
                .add("paddingRight", mPaddingRight)
                .add("paddingTop", mPaddingTop)
                .add("paddingBottom", mPaddingBottom);
    }

    @Override
    public <T> @Nullable T selfOrModifier(@NonNull Class<T> operationClass) {
        if (operationClass.isInstance(this)) {
            return operationClass.cast(this);
        }

        for (ModifierOperation op : mComponentModifiers.getModifiersList()) {
            if (operationClass.isInstance(op)) {
                return operationClass.cast(op);
            }
        }

        return null;
    }

    /**
     * Read the operation from the buffer
     *
     * @param buffer
     * @param operations
     */
    public static void read(@NonNull WireBuffer buffer, @NonNull List<Operation> operations) {
        int componentId = buffer.declareId();
        int animationId = buffer.declareId();
        float x = buffer.readFloat();
        float y = buffer.readFloat();
        float width = buffer.readFloat();
        float height = buffer.readFloat();
        operations.add(new LayoutComponent(null, componentId, animationId, x, y, width, height));
    }

    /** Returns {@code mDrawContentOperations}. */
    public @Nullable CanvasOperations getDrawContentOperations() {
        return mDrawContentOperations;
    }

    /** Returns {@code mContent}. */
    public @Nullable LayoutComponentContent getLayoutContent() {
        return mContent;
    }
}
