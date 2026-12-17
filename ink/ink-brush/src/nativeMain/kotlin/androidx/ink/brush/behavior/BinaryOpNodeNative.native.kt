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
import androidx.ink.nativeloader.cinterop.BinaryOpNodeNative_create
import androidx.ink.nativeloader.cinterop.BinaryOpNodeNative_getOperationInt
import androidx.ink.nativeloader.cinterop.BinaryOpNodeNative_getOperationMinimumRequiredVersion
import androidx.ink.nativeloader.throwForNonOkStatusCallback
import kotlinx.cinterop.ExperimentalForeignApi

@OptIn(ExperimentalForeignApi::class, InkInternalOnlyApi::class)
actual internal object BinaryOpNodeNative {
    actual fun create(operation: Int): Long =
        BinaryOpNodeNative_create(
            throw_from_status_pass_through = null,
            operation,
            throwForNonOkStatusCallback,
        )

    actual fun getOperationInt(nativePointer: Long): Int =
        BinaryOpNodeNative_getOperationInt(nativePointer)

    actual fun getOperationMinimumRequiredVersion(operationInt: Int): Int =
        BinaryOpNodeNative_getOperationMinimumRequiredVersion(operationInt)
}
