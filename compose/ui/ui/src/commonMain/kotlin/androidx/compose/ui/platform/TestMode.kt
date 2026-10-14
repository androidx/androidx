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

package androidx.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.InternalComposeApi
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.internal.checkPrecondition
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.requireOwner
import kotlin.coroutines.CoroutineContext

/**
 * Signals that compositions run under a test.
 *
 * Compose UI tests add [TestMode.Default] to every composition. Pass [TestMode.Disabled] in the
 * test's effect context to turn test mode off, or pass [TestMode.Default] in
 * [androidx.compose.runtime.Recomposer.effectCoroutineContext] when using a custom
 * [androidx.compose.runtime.Recomposer].
 *
 * To add custom test flags without replacing [TestMode], define an independent [TestMode.Element]
 * with its own [CoroutineContext.Key], combine it in the test's effect context, and read it with
 * [TestMode.current].
 *
 * Implementations of [TestMode] and [TestMode.Element] must be immutable or back mutable properties
 * with Compose state (such as [androidx.compose.runtime.mutableStateOf]); [TestMode.current] is not
 * snapshot-observed, so mutating plain properties will not trigger recomposition.
 *
 * On Android, in builds optimized by R8, [TestMode.current] returns `null` and
 * [TestMode.isInTestMode] returns `false` so R8 removes test-only code. Direct
 * `coroutineContext[TestMode.Key]` lookups (for example in
 * [androidx.compose.runtime.LaunchedEffect], [androidx.compose.runtime.rememberCoroutineScope], or
 * [androidx.compose.ui.Modifier.Node.coroutineScope]) are not stripped by R8. To keep [TestMode] in
 * an optimized build that runs Compose UI tests, add this R8 rule:
 * ```
 * -assumevalues class androidx.compose.ui.platform.TestModeKt {
 *     boolean isTestModeForceEnabled return true;
 * }
 * ```
 *
 * @sample androidx.compose.ui.samples.TestModeSample
 * @sample androidx.compose.ui.samples.TestModeExtensionSample
 */
@Stable
public interface TestMode : CoroutineContext.Element {
    override val key: CoroutineContext.Key<*>
        get() = Key

    /**
     * Marker interface for custom test flags stored in a composition's [CoroutineContext] and read
     * with [TestMode.current].
     *
     * Implement this interface with a dedicated [CoroutineContext.Key] (for example, by extending
     * [kotlin.coroutines.AbstractCoroutineContextElement]) so other flags compose cleanly without
     * replacing [TestMode].
     */
    @Stable public interface Element : CoroutineContext.Element

    /** Identifies [TestMode] in a [CoroutineContext]. */
    public object Key : CoroutineContext.Key<TestMode>

    public companion object {
        /**
         * Default [TestMode] signaling that compositions run under a test.
         *
         * Compose UI tests install this in every composition's [CoroutineContext]. Custom
         * [androidx.compose.runtime.Recomposer] test harnesses can also add it to
         * [androidx.compose.runtime.Recomposer.effectCoroutineContext].
         */
        public val Default: TestMode =
            object : TestMode {
                override fun toString(): String = "TestMode.Default"
            }

        /**
         * Disables [TestMode] when added to a composition's [CoroutineContext].
         *
         * When installed, [isInTestMode] returns `false`, and all [current] calls—including keyed
         * lookups for custom [TestMode.Element]s in the same context—return `null`, matching
         * behavior outside a test.
         */
        public val Disabled: TestMode =
            object : TestMode {
                override fun toString(): String = "TestMode.Disabled"
            }

        /**
         * Reads the [TestMode] of the composition.
         *
         * @return the composition's [TestMode], or `null` outside a test, when [TestMode.Disabled]
         *   is installed, or in R8-optimized Android builds unless kept with the R8 rule
         */
        @OptIn(InternalComposeApi::class)
        @Composable
        @ReadOnlyComposable
        public fun current(): TestMode? =
            if (!isTestModeEnabled) null
            else currentComposer.applyCoroutineContext[Key]?.takeIf { it !== Disabled }

        /**
         * Reads a [TestMode.Element] for [key] from the composition's coroutine context.
         *
         * @param key key identifying the [TestMode.Element] to read
         * @return the [TestMode.Element] for [key], or `null` if absent, outside a test, when
         *   [TestMode.Disabled] is installed, or in R8-optimized Android builds unless kept with
         *   the R8 rule
         * @sample androidx.compose.ui.samples.TestModeExtensionSample
         */
        @OptIn(InternalComposeApi::class)
        @Composable
        @ReadOnlyComposable
        public fun <T : Element> current(key: CoroutineContext.Key<T>): T? =
            if (!isTestModeEnabled) null
            else {
                val context = currentComposer.applyCoroutineContext
                val testMode = context[Key]
                if (testMode != null && testMode !== Disabled) context[key] else null
            }

        /**
         * Reads the [TestMode] of [node]'s composition.
         *
         * In R8-optimized Android builds (unless kept with the R8 rule), skips checking whether
         * [node] is [attached][androidx.compose.ui.Modifier.Node.isAttached] so R8 can remove
         * test-only code.
         *
         * @param node an attached [DelegatableNode] in the composition
         * @return the [TestMode] of [node]'s composition, or `null` outside a test, when
         *   [TestMode.Disabled] is installed, or in R8-optimized Android builds unless kept with
         *   the R8 rule
         * @throws IllegalStateException if [node] is not
         *   [attached][androidx.compose.ui.Modifier.Node.isAttached]
         */
        public fun current(node: DelegatableNode): TestMode? {
            if (!isTestModeEnabled) return null
            checkPrecondition(node.node.isAttached) {
                "Cannot read TestMode because the Modifier node is not currently attached."
            }
            return node.requireOwner().coroutineContext[Key]?.takeIf { it !== Disabled }
        }

        /**
         * Reads a [TestMode.Element] for [key] from [node]'s composition coroutine context.
         *
         * In R8-optimized Android builds (unless kept with the R8 rule), skips checking whether
         * [node] is [attached][androidx.compose.ui.Modifier.Node.isAttached] so R8 can remove
         * test-only code.
         *
         * @param node an attached [DelegatableNode] in the composition
         * @param key key identifying the [TestMode.Element] to read
         * @return the [TestMode.Element] for [key], or `null` if absent, outside a test, when
         *   [TestMode.Disabled] is installed, or in R8-optimized Android builds unless kept with
         *   the R8 rule
         * @throws IllegalStateException if [node] is not
         *   [attached][androidx.compose.ui.Modifier.Node.isAttached]
         */
        public fun <T : Element> current(
            node: DelegatableNode,
            key: CoroutineContext.Key<T>,
        ): T? {
            if (!isTestModeEnabled) return null
            checkPrecondition(node.node.isAttached) {
                "Cannot read TestMode because the Modifier node is not currently attached."
            }
            val context = node.requireOwner().coroutineContext
            val testMode = context[Key]
            return if (testMode != null && testMode !== Disabled) context[key] else null
        }

        /**
         * Checks whether the composition runs under a test.
         *
         * @sample androidx.compose.ui.samples.TestModeSample
         * @return `true` if test mode is active in the composition, `false` otherwise
         */
        @Composable @ReadOnlyComposable public fun isInTestMode(): Boolean = current() != null

        /**
         * Checks whether [node]'s composition runs under a test.
         *
         * In R8-optimized Android builds (unless kept with the R8 rule), skips checking whether
         * [node] is [attached][androidx.compose.ui.Modifier.Node.isAttached] so R8 can remove
         * test-only code.
         *
         * @param node an attached [DelegatableNode] in the composition
         * @return `true` if test mode is active in [node]'s composition, `false` otherwise
         * @throws IllegalStateException if [node] is not
         *   [attached][androidx.compose.ui.Modifier.Node.isAttached]
         */
        public fun isInTestMode(node: DelegatableNode): Boolean = current(node) != null
    }
}

/**
 * `false` in builds optimized by R8, unless an app's R8 rule sets [isTestModeForceEnabled].
 *
 * WARNING: `TestModeKt`, [isTestModeEnabledDefault], and [isTestModeForceEnabled] are referenced by
 * `rules.keep` and by the public R8 opt-out rule in [TestMode]'s KDoc. Renaming or moving them
 * breaks R8 stripping or consumers relying on the documented opt-out rule.
 */
private inline val isTestModeEnabled: Boolean
    get() = isTestModeEnabledDefault || isTestModeForceEnabled

/** A consumer R8 rule makes this `false` in optimized builds, so R8 removes test-only code. */
private val isTestModeEnabledDefault = true

/** Apps can make this `true` with an R8 rule to keep [TestMode] in optimized builds. */
private val isTestModeForceEnabled = false
