/*
 * Copyright 2019 The Android Open Source Project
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

package androidx.compose.ui.test

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.indirect.IndirectPointerEventPrimaryDirectionalMotionAxis
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsActions.CustomActions
import androidx.compose.ui.semantics.SemanticsActions.ScrollBy
import androidx.compose.ui.semantics.SemanticsActions.ScrollToIndex
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange
import androidx.compose.ui.semantics.SemanticsProperties.IndexForKey
import androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastFlatMap
import kotlin.jvm.JvmName
import kotlin.math.abs
import kotlin.math.sign

internal expect fun SemanticsNodeInteraction.performClickImpl(): SemanticsNodeInteraction

/**
 * Performs a click action on the element represented by the given semantics node. Depending on the
 * platform this may be implemented by a touch click (tap), a mouse click, or another more
 * appropriate method for that platform.
 *
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 */
public fun SemanticsNodeInteraction.performClick(): SemanticsNodeInteraction {
    // invokeGlobalAssertions() and tryPerformAccessibilityChecks() will be called from the
    // implementation that uses performTouchInput or performMouseInput
    return performClickImpl()
}

/**
 * Scrolls the closest enclosing scroll parent by the smallest amount such that this node is fully
 * visible in its viewport. If this node is larger than the viewport, scrolls the scroll parent by
 * the smallest amount such that this node fills the entire viewport. A scroll parent is a parent
 * node that has the semantics action [SemanticsActions.ScrollBy] (usually implemented by defining
 * [scrollBy][androidx.compose.ui.semantics.scrollBy]).
 *
 * This action should be performed on the [node][SemanticsNodeInteraction] that is part of the
 * scrollable content, not on the scrollable container.
 *
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @throws AssertionError if there is no scroll parent, or if a scroll is needed but
 *   [mainClock.autoAdvance][androidx.compose.ui.test.MainTestClock.autoAdvance] is set to `false`.
 *   Compose scroll actions rely on clock frames to execute scroll animations, so scrolling cannot
 *   make progress when clock auto-advancement is disabled.
 */
public fun SemanticsNodeInteraction.performScrollTo(): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    do {
        val shouldContinueScroll =
            fetchSemanticsNode("Action performScrollTo() failed.")
                .scrollToNode(testContext.testOwner)
        if (shouldContinueScroll && !testContext.testOwner.mainClock.autoAdvance) {
            throw AssertionError(
                "Action performScrollTo() cannot scroll the node into view because " +
                    "mainClock.autoAdvance is set to false. Compose scroll actions rely on " +
                    "clock frames to execute animations. Enable autoAdvance to use " +
                    "performScrollTo()."
            )
        }
    } while (shouldContinueScroll)

    return this
}

/**
 * Implementation of [performScrollTo]
 *
 * @return True if we were able to scroll and a subsequent scroll might be needed and false if no
 *   scroll was needed.
 */
private fun SemanticsNode.scrollToNode(testOwner: TestOwner): Boolean {
    val scrollableNode =
        findClosestParentNode { hasScrollAction().matches(it) }
            ?: throw AssertionError(
                "Semantic Node has no parent layout with a Scroll SemanticsAction"
            )

    // Figure out the (clipped) bounds of the viewPort in its direct parent's content area, in
    // root coordinates. We only want the clipping from the direct parent on the scrollable, not
    // from any other ancestors.
    val viewportInParent = scrollableNode.layoutInfo.coordinates.boundsInParent()
    val parentInRoot =
        scrollableNode.layoutInfo.coordinates.parentLayoutCoordinates?.positionInRoot()
            ?: Offset.Zero
    val viewport = viewportInParent.translate(parentInRoot)
    val target = Rect(positionInRoot, size.toSize())

    // Given the desired scroll value to align either side of the target with the
    // viewport, what delta should we go with?
    // If we need to scroll in opposite directions for both sides, don't scroll at all.
    // Otherwise, take the delta that scrolls the least amount.
    fun scrollDelta(a: Float, b: Float): Float =
        if (sign(a) == sign(b)) if (abs(a) < abs(b)) a else b else 0f

    // Get the desired delta X
    var dx = scrollDelta(target.left - viewport.left, target.right - viewport.right)
    // And adjust for reversing properties
    if (scrollableNode.isReversedHorizontally) dx = -dx
    if (scrollableNode.isRtl) dx = -dx

    // Get the desired delta Y
    var dy = scrollDelta(target.top - viewport.top, target.bottom - viewport.bottom)
    // And adjust for reversing properties
    if (scrollableNode.isReversedVertically) dy = -dy

    if (
        dx != 0f && scrollableNode.horizontalScrollAxis != null ||
            dy != 0f && scrollableNode.verticalScrollAxis != null
    ) {
        // we have something to scroll
        testOwner.runOnUiThread { scrollableNode.config[ScrollBy].action?.invoke(dx, dy) }
        return true
    } else {
        // we don't have anything to scroll
        return false // no need to scroll again
    }
}

/**
 * Scrolls a scrollable container with items to the item with the given [index].
 *
 * Note that not all scrollable containers have item indices. For example, a
 * [scrollable][androidx.compose.foundation.gestures.scrollable] doesn't have items with an index,
 * while [LazyColumn][androidx.compose.foundation.lazy.LazyColumn] does.
 *
 * This action should be performed on a [node][SemanticsNodeInteraction] that is a scrollable
 * container, not on a node that is part of the content of that container.
 *
 * Throws an [AssertionError] if the node doesn't have [ScrollToIndex] defined.
 *
 * @param index The index of the item to scroll to
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @see hasScrollToIndexAction
 */
public fun SemanticsNodeInteraction.performScrollToIndex(index: Int): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    fetchSemanticsNode("Failed: performScrollToIndex($index)").scrollToIndex(index, this)
    return this
}

/** Implementation of [performScrollToIndex] */
private fun SemanticsNode.scrollToIndex(index: Int, nodeInteraction: SemanticsNodeInteraction) {
    nodeInteraction.requireSemantics(this, ScrollToIndex) { "Failed to scroll to index $index" }

    nodeInteraction.testContext.testOwner.runOnUiThread {
        config[ScrollToIndex].action!!.invoke(index)
    }
}

/**
 * Scrolls a scrollable container with keyed items to the item with the given [key], such as
 * [LazyColumn][androidx.compose.foundation.lazy.LazyColumn] or
 * [LazyRow][androidx.compose.foundation.lazy.LazyRow].
 *
 * This action should be performed on a [node][SemanticsNodeInteraction] that is a scrollable
 * container, not on a node that is part of the content of that container.
 *
 * Throws an [AssertionError] if the node doesn't have [IndexForKey] or [ScrollToIndex] defined.
 *
 * @param key The key of the item to scroll to
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @see hasScrollToKeyAction
 */
public fun SemanticsNodeInteraction.performScrollToKey(key: Any): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    val node = fetchSemanticsNode("Failed: performScrollToKey(\"$key\")")
    requireSemantics(node, IndexForKey, ScrollToIndex) {
        "Failed to scroll to the item identified by \"$key\""
    }

    val index = node.config[IndexForKey].invoke(key)
    require(index >= 0) {
        "Failed to scroll to the item identified by \"$key\", couldn't find the key."
    }

    testContext.testOwner.runOnUiThread { node.config[ScrollToIndex].action!!.invoke(index) }

    return this
}

/**
 * Scrolls a scrollable container to the content that matches the given [matcher]. If the content
 * isn't yet visible, the scrollable container will be scrolled from the start till the end till it
 * finds the content we're looking for. It is not defined where in the viewport the content will be
 * on success of this function, but it will be either fully within the viewport if it is smaller
 * than the viewport, or it will cover the whole viewport if it is larger than the viewport. If it
 * doesn't find the content, the scrollable will be left at the end of the content and an
 * [AssertionError] is thrown.
 *
 * This action should be performed on a [node][SemanticsNodeInteraction] that is a scrollable
 * container, not on a node that is part of the content of that container. If the container is a
 * lazy container, it must support the semantics actions [ScrollToIndex], [ScrollBy], and either
 * [HorizontalScrollAxisRange] or [VerticalScrollAxisRange], for example
 * [LazyColumn][androidx.compose.foundation.lazy.LazyColumn] and
 * [LazyRow][androidx.compose.foundation.lazy.LazyRow]. If the container is not lazy, it must
 * support the semantics action [ScrollBy], for example,
 * [Row][androidx.compose.foundation.layout.Row] or
 * [Column][androidx.compose.foundation.layout.Column].
 *
 * Throws an [AssertionError] if the scrollable node doesn't support the necessary semantics
 * actions.
 *
 * @param matcher A matcher that identifies the content where the scrollable container needs to
 *   scroll to
 * @return The [SemanticsNodeInteraction] that is the receiver of this method. Note that this is
 *   _not_ an interaction for the node that is identified by the [matcher].
 * @see hasScrollToNodeAction
 */
public fun SemanticsNodeInteraction.performScrollToNode(
    matcher: SemanticsMatcher
): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    val node = scrollToMatchingDescendantOrReturnScrollable(matcher) ?: return this
    // If this is NOT a lazy list, but we haven't found the node above ..
    if (!node.isLazyList) {
        // .. throw an error that the node doesn't exist
        val msg = "No node found that matches ${matcher.description} in scrollable container"
        throw AssertionError(buildGeneralErrorMessage(msg, selector, node))
    }

    // Go to start of the list
    if (!node.horizontalScrollAxis.isAtStart || !node.verticalScrollAxis.isAtStart) {
        node.scrollToIndex(0, this)
    }

    while (true) {
        // Fetch the node again
        val newNode = scrollToMatchingDescendantOrReturnScrollable(matcher) ?: return this

        // Are we there yet? Are we there yet? Are we there yet?
        if (newNode.horizontalScrollAxis.isAtEnd && newNode.verticalScrollAxis.isAtEnd) {
            // If we're finished and we haven't found the node
            val msg = "No node found that matches ${matcher.description} in scrollable container"
            throw AssertionError(buildGeneralErrorMessage(msg, selector, newNode))
        }

        val viewPortSize = newNode.layoutInfo.coordinates.boundsInParent().size
        val dx = newNode.horizontalScrollAxis?.let { viewPortSize.width } ?: 0f
        val dy = newNode.verticalScrollAxis?.let { viewPortSize.height } ?: 0f

        // Scroll one screen
        testContext.testOwner.runOnUiThread { newNode.config[ScrollBy].action?.invoke(dx, dy) }
    }
}

/**
 * Searches a descendant of the caller node that matches [matcher] and scroll to that node using
 * [scrollToNode]. Once scroll finishes this will return null. If no descendant node matches this
 * will return the caller node.
 */
private fun SemanticsNodeInteraction.scrollToMatchingDescendantOrReturnScrollable(
    matcher: SemanticsMatcher
): SemanticsNode? {
    var node = fetchSemanticsNode("Failed: performScrollToNode(${matcher.description})")
    var matchedNode = matcher.matchDescendant(node)
    while (matchedNode != null) {
        val shouldContinueScroll = matchedNode.scrollToNode(testContext.testOwner)
        if (!shouldContinueScroll) return null
        node = fetchSemanticsNode("Failed: performScrollToNode(${matcher.description})")
        matchedNode = matcher.matchDescendant(node)
    }

    return node
}

private fun SemanticsMatcher.matchDescendant(root: SemanticsNode): SemanticsNode? {
    root.children.forEach { child ->
        val matchedNode = matchNodeOrDescendant(child)
        if (matchedNode != null) return matchedNode
    }
    return null
}

private fun SemanticsMatcher.matchNodeOrDescendant(root: SemanticsNode?): SemanticsNode? {
    if (root == null || !root.layoutInfo.isPlaced) return null
    if (matches(root)) return root
    root.children.forEach { child ->
        val matchedNode = matchNodeOrDescendant(child)
        if (matchedNode != null) return matchedNode
    }
    return null
}

/**
 * Executes the (partial) gesture specified in the given [block]. The gesture doesn't need to be
 * complete and can be resumed in a later invocation of [performGesture]. The event time is
 * initialized to the current time of the [MainTestClock].
 *
 * Be aware that if you split a gesture over multiple invocations of [performGesture], everything
 * that happens in between will run as if the gesture is still ongoing (imagine a finger still
 * touching the screen).
 *
 * All events that are injected from the [block] are batched together and sent after [block] is
 * complete. This method blocks while the events are injected. If an error occurs during execution
 * of [block] or injection of the events, all (subsequent) events are dropped and the error is
 * thrown here.
 *
 * Due to the batching of events, all events in a block are sent together and no recomposition will
 * take place in between events. Additionally all events will be generated before any of the events
 * take effect. This means that the screen coordinates of all events are resolved before any of the
 * events can cause the position of the node being injected into to change. This has certain
 * advantages, for example, in the cases of nested scrolling or dragging an element around, it
 * prevents the injection of events into a moving target since all events are enqueued before any of
 * them has taken effect.
 *
 * Example of performing a click:
 *
 * @sample androidx.compose.ui.test.samples.gestureClick
 * @param block A lambda with [GestureScope] as receiver that describes the gesture by sending all
 *   touch events.
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 */
@Deprecated(
    message = "Replaced by performTouchInput",
    replaceWith =
        ReplaceWith("performTouchInput(block)", "import androidx.compose.ui.test.performGesture"),
)
@Suppress("DEPRECATION")
public fun SemanticsNodeInteraction.performGesture(
    block: GestureScope.() -> Unit
): SemanticsNodeInteraction {
    val node = fetchSemanticsNode("Failed to perform a gesture.")
    with(GestureScope(node, testContext)) {
        try {
            block()
        } finally {
            dispose()
        }
    }
    return this
}

/**
 * Executes the touch gesture specified in the given [block]. The gesture doesn't need to be
 * complete and can be resumed in a later invocation of one of the `perform.*Input` methods. The
 * event time is initialized to the current time of the [MainTestClock].
 *
 * Be aware that if you split a gesture over multiple invocations of `perform.*Input`, everything
 * that happens in between will run as if the gesture is still ongoing (imagine a finger still
 * touching the screen).
 *
 * All events that are injected from the [block] are batched together and sent after [block] is
 * complete. This method blocks while the events are injected. If an error occurs during execution
 * of [block] or injection of the events, all (subsequent) events are dropped and the error is
 * thrown here.
 *
 * Due to the batching of events, all events in a block are sent together and no recomposition will
 * take place in between events. Additionally, all events will be generated before any of the events
 * take effect. This means that the screen coordinates of all events are resolved before any of the
 * events can cause the position of the node being injected into to change. This has certain
 * advantages, for example, in the cases of nested scrolling or dragging an element around, it
 * prevents the injection of events into a moving target since all events are enqueued before any of
 * them has taken effect.
 *
 * Example of performing a swipe up:
 *
 * @sample androidx.compose.ui.test.samples.touchInputSwipeUp
 *
 * Example of performing an off-center click:
 *
 * @sample androidx.compose.ui.test.samples.touchInputClickOffCenter
 *
 * Example of doing an assertion during a click:
 *
 * @sample androidx.compose.ui.test.samples.touchInputAssertDuringClick
 *
 * Example of performing a click-and-drag:
 *
 * @sample androidx.compose.ui.test.samples.touchInputClickAndDrag
 * @param block A lambda with [TouchInjectionScope] as receiver that describes the gesture by
 *   sending all touch events.
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @see TouchInjectionScope
 */
public fun SemanticsNodeInteraction.performTouchInput(
    block: TouchInjectionScope.() -> Unit
): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    val node = fetchSemanticsNode("Failed to inject touch input.")
    with(MultiModalInjectionScopeImpl(node, testContext)) {
        try {
            touch(block)
        } finally {
            dispose()
        }
    }
    return this
}

/**
 * Executes the mouse gesture specified in the given [block]. The gesture doesn't need to be
 * complete and can be resumed in a later invocation of one of the `perform.*Input` methods. The
 * event time is initialized to the current time of the [MainTestClock].
 *
 * Be aware that if you split a gesture over multiple invocations of `perform.*Input`, everything
 * that happens in between will run as if the gesture is still ongoing (imagine a mouse button still
 * being pressed).
 *
 * All events that are injected from the [block] are batched together and sent after [block] is
 * complete. This method blocks while the events are injected. If an error occurs during execution
 * of [block] or injection of the events, all (subsequent) events are dropped and the error is
 * thrown here.
 *
 * Due to the batching of events, all events in a block are sent together and no recomposition will
 * take place in between events. Additionally all events will be generated before any of the events
 * take effect. This means that the screen coordinates of all events are resolved before any of the
 * events can cause the position of the node being injected into to change. This has certain
 * advantages, for example, in the cases of nested scrolling or dragging an element around, it
 * prevents the injection of events into a moving target since all events are enqueued before any of
 * them has taken effect.
 *
 * Example of performing a mouse click:
 *
 * @sample androidx.compose.ui.test.samples.mouseInputClick
 *
 * Example of scrolling the mouse wheel while the mouse button is pressed:
 *
 * @sample androidx.compose.ui.test.samples.mouseInputScrollWhileDown
 * @param block A lambda with [MouseInjectionScope] as receiver that describes the gesture by
 *   sending all mouse events.
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @see MouseInjectionScope
 */
public fun SemanticsNodeInteraction.performMouseInput(
    block: MouseInjectionScope.() -> Unit
): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    val node = fetchSemanticsNode("Failed to inject mouse input.")
    with(MultiModalInjectionScopeImpl(node, testContext)) {
        try {
            mouse(block)
        } finally {
            dispose()
        }
    }
    return this
}

/**
 * Executes the trackpad gesture specified in the given [block]. The gesture doesn't need to be
 * complete and can be resumed in a later invocation of one of the `perform.*Input` methods. The
 * event time is initialized to the current time of the [MainTestClock].
 *
 * Be aware that if you split a gesture over multiple invocations of `perform.*Input`, everything
 * that happens in between will run as if the gesture is still ongoing (imagine a trackpad button
 * still being pressed).
 *
 * All events that are injected from the [block] are batched together and sent after [block] is
 * complete. This method blocks while the events are injected. If an error occurs during execution
 * of [block] or injection of the events, all (subsequent) events are dropped and the error is
 * thrown here.
 *
 * Due to the batching of events, all events in a block are sent together and no recomposition will
 * take place in between events. Additionally all events will be generated before any of the events
 * take effect. This means that the screen coordinates of all events are resolved before any of the
 * events can cause the position of the node being injected into to change. This has certain
 * advantages, for example, in the cases of nested scrolling or dragging an element around, it
 * prevents the injection of events into a moving target since all events are enqueued before any of
 * them has taken effect.
 *
 * Example of performing a trackpad click:
 *
 * @sample androidx.compose.ui.test.samples.trackpadInputClick
 * @param block A lambda with [TrackpadInjectionScope] as receiver that describes the gesture by
 *   sending all trackpad events.
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @see TrackpadInjectionScope
 */
public fun SemanticsNodeInteraction.performTrackpadInput(
    block: TrackpadInjectionScope.() -> Unit
): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    val node = fetchSemanticsNode("Failed to inject trackpad input.")
    with(MultiModalInjectionScopeImpl(node, testContext)) {
        try {
            trackpad(block)
        } finally {
            dispose()
        }
    }
    return this
}

/**
 * Executes the key input gesture specified in the given [block]. The gesture doesn't need to be
 * complete and can be resumed in a later invocation of one of the `perform.*Input` methods. The
 * event time is initialized to the current time of the [MainTestClock].
 *
 * Key events are sent to the focused node in the Compose hierarchy that contains this node, not
 * necessarily to this node itself, so make sure that the node that should receive them is focused.
 * If nothing is focused, sending a key throws an [AssertionError] instead of dropping the key
 * event, unless it's a focus navigation key or a modifier key.
 *
 * All events that are injected from the [block] are batched together and sent after [block] is
 * complete. This method blocks while the events are injected. If an error occurs during execution
 * of [block] or injection of the events, all (subsequent) events are dropped and the error is
 * thrown here. The input injection state is left undefined after an error, so catching it and
 * continuing to inject input in subsequent `perform.*Input` calls is not supported.
 *
 * Due to the batching of events, all events in a block are sent together and no recomposition will
 * take place in between events. Additionally all events will be generated before any of the events
 * take effect. This means that the screen coordinates of all events are resolved before any of the
 * events can cause the position of the node being injected into to change. This has certain
 * advantages, for example, in the cases of nested scrolling or dragging an element around, it
 * prevents the injection of events into a moving target since all events are enqueued before any of
 * them has taken effect.
 *
 * @sample androidx.compose.ui.test.samples.keyInputClick
 * @param block A lambda with [KeyInjectionScope] as receiver that describes the gesture by sending
 *   all key press events.
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @see KeyInjectionScope
 */
public fun SemanticsNodeInteraction.performKeyInput(
    block: KeyInjectionScope.() -> Unit
): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    val node = fetchSemanticsNode("Failed to inject key input.")
    with(MultiModalInjectionScopeImpl(node, testContext)) {
        try {
            key(block)
        } finally {
            dispose()
        }
    }
    return this
}

/**
 * Executes the multi-modal gesture specified in the given [block]. The gesture doesn't need to be
 * complete and can be resumed in a later invocation of one of the `perform.*Input` methods. The
 * event time is initialized to the current time of the [MainTestClock]. If only a single modality
 * is needed (e.g. touch, mouse, stylus, keyboard, etc), you should use the `perform.*Input` of that
 * modality instead.
 *
 * Functions for each modality can be called by invoking that modality's function, like
 * [touch][MultiModalInjectionScope.touch] to inject touch events. This allows you to inject events
 * for each modality.
 *
 * Be aware that if you split a gesture over multiple invocations of `perform.*Input`, everything
 * that happens in between will run as if the gesture is still ongoing (imagine a finger still
 * touching the screen).
 *
 * All events that are injected from the [block] are batched together and sent after [block] is
 * complete. This method blocks while the events are injected. If an error occurs during execution
 * of [block] or injection of the events, all (subsequent) events are dropped and the error is
 * thrown here. The input injection state is left undefined after an error, so catching it and
 * continuing to inject input in subsequent `perform.*Input` calls is not supported.
 *
 * Due to the batching of events, all events in a block are sent together and no recomposition will
 * take place in between events. Additionally all events will be generated before any of the events
 * take effect. This means that the screen coordinates of all events are resolved before any of the
 * events can cause the position of the node being injected into to change. This has certain
 * advantages, for example, in the cases of nested scrolling or dragging an element around, it
 * prevents the injection of events into a moving target since all events are enqueued before any of
 * them has taken effect.
 *
 * @param block A lambda with [MultiModalInjectionScope] as receiver that describes the gesture by
 *   sending all multi modal events.
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @see MultiModalInjectionScope
 */
// TODO(fresen): add example of multi-modal input when key input is added (touch and mouse
//  don't work together, so an example with those two doesn't make sense)
public fun SemanticsNodeInteraction.performMultiModalInput(
    block: MultiModalInjectionScope.() -> Unit
): SemanticsNodeInteraction {
    val node = fetchSemanticsNode("Failed to inject multi-modal input.")
    with(MultiModalInjectionScopeImpl(node, testContext)) {
        try {
            block.invoke(this)
        } finally {
            dispose()
        }
    }
    return this
}

/**
 * Requests the focus system to give focus to this node by invoking the
 * [RequestFocus][SemanticsActions.RequestFocus] semantics action.
 */
public fun SemanticsNodeInteraction.requestFocus(): SemanticsNodeInteraction =
    performSemanticsAction(SemanticsActions.RequestFocus)

@Deprecated(
    message = "Replaced with same function, but with SemanticsNodeInteraction as return type",
    level = DeprecationLevel.HIDDEN,
)
@Suppress("unused")
@JvmName("performSemanticsAction")
public fun <T : Function<Boolean>> SemanticsNodeInteraction.performSemanticsActionUnit(
    key: SemanticsPropertyKey<AccessibilityAction<T>>,
    invocation: (T) -> Unit,
) {
    performSemanticsAction(key, invocation)
}

/**
 * Provides support to call custom semantics actions on this node.
 *
 * This method is supposed to be used for actions with parameters.
 *
 * This will properly verify that the actions exists and provide clear error message in case it does
 * not. It also handle synchronization and performing the action on the UI thread. This call is
 * blocking until the action is performed
 *
 * @param key Key of the action to be performed.
 * @param invocation Place where you call your action. In the argument is provided the underlying
 *   action from the given Semantics action.
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @throws AssertionError If the semantics action is not defined on this node.
 */
public fun <T : Function<Boolean>> SemanticsNodeInteraction.performSemanticsAction(
    key: SemanticsPropertyKey<AccessibilityAction<T>>,
    invocation: (T) -> Unit,
): SemanticsNodeInteraction {
    val node = fetchSemanticsNode("Failed to perform ${key.name} action.")
    requireSemantics(node, key) { "Failed to perform action ${key.name}" }

    testContext.testOwner.runOnUiThread { node.config[key].action?.let(invocation) }

    return this
}

@Deprecated(
    message = "Replaced with same function, but with SemanticsNodeInteraction as return type",
    level = DeprecationLevel.HIDDEN,
)
@Suppress("unused")
@JvmName("performSemanticsAction")
public fun SemanticsNodeInteraction.performSemanticsActionUnit(
    key: SemanticsPropertyKey<AccessibilityAction<() -> Boolean>>
) {
    performSemanticsAction(key)
}

/**
 * Provides support to call custom semantics actions on this node.
 *
 * This method is for calling actions that have no parameters.
 *
 * This will properly verify that the actions exists and provide clear error message in case it does
 * not. It also handle synchronization and performing the action on the UI thread. This call is
 * blocking until the action is performed
 *
 * @param key Key of the action to be performed.
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @throws AssertionError If the semantics action is not defined on this node.
 */
public fun SemanticsNodeInteraction.performSemanticsAction(
    key: SemanticsPropertyKey<AccessibilityAction<() -> Boolean>>
): SemanticsNodeInteraction {
    return performSemanticsAction(key) {
        val _ = it.invoke()
    }
}

/**
 * Executes the rotary input specified in the given [block].
 *
 * The [block] receives a [RotaryInjectionScope] which provides access to rotary input injection
 * functions, such as [RotaryInjectionScope.rotateToScrollVertically] or
 * [RotaryInjectionScope.rotateToScrollHorizontally].
 *
 * All events that are injected from the [block] are batched together and sent after [block] is
 * complete. This method blocks while the events are injected. If an error occurs during execution
 * of [block] or injection of the events, all (subsequent) events are dropped and the error is
 * thrown here.
 *
 * Example of performing a scroll with three events:
 *
 * @sample androidx.compose.ui.test.samples.rotaryInputScroll
 * @param block A lambda with [RotaryInjectionScope] as receiver that describes the gesture by
 *   sending all rotary scroll events.
 * @return The [SemanticsNodeInteraction] that is the receiver of this method
 * @see RotaryInjectionScope
 */
public fun SemanticsNodeInteraction.performRotaryScrollInput(
    block: RotaryInjectionScope.() -> Unit
): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    val node = fetchSemanticsNode("Failed to send rotary Event")
    with(MultiModalInjectionScopeImpl(node, testContext)) {
        try {
            rotary(block)
        } finally {
            dispose()
        }
    }
    return this
}

/**
 * Finds the [CustomAccessibilityAction] in the node's [CustomActions] list whose label is equal to
 * [label] and then invokes it.
 *
 * To use your own logic to find the action to perform instead of matching on the full label, use
 * [performCustomAccessibilityActionWithLabelMatching].
 *
 * @param label The exact label of the [CustomAccessibilityAction] to perform.
 * @throws AssertionError If no [SemanticsNode] is found, or no [CustomAccessibilityAction] has
 *   [label], or more than one [CustomAccessibilityAction] has [label].
 * @see performCustomAccessibilityActionWithLabelMatching
 */
@ExperimentalTestApi
public fun SemanticsNodeInteraction.performCustomAccessibilityActionWithLabel(
    label: String
): SemanticsNodeInteraction =
    performCustomAccessibilityActionWithLabelMatching("label is \"$label\"") { it == label }

/**
 * Finds the [CustomAccessibilityAction] in the node's [CustomActions] list whose label satisfies a
 * predicate function and then invokes it.
 *
 * @param predicateDescription A description of [labelPredicate] that will be included in the error
 *   message if zero or >1 actions match.
 * @param labelPredicate A predicate function used to select the [CustomAccessibilityAction] to
 *   perform.
 * @throws AssertionError If no [SemanticsNode] is found, or no [CustomAccessibilityAction] matches
 *   [labelPredicate], or more than one [CustomAccessibilityAction] matches [labelPredicate].
 * @see performCustomAccessibilityActionWithLabel
 */
@ExperimentalTestApi
public fun SemanticsNodeInteraction.performCustomAccessibilityActionWithLabelMatching(
    predicateDescription: String? = null,
    labelPredicate: (label: String) -> Boolean,
): SemanticsNodeInteraction {
    val node = fetchSemanticsNode()
    val actions = node.config[CustomActions]
    val matchingActions = actions.filter { labelPredicate(it.label) }
    if (matchingActions.isEmpty()) {
        throw AssertionError(
            buildGeneralErrorMessage(
                "No custom accessibility actions matched [$predicateDescription].",
                selector,
                node,
            )
        )
    } else if (matchingActions.size > 1) {
        throw AssertionError(
            buildGeneralErrorMessage(
                "Expected exactly one custom accessibility action to match" +
                    " [$predicateDescription], but found ${matchingActions.size}.",
                selector,
                node,
            )
        )
    }
    val _ = matchingActions[0].action()
    return this
}

/**
 * For a first link matching the [predicate] performs a click on it.
 *
 * A link in a Text composable is defined by a [LinkAnnotation] of the [AnnotatedString].
 *
 * @sample androidx.compose.ui.test.samples.touchInputOnFirstSpecificLinkInText
 * @see getFirstLinkBounds
 */
public fun SemanticsNodeInteraction.performFirstLinkClick(
    predicate: (AnnotatedString.Range<LinkAnnotation>) -> Boolean = { true }
): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()

    val errorMessage = "Failed to click the link."
    val node = fetchSemanticsNode(errorMessage)

    val texts = node.config.getOrNull(SemanticsProperties.Text)
    if (texts.isNullOrEmpty()) {
        throw AssertionError("$errorMessage\n Reason: No text found on node.")
    }
    val linksInTexts = texts.fastFlatMap { text -> text.getLinkAnnotations(0, text.length) }
    val linkChildren = node.children.fastFilter { it.isLink() }
    val matchedLinkIndex = linksInTexts.indexOfFirst(predicate)
    if (matchedLinkIndex != -1) {
        testContext.testOwner.runOnUiThread {
            linkChildren[matchedLinkIndex]
                .config
                .getOrNull(SemanticsActions.OnClick)
                ?.action
                ?.invoke()
        }
    } else {
        throw AssertionError("$errorMessage\n Reason: No link found that matches the predicate.")
    }
    return this
}

/**
 * Sends an indirect pointer gesture globally, targeting the currently focused Compose UI (from root
 * to the focused node).
 *
 * This API requires an active focus state meaning developers need to request focus to the component
 * or a child of the component via [SemanticsNodeInteraction.requestFocus()] before calling this
 * function. If no component is currently focused, this will throw an [AssertionError].
 *
 * If there are multiple Compose roots present, this action will target the first focused root.
 *
 * Indirect pointer input events are touch events that are from an external touchpad whose
 * coordinates are not tied to the screen coordinates.
 *
 * These events are dispatched through the focused tree, and components will only receive these
 * events if they are focused, or an ancestor of a focused item.
 *
 * The gesture doesn't need to be complete and can be resumed in a later invocation of
 * `sendIndirectPointerInput { ... }`. The event time is initialized to the current time of the
 * [MainTestClock].
 *
 * Be aware that if you split a gesture over multiple invocations of `sendIndirectPointerInput { }`,
 * everything that happens in between will run as if the gesture is still ongoing (imagine a finger
 * still touching the touchpad).
 *
 * All events that are injected from the [block] are batched together and sent after [block] is
 * complete. This method blocks while the events are injected. If an error occurs during execution
 * of [block] or injection of the events, all (subsequent) events are dropped and the error is
 * thrown here.
 *
 * Due to the batching of events, all events in a block are sent together and no recomposition will
 * take place in between events. Additionally, all events will be generated before any of the events
 * take effect.
 *
 * Example of sending a swipe:
 *
 * @sample androidx.compose.ui.test.samples.indirectPointerInputSwipeRight
 *
 * Examples of click:
 *
 * @sample androidx.compose.ui.test.samples.indirectPointerInputClick
 * @sample androidx.compose.ui.test.samples.indirectPointerInputAssertDuringClick
 *
 * Example of sending a click-and-drag:
 *
 * @sample androidx.compose.ui.test.samples.indirectPointerInputClickAndDrag
 * @param indirectPointerEventPrimaryDirectionalMotionAxis The main movement axis (horizontal or
 *   vertical) for single-directional scrolling when using the touchpad [inputDeviceSize]. For
 *   instance, if the primary axis is set to X, a display prioritizes scrolling its content (both
 *   horizontal and vertical containers) based on the device's X-axis movement. Note that this input
 *   axis may not correspond directly to the resulting scrolling axis on the display (e.g., X-axis
 *   movement causing vertical scrolling).
 * @param inputDeviceSize The dimensions of the external indirect pointer input device that provide
 *   the boundaries for indirect input. If you go outside these dimensions, the tests will throw an
 *   exception. Note: This is not related to the screen coordinates.
 * @param block Block of code/events to execute in indirect scope.
 */
public fun SemanticsNodeInteractionsProvider.sendIndirectPointerInput(
    indirectPointerEventPrimaryDirectionalMotionAxis:
        IndirectPointerEventPrimaryDirectionalMotionAxis,
    inputDeviceSize: IntSize,
    block: IndirectPointerInjectionScope.() -> Unit,
) {
    val rootFocusedNode = findFocusedRoot()
    onNode(SemanticsMatcher("Root with ID ${rootFocusedNode.id}") { it.id == rootFocusedNode.id })
        .performIndirectPointerInput(
            indirectPointerEventPrimaryDirectionalMotionAxis,
            inputDeviceSize,
            block,
        )
}

/**
 * Tries to perform accessibility checks on the current screen. This will only actually do something
 * if (1) accessibility checks are enabled and (2) accessibility checks are implemented for the
 * platform on which the test runs.
 *
 * @throws [AssertionError] if accessibility problems are found
 */
public expect fun SemanticsNodeInteraction.tryPerformAccessibilityChecks(): SemanticsNodeInteraction

/**
 * Tries to perform accessibility checks on the current screen. This will only actually do something
 * if (1) accessibility checks are enabled and (2) accessibility checks are implemented for the
 * platform on which the test runs.
 *
 * @throws [AssertionError] if accessibility problems are found
 */
public fun SemanticsNodeInteractionCollection.tryPerformAccessibilityChecks():
    SemanticsNodeInteractionCollection {
    // Accessibility checks don't run on one node only, they run on the whole hierarchy. It doesn't
    // matter where we start, so just run them on the first node.
    onFirst().tryPerformAccessibilityChecks()
    return this
}

/**
 * Executes an indirect pointer gesture specified in the given [block] on a targeted node (provided
 * the node is currently in the focus path).
 *
 * This is an internal only function. If you need to test with indirect pointer events, use
 * [SemanticsNodeInteractionsProvider.performIndirectPointerInput()].
 *
 * Indirect pointer input events are touch events that are from an external touchpad whose
 * coordinates are not tied to the screen coordinates.
 *
 * These events are dispatched through the focused tree, and components will only receive these
 * events if they are focused, or an ancestor of a focused item.
 *
 * The gesture doesn't need to be complete and can be resumed in a later invocation of
 * `performIndirectPointerInput { ... }`. The event time is initialized to the current time of the
 * [MainTestClock].
 *
 * Be aware that if you split a gesture over multiple invocations of `performIndirectPointerInput {
 * ... }`, everything that happens in between will run as if the gesture is still ongoing (imagine a
 * finger still touching the touchpad).
 *
 * All events that are injected from the [block] are batched together and sent after [block] is
 * complete. This method blocks while the events are injected. If an error occurs during execution
 * of [block] or injection of the events, all (subsequent) events are dropped and the error is
 * thrown here.
 *
 * Due to the batching of events, all events in a block are sent together and no recomposition will
 * take place in between events. Additionally, all events will be generated before any of the events
 * take effect.
 *
 * @param indirectPointerEventPrimaryDirectionalMotionAxis The main movement axis (horizontal or
 *   vertical) for single-directional scrolling when using the external touchpad [inputDeviceSize].
 *   For instance, if the primary axis is set to X, a display prioritizes the external device's
 *   X-axis movement (for example, a scroll or swipe) to navigate content. Note that this input axis
 *   may not correspond directly to the resulting scrolling axis on the display (e.g., X-axis
 *   movement causing vertical scrolling).
 * @param inputDeviceSize The dimensions of the external indirect pointer input device that provide
 *   the boundaries for indirect input. If you go outside these dimensions, the tests will throw an
 *   exception. Note: This is not related to the screen coordinates.
 * @param block Block of code/events to execute in indirect scope
 */
internal fun SemanticsNodeInteraction.performIndirectPointerInput(
    indirectPointerEventPrimaryDirectionalMotionAxis:
        IndirectPointerEventPrimaryDirectionalMotionAxis,
    inputDeviceSize: IntSize,
    block: IndirectPointerInjectionScope.() -> Unit,
): SemanticsNodeInteraction {
    tryPerformAccessibilityChecks()
    val node = fetchSemanticsNode("Failed to inject indirect pointer input.")
    with(MultiModalInjectionScopeImpl(node, testContext)) {
        try {
            indirectPointer(
                indirectPointerEventPrimaryDirectionalMotionAxis =
                    indirectPointerEventPrimaryDirectionalMotionAxis,
                inputDeviceSize = inputDeviceSize,
                block = block,
            )
        } finally {
            dispose()
        }
    }
    return this
}

private fun SemanticsNode.isLink(): Boolean {
    return config.contains(SemanticsProperties.LinkTestMarker)
}

// TODO(200928505): get a more accurate indication if it is a lazy list
private val SemanticsNode.isLazyList: Boolean
    get() = ScrollBy in config && ScrollToIndex in config

private val SemanticsNode.horizontalScrollAxis: ScrollAxisRange?
    get() = config.getOrNull(HorizontalScrollAxisRange)

private val SemanticsNode.verticalScrollAxis: ScrollAxisRange?
    get() = config.getOrNull(VerticalScrollAxisRange)

private val SemanticsNode.isReversedHorizontally: Boolean
    get() = horizontalScrollAxis?.reverseScrolling ?: false

private val SemanticsNode.isReversedVertically: Boolean
    get() = verticalScrollAxis?.reverseScrolling ?: false

private val ScrollAxisRange?.isAtStart: Boolean
    get() = this?.let { value() == 0f } ?: true

private val ScrollAxisRange?.isAtEnd: Boolean
    get() = this?.let { value() == maxValue() } ?: true

private val SemanticsNode.isRtl: Boolean
    get() = layoutInfo.layoutDirection == LayoutDirection.Rtl

private fun SemanticsNodeInteraction.requireSemantics(
    node: SemanticsNode,
    vararg properties: SemanticsPropertyKey<*>,
    errorMessage: () -> String,
) {
    val missingProperties = properties.filter { it !in node.config }
    if (missingProperties.isNotEmpty()) {
        val msg =
            "${errorMessage()}, the node is missing [${
                missingProperties.joinToString { it.name }
            }]"
        throw AssertionError(buildGeneralErrorMessage(msg, selector, node))
    }
}

/** Checks all available roots for the one that has both focus and window focus. */
private fun SemanticsNodeInteractionsProvider.findFocusedRoot(): SemanticsNode {
    val rootNodes = onAllNodes(isRoot())
    val testContext = rootNodes.testContext
    val testOwner = testContext.testOwner
    var roots = rootNodes.fetchSemanticsNodes()

    var rootWithActivityFocus = testOwner.runOnUiThread {
        roots.fastFirstOrNull { it.hasFocusAndWindowFocus }
    }

    if (rootWithActivityFocus == null && testContext.waitForWindowFocus(roots)) {
        roots = rootNodes.fetchSemanticsNodes()
        rootWithActivityFocus = testOwner.runOnUiThread {
            roots.fastFirstOrNull { it.hasFocusAndWindowFocus }
        }
    }

    if (rootWithActivityFocus == null) {
        throw AssertionError("No focused nodes within a focused window!")
    }
    return rootWithActivityFocus
}
