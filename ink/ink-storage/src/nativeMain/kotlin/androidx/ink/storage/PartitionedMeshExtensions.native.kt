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

package androidx.ink.storage

import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.nativeloader.cinterop.PartitionedMeshSerializationNative_createFromProto
import androidx.ink.nativeloader.cinterop.PartitionedMeshSerializationNative_encode
import androidx.ink.nativeloader.throwForNonOkStatusCallback
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.usePinned

@OptIn(InkInternalOnlyApi::class, ExperimentalForeignApi::class)
actual internal object PartitionedMeshSerializationNative {

    actual fun createFromProto(decompressedBytes: ByteArray, size: Int): Long =
        decompressedBytes.usePinned {
            PartitionedMeshSerializationNative_createFromProto(
                throw_from_status_pass_through = null,
                if (decompressedBytes.isEmpty()) null else it.addressOf(0),
                size,
                fill_missing_attributes = true,
                throwForNonOkStatusCallback,
            )
        }

    actual fun encode(nativePartitionedMeshPointer: Long): ByteArray = memScoped {
        ByteArrayAlloc(this).let { byteArrayAlloc ->
            byteArrayAlloc.get(
                PartitionedMeshSerializationNative_encode(
                    byteArrayAlloc.scopedStableRef.asCPointer(),
                    nativePartitionedMeshPointer,
                    allocByteArrayCallback,
                )
            )
        }
    }
}
