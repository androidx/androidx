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

        /** Resets all scratch fields and clears any temporary modifier references. */
        public void reset() {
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
            @Nullable RemoteContext rc,
            @NonNull ComponentModifiers modifiers,
            @NonNull ArrayList<ModifierOperation> list) {
        if (rc != null && layout.isDirty() && layout instanceof VariableSupport) {
            ((VariableSupport) layout).updateVariables(rc);
            layout.markNotDirty();
        }
        if (rc != null && modifiers.hasVariableModifier()) {
            boolean paddingDirty = false;
            for (int i = 0; i < list.size(); i++) {
                ModifierOperation op = list.get(i);
                if (op.isDirty() && op instanceof VariableSupport) {
                    ((VariableSupport) op).updateVariables(rc);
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
            if (rc == null) {
                return 0f;
            }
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

        ChainState state = rc != null ? rc.obtainCompositionalChainState() : null;
        boolean pooled = state != null;
        if (state == null) {
            state = new ChainState();
        }
        state.reset();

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

            modifiers.prepareLayoutFrames(effectiveList.size());
            float vpW = (rc != null && rc.mViewportWidth > 0f) ? rc.mViewportWidth : -1f;
            float vpH = (rc != null && rc.mViewportHeight > 0f) ? rc.mViewportHeight : -1f;
            float savedVpW = rc != null ? rc.mViewportWidth : 0f;
            float savedVpH = rc != null ? rc.mViewportHeight : 0f;

            ComponentMeasure self = measure.get(layout);
            self.setSelfHidden(false);
            self.clearVisibilityOverride();

            state.mPreMinW = inMinW;
            state.mPreMaxW = inMaxW;
            state.mPreMinH = inMinH;
            state.mPreMaxH = inMaxH;
            state.mAccumPadW = 0f;
            state.mAccumPadH = 0f;
            evalChain(
                    layout,
                    context,
                    modifiers,
                    effectiveList,
                    0,
                    inMinW,
                    inMaxW,
                    inMinH,
                    inMaxH,
                    vpW,
                    vpH,
                    measure,
                    state);

            if (rc != null) {
                rc.mViewportWidth = savedVpW;
                rc.mViewportHeight = savedVpH;
            }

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
            if (pooled) {
                rc.recycleCompositionalChainState(state);
            }
        }

        // Update component values with final measured size so child computePosition expressions
        // can read parent width/height during placement.
        layout.updateComponentValues(context, finalW, finalH);
        layout.placeChildrenCompositional(context, measure, finalContentW, finalContentH);
    }

    private void evalChain(
            @NonNull LayoutManager layout,
            @NonNull PaintContext context,
            @NonNull ComponentModifiers modifiers,
            @NonNull ArrayList<ModifierOperation> list,
            int index,
            float minW,
            float maxW,
            float minH,
            float maxH,
            float vpW,
            float vpH,
            @NonNull MeasurePass measure,
            @NonNull ChainState out) {
        if (index >= list.size()) {
            // Base case: measure inner content / children under exact inner constraints.
            ComponentMeasure selfMeasure = measure.get(layout);
            if (!isUnbounded(maxW) && minW == maxW) {
                selfMeasure.setW(maxW);
            }
            if (!isUnbounded(maxH) && minH == maxH) {
                selfMeasure.setH(maxH);
            }
            if (layout.hasComponentValues()) {
                float preW =
                        (!isUnbounded(out.mPreMaxW) && out.mPreMinW == out.mPreMaxW)
                                ? out.mPreMaxW
                                : (!layout.mFirstLayout
                                        ? layout.getLayoutWidth()
                                        : out.mPreMinW);
                float preH =
                        (!isUnbounded(out.mPreMaxH) && out.mPreMinH == out.mPreMaxH)
                                ? out.mPreMaxH
                                : (!layout.mFirstLayout
                                        ? layout.getLayoutHeight()
                                        : out.mPreMinH);
                layout.updateComponentValues(context, preW, preH);
            }
            out.mInnerSize.setWidth(0f);
            out.mInnerSize.setHeight(0f);
            layout.measureInnerCompositional(
                    context, minW, maxW, minH, maxH, measure, out.mInnerSize);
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
            return;
        }

        ModifierOperation op = list.get(index);
        RemoteContext rc = context.getContext();

        if (op instanceof PaddingModifierOperation) {
            PaddingModifierOperation pop = (PaddingModifierOperation) op;
            float pl = sanitizeNonNegative(pop.getLeft());
            float pt = sanitizeNonNegative(pop.getTop());
            float pr = sanitizeNonNegative(pop.getRight());
            float pb = sanitizeNonNegative(pop.getBottom());
            shrinkAxis(out.mWidthBounds, minW, maxW, pl + pr);
            shrinkAxis(out.mHeightBounds, minH, maxH, pt + pb);
            float nextMinW = out.mWidthBounds[0];
            float nextMaxW = out.mWidthBounds[1];
            float nextMinH = out.mHeightBounds[0];
            float nextMaxH = out.mHeightBounds[1];
            float nextVpW = vpW >= 0f ? Math.max(0f, vpW - (pl + pr)) : -1f;
            float nextVpH = vpH >= 0f ? Math.max(0f, vpH - (pt + pb)) : -1f;
            out.mAccumPadW += pl + pr;
            out.mAccumPadH += pt + pb;

            evalChain(
                    layout,
                    context,
                    modifiers,
                    list,
                    index + 1,
                    nextMinW,
                    nextMaxW,
                    nextMinH,
                    nextMaxH,
                    nextVpW,
                    nextVpH,
                    measure,
                    out);

            float outerW = clampAxis(minW, maxW, out.mW + pl + pr);
            float outerH = clampAxis(minH, maxH, out.mH + pt + pb);
            modifiers.setLayoutFrame(index, 0f, 0f, outerW, outerH);
            modifiers.shiftLayoutFramesAfter(index, pl, pt);
            out.mContentOriginX += pl;
            out.mContentOriginY += pt;
            out.mW = outerW;
            out.mH = outerH;
            return;
        }

        if (op instanceof WidthModifierOperation) {
            WidthModifierOperation wop = (WidthModifierOperation) op;
            float nextMinW = minW;
            float nextMaxW = maxW;
            DimensionModifierOperation.Type type = wop.getType();
            if (type == DimensionModifierOperation.Type.EXACT
                    || type == DimensionModifierOperation.Type.EXACT_DP) {
                float target = clampAxis(minW, maxW, wop.getValue());
                nextMinW = target;
                nextMaxW = target;
            } else if (type == DimensionModifierOperation.Type.FILL) {
                if (!isUnbounded(maxW)) {
                    float f = clampFillFraction(wop.getValue());
                    float target = clampAxis(minW, maxW, maxW * f);
                    nextMinW = target;
                    nextMaxW = target;
                }
            } else if (type == DimensionModifierOperation.Type.FILL_PARENT_MAX_WIDTH) {
                float f = clampFillFraction(wop.getValue());
                float basis = vpW >= 0f ? vpW : (!isUnbounded(maxW) ? maxW : -1f);
                if (basis >= 0f) {
                    float target = clampAxis(minW, maxW, basis * f);
                    nextMinW = target;
                    nextMaxW = target;
                }
            } else if (type == DimensionModifierOperation.Type.INTRINSIC_MIN
                    || type == DimensionModifierOperation.Type.INTRINSIC_MAX) {
                boolean isMax = type == DimensionModifierOperation.Type.INTRINSIC_MAX;
                float intr =
                        evalIntrinsicChain(
                                layout, context, list, index + 1, true, isMax, maxH);
                float target = clampAxis(minW, maxW, intr);
                nextMinW = target;
                nextMaxW = target;
            }
            float outerLo = clampAxis(out.mPreMinW, out.mPreMaxW, nextMinW + out.mAccumPadW);
            float outerHi =
                    isUnbounded(nextMaxW)
                            ? out.mPreMaxW
                            : clampAxis(out.mPreMinW, out.mPreMaxW, nextMaxW + out.mAccumPadW);
            out.mPreMinW = outerLo;
            out.mPreMaxW = Math.max(outerLo, outerHi);

            evalChain(
                    layout,
                    context,
                    modifiers,
                    list,
                    index + 1,
                    nextMinW,
                    nextMaxW,
                    minH,
                    maxH,
                    vpW,
                    vpH,
                    measure,
                    out);

            float visW = clampAxis(minW, maxW, out.mW);
            float ox = (visW - out.mW) * 0.5f;
            modifiers.setLayoutFrame(index, 0f, 0f, visW, out.mH);
            if (ox != 0f) {
                modifiers.shiftLayoutFramesAfter(index, ox, 0f);
                out.mContentOriginX += ox;
            }
            out.mW = visW;
            return;
        }

        if (op instanceof HeightModifierOperation) {
            HeightModifierOperation hop = (HeightModifierOperation) op;
            float nextMinH = minH;
            float nextMaxH = maxH;
            DimensionModifierOperation.Type type = hop.getType();
            if (type == DimensionModifierOperation.Type.EXACT
                    || type == DimensionModifierOperation.Type.EXACT_DP) {
                float target = clampAxis(minH, maxH, hop.getValue());
                nextMinH = target;
                nextMaxH = target;
            } else if (type == DimensionModifierOperation.Type.FILL) {
                if (!isUnbounded(maxH)) {
                    float f = clampFillFraction(hop.getValue());
                    float target = clampAxis(minH, maxH, maxH * f);
                    nextMinH = target;
                    nextMaxH = target;
                }
            } else if (type == DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT) {
                float f = clampFillFraction(hop.getValue());
                float basis = vpH >= 0f ? vpH : (!isUnbounded(maxH) ? maxH : -1f);
                if (basis >= 0f) {
                    float target = clampAxis(minH, maxH, basis * f);
                    nextMinH = target;
                    nextMaxH = target;
                }
            } else if (type == DimensionModifierOperation.Type.INTRINSIC_MIN
                    || type == DimensionModifierOperation.Type.INTRINSIC_MAX) {
                boolean isMax = type == DimensionModifierOperation.Type.INTRINSIC_MAX;
                float intr =
                        evalIntrinsicChain(
                                layout, context, list, index + 1, false, isMax, maxW);
                float target = clampAxis(minH, maxH, intr);
                nextMinH = target;
                nextMaxH = target;
            }
            float outerLo = clampAxis(out.mPreMinH, out.mPreMaxH, nextMinH + out.mAccumPadH);
            float outerHi =
                    isUnbounded(nextMaxH)
                            ? out.mPreMaxH
                            : clampAxis(out.mPreMinH, out.mPreMaxH, nextMaxH + out.mAccumPadH);
            out.mPreMinH = outerLo;
            out.mPreMaxH = Math.max(outerLo, outerHi);

            evalChain(
                    layout,
                    context,
                    modifiers,
                    list,
                    index + 1,
                    minW,
                    maxW,
                    nextMinH,
                    nextMaxH,
                    vpW,
                    vpH,
                    measure,
                    out);

            float visH = clampAxis(minH, maxH, out.mH);
            float oy = (visH - out.mH) * 0.5f;
            modifiers.setLayoutFrame(index, 0f, 0f, out.mW, visH);
            if (oy != 0f) {
                modifiers.shiftLayoutFramesAfter(index, 0f, oy);
                out.mContentOriginY += oy;
            }
            out.mH = visH;
            return;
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

            float nextMinW = minW;
            float nextMaxW = maxW;
            float nextMinH = minH;
            float nextMaxH = maxH;
            if (isWidth) {
                applyAxisConstraint(
                        out.mWidthBounds, minW, maxW, dimIn.getMin(), dimIn.getMax(), isRequired);
                nextMinW = out.mWidthBounds[0];
                nextMaxW = out.mWidthBounds[1];
                float outerLo = clampAxis(out.mPreMinW, out.mPreMaxW, nextMinW + out.mAccumPadW);
                float outerHi =
                        isUnbounded(nextMaxW)
                                ? out.mPreMaxW
                                : clampAxis(out.mPreMinW, out.mPreMaxW, nextMaxW + out.mAccumPadW);
                out.mPreMinW = outerLo;
                out.mPreMaxW = Math.max(outerLo, outerHi);
            }
            if (isHeight) {
                applyAxisConstraint(
                        out.mHeightBounds, minH, maxH, dimIn.getMin(), dimIn.getMax(), isRequired);
                nextMinH = out.mHeightBounds[0];
                nextMaxH = out.mHeightBounds[1];
                float outerLo = clampAxis(out.mPreMinH, out.mPreMaxH, nextMinH + out.mAccumPadH);
                float outerHi =
                        isUnbounded(nextMaxH)
                                ? out.mPreMaxH
                                : clampAxis(out.mPreMinH, out.mPreMaxH, nextMaxH + out.mAccumPadH);
                out.mPreMinH = outerLo;
                out.mPreMaxH = Math.max(outerLo, outerHi);
            }

            evalChain(
                    layout,
                    context,
                    modifiers,
                    list,
                    index + 1,
                    nextMinW,
                    nextMaxW,
                    nextMinH,
                    nextMaxH,
                    vpW,
                    vpH,
                    measure,
                    out);

            // Compose Placeable coercion + apparentToRealOffset centering (Placeable.kt:76-89).
            float visW = clampAxis(minW, maxW, out.mW);
            float visH = clampAxis(minH, maxH, out.mH);
            float ox = (visW - out.mW) * 0.5f;
            float oy = (visH - out.mH) * 0.5f;
            modifiers.setLayoutFrame(index, 0f, 0f, visW, visH);
            if (ox != 0f || oy != 0f) {
                modifiers.shiftLayoutFramesAfter(index, ox, oy);
                out.mContentOriginX += ox;
                out.mContentOriginY += oy;
            }
            out.mW = visW;
            out.mH = visH;
            return;
        }

        if (op instanceof ScrollModifierOperation || op instanceof ScrollModifierOperation2) {
            boolean horiz;
            boolean vert;
            if (op instanceof ScrollModifierOperation) {
                ScrollModifierOperation sop = (ScrollModifierOperation) op;
                horiz = sop.isHorizontalScroll();
                vert = sop.isVerticalScroll();
            } else {
                ScrollModifierOperation2 sop = (ScrollModifierOperation2) op;
                horiz = sop.isHorizontalScroll();
                vert = sop.isVerticalScroll();
            }
            float prevVpW = rc != null ? rc.mViewportWidth : 0f;
            float prevVpH = rc != null ? rc.mViewportHeight : 0f;
            float nextMinW = minW;
            float nextMaxW = maxW;
            float nextMinH = minH;
            float nextMaxH = maxH;
            float nextVpW = vpW;
            float nextVpH = vpH;
            if (horiz) {
                if (!isUnbounded(maxW)) {
                    nextVpW = maxW;
                    if (rc != null) {
                        rc.mViewportWidth = maxW;
                    }
                }
                nextMaxW = Float.MAX_VALUE;
            }
            if (vert) {
                if (!isUnbounded(maxH)) {
                    nextVpH = maxH;
                    if (rc != null) {
                        rc.mViewportHeight = maxH;
                    }
                }
                nextMaxH = Float.MAX_VALUE;
            }

            // Single-pass Compose ScrollingLayoutNode measure!
            evalChain(
                    layout,
                    context,
                    modifiers,
                    list,
                    index + 1,
                    nextMinW,
                    nextMaxW,
                    nextMinH,
                    nextMaxH,
                    nextVpW,
                    nextVpH,
                    measure,
                    out);

            if (rc != null) {
                rc.mViewportWidth = prevVpW;
                rc.mViewportHeight = prevVpH;
            }

            float contentDimW = out.mW;
            float contentDimH = out.mH;
            float hostW = clampAxis(minW, maxW, contentDimW);
            float hostH = clampAxis(minH, maxH, contentDimH);
            if (op instanceof ScrollModifierOperation) {
                ScrollModifierOperation sop = (ScrollModifierOperation) op;
                if (horiz) {
                    sop.setHorizontalScrollDimension(hostW, contentDimW);
                }
                if (vert) {
                    sop.setVerticalScrollDimension(hostH, contentDimH);
                }
            } else {
                ScrollModifierOperation2 sop = (ScrollModifierOperation2) op;
                if (horiz) {
                    sop.setHorizontalScrollDimension(hostW, contentDimW);
                }
                if (vert) {
                    sop.setVerticalScrollDimension(hostH, contentDimH);
                }
            }
            modifiers.setLayoutFrame(index, 0f, 0f, hostW, hostH);
            out.mW = hostW;
            out.mH = hostH;
            return;
        }

        // Decorators, Offset (resolved live at paint/hit time), Clickable, ZIndex, etc.:
        // pass constraints unchanged and bind this modifier's frame to the downstream size.
        evalChain(
                layout,
                context,
                modifiers,
                list,
                index + 1,
                minW,
                maxW,
                minH,
                maxH,
                vpW,
                vpH,
                measure,
                out);
        modifiers.setLayoutFrame(index, 0f, 0f, out.mW, out.mH);
    }
}
