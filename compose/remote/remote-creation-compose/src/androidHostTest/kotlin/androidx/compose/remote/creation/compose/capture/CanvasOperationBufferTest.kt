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

package androidx.compose.remote.creation.compose.capture

import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.state.MutableRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.cacheKey
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.document.MaybeVariableFloat
import androidx.compose.remote.document.RemoteDocumentWriter
import androidx.compose.remote.document.mvf
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CanvasOperationBufferTest {

    private fun createCreationState(
        platform: RcPlatformServices = RcPlatformServices.None
    ): RemoteComposeCaptureState =
        createTestCreationState(width = 100, height = 100, platform = platform)

    @Test(timeout = 5000)
    fun testPropagateSpanWithDeepDAG() {
        val v = MutableRemoteFloat(1f)
        var x: RemoteFloat = v
        for (i in 0 until 30) { // 2^30 is 1B, should timeout if complexity is bad.
            x = x + x
        }

        val buffer = CanvasOperationBuffer()
        val op1 = buffer.recordRenderingOp(CanvasOp.Draw {})
        val op2 = buffer.recordRenderingOp(CanvasOp.Draw {})
        buffer.addRoots(op1, x)
        buffer.addRoots(op2, x)

        val platform = RcPlatformServices.None
        val creationState = createCreationState(platform)

        try {
            buffer.flush(creationState)
        } catch (e: Exception) {
            // If it fails with some other error, we want to know, but we mainly care about
            // timeout/recursion
            throw e
        }
    }

    @Test
    fun testParentChildSpanRenderingDependencyOrderPreserved() {
        val buffer = CanvasOperationBuffer()
        val op1 = buffer.recordRenderingOp(CanvasOp.Draw {}) // Parent op 1

        // Simulate recordInChildSpan behavior
        val childSpan = buffer.insertPoint.createChildSpan()
        val prevInsertPoint = buffer.insertPoint
        val prevLastOp = buffer.lastRenderingOp
        buffer.insertPoint = childSpan
        val childOp = buffer.recordRenderingOp(CanvasOp.Draw {})
        buffer.insertPoint = prevInsertPoint
        buffer.lastRenderingOp = prevLastOp

        val op2 = buffer.recordRenderingOp(CanvasOp.Draw {}) // Parent op 2

        // Verify intra-span dependency edges are strictly preserved
        assertThat(childOp.deps).containsExactly(op1)
        assertThat(op2.deps).containsExactly(op1)

        val platform = RcPlatformServices.None
        val creationState = createCreationState(platform)
        buffer.flush(creationState)
    }

    @Test
    fun testConditionalSpanSaveScopeElisionPreservation() {
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        buffer.save()
        buffer.recordRenderingOp(CanvasOp.Transform(PendingOp.Translate(50f.rf, 50f.rf)))

        val condition = RemoteBoolean(true)
        val childSpan = buffer.recordInChildSpan {
            buffer.recordRenderingOp(CanvasOp.Draw {})
        }
        buffer.recordRenderingOp(CanvasOp.DrawConditionally(condition, childSpan) { _, _ -> })
        buffer.restore()

        // Manually invoke the optimizations (including elision pass) before flush clears the tree
        buffer.optimizeSpan(buffer.spanTreeRoot)
        val serializedTreeAfterOptimization = buffer.toString()
        // Verify enclosing Save/Translate is preserved across elision on the root span around
        // conditional block
        assertThat(serializedTreeAfterOptimization)
            .isEqualTo(
                "Span(depth=0, ops=[SaveRestore(children=[Transform(Translate), DrawConditionally(true)])], child=Span(depth=1, ops=[Draw]))"
            )

        val creationState = createCreationState()
        buffer.flush(creationState)
        assertThat(buffer.toString()).isEqualTo("CanvasOperationBuffer(empty)")
    }

    @Test
    fun testSaveGetRootSaveNode() {
        val root = CanvasOp.SaveRestore(parent = null)
        val child1 = CanvasOp.SaveRestore(parent = root)
        val child2 = CanvasOp.SaveRestore(parent = child1)

        assertThat(root.getRootSaveNode()).isSameInstanceAs(root)
        assertThat(child1.getRootSaveNode()).isSameInstanceAs(root)
        assertThat(child2.getRootSaveNode()).isSameInstanceAs(root)
    }

    @Test
    fun testCanvasOpToStringOverrides() {
        val draw = CanvasOp.Draw {}
        val clip = CanvasOp.Clip {}
        val transformTranslate = CanvasOp.Transform(PendingOp.Translate(0f.rf, 0f.rf))
        val transformRotate = CanvasOp.Transform(PendingOp.Rotate(0f.rf, null, null))
        val saveRestore = CanvasOp.SaveRestore()

        assertThat(draw.toString()).isEqualTo("Draw")
        assertThat(clip.toString()).isEqualTo("Clip")
        assertThat(transformTranslate.toString()).isEqualTo("Transform(Translate)")
        assertThat(transformRotate.toString()).isEqualTo("Transform(Rotate)")
        assertThat(saveRestore.toString()).isEqualTo("SaveRestore(children=[])")
    }

    @Test
    fun testPendingOpSkewWithVariables() {
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        val sx = RemoteFloat(0.5f)
        val sy = RemoteFloat(0.2f)
        val op = buffer.recordRenderingOp(CanvasOp.Transform(PendingOp.Skew(sx, sy)))
        buffer.addRoots(op, sx, sy)
        buffer.recordRenderingOp(CanvasOp.Draw {})

        // Verify buffer string before flush shows Skew transform
        assertThat(buffer.toString()).contains("Transform(Skew)")
    }

    /**
     * Tests that variable IDs generated for hoisted common sub-expressions are deterministic and
     * strictly preserve the order in which expressions were recorded.
     *
     * How this detects non-determinism: If ID generation depended on non-deterministic factors
     * (such as object hash codes, memory addresses, or collection bucket layouts), the relative ID
     * ordering between two independent expressions would be dictated by those factors rather than
     * recording order. By evaluating the buffer under two inverted recording orders:
     * 1. Recording (exp1, exp2) asserts id(exp1) < id(exp2)
     * 2. Recording (exp2, exp1) asserts id(exp2) < id(exp1) any ordering mechanism driven by key
     *    hashes or unordered collections would produce a fixed or non-deterministic order that
     *    fails one of the two assertions.
     */
    @Test
    fun testCommonSubExpressionEliminationDeterministicOrder() {
        val v1 = MutableRemoteFloat(1f)
        val v2 = MutableRemoteFloat(2f)
        val v3 = MutableRemoteFloat(3f)
        val v4 = MutableRemoteFloat(4f)

        val exp1 = v1 + v2
        val exp2 = v3 + v4

        // Case 1: Record exp1 before exp2 -> exp1 must receive a lower variable ID
        run {
            val buffer = CanvasOperationBuffer()
            val creationState = createCreationState()

            val op1 = buffer.recordRenderingOp(CanvasOp.Draw {})
            buffer.addRoots(op1, exp1, exp2)
            val op2 = buffer.recordRenderingOp(CanvasOp.Draw {})
            buffer.addRoots(op2, exp1, exp2)

            buffer.flush(creationState)

            val id1 = creationState.remoteVariableToId.getOrDefault(exp1.cacheKey, -1)
            val id2 = creationState.remoteVariableToId.getOrDefault(exp2.cacheKey, -1)

            assertThat(id1).isNotEqualTo(-1)
            assertThat(id2).isNotEqualTo(-1)
            assertThat(id1).isLessThan(id2)
        }

        // Case 2: Record exp2 before exp1 -> exp2 must receive a lower variable ID
        run {
            val buffer = CanvasOperationBuffer()
            val creationState = createCreationState()

            val op1 = buffer.recordRenderingOp(CanvasOp.Draw {})
            buffer.addRoots(op1, exp2, exp1)
            val op2 = buffer.recordRenderingOp(CanvasOp.Draw {})
            buffer.addRoots(op2, exp2, exp1)

            buffer.flush(creationState)

            val id1 = creationState.remoteVariableToId.getOrDefault(exp1.cacheKey, -1)
            val id2 = creationState.remoteVariableToId.getOrDefault(exp2.cacheKey, -1)

            assertThat(id1).isNotEqualTo(-1)
            assertThat(id2).isNotEqualTo(-1)
            assertThat(id2).isLessThan(id1)
        }
    }

    private class RecordingDocumentWriter(
        private val delegate: RemoteDocumentWriter =
            RemoteComposeWriterAdapter(
                RemoteComposeWriterAndroid(100, 100, "", RcPlatformServices.None)
            )
    ) : RemoteDocumentWriter by delegate {
        val events = mutableListOf<String>()

        override fun save() {
            events.add("save")
            delegate.save()
        }

        override fun restore() {
            events.add("restore")
            delegate.restore()
        }

        override fun translate(dx: MaybeVariableFloat, dy: MaybeVariableFloat) {
            events.add("translate(${dx.floatValue},${dy.floatValue})")
            delegate.translate(dx, dy)
        }

        override fun drawRect(
            left: MaybeVariableFloat,
            top: MaybeVariableFloat,
            right: MaybeVariableFloat,
            bottom: MaybeVariableFloat,
        ) {
            events.add("drawRect")
            delegate.drawRect(left, top, right, bottom)
        }
    }

    private fun createRecordingState(writer: RecordingDocumentWriter): RemoteComposeCaptureState =
        RemoteComposeCaptureState(
            creationDisplayInfo = RemoteCreationDisplayInfo(100, 100, 160, 1.0f),
            profile = RcPlatformProfiles.ANDROIDX,
            writer = writer,
        )

    @Test
    fun restoreOrEmit_atZeroSaveCount_emitsRawRestore() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        assertThat(buffer.saveCount).isEqualTo(0)
        buffer.restoreOrEmit()
        assertThat(buffer.saveCount).isEqualTo(0)

        buffer.flush(creationState)
        assertThat(writer.events).containsExactly("restore").inOrder()
    }

    @Test
    fun restoreOrEmit_withOpenSave_closesScopeWithoutRawRestore() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        buffer.save()
        assertThat(buffer.saveCount).isEqualTo(1)
        buffer.restoreOrEmit()
        assertThat(buffer.saveCount).isEqualTo(0)

        // Empty save/restore block is discarded by optimizer.
        buffer.flush(creationState)
        assertThat(writer.events).isEmpty()
    }

    private fun recordTranslatedDrawRect(buffer: CanvasOperationBuffer, dx: Float) {
        buffer.recordRenderingOp(CanvasOp.Transform(PendingOp.Translate(dx.rf, 0f.rf)))
        buffer.recordRenderingOp(CanvasOp.Draw { it.drawRect(0f.mvf, 0f.mvf, 10f.mvf, 10f.mvf) })
    }

    @Test
    fun flush_default_elidesClosedTrailingSaveScope() {
        val writer = RecordingDocumentWriter()
        val buffer = CanvasOperationBuffer(enableOptimizations = true)
        buffer.save()
        recordTranslatedDrawRect(buffer, dx = 10f)
        buffer.restore()

        buffer.flush(createRecordingState(writer))

        assertThat(writer.events).containsExactly("translate(10.0,0.0)", "drawRect").inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestore_keepsClosedTrailingSaveScope() {
        val writer = RecordingDocumentWriter()
        val buffer = CanvasOperationBuffer(enableOptimizations = true)
        buffer.save()
        recordTranslatedDrawRect(buffer, dx = 10f)
        buffer.restore()

        buffer.flush(createRecordingState(writer), preserveTrailingSaveRestore = true)

        assertThat(writer.events)
            .containsExactly("save", "translate(10.0,0.0)", "drawRect", "restore")
            .inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestore_unwrapsNestedOpenSaveChain() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        // Open outer save, closed inner save, open inner save.
        buffer.save()
        buffer.recordRenderingOp(CanvasOp.Transform(PendingOp.Translate(10f.rf, 0f.rf)))
        buffer.save()
        recordTranslatedDrawRect(buffer, dx = 5f)
        buffer.restore()
        buffer.save()
        buffer.recordRenderingOp(CanvasOp.Transform(PendingOp.Translate(20f.rf, 0f.rf)))

        buffer.flush(creationState, preserveTrailingSaveRestore = true)

        assertThat(buffer.saveCount).isEqualTo(2)
        assertThat(buffer.initialSpanSaveCount).isEqualTo(2)
        assertThat(buffer.currentSaveRestoreNode).isNull()
        assertThat(writer.events)
            .containsExactly(
                "save",
                "translate(10.0,0.0)",
                "save",
                "translate(5.0,0.0)",
                "drawRect",
                "restore",
                "save",
                "translate(20.0,0.0)",
            )
            .inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestore_allowsDeferredRestoreAcrossFlushBoundary() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        buffer.save()
        buffer.save()
        buffer.flush(creationState, preserveTrailingSaveRestore = true)
        writer.events.clear()

        // Deferred drawing + restores across the flush boundary.
        buffer.recordRenderingOp(CanvasOp.Draw { it.drawRect(0f.mvf, 0f.mvf, 5f.mvf, 5f.mvf) })
        buffer.restoreOrEmit()
        assertThat(buffer.saveCount).isEqualTo(1)
        assertThat(buffer.initialSpanSaveCount).isEqualTo(1)
        buffer.restoreOrEmit()
        assertThat(buffer.saveCount).isEqualTo(0)
        assertThat(buffer.initialSpanSaveCount).isEqualTo(0)

        // Subsequent save/restore after returning to depth 0 uses normal SaveRestore nodes.
        buffer.save()
        buffer.restoreOrEmit()

        buffer.flush(creationState, preserveTrailingSaveRestore = true)
        assertThat(writer.events).containsExactly("drawRect", "restore", "restore").inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestore_openSaveEndingWithClosedSavePreservesInnerRestore() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        buffer.save()
        buffer.save()
        buffer.recordRenderingOp(CanvasOp.Transform(PendingOp.Translate(5f.rf, 0f.rf)))
        buffer.recordRenderingOp(CanvasOp.Draw { it.drawRect(0f.mvf, 0f.mvf, 10f.mvf, 10f.mvf) })
        buffer.restore()

        buffer.flush(creationState, preserveTrailingSaveRestore = true)
        assertThat(buffer.saveCount).isEqualTo(1)
        assertThat(writer.events)
            .containsExactly("save", "save", "translate(5.0,0.0)", "drawRect", "restore")
            .inOrder()
    }

    @Test
    fun unwrapOpenSaveRestoreChain_whenNoOpenSave_isNoOp() {
        val buffer = CanvasOperationBuffer(enableOptimizations = true)
        buffer.recordRenderingOp(CanvasOp.Draw {})
        buffer.unwrapOpenSaveRestoreChain()
        assertThat(buffer.currentSaveRestoreNode).isNull()
        assertThat(buffer.spanTreeRoot.operations).hasSize(1)
    }

    @Test
    fun flush_preserveTrailingSaveRestore_hoistsCommonSubexpressionsInsideOpenSave() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        val v1 = MutableRemoteFloat(1f)
        val v2 = MutableRemoteFloat(2f)
        val sharedExpr = v1 + v2

        buffer.save()
        val op1 =
            buffer.recordRenderingOp(
                CanvasOp.Draw { it.drawRect(0f.mvf, 0f.mvf, 10f.mvf, 10f.mvf) }
            )
        buffer.addRoots(op1, sharedExpr)
        val op2 =
            buffer.recordRenderingOp(
                CanvasOp.Draw { it.drawRect(0f.mvf, 0f.mvf, 20f.mvf, 20f.mvf) }
            )
        buffer.addRoots(op2, sharedExpr)

        buffer.flush(creationState, preserveTrailingSaveRestore = true)

        assertThat(creationState.remoteVariableToId.getOrDefault(sharedExpr.cacheKey, -1))
            .isNotEqualTo(-1)
        assertThat(writer.events).containsExactly("save", "drawRect", "drawRect").inOrder()
    }

    @Test
    fun restoreOrEmit_insideChildSpan_doesNotClobberInitialSpanSaveCount() {
        for (enableOptimizations in listOf(false, true)) {
            val writer = RecordingDocumentWriter()
            val creationState = createRecordingState(writer)
            val buffer = CanvasOperationBuffer(enableOptimizations = enableOptimizations)

            buffer.save()
            buffer.recordRenderingOp(CanvasOp.Transform(PendingOp.Translate(10f.rf, 0f.rf)))
            val childSpan = buffer.recordInChildSpan {
                buffer.restoreOrEmit()
                buffer.save()
            }
            buffer.recordRenderingOp(
                CanvasOp.DrawConditionally(RemoteBoolean(true), childSpan) { w, cs ->
                    childSpan.record(w, cs)
                }
            )
            buffer.restore()
            buffer.recordRenderingOp(
                CanvasOp.Draw { it.drawRect(0f.mvf, 0f.mvf, 10f.mvf, 10f.mvf) }
            )

            buffer.flush(creationState)
            assertThat(writer.events)
                .containsExactly(
                    "save",
                    "translate(10.0,0.0)",
                    "restore",
                    "save",
                    "restore",
                    "drawRect",
                )
                .inOrder()
        }
    }

    @Test
    fun restore_afterPreserveTrailingFlush_decrementsInitialSpanSaveCount() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        buffer.save()
        buffer.save()
        buffer.flush(creationState, preserveTrailingSaveRestore = true)
        assertThat(buffer.saveCount).isEqualTo(2)
        assertThat(buffer.initialSpanSaveCount).isEqualTo(2)

        writer.events.clear()
        buffer.restore()

        assertThat(buffer.saveCount).isEqualTo(1)
        assertThat(buffer.initialSpanSaveCount).isEqualTo(1)
        buffer.flush(creationState, preserveTrailingSaveRestore = true)
        assertThat(writer.events).containsExactly("restore").inOrder()
    }

    @Test
    fun restoreToCount_afterPreserveTrailingFlush_clampsInitialSpanSaveCountAndReenablesElision() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        buffer.save()
        buffer.save()
        buffer.flush(creationState, preserveTrailingSaveRestore = true)
        writer.events.clear()

        buffer.restoreToCount(0)
        assertThat(buffer.saveCount).isEqualTo(0)
        assertThat(buffer.initialSpanSaveCount).isEqualTo(0)

        // Subsequent empty save/restore at depth 0 must use normal SaveRestore nodes and be
        // elided rather than emitting raw save/restore.
        buffer.save()
        buffer.restore()

        buffer.flush(creationState, preserveTrailingSaveRestore = true)
        assertThat(writer.events).containsExactly("restore", "restore").inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestore_withOptimizationsDisabled_unwrapsWithoutClosingRestore() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = false)

        buffer.save()
        recordTranslatedDrawRect(buffer, dx = 10f)

        buffer.flush(creationState, preserveTrailingSaveRestore = true)

        assertThat(buffer.saveCount).isEqualTo(1)
        assertThat(buffer.initialSpanSaveCount).isEqualTo(1)
        assertThat(writer.events)
            .containsExactly("save", "translate(10.0,0.0)", "drawRect")
            .inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestore_preservesTrailingTransformAfterClosedSave() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        buffer.save()
        recordTranslatedDrawRect(buffer, dx = 5f)
        buffer.restore()
        buffer.recordRenderingOp(CanvasOp.Transform(PendingOp.Translate(20f.rf, 0f.rf)))

        buffer.flush(creationState, preserveTrailingSaveRestore = true)

        assertThat(writer.events)
            .containsExactly(
                "save",
                "translate(5.0,0.0)",
                "drawRect",
                "restore",
                "translate(20.0,0.0)",
            )
            .inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestore_supportsConsecutiveMidScopeFlushes() {
        val writer = RecordingDocumentWriter()
        val creationState = createRecordingState(writer)
        val buffer = CanvasOperationBuffer(enableOptimizations = true)

        buffer.save()
        buffer.recordRenderingOp(CanvasOp.Transform(PendingOp.Translate(3f.rf, 0f.rf)))
        buffer.flush(creationState, preserveTrailingSaveRestore = true)
        assertThat(buffer.saveCount).isEqualTo(1)
        assertThat(writer.events).containsExactly("save", "translate(3.0,0.0)").inOrder()

        writer.events.clear()
        buffer.recordRenderingOp(CanvasOp.Draw { it.drawRect(0f.mvf, 0f.mvf, 4f.mvf, 4f.mvf) })
        buffer.restoreOrEmit()
        buffer.flush(creationState, preserveTrailingSaveRestore = true)
        assertThat(buffer.saveCount).isEqualTo(0)
        assertThat(buffer.initialSpanSaveCount).isEqualTo(0)
        assertThat(writer.events).containsExactly("drawRect", "restore").inOrder()
    }
}
