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

package androidx.glance.adaptive.core.templates

import androidx.annotation.RestrictTo

/**
 * Collects ordered supporting blocks for a template's supporting list slot.
 *
 * Narrower surfaces keep earlier items first and drop trailing items when horizontal space is
 * limited. Leave the block empty when conditional items evaluate to none.
 */
@GlanceAdaptiveDsl
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SupportingScope private constructor() {
    private var isClosed: Boolean = false

    private val items = mutableListOf<AdaptiveBlock>()

    /**
     * Appends [text] to the supporting list.
     *
     * @param text supporting [AdaptiveText] block (for example, `"55%"` or `"3,118 to go"`)
     * @throws IllegalStateException if this scope has already completed
     */
    public fun add(text: AdaptiveText) {
        check(!isClosed) { "SupportingScope cannot be modified after its block completes." }
        items.add(text)
    }

    /**
     * Appends [tag] to the supporting list.
     *
     * @param tag supporting [AdaptiveStatusTag] block (for example, `"Z2"`)
     * @throws IllegalStateException if this scope has already completed
     */
    public fun add(tag: AdaptiveStatusTag) {
        check(!isClosed) { "SupportingScope cannot be modified after its block completes." }
        items.add(tag)
    }

    internal companion object {
        internal fun build(block: SupportingScope.() -> Unit): List<AdaptiveBlock> {
            val scope = SupportingScope()
            try {
                scope.block()
            } finally {
                scope.isClosed = true
            }
            return scope.items.toList()
        }
    }
}
