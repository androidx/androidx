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

package androidx.annotation.keep.samples

import androidx.annotation.Sampled
import androidx.annotation.keep.UnconditionallyKeep

@Sampled
fun unconditionallyKeepSample_jniClassAndField() {
    @UnconditionallyKeep // Preserves class name for JNI FindClass.
    class NativeConfig {
        // Read via JNI env->GetFieldID(clazz, "sampleRateHz", "I").
        @field:UnconditionallyKeep var sampleRateHz: Int = 48_000
    }
}

@Sampled
fun unconditionallyKeepSample_jniConstructorAndMethod() {
    @UnconditionallyKeep
    class NativeEvent
    @UnconditionallyKeep
    constructor(
        val code: Int,
        val payload: String,
    )

    @UnconditionallyKeep
    class NativeBridge {
        // Invoked via JNI
        // env->GetMethodID(clazz, "onNativeEvent", "(Lcom/example/NativeEvent;)V").
        @UnconditionallyKeep
        fun onNativeEvent(event: NativeEvent) {
            // Handle native callback.
        }
    }
}
