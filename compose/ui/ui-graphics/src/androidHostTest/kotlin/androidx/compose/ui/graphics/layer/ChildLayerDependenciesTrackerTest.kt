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

package androidx.compose.ui.graphics.layer

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Outline
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ChildLayerDependenciesTrackerTest {

    @Test
    fun singleDependencyRemoved_isReportedOnceAndNotRepeated() {
        val tracker = ChildLayerDependenciesTracker()
        val child = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(child))
        }
        assertTrue(removed.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertEquals(listOf(child), removed)

        removed.clear()
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertTrue(removed.isEmpty())
    }

    @Test
    fun singleDependencyReplaced_removesOldOnceAndKeepsNew() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
        }
        assertTrue(removed.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(second))
        }
        assertEquals(listOf(first), removed)

        removed.clear()
        tracker.removeDependencies { removed.add(it) }
        assertEquals(listOf(second), removed)
    }

    @Test
    fun duplicateDependencyAddedInSameTracking_isReportedNewOnlyOnce() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
            assertFalse(tracker.onDependencyAdded(first))
            assertTrue(tracker.onDependencyAdded(second))
            assertFalse(tracker.onDependencyAdded(second))
            assertFalse(tracker.onDependencyAdded(first))
        }
        assertTrue(removed.isEmpty())

        val active = mutableListOf<GraphicsLayer>()
        tracker.removeDependencies { active.add(it) }
        assertEquals(setOf(first, second), active.toSet())
        assertEquals(2, active.size)
    }

    @Test
    fun duplicateDependencyAcrossRecordings_isNotReportedNew() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
        }
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertFalse(tracker.onDependencyAdded(first))
            assertFalse(tracker.onDependencyAdded(first))
        }
        assertTrue(removed.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertFalse(tracker.onDependencyAdded(first))
            assertTrue(tracker.onDependencyAdded(second))
        }
        assertTrue(removed.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertFalse(tracker.onDependencyAdded(first))
            assertFalse(tracker.onDependencyAdded(first))
            assertFalse(tracker.onDependencyAdded(second))
            assertFalse(tracker.onDependencyAdded(second))
        }
        assertTrue(removed.isEmpty())

        val active = mutableListOf<GraphicsLayer>()
        tracker.removeDependencies { active.add(it) }
        assertEquals(setOf(first, second), active.toSet())
        assertEquals(2, active.size)
    }

    @Test
    fun exceptionDuringTracking_removesUnreachedOldDependenciesAndResetsTrackingState() {
        class TrackingFailure : RuntimeException()

        val tracker = ChildLayerDependenciesTracker()
        val single = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(single))
        }
        val singleThrow = runCatching {
            tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
                throw TrackingFailure()
            }
        }
        assertTrue(singleThrow.exceptionOrNull() is TrackingFailure)
        assertEquals(listOf(single), removed)

        removed.clear()
        val first = newStubLayer()
        val second = newStubLayer()
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            tracker.onDependencyAdded(first)
            tracker.onDependencyAdded(second)
        }
        val setThrow = runCatching {
            tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
                assertFalse(tracker.onDependencyAdded(first))
                throw TrackingFailure()
            }
        }
        assertTrue(setThrow.exceptionOrNull() is TrackingFailure)
        assertEquals(listOf(second), removed)

        removed.clear()
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertEquals(listOf(first), removed)

        removed.clear()
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertTrue(removed.isEmpty())
    }

    @Test
    fun exceptionInOnDependencyRemoved_clearsOldDependencies() {
        class RemovalFailure : RuntimeException()

        val tracker = ChildLayerDependenciesTracker()
        val single = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            tracker.onDependencyAdded(single)
        }
        val singleThrow = runCatching {
            tracker.withTracking(onDependencyRemoved = { throw RemovalFailure() }) {}
        }
        assertTrue(singleThrow.exceptionOrNull() is RemovalFailure)

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertTrue(removed.isEmpty())

        val first = newStubLayer()
        val second = newStubLayer()
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            tracker.onDependencyAdded(first)
            tracker.onDependencyAdded(second)
        }
        val setThrow = runCatching {
            tracker.withTracking(onDependencyRemoved = { throw RemovalFailure() }) {}
        }
        assertTrue(setThrow.exceptionOrNull() is RemovalFailure)

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertTrue(removed.isEmpty())
    }

    @Test
    fun reentrantWithTracking_throwsAndPreservesOuterTracking() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
        }
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            val nested = runCatching {
                tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
            }
            assertTrue(nested.exceptionOrNull() is IllegalArgumentException)
            assertTrue(tracker.onDependencyAdded(second))
        }
        assertEquals(listOf(first), removed)

        removed.clear()
        tracker.removeDependencies { removed.add(it) }
        assertEquals(listOf(second), removed)
    }

    @Test
    fun exceptionInRemoveDependencies_clearsRemainingState() {
        class RemovalFailure : RuntimeException()

        val tracker = ChildLayerDependenciesTracker()
        val single = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            tracker.onDependencyAdded(single)
        }
        val singleThrow = runCatching {
            tracker.removeDependencies { throw RemovalFailure() }
        }
        assertTrue(singleThrow.exceptionOrNull() is RemovalFailure)

        tracker.removeDependencies { removed.add(it) }
        assertTrue(removed.isEmpty())

        val first = newStubLayer()
        val second = newStubLayer()
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            tracker.onDependencyAdded(first)
            tracker.onDependencyAdded(second)
        }
        val setThrow = runCatching {
            tracker.removeDependencies { throw RemovalFailure() }
        }
        assertTrue(setThrow.exceptionOrNull() is RemovalFailure)

        tracker.removeDependencies { removed.add(it) }
        assertTrue(removed.isEmpty())
    }

    @Test
    fun singleDependencyPromotedToSetWithOldAddedSecond_doesNotReportOldRemoved() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
        }
        assertTrue(removed.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(second))
            assertFalse(tracker.onDependencyAdded(first))
        }
        assertTrue(removed.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertEquals(setOf(first, second), removed.toSet())
        assertEquals(2, removed.size)

        removed.clear()
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertTrue(removed.isEmpty())
    }

    @Test
    fun setModeClearedAcrossEmptyRecordings_reportsReaddedDependencyAsNew() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
            assertTrue(tracker.onDependencyAdded(second))
        }
        assertTrue(removed.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertEquals(setOf(first, second), removed.toSet())
        assertEquals(2, removed.size)

        removed.clear()
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {}
        assertTrue(removed.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
        }
        assertTrue(removed.isEmpty())

        val active = mutableListOf<GraphicsLayer>()
        tracker.removeDependencies { active.add(it) }
        assertEquals(listOf(first), active)
    }

    @Test
    fun reentrantRemoveDependencies_removesEachDependencyOnceAndPreservesReuse() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val third = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()

        // Populate set mode and swap once so both dependenciesSet and oldDependenciesSet are
        // allocated before removeDependencies is called.
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
            assertTrue(tracker.onDependencyAdded(second))
        }
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertFalse(tracker.onDependencyAdded(first))
            assertFalse(tracker.onDependencyAdded(second))
        }
        assertTrue(removed.isEmpty())

        tracker.removeDependencies { layer ->
            removed.add(layer)
            tracker.removeDependencies { removed.add(it) }
        }
        assertEquals(setOf(first, second), removed.toSet())
        assertEquals(2, removed.size)

        removed.clear()
        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(third))
        }
        assertTrue(removed.isEmpty())

        val active = mutableListOf<GraphicsLayer>()
        tracker.removeDependencies { active.add(it) }
        assertEquals(listOf(third), active)
    }

    @Test
    fun reentrantWithTrackingFromOnDependencyRemoved_leavesCleanState() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val third = newStubLayer()
        val fourth = newStubLayer()
        val removed = mutableListOf<GraphicsLayer>()
        val nestedRemoved = mutableListOf<GraphicsLayer>()
        var reentered = false

        tracker.withTracking(onDependencyRemoved = { removed.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
            assertTrue(tracker.onDependencyAdded(second))
        }

        tracker.withTracking(
            onDependencyRemoved = { layer ->
                removed.add(layer)
                if (!reentered) {
                    reentered = true
                    tracker.withTracking(onDependencyRemoved = { nestedRemoved.add(it) }) {
                        assertFalse(tracker.onDependencyAdded(third))
                        assertTrue(tracker.onDependencyAdded(fourth))
                    }
                }
            }
        ) {
            assertTrue(tracker.onDependencyAdded(third))
        }

        assertEquals(setOf(first, second), removed.toSet())
        assertEquals(2, removed.size)
        assertTrue(nestedRemoved.isEmpty())

        val active = mutableListOf<GraphicsLayer>()
        tracker.removeDependencies { active.add(it) }
        assertEquals(setOf(third, fourth), active.toSet())
        assertEquals(2, active.size)
    }

    @Test
    fun removeDependenciesDuringWithTracking_preservesOldDependenciesCleanup() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val third = newStubLayer()
        val removedByTracking = mutableListOf<GraphicsLayer>()
        val removedDirectly = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
            assertTrue(tracker.onDependencyAdded(second))
        }
        assertTrue(removedByTracking.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertTrue(tracker.onDependencyAdded(third))
            tracker.removeDependencies { removedDirectly.add(it) }
        }

        assertEquals(listOf(third), removedDirectly)
        assertEquals(setOf(first, second), removedByTracking.toSet())
        assertEquals(2, removedByTracking.size)

        removedByTracking.clear()
        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {}
        assertTrue(removedByTracking.isEmpty())

        removedDirectly.clear()
        tracker.removeDependencies { removedDirectly.add(it) }
        assertTrue(removedDirectly.isEmpty())
    }

    @Test
    fun reentrantWithTrackingFromRemoveDependencies_singleChildTrackedCleanly() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val third = newStubLayer()
        val removedDirectly = mutableListOf<GraphicsLayer>()
        val removedByTracking = mutableListOf<GraphicsLayer>()
        var reentered = false

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
            assertTrue(tracker.onDependencyAdded(second))
        }
        assertTrue(removedByTracking.isEmpty())

        tracker.removeDependencies { layer ->
            removedDirectly.add(layer)
            if (!reentered) {
                reentered = true
                tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
                    assertTrue(tracker.onDependencyAdded(third))
                }
            }
        }

        assertEquals(setOf(first, second), removedDirectly.toSet())
        assertEquals(2, removedDirectly.size)
        assertTrue(removedByTracking.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertFalse(tracker.onDependencyAdded(third))
        }
        assertTrue(removedByTracking.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {}
        assertEquals(listOf(third), removedByTracking)

        removedByTracking.clear()
        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {}
        assertTrue(removedByTracking.isEmpty())
    }

    @Test
    fun removeDependenciesDuringWithTracking_readdingLastOldSetElement_clearsEmptyOldSet() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val removedByTracking = mutableListOf<GraphicsLayer>()
        val removedDirectly = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
            assertTrue(tracker.onDependencyAdded(second))
        }
        assertTrue(removedByTracking.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertFalse(tracker.onDependencyAdded(first))
            tracker.removeDependencies { layer ->
                removedDirectly.add(layer)
                assertFalse(tracker.onDependencyAdded(second))
            }
        }
        assertEquals(listOf(first), removedDirectly)
        assertTrue(removedByTracking.isEmpty())

        // If the empty oldDependenciesSet was left behind with dependency == second,
        // the next recording would treat second as new and also report it removed.
        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertFalse(tracker.onDependencyAdded(second))
        }
        assertTrue(removedByTracking.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {}
        assertEquals(listOf(second), removedByTracking)
    }

    @Test
    fun reentrantWithTrackingFromSingleDependencyRemove_preservesNewlyAddedSet() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val third = newStubLayer()
        val removedDirectly = mutableListOf<GraphicsLayer>()
        val removedByTracking = mutableListOf<GraphicsLayer>()

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
        }
        assertTrue(removedByTracking.isEmpty())

        tracker.removeDependencies { layer ->
            removedDirectly.add(layer)
            tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
                assertTrue(tracker.onDependencyAdded(second))
                assertTrue(tracker.onDependencyAdded(third))
            }
        }
        assertEquals(listOf(first), removedDirectly)
        assertTrue(removedByTracking.isEmpty())

        val active = mutableListOf<GraphicsLayer>()
        tracker.removeDependencies { active.add(it) }
        assertEquals(setOf(second, third), active.toSet())
        assertEquals(2, active.size)
    }

    @Test
    fun removeDependenciesDuringWithTracking_fromSingleOldDependency_doesNotShadowOldDependency() {
        val tracker = ChildLayerDependenciesTracker()
        val first = newStubLayer()
        val second = newStubLayer()
        val third = newStubLayer()
        val fourth = newStubLayer()
        val fifth = newStubLayer()
        val removedDirectly = mutableListOf<GraphicsLayer>()
        val removedByTracking = mutableListOf<GraphicsLayer>()
        var readded = false

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertTrue(tracker.onDependencyAdded(first))
        }
        assertTrue(removedByTracking.isEmpty())

        tracker.withTracking(onDependencyRemoved = { removedByTracking.add(it) }) {
            assertTrue(tracker.onDependencyAdded(second))
            assertTrue(tracker.onDependencyAdded(third))
            tracker.removeDependencies { layer ->
                removedDirectly.add(layer)
                if (!readded) {
                    readded = true
                    assertTrue(tracker.onDependencyAdded(fourth))
                    assertTrue(tracker.onDependencyAdded(fifth))
                }
            }
            assertFalse(tracker.onDependencyAdded(first))
        }
        assertEquals(setOf(second, third), removedDirectly.toSet())
        assertEquals(2, removedDirectly.size)
        assertTrue(removedByTracking.isEmpty())

        val active = mutableListOf<GraphicsLayer>()
        tracker.removeDependencies { active.add(it) }
        assertEquals(setOf(first, fourth, fifth), active.toSet())
        assertEquals(3, active.size)
    }

    @Test
    fun graphicsLayerRefcount_handlesSingleRemovalDuplicateDrawAndDiscard() {
        val parentImpl = StubGraphicsLayerImpl()
        val parent = GraphicsLayer(parentImpl)
        val secondParent = GraphicsLayer(StubGraphicsLayerImpl())
        val childImpl = StubGraphicsLayerImpl()
        val child = GraphicsLayer(childImpl)
        val density = Density(1f)
        val layerSize = IntSize(10, 10)

        // Single child drawn, then stopped being drawn across multiple recordings before release.
        // Recording empty twice must not decrement child's parent count below zero.
        parent.record(density, LayoutDirection.Ltr, layerSize) { drawLayer(child) }
        parent.record(density, LayoutDirection.Ltr, layerSize) {}
        parent.record(density, LayoutDirection.Ltr, layerSize) {}

        secondParent.record(density, LayoutDirection.Ltr, layerSize) { drawLayer(child) }
        child.release()
        assertEquals(0, childImpl.discardDisplayListCount)

        secondParent.record(density, LayoutDirection.Ltr, layerSize) {}
        assertEquals(1, childImpl.discardDisplayListCount)

        // Duplicate draw of a child in the same recording should only increment its refcount once.
        val duplicatedChildImpl = StubGraphicsLayerImpl()
        val duplicatedChild = GraphicsLayer(duplicatedChildImpl)
        parent.record(density, LayoutDirection.Ltr, layerSize) {
            drawLayer(duplicatedChild)
            drawLayer(duplicatedChild)
        }
        duplicatedChild.release()
        assertEquals(0, duplicatedChildImpl.discardDisplayListCount)

        parent.discardDisplayList()
        assertEquals(1, parentImpl.discardDisplayListCount)
        assertEquals(1, duplicatedChildImpl.discardDisplayListCount)
    }

    private fun newStubLayer(): GraphicsLayer = GraphicsLayer(StubGraphicsLayerImpl())

    private class StubGraphicsLayerImpl : GraphicsLayerImpl {
        var discardDisplayListCount = 0
            private set

        private val drawScope = CanvasDrawScope()
        private val hardwareCanvas =
            object : AndroidCanvas() {
                override fun isHardwareAccelerated(): Boolean = true
            }

        override val layerId: Long = 0L
        override val ownerId: Long = 0L
        override var compositingStrategy: CompositingStrategy = CompositingStrategy.Auto
        override var pivotOffset: Offset = Offset.Unspecified
        override var alpha: Float = 1f
        override var blendMode: BlendMode = BlendMode.SrcOver
        override var colorFilter: ColorFilter? = null
        override var scaleX: Float = 1f
        override var scaleY: Float = 1f
        override var translationX: Float = 0f
        override var translationY: Float = 0f
        override var shadowElevation: Float = 0f
        override var ambientShadowColor: Color = Color.Black
        override var spotShadowColor: Color = Color.Black
        override var rotationX: Float = 0f
        override var rotationY: Float = 0f
        override var rotationZ: Float = 0f
        override var cameraDistance: Float = DefaultCameraDistance
        override var clip: Boolean = false
        override var renderEffect: RenderEffect? = null
        override var isInvalidated: Boolean = false

        override fun setPosition(x: Int, y: Int, size: IntSize) {}

        override fun setOutline(outline: Outline?, outlineSize: IntSize) {}

        override fun draw(canvas: Canvas) {}

        override fun record(
            density: Density,
            layoutDirection: LayoutDirection,
            layer: GraphicsLayer,
            block: DrawScope.() -> Unit,
        ) {
            drawScope.draw(
                density,
                layoutDirection,
                Canvas(hardwareCanvas),
                layer.size.toSize(),
                layer,
                block,
            )
        }

        override fun discardDisplayList() {
            discardDisplayListCount++
        }

        override fun calculateMatrix(): Matrix = Matrix()

        override fun setOutsets(left: Int, top: Int, right: Int, bottom: Int) {}
    }
}
