/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.camera.core.impl;

import android.graphics.ImageFormat;

import androidx.camera.core.Camera;
import androidx.camera.core.DynamicRange;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** Configuration containing options for configuring the input image data of a pipeline. */
public interface ImageInputConfig extends ReadableConfig {
    Config.Option<Integer> OPTION_INPUT_FORMAT =
            Config.Option.create("camerax.core.imageInput.inputFormat", int.class);
    Config.Option<Integer> OPTION_SECONDARY_INPUT_FORMAT =
            Config.Option.create("camerax.core.imageInput.secondaryInputFormat", int.class);
    Config.Option<DynamicRange> OPTION_INPUT_DYNAMIC_RANGE =
            Config.Option.create("camerax.core.imageInput.inputDynamicRange",
                    DynamicRange.class);
    Config.Option<Set<DynamicRange>> OPTION_INPUT_SUPPORTED_DYNAMIC_RANGES =
            Config.Option.create("camerax.core.imageInput.inputSupportedDynamicRanges",
                    Set.class);

    /**
     * Retrieve the input image format.
     *
     * <p>This is the format that is required as input and it must be satisfied by the producer.
     * It is used to determine if the producer, such as a {@link Camera} can actually support the
     * {@link android.view.Surface}.
     *
     * <p>Except for ImageFormat.JPEG or ImageFormat.YUV, other image formats like SurfaceTexture or
     * MediaCodec classes will be mapped to internal format HAL_PIXEL_FORMAT_IMPLEMENTATION_DEFINED
     * (0x22) in StreamConfigurationMap.java. 0x22 is also the code for ImageFormat.PRIVATE. But
     * there is no ImageFormat.PRIVATE supported before Android level 23. There is same internal
     * code 0x22 for internal corresponding format HAL_PIXEL_FORMAT_IMPLEMENTATION_DEFINED.
     * Therefore, setting 0x22 as default image format.
     */
    default int getInputFormat() {
        return retrieveOption(OPTION_INPUT_FORMAT);
    }

    /**
     * Retrieve the secondary input image format.
     *
     * <p>This is the format that is required for simultaneous capture. Currently only RAW + JPEG
     * are supported and the input format must be set to RAW and secondary input format must be set
     * to JPEG.
     *
     * <p>If the secondary input format is not set, {@link ImageFormat#UNKNOWN} will be returned.
     */
    default int getSecondaryInputFormat() {
        return retrieveOption(OPTION_SECONDARY_INPUT_FORMAT, ImageFormat.UNKNOWN);
    }

    /**
     * Returns the list of input image formats configured for this pipeline.
     *
     * <p>If a secondary input format is specified (e.g. for simultaneous capture), both primary
     * and secondary input formats will be returned in order (e.g. {@code [RAW_SENSOR, JPEG]}).
     * Otherwise, a single-element list containing {@link #getInputFormat()} is returned.
     *
     * @return An unmodifiable list of input image formats.
     */
    default @NonNull List<Integer> getInputFormats() {
        int secondary = getSecondaryInputFormat();
        if (secondary != ImageFormat.UNKNOWN) {
            return Collections.unmodifiableList(Arrays.asList(getInputFormat(), secondary));
        }
        return Collections.singletonList(getInputFormat());
    }

    /**
     * Retrieve the required input {@link DynamicRange}.
     *
     * <p>This is the dynamic range that is required as input and it must be
     * satisfied by the producer.
     *
     * <p>This method never throws. If the dynamic range is not set,
     * {@link DynamicRange#UNSPECIFIED} will be returned.
     */
    default @NonNull DynamicRange getDynamicRange() {
        return Preconditions.checkNotNull(retrieveOption(OPTION_INPUT_DYNAMIC_RANGE,
                DynamicRange.UNSPECIFIED));
    }

    /**
     * Returns whether a dynamic range was set on this config.
     *
     * <p>This method can be used to determine whether a dynamic range has been set to override
     * the default {@link DynamicRange#UNSPECIFIED}.
     */
    default boolean hasDynamicRange() {
        return containsOption(OPTION_INPUT_DYNAMIC_RANGE);
    }

    /**
     * Retrieves the fully specified {@link DynamicRange}s that the consumer of the images can
     * handle.
     *
     * <p>When set, a dynamic range that is not fully specified, such as
     * {@link DynamicRange#HDR_UNSPECIFIED_10_BIT}, is only resolved to one of these dynamic
     * ranges. For example, a {@code VideoCapture} sets the dynamic ranges supported by its
     * {@code VideoOutput}. An empty set means no dynamic range can be resolved, so a consumer that
     * doesn't know which dynamic ranges it can handle should leave it unset instead.
     *
     * @return the supported dynamic ranges, or {@code null} if not set, which means any dynamic
     * range supported by the camera can be used.
     */
    default @Nullable Set<DynamicRange> getSupportedDynamicRanges() {
        return retrieveOption(OPTION_INPUT_SUPPORTED_DYNAMIC_RANGES, null);
    }

    /**
     * Builder for a {@link ImageInputConfig}.
     *
     * @param <B> The top level builder type for which this builder is composed with.
     */
    interface Builder<B> {
        /**
         * Sets the dynamic range required for images from this configuration.
         *
         * <p>Valid values depend on the specific configuration. The default behavior when not
         * set is to automatically choose a dynamic range based on device capabilities and the
         * dynamic range requested by other use cases, but use cases should override that
         * behavior if needed.
         *
         * @param dynamicRange The dynamic range required for this configuration.
         * @return The current Builder.
         */
        @NonNull B setDynamicRange(@NonNull DynamicRange dynamicRange);
    }
}
