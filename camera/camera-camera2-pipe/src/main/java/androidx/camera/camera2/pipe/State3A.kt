/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.camera.camera2.pipe

import android.hardware.camera2.params.MeteringRectangle
import androidx.annotation.RestrictTo
import java.util.Collections

/**
 * An immutable snapshot of the 3A (Auto-Exposure, Auto-Focus, and Auto-White Balance) state tracked
 * by CameraPipe for a [CameraGraph] or [FrameGraph].
 *
 * A `null` property indicates that the corresponding 3A setting has not been explicitly configured
 * through CameraPipe 3A controls, so the Android Camera Device or request template default applies.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class State3A(
    /** The configured [AeMode], or `null` if unset. */
    public val aeMode: AeMode? = null,
    /** The configured [AfMode], or `null` if unset. */
    public val afMode: AfMode? = null,
    /** The configured [AwbMode], or `null` if unset. */
    public val awbMode: AwbMode? = null,
    /** The configured [ControlMode], or `null` if unset. */
    public val controlMode: ControlMode? = null,
    /** The configured [FlashMode], or `null` if unset. */
    public val flashMode: FlashMode? = null,
    aeRegions: List<MeteringRectangle>? = null,
    afRegions: List<MeteringRectangle>? = null,
    awbRegions: List<MeteringRectangle>? = null,
    /** The configured AE lock state (`true` if locked, `false` if unlocked), or `null` if unset. */
    public val aeLock: Boolean? = null,
    /** The tracked AF lock state (`true` if locked, `false` if unlocked), or `null` if unset. */
    public val afLock: Boolean? = null,
    /**
     * The configured AWB lock state (`true` if locked, `false` if unlocked), or `null` if unset.
     */
    public val awbLock: Boolean? = null,
) {
    /** An unmodifiable list of AE [MeteringRectangle]s, or `null` if unset. */
    public val aeRegions: List<MeteringRectangle>? = aeRegions?.toImmutableCopy()

    /** An unmodifiable list of AF [MeteringRectangle]s, or `null` if unset. */
    public val afRegions: List<MeteringRectangle>? = afRegions?.toImmutableCopy()

    /** An unmodifiable list of AWB [MeteringRectangle]s, or `null` if unset. */
    public val awbRegions: List<MeteringRectangle>? = awbRegions?.toImmutableCopy()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is State3A) return false
        return aeMode == other.aeMode &&
            afMode == other.afMode &&
            awbMode == other.awbMode &&
            controlMode == other.controlMode &&
            flashMode == other.flashMode &&
            aeRegions == other.aeRegions &&
            afRegions == other.afRegions &&
            awbRegions == other.awbRegions &&
            aeLock == other.aeLock &&
            afLock == other.afLock &&
            awbLock == other.awbLock
    }

    override fun hashCode(): Int {
        var result = aeMode?.hashCode() ?: 0
        result = 31 * result + (afMode?.hashCode() ?: 0)
        result = 31 * result + (awbMode?.hashCode() ?: 0)
        result = 31 * result + (controlMode?.hashCode() ?: 0)
        result = 31 * result + (flashMode?.hashCode() ?: 0)
        result = 31 * result + (aeRegions?.hashCode() ?: 0)
        result = 31 * result + (afRegions?.hashCode() ?: 0)
        result = 31 * result + (awbRegions?.hashCode() ?: 0)
        result = 31 * result + (aeLock?.hashCode() ?: 0)
        result = 31 * result + (afLock?.hashCode() ?: 0)
        result = 31 * result + (awbLock?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "State3A(" +
            "aeMode=$aeMode, " +
            "afMode=$afMode, " +
            "awbMode=$awbMode, " +
            "controlMode=$controlMode, " +
            "flashMode=$flashMode, " +
            "aeRegions=$aeRegions, " +
            "afRegions=$afRegions, " +
            "awbRegions=$awbRegions, " +
            "aeLock=$aeLock, " +
            "afLock=$afLock, " +
            "awbLock=$awbLock" +
            ")"
}

private fun List<MeteringRectangle>.toImmutableCopy(): List<MeteringRectangle> =
    if (isEmpty()) emptyList() else Collections.unmodifiableList(ArrayList(this))
