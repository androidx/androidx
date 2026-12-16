/*
 * Copyright (C) 2026 The Android Open Source Project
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
package androidx.compose.remote.core.operations.layout.managers.policies;

import static androidx.compose.remote.core.operations.layout.modifiers.LayoutComputeOperation.TYPE_MEASURE;
import static androidx.compose.remote.core.operations.layout.modifiers.LayoutComputeOperation.TYPE_POSITION;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.operations.Utils;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.CollapsibleColumnLayout;
import androidx.compose.remote.core.operations.layout.managers.CollapsiblePriority;
import androidx.compose.remote.core.operations.layout.managers.CollapsibleRowLayout;
import androidx.compose.remote.core.operations.layout.managers.CoreText;
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.layout.managers.RowLayout;
import androidx.compose.remote.core.operations.layout.managers.StateLayout;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure;
import androidx.compose.remote.core.operations.layout.measure.MeasurePass;
import androidx.compose.remote.core.operations.layout.measure.Size;
import androidx.compose.remote.core.operations.layout.modifiers.AlignByModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ComponentModifiers;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HeightInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;

/**
 * Unified axis-polymorphic linear layout engine for {@link LayoutManager#COMPOSITIONAL_MEASURE},
 * matching Jetpack Compose {@code RowColumnMeasurePolicy} and {@code RemoteLayout/IdealSpec.lean}.
 *
 * <p>Shared by {@code RowLayout}, {@code ColumnLayout}, {@code CollapsibleRowLayout},
 * {@code CollapsibleColumnLayout}, and {@code FlowLayout} rows so {@code Row <-> Column}
 * transpose duality holds by construction.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class CompositionalLinearMeasure {
    private CompositionalLinearMeasure() {}

    /** Returns true if {@code rawSpacedBy} encodes a variable ID via NaN payload. */
    public static boolean hasSpacedByVariable(float rawSpacedBy) {
        return Float.isNaN(rawSpacedBy) && Utils.idFromNan(rawSpacedBy) != 0;
    }

    /** Registers variable and density listeners for a linear/flow container's {@code spacedBy}. */
    public static void registerSpacedByListening(
            @NonNull RemoteContext context,
            @NonNull VariableSupport listener,
            float rawSpacedBy) {
        if (hasSpacedByVariable(rawSpacedBy)) {
            context.listensTo(Utils.idFromNan(rawSpacedBy), listener);
        }
        if (LayoutManager.isCompositionalMeasure(context)
                && context.getDensityBehavior() == CoreDocument.DENSITY_BEHAVIOR_DP
                && rawSpacedBy != 0f) {
            context.listensTo(RemoteContext.ID_DENSITY, listener);
        }
    }

    /** Resolves and sanitizes a linear/flow container's {@code spacedBy} value. */
    public static float resolveSpacedBy(@NonNull RemoteContext context, float rawSpacedBy) {
        float resolved =
                hasSpacedByVariable(rawSpacedBy)
                        ? context.getFloat(Utils.idFromNan(rawSpacedBy))
                        : rawSpacedBy;
        return CompositionalMeasurePolicy.sanitizeNonNegative(resolved);
    }

    /** Returns true for SPACE_BETWEEN, SPACE_EVENLY, or SPACE_AROUND. */
    public static boolean isSpaceArrangement(int pos) {
        return pos == RowLayout.SPACE_BETWEEN
                || pos == RowLayout.SPACE_EVENLY
                || pos == RowLayout.SPACE_AROUND;
    }

    /**
     * Resolves effective inter-item spacing used during measurement: mutually exclusive with
     * {@code SPACE_*} arrangements (returns {@code 0f} for {@code SPACE_*}).
     */
    public static float effectiveMeasureSpacing(
            int mainPos, float rawSpacedBy, @NonNull PaintContext context) {
        if (isSpaceArrangement(mainPos) || !(rawSpacedBy > 0f)) {
            return 0f;
        }
        float sp =
                context.getDensityBehavior() == CoreDocument.DENSITY_BEHAVIOR_DP
                        ? rawSpacedBy * context.getDensity()
                        : rawSpacedBy;
        return sp <= Float.MAX_VALUE ? sp : 0f;
    }

    private static DimensionModifierOperation mainDimModifier(
            @NonNull LayoutComponent lc, boolean horizontal) {
        return horizontal ? lc.getWidthModifier() : lc.getHeightModifier();
    }

    private static void syncMainWeight(
            @NonNull DimensionModifierOperation dim, @NonNull RemoteContext rc) {
        if (dim.isDirty()) {
            dim.resolveVariables(rc);
            dim.markNotDirty();
        }
    }

    private static boolean hasMainWeight(
            @NonNull Component c, boolean horizontal, @NonNull RemoteContext rc) {
        return getMainWeight(c, horizontal, rc) > 0f;
    }

    private static float getMainWeight(
            @NonNull Component c, boolean horizontal, @NonNull RemoteContext rc) {
        if (c instanceof LayoutComponent) {
            DimensionModifierOperation dim = mainDimModifier((LayoutComponent) c, horizontal);
            if (dim != null && dim.hasWeight()) {
                syncMainWeight(dim, rc);
                return CompositionalMeasurePolicy.sanitizeNonNegative(dim.getValue());
            }
        }
        return 0f;
    }

    private static @Nullable AlignByModifierOperation getAlignByModifier(
            @NonNull Component component) {
        if (component instanceof LayoutComponent) {
            return ((LayoutComponent) component).getComponentModifiers().getAlignByModifier();
        }
        return null;
    }

    /**
     * Computes the minimum main-axis space explicitly required by a component from its
     * {@code widthIn/heightIn/required*} minimum bounds and outer padding (defaulting to {@code 0f}
     * when unconstrained so shrinkable weighted containers stay visible and wrap their content into
     * the remaining space).
     */
    public static float computeExplicitMinCost(
            @NonNull LayoutComponent layoutComponent,
            boolean horizontal,
            @NonNull PaintContext context) {
        RemoteContext remoteContext = context.getContext();
        float minDim = 0f;
        ComponentModifiers modifiers = layoutComponent.getComponentModifiers();
        if (modifiers.hasPaddingOrConstraintModifier()) {
            boolean hasVariableModifier = modifiers.hasVariableModifier();
            boolean paddingDirty = false;
            ArrayList<ModifierOperation> list = modifiers.getModifiersList();
            for (int i = list.size() - 1; i >= 0; i--) {
                ModifierOperation op = list.get(i);
                if (hasVariableModifier && op.isDirty() && op instanceof VariableSupport) {
                    ((VariableSupport) op).updateVariables(remoteContext);
                    op.markNotDirty();
                    if (op instanceof PaddingModifierOperation) {
                        paddingDirty = true;
                    }
                }
                if (op instanceof PaddingModifierOperation) {
                    PaddingModifierOperation pop = (PaddingModifierOperation) op;
                    float pad =
                            horizontal
                                    ? CompositionalMeasurePolicy.sanitizeNonNegative(pop.getLeft())
                                            + CompositionalMeasurePolicy.sanitizeNonNegative(
                                                    pop.getRight())
                                    : CompositionalMeasurePolicy.sanitizeNonNegative(pop.getTop())
                                            + CompositionalMeasurePolicy.sanitizeNonNegative(
                                                    pop.getBottom());
                    minDim += pad;
                } else if (horizontal && op instanceof WidthInModifierOperation) {
                    float lo = ((WidthInModifierOperation) op).getMin();
                    if (lo >= 0f && lo <= Float.MAX_VALUE) {
                        minDim = Math.max(minDim, lo);
                    }
                } else if (!horizontal && op instanceof HeightInModifierOperation) {
                    float lo = ((HeightInModifierOperation) op).getMin();
                    if (lo >= 0f && lo <= Float.MAX_VALUE) {
                        minDim = Math.max(minDim, lo);
                    }
                } else if (op instanceof DimensionConstraintsModifierOperation) {
                    DimensionConstraintsModifierOperation constraintsOp =
                            (DimensionConstraintsModifierOperation) op;
                    int type = constraintsOp.getType();
                    boolean matches =
                            horizontal
                                    ? (type
                                                    == DimensionConstraintsModifierOperation
                                                            .HORIZONTAL_CONSTRAINTS
                                            || type
                                                    == DimensionConstraintsModifierOperation
                                                            .REQUIRED_HORIZONTAL_CONSTRAINTS)
                                    : (type
                                                    == DimensionConstraintsModifierOperation
                                                            .VERTICAL_CONSTRAINTS
                                            || type
                                                    == DimensionConstraintsModifierOperation
                                                            .REQUIRED_VERTICAL_CONSTRAINTS);
                    if (matches) {
                        float lo = constraintsOp.getMin();
                        if (lo >= 0f && lo <= Float.MAX_VALUE) {
                            minDim = Math.max(minDim, lo);
                        }
                    }
                }
            }
            if (paddingDirty) {
                layoutComponent.updatePaddingFromModifiers();
            }
        }
        DimensionInModifierOperation attached = null;
        if (horizontal && layoutComponent.getWidthModifier() != null) {
            attached = layoutComponent.getWidthModifier().getWidthIn();
        } else if (!horizontal && layoutComponent.getHeightModifier() != null) {
            attached = layoutComponent.getHeightModifier().getHeightIn();
        }
        if (attached != null) {
            if (attached.isDirty()) {
                attached.updateVariables(remoteContext);
                attached.markNotDirty();
            }
            float lo = attached.getMin();
            if (lo >= 0f && lo <= Float.MAX_VALUE) {
                minDim = Math.max(minDim, lo);
            }
        }
        return minDim;
    }

    private static boolean isChildGone(
            @NonNull Component c,
            @NonNull RemoteContext rc,
            @NonNull MeasurePass measure,
            boolean honorExistingOverride) {
        if (honorExistingOverride && measure.contains(c)) {
            return measure.get(c).isGone();
        }
        return Component.Visibility.isGone(c.getMeasureVisibility(rc));
    }

    private static void measureChildOnAxis(
            @NonNull Component c,
            boolean horizontal,
            float mainMin,
            float mainMax,
            float crossMin,
            float crossMax,
            @NonNull PaintContext context,
            @NonNull MeasurePass measure,
            @NonNull ComponentMeasure parentMeasure) {
        if (horizontal) {
            c.measure(context, mainMin, mainMax, crossMin, crossMax, measure);
        } else {
            c.measure(context, crossMin, crossMax, mainMin, mainMax, measure);
        }
        if (c.hasComputedLayout()) {
            ComponentMeasure cm = measure.get(c);
            if (c.applyComputedLayout(TYPE_MEASURE, context, cm, parentMeasure)) {
                c.measure(context, cm.getW(), cm.getW(), cm.getH(), cm.getH(), measure);
            }
        }
    }

    private static boolean isSameAxisCollapsible(@NonNull Component c, boolean horizontal) {
        return horizontal
                ? (c instanceof CollapsibleRowLayout)
                : (c instanceof CollapsibleColumnLayout);
    }

    private static boolean canReuseMeasuredFixedChild(
            @NonNull Component c, boolean horizontal, @NonNull MeasurePass measure) {
        if (!measure.contains(c)) {
            return false;
        }
        if (isSameAxisCollapsible(c, horizontal)) {
            return true;
        }
        return !c.hasComputedLayout()
                && !c.hasChildWithComputedLayout()
                && !c.hasMainFillInSubtree(horizontal);
    }

    /** Returns whether {@code c} is or contains an active (non-GONE) autosize {@link CoreText}. */
    public static boolean hasAutosizeText(@NonNull Component c, @NonNull RemoteContext rc) {
        if (Component.Visibility.isGone(c.getMeasureVisibility(rc))) {
            return false;
        }
        if (c instanceof CoreText) {
            return ((CoreText) c).isAutosize();
        }
        if (c instanceof CollapsibleColumnLayout
                || c instanceof CollapsibleRowLayout
                || c instanceof FitBoxLayout) {
            return false;
        }
        if (c instanceof StateLayout) {
            StateLayout sl = (StateLayout) c;
            return !sl.getChildrenComponents().isEmpty()
                    && hasAutosizeText(sl.getLayout(sl.currentLayoutIndex), rc);
        }
        if (c instanceof LayoutComponent) {
            ArrayList<Component> children = ((LayoutComponent) c).getChildrenComponents();
            for (int i = 0; i < children.size(); i++) {
                if (hasAutosizeText(children.get(i), rc)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static float childMain(@NonNull ComponentMeasure m, boolean horizontal) {
        return horizontal ? m.getW() : m.getH();
    }

    private static float childCross(@NonNull ComponentMeasure m, boolean horizontal) {
        return horizontal ? m.getH() : m.getW();
    }

    /**
     * Computes intrinsic size along {@code queryHoriz ? width : height} for a linear container
     * oriented along {@code linearHoriz ? horizontal : vertical}, matching Jetpack Compose
     * {@code IntrinsicMeasureBlocks.kt}.
     */
    public static float computeLinearIntrinsic(
            boolean linearHoriz,
            int mainPos,
            float rawSpacedBy,
            @NonNull ArrayList<Component> children,
            @NonNull PaintContext context,
            boolean queryHoriz,
            boolean isMax,
            float crossAvailable) {
        RemoteContext rc = context.getContext();
        float sp = effectiveMeasureSpacing(mainPos, rawSpacedBy, context);

        if (linearHoriz == queryHoriz) {
            float fixedMain = 0f;
            float weightUnitSpace = 0f;
            float totalWeight = 0f;
            int activeCount = 0;
            for (int i = 0; i < children.size(); i++) {
                Component c = children.get(i);
                if (Component.Visibility.isGone(c.getMeasureVisibility(rc))) {
                    continue;
                }
                activeCount++;
                float wt = getMainWeight(c, linearHoriz, rc);
                float childMain =
                        CompositionalMeasurePolicy.computeIntrinsic(
                                c, context, queryHoriz, isMax, crossAvailable);
                if (wt > 0f) {
                    totalWeight += wt;
                    weightUnitSpace = Math.max(weightUnitSpace, childMain / wt);
                } else {
                    fixedMain += childMain;
                }
            }
            float gaps = activeCount > 1 ? sp * (activeCount - 1) : 0f;
            return fixedMain + weightUnitSpace * totalWeight + gaps;
        }

        float fixedMain = 0f;
        float maxCross = 0f;
        float totalWeight = 0f;
        int fixedActiveCount = 0;
        int weightedCount = 0;
        for (int i = 0; i < children.size(); i++) {
            Component c = children.get(i);
            if (Component.Visibility.isGone(c.getMeasureVisibility(rc))) {
                continue;
            }
            float wt = getMainWeight(c, linearHoriz, rc);
            if (wt > 0f) {
                totalWeight += wt;
                weightedCount++;
                continue;
            }
            float childMain =
                    CompositionalMeasurePolicy.computeIntrinsic(
                            c, context, linearHoriz, isMax, Float.MAX_VALUE);
            fixedMain += childMain;
            fixedActiveCount++;
            float childCross =
                    CompositionalMeasurePolicy.computeIntrinsic(
                            c, context, queryHoriz, isMax, childMain);
            maxCross = Math.max(maxCross, childCross);
        }

        if (weightedCount > 0) {
            int totalActive = fixedActiveCount + weightedCount;
            float gaps = totalActive > 1 ? sp * (totalActive - 1) : 0f;
            boolean unbounded = CompositionalMeasurePolicy.isUnbounded(crossAvailable);
            float remForWeights =
                    unbounded ? Float.MAX_VALUE : Math.max(0f, crossAvailable - fixedMain - gaps);
            for (int i = 0; i < children.size(); i++) {
                Component c = children.get(i);
                if (Component.Visibility.isGone(c.getMeasureVisibility(rc))) {
                    continue;
                }
                float wt = getMainWeight(c, linearHoriz, rc);
                if (wt <= 0f) {
                    continue;
                }
                float alloc =
                        unbounded
                                ? Float.MAX_VALUE
                                : (totalWeight > 0f ? (wt * remForWeights) / totalWeight : 0f);
                float childCross =
                        CompositionalMeasurePolicy.computeIntrinsic(
                                c, context, queryHoriz, isMax, alloc);
                maxCross = Math.max(maxCross, childCross);
            }
        }
        return maxCross;
    }

    /**
     * Measures a linear list of children along {@code horizontal ? X : Y} under exact
     * post-modifier constraints, writing final inner {@code (w, h)} to {@code outSize}.
     *
     * <p>When {@code honorExistingOverride} is {@code true} (used by {@link #measureCollapsible}
     * and {@code FlowLayout} after their segmentation/probing pass), already-measured non-weighted
     * children whose subtrees have no main-axis {@code FILL}/{@code WEIGHT} or
     * {@code LayoutComputeOperation} reuse their measured bounds directly so nested adaptive
     * containers remain strictly {@code O(N)} instead of {@code O(2^d)}.
     */
    public static void measureLinear(
            @NonNull LayoutManager parent,
            boolean horizontal,
            int mainPos,
            float rawSpacedBy,
            @NonNull ArrayList<Component> children,
            @NonNull PaintContext context,
            float minW,
            float maxW,
            float minH,
            float maxH,
            @NonNull MeasurePass measure,
            @NonNull Size outSize,
            boolean honorExistingOverride) {
        RemoteContext rc = context.getContext();
        ComponentMeasure parentMeasure = measure.get(parent);
        float mainMin = horizontal ? minW : minH;
        float mainMax = horizontal ? maxW : maxH;
        float crossMin = horizontal ? minH : minW;
        float crossMax = horizontal ? maxH : maxW;

        float sp = effectiveMeasureSpacing(mainPos, rawSpacedBy, context);

        // Pass 1: identify active weighted children & measure all non-weighted children once.
        float totalWeight = 0f;
        int weightedCount = 0;
        float fixedMain = 0f;
        int fixedActiveCount = 0;
        float remainingMain = mainMax;
        boolean unboundedMain = CompositionalMeasurePolicy.isUnbounded(mainMax);

        for (int i = 0; i < children.size(); i++) {
            Component c = children.get(i);
            if (isChildGone(c, rc, measure, honorExistingOverride)) {
                if (!honorExistingOverride) {
                    measure.get(c).setVisibility(c.getMeasureVisibility(rc));
                }
                continue;
            }
            float wt = getMainWeight(c, horizontal, rc);
            if (wt > 0f) {
                totalWeight += wt;
                weightedCount++;
                continue;
            }
            boolean reuse =
                    honorExistingOverride && canReuseMeasuredFixedChild(c, horizontal, measure);
            if (!reuse) {
                float childMainMax = unboundedMain ? Float.MAX_VALUE : Math.max(0f, remainingMain);
                measureChildOnAxis(
                        c,
                        horizontal,
                        0f,
                        childMainMax,
                        0f,
                        crossMax,
                        context,
                        measure,
                        parentMeasure);
            }
            ComponentMeasure cm = measure.get(c);
            if (!cm.isGone()) {
                float cmMain = Math.max(0f, childMain(cm, horizontal));
                fixedMain += cmMain;
                fixedActiveCount++;
                if (!unboundedMain) {
                    remainingMain = Math.max(0f, remainingMain - cmMain - sp);
                }
            }
        }

        // Pass 2: measure weighted children ONCE using Compose RowColumnMeasurePolicy.kt:157:
        // targetSpace = if (mainMax != Infinity) mainMax else mainMin.
        if (weightedCount > 0) {
            int totalActive = fixedActiveCount + weightedCount;
            float gaps = totalActive > 1 ? sp * (totalActive - 1) : 0f;
            float targetSpace = unboundedMain ? mainMin : mainMax;
            float remForWeights = Math.max(0f, targetSpace - fixedMain - gaps);

            for (int i = 0; i < children.size(); i++) {
                Component c = children.get(i);
                if (isChildGone(c, rc, measure, honorExistingOverride)) {
                    continue;
                }
                float wt = getMainWeight(c, horizontal, rc);
                if (wt <= 0f) {
                    continue;
                }
                float alloc = totalWeight > 0f ? (wt * remForWeights) / totalWeight : 0f;
                measureChildOnAxis(
                        c, horizontal, alloc, alloc, 0f, crossMax, context, measure, parentMeasure);
            }
        }

        // Aggregate main sum, unaligned cross max, and tight alignBy cross span (both axes!).
        float sumMain = 0f;
        int activeCount = 0;
        float maxUnalignedCross = 0f;
        boolean hasAlignBy = false;
        float alignedBefore = 0f;
        float alignedAfter = 0f;

        for (int i = 0; i < children.size(); i++) {
            Component c = children.get(i);
            ComponentMeasure cm = measure.get(c);
            if (cm.isGone()) {
                continue;
            }
            float cmMain = Math.max(0f, childMain(cm, horizontal));
            float cmCross = Math.max(0f, childCross(cm, horizontal));
            sumMain += cmMain;
            activeCount++;

            AlignByModifierOperation alignBy = getAlignByModifier(c);
            if (alignBy != null) {
                float b = alignBy.getValue(context);
                if (!hasAlignBy) {
                    hasAlignBy = true;
                    alignedBefore = b;
                    alignedAfter = cmCross - b;
                } else {
                    alignedBefore = Math.max(alignedBefore, b);
                    alignedAfter = Math.max(alignedAfter, cmCross - b);
                }
            } else {
                maxUnalignedCross = Math.max(maxUnalignedCross, cmCross);
            }
        }

        float totalGaps = activeCount > 1 ? sp * (activeCount - 1) : 0f;
        float alignedSpan = hasAlignBy ? Math.max(0f, alignedBefore + alignedAfter) : 0f;
        float finalMain =
                CompositionalMeasurePolicy.clampAxis(mainMin, mainMax, sumMain + totalGaps);
        float finalCross =
                CompositionalMeasurePolicy.clampAxis(
                        crossMin, crossMax, Math.max(maxUnalignedCross, alignedSpan));

        if (horizontal) {
            outSize.setWidth(finalMain);
            outSize.setHeight(finalCross);
        } else {
            outSize.setWidth(finalCross);
            outSize.setHeight(finalMain);
        }
    }

    /**
     * Places already-measured children inside {@code (selfW, selfH)} shifted by
     * {@code (offsetX, offsetY)} following Jetpack Compose {@code Arrangement.kt} and
     * {@code Row.kt}/{@code Column.kt} ({@code SpaceBetween(n=1) -> START}, non-negative overflow
     * gaps, {@code alignBy} overriding cross-axis alignment in both Row and Column).
     */
    public static void placeLinear(
            @NonNull LayoutManager parent,
            boolean horizontal,
            int mainPos,
            int crossPos,
            float rawSpacedBy,
            @NonNull ArrayList<Component> children,
            @NonNull PaintContext context,
            float selfW,
            float selfH,
            float offsetX,
            float offsetY,
            @NonNull MeasurePass measure) {
        ComponentMeasure parentMeasure = measure.get(parent);
        float selfMain = horizontal ? selfW : selfH;
        float selfCross = horizontal ? selfH : selfW;
        float sp = effectiveMeasureSpacing(mainPos, rawSpacedBy, context);

        float sumMain = 0f;
        int activeCount = 0;
        boolean hasAlignBy = false;
        float alignedBefore = 0f;

        for (int i = 0; i < children.size(); i++) {
            Component c = children.get(i);
            ComponentMeasure cm = measure.get(c);
            if (cm.isGone()) {
                continue;
            }
            sumMain += Math.max(0f, childMain(cm, horizontal));
            activeCount++;
            AlignByModifierOperation alignBy = getAlignByModifier(c);
            if (alignBy != null) {
                float b = alignBy.getValue(context);
                if (!hasAlignBy) {
                    hasAlignBy = true;
                    alignedBefore = b;
                } else {
                    alignedBefore = Math.max(alignedBefore, b);
                }
            }
        }

        float free = Math.max(0f, selfMain - sumMain);
        float startM = 0f;
        float stepGap = sp;
        if (mainPos == RowLayout.START || mainPos == RowLayout.TOP) {
            startM = 0f;
            stepGap = sp;
        } else if (mainPos == RowLayout.CENTER) {
            float gaps = activeCount > 1 ? sp * (activeCount - 1) : 0f;
            startM = (selfMain - (sumMain + gaps)) * 0.5f;
            stepGap = sp;
        } else if (mainPos == RowLayout.END || mainPos == RowLayout.BOTTOM) {
            float gaps = activeCount > 1 ? sp * (activeCount - 1) : 0f;
            startM = selfMain - (sumMain + gaps);
            stepGap = sp;
        } else if (mainPos == RowLayout.SPACE_BETWEEN) {
            // Compose Arrangement.SpaceBetween (Arrangement.kt:680-702): n == 1 -> START (0).
            startM = 0f;
            stepGap = activeCount > 1 ? free / (activeCount - 1) : 0f;
        } else if (mainPos == RowLayout.SPACE_EVENLY) {
            float g = free / (activeCount + 1);
            startM = g;
            stepGap = g;
        } else if (mainPos == RowLayout.SPACE_AROUND) {
            if (activeCount > 0) {
                float g = free / activeCount;
                startM = g * 0.5f;
                stepGap = g;
            } else {
                startM = 0f;
                stepGap = 0f;
            }
        }

        float curM = startM;
        for (int i = 0; i < children.size(); i++) {
            Component c = children.get(i);
            ComponentMeasure cm = measure.get(c);
            if (cm.isGone()) {
                continue;
            }
            float cmMain = Math.max(0f, childMain(cm, horizontal));
            float cmCross = Math.max(0f, childCross(cm, horizontal));

            float posC;
            AlignByModifierOperation alignBy = hasAlignBy ? getAlignByModifier(c) : null;
            if (alignBy != null) {
                // Compose Row.kt:222-229 / Column.kt:176-188: alignBy overrides crossPos!
                posC = alignedBefore - alignBy.getValue(context);
            } else if (crossPos == RowLayout.CENTER) {
                posC = (selfCross - cmCross) * 0.5f;
            } else if (crossPos == RowLayout.END || crossPos == RowLayout.BOTTOM) {
                posC = selfCross - cmCross;
            } else {
                posC = 0f;
            }

            if (horizontal) {
                cm.setX(offsetX + curM);
                cm.setY(offsetY + posC);
            } else {
                cm.setX(offsetX + posC);
                cm.setY(offsetY + curM);
            }
            if (c.hasComputedLayout()) {
                c.applyComputedLayout(TYPE_POSITION, context, cm, parentMeasure);
            }
            curM += cmMain + stepGap;
        }
    }

    /**
     * Unified axis-polymorphic {@code Collapsible} measurement for compositional measure:
     * <ul>
     *   <li>Preserves {@code INVISIBLE} on surviving children (never forces {@code VISIBLE}).
     *   <li>Uses explicit {@code widthIn/heightIn/required*} min + outer padding for weighted
     *       items so unconstrained weighted children shrink rather than collapsing.
     *   <li>Respects {@code effectiveMeasureSpacing} (0 under {@code SPACE_*}).
     *   <li>Sets explicit {@code selfHidden} (and {@code OVERRIDE_GONE} when 0 children fit) to
     *       honor the {@code CollapsibleUI} empty/overflow pill-hiding contract.
     * </ul>
     */
    public static void measureCollapsible(
            @NonNull LayoutManager parent,
            boolean horizontal,
            int mainPos,
            float rawSpacedBy,
            @NonNull ArrayList<Component> children,
            @NonNull PaintContext context,
            float minW,
            float maxW,
            float minH,
            float maxH,
            @NonNull MeasurePass measure,
            @NonNull Size outSize) {
        RemoteContext rc = context.getContext();
        ComponentMeasure self = measure.get(parent);
        self.clearVisibilityOverride();
        self.setSelfHidden(false);

        float mainMax = horizontal ? maxW : maxH;
        float crossMax = horizontal ? maxH : maxW;
        float sp = effectiveMeasureSpacing(mainPos, rawSpacedBy, context);
        int priorityOrientation =
                horizontal ? CollapsiblePriority.HORIZONTAL : CollapsiblePriority.VERTICAL;

        // Restore each child's true base visibility (preserving INVISIBLE survivors) before
        // probing in priority order.
        for (int i = 0; i < children.size(); i++) {
            Component c = children.get(i);
            ComponentMeasure cm = measure.get(c);
            cm.clearVisibilityOverride();
            cm.setVisibility(c.getMeasureVisibility(rc));
        }

        ArrayList<Component> ordered =
                children == parent.getChildrenComponents()
                        ? parent.getPriorityOrderedChildren(priorityOrientation, true)
                        : CollapsiblePriority.sortWithPriorities(
                                children, priorityOrientation, true);

        float used = 0f;
        int kept = 0;
        boolean overflow = false;
        boolean unboundedMain = CompositionalMeasurePolicy.isUnbounded(mainMax);

        for (int i = 0; i < ordered.size(); i++) {
            Component child = ordered.get(i);
            ComponentMeasure cm = measure.get(child);
            if (Component.Visibility.isGone(cm.getVisibility())) {
                continue;
            }
            if (overflow) {
                cm.addVisibilityOverride(Component.Visibility.OVERRIDE_GONE);
                continue;
            }
            float gap = kept > 0 ? sp : 0f;
            float remainingMain =
                    unboundedMain ? Float.MAX_VALUE : Math.max(0f, mainMax - used - gap);
            float cost;
            if (hasMainWeight(child, horizontal, rc)) {
                cost = computeExplicitMinCost((LayoutComponent) child, horizontal, context);
            } else if (isSameAxisCollapsible(child, horizontal)) {
                // Pass remaining main-axis budget to nested same-axis collapsible containers so
                // they display as many of their own items as fit instead of collapsing all-or-none.
                measureChildOnAxis(
                        child, horizontal, 0f, remainingMain, 0f, crossMax, context, measure, self);
                if (cm.isSelfHidden() || cm.isGone()) {
                    cm.addVisibilityOverride(Component.Visibility.OVERRIDE_GONE);
                    overflow = true;
                    continue;
                }
                cost = Math.max(0f, childMain(cm, horizontal));
            } else {
                measureChildOnAxis(
                        child,
                        horizontal,
                        0f,
                        Float.MAX_VALUE,
                        0f,
                        crossMax,
                        context,
                        measure,
                        self);
                if (cm.isGone()) {
                    cm.addVisibilityOverride(Component.Visibility.OVERRIDE_GONE);
                    continue;
                }
                cost = Math.max(0f, childMain(cm, horizontal));
                if (!unboundedMain
                        && !horizontal
                        && used + gap + cost > mainMax
                        && hasAutosizeText(child, rc)) {
                    float minCost =
                            CompositionalMeasurePolicy.computeIntrinsic(
                                    child, context, false, false, crossMax);
                    if (used + gap + minCost <= mainMax) {
                        measureChildOnAxis(
                                child,
                                false,
                                0f,
                                remainingMain,
                                0f,
                                crossMax,
                                context,
                                measure,
                                self);
                        if (cm.isGone()) {
                            cm.addVisibilityOverride(Component.Visibility.OVERRIDE_GONE);
                            continue;
                        }
                        cost = Math.max(0f, childMain(cm, false));
                    }
                }
            }
            float nextUsed = used + gap + cost;
            if (!unboundedMain && nextUsed > mainMax) {
                cm.addVisibilityOverride(Component.Visibility.OVERRIDE_GONE);
                overflow = true;
            } else {
                // Keep child's existing base visibility (VISIBLE or INVISIBLE) intact!
                used = nextUsed;
                kept++;
            }
        }

        if (kept == 0) {
            self.setSelfHidden(true);
            self.addVisibilityOverride(Component.Visibility.OVERRIDE_GONE);
            outSize.setWidth(0f);
            outSize.setHeight(0f);
            return;
        }

        self.setSelfHidden(false);
        // Final linear measure over survivors (resolves weights & alignBy cleanly in one pass,
        // reusing already-probed fixed children without main-axis FILL/WEIGHT/Compute).
        measureLinear(
                parent,
                horizontal,
                mainPos,
                rawSpacedBy,
                children,
                context,
                minW,
                maxW,
                minH,
                maxH,
                measure,
                outSize,
                /* honorExistingOverride= */ true);
    }
}
