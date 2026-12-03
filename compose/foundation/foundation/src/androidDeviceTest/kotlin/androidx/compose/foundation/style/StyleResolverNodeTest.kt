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

package androidx.compose.foundation.style

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.Rule
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class StyleResolverNodeTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun nodeReuse_recompositionSwapsResolvers() {
        val customColor = stylePropertyOf("customColor") { Color.Black }
        val resolverA = StyleResolver({ customColor.provide(Color.Red) })
        val resolverB = StyleResolver({ customColor.provide(Color.Blue) })

        var resolver by mutableStateOf(resolverA)
        var layoutResolvedColor: Color? = null

        rule.setContent {
            val currentResolver = resolver
            Box(
                Modifier.styleResolver(currentResolver).layout { measurable, constraints ->
                    layoutResolvedColor = currentResolver.resolve { customColor.value }
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
            )
        }

        rule.runOnIdle {
            assertEquals(Color.Red, layoutResolvedColor)
            assertEquals(Color.Red, resolverA.resolve { customColor.value })
        }

        // Swap out the style resolver for a new instance on the attached node
        resolver = resolverB

        rule.runOnIdle {
            // resolverB should now be bound and resolved
            assertEquals(Color.Blue, layoutResolvedColor)
            assertEquals(Color.Blue, resolverB.resolve { customColor.value })

            // resolverA should have been disposed and unbound
            assertFailsWith<IllegalStateException> { resolverA.resolve { customColor.value } }
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun nodeReuse_styleableModifierUpdatesLayout() {
        val resolverA = StyleResolver(Style { size(50.dp) }.toCommonStyle())
        val resolverB = StyleResolver(Style { size(100.dp) }.toCommonStyle())

        var resolver by mutableStateOf(resolverA)

        rule.setContent { Box(Modifier.testTag("box").styleable(resolver)) }

        rule.onNodeWithTag("box").assertWidthIsEqualTo(50.dp).assertHeightIsEqualTo(50.dp)

        // Update to resolverB
        resolver = resolverB

        rule.onNodeWithTag("box").assertWidthIsEqualTo(100.dp).assertHeightIsEqualTo(100.dp)
        rule.runOnIdle {
            // resolverA should be disposed
            assertFailsWith<IllegalStateException> { resolverA.resolve {} }
        }
    }

    @Test
    fun nodeReuse_multipleSuccessiveUpdates() {
        val testProp = stylePropertyOf("testProp") { 0 }
        val resolver1 = StyleResolver({ testProp.provide(1) })
        val resolver2 = StyleResolver({ testProp.provide(2) })
        val resolver3 = StyleResolver({ testProp.provide(3) })

        var resolver by mutableStateOf(resolver1)
        var resolvedValue: Int? = null

        rule.setContent {
            val currentResolver = resolver
            Box(
                Modifier.styleResolver(currentResolver).layout { measurable, constraints ->
                    resolvedValue = currentResolver.resolve { testProp.value }
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
            )
        }

        rule.runOnIdle {
            assertEquals(1, resolvedValue)
            assertEquals(1, resolver1.resolve { testProp.value })
        }

        // 1 -> 2
        resolver = resolver2
        rule.runOnIdle {
            assertEquals(2, resolvedValue)
            assertEquals(2, resolver2.resolve { testProp.value })
            assertFailsWith<IllegalStateException> { resolver1.resolve { testProp.value } }
        }

        // 2 -> 3
        resolver = resolver3
        rule.runOnIdle {
            assertEquals(3, resolvedValue)
            assertEquals(3, resolver3.resolve { testProp.value })
            assertFailsWith<IllegalStateException> { resolver2.resolve { testProp.value } }
        }
    }

    @Test
    fun nodeReuse_sameResolverInstancePreservedOnRecomposition() {
        val testProp = stylePropertyOf("testProp") { "default" }
        val resolver = StyleResolver({ testProp.provide("hello") })

        var counter by mutableStateOf(0)
        var resolvedValue: String? = null

        rule.setContent {
            // Trigger recomposition by reading counter
            @Suppress("UNUSED_VARIABLE") val c = counter
            Box(
                Modifier.styleResolver(resolver).layout { measurable, constraints ->
                    resolvedValue = resolver.resolve { testProp.value }
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
            )
        }

        rule.runOnIdle {
            assertEquals("hello", resolvedValue)
            assertEquals("hello", resolver.resolve { testProp.value })
        }

        // Recompose with the same resolver instance
        counter++

        rule.runOnIdle {
            assertEquals("hello", resolvedValue)
            assertEquals("hello", resolver.resolve { testProp.value })
        }
    }

    @Test
    fun nodeReuse_detachingDisposesActiveResolver() {
        val testProp = stylePropertyOf("testProp") { 10 }
        val resolverA = StyleResolver({ testProp.provide(20) })
        val resolverB = StyleResolver({ testProp.provide(30) })

        var resolver by mutableStateOf(resolverA)
        var showContent by mutableStateOf(true)

        rule.setContent {
            if (showContent) {
                Box(Modifier.styleResolver(resolver))
            }
        }

        rule.runOnIdle { assertEquals(20, resolverA.resolve { testProp.value }) }

        // Update to resolverB while attached
        resolver = resolverB

        rule.runOnIdle {
            assertEquals(30, resolverB.resolve { testProp.value })
            assertFailsWith<IllegalStateException> { resolverA.resolve { testProp.value } }
        }

        // Detach node by removing from composition
        showContent = false

        rule.runOnIdle {
            // resolverB should now also be disposed
            assertFailsWith<IllegalStateException> { resolverB.resolve { testProp.value } }
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun nodeReuse_conditionalRememberedStyleSwap_resolvesNewStyle() {
        var resolvedInNewStyle = false
        var useLargeStyle by mutableStateOf(false)

        rule.setContent {
            val style =
                if (!useLargeStyle) {
                    Style { size(50.dp) }
                } else {
                    Style {
                        resolvedInNewStyle = true
                        size(100.dp)
                    }
                }
            val resolver = remember(style) { StyleResolver(style.toCommonStyle()) }
            Box(Modifier.testTag("box").styleable(resolver))
        }

        rule.onNodeWithTag("box").assertWidthIsEqualTo(50.dp)

        useLargeStyle = true

        rule.onNodeWithTag("box").assertWidthIsEqualTo(100.dp)
        rule.runOnIdle { assertEquals(true, resolvedInNewStyle) }
    }

    @Test
    fun parentResolverSwap_childReadingStyleLocal_updates() {
        val sizeLocal = styleLocalOf("sizeLocal") { 10 }
        var useLarge by mutableStateOf(false)
        var resolvedValue = 0

        rule.setContent {
            val parentResolver =
                remember(useLarge) {
                    val value = if (useLarge) 100 else 50
                    StyleResolver({ sizeLocal.provide(value) })
                }
            val childResolver = rememberStyleResolver({})
            Box(Modifier.styleResolver(parentResolver)) {
                Box(
                    Modifier.styleResolver(childResolver).layout { measurable, constraints ->
                        resolvedValue = childResolver.resolve { sizeLocal.value }
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
                )
            }
        }

        rule.runOnIdle { assertEquals(50, resolvedValue) }

        useLarge = true

        rule.runOnIdle { assertEquals(100, resolvedValue) }
    }

    @Test
    fun avoidUnnecessaryResolverSwap() {
        val intProperty = stylePropertyOf("int") { 0 }
        var requested by mutableIntStateOf(0)
        fun styleProducer(): CommonStyle = CommonStyle {
            animate(tween(500)) {
                intProperty.provide(requested)
            }
        }
        rule.setContent {
            requested // Ensure compose is called when requested is changed.
            val styleResolver = rememberStyleResolver(styleProducer())
            Box(
                Modifier.testTag("box").styleResolver(styleResolver).layout {
                    measurable,
                    constraints ->
                    val intValue = styleResolver.resolve { intProperty.value }
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.place(intValue, intValue)
                    }
                }
            )
        }

        rule.onNodeWithTag("box").assertLeftPositionInRootIsEqualTo(0.dp)

        requested = 100
        rule.runOnIdle {}

        rule.onNodeWithTag("box").assertLeftPositionInRootIsEqualTo(0.dp)
    }

    @Test
    @Suppress("DEPRECATION")
    fun parentResolverSwap_childApplyingNestedStyle_updates() {
        val key = NestedStyleKey("child")
        var useLarge by mutableStateOf(false)

        rule.setContent {
            val parentResolver =
                remember(useLarge) {
                    val size = if (useLarge) 100.dp else 50.dp
                    StyleResolver({
                        provideNestedStyle(key, Style { size(size) }.toCommonStyle())
                    })
                }
            val childResolver = rememberStyleResolver({ applyNestedStyle(key) })
            Box(Modifier.styleResolver(parentResolver)) {
                Box(Modifier.testTag("child").styleable(childResolver))
            }
        }

        rule.onNodeWithTag("child").assertWidthIsEqualTo(50.dp)

        useLarge = true

        rule.onNodeWithTag("child").assertWidthIsEqualTo(100.dp)
    }
}
