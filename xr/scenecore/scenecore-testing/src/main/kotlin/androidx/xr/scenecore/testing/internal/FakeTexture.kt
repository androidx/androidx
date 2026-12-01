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

package androidx.xr.scenecore.testing.internal

import android.net.Uri
import androidx.xr.scenecore.runtime.TextureResource

/** Test-only implementation of [androidx.xr.scenecore.runtime.TextureResource] */
internal class FakeTexture : TextureResource {
    /** The path of the texture file in `assets/`, or `""` if it wasn't loaded from a path. */
    var assetName: String = ""

    /** The [Uri] the texture was loaded from, or `null` if it wasn't loaded from a [Uri]. */
    var uri: Uri? = null

    /**
     * The encoded image data the texture was loaded from, or an empty array if it wasn't loaded
     * from a byte array.
     */
    var assetData: ByteArray = ByteArray(0)

    /** Whether this texture has been destroyed. */
    var isDestroyed: Boolean = false
}
