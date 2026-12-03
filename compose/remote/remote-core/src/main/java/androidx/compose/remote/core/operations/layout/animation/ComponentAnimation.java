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
package androidx.compose.remote.core.operations.layout.animation;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.operations.BitmapData;
import androidx.compose.remote.core.operations.FloatFunctionDefine;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure;
import androidx.compose.remote.core.operations.paint.PaintBundle;
import androidx.compose.remote.core.operations.utilities.easing.Easing;
import androidx.compose.remote.core.operations.utilities.easing.FloatAnimation;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Dual-box stateless functional animation controller for compositional measure
 * ({@code LayoutManager.COMPOSITIONAL_MEASURE}), matching {@code RemoteLayout/IdealSpec.lean}:
 * <ul>
 *   <li>Authoritative layout state ({@code Component.mLayoutX/Y/Width/Height/Visibility}) is NEVER
 *       overwritten by this controller.
 *   <li>Independent geometry {@code RectTrack} with elapsed-time completion (safe for
 *       overshoot/elastic curves) and C0-continuous mid-flight retargeting.
 *   <li>Orthogonal {@code PresenceTrack} carrying {@code (startAlpha, targetAlpha, frozenDelay)}
 *       for C0-continuous opacity reversals (e.g. {@code 0.8 -> 0.8}, never snapping to {@code 0}),
 *       silent {@code INVISIBLE <-> GONE} transitions, and frozen {@code AFTER} delays.
 * </ul>
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class ComponentAnimation {

    private static final FloatAnimation EASING_STANDARD = createUnitEasing(Easing.CUBIC_STANDARD);
    private static final FloatAnimation EASING_ACCELERATE =
            createUnitEasing(Easing.CUBIC_ACCELERATE);
    private static final FloatAnimation EASING_DECELERATE =
            createUnitEasing(Easing.CUBIC_DECELERATE);
    private static final FloatAnimation EASING_LINEAR = createUnitEasing(Easing.CUBIC_LINEAR);
    private static final FloatAnimation EASING_ANTICIPATE =
            createUnitEasing(Easing.CUBIC_ANTICIPATE);
    private static final FloatAnimation EASING_OVERSHOOT =
            createUnitEasing(Easing.CUBIC_OVERSHOOT);
    private static final FloatAnimation EASING_BOUNCE = createUnitEasing(Easing.EASE_OUT_BOUNCE);
    private static final FloatAnimation EASING_ELASTIC = createUnitEasing(Easing.EASE_OUT_ELASTIC);

    private final @NonNull Component mComponent;
    private final @NonNull PaintBundle mPaint = new PaintBundle();
    private float @Nullable [] mPrevCustomArgsScratch;
    private boolean mPrevCustomArgsInUse = false;

    // ---- Geometry Track (RectTrack) ----
    private boolean mHasGeomTrack = false;
    private float mStartX;
    private float mStartY;
    private float mStartW;
    private float mStartH;
    private float mTargetX;
    private float mTargetY;
    private float mTargetW;
    private float mTargetH;
    private long mGeomStartTime;
    private float mGeomDurationMs;
    private @Nullable FloatAnimation mGeomEasing;

    // ---- Orthogonal Presence Track (Opacity / Enter / Exit) ----
    private boolean mHasPresenceTrack = false;
    private float mStartAlpha = 1f;
    private float mTargetAlpha = 1f;
    private long mPresenceStartTime;
    private float mFrozenDelayMs;
    private float mPresenceDurationMs;
    private @Nullable FloatAnimation mPresenceEasing;
    private int mTargetVisibility;
    private AnimationSpec.@NonNull ANIMATION mEnterPreset = AnimationSpec.ANIMATION.FADE_IN;
    private AnimationSpec.@NonNull ANIMATION mExitPreset = AnimationSpec.ANIMATION.FADE_OUT;
    private int mEnterFunctionId = -1;
    private int mExitFunctionId = -1;
    private @Nullable ParticleAnimation mParticleAnimation;
    private @Nullable ComponentMeasure mParticleMeasureScratch;
    private boolean mHoldingLayout = false;

    // Preserved exit rect when layout transitions VISIBLE -> GONE (layout box becomes empty).
    private boolean mHasExitBox = false;
    private float mExitX;
    private float mExitY;
    private float mExitW;
    private float mExitH;

    // Last evaluated presented state (for O(1) paint & ComponentValue publication).
    private float mPresentedX;
    private float mPresentedY;
    private float mPresentedW;
    private float mPresentedH;
    private float mPresentedAlpha = 1f;
    private float mPresenceProgress = 0f;
    private boolean mInFrozenDelay = false;
    private boolean mHasEvaluated = false;
    private long mLastEvaluatedTime = 0L;

    public ComponentAnimation(@NonNull Component component) {
        mComponent = component;
        resetFromComponent(component);
    }

    /** Resets all animation track state so this instance can be reused without reallocation. */
    public void resetFromComponent(@NonNull Component component) {
        mHasGeomTrack = false;
        mStartX = 0f;
        mStartY = 0f;
        mStartW = 0f;
        mStartH = 0f;
        mTargetX = 0f;
        mTargetY = 0f;
        mTargetW = 0f;
        mTargetH = 0f;
        mGeomStartTime = 0L;
        mGeomDurationMs = 0f;
        mGeomEasing = null;
        mHasPresenceTrack = false;
        mPresenceStartTime = 0L;
        mFrozenDelayMs = 0f;
        mPresenceDurationMs = 0f;
        mPresenceEasing = null;
        mEnterPreset = AnimationSpec.ANIMATION.FADE_IN;
        mExitPreset = AnimationSpec.ANIMATION.FADE_OUT;
        mEnterFunctionId = -1;
        mExitFunctionId = -1;
        mHoldingLayout = false;
        mHasExitBox = false;
        mExitX = 0f;
        mExitY = 0f;
        mExitW = 0f;
        mExitH = 0f;
        mPresenceProgress = 0f;
        mInFrozenDelay = false;
        mHasEvaluated = false;
        mLastEvaluatedTime = 0L;
        mPresentedX = component.getLayoutX();
        mPresentedY = component.getLayoutY();
        mPresentedW = component.getLayoutWidth();
        mPresentedH = component.getLayoutHeight();
        mTargetVisibility = component.getLayoutVis();
        mPresentedAlpha = visTargetAlpha(mTargetVisibility);
        mStartAlpha = mPresentedAlpha;
        mTargetAlpha = mPresentedAlpha;
    }

    /** Maps a visibility value to steady-state opacity ({@code 1} if visible, else {@code 0}). */
    public static float visTargetAlpha(int visibility) {
        return Component.Visibility.isVisible(visibility) ? 1f : 0f;
    }

    /**
     * Returns true if transitioning from {@code (oldX, oldY, oldW, oldH, oldVis)} to
     * {@code (newX, newY, newW, newH, newVis)} requires starting a geometry or visibility track.
     */
    public static boolean hasAnimatableChange(
            float oldX,
            float oldY,
            float oldW,
            float oldH,
            int oldVis,
            float newX,
            float newY,
            float newW,
            float newH,
            int newVis) {
        if (visTargetAlpha(oldVis) != visTargetAlpha(newVis)) {
            return true;
        }
        return !Component.Visibility.isGone(oldVis)
                && !Component.Visibility.isGone(newVis)
                && (oldX != newX || oldY != newY || oldW != newW || oldH != newH);
    }

    private static float clamp01(float v) {
        return v > 0f ? (v < 1f ? v : 1f) : 0f;
    }

    private static float sanitizeDuration(float v) {
        return (v > 0f && v <= Float.MAX_VALUE) ? v : 0f;
    }

    private static @NonNull FloatAnimation createUnitEasing(int easingType) {
        FloatAnimation anim = new FloatAnimation(easingType, 1f, null, 0f, Float.NaN);
        anim.setTargetValue(1f);
        return anim;
    }

    private static @NonNull FloatAnimation getEasing(int easingType) {
        switch (easingType) {
            case Easing.CUBIC_ACCELERATE:
                return EASING_ACCELERATE;
            case Easing.CUBIC_DECELERATE:
                return EASING_DECELERATE;
            case Easing.CUBIC_LINEAR:
                return EASING_LINEAR;
            case Easing.CUBIC_ANTICIPATE:
                return EASING_ANTICIPATE;
            case Easing.CUBIC_OVERSHOOT:
                return EASING_OVERSHOOT;
            case Easing.EASE_OUT_BOUNCE:
                return EASING_BOUNCE;
            case Easing.EASE_OUT_ELASTIC:
                return EASING_ELASTIC;
            case Easing.CUBIC_STANDARD:
            default:
                return EASING_STANDARD;
        }
    }

    private static float evalTrackProgress(
            @Nullable FloatAnimation easing, float durationMs, long elapsedMs) {
        if (durationMs <= 0f) {
            return elapsedMs < 0L ? 0f : 1f;
        }
        if (elapsedMs <= 0L) {
            return 0f;
        }
        if (elapsedMs >= durationMs) {
            return 1f;
        }
        float normalizedTime = elapsedMs / durationMs;
        if (easing == null) {
            return normalizedTime;
        }
        float v = easing.get(normalizedTime);
        return Float.isNaN(v) ? normalizedTime : v;
    }

    /** Evaluates current presented geometry and alpha at {@code nowMs}. */
    public void evaluate(long nowMs) {
        if (mHasGeomTrack) {
            float p = evalTrackProgress(mGeomEasing, mGeomDurationMs, nowMs - mGeomStartTime);
            mPresentedX = mStartX + (mTargetX - mStartX) * p;
            mPresentedY = mStartY + (mTargetY - mStartY) * p;
            mPresentedW = mStartW + (mTargetW - mStartW) * p;
            mPresentedH = mStartH + (mTargetH - mStartH) * p;
        } else if (mHasExitBox) {
            mPresentedX = mExitX;
            mPresentedY = mExitY;
            mPresentedW = mExitW;
            mPresentedH = mExitH;
        } else {
            mPresentedX = mComponent.getLayoutX();
            mPresentedY = mComponent.getLayoutY();
            mPresentedW = mComponent.getLayoutWidth();
            mPresentedH = mComponent.getLayoutHeight();
        }

        if (mHasPresenceTrack) {
            long el = nowMs - mPresenceStartTime;
            if (mFrozenDelayMs > 0f && el < mFrozenDelayMs) {
                mInFrozenDelay = true;
                mPresenceProgress = 0f;
                mPresentedAlpha = clamp01(mStartAlpha);
            } else {
                mInFrozenDelay = false;
                long fadeElapsed = (long) Math.max(0f, el - mFrozenDelayMs);
                float vp = evalTrackProgress(mPresenceEasing, mPresenceDurationMs, fadeElapsed);
                mPresenceProgress = vp;
                mPresentedAlpha = clamp01(mStartAlpha + (mTargetAlpha - mStartAlpha) * vp);
            }
        } else {
            mInFrozenDelay = false;
            mPresenceProgress = 1f;
            mPresentedAlpha = clamp01(mTargetAlpha);
        }
        mHasEvaluated = true;
        mLastEvaluatedTime = nowMs;
    }

    /**
     * Updates or starts geometry and/or presence tracks when the authoritative layout snapshot
     * transitions from {@code (oldX, oldY, oldW, oldH, oldVis)} to
     * {@code (newX, newY, newW, newH, newVis)}.
     *
     * @return true if at least one track is active (animation needed)
     */
    public boolean onLayoutChanged(
            float oldX,
            float oldY,
            float oldW,
            float oldH,
            int oldVis,
            float newX,
            float newY,
            float newW,
            float newH,
            int newVis,
            @NonNull AnimationSpec spec,
            boolean holdingLayout,
            long nowMs) {
        // Snapshot exact current presented state before retargeting (guarantees C0 continuity!).
        evaluate(nowMs);
        mEnterPreset = spec.getEnterAnimation();
        mExitPreset = spec.getExitAnimation();
        mEnterFunctionId = spec.getEnterFunctionId();
        mExitFunctionId = spec.getExitFunctionId();

        boolean oldGone = Component.Visibility.isGone(oldVis);
        boolean newGone = Component.Visibility.isGone(newVis);
        boolean geomChanged =
                !oldGone
                        && !newGone
                        && (oldX != newX || oldY != newY || oldW != newW || oldH != newH);
        boolean visChanged = visTargetAlpha(oldVis) != visTargetAlpha(newVis);

        // 1. Update geometry track independently of presence track.
        if (newGone) {
            // Preserve live presented box (or prior authoritative layout box if idle) for exit
            // fade; stop geometry track so unplaced GONE coordinates never extend or corrupt the
            // exit animation.
            if (mHasPresenceTrack || visChanged) {
                mExitX = mHasGeomTrack ? mPresentedX : (mHasExitBox ? mExitX : oldX);
                mExitY = mHasGeomTrack ? mPresentedY : (mHasExitBox ? mExitY : oldY);
                mExitW = mHasGeomTrack ? mPresentedW : (mHasExitBox ? mExitW : oldW);
                mExitH = mHasGeomTrack ? mPresentedH : (mHasExitBox ? mExitH : oldH);
                mHasExitBox = true;
            }
            mHasGeomTrack = false;
        } else {
            mHasExitBox = false;
            if (oldGone) {
                // Entering from GONE: snap geometry directly to new layout box (no fly-in from 0).
                mHasGeomTrack = false;
                mPresentedX = newX;
                mPresentedY = newY;
                mPresentedW = newW;
                mPresentedH = newH;
            } else if (geomChanged) {
                float dur = sanitizeDuration(spec.getMotionDuration());
                mStartX = mHasGeomTrack ? mPresentedX : oldX;
                mStartY = mHasGeomTrack ? mPresentedY : oldY;
                mStartW = mHasGeomTrack ? mPresentedW : oldW;
                mStartH = mHasGeomTrack ? mPresentedH : oldH;
                mTargetX = newX;
                mTargetY = newY;
                mTargetW = newW;
                mTargetH = newH;
                mGeomStartTime = nowMs;
                mGeomDurationMs = dur;
                mGeomEasing = dur > 0f ? getEasing(spec.getMotionEasingType()) : null;
                mHasGeomTrack = true;
            }
        }

        // 2. Update presence track ONLY when target visibility alpha actually changes.
        //    Preserves in-flight exits on unrelated relayouts and keeps AFTER delays frozen.
        mTargetVisibility = newVis;
        if (visChanged) {
            float curAlpha = mHasPresenceTrack ? mPresentedAlpha : visTargetAlpha(oldVis);
            float tgtAlpha = visTargetAlpha(newVis);
            if (curAlpha == tgtAlpha) {
                // Hidden <-> Hidden (GONE <-> INVISIBLE): silent, zero ghost flash.
                mHasPresenceTrack = false;
                mStartAlpha = tgtAlpha;
                mTargetAlpha = tgtAlpha;
                mPresentedAlpha = tgtAlpha;
                mHoldingLayout = false;
            } else {
                boolean entering = tgtAlpha > curAlpha;
                AnimationSpec.SEQUENCE seq =
                        entering ? spec.getEnterSequence() : spec.getExitSequence();
                float frozenDelay = 0f;
                if (seq == AnimationSpec.SEQUENCE.AFTER) {
                    if (mHasGeomTrack && !isGeomDone(nowMs)) {
                        long elapsed = Math.max(0L, nowMs - mGeomStartTime);
                        frozenDelay = sanitizeDuration(mGeomDurationMs - elapsed);
                    } else {
                        frozenDelay = sanitizeDuration(spec.getMotionDuration());
                    }
                }
                float visDur = sanitizeDuration(spec.getVisibilityDuration());
                mStartAlpha = curAlpha;
                mTargetAlpha = tgtAlpha;
                mPresenceStartTime = nowMs;
                mFrozenDelayMs = frozenDelay;
                mPresenceDurationMs = visDur;
                mPresenceEasing =
                        visDur > 0f ? getEasing(spec.getVisibilityEasingType()) : null;
                mHasPresenceTrack = true;
                mHoldingLayout = holdingLayout;
            }
        } else if (!mHasPresenceTrack) {
            float tgtAlpha = visTargetAlpha(newVis);
            mStartAlpha = tgtAlpha;
            mTargetAlpha = tgtAlpha;
            mPresentedAlpha = tgtAlpha;
            mHoldingLayout = false;
        }

        evaluate(nowMs);
        return isActive(nowMs);
    }

    /** Returns true if either geometry or presence track is still running at {@code nowMs}. */
    public boolean isActive(long nowMs) {
        return !isGeomDone(nowMs) || !isPresenceDone(nowMs);
    }

    /** Returns true when ALL active tracks have completed by elapsed time at {@code nowMs}. */
    public boolean isDone(long nowMs) {
        return isGeomDone(nowMs) && isPresenceDone(nowMs);
    }

    private boolean isGeomDone(long nowMs) {
        if (!mHasGeomTrack) {
            return true;
        }
        return (nowMs - mGeomStartTime) >= mGeomDurationMs;
    }

    private boolean isPresenceDone(long nowMs) {
        if (!mHasPresenceTrack) {
            return true;
        }
        return (nowMs - mPresenceStartTime) >= (mFrozenDelayMs + mPresenceDurationMs);
    }

    public boolean isHoldingLayout() {
        return mHoldingLayout;
    }

    /**
     * Returns true while an active presence track is fading this component out to invisible/gone,
     * so its own {@code mVisibility} stays visible (preserving child rendering inside the fade
     * layer) until the exit completes.
     */
    public boolean isExiting() {
        return mHasPresenceTrack && mTargetAlpha == 0f;
    }

    public float getPresentedX() {
        return mPresentedX;
    }

    public float getPresentedY() {
        return mPresentedY;
    }

    public float getPresentedW() {
        return mPresentedW;
    }

    public float getPresentedH() {
        return mPresentedH;
    }

    public float getPresentedAlpha() {
        return mPresentedAlpha;
    }

    private void executeCustomAnimation(
            @NonNull PaintContext context, int functionId, float progress) {
        if (functionId == -1) {
            mComponent.paintingComponent(context);
            return;
        }
        RemoteContext remoteContext = context.getContext();
        Object obj = remoteContext.getObject(functionId);
        if (obj instanceof FloatFunctionDefine) {
            FloatFunctionDefine fn = (FloatFunctionDefine) obj;
            int[] args = fn.getArgs();
            float[] prevArgs = null;
            boolean usedScratch = false;
            int prevIdInt = 0;
            if (fn.getExecutionDepth() > 0) {
                if (!mPrevCustomArgsInUse) {
                    if (mPrevCustomArgsScratch == null
                            || mPrevCustomArgsScratch.length < args.length) {
                        mPrevCustomArgsScratch = new float[args.length];
                    }
                    prevArgs = mPrevCustomArgsScratch;
                    mPrevCustomArgsInUse = true;
                    usedScratch = true;
                } else {
                    prevArgs = new float[args.length];
                }
                for (int i = 0; i < args.length; i++) {
                    prevArgs[i] = remoteContext.getFloat(args[i]);
                }
                prevIdInt = args.length >= 6 ? remoteContext.getInteger(args[5]) : 0;
            }

            float x = (float) Math.floor(mPresentedX);
            float y = (float) Math.floor(mPresentedY);
            float w = (float) Math.ceil((mPresentedX - x) + mPresentedW);
            float h = (float) Math.ceil((mPresentedY - y) + mPresentedH);
            if (args.length >= 1) remoteContext.loadFloat(args[0], progress);
            if (args.length >= 2) remoteContext.loadFloat(args[1], w);
            if (args.length >= 3) remoteContext.loadFloat(args[2], h);
            if (args.length >= 4) remoteContext.loadFloat(args[3], x);
            if (args.length >= 5) remoteContext.loadFloat(args[4], y);
            if (args.length >= 6) {
                remoteContext.loadInteger(args[5], mComponent.getComponentId());
                remoteContext.loadFloat(args[5], mComponent.getComponentId());
            }

            Component prev = remoteContext.mLastComponent;
            remoteContext.mLastComponent = mComponent;
            BitmapData.pushOffscreenScope(remoteContext);
            context.save();
            context.savePaint();
            mPaint.reset();
            mPaint.setColor(0f, 0f, 0f, 1f);
            mPaint.setStyle(PaintBundle.STYLE_FILL);
            context.applyPaint(mPaint);
            try {
                fn.execute(remoteContext);
            } finally {
                context.restorePaint();
                context.restore();
                BitmapData.popOffscreenScope(remoteContext);
                remoteContext.mLastComponent = prev;
                if (prevArgs != null) {
                    for (int i = 0; i < args.length; i++) {
                        remoteContext.loadFloat(args[i], prevArgs[i]);
                    }
                    if (args.length >= 6) {
                        remoteContext.loadInteger(args[5], prevIdInt);
                    }
                    if (usedScratch) {
                        mPrevCustomArgsInUse = false;
                    }
                }
            }
        } else {
            mComponent.paintingComponent(context);
        }
    }

    /**
     * Paints the animating component using its live presented bounds and {@code mPresentedAlpha}
     * without mutating authoritative layout state.
     *
     * <p>When {@link Component#tickAnimationsCompositional} has already evaluated this animation at
     * {@code context.getContext().currentTime}, this method performs zero re-evaluation and does
     * not mutate component fields. If invoked directly at a new timestamp without a preceding tick,
     * the component's presented render fields are temporarily scoped and restored on exit.
     */
    public void paint(@NonNull PaintContext context) {
        RemoteContext rc = context.getContext();
        boolean needsTempBounds = !mHasEvaluated || mLastEvaluatedTime != rc.currentTime;
        float savedX = 0f;
        float savedY = 0f;
        float savedW = 0f;
        float savedH = 0f;
        if (needsTempBounds) {
            evaluate(rc.currentTime);
            savedX = mComponent.getX();
            savedY = mComponent.getY();
            savedW = mComponent.getWidth();
            savedH = mComponent.getHeight();
            mComponent.setX(mPresentedX);
            mComponent.setY(mPresentedY);
            mComponent.setWidth(mPresentedW);
            mComponent.setHeight(mPresentedH);
        }
        try {
            paintPresented(context);
        } finally {
            if (needsTempBounds) {
                mComponent.setX(savedX);
                mComponent.setY(savedY);
                mComponent.setWidth(savedW);
                mComponent.setHeight(savedH);
            }
        }
    }

    private void paintPresented(@NonNull PaintContext context) {
        float alpha = mPresentedAlpha;
        if (!mHasPresenceTrack) {
            mComponent.paintingComponent(context);
            return;
        }
        boolean entering = mTargetAlpha > mStartAlpha;
        if (mInFrozenDelay) {
            if (alpha >= 1f) {
                mComponent.paintingComponent(context);
            } else if (alpha > 0f) {
                paintAlphaLayer(
                        context, alpha, /* hasSlide= */ false, 0f, 0f, /* rotate= */ false);
            }
            return;
        }
        AnimationSpec.ANIMATION preset = entering ? mEnterPreset : mExitPreset;
        if (preset == AnimationSpec.ANIMATION.CUSTOM) {
            executeCustomAnimation(
                    context, entering ? mEnterFunctionId : mExitFunctionId, mPresenceProgress);
            return;
        }
        if (preset == AnimationSpec.ANIMATION.PARTICLE && !entering) {
            if (mParticleAnimation == null) {
                mParticleAnimation = new ParticleAnimation();
            }
            if (mParticleMeasureScratch == null) {
                mParticleMeasureScratch =
                        new ComponentMeasure(
                                mComponent.getComponentId(),
                                mPresentedX,
                                mPresentedY,
                                mPresentedW,
                                mPresentedH,
                                mTargetVisibility);
            } else {
                mParticleMeasureScratch.setX(mPresentedX);
                mParticleMeasureScratch.setY(mPresentedY);
                mParticleMeasureScratch.setW(mPresentedW);
                mParticleMeasureScratch.setH(mPresentedH);
                mParticleMeasureScratch.setVisibility(mTargetVisibility);
            }
            mParticleAnimation.animate(
                    context,
                    mComponent,
                    mParticleMeasureScratch,
                    mParticleMeasureScratch,
                    mPresenceProgress);
            return;
        }
        if (alpha <= 0f) {
            return;
        }
        float progress = entering ? alpha : (1f - alpha);
        float tx = 0f;
        float ty = 0f;
        boolean hasSlide = false;
        if (preset == AnimationSpec.ANIMATION.SLIDE_LEFT
                || preset == AnimationSpec.ANIMATION.SLIDE_RIGHT
                || preset == AnimationSpec.ANIMATION.SLIDE_TOP
                || preset == AnimationSpec.ANIMATION.SLIDE_BOTTOM) {
            Component parent = mComponent.getParent();
            float pw = parent != null ? parent.getWidth() : mPresentedW;
            float ph = parent != null ? parent.getHeight() : mPresentedH;
            float factor = entering ? (1f - progress) : progress;
            if (preset == AnimationSpec.ANIMATION.SLIDE_LEFT) {
                tx = -factor * (mPresentedX + mPresentedW);
            } else if (preset == AnimationSpec.ANIMATION.SLIDE_RIGHT) {
                tx = factor * Math.max(0f, pw - mPresentedX);
            } else if (preset == AnimationSpec.ANIMATION.SLIDE_TOP) {
                ty = -factor * (mPresentedY + mPresentedH);
            } else {
                ty = factor * Math.max(0f, ph - mPresentedY);
            }
            hasSlide = true;
        }

        paintAlphaLayer(
                context, alpha, hasSlide, tx, ty, preset == AnimationSpec.ANIMATION.ROTATE);
    }

    private void paintAlphaLayer(
            @NonNull PaintContext context,
            float alpha,
            boolean hasSlide,
            float tx,
            float ty,
            boolean rotate) {
        context.save();
        context.savePaint();
        mPaint.reset();
        mPaint.setColor(0f, 0f, 0f, alpha);
        context.applyPaint(mPaint);
        if (hasSlide) {
            context.translate(tx, ty);
        }
        context.saveLayer(mPresentedX, mPresentedY, mPresentedW, mPresentedH);
        if (rotate) {
            float scale = Math.max(0f, alpha);
            float cx = mPresentedX + mPresentedW * 0.5f;
            float cy = mPresentedY + mPresentedH * 0.5f;
            context.matrixRotate((1f - alpha) * 360f, cx, cy);
            context.matrixScale(scale, scale, cx, cy);
        }
        mComponent.paintingComponent(context);
        context.restore();
        context.restorePaint();
        context.restore();
    }
}
