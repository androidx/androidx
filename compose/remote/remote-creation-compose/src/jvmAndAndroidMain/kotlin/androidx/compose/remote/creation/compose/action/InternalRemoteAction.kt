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

package androidx.compose.remote.creation.compose.action

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.actions.Action as CreationAction
import androidx.compose.remote.creation.compose.capture.RemoteComposeWriterAdapter
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.creationState

private val NoOpCreationAction: CreationAction = CreationAction {}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class InternalRemoteAction : RemoteAction() {
    public abstract fun RemoteStateScope.toRemoteAction(): CreationAction
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteStateScope.toCreationAction(action: RemoteAction): CreationAction =
    when (action) {
        is InternalRemoteAction -> with(action) { toRemoteAction() }
        is RemoteActionAccess -> {
            val emit = action.toDocumentAction(creationState)
            if (emit == null) {
                NoOpCreationAction
            } else {
                CreationAction { writer -> emit(RemoteComposeWriterAdapter(writer)) }
            }
        }
        else ->
            throw IllegalArgumentException(
                "Unsupported RemoteAction: ${action::class.qualifiedName ?: action::class.simpleName}"
            )
    }
