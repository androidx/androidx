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

import androidx.annotation.RestrictTo

@PublishedApi internal const val TRACE_EVENT_TYPE_UNDEFINED: Int = 0

@PublishedApi internal const val TRACE_EVENT_TYPE_BEGIN: Int = 1

@PublishedApi internal const val TRACE_EVENT_TYPE_END: Int = 2

@PublishedApi internal const val TRACE_EVENT_TYPE_INSTANT: Int = 3

@PublishedApi internal const val TRACE_EVENT_TYPE_COUNTER: Int = 4

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public const val METADATA_ENTRIES_INITIAL_BLOCK_COUNT: Int = 1

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val CATEGORIES_INITIAL_BLOCK_COUNT: Int = 1

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val FRAMES_INITIAL_BLOCK_COUNT: Int = 4

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val ATTRIBUTES_INITIAL_BLOCK_COUNT: Int = 1

/**
 * Mutable in-memory only representation a trace event, such as a slice start, slice end, or counter
 * update.
 *
 * This structure is optimized for performance, with the expectation that these are created by a
 * trace event, and passed to a background thread to be serialized. Mutability (and thus reuse) is
 * an important component of this.
 *
 * Code outside of tracing-driver implementation should only ever consume these objects, not produce
 * them.
 */
@DelicateTracingApi
public class TraceEvent
internal constructor(
    /**
     * Must be one of [TRACE_EVENT_TYPE_UNDEFINED], [TRACE_EVENT_TYPE_INSTANT],
     * [TRACE_EVENT_TYPE_BEGIN], [TRACE_EVENT_TYPE_END], [TRACE_EVENT_TYPE_COUNTER]
     */
    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @JvmField
    public var type: Int,
    /** Set to the value of the containing [Track]'s [Track.uuid]. */
    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @JvmField
    public var trackUuid: Long,

    /** Timestamp in nanoseconds of the trace event. */
    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @JvmField
    public var timestamp: Long,

    /** Name of the trace event - null if the event [type] is [TRACE_EVENT_TYPE_COUNTER]. */
    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @JvmField
    public var name: String?,
    @field:Suppress(
        "MutableBareField", // public / mutable to minimize overhead
        "AutoBoxing", // temporary
    )

    /**
     * Value of the trace event if the event [type] is [TRACE_EVENT_TYPE_COUNTER].
     *
     * Note that only one of [counterDoubleValue] and [counterLongValue] may be set.
     */
    @JvmField
    public var counterDoubleValue: Double?,

    /**
     * Value of the trace event if the event [type] is [TRACE_EVENT_TYPE_COUNTER].
     *
     * Note that only one of [counterDoubleValue] and [counterLongValue] may be set.
     */
    @field:Suppress(
        "MutableBareField", // public / mutable to minimize overhead
        "AutoBoxing", // temporary
    )
    @JvmField
    public var counterLongValue: Long?,

    /** The optional correlation id associated with the event. */
    @field:Suppress(
        "MutableBareField", // public / mutable to minimize overhead
        "AutoBoxing", // An optional correlation id
    )
    @JvmField
    public var correlationId: Long?,

    /** The optional correlation id as [String] that is associated with the event. */
    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @JvmField
    public var correlationIdString: String?,

    /** List of trace flows associated with this event. */
    // ideally this would be an array to avoid boxing, but proto libs consume longs anyway :|
    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @JvmField
    public var flowIds: List<Long>,

    /**
     * If not null, this TraceEvent initializes a track, and the [TrackDescriptor] defines its
     * properties.
     */
    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @JvmField
    public var trackDescriptor: TrackDescriptor?,

    /** The primary category that this trace event belongs to. */
    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @JvmField
    public var primaryCategory: String,
    metadataEntriesBlockList: BlockList<MetadataEntry>,
    categoriesBlockList: BlockList<String>,
    framesBlockList: BlockList<Frame>,
    attributesBlockList: BlockList<AttributeEntry>,
) {
    @JvmField
    internal val metadataEntriesBlockList: BlockList<MetadataEntry> = metadataEntriesBlockList

    @JvmField internal val categoriesBlockList: BlockList<String> = categoriesBlockList

    @JvmField internal val framesBlockList: BlockList<Frame> = framesBlockList

    @JvmField internal val attributesBlockList: BlockList<AttributeEntry> = attributesBlockList

    /** The list of debug annotations associated with a slice. */
    public val metadataEntries: List<MetadataEntry>
        get() = metadataEntriesBlockList

    /** The categories that this Trace Event belongs to. */
    public val categories: List<String>
        get() = categoriesBlockList

    /** A list of call stack frames that can be associated to the [androidx.tracing.TraceEvent]. */
    public val frames: List<Frame>
        get() = framesBlockList

    /** The list of trace attributes associated with the trace. */
    public val attributes: List<AttributeEntry>
        get() = attributesBlockList

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun metadataEntriesBlockList(): BlockList<MetadataEntry> = metadataEntriesBlockList

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun categoriesBlockList(): BlockList<String> = categoriesBlockList

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun framesBlockList(): BlockList<Frame> = framesBlockList

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun attributesBlockList(): BlockList<AttributeEntry> = attributesBlockList

    public constructor() :
        this(
            type = DEFAULT_INT,
            trackUuid = DEFAULT_LONG,
            timestamp = DEFAULT_LONG,
            name = null,
            counterDoubleValue = null,
            counterLongValue = null,
            correlationId = null,
            correlationIdString = null,
            flowIds = emptyList(),
            trackDescriptor = null,
            primaryCategory = DEFAULT_STRING,
            metadataEntriesBlockList =
                BlockList(initialBlockCount = METADATA_ENTRIES_INITIAL_BLOCK_COUNT),
            categoriesBlockList = BlockList(initialBlockCount = CATEGORIES_INITIAL_BLOCK_COUNT),
            framesBlockList = BlockList(initialBlockCount = FRAMES_INITIAL_BLOCK_COUNT),
            attributesBlockList = BlockList(initialBlockCount = ATTRIBUTES_INITIAL_BLOCK_COUNT),
        )

    @Suppress("NOTHING_TO_INLINE")
    internal inline fun setPreamble(trackDescriptor: TrackDescriptor) {
        this.trackDescriptor = trackDescriptor
        this.timestamp = nanoTime()
    }

    @PublishedApi
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun setBeginSection(trackUuid: Long, name: String) {
        type = TRACE_EVENT_TYPE_BEGIN
        this.trackUuid = trackUuid
        timestamp = nanoTime()
        this.name = name
    }

    @PublishedApi
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun setBeginSectionWithFlows(
        trackUuid: Long,
        name: String,
        flowIds: List<Long>,
    ) {
        type = TRACE_EVENT_TYPE_BEGIN
        this.trackUuid = trackUuid
        timestamp = nanoTime()
        this.flowIds = flowIds
        this.name = name
    }

    @PublishedApi
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun setEndSection(trackUuid: Long) {
        type = TRACE_EVENT_TYPE_END
        this.trackUuid = trackUuid
        timestamp = nanoTime()
    }

    @PublishedApi
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun setInstant(trackUuid: Long, name: String, flowIds: List<Long>) {
        type = TRACE_EVENT_TYPE_INSTANT
        this.trackUuid = trackUuid
        timestamp = nanoTime()
        this.name = name
        this.flowIds = flowIds
    }

    @PublishedApi
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun setCounterLong(trackUuid: Long, value: Long) {
        type = TRACE_EVENT_TYPE_COUNTER
        this.trackUuid = trackUuid
        timestamp = nanoTime()
        counterLongValue = value
    }

    @PublishedApi
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun setCounterDouble(trackUuid: Long, value: Double) {
        type = TRACE_EVENT_TYPE_COUNTER
        this.trackUuid = trackUuid
        timestamp = nanoTime()
        counterDoubleValue = value
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public inline fun forEachMetadataEntry(block: (MetadataEntry) -> Unit) {
        metadataEntriesBlockList().forEach(block)
    }

    public fun copyFrom(src: TraceEvent) {
        if (this === src) return
        type = src.type
        trackUuid = src.trackUuid
        timestamp = src.timestamp
        name = src.name
        counterDoubleValue = src.counterDoubleValue
        counterLongValue = src.counterLongValue
        correlationId = src.correlationId
        correlationIdString = src.correlationIdString
        flowIds = src.flowIds
        trackDescriptor = src.trackDescriptor
        primaryCategory = src.primaryCategory

        // Metadata
        metadataEntriesBlockList.reset { it.reset() }
        src.metadataEntriesBlockList.forEach { s ->
            val d = metadataEntriesBlockList.next { MetadataEntry() }
            d.name = s.name
            d.type = s.type
            d.booleanValue = s.booleanValue
            d.longValue = s.longValue
            d.doubleValue = s.doubleValue
            d.stringValue = s.stringValue
        }

        // Categories
        categoriesBlockList.reset()
        src.categoriesBlockList.forEach { category -> categoriesBlockList.add(category) }

        // Frames
        framesBlockList.reset { it.reset() }
        src.framesBlockList.forEach { s ->
            val d = framesBlockList.next { Frame() }
            d.name = s.name
            d.sourceFile = s.sourceFile
            d.lineNumber = s.lineNumber
        }

        // Attributes
        attributesBlockList.reset { it.reset() }
        src.attributesBlockList.forEach { s ->
            val d = attributesBlockList.next { AttributeEntry() }
            d.name = s.name
            d.longValue = s.longValue
            d.stringValue = s.stringValue
        }
    }

    public fun reset() {
        type = DEFAULT_INT
        trackUuid = DEFAULT_LONG
        timestamp = DEFAULT_LONG
        name = null
        counterDoubleValue = null
        counterLongValue = null
        correlationId = null
        correlationIdString = null
        flowIds = emptyList()
        trackDescriptor = null
        primaryCategory = DEFAULT_STRING
        metadataEntriesBlockList.reset { it.reset() }
        categoriesBlockList.reset()
        framesBlockList.reset { it.reset() }
        attributesBlockList.reset { it.reset() }
    }
}
