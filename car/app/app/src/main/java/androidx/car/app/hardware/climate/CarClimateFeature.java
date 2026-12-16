/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.car.app.hardware.climate;

import androidx.annotation.MainThread;
import androidx.car.app.annotations.CarProtocol;
import androidx.car.app.annotations.KeepFields;
import androidx.car.app.annotations.RequiresCarApi;
import androidx.car.app.hardware.common.CarZone;

import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * A data value used in climate related requests to indicate the features and zones the
 * caller is interested in.
 */
@RequiresCarApi(5)
@MainThread
@CarProtocol
@KeepFields
public final class CarClimateFeature {
    @ClimateProfileRequest.ClimateProfileFeature
    private final int mFeature;

    private final @NonNull List<CarZone> mCarZones;

    /**
     * Returns a list of {@link CarZone}s.
     *
     * <p>If the application is interested in all zones, the return value will only contains a
     * {@link CarZone#CAR_ZONE_GLOBAL}. Otherwise, the return values will contain every individual
     * seats the application requested for.
     * <p>For example, the application requested information for the second row seats. The list
     * will contain three individual {@link CarZone}s. They are the left side seat of the second
     * row, the center seat of the second row and the right side seat of the second row.
     */
    public @NonNull List<CarZone> getCarZones() {
        return mCarZones;
    }

    /**
     * Returns an integer flag of the feature.
     *
     * <p>The feature flag must be one of {@code ClimateProfileRequest.ClimateProfileFeature}.
     */
    @ClimateProfileRequest.ClimateProfileFeature
    public int getFeature() {
        return mFeature;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CarClimateFeature that = (CarClimateFeature) o;
        return Objects.equals(mFeature, that.mFeature) && Objects.equals(
                mCarZones, that.mCarZones);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mFeature, mCarZones);
    }

    @Override
    public @NonNull String toString() {
        return "ClimateProfileFeature{"
                + "mFeature='" + mFeature
                + '\'' + ", mCarZones=" + mCarZones
                + '}';
    }

    CarClimateFeature(Builder builder) {
        mCarZones = Collections.unmodifiableList(builder.mCarZones);
        mFeature = builder.mFeature;
    }

    /** A builder for {@link CarClimateFeature}. */
    public static final class Builder {
        final int mFeature;
        List<CarZone> mCarZones;

        /**
         * Creates an instance of builder.
         *
         * @param feature one of the integer flags in
         *                {@code ClimateProfileRequest.ClimateProfileFeature}
         */
        public Builder(@ClimateProfileRequest.ClimateProfileFeature int feature) {
            mFeature = feature;
            mCarZones = new ArrayList<>();
        }

        /**
         * Adds {@link CarZone}s into the {@link CarClimateFeature}.
         *
         * <p>If carZones are not set in the feature, the Builder will create the feature
         * with all available zones.
         *
         * @param carZones {@link CarZone}s for this {@link CarClimateFeature}
         */
        public @NonNull Builder addCarZones(CarZone @NonNull ... carZones) {
            mCarZones.addAll(Arrays.asList(carZones));
            return this;
        }

        /** Create a {@link CarClimateFeature}. */
        public @NonNull CarClimateFeature build() {
            return new CarClimateFeature(this);
        }
    }
}
