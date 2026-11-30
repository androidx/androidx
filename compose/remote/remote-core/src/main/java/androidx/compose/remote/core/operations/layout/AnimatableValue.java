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

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.operations.Utils;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.utilities.easing.FloatAnimation;
import androidx.compose.remote.core.operations.utilities.easing.GeneralEasing;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.Serializable;

import org.jspecify.annotations.NonNull;

/** Value animation for layouts */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class AnimatableValue implements Serializable {
    boolean mIsVariable = false;
    int mId = 0;
    float mValue = 0f;

    boolean mAnimateValueChanges = true;
    boolean mInitialAnimateValueChanges = true;
    boolean mHasSourceValue = false;
    float mLastSourceValue = 0f;
    boolean mAnimate = false;
    long mAnimateTargetTime = 0;
    float mAnimateDuration = 300f;
    float mTargetRotationX;
    float mStartRotationX;
    long mLastUpdate = 0L;

    int mMotionEasingType = GeneralEasing.CUBIC_STANDARD;
    FloatAnimation mMotionEasing;

    /**
     * Value to animate
     *
     * @param value value
     * @param animateValueChanges animate the change of values
     */
    public AnimatableValue(float value, boolean animateValueChanges) {
        mAnimateValueChanges = animateValueChanges;
        mInitialAnimateValueChanges = animateValueChanges;
        if (Utils.isVariable(value)) {
            mId = Utils.idFromNan(value);
            mIsVariable = true;
        } else {
            mValue = value;
        }
    }

    /**
     * Value to animate.
     *
     * @param value value
     */
    public AnimatableValue(float value) {
        this(value, true);
    }

    /**
     * Get the value
     *
     * @return the value
     */
    public float getValue() {
        return mValue;
    }

    /** Returns whether the value represents a variable. */
    public boolean isVariable() {
        return mIsVariable;
    }

    /** Returns the variable ID if {@link #isVariable()} is true, or 0. */
    public int getId() {
        return mId;
    }

    /**
     * Returns the raw source value, which is a NaN-encoded variable ID if this represents a
     * variable, or the float value otherwise.
     */
    public float getSource() {
        return mIsVariable ? Utils.asNan(mId) : mValue;
    }

    private float evaluateCompositional(
            @NonNull PaintContext context, float value, long timeMillis) {
        if (!mHasSourceValue) {
            mHasSourceValue = true;
            mLastSourceValue = value;
            mLastUpdate = timeMillis;
            mValue = value;
            mTargetRotationX = value;
            return mValue;
        }
        if (value != mLastSourceValue) {
            long interval = timeMillis - mLastUpdate;
            mLastSourceValue = value;
            mLastUpdate = timeMillis;
            if (mInitialAnimateValueChanges && interval > mAnimateDuration) {
                mStartRotationX = mValue;
                mTargetRotationX = value;
                mAnimate = true;
                mAnimateTargetTime = timeMillis;
                if (mMotionEasing == null) {
                    mMotionEasing =
                            new FloatAnimation(
                                    mMotionEasingType,
                                    mAnimateDuration / 1000f,
                                    null,
                                    0f,
                                    Float.NaN);
                    mMotionEasing.setTargetValue(1f);
                }
            } else {
                mAnimate = false;
                mValue = value;
                mTargetRotationX = value;
            }
        }
        if (mAnimate) {
            // FloatAnimation duration is in seconds (mAnimateDuration / 1000f), so pass
            // elapsed seconds instead of normalized progress.
            float elapsed = timeMillis - mAnimateTargetTime;
            float effectiveDuration = Math.max(0f, mAnimateDuration);
            if (elapsed >= effectiveDuration) {
                mAnimate = false;
                mValue = mTargetRotationX;
            } else {
                float progress = elapsed <= 0f ? 0f : mMotionEasing.get(elapsed / 1000f);
                mValue = (1 - progress) * mStartRotationX + progress * mTargetRotationX;
                context.needsRepaint();
            }
        }
        return mValue;
    }

    /**
     * Evaluate going through FloatAnimation if needed
     *
     * @param context the paint context
     * @return the current value
     */
    public float evaluate(@NonNull PaintContext context) {
        if (!mIsVariable) {
            return mValue;
        }
        float value = context.getContext().mRemoteComposeState.getFloat(mId);
        long timeMillis = context.getClock().millis();
        if (LayoutManager.isCompositionalMeasure(context)) {
            return evaluateCompositional(context, value, timeMillis);
        }
        if (value != mValue) {
            long lastUpdate = timeMillis;
            long interval = lastUpdate - mLastUpdate;
            if (interval > mAnimateDuration && mLastUpdate != 0L) {
                mAnimateValueChanges = true;
            } else {
                mAnimateValueChanges = false;
            }
            mLastUpdate = lastUpdate;
        }
        if (!mAnimateValueChanges) {
            mValue = value;
        } else {
            if (value != mValue && !mAnimate) {
                // animate
                mStartRotationX = mValue;
                mTargetRotationX = value;
                mAnimate = true;
                mAnimateTargetTime = timeMillis;
                mMotionEasing =
                        new FloatAnimation(
                                mMotionEasingType, mAnimateDuration / 1000f, null, 0f, Float.NaN);
                mMotionEasing.setTargetValue(1f);
            }
            if (mAnimate) {
                float elapsed = timeMillis - mAnimateTargetTime;
                float p = mMotionEasing.get(elapsed / mAnimateDuration);
                mValue = (1 - p) * mStartRotationX + p * mTargetRotationX;
                if (p >= 1f) {
                    mAnimate = false;
                }
            } else {
                mValue = mTargetRotationX;
            }
        }
        return mValue;
    }

    @Override
    public String toString() {
        return "AnimatableValue{mId=" + mId + "}";
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        serializer.addType("AnimatableValue").add("id", mId);
    }
}
