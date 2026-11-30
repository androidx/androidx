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
import androidx.compose.runtime.Immutable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public sealed class RemoteFontFamily(public val name: String, private val fontFamilyName: String) {

    public object Default : RemoteFontFamily("default", "RemoteFontFamily.Default")

    public object SansSerif : RemoteFontFamily("sans-serif", "RemoteFontFamily.SansSerif")

    public object Serif : RemoteFontFamily("serif", "RemoteFontFamily.Serif")

    public object Monospace : RemoteFontFamily("monospace", "RemoteFontFamily.Monospace")

    public object Cursive : RemoteFontFamily("cursive", "RemoteFontFamily.Cursive")

    @Immutable
    public class Named(name: String) : RemoteFontFamily(name, "RemoteFontFamily.Named($name)") {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Named) return false
            if (name != other.name) return false
            return true
        }

        override fun hashCode(): Int {
            return name.hashCode()
        }
    }

    override fun toString(): String = fontFamilyName
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteFontFamily.toRemoteTypeface(): RemoteTypeface {
    return when (this) {
        RemoteFontFamily.Default -> RemoteTypeface.Default
        RemoteFontFamily.SansSerif -> RemoteTypeface.SansSerif
        RemoteFontFamily.Serif -> RemoteTypeface.Serif
        RemoteFontFamily.Monospace -> RemoteTypeface.Monospace
        RemoteFontFamily.Cursive -> RemoteTypeface.Named("cursive", weight = 400, isItalic = false)
        is RemoteFontFamily.Named -> {
            RemoteTypeface.Named(name, weight = 400, isItalic = false)
        }
    }
}
