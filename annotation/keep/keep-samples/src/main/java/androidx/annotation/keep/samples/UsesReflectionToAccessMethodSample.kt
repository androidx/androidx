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
import androidx.annotation.keep.UsesReflectionToAccessMethod

interface FormatDecoder

@Sampled
fun usesReflectionToAccessMethodSample_classConstant() {
    @UsesReflectionToAccessMethod(
        classConstant = FormatDecoder::class,
        methodName = "isSupported",
        parameterTypes = [String::class],
        returnType = Boolean::class,
    )
    fun isFormatSupported(decoderClass: Class<out FormatDecoder>, mimeType: String): Boolean {
        return decoderClass.getMethod("isSupported", String::class.java).invoke(null, mimeType)
            as Boolean
    }
}

@Sampled
fun usesReflectionToAccessMethodSample_className() {
    @UsesReflectionToAccessMethod(
        className = "com.example.analytics.VideoAnalytics",
        methodName = "setEnabled",
        parameterTypes = [Boolean::class],
    )
    fun setVideoAnalyticsEnabled(enabled: Boolean) {
        Class.forName("com.example.analytics.VideoAnalytics")
            .getMethod("setEnabled", Boolean::class.java)
            .invoke(null, enabled)
    }
}
