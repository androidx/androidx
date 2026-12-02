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
package androidx.compose.remote.core.operations.utilities.easing;

import androidx.annotation.RestrictTo;

import org.jspecify.annotations.NonNull;

/** Provides and interface to create easing functions */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class GeneralEasing extends Easing {
    float @NonNull [] mEasingData = new float[0];
    @NonNull Easing mEasingCurve = new CubicEasing(CUBIC_STANDARD);

    /**
     * Set the curve based on the float encoding of it
     *
     * @param data the float encoding of the curve
     */
    public void setCurveSpecification(float @NonNull [] data) {
        mEasingData = data;
        createEngine();
    }

    /**
     * Get the float encoding of the curve
     *
     * @return the float encoding of the curve
     */
    public float @NonNull [] getCurveSpecification() {
        return mEasingData;
    }

    void createEngine() {
        int type = Float.floatToRawIntBits(mEasingData[0]);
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
                mEasingCurve =
                        new CubicEasing(
                                mEasingData[1], mEasingData[2], mEasingData[3], mEasingData[4]);
                break;
            case EASE_OUT_BOUNCE:
                mEasingCurve = new BounceCurve(type);
                break;
            case EASE_OUT_ELASTIC:
                mEasingCurve = new ElasticOutCurve();
                break;
        }
    }

    /** get the value at point x */
    @Override
    public float get(float x) {
        return mEasingCurve.get(x);
    }

    /** get the slope of the easing function at at x */
    @Override
    public float getDiff(float x) {
        return mEasingCurve.getDiff(x);
    }

    @Override
    public int getType() {
        return mEasingCurve.getType();
    }
}
