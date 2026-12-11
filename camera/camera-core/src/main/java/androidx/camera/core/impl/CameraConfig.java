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

import androidx.annotation.IntDef;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.Preview;

import org.jspecify.annotations.NonNull;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

/**
 * Configuration for a {@link androidx.camera.core.Camera}.
 */
public interface CameraConfig extends ReadableConfig {

    // Option Declarations:
    // *********************************************************************************************
    Option<UseCaseConfigFactory> OPTION_USECASE_CONFIG_FACTORY =
            Option.create("camerax.core.camera.useCaseConfigFactory",
                    UseCaseConfigFactory.class);

    Option<Identifier> OPTION_COMPATIBILITY_ID =
            Option.create("camerax.core.camera.compatibilityId",
                    Identifier.class);

    Option<Integer> OPTION_USE_CASE_COMBINATION_REQUIRED_RULE =
            Option.create("camerax.core.camera.useCaseCombinationRequiredRule", Integer.class);

    Option<Boolean> OPTION_ZSL_DISABLED =
            Option.create("camerax.core.camera.isZslDisabled", Boolean.class);

    Option<Boolean> OPTION_POSTVIEW_SUPPORTED =
            Option.create("camerax.core.camera.isPostviewSupported", Boolean.class);

    Option<PostviewFormatSelector> OPTION_POSTVIEW_FORMAT_SELECTOR = Option.create(
            "camerax.core.camera.PostviewFormatSelector", PostviewFormatSelector.class);

    Option<Boolean> OPTION_CAPTURE_PROCESS_PROGRESS_SUPPORTED =
            Option.create("camerax.core.camera.isCaptureProcessProgressSupported", Boolean.class);

    Option<Integer> OPTION_EXTENSION_MODE =
            Option.create("camerax.core.camera.extensionMode", Integer.class);

    /**
     * No rule is required when the camera is opened by the camera config.
     */
    int REQUIRED_RULE_NONE = 0;

    /**
     * Both {@link Preview} and {@link ImageCapture} use cases are needed when the camera is
     * opened by the camera config. An extra {@link Preview} or {@link ImageCapture} will be
     * added only if one use case is lacking. If both {@link Preview} and {@link ImageCapture}
     * are not bound, no extra {@link Preview} and {@link ImageCapture} will be added.
     */
    int REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE = 1;

    @IntDef({REQUIRED_RULE_NONE,
            REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE})
    @Retention(RetentionPolicy.SOURCE)
    @interface RequiredRule {
    }

    PostviewFormatSelector DEFAULT_POSTVIEW_FORMAT_SELECTOR =
            (stillImageFormat, supportedPostviewFormats) -> {
                if (supportedPostviewFormats.contains(ImageFormat.YUV_420_888)) {
                    return ImageFormat.YUV_420_888;
                } else if (supportedPostviewFormats.contains(ImageFormat.JPEG)) {
                    return ImageFormat.JPEG;
                } else if (supportedPostviewFormats.contains(ImageFormat.JPEG_R)) {
                    return ImageFormat.JPEG_R;
                }
                return ImageFormat.UNKNOWN;
            };

    /**
     * Retrieves the use case config factory instance.
     */
    default @NonNull UseCaseConfigFactory getUseCaseConfigFactory() {
        return retrieveOption(OPTION_USECASE_CONFIG_FACTORY, UseCaseConfigFactory.EMPTY_INSTANCE);
    }

    /**
     * Retrieves the compatibility {@link Identifier}.
     *
     * <p>If camera configs have the same compatibility identifier, they will allow to bind a new
     * use case without unbinding all use cases first.
     */
    @NonNull Identifier getCompatibilityId();

    /**
     * Returns the use case combination required rule when the camera is opened by the camera
     * config.
     */
    @RequiredRule
    default int getUseCaseCombinationRequiredRule() {
        return retrieveOption(OPTION_USE_CASE_COMBINATION_REQUIRED_RULE, REQUIRED_RULE_NONE);
    }

    /**
     * Returns if postview is supported or not.
     */
    default boolean isPostviewSupported() {
        return retrieveOption(OPTION_POSTVIEW_SUPPORTED, false);
    }

    /**
     * Returns the postview format selector when the camera is opened by the camera config.
     */
    default @NonNull PostviewFormatSelector getPostviewFormatSelector() {
        return retrieveOption(OPTION_POSTVIEW_FORMAT_SELECTOR, DEFAULT_POSTVIEW_FORMAT_SELECTOR);
    }

    /**
     * Returns if capture process progress is supported.
     */
    default boolean isCaptureProcessProgressSupported() {
        return retrieveOption(OPTION_CAPTURE_PROCESS_PROGRESS_SUPPORTED, false);
    }

    /**
     * Returns the extension mode configured for the camera, or {@link CameraExtensionMode#NONE} if
     * none is configured.
     */
    default int getExtensionMode() {
        return retrieveOption(OPTION_EXTENSION_MODE, CameraExtensionMode.NONE);
    }

    /** Returns whether an extension mode is enabled in this camera config. */
    default boolean isExtensionEnabled() {
        return CameraExtensionMode.isExtensionEnabled(getExtensionMode());
    }

    /**
     * The interface for selecting the suitable format for the postview.
     */
    interface PostviewFormatSelector {
        /**
         * Returns the suitable format for the postview.
         *
         * @param stillImageFormat         the still image format to capture
         * @param supportedPostviewFormats the supported postview formats
         * @return the image format for the postview, or {@link ImageFormat#UNKNOWN} if not found.
         */
        int select(int stillImageFormat, @NonNull List<Integer> supportedPostviewFormats);
    }
}
