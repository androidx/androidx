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

package androidx.compose.remote.creation.compose.focus

import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.capture.LocalRemoteComposeCreationState
import androidx.compose.remote.creation.compose.capture.RemoteComposeCaptureState
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember

/**
 * Identifies a focus target component in a Remote Compose document.
 *
 * Create instances inside composition via [rememberRemoteFocusRequester] or [createRefs] and attach
 * them to components using [androidx.compose.remote.creation.compose.modifier.focusRequester].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteFocusRequester
internal constructor(
    @get:IntRange(from = 1) @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val id: Int
) {
    init {
        require(id > 0) { "Focus requester ID must be greater than 0, got $id" }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteFocusRequester) return false
        return id == other.id
    }

    override fun hashCode(): Int = id

    override fun toString(): String = "RemoteFocusRequester(id=$id)"

    public companion object {
        /**
         * Holder providing destructuring components (`component1()` through `component16()`)
         * returned by [createRefs].
         *
         * Repeated calls to the same `componentN()` on a given instance return the same cached
         * [RemoteFocusRequester] (with the same ID). To allocate an independent set of references,
         * call [createRefs] again rather than destructuring the same instance more than once.
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public class RemoteFocusRequesterFactory
        internal constructor(private val creationState: RemoteComposeCaptureState) {
            private val refs: Array<RemoteFocusRequester?> = arrayOfNulls(MAX_REFS)

            private fun getOrCreate(index: Int): RemoteFocusRequester =
                refs[index]
                    ?: RemoteFocusRequester(creationState.allocateFocusRequesterId()).also {
                        refs[index] = it
                    }

            public operator fun component1(): RemoteFocusRequester = getOrCreate(0)

            public operator fun component2(): RemoteFocusRequester = getOrCreate(1)

            public operator fun component3(): RemoteFocusRequester = getOrCreate(2)

            public operator fun component4(): RemoteFocusRequester = getOrCreate(3)

            public operator fun component5(): RemoteFocusRequester = getOrCreate(4)

            public operator fun component6(): RemoteFocusRequester = getOrCreate(5)

            public operator fun component7(): RemoteFocusRequester = getOrCreate(6)

            public operator fun component8(): RemoteFocusRequester = getOrCreate(7)

            public operator fun component9(): RemoteFocusRequester = getOrCreate(8)

            public operator fun component10(): RemoteFocusRequester = getOrCreate(9)

            public operator fun component11(): RemoteFocusRequester = getOrCreate(10)

            public operator fun component12(): RemoteFocusRequester = getOrCreate(11)

            public operator fun component13(): RemoteFocusRequester = getOrCreate(12)

            public operator fun component14(): RemoteFocusRequester = getOrCreate(13)

            public operator fun component15(): RemoteFocusRequester = getOrCreate(14)

            public operator fun component16(): RemoteFocusRequester = getOrCreate(15)

            private companion object {
                const val MAX_REFS: Int = 16
            }
        }

        /**
         * Convenient way to create and remember multiple [RemoteFocusRequester] instances scoped to
         * the current Remote Compose document capture via destructuring:
         * ```
         * val (first, second, third) = RemoteFocusRequester.createRefs()
         * ```
         *
         * Each destructured slot allocates a unique ID lazily on first access, and repeated calls
         * to the same `componentN()` on the returned [RemoteFocusRequesterFactory] return the same
         * cached [RemoteFocusRequester] (preserving IDs across recompositions). Call [createRefs]
         * separately for each independent group of references rather than destructuring the same
         * returned instance more than once. The ID sequence restarts for each separate document
         * capture.
         *
         * @return a [RemoteFocusRequesterFactory] supporting destructuring up to 16 references
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        @RemoteComposable
        @Composable
        public fun createRefs(): RemoteFocusRequesterFactory {
            val creationState = LocalRemoteComposeCreationState.current
            return remember(creationState) { RemoteFocusRequesterFactory(creationState) }
        }
    }
}

/**
 * Creates and remembers a [RemoteFocusRequester] with a unique ID scoped to the current Remote
 * Compose document capture.
 *
 * The ID sequence restarts for each separate document capture.
 *
 * @return a remembered [RemoteFocusRequester] unique within the current document capture
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun rememberRemoteFocusRequester(): RemoteFocusRequester {
    val creationState = LocalRemoteComposeCreationState.current
    return remember(creationState) {
        RemoteFocusRequester(creationState.allocateFocusRequesterId())
    }
}
