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
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.document.RemoteDocumentWriter

/**
 * Library-group contract implemented by [RemoteAction] implementations to resolve expression IDs
 * against [RemoteComposeCreationState] and emit action operations to a [RemoteDocumentWriter].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface RemoteActionAccess {
    /**
     * Resolves any referenced expressions in [creationState] and returns an emitter that writes
     * this action's operations to a [RemoteDocumentWriter], or `null` if this action is a no-op.
     */
    public fun toDocumentAction(
        creationState: RemoteComposeCreationState
    ): ((RemoteDocumentWriter) -> Unit)?
}
