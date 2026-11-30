/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.modifier

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.RcPlatformServices.LogCategory
import androidx.compose.remote.creation.compose.capture.RemoteComposeWriterAdapter
import androidx.compose.remote.creation.compose.capture.platform
import androidx.compose.remote.creation.compose.layout.OverriddenScope
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.creationState
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.document.RemoteDocumentWriter
import androidx.compose.runtime.Stable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public sealed interface RemoteModifier {

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun RemoteStateScope.toRecordingModifier(): RecordingModifier

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun <R> foldIn(initial: R, operation: (R, Element) -> R): R

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun <R> foldOut(initial: R, operation: (Element, R) -> R): R

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun any(predicate: (Element) -> Boolean): Boolean

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun all(predicate: (Element) -> Boolean): Boolean

    public infix fun then(other: RemoteModifier): RemoteModifier =
        if (other === RemoteModifier) this else CombinedRemoteModifier(this, other)

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public sealed interface Element : RemoteModifier {
        override fun <R> foldIn(initial: R, operation: (R, Element) -> R): R =
            operation(initial, this)

        override fun <R> foldOut(initial: R, operation: (Element, R) -> R): R =
            operation(this, initial)

        override fun any(predicate: (Element) -> Boolean): Boolean = predicate(this)

        override fun all(predicate: (Element) -> Boolean): Boolean = predicate(this)

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        override fun RemoteStateScope.toRecordingModifier(): RecordingModifier {
            return RecordingModifier().then(toRecordingModifierElement())
        }

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element
    }

    public companion object : RemoteModifier {
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        override fun <R> foldIn(initial: R, operation: (R, Element) -> R): R = initial

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        override fun <R> foldOut(initial: R, operation: (Element, R) -> R): R = initial

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        override fun any(predicate: (Element) -> Boolean): Boolean = false

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        override fun all(predicate: (Element) -> Boolean): Boolean = true

        override infix fun then(other: RemoteModifier): RemoteModifier = other

        override fun toString(): String = "Modifier"

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        override fun RemoteStateScope.toRecordingModifier(): RecordingModifier = RecordingModifier()
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteStateScope.toRecordingModifier(modifier: RemoteModifier): RecordingModifier {
    val recordingModifier = with(modifier) { toRecordingModifier() }
    val overriddenScope = this as? OverriddenScope ?: return recordingModifier
    return overriddenScope.node.attachComponentTokenFlush(creationState, recordingModifier)
}

/**
 * Prepared modifiers resulting from eagerly evaluating a [RemoteModifier] in a [RemoteStateScope],
 * carrying the resolved [componentId] (or `-1` if unset) alongside a callback to emit modifier
 * elements into a [RemoteDocumentWriter].
 */
@JvmInline
internal value class PreparedModifiers(private val recordingModifier: RecordingModifier) {
    val componentId: Int
        get() = recordingModifier.componentId

    operator fun invoke(writer: RemoteDocumentWriter) {
        val adapter =
            writer as? RemoteComposeWriterAdapter
                ?: throw UnsupportedOperationException(
                    "Direct RemoteModifier emission not yet implemented for $writer"
                )
        adapter.writeRecordingModifier(recordingModifier)
    }
}

/**
 * Evaluates [modifier] in this [RemoteStateScope] eagerly (preserving expression emission order
 * prior to container start) and returns a [PreparedModifiers] carrying the component ID and a
 * callback that emits the modifier elements into a [RemoteDocumentWriter].
 */
internal fun RemoteStateScope.prepareModifiers(modifier: RemoteModifier): PreparedModifiers =
    PreparedModifiers(toRecordingModifier(modifier))

// Workaround for b/563261712: Modifier element types that do not support multiple instances
// on the same component. When chained, the outer (first) modifier takes precedence and
// subsequent duplicates are stripped with a logged warning.
private enum class NonRepeatableModifier {
    Width,
    Height,
}

private fun RemoteModifier.Element.nonRepeatableType(): NonRepeatableModifier? =
    when (this) {
        is WidthModifier -> NonRepeatableModifier.Width
        is HeightModifier -> NonRepeatableModifier.Height
        else -> null
    }

/**
 * A node in a [RemoteModifier] chain. A CombinedModifier always contains at least two elements; a
 * Modifier [outer] that wraps around the Modifier [inner].
 */
internal class CombinedRemoteModifier(
    private val outer: RemoteModifier,
    private val inner: RemoteModifier,
) : RemoteModifier {

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    override fun RemoteStateScope.toRecordingModifier(): RecordingModifier {
        val scope = this
        val seenNonRepeatable = mutableSetOf<NonRepeatableModifier>()
        var seenDrawWithContent = false
        return foldIn(RecordingModifier()) { acc, element ->
            val nonRepeatable = element.nonRepeatableType()
            if (nonRepeatable != null && !seenNonRepeatable.add(nonRepeatable)) {
                scope.creationState.platform.log(
                    LogCategory.WARN,
                    "Ignoring duplicate ${nonRepeatable.name}Modifier ($element); " +
                        "only the first instance is applied (b/563261712)",
                )
                acc
            } else if (element is DrawWithContentModifier) {
                // RemoteComposeNode and RemoteCanvasNode merge all DrawWithContentModifiers into a
                // single CanvasOperations block positioned at the outermost
                // DrawWithContentModifier, so emit only one DrawContentOperation marker on the
                // wire.
                if (seenDrawWithContent) {
                    acc
                } else {
                    seenDrawWithContent = true
                    acc.then(with(element) { scope.toRecordingModifierElement() })
                }
            } else if (element is ComponentIdModifier) {
                if (acc.componentId == UNSET_COMPONENT_ID) {
                    acc.componentId(element.id)
                } else {
                    scope.creationState.platform.log(
                        LogCategory.WARN,
                        "Ignoring duplicate ComponentIdModifier ($element); " +
                            "only the first instance is applied",
                    )
                    acc
                }
            } else {
                acc.then(with(element) { scope.toRecordingModifierElement() })
            }
        }
    }

    override fun <R> foldIn(initial: R, operation: (R, RemoteModifier.Element) -> R): R =
        inner.foldIn(outer.foldIn(initial, operation), operation)

    override fun <R> foldOut(initial: R, operation: (RemoteModifier.Element, R) -> R): R =
        outer.foldOut(inner.foldOut(initial, operation), operation)

    override fun any(predicate: (RemoteModifier.Element) -> Boolean): Boolean =
        outer.any(predicate) || inner.any(predicate)

    override fun all(predicate: (RemoteModifier.Element) -> Boolean): Boolean =
        outer.all(predicate) && inner.all(predicate)

    override fun equals(other: Any?): Boolean =
        other is CombinedRemoteModifier && outer == other.outer && inner == other.inner

    override fun hashCode(): Int = outer.hashCode() + 31 * inner.hashCode()

    override fun toString(): String =
        "[" +
            foldIn("") { acc, element ->
                if (acc.isEmpty()) element.toString() else "$acc, $element"
            } +
            "]"
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public inline fun <reified T : RemoteModifier.Element> RemoteModifier.find(): T? {
    return this.foldIn<T?>(null) { result, element -> result ?: element as? T }
}
