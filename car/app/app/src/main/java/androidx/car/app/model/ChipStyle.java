/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.car.app.model;

import static java.util.Objects.requireNonNull;

import androidx.car.app.annotations.CarProtocol;
import androidx.car.app.annotations.KeepFields;
import androidx.car.app.annotations.RequiresCarApi;
import androidx.car.app.model.constraints.CarColorConstraints;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Defines the visual style of a {@link Chip}.
 *
 * <p>This style can be used to customize the appearance of the chip, such as its background and
 * content colors.
 *
 * <p>This style can be set on both the {@link ChipSection} to apply to all chips, and/or
 * individually to a single {@link Chip}. A common usage pattern is to set a default style on
 * the Section, then override the style of the individual "selected" Chips. Remember that
 * these colors will fall back to host defaults if they are unset or they fail contrast checks.
 *
 * <p>On hosts that support OEM theming (such as Android Automotive OS), applying custom brand
 * colors and styling requires opting in by overriding
 * {@link androidx.car.app.CarAppService#getCarAppThemeSource()} to return
 * {@link androidx.car.app.CarAppService#THEME_SOURCE_APP}.
 */
@CarProtocol
@RequiresCarApi(9)
@KeepFields
public final class ChipStyle {
    @Nullable
    private final CarColor mBackgroundColor;
    @Nullable
    private final CarColor mContentColor;
    @Nullable
    private final CarColor mOutlineColor;
    @Nullable
    private final Shape mShape;

    /**
     * Returns the background color of the chip, or {@code null} if not set.
     */
    @Nullable
    public CarColor getBackgroundColor() {
        return mBackgroundColor;
    }

    /**
     * Returns the content color of the chip, or {@code null} if not set.
     */
    @Nullable
    public CarColor getContentColor() {
        return mContentColor;
    }

    /**
     * Returns the outline color of the chip, or {@code null} if not set.
     */
    @Nullable
    public CarColor getOutlineColor() {
        return mOutlineColor;
    }

    /**
     * Returns the shape of the chip, or {@code null} if not set.
     */
    @Nullable
    public Shape getShape() {
        return mShape;
    }

    @Override
    @NonNull
    public String toString() {
        return "ChipStyle{"
                + "backgroundColor="
                + mBackgroundColor
                + ", contentColor="
                + mContentColor
                + ", outlineColor="
                + mOutlineColor
                + ", shape="
                + mShape
                + "}";
    }

    @Override
    public int hashCode() {
        return Objects.hash(mBackgroundColor, mContentColor, mOutlineColor, mShape);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ChipStyle)) {
            return false;
        }
        ChipStyle otherStyle = (ChipStyle) other;
        return Objects.equals(mBackgroundColor, otherStyle.mBackgroundColor)
                && Objects.equals(mContentColor, otherStyle.mContentColor)
                && Objects.equals(mOutlineColor, otherStyle.mOutlineColor)
                && Objects.equals(mShape, otherStyle.mShape);
    }

    ChipStyle(Builder builder) {
        mBackgroundColor = builder.mBackgroundColor;
        mContentColor = builder.mContentColor;
        mOutlineColor = builder.mOutlineColor;
        mShape = builder.mShape;
    }

    /** Constructs an empty instance, used by serialization code. */
    private ChipStyle() {
        mBackgroundColor = null;
        mContentColor = null;
        mOutlineColor = null;
        mShape = null;
    }

    /** A builder of {@link ChipStyle}. */
    public static final class Builder {
        @Nullable
        private CarColor mBackgroundColor;
        @Nullable
        private CarColor mContentColor;
        @Nullable
        private CarColor mOutlineColor;
        @Nullable
        private Shape mShape;

        /**
         * Sets the background color of the chip.
         *
         * <p>If the background color is not set, a host default color will be used,
         * depending on the {@link Chip#isSelected()} state.
         *
         * @throws NullPointerException     if {@code backgroundColor} is {@code null}
         * @throws IllegalArgumentException if {@code backgroundColor} contains an unsupported
         *                                  color type
         */
        @NonNull
        public Builder setBackgroundColor(@NonNull CarColor backgroundColor) {
            CarColorConstraints.UNCONSTRAINED.validateOrThrow(requireNonNull(backgroundColor));
            mBackgroundColor = backgroundColor;
            return this;
        }

        /**
         * Sets the content color of the chip.
         *
         * <p>If the content color is not set, a host default color will be used,
         * depending on the {@link Chip#isSelected()} state.
         *
         * <p>The content color is used for the text and icons within the chip.
         *
         * <p>This color is contrast checked against the background color.
         * If it does not meet a minimum contrast threshold, this color will be ignored and a
         * host-provided fallback color will be used.
         *
         * @throws NullPointerException     if {@code contentColor} is {@code null}
         * @throws IllegalArgumentException if {@code contentColor} contains an unsupported color
         *                                  type
         */
        @NonNull
        public Builder setContentColor(@NonNull CarColor contentColor) {
            CarColorConstraints.UNCONSTRAINED.validateOrThrow(requireNonNull(contentColor));
            mContentColor = contentColor;
            return this;
        }

        /**
         * Sets the outline color of the chip.
         *
         * <p>If the outline color is not set, a host default color will be used.
         *
         * @throws NullPointerException     if {@code outlineColor} is {@code null}
         * @throws IllegalArgumentException if {@code outlineColor} contains an unsupported color
         *                                  type
         */
        @NonNull
        public Builder setOutlineColor(@NonNull CarColor outlineColor) {
            CarColorConstraints.UNCONSTRAINED.validateOrThrow(requireNonNull(outlineColor));
            mOutlineColor = outlineColor;
            return this;
        }

        /**
         * Sets the shape of the chip.
         *
         * <p>If the shape is not set, a host default shape will be used.
         *
         * @throws NullPointerException if {@code shape} is {@code null}
         */
        @NonNull
        public Builder setShape(@NonNull Shape shape) {
            mShape = requireNonNull(shape);
            return this;
        }

        /**
         * Constructs the {@link ChipStyle} defined by this builder.
         *
         * @throws IllegalStateException if background color, content color, outline color, and
         *                               shape are all unset
         */
        @NonNull
        public ChipStyle build() {
            if (mBackgroundColor == null && mContentColor == null && mOutlineColor == null
                    && mShape == null) {
                throw new IllegalStateException(
                        "Either a background color, content color, outline color, or shape must"
                                + " be set for a ChipStyle");
            }
            return new ChipStyle(this);
        }
    }
}
