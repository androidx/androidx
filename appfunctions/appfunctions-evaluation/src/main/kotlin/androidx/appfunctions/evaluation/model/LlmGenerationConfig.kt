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

package androidx.appfunctions.evaluation.model

import androidx.appfunctions.metadata.AppFunctionMetadata

/**
 * Holds the settings of a request to an `LlmModel`.
 *
 * @property availableAppFunctions [AppFunctionMetadata]s of the AppFunctions that the model can
 *   call, or empty if it can call none
 * @property systemInstruction free-form text that tells the model how to behave, or null to send
 *   none. The model gets it as written with every request; no format is required or parsed
 */
public class LlmGenerationConfig
@JvmOverloads
constructor(
    public val availableAppFunctions: List<AppFunctionMetadata> = emptyList(),
    public val systemInstruction: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LlmGenerationConfig) return false
        return availableAppFunctions == other.availableAppFunctions &&
            systemInstruction == other.systemInstruction
    }

    override fun hashCode(): Int {
        var result = availableAppFunctions.hashCode()
        result = 31 * result + (systemInstruction?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "LlmGenerationConfig(availableAppFunctions=$availableAppFunctions, " +
            "systemInstruction=$systemInstruction)"
}
