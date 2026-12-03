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

package androidx.tracing.wire

import androidx.tracing.AbstractTraceSink
import androidx.tracing.BlockList
import androidx.tracing.DEFAULT_LONG
import androidx.tracing.ExperimentalContextPropagation
import androidx.tracing.PooledTracePacketArray
import androidx.tracing.TRACE_PACKET_BUFFER_SIZE
import androidx.tracing.TRACE_PACKET_POOL_ARRAY_POOL_SIZE
import androidx.tracing.Tracer
import androidx.tracing.currentTaskId
import androidx.tracing.wire.protos.MutableInlineCallstack
import androidx.tracing.wire.protos.MutableTrace
import androidx.tracing.wire.protos.MutableTraceAttributes
import androidx.tracing.wire.protos.MutableTracePacket
import androidx.tracing.wire.protos.MutableTrackDescriptor
import androidx.tracing.wire.protos.MutableTrackEvent
import com.squareup.wire.ProtoReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.BeforeTest
import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okio.blackholeSink
import okio.buffer
import okio.sink
import okio.source

class TestSink : AbstractTraceSink() {
    internal val packets = CopyOnWriteArrayList<MutableTracePacket>()

    override fun enqueue(pooledPacketArray: PooledTracePacketArray) {
        pooledPacketArray.forEach {
            packets.add(
                MutableTracePacket(
                        timestamp = DEFAULT_LONG,
                        trusted_packet_sequence_id = 1, // arbitrary value
                    )
                    .apply {
                        track_event = MutableTrackEvent(track_uuid = DEFAULT_LONG)
                        // slightly abuse this function by passing in freshly allocated objects each
                        // time so this test can keep ref to all packets created, and doesn't need
                        // to bother with proto serialization,
                        WireTraceEventSerializer.updateScratchPacketFromTraceEvent(
                            event = it,
                            reportDroppedTraceEvent = false,
                            scratchTracePacket = this,
                            // this is mostly dropped and not used, but we don't care about extra
                            // allocations during this test
                            scratchTrackDescriptor = MutableTrackDescriptor(),
                            // this is sometimes not used, but we don't care about extra
                            // allocations during this test
                            scratchTrackEvent = MutableTrackEvent(track_uuid = DEFAULT_LONG),
                            // We don't reset in tests & allocations are okay here.
                            scratchAnnotations = BlockList(),
                            scratchCallStack = MutableInlineCallstack(),
                            scratchFrames = BlockList(),
                            scratchTraceAttributes = MutableTraceAttributes(),
                            scratchAttributes = BlockList(),
                        )
                    }
            )
        }
    }

    override fun onDroppedTraceEvent() {
        // Does nothing
    }

    override fun flush() {
        // Does nothing
    }

    override fun close() {
        // Does nothing
    }
}

class TracingTest {
    private val sink = TestSink()
    lateinit var driver: TraceDriver
    lateinit var tracer: Tracer

    @BeforeTest
    internal fun setUp() {
        sink.packets.clear()
        driver = TraceDriver(sink = sink, isGloballyEnabled = true)
        tracer = driver.tracer
    }

    @Test
    internal fun testAttributes() {
        // Add attributes
        driver =
            TraceDriver(
                sink = sink,
                isGloballyEnabled = true,
                attributes = { addAttribute("isTest", "true") },
            )
        driver.use {
            // Do nothing
        }
        val attributes = sink.attributes()
        assertTrue { attributes.isNotEmpty() }
        assertEquals(attributes["isTest"], "true")
    }

    @Test
    internal fun testTrackEvents() {
        driver.use { tracer.trace(category = "category", name = "section") {} }
        // 2 packets for track descriptors (process + thread)
        // 2 packets for begin and end section.
        // 2 packets for flush().
        assertEquals(6, sink.packets.size)
        val process =
            assertNotNull(sink.packets.find { it.track_descriptor?.process?.process_name != null })
        val thread =
            assertNotNull(sink.packets.find { it.track_descriptor?.thread?.thread_name != null })
        assertTrue { process.track_descriptor?.disallow_merging_with_system_tracks == true }
        assertTrue { thread.track_descriptor?.disallow_merging_with_system_tracks == true }
        sink.firstStartStopWithName("section") { start, _ ->
            // There should be only one category
            assertEquals(1, start.track_event!!.categories.size)
        }
    }

    @Test
    internal fun testThreadDescriptorUsesCurrentTaskId() {
        val expectedTid = currentTaskId()
        driver.use { tracer.trace(category = "category", name = "section") {} }
        val threadDescriptor =
            assertNotNull(sink.packets.find { it.track_descriptor?.thread != null })
                .track_descriptor!!
                .thread!!
        assertEquals(expectedTid, threadDescriptor.tid)
        if (System.getProperty("os.name")?.lowercase()?.contains("linux") == true) {
            val pid = ProcessHandle.current().pid()
            assertTrue(
                Files.isDirectory(Paths.get("/proc/$pid/task/${threadDescriptor.tid}")),
                "Expected ThreadDescriptor.tid (${threadDescriptor.tid}) to match a Linux task under /proc/$pid/task/",
            )
        }
    }

    @Test
    internal fun testForInstantExceptions() {
        driver.use {
            runCatching {
                tracer.trace(category = "category", name = "section") {
                    throw IllegalStateException("Not allowed")
                }
            }
        }
        // 2 packets for track descriptors (process + thread)
        // 2 packets for begin and end section.
        // 1 for instant exception.
        // 2 packets for flush().
        assertEquals(7, sink.packets.size)
        assertNotNull(sink.firstStartStopWithName("section.exception"))
    }

    @Test
    internal fun testTrackEventsMultipleCategories() {
        driver.use {
            tracer.trace(
                category = "category",
                name = "section",
                metadataBlock = { addCategory("category 1") },
            ) {}
        }
        sink.firstStartStopWithName("section") { start, _ ->
            // There should be only one category
            assertTrue { start.track_event!!.categories.size == 2 }
            assertContentEquals(
                expected = listOf("category", "category 1"),
                actual = start.track_event!!.categories,
            )
        }
    }

    @Test
    internal fun testTrackEventsWithCorrelationIds() {
        val correlationId = 10L
        val correlationIdString = "correlationId"
        driver.use {
            tracer.trace(
                category = "category",
                name = "section",
                metadataBlock = { addCorrelationId(correlationId) },
            ) {}
            tracer.trace(
                category = "category",
                name = "section2",
                metadataBlock = { addCorrelationId(correlationIdString) },
            ) {}
        }
        // 2 packets for track descriptors (process + thread)
        // 2 * 2 packets for begin and end section.
        // 2 packets for flush().
        assertEquals(8, sink.packets.size)
        assertNotNull(sink.packets.find { it.track_descriptor?.process?.process_name != null })
        assertNotNull(sink.packets.find { it.track_descriptor?.thread?.thread_name != null })
        sink.firstStartStopWithName("section") { start, _ ->
            assertEquals(correlationId, start.track_event!!.correlation_id)
            // There should be only one category
            assertEquals(1, start.track_event!!.categories.size)
        }
        sink.firstStartStopWithName("section2") { start, _ ->
            assertEquals(correlationIdString, start.track_event!!.correlation_id_str)
            // There should be only one category
            assertEquals(1, start.track_event!!.categories.size)
        }
    }

    @Test
    internal fun testTrackEventsWithMultipleSlices() {
        driver.use {
            tracer.trace(category = "category", name = "section") {}
            tracer.trace(category = "category", name = "section2") {}
        }
        // 2 packets for track descriptors (process + thread)
        // 4 packets for begin and end section.
        // 2 packets for flush().
        assertEquals(8, sink.packets.size)
        assertNotNull(sink.packets.find { it.track_descriptor?.process?.process_name != null })
        listOf("section", "section2").forEach { name ->
            sink.firstStartStopWithName(name) { start, _ ->
                assertTrue { start.track_event!!.categories.contains("category") }
                assertEquals(1, start.track_event!!.categories.size)
            }
        }
    }

    @Test
    internal fun testTrackEventsWithPropagation() = runTest {
        driver.use {
            tracer.traceCoroutine(category = "category", name = "service") {
                coroutineScope {
                    async {
                        tracer.traceCoroutine(category = "category", name = "method1") {
                            delay(timeMillis = 10)
                        }
                    }
                        .await()
                    async {
                        tracer.traceCoroutine(category = "category", name = "method2") {
                            delay(timeMillis = 40)
                        }
                    }
                        .await()
                }
            }
        }
        assertTrue(message = "Missing Packets in Trace Sink") { sink.packets.isNotEmpty() }
        val (start, _) = sink.firstStartStopWithName("service")
        val flowId = start.track_event?.flow_ids?.first()
        assertNotNull(flowId) { "Packet $start does not include a flow_id" }
        val (method1, _) = sink.firstStartStopWithName("method1")
        val (method2, _) = sink.firstStartStopWithName("method2")
        val method1FlowIds = method1.track_event?.flow_ids ?: emptyList()
        val method2FlowIds = method2.track_event?.flow_ids ?: emptyList()
        // Method 1, 2 should be assigned unique flow ids.
        assertFalse { method1FlowIds.contains(flowId) }
        assertFalse { method2FlowIds.contains(flowId) }
    }

    @Test
    // The amount of time spent sleeping does not affect the outcome of the test.
    @Suppress("BanThreadSleep")
    @OptIn(ExperimentalContextPropagation::class)
    internal fun testTrackEventsWithManualContextPropagation() = runTest {
        driver.use {
            val token = tracer.tokenForManualPropagation()
            val threads = mutableListOf<Thread>()
            threads += thread {
                tracer.trace(category = "category", name = "first", token = token) {
                    Thread.sleep(100L)
                    tracer.trace(category = "category", name = "second", token = token) {
                        Thread.sleep(200L)

                        runBlocking {
                            tracer.traceCoroutine(
                                category = "category",
                                name = "third",
                                token = token,
                            ) {
                                delay(200L.milliseconds)
                            }
                        }
                    }
                }
            }
            threads.forEach { it.join() }
        }
        assertTrue(message = "Missing Packets in Trace Sink") { sink.packets.isNotEmpty() }
        val (start, _) = sink.firstStartStopWithName("first")
        val flowId = start.track_event?.flow_ids?.first()
        assertNotNull(flowId) { "Packet $start does not include a flow_id" }
        val (secondSlice, _) = sink.firstStartStopWithName("second")
        val (thirdSlice, _) = sink.firstStartStopWithName("third")
        val secondFlowIds = secondSlice.track_event?.flow_ids ?: emptyList()
        val thirdFlowIds = thirdSlice.track_event?.flow_ids ?: emptyList()
        // Method second and third should be assigned the same flow id as that of the first slice.
        assertTrue { secondFlowIds.contains(flowId) }
        assertTrue { thirdFlowIds.contains(flowId) }
    }

    @Test
    internal fun testTrackEventsWithExplicitPropagation() = runTest {
        driver.use {
            tracer.traceCoroutine(category = "category", name = "first") {
                val token = tracer.tokenFromCoroutineContext()
                tracer.traceCoroutine(category = "category", name = "second", token = token) {
                    delay(10L.milliseconds)
                }
            }
        }
        assertTrue(message = "Missing Packets in Trace Sink") { sink.packets.isNotEmpty() }
        val (start, _) = sink.firstStartStopWithName("first")
        val flowId = start.track_event?.flow_ids?.first()
        assertNotNull(flowId) { "Packet $start does not include a flow_id" }
        val (secondSlice, _) = sink.firstStartStopWithName("second")
        val secondFlowIds = secondSlice.track_event?.flow_ids ?: emptyList()
        // Method second should be assigned the same flow id as that of the first slice.
        assertTrue { secondFlowIds.contains(flowId) }
    }

    @Test
    internal fun testCounterTrackEvents() {
        driver.use { tracer.counter(category = "counter", "counter").setValue(10L) }
        // We expect 3 packets
        // 3 Preamble packets (process + thread (flush) + counter tracks)
        // 1 counter packet.
        // 2 packets for flush().
        assertEquals(6, sink.packets.size)
        val packet =
            sink.packets.firstOrNull { packet ->
                packet.track_event?.type == MutableTrackEvent.Type.TYPE_COUNTER
            }
        assertNotNull(packet) { "Cannot find a track event of TYPE_COUNTER" }
    }

    @Test
    @OptIn(ExperimentalContextPropagation::class)
    internal fun testInstantTrackEvents() {
        driver.use {
            val token = tracer.tokenForManualPropagation()
            tracer.instant(category = "category", name = "name", token = token) {
                addMetadataEntry("key", "value")
            }
        }
        assertEquals(5, sink.packets.size)
        val packet =
            sink.packets.firstOrNull { packet ->
                packet.track_event?.type == MutableTrackEvent.Type.TYPE_INSTANT
            }
        assertNotNull(packet) { "Cannot find a track event of TYPE_INSTANT" }
        val flowIds = packet.track_event?.flow_ids
        assertNotNull(flowIds) { "Expected flow ids in the track event " }
        assertTrue(flowIds.isNotEmpty())
    }

    @Test
    internal fun testSuspendAndResume() = runTest {
        driver.use {
            tracer.traceCoroutine(category = "category", name = "service") {
                coroutineScope {
                    async {
                        tracer.traceCoroutine(category = "category", name = "method1") {
                            delay(10L.milliseconds)
                        }
                    }
                        .await()
                }
            }
        }
        assertTrue(message = "Expecting packets in the sink") { sink.packets.isNotEmpty() }
        // We should have a balanced number of begin and end events.
        val starts =
            sink.packets.filter { packet ->
                packet.track_event?.type == MutableTrackEvent.Type.TYPE_SLICE_BEGIN
            }
        val ends =
            sink.packets.filter { packet ->
                packet.track_event?.type == MutableTrackEvent.Type.TYPE_SLICE_END
            }
        assertTrue(message = "Expecting the same number of SLICE_BEGIN and SLICE_END packets") {
            starts.size == ends.size
        }
    }

    internal class TraceSinkDelegate(private val sink: AbstractTraceSink) : AbstractTraceSink() {
        internal var reportDroppedTracePacket = false
        internal var packetCount: Int = 0

        internal var packetCountOnDroppedTracePacket = 0

        override fun enqueue(pooledPacketArray: PooledTracePacketArray) {
            sink.enqueue(pooledPacketArray)
            packetCount += pooledPacketArray.packets.size
        }

        override fun onDroppedTraceEvent() {
            reportDroppedTracePacket = true
            packetCountOnDroppedTracePacket = packetCount
        }

        override fun flush() {
            sink.flush()
        }

        override fun close() {
            sink.close()
        }
    }

    @Test
    @Ignore("We no longer drop trace packets like we used to.")
    @Suppress("DEPRECATION")
    internal fun testDroppedPackets() {
        val dispatcher = StandardTestDispatcher()
        // Use a real sink to test for dropped packets.
        val sink =
            TraceSinkDelegate(
                sink =
                    TraceSink(
                        sequenceId = 1,
                        bufferedSink = blackholeSink().buffer(),
                        // Use a test dispatcher to control exactly when trace events are being
                        // drained from the queue.
                        coroutineContext = dispatcher,
                    )
            )
        val driver = TraceDriver(sink = sink, isGloballyEnabled = true)
        // Create the Tracer
        val tracer = driver.tracer
        // Warm up tracks
        tracer.trace(category = "category", name = "name") {}
        // Discount the preamble packets
        sink.packetCount = 0

        // Don't use context.use { ... } here given it will wait indefinitely because the
        // queue won't be empty unless we advance the test dispatcher.
        repeat(TRACE_PACKET_POOL_ARRAY_POOL_SIZE) {
            repeat(16) {
                tracer.trace(category = "category", name = "section") {} // 2 events per loop.
            }
        }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(message = "Expecting dropped packets") { sink.reportDroppedTracePacket }
        // We have 2 tracks (1 process track + 1 thread track)
        // The process track holds on to an additional allocation of the PooledTracePacketArray
        // greedily, and hence we need to discount one instance of `TRACE_PACKET_BUFFER_SIZE`
        val expectedPacketCount =
            (TRACE_PACKET_POOL_ARRAY_POOL_SIZE * TRACE_PACKET_BUFFER_SIZE) -
                TRACE_PACKET_BUFFER_SIZE
        assertEquals(
            expected = expectedPacketCount,
            actual = sink.packetCountOnDroppedTracePacket,
            message = "Unexpected number of packets",
        )
    }

    @Test
    internal fun validateDroppedPackets() {
        val dispatcher = StandardTestDispatcher()
        val output = ByteArrayOutputStream()
        val sink =
            TraceSink(
                sequenceId = 1,
                sinkProvider = { output.sink().buffer() },
                coroutineContext = dispatcher,
            )
        val driver = TraceDriver(sink = sink, isGloballyEnabled = true)
        // Create the Tracer
        val tracer = driver.tracer
        // Manually report a dropped trace packet
        sink.onDroppedTraceEvent()
        output.use {
            driver.use {
                tracer.trace(category = "category", name = "name") {
                    // Does nothing
                }
            }
            val bytes = output.toByteArray()
            val input = ByteArrayInputStream(bytes)
            input.use {
                val reader = ProtoReader(source = input.source().buffer())
                val trace = MutableTrace.ADAPTER.decode(reader)
                val packets = trace.packet
                // There has to be at-least one dropped trace packet.
                assertNotNull(packets.find { it.previous_packet_dropped == true })
            }
        }
    }

    @Test
    internal fun validateDroppedPackets_inMemoryRingBufferSink() {
        val sink = InMemoryRingBufferTraceSink(sequenceId = 1, capacityInBytes = 10 * 1024L)
        val driver = TraceDriver(sink = sink, isGloballyEnabled = true)
        val tracer = driver.tracer
        val output = ByteArrayOutputStream()
        driver.use {
            output.use {
                // Manually report a dropped trace packet
                sink.onDroppedTraceEvent()
                tracer.trace(category = "category", name = "name") {
                    // Does nothing
                }
                driver.flush()
                sink.flushTo(output.sink().buffer())
                val bytes = output.toByteArray()
                val input = ByteArrayInputStream(bytes)
                input.use {
                    val reader = ProtoReader(source = input.source().buffer())
                    val trace = MutableTrace.ADAPTER.decode(reader)
                    val packets = trace.packet
                    // There has to be at-least one dropped trace packet.
                    assertNotNull(packets.find { it.previous_packet_dropped == true })
                }
            }
        }
    }

    @Test
    internal fun testTrackEventsWithCallStackFrames() {
        driver.use {
            tracer.trace(
                category = "category",
                name = "section",
                metadataBlock = {
                    addCallStackEntry(name = "name", sourceFile = "sourceFile", lineNumber = 1)
                },
            ) {
                // Do nothing
            }
        }

        // 2 packets for track descriptors (process + thread)
        // 2 packets for begin and end section.
        // 2 packets for flush().
        assertEquals(6, sink.packets.size)
        assertNotNull(sink.packets.find { it.track_descriptor?.process?.process_name != null })
        assertNotNull(sink.packets.find { it.track_descriptor?.thread?.thread_name != null })
        sink.firstStartStopWithName("section") { start, _ ->
            // There should be only one category
            assertEquals(1, start.track_event!!.categories.size)
            assertEquals(1, start.track_event!!.callstack!!.frames.size)
            val frame = start.track_event!!.callstack!!.frames[0]
            assertEquals("name", frame.function_name)
            assertEquals("sourceFile", frame.source_file)
            assertEquals(1, frame.line_number)
        }
    }

    @Test
    internal fun testGloballyDisabledTracerWritesNoBytes() = runTest {
        val testSink = TestSink()
        TraceDriver(sink = testSink, isGloballyEnabled = false).use { driver ->
            val disabledTracer = driver.tracer

            disabledTracer.traceCoroutine("cat", "event") {
                // Do some work
                delay(50L.milliseconds)
            }

            driver.flush()

            assertTrue(testSink.packets.isEmpty(), "Sink should be empty when tracer is disabled")
        }
    }

    @Test
    internal fun testAllCategoriesDisabledTracerWritesOnePacket() = runTest {
        val testSink = TestSink()
        TraceDriver(sink = testSink, { false }).use { driver ->
            val disabledTracer = driver.tracer

            disabledTracer.traceCoroutine("cat", "event") {
                // Do some work
                delay(50L.milliseconds)
            }

            driver.flush()

            assertEquals(
                testSink.packets.size,
                1,
                "Sink should only contain one packet when all categories are disabled",
            )
        }
    }

    @Test
    internal fun testStubDriverTracerWritesNoBytes() = runTest {
        val testSink = TestSink()
        TraceDriver.getStubTraceDriver().use { driver ->
            val disabledTracer = driver.tracer

            disabledTracer.traceCoroutine("cat", "event") {
                // Do some work
                delay(50L.milliseconds)
            }

            driver.flush()

            assertTrue(testSink.packets.isEmpty(), "Sink should be empty when tracer is disabled")
        }
    }

    @Test
    internal fun manyTracksShouldNotCauseOutOfMemory() {
        driver.use {
            repeat(1000) {
                val id = it.toLong()
                driver.context.process.getOrCreateThreadTrack(
                    id = id,
                    kernelTaskId = id,
                    name = "Thread $it",
                )
            }
        }
    }

    @Test
    internal fun manyActiveTracksShouldNotCauseOutOfMemory() {
        val blackholeSink =
            TraceSink(
                sequenceId = 1,
                bufferedSink = blackholeSink().buffer(),
                coroutineContext = EmptyCoroutineContext,
            )
        TraceDriver(sink = blackholeSink, isGloballyEnabled = true).use { activeDriver ->
            val activeTracer = activeDriver.tracer
            // Actively emit trace events across hundreds of ThreadTracks and CounterTracks
            // to ensure per-Track ProtoPool allocation stays bounded (b/586597136).
            repeat(200) { i ->
                val id = (i + 1).toLong()
                val track =
                    activeDriver.context.process.getOrCreateThreadTrack(
                        id = id,
                        kernelTaskId = id,
                        name = "ActiveThread-$i",
                    )
                track
                    .instant(category = "category", name = "instant-$i", flowIds = emptyList())
                    .metadata
                    .dispatchToTraceSink()
            }
            repeat(50) { i ->
                activeTracer
                    .counter(category = "category", name = "Counter-$i")
                    .setValue(i.toLong())
            }
        }
    }

    @Test
    internal fun imperativeBeginEndShouldNotEmitPackets() {
        TraceDriver(sink = sink, isGloballyEnabled = false).use { driver ->
            driver.tracer.beginSection(
                category = "category",
                name = "name",
                token = null,
                metadataBlock = {},
            )
            driver.context.process.currentThreadTrack().endSection()
        }
        // The only packet we should see is one that we eagerly emit for the process track.
        assertEquals(1, sink.packets.size)
        // We should not find any track event packets.
        assertFails { sink.firstStartStopWithName("name") }
    }

    @Test
    internal fun testCategoryFilters() {
        // Start off with an empty sink.
        // The setup phase creates a process track that we don't want.
        sink.packets.clear()
        TraceDriver(sink = sink, isGloballyEnabled = true, isCategoryEnabled = { false }).use {
            driver ->
            driver.tracer.trace(
                category = "category",
                name = "name",
                token = null,
                metadataBlock = {},
            ) {
                // Does nothing.
            }
        }
        // The only packet we should see is one that we eagerly emit for the process track.
        // Importantly no flush packets.
        assertEquals(1, sink.packets.size)
        // We should not find any track event packets.
        assertFails { sink.firstStartStopWithName("name") }
    }

    @org.junit.Test(timeout = 5000)
    internal fun testSingleThreadedDispatcherDeadlock() {
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        try {
            runBlocking(dispatcher) {
                val output = ByteArrayOutputStream()
                val testSink =
                    TraceSink(
                        sequenceId = 1,
                        sinkProvider = { output.sink().buffer() },
                        coroutineContext = dispatcher,
                    )
                val driver = TraceDriver(sink = testSink, isGloballyEnabled = true)
                driver.use { driver.tracer.trace(category = "category", name = "name") {} }
            }
        } finally {
            executor.shutdown()
        }
    }

    @Test
    internal fun interleavedWithThreadHops() = runTest {
        driver.use {
            tracer.traceCoroutine(category = "category", name = "coroutine") {
                tracer.trace("category", "inner-1") {}
                withContext(Dispatchers.IO) {
                    tracer.trace("category", "nested-1") {
                        tracer.trace("category", "nested-1-1") {}
                    }
                }
                tracer.trace("category", "inner-2") {}
            }
        }
        // We are not using the outer coroutine track_uuid to make assertions.
        // This is because everytime the traceCoroutine block suspends and resumes, we emit
        // more slices, which make the tests somewhat harder to reason about.
        assertNotNull(sink.firstStartStopWithName("coroutine"))
        val firstInner = sink.firstStartStopWithName("inner-1")
        assertNotNull(firstInner)
        assertNotNull(sink.firstStartStopWithName("nested-1"))
        assertNotNull(sink.firstStartStopWithName("nested-1-1"))
        val secondInner = sink.firstStartStopWithName("inner-2")
        assertNotNull(secondInner)
        assertEquals(
            expected = firstInner.first.track_event?.track_uuid,
            actual = secondInner.first.track_event?.track_uuid,
        )
    }

    @Test
    internal fun testConcurrentTraceAndFlush() {
        val sink =
            TraceSink(
                sequenceId = 1,
                sinkProvider = { blackholeSink().buffer() },
                // Using an empty coroutine context intentionally to recreate the race condition
                coroutineContext = EmptyCoroutineContext,
            )
        val driver = TraceDriver(sink = sink, isGloballyEnabled = true)
        // Create the Tracer
        val tracer = driver.tracer
        val counter = tracer.counter("test", "counter")

        val iterations = 500
        val threads = mutableListOf<Thread>()
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())

        // Worker threads doing tracing and counter updates
        repeat(4) {
            threads += Thread {
                try {
                    repeat(iterations) { i ->
                        if (i > 0 && i % 5 == 0) {
                            driver.context.flush()
                        }
                        tracer.trace(category = "test", name = "section") {
                            counter.setValue(1L)
                        }
                    }
                } catch (throwable: Throwable) {
                    errors += throwable
                }
            }
        }

        threads.forEach { it.start() }
        threads.forEach {
            it.join(4.seconds.inWholeMilliseconds)
            if (it.isAlive) {
                errors += AssertionError("Thread $it did not finish within timeout.")
            }
        }
        assertEquals(emptyList(), errors)
        driver.close()
    }

    @Test
    internal fun testWireSerializerLargeEventsThenPlainEventDoesNotLeak() {
        val dispatcher = StandardTestDispatcher()
        val output = ByteArrayOutputStream()
        val sink =
            TraceSink(
                sequenceId = 1,
                sinkProvider = { output.sink().buffer() },
                coroutineContext = dispatcher,
            )
        val driver =
            TraceDriver(
                sink = sink,
                isGloballyEnabled = true,
                attributes = {
                    // Exceed ATTRIBUTES_INITIAL_BLOCK_COUNT * 8 = 8
                    repeat(36) { addAttribute(name = "attr-$it", value = it.toLong()) }
                },
            )
        val tracer = driver.tracer
        output.use {
            driver.use {
                tracer.trace(
                    category = "cat-primary",
                    name = "large-event",
                    metadataBlock = {
                        // Exceed CATEGORIES_INITIAL_BLOCK_COUNT * 8 = 8
                        repeat(20) { addCategory(name = "cat-extra-$it") }
                        // Exceed METADATA_ENTRIES_INITIAL_BLOCK_COUNT * 8 = 8
                        repeat(36) { addMetadataEntry(name = "meta-$it", value = it.toLong()) }
                        // Exceed FRAMES_INITIAL_BLOCK_COUNT * 8 = 32
                        repeat(68) {
                            addCallStackEntry(
                                name = "fn-$it",
                                sourceFile = "File$it.kt",
                                lineNumber = it,
                            )
                        }
                    },
                ) {}

                // Subsequent plain event should see zero leaked categories, annotations, frames,
                // or attributes from the prior packets.
                tracer.trace(category = "cat-plain", name = "plain-event") {}
            }

            val bytes = output.toByteArray()
            val input = ByteArrayInputStream(bytes)
            input.use {
                val reader = ProtoReader(source = input.source().buffer())
                val trace = MutableTrace.ADAPTER.decode(reader)
                val packets = trace.packet

                val attrPacket = packets.firstOrNull { it.trace_attributes != null }
                assertNotNull(attrPacket)
                val attrs = attrPacket.trace_attributes!!.attribute
                assertEquals(36, attrs.size)
                assertEquals("attr-0", attrs[0].key)
                assertEquals(0L, attrs[0].long_value)
                assertEquals("attr-35", attrs[35].key)
                assertEquals(35L, attrs[35].long_value)

                val largeStart = packets.firstOrNull {
                    it.track_event?.name == "large-event" &&
                        it.track_event?.type == MutableTrackEvent.Type.TYPE_SLICE_BEGIN
                }
                assertNotNull(largeStart)
                val largeEvent = largeStart.track_event!!
                assertEquals(
                    expected = listOf("cat-primary") + List(20) { "cat-extra-$it" },
                    actual = largeEvent.categories,
                )
                assertEquals(36, largeEvent.debug_annotations.size)
                assertEquals("meta-0", largeEvent.debug_annotations[0].name)
                assertEquals(0L, largeEvent.debug_annotations[0].int_value)
                assertEquals("meta-35", largeEvent.debug_annotations[35].name)
                assertEquals(35L, largeEvent.debug_annotations[35].int_value)
                val frames = largeEvent.callstack?.frames
                assertNotNull(frames)
                assertEquals(68, frames.size)
                assertEquals("fn-0", frames[0].function_name)
                assertEquals("fn-67", frames[67].function_name)

                val plainStart = packets.firstOrNull {
                    it.track_event?.name == "plain-event" &&
                        it.track_event?.type == MutableTrackEvent.Type.TYPE_SLICE_BEGIN
                }
                assertNotNull(plainStart)
                assertEquals(null, plainStart.trace_attributes)
                val plainEvent = plainStart.track_event!!
                assertEquals(listOf("cat-plain"), plainEvent.categories)
                assertTrue(plainEvent.debug_annotations.isEmpty())
                assertEquals(null, plainEvent.callstack)
            }
        }
    }
}
