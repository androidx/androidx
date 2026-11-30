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

package androidx.tracing

import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * A [Tracer] is the entry point for all Tracing APIs.
 *
 * To obtain an instance of `Tracer` use [AbstractTraceDriver.tracer].
 */
public abstract class Tracer {
    /**
     * Creates a [PropagationToken] that can be used for manual context propagation in
     * [androidx.tracing.Tracer].
     *
     * @param flowIds An optional list of `ids` that can be used to connect slices on different
     *   tracks.
     */
    @ExperimentalContextPropagation
    public abstract fun tokenForManualPropagation(
        flowIds: List<Long> = listOf(monotonicId())
    ): PropagationToken

    /**
     * This gives the ability to control how context propagation works for a
     * [androidx.tracing.Tracer].
     *
     * The default implementation does not support context propagation in non-suspending contexts by
     * returning a [PropagationUnsupportedToken] instance. Alternative implementations can choose to
     * override this method to do something different. Examples include using a `ThreadLocal` like
     * primitive track of [PropagationToken]s across threads.
     */
    @DelicateTracingApi public abstract fun tokenFromThreadContext(): PropagationToken

    /**
     * This gives the ability to control how context propagation works for a
     * [androidx.tracing.Tracer].
     *
     * Alternative implementations can choose to override this method to do something different.
     * Examples include writing your own [kotlin.coroutines.CoroutineContext.Element] that bridges
     * the gap with non-coroutine code by using `ThreadLocal`s under the hood.
     */
    @DelicateTracingApi public abstract suspend fun tokenFromCoroutineContext(): PropagationToken

    /**
     * Writes a trace message indicating that a given section of code has begun.
     *
     * Should be followed by a corresponding call to `AutoCloseable.close` returned by the call to
     * `beginSection`. If the corresponding `AutoCloseable.close` is missing, the section will be
     * present in the trace, but non-terminating (generally shown as fading out to the left).
     *
     * @param category The category that the trace section belongs to. Apps can potentially filter
     *   sections to the categories that they are interested in looking into.
     * @param name The name of the code section to appear in the trace.
     * @param token An optional [PropagationToken] that can be used for context propagation. The
     *   default implementation uses a list of [Long]s which will connect this trace section to
     *   other sections in the trace, potentially on different Tracks. The start and end of each
     *   trace `flow` (connection) between trace sections must share an ID, so each `Long` must be
     *   unique to each `flow` in the trace. When a `null` value is specified, the [Tracer]
     *   implementation obtains the token by calling [tokenFromThreadContext].
     * @param isRoot A hint that tells the [Tracer] that this trace section is an entry point that
     *   all subsequent trace spans can be attributed to. Some [Tracer] implementations treat trace
     *   sections as a forest, and require that there is at least one top level root span.
     * @return A [EventMetadataCloseable] instance that can be used to add additional metadata and
     *   close the trace section.
     */
    @DelicateTracingApi
    public abstract fun beginSectionWithMetadata(
        category: String,
        name: String,
        token: PropagationToken?,
        isRoot: Boolean,
    ): EventMetadataCloseable

    /**
     * Writes a trace message indicating that a given suspending section of code has begun.
     *
     * Should be followed by a corresponding call to `AutoCloseable.close` returned by the call to
     * `beginCoroutineSectionWithMetadata`. If the corresponding `AutoCloseable.close` is missing,
     * the section will be present in the trace, but non-terminating (generally shown as fading out
     * to the left).
     *
     * @param category The category that the trace section belongs to. Apps can potentially filter
     *   sections to the categories that they are interested in looking into.
     * @param name The name of the code section to appear in the trace.
     * @param token An optional [PropagationToken] that can be used for context propagation. The
     *   default implementation uses a list of [Long]s which will connect this trace section to
     *   other sections in the trace, potentially on different Tracks. The start and end of each
     *   trace `flow` (connection) between trace sections must share an ID, so each `Long` must be
     *   unique to each `flow` in the trace. When a `null` value is specified, the [Tracer] obtains
     *   a token by calling [tokenFromCoroutineContext].
     * @param isRoot A hint that tells the [Tracer] that this trace section is an entry point that
     *   all subsequent trace spans can be attributed to. Some [Tracer] implementations treat trace
     *   sections as a forest, and require that there is at least one top level root span.
     * @return A [EventMetadataCloseable] instance that can be used to add additional metadata and
     *   close the trace section.
     */
    @DelicateTracingApi
    public abstract suspend fun beginCoroutineSectionWithMetadata(
        category: String,
        name: String,
        token: PropagationToken?,
        isRoot: Boolean,
    ): EventMetadataCloseable

    /**
     * @return `true` if the provided trace [category] should be enabled.
     *
     * If `false` then trace events corresponding to the [category] are dropped to reduce tracing
     * overhead. This is particularly useful when you want to lower the overhead of trace events
     * from uninteresting or noisy categories.
     *
     * Note:This method should be **extremely** low overhead given it's called every time a [Tracer]
     * can emit trace events.
     */
    public abstract fun isCategoryEnabled(category: String): Boolean

    /**
     * @return The [Counter] instance for the provided [category] and [name]. This can be used to
     *   emit counter events.
     */
    public abstract fun counter(category: String, name: String): Counter

    /**
     * Writes a zero duration section to the Trace.
     *
     * @param category The category that the trace section belongs to. Apps can potentially filter
     *   sections to the categories that they are interested in looking into.
     * @param name The name of the code section to appear in the trace.
     * @param token The optional [PropagationToken] instance to use for context propagation.
     */
    @DelicateTracingApi
    public abstract fun writeInstant(
        category: String,
        name: String,
        token: PropagationToken?,
    ): EventMetadataCloseable

    /**
     * Writes a trace message indicating that a given section of code has begun.
     *
     * Should be followed by a corresponding call to `AutoCloseable.close` returned by the call to
     * `beginSection`. If the corresponding `AutoCloseable.close` is missing, the section will be
     * present in the trace, but non-terminating (generally shown as fading out to the left).
     *
     * @param category The category that the trace section belongs to. Apps can potentially filter
     *   sections to the categories that they are interested in looking into.
     * @param name The name of the code section to appear in the trace.
     * @param token An optional [PropagationToken] that can be used for context propagation. The
     *   default implementation uses a list of [Long]s which will connect this trace section to
     *   other sections in the trace, potentially on different Tracks. The start and end of each
     *   trace `flow` (connection) between trace sections must share an ID, so each `Long` must be
     *   unique to each `flow` in the trace. When a `null` value is specified, the [Tracer]
     *   implementation obtains the token by calling [tokenFromThreadContext].
     * @param isRoot A hint that tells the [Tracer] that this trace section is an entry point that
     *   all subsequent trace spans can be attributed to. Some [Tracer] implementations treat trace
     *   sections as a forest, and require that there is at least one top level root span.
     * @param metadataBlock The lambda that can be used to decorate the trace event with additional
     *   debug annotations.
     * @return A [EventMetadataCloseable] instance that can be used to add additional metadata and
     *   close the trace section.
     */
    public inline fun beginSection(
        category: String,
        name: String,
        token: PropagationToken?,
        isRoot: Boolean = false,
        crossinline metadataBlock: EventMetadata.() -> Unit,
    ): AutoCloseable {
        val result =
            beginSectionWithMetadata(
                category = category,
                name = name,
                token = token,
                isRoot = isRoot,
            )
        metadataBlock(result.metadata)
        result.metadata.dispatchToTraceSink()
        return result.closeable
    }

    /**
     * Writes a trace message indicating that a given suspending section of code has begun.
     *
     * Should be followed by a corresponding call to `AutoCloseable.close` returned by the call to
     * `beginCoroutineSectionWithMetadata`. If the corresponding `AutoCloseable.close` is missing,
     * the section will be present in the trace, but non-terminating (generally shown as fading out
     * to the left).
     *
     * @param category The [String] category. It's useful to categorize [TraceEvent]s, so that they
     *   can be filtered if necessary using the appropriate trace configuration.
     * @param name The name of the code section to appear in the trace.
     * @param token An optional [PropagationToken] that can be used for context propagation. The
     *   default implementation uses a list of [Long]s which will connect this trace section to
     *   other sections in the trace, potentially on different Tracks. The start and end of each
     *   trace `flow` (connection) between trace sections must share an ID, so each `Long` must be
     *   unique to each `flow` in the trace. When a `null` value is specified, the [Tracer] obtains
     *   a token by calling [tokenFromCoroutineContext].
     * @param isRoot A hint that tells the [Tracer] that this trace section is an entry point that
     *   all subsequent trace spans can be attributed to. Some [Tracer] implementations treat trace
     *   sections as a forest, and require that there is at least one top level root span.
     * @param metadataBlock The lambda that can be used to decorate the trace event with additional
     *   debug annotations.
     * @return A [EventMetadataCloseable] instance that can be used to add additional metadata and
     *   close the trace section.
     */
    public suspend inline fun beginCoroutineSection(
        category: String,
        name: String,
        token: PropagationToken?,
        isRoot: Boolean = false,
        crossinline metadataBlock: EventMetadata.() -> Unit,
    ): EventMetadataCloseable {
        val result =
            beginCoroutineSectionWithMetadata(
                category = category,
                name = name,
                token = token,
                isRoot = isRoot,
            )
        metadataBlock(result.metadata)
        result.metadata.dispatchToTraceSink()
        return result
    }

    /**
     * Traces the [block] as a named section of code in the trace with context propagation.
     *
     * @param category The [String] category. It's useful to categorize [TraceEvent]s, so that they
     *   can be filtered if necessary using the appropriate trace configuration.
     * @param name The name of the trace section.
     * @param token The optional [PropagationToken] instance to use for context propagation. This
     *   defaults to the token returned by [tokenFromThreadContext].
     * @param isRoot A hint that tells the [Tracer] that this trace section is an entry point that
     *   all subsequent trace spans can be attributed to. Some [Tracer] implementations treat trace
     *   sections as a forest, and require that there is at least one top level root span.
     * @param metadataBlock The lambda that can be used to decorate the trace event with additional
     *   debug annotations.
     * @param block The [block] of code being traced.
     * @return [T] as returned by the [block] being traced.
     */
    @JvmOverloads
    public inline fun <T> trace(
        category: String,
        name: String,
        token: PropagationToken? = null,
        isRoot: Boolean = false,
        crossinline metadataBlock: EventMetadata.() -> Unit = {},
        crossinline block: () -> T,
    ): T {
        val isEnabled = isCategoryEnabled(category)
        val closeable =
            if (!isEnabled) {
                EmptyCloseable
            } else {
                beginSection(
                    category = category,
                    name = name,
                    token = token,
                    isRoot = isRoot,
                    metadataBlock = metadataBlock,
                )
            }
        // Not using .use here to avoid a layer of indirection in the implementation of
        // AutoCloseable.use on Android.
        try {
            return block()
        } catch (throwable: Throwable) {
            // Check isEnabled here to avoid string formatting for "$name.exception" (and
            // exception stack-trace capture) in the tracing-disabled case.
            if (isEnabled) {
                recordExceptionAndThrow(
                    category = category,
                    name = "$name.exception",
                    throwable = throwable,
                )
            }
            throw throwable
        } finally {
            closeable.close()
        }
    }

    /**
     * Traces the suspending [block] as a named section of code in the trace with context
     * propagation. The [tokenFromCoroutineContext] method is used to obtain the [PropagationToken]
     * for context propagation.
     *
     * @param category The [String] category. It's useful to categorize [TraceEvent]s, so that they
     *   can be filtered if necessary using the appropriate trace configuration.
     * @param name The name of the trace section.
     * @param token An optional explicit [PropagationToken] instance that is intended to be used for
     *   manual context propagation. This might be useful in instances where the implementation of
     *   context propagation was to distinguish between job executions that are well scoped vs. fire
     *   and forget. When `null`, the [Tracer] instance delegates to the implementation of
     *   [tokenFromCoroutineContext].
     * @param isRoot A hint that tells the [Tracer] that this trace section is an entry point that
     *   all subsequent trace spans can be attributed to. Some [Tracer] implementations treat trace
     *   sections as a forest, and require that there is at least one top level root span.
     * @param metadataBlock The lambda that can be used to decorate the trace event with additional
     *   debug annotations.
     * @param block The suspending [block] of code being traced.
     * @return [T] as returned by the suspending [block] being traced.
     */
    @JvmOverloads
    public suspend inline fun <T> traceCoroutine(
        category: String,
        name: String,
        token: PropagationToken? = null,
        isRoot: Boolean = false,
        crossinline metadataBlock: EventMetadata.() -> Unit = {},
        crossinline block: suspend () -> T,
    ): T {
        val isEnabled = isCategoryEnabled(category)
        val result =
            if (!isEnabled) {
                EmptyEventMetadataCloseable
            } else {
                beginCoroutineSection(
                    category = category,
                    name = name,
                    token = token,
                    isRoot = isRoot,
                    metadataBlock = metadataBlock,
                )
            }
        // Not using .use here to avoid a layer of indirection in the implementation of
        // AutoCloseable.use on Android.

        // We need to explicitly hold on to the actual AutoCloseable, given one can still
        // interleave trace calls on the same thread. This is what we do for `trace(...).`
        // Additional context in: b/555280389
        val closeable: AutoCloseable = result.closeable
        try {
            // If the propagationToken needs to be installed then install it
            // before dispatching the call to block(). This does bloat the amount of code
            // being inlined in this function, but its worth doing to minimize the additional
            // lambda allocation because of the use of withContext(...).
            val contextElement = result.propagationToken.contextElementOrNull()
            return if (contextElement != null) {
                val context = currentCoroutineContext()
                withContext(context = context + contextElement) { block() }
            } else {
                block()
            }
        } catch (throwable: Throwable) {
            // Check isEnabled here to avoid string formatting for "$name.exception" (and
            // exception stack-trace capture) in the tracing-disabled case.
            if (isEnabled) {
                recordExceptionAndThrow(
                    category = category,
                    name = "$name.exception",
                    throwable = throwable,
                )
            }
            throw throwable
        } finally {
            // Only have the tokenContextElement be relevant for the execution of the suspending
            // `block` and not in this finally block.
            closeable.close()
        }
    }

    /**
     * Emits a zero duration trace section.
     *
     * The event is dropped, and the [metadataBlock] is not invoked, when the [category] is not
     * enabled.
     *
     * @param category The category that the trace section belongs to. Apps can potentially filter
     *   sections to the categories that they are interested in looking into.
     * @param name The name of the code section to appear in the trace.
     * @param token The optional [PropagationToken] instance to use for context propagation.
     * @param metadataBlock The lambda that can be used to decorate the trace event with additional
     *   debug annotations.
     */
    @JvmOverloads
    public inline fun instant(
        category: String,
        name: String,
        token: PropagationToken? = null,
        crossinline metadataBlock: EventMetadata.() -> Unit = {},
    ) {
        if (!isCategoryEnabled(category)) return
        val result = writeInstant(category = category, name = name, token = token)
        metadataBlock(result.metadata)
        result.metadata.dispatchToTraceSink()
    }

    public companion object {
        private val stubTracer =
            PerfettoTracer(context = EmptyTraceContext, categoryEnabled = { false })

        // The Global Tracer
        private var tracer: Tracer = stubTracer

        /**
         * @return a [Tracer] instance that is a stub (does nothing). This is useful as a
         *   placeholder when you want to enable / disable tracing for the program.
         */
        @JvmStatic
        public fun getStubTracer(): Tracer {
            return stubTracer
        }

        /**
         * The Global tracer configured by the application.
         *
         * This is the [Tracer] that should be used by both application and library developers. You
         * should always use [Tracer.global] and **not** cache references this field, given the
         * [Tracer] being used, is updated after the application is initialized.
         *
         * The [global] tracer is typically bootstrapped during process startup. When using
         * `androidx.tracing:tracing-wire`,
         * `androidx.tracing.profiler.ConnectedProfilerTracingInitializer` discovers the
         * [AbstractTraceDriver.Factory], and constructs the instance. It then registers a global
         * [Tracer] by calling [Tracer.setGlobalTracer].
         *
         * Otherwise, construct [AbstractTraceDriver] during startup and register it via
         * [Tracer.setGlobalTracer] so other components can discover and use it.
         */
        @JvmStatic
        public val global: Tracer
            get() = tracer

        /**
         * Registers the **global** [Tracer] instance.
         *
         * This should only ever be done **once** per process lifecycle and by the application
         * initializing the [AbstractTraceDriver]; typically during app startup.
         *
         * This should **never** be called by **libraries**.
         */
        @JvmStatic
        @DelicateTracingApi
        public fun setGlobalTracer(tracer: Tracer) {
            check(this.tracer == stubTracer) {
                "A Tracer has already been configured. " +
                    "setGlobalTracer() should only be called once per process."
            }
            this.tracer = tracer
        }

        /**
         * Resets the [global] [Tracer] for JVM and Android tests.
         *
         * Note: This API should only be used in tests.
         */
        @VisibleForTesting
        public fun resetGlobalTracer() {
            tracer = stubTracer
        }
    }
}
