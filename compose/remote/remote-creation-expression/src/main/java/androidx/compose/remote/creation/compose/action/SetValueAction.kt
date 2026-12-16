/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.action

import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.state.MutableRemoteFloat
import androidx.compose.remote.creation.compose.state.MutableRemoteInt
import androidx.compose.remote.creation.compose.state.MutableRemoteString
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteInt
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.RemoteValue
import androidx.compose.remote.creation.compose.state.arrayForCreationState
import androidx.compose.remote.creation.compose.state.isLiteral
import androidx.compose.remote.creation.compose.state.isMutable
import androidx.compose.remote.document.MaybeVariableFloat
import androidx.compose.remote.document.NanEncoding
import androidx.compose.remote.document.RemoteDocumentWriter
import androidx.compose.remote.document.RemoteFloatId
import androidx.compose.remote.document.RemoteIntId
import androidx.compose.remote.document.RemoteStringId

/** Updates a mutable [RemoteValue] when triggered by a remote event. */
internal data class SetValueAction<T>(
    public val remoteValue: RemoteValue<T>,
    public val updatedValue: RemoteValue<T>,
) : RemoteAction(), RemoteActionAccess {
    init {
        require(remoteValue.isMutable) { "Expected a mutable RemoteValue, got $remoteValue" }
    }

    override fun toDocumentAction(
        creationState: RemoteComposeCreationState
    ): (RemoteDocumentWriter) -> Unit {
        val actualMutable = creationState.asEncodedMutable(remoteValue)
        val actualValue = creationState.asEncoded(updatedValue)

        return if (actualMutable is MutableRemoteInt) {
            actualValue as RemoteInt
            val targetId = RemoteIntId(creationState.getId(actualMutable))
            val array = actualValue.arrayForCreationState(creationState)

            if (array.isLiteral()) {
                val literal = array[0].toInt()
                ({ writer -> writer.addValueIntegerChangeAction(targetId, literal) })
            } else {
                // ValueIntegerExpressionChangeActionOperation evaluates an IntegerExpression ID;
                // wrap single-variable references (e.g. another MutableRemoteInt or named int) in
                // a 1-element IntegerExpression so playback can evaluate them.
                val exprId =
                    if (
                        array.size == 1 &&
                            NanEncoding.isLongId(array[0]) &&
                            array[0] > NanEncoding.LONG_ID_OFFSET
                    ) {
                        creationState.getOrPutIntExpressionId(array) {
                            creationState.document.addIntegerExpression(*array)
                        }
                    } else {
                        creationState.getId(actualValue)
                    }
                val srcId = RemoteIntId(exprId)
                ({ writer -> writer.addValueIntegerExpressionChangeAction(targetId, srcId) })
            }
        } else if (actualMutable is MutableRemoteFloat) {
            actualValue as RemoteFloat
            val targetId = RemoteFloatId(creationState.getId(actualMutable))
            val constant = actualValue.constantValueOrNull
            if (constant != null) {
                val literal = MaybeVariableFloat.literal(constant)
                ({ writer -> writer.addValueFloatChangeAction(targetId, literal) })
            } else {
                // ValueFloatExpressionChangeActionOperation evaluates a FloatExpression ID; wrap
                // single-variable references (e.g. named float, system var, or component dimension)
                // in a 1-element FloatExpression so playback can evaluate them.
                val array = actualValue.arrayForCreationState(creationState)
                val exprId =
                    if (
                        array.size == 1 &&
                            NanEncoding.isNan(array[0]) &&
                            !AnimatedFloatExpression.isMathOperator(array[0])
                    ) {
                        creationState.getOrPutFloatExpressionId(array, animation = null) {
                            creationState.document.addFloatExpression(*array)
                        }
                    } else {
                        creationState.getId(actualValue)
                    }
                val srcId = RemoteFloatId(exprId)
                ({ writer -> writer.addValueFloatExpressionChangeAction(targetId, srcId) })
            }
        } else if (actualMutable is MutableRemoteString) {
            actualValue as RemoteString
            val targetId = RemoteStringId(creationState.getId(actualMutable))
            val srcId = RemoteStringId(creationState.getId(actualValue))
            ({ writer -> writer.addValueStringChangeAction(targetId, srcId) })
        } else {
            throw IllegalStateException("Unsupported mutable RemoteValue: $actualMutable")
        }
    }
}
