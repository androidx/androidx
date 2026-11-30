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

package androidx.compose.remote.creation.compose.text

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.cacheKey
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object RemoteFontVariation {
    @Immutable
    public class Setting(public val axisName: String, public val value: RemoteFloat) {
        init {
            require(axisName.length == 4) {
                "Name must be exactly four characters. Actual: '$axisName'"
            }
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Setting) return false
            if (axisName != other.axisName) return false
            val constantValue = value.constantValueOrNull
            val otherConstantValue = other.value.constantValueOrNull
            if (constantValue != null && otherConstantValue != null) {
                return constantValue == otherConstantValue
            }
            return value == other.value
        }

        override fun hashCode(): Int {
            val constantValue = value.constantValueOrNull
            val valueHashCode =
                if (constantValue != null) {
                    (if (constantValue == 0f) 0f else constantValue).hashCode()
                } else {
                    value.cacheKey.hashCode()
                }
            return 31 * axisName.hashCode() + valueHashCode
        }

        override fun toString(): String =
            "RemoteFontVariation.Setting(axisName='$axisName', " +
                "value=${value.constantValueOrNull ?: value})"
    }

    @Immutable
    public class Settings(settings: List<Setting>) {
        public val settings: List<Setting> = List(settings.size) { settings[it] }

        public constructor(vararg settings: Setting) : this(settings.asList())

        init {
            for (i in settings.indices) {
                val axisName = settings[i].axisName
                for (j in i + 1 until settings.size) {
                    require(axisName != settings[j].axisName) {
                        "'$axisName' must be unique. Actual $this"
                    }
                }
            }
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Settings) return false
            if (settings.size != other.settings.size) return false
            for (i in settings.indices) {
                if (settings[i] != other.settings[i]) return false
            }
            return true
        }

        override fun hashCode(): Int {
            var result = 1
            for (i in settings.indices) {
                result = 31 * result + settings[i].hashCode()
            }
            return result
        }

        override fun toString(): String = buildString {
            append("RemoteFontVariation.Settings(settings=[")
            for (i in settings.indices) {
                if (i > 0) append(", ")
                append(settings[i])
            }
            append("])")
        }
    }

    @Stable public fun weight(weight: RemoteFloat): Setting = Setting("wght", weight)

    @Stable public fun width(width: RemoteFloat): Setting = Setting("wdth", width)

    @Stable public fun slant(slant: RemoteFloat): Setting = Setting("slnt", slant)

    @Stable
    public fun opticalSizing(opticalSize: RemoteFloat): Setting = Setting("opsz", opticalSize)

    @Stable public fun grade(grade: RemoteFloat): Setting = Setting("GRAD", grade)
}
