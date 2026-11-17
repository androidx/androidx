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

/** Represents the result of evaluating an interaction against a metric. */
public abstract class MetricResult private constructor() {

    /**
     * Represents a [MetricResult] indicating that the interaction meets the metric's criteria.
     *
     * @constructor creates a [Pass]
     */
    public class Pass : MetricResult() {
        override fun equals(other: Any?): Boolean = other is Pass

        override fun hashCode(): Int = javaClass.hashCode()

        override fun toString(): String = "Pass()"
    }

    /**
     * Represents a [MetricResult] indicating that the interaction does not meet the metric's
     * criteria.
     *
     * @property reason human-readable explanation of the failure, e.g. `"Tool selection: Expected
     *   (createNote), but the agent invoked (searchNotes)."`, or null if the metric gives none
     * @constructor creates a [Fail] with an optional [reason]
     */
    public class Fail(public val reason: String? = null) : MetricResult() {
        override fun equals(other: Any?): Boolean = other is Fail && reason == other.reason

        override fun hashCode(): Int = reason?.hashCode() ?: 0

        override fun toString(): String = "Fail(reason=${reason?.let { "'$it'" }})"
    }

    /**
     * Represents a [MetricResult] indicating that the metric cannot evaluate the interaction due to
     * an error.
     *
     * @property errorMessage description of the error
     * @constructor creates an [Error] with [errorMessage]
     */
    public class Error(public val errorMessage: String) : MetricResult() {
        override fun equals(other: Any?): Boolean =
            other is Error && errorMessage == other.errorMessage

        override fun hashCode(): Int = errorMessage.hashCode()

        override fun toString(): String = "Error(errorMessage='$errorMessage')"
    }
}
