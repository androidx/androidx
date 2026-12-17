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

@file:OptIn(ExperimentalFoundationStyleApi::class)
// TODO(b/597804722): Remove once CommonStyleScope implements the *StyleStateScope interfaces.
@file:Suppress("DEPRECATION")

package androidx.compose.foundation.style

import androidx.collection.ScatterSet
import androidx.collection.mutableScatterSetOf
import androidx.compose.animation.core.tween
import androidx.compose.foundation.platform.SynchronizedObject
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Density
import androidx.compose.ui.util.lerp
import kotlin.coroutines.resume
import kotlin.math.absoluteValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

class StyleCollectorTest {
    @Test
    fun can_create_a_collector() {
        val collector = StylePropertyCollector()
        assertNotNull(collector)
    }

    @Test
    fun can_read_default_custom_property() {
        collect(CommonStyle) { assertEquals(Fill(Color.Transparent), customBackground) }
    }

    @Test
    fun can_read_set_custom_property() {
        collect({ customBackground(Color.Blue) }) {
            assertEquals(Fill(Color.Blue), customBackground)
        }
    }

    @Test
    fun can_read_brush_custom_property() {
        val brush = SolidColor(Color.Blue)
        collect({ customBackground(brush) }) { assertEquals(Fill(brush), customBackground) }
    }

    @Test
    fun can_set_custom_float_property() {
        val value = 10f
        collect({ customFloat(value) }) { assertEquals(value, customFloat) }
    }

    @Test
    fun can_set_custom_float_property_with_state() {
        val value = 10f
        val stateValue = 100f
        collect(
            {
                customFloat(value)
                pressed { customFloat(stateValue) }
            },
            MutableStyleState(null).apply { isPressed = true },
        ) {
            assertEquals(stateValue, customFloat)
        }
    }

    @Test
    fun can_read_style_state() {
        collect(
            {
                customBackground(Color.Red)
                pressed { customBackground(Color.Blue) }
            },
            MutableStyleState(null).apply { isPressed = true },
        ) {
            assertEquals(Fill(Color.Blue), customBackground)
        }
    }

    @Test
    fun validate_property_layers() {
        collect(
            style = {
                customFloat(10f)
                styleLayer { customFloat(20f) }
                customFloat(30f)
            }
        ) {
            assertEquals(20f, customFloat)
        }
    }

    @Test
    fun validate_disjoint_property_layers() {
        collect(
            style = {
                customFloat(10f)
                styleLayer { customFloat(100f) }
                styleLayer { customFloat(200f) }
                customFloat(30f)
            }
        ) {
            assertEquals(200f, customFloat)
        }
    }

    @Test
    fun validate_state_helpers_are_layers() {
        val startValue = 10f
        val pressedValue = 200f
        val hoveredValue = 300f
        val pressedAndHoveredValue = 400f
        val lastValue = 20f

        val startStyle = CommonStyle { customFloat(startValue) }
        val pressedHoverStyle = CommonStyle {
            pressed { hovered { customFloat(pressedAndHoveredValue) } }
        }
        val pressedStyle = CommonStyle { pressed { customFloat(pressedValue) } }
        val hoveredStyle = CommonStyle { hovered { customFloat(hoveredValue) } }
        val lastStyle = CommonStyle { customFloat(lastValue) }

        // Where pressedHoverStyle should be able to be anywhere and start should be able to move
        // to anywhere as long as it is in front of lastStyle.
        listOf(
                CommonStyle(pressedHoverStyle, startStyle, pressedStyle, hoveredStyle, lastStyle),
                CommonStyle(startStyle, pressedHoverStyle, pressedStyle, hoveredStyle, lastStyle),
                CommonStyle(startStyle, pressedStyle, pressedHoverStyle, hoveredStyle, lastStyle),
                CommonStyle(startStyle, pressedStyle, hoveredStyle, pressedHoverStyle, lastStyle),
                CommonStyle(pressedHoverStyle, pressedStyle, startStyle, hoveredStyle, lastStyle),
                CommonStyle(pressedHoverStyle, pressedStyle, startStyle, hoveredStyle, lastStyle),
                CommonStyle(pressedStyle, pressedHoverStyle, hoveredStyle, startStyle, lastStyle),
            )
            .forEach { style ->
                collect(style) { assertEquals(lastValue, customFloat) }
                val state = MutableStyleState(null)
                state.isPressed = true
                collect(style, state) { assertEquals(pressedValue, customFloat) }
                state.isHovered = true
                collect(style, state) { assertEquals(pressedAndHoveredValue, customFloat) }
                state.isPressed = false
                collect(style, state) { assertEquals(hoveredValue, customFloat) }
                state.isHovered = false
                collect(style, state) { assertEquals(lastValue, customFloat) }
            }
    }

    @Test
    fun can_animate_a_float_property() = runTest {
        collectAnimated(customFloatProperty, 0f, 100f) {
            // It must start and end with 0f and have 100f somewhere in it.
            assertEquals(0f, it.first())
            assertTrue(it.contains(100f))
            assertEquals(0f, it.last())

            // It must also a value other than 0f and 100f
            assertTrue(it.toSet().size > 2)
        }
    }

    @Test
    fun can_animate_interrupted_property() = runTest {
        collectAnimated(customFloatProperty, 0f, 100f, duration = 500) {
            assertEquals(0f, it.first())
            var expectedUp = true
            // Assert the values go up then down.
            for (i in 0 until it.size - 2) {
                when {
                    (it[i] - it[i + 1]).absoluteValue < 0.001f -> {}
                    it[i + 1] > it[i] -> assertTrue(expectedUp)
                    else ->
                        if (expectedUp) {
                            expectedUp = false
                        }
                }
            }
        }
    }

    @Test
    fun can_animate_an_exit_property() = runTest {
        collectAnimated(customFloatProperty, 0f, 100f) { list ->
            assertEquals(0f, list.first())
            assertTrue(list.contains(100f))

            val exitValues = list.dropWhile { it < 100f }.dropWhile { it == 100f }

            // It must end with 0f
            assertEquals(0f, exitValues.last())

            // It must also have a value other than 0f and 100f
            assertTrue(exitValues.any { it > 0f && it < 100f })
        }
    }

    @Test
    fun can_animate_between_color_and_brush() = runTest {
        val color = Fill(Color.Blue)
        val brush = Fill(SolidColor(Color.Red))
        collectAnimated(customBackgroundProperty, color, brush) {
            assertEquals(color, it.first())
            assertEquals(color, it.last())
            assertTrue(it.contains(brush))
            assertTrue(it.toSet().size > 2)
        }
    }

    @Test
    fun can_observe_color_change() {
        validateObserve(
            {
                customBackground(Color.Blue)
                pressed { customBackground(Color.Red) }
            },
            customBackgroundProperty,
        )
    }

    @Test
    fun can_observe_color_set() {
        validateObserve({ pressed { customBackground(Color.Red) } }, customBackgroundProperty)
    }

    @Test
    fun validate_changing_a_property_to_same_values_does_report_change() {
        validateObserve(
            {
                customBackground(Color.Red)
                pressed { customBackground(Color.Red) }
            },
            customBackgroundProperty,
        ) { read, changes ->
            assertFalse(changes.any { it in read })
        }
    }

    @Test
    fun can_observe_float_change() {
        validateObserve(
            {
                customFloat(10f)
                pressed { customFloat(100f) }
            },
            customFloatProperty,
        )
    }

    @Test
    fun can_observe_float_local_change() {
        validateObserve(
            {
                floatLocal(10f)
                pressed { floatLocal(100f) }
            },
            customFloatLocal,
        )
    }

    @Test
    fun can_observer_float_local_unprovided() {
        validateObserve({ pressed { floatLocal(100f) } }, customFloatLocal)
    }

    @Test
    fun can_observe_parent_float_local() {
        validateObserve(
            CommonStyle,
            customFloatLocal,
            parentStyle = {
                floatLocal(10f)
                pressed { floatLocal(100f) }
            },
        )
    }

    @Test
    fun can_observe_parent_float_local_unprovided() {
        validateObserve(
            CommonStyle,
            customFloatLocal,
            parentStyle = { pressed { floatLocal(100f) } },
        )
    }

    @Test
    fun can_update_local() {
        collectNested(
            parentStyle = {
                floatLocal(10f)
                pressed { floatLocal(100f) }
            }
        ) { state ->
            if (state.isPressed) assertEquals(100f, floatLocal) else assertEquals(10f, floatLocal)
        }
    }

    @Test
    fun can_unprovide_local() {
        collectNested(parentStyle = { pressed { floatLocal(100f) } }) { state ->
            if (state.isPressed) assertEquals(100f, floatLocal) else assertEquals(0f, floatLocal)
        }
    }

    @Test
    fun can_provide_nested_style() {
        val parentStyle = CommonStyle {
            customFloat(100f)
            nested { customFloat(10f) }
        }
        val childStyle = CommonStyle { applyNested() }
        collect(style = parentStyle) {
            // Ensure nested style is ignored in the parent style
            assertEquals(100f, customFloat)
        }
        collectNested(style = childStyle, parentStyle = parentStyle) {
            // Ensure it is visible in the child style
            assertEquals(10f, customFloat)
        }
    }

    @Test
    fun can_observe_changes_in_parent_nested_style() {
        // Validate checking state in a nested style
        validateObserve(
            property = customFloatProperty,
            style = { applyNested() },
            parentStyle = {
                customFloat(10f)
                nested { pressed { customFloat(100f) } }
            },
        )
        // Validate conditionally providing a nested style
        validateObserve(
            property = customFloatProperty,
            style = { applyNested() },
            parentStyle = {
                customFloat(100f)
                pressed { nested { customFloat(10f) } }
            },
        )
    }

    @Test
    fun optInStateScopes_applyLayerWhenStateIsActive() {
        // TODO(b/597804722): Remove the casts once CommonStyleScope implements the
        // *StyleStateScope interfaces.
        assertStateBlock(
            style =
                CommonStyle {
                    (this as PressedStyleStateScope).pressed { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isPressed = true },
            deactivate = { it.isPressed = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    (this as HoveredStyleStateScope).hovered { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isHovered = true },
            deactivate = { it.isHovered = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    (this as FocusedStyleStateScope).focused { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isFocused = true },
            deactivate = { it.isFocused = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    (this as DraggedStyleStateScope).dragged { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isDragged = true },
            deactivate = { it.isDragged = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    (this as SelectedStyleStateScope).selected { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isSelected = true },
            deactivate = { it.isSelected = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    (this as DisabledStyleStateScope).disabled { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isDisabled = true },
            deactivate = { it.isDisabled = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    (this as CheckedStyleStateScope).checked { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isChecked = true },
            deactivate = { it.isChecked = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    (this as ToggleableStateStyleStateScope).toggleableState(ToggleableState.On) {
                        customFloat(50f)
                    }
                    customFloat(10f)
                },
            activate = { it.triStateToggle = ToggleableState.On },
            deactivate = { it.triStateToggle = ToggleableState.Off },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    (this as ToggleableStateStyleStateScope).toggleableState(ToggleableState.Off) {
                        customFloat(50f)
                    }
                    customFloat(10f)
                },
            activate = { it.triStateToggle = ToggleableState.Off },
            deactivate = { it.triStateToggle = ToggleableState.On },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    (this as ToggleableStateStyleStateScope).toggleableState(
                        ToggleableState.Indeterminate
                    ) {
                        customFloat(50f)
                    }
                    customFloat(10f)
                },
            activate = { it.triStateToggle = ToggleableState.Indeterminate },
            deactivate = { it.triStateToggle = ToggleableState.Off },
        )
    }

    @Test
    fun deprecatedStateExtensions_applyLayerWhenStateIsActive() {
        assertStateBlock(
            style =
                CommonStyle {
                    pressed { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isPressed = true },
            deactivate = { it.isPressed = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    hovered { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isHovered = true },
            deactivate = { it.isHovered = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    focused { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isFocused = true },
            deactivate = { it.isFocused = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    selected { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isSelected = true },
            deactivate = { it.isSelected = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    disabled { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isDisabled = true },
            deactivate = { it.isDisabled = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    checked { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.isChecked = true },
            deactivate = { it.isChecked = false },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    triStateToggleOn { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.triStateToggle = ToggleableState.On },
            deactivate = { it.triStateToggle = ToggleableState.Off },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    triStateToggleOff { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.triStateToggle = ToggleableState.Off },
            deactivate = { it.triStateToggle = ToggleableState.On },
        )
        assertStateBlock(
            style =
                CommonStyle {
                    triStateToggleIndeterminate { customFloat(50f) }
                    customFloat(10f)
                },
            activate = { it.triStateToggle = ToggleableState.Indeterminate },
            deactivate = { it.triStateToggle = ToggleableState.Off },
        )
    }

    @Test
    fun customScope_appliesOnlyOptedInStates() {
        val state = MutableStyleState(null)
        state.isPressed = true

        fun CustomCardStyle.toCommonStyle(): CommonStyle = CommonStyle {
            val scope =
                object : CustomCardStyleScope, CustomStyleScope by this {
                    override fun background(color: Color) =
                        with(this@CommonStyle) { customBackground(color) }
                }
            with(scope) { applyStyle() }
        }

        fun CustomClickableCardStyle.toCommonStyle(): CommonStyle = CommonStyle {
            // TODO(b/597804722): Delegate with "PressedStyleStateScope by this" once
            // CommonStyleScope implements it.
            val scope =
                object : CustomClickableCardStyleScope, CustomStyleScope by this {
                    override fun background(color: Color) =
                        with(this@CommonStyle) { customBackground(color) }

                    override fun elevation(value: Float) =
                        with(this@CommonStyle) { customFloat(value) }

                    override fun pressed(block: () -> Unit) =
                        with(this@CommonStyle) { state(StyleStateKey.Pressed, block) }

                    override fun hovered(block: () -> Unit) =
                        with(this@CommonStyle) { state(StyleStateKey.Hovered, block) }
                }
            with(scope) { applyStyle() }
        }

        fun CustomCardStyleScope.applyDefaults() {
            background(Color.White)
            if (this is PressedStyleStateScope) {
                pressed { background(Color.LightGray) }
            }
        }

        val staticCard = CustomCardStyle { applyDefaults() }
        collect(staticCard.toCommonStyle(), state) {
            assertEquals(Fill(Color.White), customBackground)
        }

        val clickableCard = CustomClickableCardStyle {
            applyDefaults()
            hovered { elevation(20f) }
        }
        collect(clickableCard.toCommonStyle(), state) {
            assertEquals(Fill(Color.LightGray), customBackground)
            assertEquals(0f, customFloat)
        }

        state.isHovered = true
        collect(clickableCard.toCommonStyle(), state) {
            assertEquals(Fill(Color.LightGray), customBackground)
            assertEquals(20f, customFloat)
        }
    }
}

private interface CustomCardStyleScope : CustomStyleScope {
    fun background(color: Color)
}

private fun interface CustomCardStyle : CustomStyle<CustomCardStyleScope>

private interface CustomClickableCardStyleScope :
    CustomCardStyleScope, PressedStyleStateScope, HoveredStyleStateScope {
    fun elevation(value: Float)
}

private fun interface CustomClickableCardStyle : CustomStyle<CustomClickableCardStyleScope>

private fun assertStateBlock(
    style: CommonStyle,
    activate: (MutableStyleState) -> Unit,
    deactivate: (MutableStyleState) -> Unit,
) {
    val state = MutableStyleState(null)
    deactivate(state)
    collect(style, state) { assertEquals(10f, customFloat) }

    activate(state)
    collect(style, state) { assertEquals(50f, customFloat) }

    deactivate(state)
    collect(style, state) { assertEquals(10f, customFloat) }
}

private val customBackgroundProperty =
    stylePropertyOf("customBackground") { Fill(Color.Transparent) }

private fun StylePropertyProviderScope.customBackground(color: Color) {
    customBackgroundProperty.provide(Fill(color))
}

private fun StylePropertyProviderScope.customBackground(brush: Brush) {
    customBackgroundProperty.provide(Fill(brush))
}

private val StylePropertyAccessorScope.customBackground: Fill
    get() = customBackgroundProperty.value

private val customFloatProperty = stylePropertyOf("customFloatProperty", ::lerp) { 0f }

private fun StylePropertyProviderScope.customFloat(value: Float) {
    customFloatProperty.provide(value)
}

private val StylePropertyAccessorScope.customFloat: Float
    get() = customFloatProperty.value

private val customFloatLocal = styleLocalOf("customFloatLocal", ::lerp) { 0f }

private fun StylePropertyProviderScope.floatLocal(value: Float) {
    customFloatLocal.provide(value)
}

private val StylePropertyAccessorScope.floatLocal: Float
    get() = customFloatLocal.value

private val customNestedStyleKey = NestedStyleKey("custom")

private fun CommonStyleScope.nested(style: CommonStyle) {
    provideNestedStyle(customNestedStyleKey, style)
}

private fun CommonStyleScope.applyNested() {
    applyNestedStyle(customNestedStyleKey)
}

private fun collect(
    resolver: StyleResolver,
    coroutineScope: CoroutineScope? = null,
    block: StylePropertyAccessorScope.() -> Unit = {},
) {
    val resolverNode = StyleResolverNode(resolver, coroutineScope)
    resolver.bind(resolverNode)
    resolver.collectForTests(Density(10f))
    block(resolver.accessorScope)
}

private fun collect(
    style: CommonStyle,
    styleState: MutableStyleState? = null,
    coroutineScope: CoroutineScope? = null,
    block: StylePropertyAccessorScope.() -> Unit,
) {
    val resolver = StyleResolver(style, styleState ?: MutableStyleState(null))
    collect(resolver, coroutineScope, block)
}

private fun collectNested(
    style: CommonStyle = CommonStyle,
    styleState: MutableStyleState? = null,
    parentStyle: CommonStyle = CommonStyle,
    coroutineScope: CoroutineScope? = null,
    block: StylePropertyAccessorScope.(state: StyleState) -> Unit,
) {
    val rootResolver = StyleResolver(CommonStyle, MutableStyleState(null))
    val root = StyleResolverNode(rootResolver, coroutineScope)
    rootResolver.bind(root)

    val state = styleState ?: MutableStyleState(null)
    val density = Density(100f)
    val parentResolver = StyleResolver(parentStyle, state)
    val parentNode = StyleResolverNode(parentResolver, coroutineScope)
    parentResolver.bind(parentNode)
    parentResolver.bindParent(rootResolver)

    val childResolver = StyleResolver(style, state)
    val childNode = StyleResolverNode(childResolver, coroutineScope)
    childResolver.bind(childNode)
    childResolver.bindParent(parentResolver)
    fun resolve() {
        rootResolver.collectForTests(density)
        parentResolver.collectForTests(density)
        childResolver.collectForTests(density)
        childResolver.accessorScope.block(state)
    }

    // Resolve the initial state
    resolve()

    // Resolver for pressed
    state.isPressed = true
    resolve()

    // Resolver for no longer pressed
    state.isPressed = false
    resolve()
}

private suspend fun <T> TestScope.collectAnimated(
    property: ProvidableStyleProperty<T>,
    initial: T,
    target: T,
    duration: Int = 2000,
    interval: Int = 50,
    block: (List<T>) -> Unit,
) {
    val state = MutableStyleState(null)
    val resolver =
        StyleResolver(
            {
                property.provide(initial)
                pressed { animate(tween(450)) { property.provide(target) } }
            },
            state,
        )
    val clock = TestFrameClock(this)
    val density = Density(10f)
    val result = mutableListOf<T>()
    fun collect() {
        with(resolver.accessorScope) { result.add(property.value) }
    }
    withContext(clock) {
        val resolverNode = StyleResolverNode(resolver, this)
        resolver.bind(resolverNode)
        resolver.collectForTests(density)
        collect()
        state.isPressed = true
        resolver.collectForTests(density)
        for (frameTimeMillis in 0..duration step interval) {
            clock.frame(frameTimeMillis * 1_000_000L)
        }
        clock.runUntil(duration)

        clock.frameUntil {
            collect()
            it > (duration * 1_000_000L) / 2L
        }

        state.isPressed = false
        resolver.collectForTests(density)
        clock.frameUntilStopped { collect() }
        collect()
        resolver.dispose()
    }
    block(result)
}

private fun <T> validateObserve(
    style: CommonStyle,
    property: StyleProperty<T>,
    parentStyle: CommonStyle = CommonStyle,
    validate: (ScatterSet<Any>, ScatterSet<Any>) -> Unit = { read, changes ->
        // By default, validate that an object we read changed.
        assertTrue(changes.any { it in read })
    },
) {
    val read = mutableScatterSetOf<Any>()
    val changes = mutableScatterSetOf<Any>()
    val density = Density(100f)

    // Use the same state for both the parent and child
    val state = MutableStyleState(null)

    val rootResolver = StyleResolver(CommonStyle, state)
    val root = StyleResolverNode(rootResolver, null)
    rootResolver.bind(root)

    // Set up a parent resolver
    val parentResolver = StyleResolver(parentStyle, state)
    val parentNode = StyleResolverNode(parentResolver, null)
    parentResolver.bind(parentNode)
    parentResolver.bindParent(rootResolver)

    // Set up the child style resolver
    val resolver = StyleResolver(style, state)
    val node = StyleResolverNode(resolver, null)
    resolver.bind(node)
    resolver.bindParent(parentResolver)

    rootResolver.collectForTests(density)
    parentResolver.collectForTests(density)
    resolver.collectForTests(density)
    state.isPressed = true
    Snapshot.notifyObjectsInitialized()

    // Collect all the objects read when resolving the property
    Snapshot.observe(readObserver = { read += it }) {
        with(resolver.accessorScope) { assertNotNull(property.value) }
    }

    // Collect all the objects changed after applying
    val handle = Snapshot.registerApplyObserver { set, _ -> changes += set }
    try {
        rootResolver.collectForTests(density)
        parentResolver.collectForTests(density)
        resolver.collectForTests(density)
        Snapshot.sendApplyNotifications()
    } finally {
        handle.dispose()
    }

    validate(read, changes)
}

@ExperimentalFoundationStyleApi
private class TestFrameClock(private val coroutineScope: CoroutineScope) : MonotonicFrameClock {
    private val frameCh = Channel<Long>(Channel.UNLIMITED)
    private val lock = SynchronizedObject()
    private val frameAwaiters = mutableListOf<FrameAwaiter<*>>()
    private var awaiter: Awaiter? = null
    private var stopped = false

    fun runUntil(duration: Int) {
        start()
        coroutineScope.launch {
            while (!stopped) {
                withFrameNanos {
                    if (it >= duration * 1_000_000) {
                        stop()
                    }
                }
            }
        }
    }

    fun start() {
        coroutineScope.launch {
            while (!stopped) {
                val newAwaiter = Awaiter()
                synchronized(lock) {
                    awaiter?.done()
                    awaiter = newAwaiter
                }
                newAwaiter.await()
                if (stopped) break
                val frameTime = frameCh.receive()
                val toRun =
                    synchronized(lock) {
                        val list = frameAwaiters.toList()
                        frameAwaiters.clear()
                        list
                    }
                toRun.map { it.runFrame(frameTime) }.forEach { it() }
            }
            awaiter?.done()
        }
    }

    fun stop() {
        stopped = true
        awaiter?.resume()
    }

    private class FrameAwaiter<R>(
        private val onFrame: (Long) -> R,
        private val continuation: CancellableContinuation<R>,
    ) {
        fun runFrame(frameTimeNanos: Long): () -> Unit {
            val result = runCatching { onFrame(frameTimeNanos) }
            return { continuation.resumeWith(result) }
        }
    }

    private class Awaiter {
        private var continuation: CancellableContinuation<Unit>? = null
        private var done = false

        suspend fun await() {
            if (!done) {
                suspendCancellableCoroutine { continuation = it }
            }
        }

        fun resume() {
            val current = continuation
            continuation = null
            current?.resume(Unit)
        }

        fun done() {
            done = true
            resume()
        }
    }

    suspend fun frame(frameTimeNanos: Long) {
        frameCh.send(frameTimeNanos)
        awaiter?.resume()
    }

    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R =
        suspendCancellableCoroutine { co ->
            synchronized(lock) { frameAwaiters.add(FrameAwaiter(onFrame, co)) }
            awaiter?.resume()
        }

    suspend fun frameUntilStopped(onFrame: (Long) -> Unit) {
        while (!stopped) {
            withFrameNanos(onFrame)
        }
    }

    suspend fun frameUntil(onFrame: (Long) -> Boolean) {
        var run = true
        while (run && !stopped) {
            withFrameNanos { run = !onFrame(it) }
        }
    }
}
