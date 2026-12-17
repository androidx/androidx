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
import androidx.ink.nativeloader.cinterop.SourceNodeNative_create
import androidx.ink.nativeloader.cinterop.SourceNodeNative_getOutOfRangeBehaviorInt
import androidx.ink.nativeloader.cinterop.SourceNodeNative_getSourceInt
import androidx.ink.nativeloader.cinterop.SourceNodeNative_getSourceMinimumRequiredVersion
import androidx.ink.nativeloader.cinterop.SourceNodeNative_getValueRangeEnd
import androidx.ink.nativeloader.cinterop.SourceNodeNative_getValueRangeStart
import androidx.ink.nativeloader.throwForNonOkStatusCallback
import kotlinx.cinterop.ExperimentalForeignApi

@OptIn(ExperimentalForeignApi::class, InkInternalOnlyApi::class)
actual internal object SourceNodeNative {
    actual fun create(
        source: Int,
        sourceValueRangeStart: Float,
        sourceValueRangeEnd: Float,
        sourceOutOfRangeBehavior: Int,
    ): Long =
        SourceNodeNative_create(
            throw_from_status_pass_through = null,
            source,
            sourceValueRangeStart,
            sourceValueRangeEnd,
            sourceOutOfRangeBehavior,
            throwForNonOkStatusCallback,
        )

    actual fun getSourceInt(nativePointer: Long): Int = SourceNodeNative_getSourceInt(nativePointer)

    actual fun getValueRangeStart(nativePointer: Long): Float =
        SourceNodeNative_getValueRangeStart(nativePointer)

    actual fun getValueRangeEnd(nativePointer: Long): Float =
        SourceNodeNative_getValueRangeEnd(nativePointer)

    actual fun getOutOfRangeBehaviorInt(nativePointer: Long): Int =
        SourceNodeNative_getOutOfRangeBehaviorInt(nativePointer)

    actual fun getSourceMinimumRequiredVersion(sourceInt: Int): Int =
        SourceNodeNative_getSourceMinimumRequiredVersion(sourceInt)
}
