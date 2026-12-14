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

package androidx.compose.ui.tooling.preview

import androidx.annotation.IntDef
import androidx.annotation.RestrictTo

/**
 * List of ui modes available to be used in the preview.
 *
 * Note: the constants are lifted from Android API: `android.content.res.Configuration.uiMode`.
 */
public object AndroidUiModes {

    /** Bits that encode the mode type. */
    public const val UI_MODE_TYPE_MASK: Int = 0x0f

    /** [UI_MODE_TYPE_MASK] value indicating that no mode type has been set. */
    public const val UI_MODE_TYPE_UNDEFINED: Int = 0x00

    /**
     * [UI_MODE_TYPE_MASK] value that corresponds to <a
     * href="{@docRoot}guide/topics/resources/providing-resources.html#UiModeQualifier">no UI
     * mode</a> resource qualifier specified.
     */
    public const val UI_MODE_TYPE_NORMAL: Int = 0x01

    /**
     * [UI_MODE_TYPE_MASK] value that corresponds to the <a
     * href="{@docRoot}guide/topics/resources/providing-resources.html#UiModeQualifier">desk</a>
     * resource qualifier.
     */
    public const val UI_MODE_TYPE_DESK: Int = 0x02

    /**
     * [UI_MODE_TYPE_MASK] value that corresponds to the <a
     * href="{@docRoot}guide/topics/resources/providing-resources.html#UiModeQualifier">car</a>
     * resource qualifier.
     */
    public const val UI_MODE_TYPE_CAR: Int = 0x03

    /**
     * [UI_MODE_TYPE_MASK] value that corresponds to the <a
     * href="{@docRoot}guide/topics/resources/providing-resources.html#UiModeQualifier">television</a>
     * resource qualifier.
     */
    public const val UI_MODE_TYPE_TELEVISION: Int = 0x04

    /**
     * [UI_MODE_TYPE_MASK] value that corresponds to the <a
     * href="{@docRoot}guide/topics/resources/providing-resources.html#UiModeQualifier">appliance</a>
     * resource qualifier.
     */
    public const val UI_MODE_TYPE_APPLIANCE: Int = 0x05

    /**
     * [UI_MODE_TYPE_MASK] value that corresponds to the <a
     * href="{@docRoot}guide/topics/resources/providing-resources.html#UiModeQualifier">watch</a>
     * resource qualifier.
     */
    public const val UI_MODE_TYPE_WATCH: Int = 0x06

    /**
     * [UI_MODE_TYPE_MASK] value that corresponds to the <a
     * href="{@docRoot}guide/topics/resources/providing-resources.html#UiModeQualifier">vrheadset</a>
     * resource qualifier.
     */
    public const val UI_MODE_TYPE_VR_HEADSET: Int = 0x07

    /** Bits that encode the night mode. */
    public const val UI_MODE_NIGHT_MASK: Int = 0x30

    /** [UI_MODE_NIGHT_MASK] value indicating that no mode type has been set. */
    public const val UI_MODE_NIGHT_UNDEFINED: Int = 0x00

    /**
     * [UI_MODE_NIGHT_MASK] value that corresponds to the <a
     * href="{@docRoot}guide/topics/resources/providing-resources.html#NightQualifier">notnight</a>
     * resource qualifier.
     */
    public const val UI_MODE_NIGHT_NO: Int = 0x10

    /**
     * [UI_MODE_NIGHT_MASK] value that corresponds to the <a
     * href="{@docRoot}guide/topics/resources/providing-resources.html#NightQualifier">night</a>
     * resource qualifier.
     */
    public const val UI_MODE_NIGHT_YES: Int = 0x20
}

/** Annotation of setting uiMode in [Preview]. */
@RestrictTo(RestrictTo.Scope.LIBRARY)
@Suppress("UniqueConstants") // UI_MODE_NIGHT_UNDEFINED == UI_MODE_TYPE_UNDEFINED
@Retention(AnnotationRetention.SOURCE)
@IntDef(
    value =
        [
            AndroidUiModes.UI_MODE_TYPE_MASK,
            AndroidUiModes.UI_MODE_TYPE_UNDEFINED,
            AndroidUiModes.UI_MODE_TYPE_APPLIANCE,
            AndroidUiModes.UI_MODE_TYPE_CAR,
            AndroidUiModes.UI_MODE_TYPE_DESK,
            AndroidUiModes.UI_MODE_TYPE_NORMAL,
            AndroidUiModes.UI_MODE_TYPE_TELEVISION,
            AndroidUiModes.UI_MODE_TYPE_VR_HEADSET,
            AndroidUiModes.UI_MODE_TYPE_WATCH,
            AndroidUiModes.UI_MODE_NIGHT_MASK,
            AndroidUiModes.UI_MODE_NIGHT_UNDEFINED,
            AndroidUiModes.UI_MODE_NIGHT_NO,
            AndroidUiModes.UI_MODE_NIGHT_YES,
        ]
)
public annotation class AndroidUiMode
