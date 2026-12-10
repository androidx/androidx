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

package androidx.appfunctions.evaluation.metric

/** Specifies how a model's AppFunction calls are matched against the expected calls. */
@JvmInline
public value class AppFunctionCallMatchMode private constructor(private val value: Int) {

    override fun toString(): String =
        when (this) {
            Exact -> "Exact"
            InOrder -> "InOrder"
            AnyOrder -> "AnyOrder"
            else -> "Unknown"
        }

    public companion object {
        /**
         * Requires exactly the expected calls in the same order, with no missing or extra calls.
         */
        public val Exact: AppFunctionCallMatchMode = AppFunctionCallMatchMode(0)

        /**
         * Requires the expected calls in the same order, and allows extra calls before, between or
         * after them.
         */
        public val InOrder: AppFunctionCallMatchMode = AppFunctionCallMatchMode(1)

        /** Requires the expected calls in any order, and allows extra calls. */
        public val AnyOrder: AppFunctionCallMatchMode = AppFunctionCallMatchMode(2)
    }
}
