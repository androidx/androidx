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
package androidx.compose.remote.core.operations.layout.managers;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.policies.BaseModernMeasurePolicy;
import androidx.compose.remote.core.operations.layout.managers.policies.CompositionalMeasurePolicy;
import androidx.compose.remote.core.operations.layout.managers.policies.EnforceConstraintsMeasurePolicy;
import androidx.compose.remote.core.operations.layout.managers.policies.InlineExpressionMeasurePolicy;
import androidx.compose.remote.core.operations.layout.managers.policies.InsetWrapMeasurePolicy;
import androidx.compose.remote.core.operations.layout.managers.policies.LegacyMeasurePolicy;
import androidx.compose.remote.core.operations.layout.managers.policies.MeasurePolicy;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure;
import androidx.compose.remote.core.operations.layout.measure.Measurable;
import androidx.compose.remote.core.operations.layout.measure.MeasurePass;
import androidx.compose.remote.core.operations.layout.measure.Size;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;

/** Base class for layout managers -- resizable components. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class LayoutManager extends LayoutComponent implements Measurable {

    private final @NonNull Size mCachedWrapSize = new Size(0f, 0f);
    private @Nullable ArrayList<Component> mPriorityOrderedChildren = null;
    private boolean mPriorityOrderComputed = false;
    private boolean mPriorityOrderFloatCompare = false;
    private int mPriorityOrderOrientation = -1;
    private int mPriorityOrderChildCount = -1;
    private @Nullable ArrayList<Operation> mVariableOperations = null;
    private int mVariableOperationsListSize = -1;

    /**
     * Precomputes and caches the priority-ordered children list for a collapsible container. Since
     * the child list and {@code CollapsiblePriorityModifierOperation} values are fixed at
     * inflation, subsequent measure passes reuse the cached order in O(1) without sorting or
     * allocating.
     */
    protected void cachePriorityOrderedChildren(int orientation) {
        mPriorityOrderComputed = false;
        getPriorityOrderedChildren(orientation, true);
    }

    /**
     * Returns children ordered by collapsible priority for {@code orientation}, caching the result
     * so repeated measure passes neither re-sort nor allocate. Returns {@code mChildrenComponents}
     * directly when no child has a priority modifier for {@code orientation}.
     */
    public @NonNull ArrayList<Component> getPriorityOrderedChildren(
            int orientation, boolean useFloatCompare) {
        int childCount = mChildrenComponents.size();
        if (mPriorityOrderComputed
                && mPriorityOrderOrientation == orientation
                && mPriorityOrderChildCount == childCount
                && (mPriorityOrderedChildren == null
                        || mPriorityOrderFloatCompare == useFloatCompare)) {
            return mPriorityOrderedChildren != null
                    ? mPriorityOrderedChildren
                    : mChildrenComponents;
        }

        boolean hasPriorities = false;
        for (int i = 0; i < childCount; i++) {
            Component child = mChildrenComponents.get(i);
            if (child instanceof LayoutComponent
                    && ((LayoutComponent) child)
                                    .getComponentModifiers()
                                    .getCollapsiblePriorityModifier(orientation)
                            != null) {
                hasPriorities = true;
                break;
            }
        }

        mPriorityOrderComputed = true;
        mPriorityOrderOrientation = orientation;
        mPriorityOrderChildCount = childCount;
        mPriorityOrderFloatCompare = useFloatCompare;

        if (!hasPriorities) {
            mPriorityOrderedChildren = null;
            return mChildrenComponents;
        }
        if (mPriorityOrderedChildren == null) {
            mPriorityOrderedChildren = new ArrayList<>(childCount);
        }
        CollapsiblePriority.sortInto(
                mChildrenComponents, mPriorityOrderedChildren, orientation, useFloatCompare);
        return mPriorityOrderedChildren;
    }

    @SuppressWarnings("UnusedVariable")
    private static final int INSET_WRAP_MEASURE = 2;

    @SuppressWarnings("UnusedVariable")
    private static final int INLINE_EXPRESSION_MEASURE = 3;
    public static final int ENFORCE_CONSTRAINTS = 4;
    public static final int COMPOSITIONAL_MEASURE = 5;

    public static final int DEFAULT_MEASURE_TYPE = COMPOSITIONAL_MEASURE;

    /** Returns true if the given measure version uses the compositional layout engine. */
    public static boolean isCompositionalMeasure(int measureVersion) {
        return measureVersion >= COMPOSITIONAL_MEASURE;
    }

    /** Returns true if {@code document} uses the compositional layout engine. */
    public static boolean isCompositionalMeasure(@Nullable CoreDocument document) {
        return document != null && document.getMeasureVersion() >= COMPOSITIONAL_MEASURE;
    }

    /** Returns true if {@code context}'s document uses the compositional layout engine. */
    public static boolean isCompositionalMeasure(@Nullable RemoteContext context) {
        return context != null && isCompositionalMeasure(context.getDocument());
    }

    /** Returns true if {@code context} uses the compositional layout engine. */
    public static boolean isCompositionalMeasure(@Nullable PaintContext context) {
        return context != null && context.getMeasureVersion() >= COMPOSITIONAL_MEASURE;
    }

    public static final int FIX_TOUCH_EVENT = 1;
    public static final int DEFAULT_TOUCH_VERSION = FIX_TOUCH_EVENT;

    public LayoutManager(
            @Nullable Component parent,
            int componentId,
            int animationId,
            float x,
            float y,
            float width,
            float height) {
        super(parent, componentId, animationId, x, y, width, height);
    }

    /**
     * Allows layout managers to override elements visibility
     *
     * @param selfWidth intrinsic width of the layout manager content
     * @param selfHeight intrinsic height of the layout manager content
     * @param measure measure pass
     */
    public boolean applyVisibility(
            float selfWidth, float selfHeight, @NonNull MeasurePass measure) {
        return false;
    }

    /** Implemented by subclasses to provide a layout/measure pass */
    public void internalLayoutMeasure(@NonNull PaintContext context, @NonNull MeasurePass measure) {
        // nothing here
    }

    /** Subclasses can implement this to provide wrap sizing */
    public void computeWrapSize(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            boolean horizontalWrap,
            boolean verticalWrap,
            @NonNull MeasurePass measure,
            @NonNull Size size) {
        // nothing here
    }

    /** Computes wrap size for this layout manager and returns the measured size. */
    public @NonNull Size runComputeWrapSize(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            boolean horizontalWrap,
            boolean verticalWrap,
            @NonNull MeasurePass measure) {
        mCachedWrapSize.setWidth(0f);
        mCachedWrapSize.setHeight(0f);
        computeWrapSize(
                context,
                minWidth,
                maxWidth,
                minHeight,
                maxHeight,
                horizontalWrap,
                verticalWrap,
                measure,
                mCachedWrapSize);
        return mCachedWrapSize;
    }

    @Override
    public float minIntrinsicHeight(@NonNull RemoteContext context) {
        float height = computeModifierDefinedHeight(context, true);
        if (LayoutManager.isCompositionalMeasure(context)
                && mHeightModifier != null
                && mHeightModifier.isExact()) {
            return height;
        }
        for (Component c : mChildrenComponents) {
            height = Math.max(c.minIntrinsicHeight(context), height);
        }
        return height;
    }

    @Override
    public float minIntrinsicWidth(@NonNull RemoteContext context) {
        float width = computeModifierDefinedWidth(context, true);
        if (LayoutManager.isCompositionalMeasure(context)
                && mWidthModifier != null
                && mWidthModifier.isExact()) {
            return width;
        }
        for (Component c : mChildrenComponents) {
            width = Math.max(c.minIntrinsicWidth(context), width);
        }
        return width;
    }

    /** Subclasses can implement this when not in wrap sizing */
    public void computeSize(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure) {
        // nothing here
    }

    protected boolean childrenHaveHorizontalWeights() {
        for (Component c : mChildrenComponents) {
            if (c instanceof LayoutManager) {
                LayoutManager m = (LayoutManager) c;
                if (m.getWidthModifier() != null && m.getWidthModifier().hasWeight()) {
                    return true;
                }
            }
        }
        return false;
    }

    protected boolean childrenHaveVerticalWeights() {
        for (Component c : mChildrenComponents) {
            if (c instanceof LayoutManager) {
                LayoutManager m = (LayoutManager) c;
                if (m.getHeightModifier() != null && m.getHeightModifier().hasWeight()) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean isInHorizontalFill() {
        return mWidthModifier.isFill();
    }

    public boolean isInFillParentMaxWidth() {
        return mWidthModifier.isFillParentMaxWidth();
    }

    public boolean isInVerticalFill() {
        return mHeightModifier.isFill();
    }

    public boolean isInFillParentMaxHeight() {
        return mHeightModifier.isFillParentMaxHeight();
    }

    /** Updates component variables and applies operations based on measured dimensions. */
    public void updateComponentValues(
            @NonNull PaintContext context, float measuredWidth, float measuredHeight) {
        boolean hasValues = hasComponentValues();
        boolean hasDynamic = hasDynamicComputes();
        if (!hasValues && !hasDynamic) {
            return;
        }
        RemoteContext remoteContext = context.getContext();
        Component prev = remoteContext.mLastComponent;
        remoteContext.mLastComponent = this;
        if (hasValues) {
            updateComponentValues(remoteContext, measuredWidth, measuredHeight);
        }
        if (hasDynamic) {
            applyDirtyVariableOperations(remoteContext);
        }
        remoteContext.mLastComponent = prev;
    }

    /** Re-evaluates dirty {@link VariableSupport} operations in this layout's operation list. */
    public void flushDirtyVariableOperations(@NonNull RemoteContext remoteContext) {
        if (!hasDynamicComputes()) {
            return;
        }
        Component prev = remoteContext.mLastComponent;
        remoteContext.mLastComponent = this;
        applyDirtyVariableOperations(remoteContext);
        remoteContext.mLastComponent = prev;
    }

    private void applyDirtyVariableOperations(@NonNull RemoteContext remoteContext) {
        ArrayList<Operation> operations = variableOperations();
        for (int i = 0; i < operations.size(); i++) {
            Operation operation = operations.get(i);
            if (operation.isDirty()) {
                ((VariableSupport) operation).updateVariables(remoteContext);
                operation.apply(remoteContext);
            }
        }
    }

    /**
     * Returns the {@link VariableSupport} operations of {@link #mList}, in list order, so that the
     * per-measure dirty flush only visits operations that can be dirty (typically a few
     * expressions) instead of the whole operation list (modifiers, data, children). Built lazily
     * and rebuilt if the operation list changes size.
     */
    private @NonNull ArrayList<Operation> variableOperations() {
        ArrayList<Operation> operations = mVariableOperations;
        if (operations == null || mVariableOperationsListSize != mList.size()) {
            operations = new ArrayList<>();
            for (int i = 0; i < mList.size(); i++) {
                Operation operation = mList.get(i);
                if (operation instanceof VariableSupport) {
                    operations.add(operation);
                }
            }
            mVariableOperations = operations;
            mVariableOperationsListSize = mList.size();
        }
        return operations;
    }

    /**
     * Measures the inner content/children of this layout manager under exact post-modifier
     * constraints for {@link #COMPOSITIONAL_MEASURE}.
     */
    public void measureInnerCompositional(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure,
            @NonNull Size outSize) {
        boolean fixedW =
                (minWidth == maxWidth) && !CompositionalMeasurePolicy.isUnbounded(maxWidth);
        boolean fixedH =
                (minHeight == maxHeight) && !CompositionalMeasurePolicy.isUnbounded(maxHeight);
        if (fixedW && fixedH) {
            computeSize(context, 0f, maxWidth, 0f, maxHeight, measure);
            outSize.setWidth(maxWidth);
            outSize.setHeight(maxHeight);
        } else {
            Size wrap =
                    runComputeWrapSize(
                            context,
                            minWidth,
                            maxWidth,
                            minHeight,
                            maxHeight,
                            !fixedW,
                            !fixedH,
                            measure);
            outSize.setWidth(
                    CompositionalMeasurePolicy.clampAxis(minWidth, maxWidth, wrap.getWidth()));
            outSize.setHeight(
                    CompositionalMeasurePolicy.clampAxis(minHeight, maxHeight, wrap.getHeight()));
        }
        int selfVisAfter = measure.get(this).getVisibility();
        if (Visibility.isGone(selfVisAfter) && Visibility.hasOverride(selfVisAfter)) {
            measure.get(this).setSelfHidden(true);
        }
    }

    /**
     * Computes the inner intrinsic size of this layout manager along {@code horizontal ? width :
     * height} given available cross-axis space {@code crossAvailable} for {@link
     * #COMPOSITIONAL_MEASURE} {@code IntrinsicSize.Min}/{@code IntrinsicSize.Max}.
     */
    public float computeInnerIntrinsicCompositional(
            @NonNull PaintContext context,
            boolean horizontal,
            boolean isMax,
            float crossAvailable) {
        float max = 0f;
        for (int i = 0; i < mChildrenComponents.size(); i++) {
            max =
                    Math.max(
                            max,
                            CompositionalMeasurePolicy.computeIntrinsic(
                                    mChildrenComponents.get(i),
                                    context,
                                    horizontal,
                                    isMax,
                                    crossAvailable));
        }
        return max;
    }

    /**
     * Places already-measured children under {@link #COMPOSITIONAL_MEASURE} within the resolved
     * inner content box {@code (innerWidth, innerHeight)}. Defaults to {@link
     * #internalLayoutMeasure} for containers whose placement is unchanged across versions.
     */
    public void placeChildrenCompositional(
            @NonNull PaintContext context,
            @NonNull MeasurePass measure,
            float innerWidth,
            float innerHeight) {
        internalLayoutMeasure(context, measure);
    }

    private static final MeasurePolicy[] POLICIES = new MeasurePolicy[] {
        LegacyMeasurePolicy.INSTANCE,               // Version 0 (v0_4_0)
        BaseModernMeasurePolicy.INSTANCE,           // Version 1 (Base Modern)
        InsetWrapMeasurePolicy.INSTANCE,            // Version 2 (Inset Wrapping)
        InlineExpressionMeasurePolicy.INSTANCE,     // Version 3 (Inline Expressions)
        EnforceConstraintsMeasurePolicy.INSTANCE,   // Version 4 (Constraints Enforcement)
        CompositionalMeasurePolicy.INSTANCE         // Version 5 (Compositional / Compose-Aligned)
    };

    /** Returns the {@link MeasurePolicy} for the given measure version. */
    public static @NonNull MeasurePolicy getMeasurePolicy(int measureVersion) {
        int clamped = Math.max(0, Math.min(measureVersion, POLICIES.length - 1));
        return POLICIES[clamped];
    }

    /** Returns the {@link MeasurePolicy} active for {@code document}. */
    public static @NonNull MeasurePolicy getMeasurePolicy(@Nullable CoreDocument document) {
        return document != null
                ? getMeasurePolicy(document.getMeasureVersion())
                : EnforceConstraintsMeasurePolicy.INSTANCE;
    }

    /** Returns the {@link MeasurePolicy} active for {@code context}'s document. */
    public static @NonNull MeasurePolicy getMeasurePolicy(@Nullable RemoteContext context) {
        return getMeasurePolicy(context != null ? context.getDocument() : null);
    }

    /** Returns the {@link MeasurePolicy} active for {@code context}. */
    public static @NonNull MeasurePolicy getMeasurePolicy(@Nullable PaintContext context) {
        return context != null
                ? getMeasurePolicy(context.getMeasureVersion())
                : EnforceConstraintsMeasurePolicy.INSTANCE;
    }

    /** Base implementation of the measure resolution */
    @Override
    public void measure(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure) {
        ComponentMeasure m = measure.get(this);
        RemoteContext remoteContext = context.getContext();
        CoreDocument doc = remoteContext != null ? remoteContext.getDocument() : null;
        MeasurePolicy policy = getMeasurePolicy(context.getMeasureVersion());
        boolean useConstraintsCache = doc != null && doc.isConstraintsCacheEnabled();
        boolean useMeasureCache = doc != null && doc.isMeasureCacheEnabled();
        if (useConstraintsCache
                && useMeasureCache
                && !this.mNeedsMeasure
                && !hasDynamicComputes()
                && !hasChildWithComputedLayout()
                && (policy.allowLooseConstraintCache()
                        || !mComponentModifiers.hasFillParentMaxModifier())
                && (policy.allowCacheWithComputedLayout() || !hasComputedLayout())
                && m.hasCachedConstraints(
                        minWidth,
                        maxWidth,
                        minHeight,
                        maxHeight,
                        policy.allowLooseConstraintCache())) {
            if (m.isSelfHidden() && isCompositionalMeasure(context)) {
                m.addVisibilityOverride(Visibility.OVERRIDE_GONE);
            }
            return;
        }

        float incomingViewportWidth = remoteContext != null ? remoteContext.mViewportWidth : 0f;
        float incomingViewportHeight = remoteContext != null ? remoteContext.mViewportHeight : 0f;

        policy.measure(this, context, minWidth, maxWidth, minHeight, maxHeight, measure);
        if (isCompositionalMeasure(context)) {
            this.mNeedsMeasure = false;
        }

        m.setCachedConstraints(minWidth, maxWidth, minHeight, maxHeight);
        recordLastMeasureConstraints(minWidth, maxWidth, minHeight, maxHeight);
        recordLastViewport(incomingViewportWidth, incomingViewportHeight);
    }

    /** Returns whether the component has horizontal scrolling enabled. */
    @Override
    public boolean hasHorizontalScroll() {
        return mComponentModifiers.hasHorizontalScroll();
    }

    /** Returns whether the component has intrinsic horizontal dimensions. */
    public boolean hasHorizontalIntrinsicDimension() {
        return hasHorizontalScroll();
    }

    /** Returns whether the component has intrinsic vertical dimensions. */
    public boolean hasVerticalIntrinsicDimension() {
        return hasVerticalScroll();
    }

    /** Returns whether the component has vertical scrolling enabled. */
    @Override
    public boolean hasVerticalScroll() {
        return mComponentModifiers.hasVerticalScroll();
    }

    public @Nullable Component getContent() {
        return mContent;
    }

    public int getScheduledVisibility() {
        return mScheduledVisibility;
    }

    public void setScheduledVisibility(int visibility) {
        mScheduledVisibility = visibility;
    }

    /** basic layout of internal components */
    @Override
    public void layout(@NonNull RemoteContext context, @NonNull MeasurePass measure) {
        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        boolean wasLayoutGone =
                compositional && !mFirstLayout && Visibility.isGone(mLayoutVisibility);
        super.layout(context, measure);
        ComponentMeasure self = measure.get(this);

        if (compositional && self.isGone()) {
            // Do not lay out unmeasured descendants of a GONE/OVERRIDE_GONE container:
            // measure.get(child) would fabricate unscaled/zero entries and corrupt mFirstLayout /
            // mLayout*, causing hidden FitBox/Collapsible branches to animate out of (0, 0).
            mComponentModifiers.layout(context, this, getWidth(), getHeight());
            flushDirtyComponentDataSubtree(context);
            if (Visibility.isGone(getMeasureVisibility(context))) {
                this.mNeedsMeasure = false;
            }
            return;
        }

        if (compositional) {
            mComponentModifiers.layout(context, this, getWidth(), getHeight());
            if (wasLayoutGone) {
                prepareChildrenForAncestorEnterFromGone();
            }
        } else {
            mComponentModifiers.layout(context, this, self.getW(), self.getH());
        }
        for (int i = 0; i < mChildrenComponents.size(); i++) {
            mChildrenComponents.get(i).layout(context, measure);
        }
        if (!compositional) {
            this.mNeedsMeasure = false;
        }
    }

    /** Only layout self, not children */
    public void selfLayout(@NonNull RemoteContext context, @NonNull MeasurePass measure) {
        super.layout(context, measure);
        ComponentMeasure self = measure.get(this);

        mComponentModifiers.layout(context, this, self.getW(), self.getH());
        if (!LayoutManager.isCompositionalMeasure(context)) {
            this.mNeedsMeasure = false;
        }
    }
}
