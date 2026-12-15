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

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.RootLayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure;
import androidx.compose.remote.core.operations.layout.measure.MeasurePass;
import androidx.compose.remote.core.operations.layout.measure.Size;
import androidx.compose.remote.core.operations.layout.modifiers.ComponentModifiers;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HeightInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation2;
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;

/**
 * Measure policy version 5 ({@link LayoutManager#COMPOSITIONAL_MEASURE}): true compositional
 * modifier-chain evaluation aligned with Jetpack Compose {@code NodeChain} and verified against
 * {@code RemoteLayout/IdealSpec.lean}.
 *
 * <p>Each modifier wraps the inner measurement {@code Constraints -> PlaceResult} in exact
 * declaration order:
 * <ul>
 *   <li>{@code padding} shrinks incoming constraints, adds padding back on the way out, and shifts
 *       downstream coordinator frames.
 *   <li>{@code width}/{@code height}/{@code widthIn}/{@code heightIn} narrow incoming
 *       constraints in order (chained dimensions intersect; {@code padding.widthIn} !=
 *       {@code widthIn.padding}).
 *   <li>{@code requiredWidthIn}/{@code requiredHeightIn} measure inner content at the required
 *       bounds, coerce parent-visible size back into incoming constraints, and center overflow via
 *       {@code apparentToRealOffset}.
 *   <li>{@code fillMaxWidth(f)}/{@code fillMaxHeight(f)} compute {@code max * f} against the
 *       current (post-padding) incoming finite constraint, leaving unbounded axes untouched.
 *   <li>{@code scroll} runs a single pass with an unbounded scroll axis while propagating the
 *       finite incoming viewport top-down for {@code fillParentMax*}.
 * </ul>
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class CompositionalMeasurePolicy implements MeasurePolicy {
    public static final CompositionalMeasurePolicy INSTANCE = new CompositionalMeasurePolicy();

    /** Threshold above which a max constraint represents {@code Constraints.Infinity}. */
    public static final float UNBOUNDED_THRESHOLD = Float.MAX_VALUE * 0.5f;

    protected CompositionalMeasurePolicy() {}

    @Override
    public boolean allowLooseConstraintCache() {
        return false;
    }

    @Override
    public boolean allowCacheWithComputedLayout() {
        return false;
    }

    @Override
    public void applyLayout(
            @NonNull Component component,
            @NonNull RemoteContext context,
            @NonNull MeasurePass measure) {
        component.applyCompositionalLayout(context, measure);
    }

    @Override
    public void animatingBounds(@NonNull Component component, @NonNull RemoteContext context) {
        component.tickAnimationsCompositional(context, false);
    }

    @Override
    public boolean applyAnimationAsNeeded(
            @NonNull Component component, @NonNull PaintContext context) {
        return component.applyCompositionalAnimationAsNeeded(context);
    }

    @Override
    public boolean isRelayoutBoundary(
            @NonNull Component component, @Nullable CoreDocument document) {
        return document != null
                && document.isRelayoutBoundaryEnabled()
                && component instanceof LayoutManager
                && !(component instanceof RootLayoutComponent)
                && component.hasLastMeasureConstraints()
                && !component.hasComputedLayout()
                && !Component.Visibility.hasOverride(component.getLayoutVis());
    }

    @Override
    public void performPartialLayoutPass(
            @NonNull RootLayoutComponent root, @NonNull RemoteContext context) {
        root.performDynamicPartialLayoutPass(context);
    }

    /** Returns {@code value} if finite and positive, otherwise {@code 0f}. */
    public static float sanitizeNonNegative(float value) {
        return (value > 0f && value <= Float.MAX_VALUE) ? value : 0f;
    }

    /** Returns true when {@code maxBound} denotes an unbounded ({@code Infinity}) constraint. */
    public static boolean isUnbounded(float maxBound) {
        return maxBound >= UNBOUNDED_THRESHOLD;
    }

    /**
     * Clamps {@code value} into normalized {@code [minBound, maxBound]} ({@code 0 <= minBound <=
     * maxBound}, finite {@code minBound}), mapping {@code NaN} and non-finite overflow safely via
     * branchless FP comparisons.
     */
    public static float clampAxis(float minBound, float maxBound, float value) {
        float v = value > minBound ? value : minBound;
        if (!isUnbounded(maxBound)) {
            return v > maxBound ? maxBound : v;
        }
        return v <= Float.MAX_VALUE ? v : minBound;
    }

    /**
     * Clamps a fill fraction to {@code [0, 1]}, mapping plain {@code NaN} (default) to {@code 1f}.
     */
    private static float clampFillFraction(float value) {
        return value < 1f ? (value > 0f ? value : 0f) : 1f;
    }

    /** Shrinks {@code [lo, hi]} by non-negative {@code delta}, preserving unboundedness & order. */
    private static void shrinkAxis(float[] out, float lo, float hi, float delta) {
        float d = delta > 0f ? delta : 0f;
        float mn = lo - d;
        mn = mn > 0f ? mn : 0f;
        if (isUnbounded(hi)) {
            out[0] = mn;
            out[1] = Float.MAX_VALUE;
        } else {
            float mx = hi - d;
            mx = mx > 0f ? mx : 0f;
            out[0] = mn < mx ? mn : mx;
            out[1] = mx;
        }
    }

    /**
     * Applies a {@code widthIn}/{@code heightIn} or {@code required*} constraint to {@code [lo,hi]}
     * maintaining {@code 0 <= out[0] <= out[1]} and preserving unboundedness.
     */
    private static void applyAxisConstraint(
            float[] out, float lo, float hi, float cMin, float cMax, boolean required) {
        boolean hasMin = cMin >= 0f && cMin <= Float.MAX_VALUE;
        boolean hasMax = cMax >= 0f && !isUnbounded(cMax);
        if (required) {
            if (hasMin && hasMax) {
                float effHi = Math.max(0f, cMax);
                out[0] = Math.min(Math.max(0f, cMin), effHi);
                out[1] = effHi;
            } else if (hasMin) {
                float effLo = Math.max(0f, cMin);
                out[0] = effLo;
                out[1] = isUnbounded(hi) ? Float.MAX_VALUE : Math.max(effLo, hi);
            } else if (hasMax) {
                float effHi = Math.max(0f, cMax);
                out[0] = Math.min(lo, effHi);
                out[1] = effHi;
            } else {
                out[0] = lo;
                out[1] = hi;
            }
        } else {
            float effLo = hasMin ? clampAxis(lo, hi, cMin) : lo;
            float effHi;
            if (hasMax) {
                effHi = Math.max(effLo, clampAxis(lo, hi, cMax));
            } else {
                effHi = hi;
            }
            out[0] = effLo;
            out[1] = effHi;
        }
    }

    /** Reusable scratch state pooled on {@link RemoteContext} across measure passes & docs. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class ChainState {
        @Nullable LayoutManager mLayout;
        @Nullable PaintContext mContext;
        @Nullable ComponentModifiers mModifiers;
        @Nullable ArrayList<ModifierOperation> mList;
        @Nullable MeasurePass mMeasure;
        float mW;
        float mH;
        float mContentW;
        float mContentH;
        float mContentOriginX;
        float mContentOriginY;
        float mPreMinW;
        float mPreMaxW;
        float mPreMinH;
        float mPreMaxH;
        float mAccumPadW;
        float mAccumPadH;
        final Size mInnerSize = new Size(0f, 0f);
        final float[] mWidthBounds = new float[2];
        final float[] mHeightBounds = new float[2];
        @Nullable ArrayList<ModifierOperation> mEffectiveModifiers = null;
        /** Per-modifier kind ({@code KIND_*}) resolved by the forward pass. */
        byte[] mKinds = new byte[8];
        /** Per-modifier incoming constraints: minW, maxW, minH, maxH, vpW, vpH, prevVpW/H. */
        float[] mIncoming = new float[8 * 8];

        void ensureCapacity(int count) {
            if (mKinds.length < count) {
                int n = Math.max(count, mKinds.length * 2);
                mKinds = new byte[n];
                mIncoming = new float[n * 8];
            }
        }

        /** Resets all scratch fields and clears any temporary references before pooling. */
        public void reset() {
            mLayout = null;
            mContext = null;
            mModifiers = null;
            mList = null;
            mMeasure = null;
            mW = 0f;
            mH = 0f;
            mContentW = 0f;
            mContentH = 0f;
            mContentOriginX = 0f;
            mContentOriginY = 0f;
            mPreMinW = 0f;
            mPreMaxW = Float.MAX_VALUE;
            mPreMinH = 0f;
            mPreMaxH = Float.MAX_VALUE;
            mAccumPadW = 0f;
            mAccumPadH = 0f;
            if (mEffectiveModifiers != null) {
                mEffectiveModifiers.clear();
            }
        }
    }

    private static void syncDirtyVariables(
            @NonNull LayoutManager layout,
            @NonNull RemoteContext rc,
            @NonNull ComponentModifiers modifiers,
            @NonNull ArrayList<ModifierOperation> list) {
        if (layout.isDirty() && layout instanceof VariableSupport) {
            ((VariableSupport) layout).updateVariables(rc);
            layout.markNotDirty();
        }
        if (modifiers.hasVariableModifier()) {
            boolean paddingDirty = false;
            for (int i = 0; i < list.size(); i++) {
                ModifierOperation op = list.get(i);
                if (op.isDirty() && op instanceof VariableSupport) {
                    if (op instanceof DimensionModifierOperation) {
                        ((DimensionModifierOperation) op).resolveVariables(rc);
                    } else {
                        ((VariableSupport) op).updateVariables(rc);
                    }
                    op.markNotDirty();
                    if (op instanceof PaddingModifierOperation) {
                        paddingDirty = true;
                    }
                }
            }
            if (paddingDirty) {
                layout.updatePaddingFromModifiers();
            }
        }
    }

    /**
     * Computes the compositional intrinsic size of {@code component} along {@code horizontal ?
     * width : height} given available cross-axis space {@code crossAvailable}.
     */
    public static float computeIntrinsic(
            @NonNull Component component,
            @NonNull PaintContext context,
            boolean horizontal,
            boolean isMax,
            float crossAvailable) {
        RemoteContext rc = context.getContext();
        if (Component.Visibility.isGone(component.getMeasureVisibility(rc))) {
            return 0f;
        }
        if (!(component instanceof LayoutManager)) {
            float raw =
                    horizontal
                            ? (isMax
                                    ? component.maxIntrinsicWidth(rc)
                                    : component.minIntrinsicWidth(rc))
                            : (isMax
                                    ? component.maxIntrinsicHeight(rc)
                                    : component.minIntrinsicHeight(rc));
            return sanitizeNonNegative(raw);
        }
        LayoutManager layout = (LayoutManager) component;
        ComponentModifiers modifiers = layout.getComponentModifiers();
        ArrayList<ModifierOperation> list = modifiers.getModifiersList();
        syncDirtyVariables(layout, rc, modifiers, list);

        boolean needImplicitW =
                !modifiers.hasWidthModifier()
                        && layout.getWidthModifier() != null
                        && !layout.getWidthModifier().isWrap();
        boolean needImplicitH =
                !modifiers.hasHeightModifier()
                        && layout.getHeightModifier() != null
                        && !layout.getHeightModifier().isWrap();
        boolean needImplicitWIn =
                !modifiers.hasWidthInModifier()
                        && layout.getWidthModifier() != null
                        && layout.getWidthModifier().getWidthIn() != null;
        boolean needImplicitHIn =
                !modifiers.hasHeightInModifier()
                        && layout.getHeightModifier() != null
                        && layout.getHeightModifier().getHeightIn() != null;
        ArrayList<ModifierOperation> effectiveList = list;
        if (needImplicitW || needImplicitH || needImplicitWIn || needImplicitHIn) {
            effectiveList = new ArrayList<>(list.size() + 4);
            for (int i = 0; i < list.size(); i++) {
                effectiveList.add(list.get(i));
            }
            if (needImplicitW) {
                effectiveList.add(layout.getWidthModifier());
            }
            if (needImplicitH) {
                effectiveList.add(layout.getHeightModifier());
            }
            if (needImplicitWIn) {
                effectiveList.add(layout.getWidthModifier().getWidthIn());
            }
            if (needImplicitHIn) {
                effectiveList.add(layout.getHeightModifier().getHeightIn());
            }
        }
        return evalIntrinsicChain(
                layout, context, effectiveList, 0, horizontal, isMax, crossAvailable);
    }

    private static float evalIntrinsicChain(
            @NonNull LayoutManager layout,
            @NonNull PaintContext context,
            @NonNull ArrayList<ModifierOperation> list,
            int index,
            boolean horizontal,
            boolean isMax,
            float crossAvailable) {
        if (index >= list.size()) {
            return sanitizeNonNegative(
                    layout.computeInnerIntrinsicCompositional(
                            context, horizontal, isMax, crossAvailable));
        }
        ModifierOperation op = list.get(index);
        if (op instanceof PaddingModifierOperation) {
            PaddingModifierOperation pop = (PaddingModifierOperation) op;
            float padH =
                    sanitizeNonNegative(pop.getLeft()) + sanitizeNonNegative(pop.getRight());
            float padV =
                    sanitizeNonNegative(pop.getTop()) + sanitizeNonNegative(pop.getBottom());
            float padMain = horizontal ? padH : padV;
            float padCross = horizontal ? padV : padH;
            float nextCross =
                    isUnbounded(crossAvailable)
                            ? Float.MAX_VALUE
                            : Math.max(0f, crossAvailable - padCross);
            return evalIntrinsicChain(
                            layout, context, list, index + 1, horizontal, isMax, nextCross)
                    + padMain;
        }
        if (op instanceof WidthModifierOperation || op instanceof HeightModifierOperation) {
            boolean opHoriz = op instanceof WidthModifierOperation;
            DimensionModifierOperation dim = (DimensionModifierOperation) op;
            DimensionModifierOperation.Type type = dim.getType();
            if (opHoriz == horizontal) {
                if (type == DimensionModifierOperation.Type.EXACT
                        || type == DimensionModifierOperation.Type.EXACT_DP) {
                    return sanitizeNonNegative(dim.getValue());
                }
                if (type == DimensionModifierOperation.Type.INTRINSIC_MIN
                        || type == DimensionModifierOperation.Type.INTRINSIC_MAX) {
                    return evalIntrinsicChain(
                            layout,
                            context,
                            list,
                            index + 1,
                            horizontal,
                            type == DimensionModifierOperation.Type.INTRINSIC_MAX,
                            crossAvailable);
                }
                return evalIntrinsicChain(
                        layout, context, list, index + 1, horizontal, isMax, crossAvailable);
            } else {
                float nextCross = crossAvailable;
                if (type == DimensionModifierOperation.Type.EXACT
                        || type == DimensionModifierOperation.Type.EXACT_DP) {
                    float fixedCross = sanitizeNonNegative(dim.getValue());
                    nextCross =
                            isUnbounded(crossAvailable)
                                    ? fixedCross
                                    : Math.min(crossAvailable, fixedCross);
                }
                return evalIntrinsicChain(
                        layout, context, list, index + 1, horizontal, isMax, nextCross);
            }
        }
        if (op instanceof DimensionInModifierOperation) {
            DimensionInModifierOperation dimIn = (DimensionInModifierOperation) op;
            boolean isWidth = false;
            boolean isHeight = false;
            boolean isRequired = false;
            if (op instanceof WidthInModifierOperation) {
                isWidth = true;
            } else if (op instanceof HeightInModifierOperation) {
                isHeight = true;
            } else if (op instanceof DimensionConstraintsModifierOperation) {
                int t = ((DimensionConstraintsModifierOperation) op).getType();
                if (t == DimensionConstraintsModifierOperation.HORIZONTAL_CONSTRAINTS) {
                    isWidth = true;
                } else if (t
                        == DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS) {
                    isWidth = true;
                    isRequired = true;
                } else if (t == DimensionConstraintsModifierOperation.VERTICAL_CONSTRAINTS) {
                    isHeight = true;
                } else if (t
                        == DimensionConstraintsModifierOperation.REQUIRED_VERTICAL_CONSTRAINTS) {
                    isHeight = true;
                    isRequired = true;
                }
            }
            float cMin = dimIn.getMin();
            float cMax = dimIn.getMax();
            boolean hasMin = cMin >= 0f && cMin <= Float.MAX_VALUE;
            boolean hasMax = cMax >= 0f && !isUnbounded(cMax);
            boolean sameAxis = (horizontal && isWidth) || (!horizontal && isHeight);
            if (sameAxis) {
                float inner =
                        evalIntrinsicChain(
                                layout, context, list, index + 1, horizontal, isMax,
                                crossAvailable);
                float res = hasMin ? Math.max(inner, cMin) : inner;
                if (hasMax) {
                    float hi = hasMin ? Math.max(cMin, cMax) : cMax;
                    res = Math.min(res, hi);
                }
                return sanitizeNonNegative(res);
            } else if ((horizontal && isHeight) || (!horizontal && isWidth)) {
                float nextCross = crossAvailable;
                if (hasMax) {
                    nextCross =
                            isRequired || isUnbounded(nextCross)
                                    ? Math.max(0f, cMax)
                                    : Math.min(nextCross, Math.max(0f, cMax));
                }
                return evalIntrinsicChain(
                        layout, context, list, index + 1, horizontal, isMax, nextCross);
            }
        }
        return evalIntrinsicChain(
                layout, context, list, index + 1, horizontal, isMax, crossAvailable);
    }

    @Override
    public void measure(
            @NonNull LayoutManager layout,
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure) {
        RemoteContext rc = context.getContext();
        ComponentModifiers modifiers = layout.getComponentModifiers();
        ArrayList<ModifierOperation> list = modifiers.getModifiersList();

        // Sync dirty variable-backed layout manager & modifier fields before evaluating the chain.
        syncDirtyVariables(layout, rc, modifiers, list);

        // Normalize incoming bounds so 0 <= min <= max (and NaN/Infinity never leak).
        float inMinW = sanitizeNonNegative(minWidth);
        float inMaxW =
                isUnbounded(maxWidth)
                        ? Float.MAX_VALUE
                        : Math.max(inMinW, sanitizeNonNegative(maxWidth));
        float inMinH = sanitizeNonNegative(minHeight);
        float inMaxH =
                isUnbounded(maxHeight)
                        ? Float.MAX_VALUE
                        : Math.max(inMinH, sanitizeNonNegative(maxHeight));

        // Support programmatic tests that attach mWidthModifier / mHeightModifier or widthIn /
        // heightIn directly on the component without adding them to mComponentModifiers.
        WidthModifierOperation widthModifier = layout.getWidthModifier();
        HeightModifierOperation heightModifier = layout.getHeightModifier();
        boolean needImplicitW =
                widthModifier != null
                        && !modifiers.hasWidthModifier()
                        && !widthModifier.isWrap();
        boolean needImplicitH =
                heightModifier != null
                        && !modifiers.hasHeightModifier()
                        && !heightModifier.isWrap();
        boolean needImplicitWIn =
                widthModifier != null
                        && !modifiers.hasWidthInModifier()
                        && widthModifier.getWidthIn() != null;
        boolean needImplicitHIn =
                heightModifier != null
                        && !modifiers.hasHeightInModifier()
                        && heightModifier.getHeightIn() != null;

        // Pooled states come back reset; a fresh one is clean by construction. (A mocked context
        // may hand out null.)
        ChainState state = rc.obtainCompositionalChainState();
        boolean pooled = state != null;
        if (state == null) {
            state = new ChainState();
        }

        float finalW;
        float finalH;
        float finalContentW;
        float finalContentH;
        try {
            ArrayList<ModifierOperation> effectiveList = list;
            boolean hasExtraOps =
                    needImplicitW || needImplicitH || needImplicitWIn || needImplicitHIn;
            if (hasExtraOps) {
                if (state.mEffectiveModifiers == null) {
                    state.mEffectiveModifiers = new ArrayList<>(list.size() + 4);
                } else {
                    state.mEffectiveModifiers.clear();
                }
                effectiveList = state.mEffectiveModifiers;
                for (int i = 0; i < list.size(); i++) {
                    effectiveList.add(list.get(i));
                }
                if (needImplicitW) {
                    if (widthModifier.isDirty()) {
                        widthModifier.resolveVariables(rc);
                        widthModifier.markNotDirty();
                    }
                    effectiveList.add(widthModifier);
                }
                if (needImplicitH) {
                    if (heightModifier.isDirty()) {
                        heightModifier.resolveVariables(rc);
                        heightModifier.markNotDirty();
                    }
                    effectiveList.add(heightModifier);
                }
                if (needImplicitWIn) {
                    effectiveList.add(widthModifier.getWidthIn());
                }
                if (needImplicitHIn) {
                    effectiveList.add(heightModifier.getHeightIn());
                }
            }

            modifiers.prepareLayoutFrames(effectiveList.size());
            float vpW = rc.mViewportWidth > 0f ? rc.mViewportWidth : -1f;
            float vpH = rc.mViewportHeight > 0f ? rc.mViewportHeight : -1f;
            float savedVpW = rc.mViewportWidth;
            float savedVpH = rc.mViewportHeight;

            ComponentMeasure self = measure.get(layout);
            self.setSelfHidden(false);
            self.clearVisibilityOverride();

            state.mLayout = layout;
            state.mContext = context;
            state.mModifiers = modifiers;
            state.mList = effectiveList;
            state.mMeasure = measure;
            state.mPreMinW = inMinW;
            state.mPreMaxW = inMaxW;
            state.mPreMinH = inMinH;
            state.mPreMaxH = inMaxH;
            state.mAccumPadW = 0f;
            state.mAccumPadH = 0f;
            evalChain(state, self, inMinW, inMaxW, inMinH, inMaxH, vpW, vpH);

            rc.mViewportWidth = savedVpW;
            rc.mViewportHeight = savedVpH;

            finalW = state.mW;
            finalH = state.mH;
            finalContentW = state.mContentW;
            finalContentH = state.mContentH;
            modifiers.setLayoutContentFrame(
                    state.mContentOriginX, state.mContentOriginY, finalContentW, finalContentH);

            if (layout.getContent() != null) {
                ComponentMeasure cm = measure.get(layout.getContent());
                cm.setX(0f);
                cm.setY(0f);
                cm.setW(finalW);
                cm.setH(finalH);
            }

            self.setW(finalW);
            self.setH(finalH);
            int baseVis = Component.Visibility.clearOverride(layout.getMeasureVisibility(rc));
            int finalVis =
                    self.isSelfHidden()
                            ? Component.Visibility.add(baseVis, Component.Visibility.OVERRIDE_GONE)
                            : baseVis;
            // Keep transient OVERRIDE_GONE strictly on MeasurePass (never poison
            // mScheduledVisibility, or parents will permanently skip measuring this container
            // once space grows back).
            self.setVisibility(finalVis);
        } finally {
            state.reset();
            if (pooled) {
                rc.recycleCompositionalChainState(state);
            }
        }

        // Update component values with final measured size so child computePosition expressions
        // can read parent width/height during placement.
        layout.updateComponentValues(context, finalW, finalH);
        layout.placeChildrenCompositional(context, measure, finalContentW, finalContentH);
    }

    private static void clampAndCenterFrame(
            @NonNull ChainState out,
            int index,
            float minW,
            float maxW,
            float minH,
            float maxH) {
        // Compose Placeable coercion + apparentToRealOffset centering (Placeable.kt:76-89).
        float visW = clampAxis(minW, maxW, out.mW);
        float visH = clampAxis(minH, maxH, out.mH);
        float ox = (visW - out.mW) * 0.5f;
        float oy = (visH - out.mH) * 0.5f;
        out.mModifiers.setLayoutFrame(index, 0f, 0f, visW, visH);
        if (ox != 0f || oy != 0f) {
            out.mModifiers.shiftLayoutFramesAfter(index, ox, oy);
            out.mContentOriginX += ox;
            out.mContentOriginY += oy;
        }
        out.mW = visW;
        out.mH = visH;
    }

    private static void setScrollDimensions(
            @NonNull ModifierOperation op,
            boolean horiz,
            boolean vert,
            float hostW,
            float contentW,
            float hostH,
            float contentH) {
        if (op instanceof ScrollModifierOperation) {
            ScrollModifierOperation sop = (ScrollModifierOperation) op;
            if (horiz) {
                sop.setHorizontalScrollDimension(hostW, contentW);
            }
            if (vert) {
                sop.setVerticalScrollDimension(hostH, contentH);
            }
        } else {
            ScrollModifierOperation2 sop = (ScrollModifierOperation2) op;
            if (horiz) {
                sop.setHorizontalScrollDimension(hostW, contentW);
            }
            if (vert) {
                sop.setVerticalScrollDimension(hostH, contentH);
            }
        }
    }

    private static final byte KIND_PASS = 0;
    private static final byte KIND_PADDING = 1;
    private static final byte KIND_DIMENSION = 2;
    private static final byte KIND_SCROLL = 3;

    /** Narrows {@code out.mPreMin/MaxW} to the outer bounds implied by {@code [lo, hi]}. */
    private static void narrowPreW(@NonNull ChainState out, float lo, float hi) {
        float outerLo = clampAxis(out.mPreMinW, out.mPreMaxW, lo + out.mAccumPadW);
        float outerHi =
                isUnbounded(hi)
                        ? out.mPreMaxW
                        : clampAxis(out.mPreMinW, out.mPreMaxW, hi + out.mAccumPadW);
        out.mPreMinW = outerLo;
        out.mPreMaxW = Math.max(outerLo, outerHi);
    }

    /** Narrows {@code out.mPreMin/MaxH} to the outer bounds implied by {@code [lo, hi]}. */
    private static void narrowPreH(@NonNull ChainState out, float lo, float hi) {
        float outerLo = clampAxis(out.mPreMinH, out.mPreMaxH, lo + out.mAccumPadH);
        float outerHi =
                isUnbounded(hi)
                        ? out.mPreMaxH
                        : clampAxis(out.mPreMinH, out.mPreMaxH, hi + out.mAccumPadH);
        out.mPreMinH = outerLo;
        out.mPreMaxH = Math.max(outerLo, outerHi);
    }

    /**
     * Evaluates the modifier chain in two passes over the list: a forward pass narrows the
     * constraints modifier by modifier (recording the constraints each one received and its
     * kind), the inner content is measured once under the final constraints, and a backward pass
     * applies each modifier's size coercion and coordinator frame from the innermost to the
     * outermost, exactly as a recursive evaluation unwinds. Scroll viewport side effects are
     * saved per index and restored in the backward pass.
     */
    private void evalChain(
            @NonNull ChainState out,
            @NonNull ComponentMeasure self,
            float minW,
            float maxW,
            float minH,
            float maxH,
            float vpW,
            float vpH) {
        LayoutManager layout = out.mLayout;
        PaintContext context = out.mContext;
        ComponentModifiers modifiers = out.mModifiers;
        ArrayList<ModifierOperation> list = out.mList;
        MeasurePass measure = out.mMeasure;
        RemoteContext rc = context.getContext();
        int n = list.size();
        out.ensureCapacity(n);
        byte[] kinds = out.mKinds;
        float[] inc = out.mIncoming;

        // ---- forward: narrow constraints ----
        for (int i = 0; i < n; i++) {
            int b = i * 8;
            inc[b] = minW;
            inc[b + 1] = maxW;
            inc[b + 2] = minH;
            inc[b + 3] = maxH;
            inc[b + 4] = vpW;
            inc[b + 5] = vpH;
            ModifierOperation op = list.get(i);
            if (op instanceof PaddingModifierOperation) {
                kinds[i] = KIND_PADDING;
                PaddingModifierOperation pop = (PaddingModifierOperation) op;
                float pl = sanitizeNonNegative(pop.getLeft());
                float pt = sanitizeNonNegative(pop.getTop());
                float pr = sanitizeNonNegative(pop.getRight());
                float pb = sanitizeNonNegative(pop.getBottom());
                shrinkAxis(out.mWidthBounds, minW, maxW, pl + pr);
                shrinkAxis(out.mHeightBounds, minH, maxH, pt + pb);
                minW = out.mWidthBounds[0];
                maxW = out.mWidthBounds[1];
                minH = out.mHeightBounds[0];
                maxH = out.mHeightBounds[1];
                vpW = vpW >= 0f ? Math.max(0f, vpW - (pl + pr)) : -1f;
                vpH = vpH >= 0f ? Math.max(0f, vpH - (pt + pb)) : -1f;
                out.mAccumPadW += pl + pr;
                out.mAccumPadH += pt + pb;
            } else if (op instanceof WidthModifierOperation
                    || op instanceof HeightModifierOperation) {
                kinds[i] = KIND_DIMENSION;
                boolean horiz = op instanceof WidthModifierOperation;
                DimensionModifierOperation dim = (DimensionModifierOperation) op;
                float axisMin = horiz ? minW : minH;
                float axisMax = horiz ? maxW : maxH;
                float axisVp = horiz ? vpW : vpH;
                float nextMin = axisMin;
                float nextMax = axisMax;
                DimensionModifierOperation.Type type = dim.getType();
                if (type == DimensionModifierOperation.Type.EXACT
                        || type == DimensionModifierOperation.Type.EXACT_DP) {
                    float target = clampAxis(axisMin, axisMax, dim.getValue());
                    nextMin = target;
                    nextMax = target;
                } else if (type == DimensionModifierOperation.Type.FILL) {
                    if (!isUnbounded(axisMax)) {
                        float f = clampFillFraction(dim.getValue());
                        float target = clampAxis(axisMin, axisMax, axisMax * f);
                        nextMin = target;
                        nextMax = target;
                    }
                } else if (type
                        == (horiz
                                ? DimensionModifierOperation.Type.FILL_PARENT_MAX_WIDTH
                                : DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT)) {
                    float f = clampFillFraction(dim.getValue());
                    float basis =
                            axisVp >= 0f ? axisVp : (!isUnbounded(axisMax) ? axisMax : -1f);
                    if (basis >= 0f) {
                        float target = clampAxis(axisMin, axisMax, basis * f);
                        nextMin = target;
                        nextMax = target;
                    }
                } else if (type == DimensionModifierOperation.Type.INTRINSIC_MIN
                        || type == DimensionModifierOperation.Type.INTRINSIC_MAX) {
                    boolean isMax = type == DimensionModifierOperation.Type.INTRINSIC_MAX;
                    float crossMax = horiz ? maxH : maxW;
                    float intr =
                            evalIntrinsicChain(
                                    layout, context, list, i + 1, horiz, isMax, crossMax);
                    float target = clampAxis(axisMin, axisMax, intr);
                    nextMin = target;
                    nextMax = target;
                }
                if (horiz) {
                    minW = nextMin;
                    maxW = nextMax;
                    narrowPreW(out, minW, maxW);
                } else {
                    minH = nextMin;
                    maxH = nextMax;
                    narrowPreH(out, minH, maxH);
                }
            } else if (op instanceof DimensionInModifierOperation) {
                kinds[i] = KIND_DIMENSION;
                DimensionInModifierOperation dimIn = (DimensionInModifierOperation) op;
                boolean isWidth = false;
                boolean isHeight = false;
                boolean isRequired = false;
                if (op instanceof WidthInModifierOperation) {
                    isWidth = true;
                } else if (op instanceof HeightInModifierOperation) {
                    isHeight = true;
                } else if (op instanceof DimensionConstraintsModifierOperation) {
                    int t = ((DimensionConstraintsModifierOperation) op).getType();
                    if (t == DimensionConstraintsModifierOperation.HORIZONTAL_CONSTRAINTS) {
                        isWidth = true;
                    } else if (t
                            == DimensionConstraintsModifierOperation
                                    .REQUIRED_HORIZONTAL_CONSTRAINTS) {
                        isWidth = true;
                        isRequired = true;
                    } else if (t == DimensionConstraintsModifierOperation.VERTICAL_CONSTRAINTS) {
                        isHeight = true;
                    } else if (t
                            == DimensionConstraintsModifierOperation
                                    .REQUIRED_VERTICAL_CONSTRAINTS) {
                        isHeight = true;
                        isRequired = true;
                    }
                }
                if (isWidth) {
                    applyAxisConstraint(
                            out.mWidthBounds,
                            minW,
                            maxW,
                            dimIn.getMin(),
                            dimIn.getMax(),
                            isRequired);
                    minW = out.mWidthBounds[0];
                    maxW = out.mWidthBounds[1];
                    narrowPreW(out, minW, maxW);
                }
                if (isHeight) {
                    applyAxisConstraint(
                            out.mHeightBounds,
                            minH,
                            maxH,
                            dimIn.getMin(),
                            dimIn.getMax(),
                            isRequired);
                    minH = out.mHeightBounds[0];
                    maxH = out.mHeightBounds[1];
                    narrowPreH(out, minH, maxH);
                }
            } else if (op instanceof ScrollModifierOperation
                    || op instanceof ScrollModifierOperation2) {
                kinds[i] = KIND_SCROLL;
                boolean horiz =
                        op instanceof ScrollModifierOperation
                                ? ((ScrollModifierOperation) op).isHorizontalScroll()
                                : ((ScrollModifierOperation2) op).isHorizontalScroll();
                boolean vert =
                        op instanceof ScrollModifierOperation
                                ? ((ScrollModifierOperation) op).isVerticalScroll()
                                : ((ScrollModifierOperation2) op).isVerticalScroll();
                inc[b + 6] = rc.mViewportWidth;
                inc[b + 7] = rc.mViewportHeight;
                if (horiz) {
                    if (!isUnbounded(maxW)) {
                        vpW = maxW;
                        rc.mViewportWidth = maxW;
                    }
                    maxW = Float.MAX_VALUE;
                }
                if (vert) {
                    if (!isUnbounded(maxH)) {
                        vpH = maxH;
                        rc.mViewportHeight = maxH;
                    }
                    maxH = Float.MAX_VALUE;
                }
            } else {
                kinds[i] = KIND_PASS;
            }
        }

        // ---- inner content under the final constraints ----
        if (!isUnbounded(maxW) && minW == maxW) {
            self.setW(maxW);
        }
        if (!isUnbounded(maxH) && minH == maxH) {
            self.setH(maxH);
        }
        if (layout.hasComponentValues()) {
            float preW =
                    (!isUnbounded(out.mPreMaxW) && out.mPreMinW == out.mPreMaxW)
                            ? out.mPreMaxW
                            : (!layout.mFirstLayout ? layout.getLayoutWidth() : out.mPreMinW);
            float preH =
                    (!isUnbounded(out.mPreMaxH) && out.mPreMinH == out.mPreMaxH)
                            ? out.mPreMaxH
                            : (!layout.mFirstLayout ? layout.getLayoutHeight() : out.mPreMinH);
            layout.updateComponentValues(context, preW, preH);
        } else {
            layout.flushDirtyVariableOperations(rc);
        }
        out.mInnerSize.setWidth(0f);
        out.mInnerSize.setHeight(0f);
        layout.measureInnerCompositional(context, minW, maxW, minH, maxH, measure, out.mInnerSize);
        float innerW = Math.max(0f, out.mInnerSize.getWidth());
        float innerH = Math.max(0f, out.mInnerSize.getHeight());
        float cw = clampAxis(minW, maxW, innerW);
        float ch = clampAxis(minH, maxH, innerH);
        out.mContentW = cw;
        out.mContentH = ch;
        out.mContentOriginX = (cw - innerW) * 0.5f;
        out.mContentOriginY = (ch - innerH) * 0.5f;
        out.mW = cw;
        out.mH = ch;

        // ---- backward: coerce sizes and bind frames, innermost first ----
        for (int i = n - 1; i >= 0; i--) {
            int b = i * 8;
            float iMinW = inc[b];
            float iMaxW = inc[b + 1];
            float iMinH = inc[b + 2];
            float iMaxH = inc[b + 3];
            switch (kinds[i]) {
                case KIND_PADDING: {
                    PaddingModifierOperation pop = (PaddingModifierOperation) list.get(i);
                    float pl = sanitizeNonNegative(pop.getLeft());
                    float pt = sanitizeNonNegative(pop.getTop());
                    float pr = sanitizeNonNegative(pop.getRight());
                    float pb = sanitizeNonNegative(pop.getBottom());
                    float outerW = clampAxis(iMinW, iMaxW, out.mW + pl + pr);
                    float outerH = clampAxis(iMinH, iMaxH, out.mH + pt + pb);
                    modifiers.setLayoutFrame(i, 0f, 0f, outerW, outerH);
                    modifiers.shiftLayoutFramesAfter(i, pl, pt);
                    out.mContentOriginX += pl;
                    out.mContentOriginY += pt;
                    out.mW = outerW;
                    out.mH = outerH;
                    break;
                }
                case KIND_DIMENSION:
                    clampAndCenterFrame(out, i, iMinW, iMaxW, iMinH, iMaxH);
                    break;
                case KIND_SCROLL: {
                    ModifierOperation op = list.get(i);
                    boolean horiz =
                            op instanceof ScrollModifierOperation
                                    ? ((ScrollModifierOperation) op).isHorizontalScroll()
                                    : ((ScrollModifierOperation2) op).isHorizontalScroll();
                    boolean vert =
                            op instanceof ScrollModifierOperation
                                    ? ((ScrollModifierOperation) op).isVerticalScroll()
                                    : ((ScrollModifierOperation2) op).isVerticalScroll();
                    rc.mViewportWidth = inc[b + 6];
                    rc.mViewportHeight = inc[b + 7];
                    float contentDimW = out.mW;
                    float contentDimH = out.mH;
                    float hostW = clampAxis(iMinW, iMaxW, contentDimW);
                    float hostH = clampAxis(iMinH, iMaxH, contentDimH);
                    setScrollDimensions(op, horiz, vert, hostW, contentDimW, hostH, contentDimH);
                    modifiers.setLayoutFrame(i, 0f, 0f, hostW, hostH);
                    out.mW = hostW;
                    out.mH = hostH;
                    break;
                }
                default:
                    // Decorators, Offset (resolved live at paint/hit time), Clickable, ZIndex,
                    // etc.: constraints pass through, the frame is bound to the downstream size.
                    modifiers.setLayoutFrame(i, 0f, 0f, out.mW, out.mH);
                    break;
            }
        }
    }

}
