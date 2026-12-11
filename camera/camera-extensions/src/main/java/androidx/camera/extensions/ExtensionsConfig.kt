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

package androidx.camera.extensions

import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraConfig.REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE
import androidx.camera.core.impl.CameraExtensionCapabilities
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.Config
import androidx.camera.core.impl.Identifier
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.OptionsBundle
import androidx.camera.extensions.internal.ExtensionsUseCaseConfigFactory
import androidx.camera.extensions.internal.compat.workaround.ExtensionCharacteristicsAccessGuard
import androidx.camera.extensions.internal.compat.workaround.PostviewFormatValidator

/** Implementation of [CameraConfig] which provides the extensions capability. */
internal class ExtensionsConfig private constructor(private val config: Config) : CameraConfig {
    override fun getConfig(): Config = config

    override fun getCompatibilityId(): Identifier =
        retrieveOption(CameraConfig.OPTION_COMPATIBILITY_ID)!!

    companion object {
        private const val COMPATIBILITY_ID_PREFIX = ":camera:camera-extensions-"

        internal fun getCompatibilityId(extensionMode: Int): Identifier {
            val suffix =
                when (extensionMode) {
                    CameraExtensionMode.BOKEH -> "EXTENSION_MODE_BOKEH"
                    CameraExtensionMode.HDR -> "EXTENSION_MODE_HDR"
                    CameraExtensionMode.NIGHT -> "EXTENSION_MODE_NIGHT"
                    CameraExtensionMode.FACE_RETOUCH -> "EXTENSION_MODE_FACE_RETOUCH"
                    CameraExtensionMode.AUTO -> "EXTENSION_MODE_AUTO"
                    CameraExtensionMode.NONE -> "EXTENSION_MODE_NONE"
                    else -> "VENDOR_DEFINED_MODE_$extensionMode"
                }
            return Identifier.create(COMPATIBILITY_ID_PREFIX + suffix)
        }

        fun create(
            extensionMode: Int,
            capabilities: CameraExtensionCapabilities,
            guard: ExtensionCharacteristicsAccessGuard = ExtensionCharacteristicsAccessGuard(),
            postviewFormatValidator: PostviewFormatValidator = PostviewFormatValidator(),
        ): ExtensionsConfig {
            val isPostviewSupported =
                guard.allowPostviewAvailabilityCheck() && capabilities.isPostviewSupported()
            val isCaptureProcessProgressSupported =
                guard.allowCaptureProcessProgressAvailabilityCheck() &&
                    capabilities.isCaptureProcessProgressSupported()

            // Eagerly resolve extension capability keys before the camera opens so they are cached
            // before low-memory killer (lmkd) can evict an idle extension service on camera open
            // and defer its restart, which would otherwise cause first-time post-open queries in
            // CameraExtensionsInfos / CameraExtensionsControls to fail IPC.
            capabilities.isExtensionStrengthSupported()
            capabilities.isCurrentExtensionModeSupported()

            val bundle =
                MutableOptionsBundle.create().apply {
                    insertOption(CameraConfig.OPTION_EXTENSION_MODE, extensionMode)
                    insertOption(
                        CameraConfig.OPTION_USECASE_CONFIG_FACTORY,
                        ExtensionsUseCaseConfigFactory(capabilities),
                    )
                    insertOption(
                        CameraConfig.OPTION_COMPATIBILITY_ID,
                        getCompatibilityId(extensionMode),
                    )
                    insertOption(CameraConfig.OPTION_ZSL_DISABLED, true)
                    insertOption(CameraConfig.OPTION_POSTVIEW_SUPPORTED, isPostviewSupported)
                    insertOption(
                        CameraConfig.OPTION_CAPTURE_PROCESS_PROGRESS_SUPPORTED,
                        isCaptureProcessProgressSupported,
                    )
                    insertOption(
                        CameraConfig.OPTION_USE_CASE_COMBINATION_REQUIRED_RULE,
                        REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE,
                    )
                    insertOption(
                        CameraConfig.OPTION_POSTVIEW_FORMAT_SELECTOR,
                        postviewFormatValidator.getPostviewFormatSelector(),
                    )
                }
            return ExtensionsConfig(OptionsBundle.from(bundle))
        }
    }
}
