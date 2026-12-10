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
import androidx.annotation.keep.UsesReflectionToAccessField

interface DataRecord

class RecordSchema

interface FeaturePlugin

@Sampled
fun usesReflectionToAccessFieldSample_classConstant() {
    @UsesReflectionToAccessField(
        classConstant = DataRecord::class,
        fieldName = "SCHEMA",
        fieldType = RecordSchema::class,
    )
    fun getSchema(recordClass: Class<out DataRecord>): RecordSchema {
        return recordClass.getField("SCHEMA").get(null) as RecordSchema
    }
}

@Sampled
fun usesReflectionToAccessFieldSample_className() {
    @UsesReflectionToAccessField(
        className = "com.example.feature.VideoFeaturePlugin",
        fieldName = "INSTANCE",
    )
    fun getFeaturePlugin(): FeaturePlugin {
        return Class.forName("com.example.feature.VideoFeaturePlugin")
            .getField("INSTANCE")
            .get(null) as FeaturePlugin
    }
}
