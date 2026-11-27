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

/**
 * Holds one conversational turn.
 *
 * @property parts ordered [LlmPart]s of this turn
 */
public abstract class LlmTurn private constructor(public val parts: List<LlmPart>) {
    /**
     * Holds a user turn.
     *
     * @param parts ordered [LlmPart]s of this user turn
     * @constructor creates a user turn with [parts]
     */
    public class UserTurn(parts: List<LlmPart>) : LlmTurn(parts) {
        override fun equals(other: Any?): Boolean = other is UserTurn && parts == other.parts

        override fun hashCode(): Int = parts.hashCode()

        override fun toString(): String = "UserTurn(parts=$parts)"
    }

    /**
     * Holds a model turn.
     *
     * @param parts ordered [LlmPart]s of this model turn
     * @constructor creates a model turn with [parts]
     */
    public class ModelTurn(parts: List<LlmPart>) : LlmTurn(parts) {
        override fun equals(other: Any?): Boolean = other is ModelTurn && parts == other.parts

        override fun hashCode(): Int = parts.hashCode()

        override fun toString(): String = "ModelTurn(parts=$parts)"
    }
}
