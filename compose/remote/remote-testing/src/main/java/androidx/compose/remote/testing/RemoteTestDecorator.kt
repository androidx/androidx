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

package androidx.compose.remote.testing

import androidx.annotation.RestrictTo
import androidx.compose.runtime.Composable

/**
 * Composable decorator that wraps Remote Compose content during creation or playback in tests, for
 * example to constrain its size, apply modifiers (such as a background color or padding), or
 * provide `CompositionLocal` values around the content.
 *
 * @sample androidx.compose.remote.testing.samples.RemoteDocumentComposeUiTestSetUpPlayerSample
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun interface RemoteTestDecorator {

    /**
     * Wraps [content] with additional composables, modifiers, or `CompositionLocal` providers.
     * Implementations should invoke [content] at most once.
     *
     * @param content the Remote Compose content being decorated
     */
    @Composable public fun Decoration(content: @Composable () -> Unit)
}
