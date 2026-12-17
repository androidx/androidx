/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.ink.brush.behavior

import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.nativeloader.cinterop.NoiseNodeNative_create
import androidx.ink.nativeloader.cinterop.NoiseNodeNative_getBasePeriod
import androidx.ink.nativeloader.cinterop.NoiseNodeNative_getSeed
import androidx.ink.nativeloader.cinterop.NoiseNodeNative_getVaryOverInt
import androidx.ink.nativeloader.throwForNonOkStatusCallback
import kotlinx.cinterop.ExperimentalForeignApi

@OptIn(ExperimentalForeignApi::class, InkInternalOnlyApi::class)
actual internal object NoiseNodeNative {
    actual fun create(seed: Int, varyOver: Int, basePeriod: Float): Long =
        NoiseNodeNative_create(
            throw_from_status_pass_through = null,
            seed,
            varyOver,
            basePeriod,
            throwForNonOkStatusCallback,
        )

    actual fun getSeed(nativePointer: Long): Int = NoiseNodeNative_getSeed(nativePointer)

    actual fun getVaryOverInt(nativePointer: Long): Int =
        NoiseNodeNative_getVaryOverInt(nativePointer)

    actual fun getBasePeriod(nativePointer: Long): Float =
        NoiseNodeNative_getBasePeriod(nativePointer)
}
