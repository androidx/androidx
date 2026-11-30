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
package androidx.compose.remote.core.operations.utilities.easing;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.Serializable;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/** Support Animation of the FloatExpression */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class FloatAnimation extends Easing implements Serializable {
    float[] mSpec;
    // mSpec[0] = duration
    // int(mSpec[1]) = num_of_param << 16 | type
    // mSpec[2..1+num_of_param] params
    // mSpec[2+num_of_param] starting Value
    Easing mEasingCurve;

    private float mDuration = 1;
    private float mWrap = Float.NaN;
    private float mInitialValue = Float.NaN;
    private float mTargetValue = Float.NaN;
    private int mDirectionalSnap = 0;
    //    private float mScale = 1;
    float mOffset = 0;
    private boolean mPropagate = false;

    @NonNull
    @Override
    public String toString() {

        String str = "type " + mType;
        if (!Float.isNaN(mInitialValue)) {
            str += " " + mInitialValue;
        }
        if (!Float.isNaN(mTargetValue)) {
            str += " -> " + mTargetValue;
        }
        if (!Float.isNaN(mWrap)) {
            str += "  % " + mWrap;
        }

        return str;
    }

    /**
     * Create an animation based on a float encoding of the animation
     *
     * @param description the float encoding of the animation
     */
    public FloatAnimation(float @NonNull ... description) {
        mType = CUBIC_STANDARD;
        setAnimationDescription(description);
    }

    /**
     * Create an animation based on the parameters
     *
     * @param type The type of animation
     * @param duration The duration of the animation
     * @param description The float parameters describing the animation
     * @param initialValue The initial value of the float (NaN if none)
     * @param wrap The wrap value of the animation NaN if it does not wrap
     */
    public FloatAnimation(
            int type,
            float duration,
            float @Nullable [] description,
            float initialValue,
            float wrap) {
        mType = CUBIC_STANDARD;
        setAnimationDescription(packToFloatArray(duration, type, description, initialValue, wrap));
    }

    /**
     * packs spec into a float array
     *
     * @param duration
     * @param type
     * @param spec
     * @param initialValue
     * @param wrap
     * @return
     */
    public static float @NonNull [] packToFloatArray(
            float duration, int type, float @Nullable [] spec, float initialValue, float wrap) {
        int count = 0;

        if (!Float.isNaN(initialValue)) {
            count++;
        }
        if (spec != null) {

            count++;
        }
        if (spec != null || type != CUBIC_STANDARD) {
            count++;
            count += (spec == null) ? 0 : spec.length;
        }

        if (!Float.isNaN(initialValue)) {
            count++;
        }
        if (!Float.isNaN(wrap)) {
            count++;
        }
        if (duration != 1 || count > 0) {
            count++;
        }
        if (!Float.isNaN(wrap) || !Float.isNaN(initialValue)) {
            count++;
        }
        float[] ret = new float[count];
        int pos = 0;
        int specLen = (spec == null) ? 0 : spec.length;

        if (ret.length > 0) {
            ret[pos++] = duration;
        }
        if (ret.length > 1) {
            int wrapBit = Float.isNaN(wrap) ? 0 : 1;
            int initBit = Float.isNaN(initialValue) ? 0 : 2;
            int bits = type | ((wrapBit | initBit) << 8);
            ret[pos++] = Float.intBitsToFloat(specLen << 16 | bits);
        }

        if (specLen > 0) {
            System.arraycopy(spec, 0, ret, pos, spec.length);
            pos += spec.length;
        }
        if (!Float.isNaN(initialValue)) {
            ret[pos++] = initialValue;
        }
        if (!Float.isNaN(wrap)) {
            ret[pos] = wrap;
        }
        return ret;
    }

    /**
     * Useful to debug the packed form of an animation string
     *
     * @param description the float encoding of the animation
     * @return a string describing the animation
     */
    public static @NonNull String unpackAnimationToString(float @NonNull [] description) {
        float[] spec = description;
        float mDuration = (spec.length == 0) ? 1 : spec[0];
        int len = 0;
        int type = 0;
        float wrapValue = Float.NaN;
        float initialValue = Float.NaN;
        int directionalSnap = 0;
        boolean propagate = false;
        if (spec.length > 1) {
            int num_type = Float.floatToRawIntBits(spec[1]);
            type = num_type & 0xFF;
            boolean wrap = ((num_type >> 8) & 0x1) > 0;
            boolean init = ((num_type >> 8) & 0x2) > 0;
            directionalSnap = (num_type >> 10) & 0x3;
            propagate = ((num_type >> 12) & 0x1) > 0;
            len = (num_type >> 16) & 0xFFFF;
            int off = 2 + len;
            if (init) {
                initialValue = spec[off++];
            }
            if (wrap) {
                wrapValue = spec[off];
            }
        }
        float[] params = description;
        int offset = 2;

        String typeStr = "";
        switch (type) {
            case CUBIC_STANDARD:
                typeStr = "CUBIC_STANDARD";
                break;
            case CUBIC_ACCELERATE:
                typeStr = "CUBIC_ACCELERATE";
                break;
            case CUBIC_DECELERATE:
                typeStr = "CUBIC_DECELERATE";
                break;
            case CUBIC_LINEAR:
                typeStr = "CUBIC_LINEAR";
                break;
            case CUBIC_ANTICIPATE:
                typeStr = "CUBIC_ANTICIPATE";
                break;
            case CUBIC_OVERSHOOT:
                typeStr = "CUBIC_OVERSHOOT";

                break;
            case CUBIC_CUSTOM:
                typeStr = "CUBIC_CUSTOM (";
                typeStr += params[offset + 0] + " ";
                typeStr += params[offset + 1] + " ";
                typeStr += params[offset + 2] + " ";
                typeStr += params[offset + 3] + " )";
                break;
            case EASE_OUT_BOUNCE:
                typeStr = "EASE_OUT_BOUNCE";

                break;
            case EASE_OUT_ELASTIC:
                typeStr = "EASE_OUT_ELASTIC";
                break;
            case SPLINE_CUSTOM:
                typeStr = "SPLINE_CUSTOM (";
                for (int i = offset; i < offset + len; i++) {
                    typeStr += params[i] + " ";
                }
                typeStr += ")";
                break;
        }

        String str = mDuration + " " + typeStr;
        if (!Float.isNaN(initialValue)) {
            str += " init =" + initialValue;
        }
        if (!Float.isNaN(wrapValue)) {
            str += " wrap =" + wrapValue;
        }
        if (directionalSnap != 0) {
            str += " directionalSnap=" + directionalSnap;
        }
        if (propagate) {
            str += " propagate";
        }
        return str;
    }

    /**
     * Create an animation based on a float encoding of the animation
     *
     * @param description the float encoding of the animation
     */
    public void setAnimationDescription(float @NonNull [] description) {
        mSpec = description;
        mDuration = (mSpec.length == 0) ? 1 : mSpec[0];
        int len = 0;
        if (mSpec.length > 1) {
            int num_type = Float.floatToRawIntBits(mSpec[1]);
            mType = num_type & 0xFF;
            boolean wrap = ((num_type >> 8) & 0x1) > 0;
            boolean init = ((num_type >> 8) & 0x2) > 0;
            int directional = (num_type >> 10) & 0x3;
            boolean propagate = ((num_type >> 12) & 0x1) > 0;
            len = (num_type >> 16) & 0xFFFF;
            int off = 2 + len;
            if (init) {
                mInitialValue = mSpec[off++];
            }
            if (wrap) {
                mWrap = mSpec[off];
            }
            mDirectionalSnap = directional;
            mPropagate = propagate;
        }
        create(mType, description, 2, len);
    }

    private void create(int type, float @Nullable [] params, int offset, int len) {
        switch (type) {
            case CUBIC_STANDARD:
            case CUBIC_ACCELERATE:
            case CUBIC_DECELERATE:
            case CUBIC_LINEAR:
            case CUBIC_ANTICIPATE:
            case CUBIC_OVERSHOOT:
                mEasingCurve = new CubicEasing(type);
                break;
            case CUBIC_CUSTOM:
                if (params != null && offset + 3 < params.length) {
                    mEasingCurve =
                            new CubicEasing(
                                    params[offset + 0],
                                    params[offset + 1],
                                    params[offset + 2],
                                    params[offset + 3]);
                } else {
                    mEasingCurve = new CubicEasing(CUBIC_STANDARD);
                }
                break;
            case EASE_OUT_BOUNCE:
                mEasingCurve = new BounceCurve(type);
                break;
            case EASE_OUT_ELASTIC:
                mEasingCurve = new ElasticOutCurve();
                break;
            case SPLINE_CUSTOM:
                if (params != null && len > 0 && offset + len <= params.length) {
                    mEasingCurve = new StepCurve(params, offset, len);
                } else {
                    mEasingCurve = new CubicEasing(CUBIC_STANDARD);
                }
                break;
            default:
                mEasingCurve = new CubicEasing(CUBIC_STANDARD);
                break;
        }
    }

    /**
     * Get the duration the interpolate is to take
     *
     * @return duration in seconds
     */
    public float getDuration() {
        return mDuration;
    }

    /**
     * Set the initial Value
     *
     * @param value the value to set
     */
    public void setInitialValue(float value) {

        if (Float.isNaN(mWrap)) {
            mInitialValue = value;
        } else {
            mInitialValue = value % mWrap;
        }
        setScaleOffset();
    }

    private static float wrap(float wrap, float value) {
        value = value % wrap;
        if (value < 0) {
            value += wrap;
        }
        return value;
    }

    float wrapDistance(float wrap, float from, float to) {
        float delta = (to - from) % 360;
        if (delta < -wrap / 2) {
            delta += wrap;
        } else if (delta > wrap / 2) {
            delta -= wrap;
        }
        return delta;
    }

    /**
     * Set the target value to interpolate to
     *
     * @param value the value to set
     */
    public void setTargetValue(float value) {
        mTargetValue = value;
        if (!Float.isNaN(mWrap)) {
            mInitialValue = wrap(mWrap, mInitialValue);
            mTargetValue = wrap(mWrap, mTargetValue);
            if (Float.isNaN(mInitialValue)) {
                mInitialValue = mTargetValue;
            }

            float dist = wrapDistance(mWrap, mInitialValue, mTargetValue);
            if ((dist > 0) && (mTargetValue < mInitialValue)) {
                mTargetValue += mWrap;
            } else if ((dist < 0) && mDirectionalSnap != 0) {
                if (mDirectionalSnap == 1 && mTargetValue > mInitialValue) {
                    mInitialValue = mTargetValue;
                }
                if (mDirectionalSnap == 2 && mTargetValue < mInitialValue) {
                    mInitialValue = mTargetValue;
                }
                mTargetValue -= mWrap;
            }
        }
        setScaleOffset();
    }

    /**
     * Get the target value
     *
     * @return the target value
     */
    public float getTargetValue() {
        return mTargetValue;
    }

    private void setScaleOffset() {
        if (!Float.isNaN(mInitialValue) && !Float.isNaN(mTargetValue)) {
            //            mScale = (mTargetValue - mInitialValue); // TODO: commented out because
            // unused.
            mOffset = mInitialValue;
        } else {
            //            mScale = 1; // TODO: commented out because its unused
            mOffset = 0;
        }
    }

    /** get the value at time t in seconds since start */
    @Override
    public float get(float t) {
        if (mDirectionalSnap == 1 && mTargetValue < mInitialValue) {
            mInitialValue = mTargetValue;
            return mTargetValue;
        }
        if (mDirectionalSnap == 2 && mTargetValue > mInitialValue) {
            mInitialValue = mTargetValue;
            return mTargetValue;
        }
        return mEasingCurve.get(t / mDuration) * (mTargetValue - mInitialValue) + mInitialValue;
    }

    /** get the slope of the easing function at at x */
    @Override
    public float getDiff(float t) {
        return mEasingCurve.getDiff(t / mDuration) * (mTargetValue - mInitialValue);
    }

    /**
     * @return if you should propagate the animation
     */
    public boolean isPropagate() {
        return mPropagate;
    }

    /**
     * Get the initial value
     *
     * @return the initial value
     */
    public float getInitialValue() {
        return mInitialValue;
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        serializer
                .addType("FloatAnimation")
                .add("initialValue", mInitialValue)
                .add("targetValue", mTargetValue)
                .add("duration", mDuration)
                .add("easing", Easing.getString(mEasingCurve.getType()));
    }
}
