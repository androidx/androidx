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

package androidx.navigation.compose

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavigatorState
import androidx.navigationevent.testing.TestNavigationEventDispatcherOwner
import androidx.savedstate.SavedState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavHostEventHandlerTest {

    private class FakeNavigatorState : NavigatorState() {
        override fun createBackStackEntry(
            destination: NavDestination,
            arguments: SavedState?,
        ): NavBackStackEntry = NavBackStackEntry.create(null, destination, arguments)
    }

    @Test
    fun navigateSynchronouslyEnablesBackHandlerAndUpdatesHistory() {
        val navigator = ComposeNavigator()
        val state = FakeNavigatorState()
        navigator.onAttach(state)

        val first =
            state.createBackStackEntry(
                navigator.createDestination().apply { route = "first" },
                null,
            )
        val second =
            state.createBackStackEntry(
                navigator.createDestination().apply { route = "second" },
                null,
            )
        navigator.navigate(listOf(first), null, null)

        val owner = TestNavigationEventDispatcherOwner()
        val handler = NavHostEventHandler(navigator)
        handler.setStarted(true)
        owner.navigationEventDispatcher.addHandler(handler)
        handler.startListening()

        assertFalse(owner.navigationEventInput.hasEnabledHandlers)

        // Navigate without waiting for a Compose recomposition or SideEffect.
        navigator.navigate(listOf(second), null, null)

        assertTrue(owner.navigationEventInput.hasEnabledHandlers)
        val history = owner.navigationEventDispatcher.history.value
        assertEquals(1, history.currentIndex)
        assertEquals(2, history.mergedHistory.size)
        assertEquals(
            "first",
            (history.mergedHistory[0] as NavBackStackEntryInfo).visibleEntry?.destination?.route,
        )
        assertEquals(
            "second",
            (history.mergedHistory[1] as NavBackStackEntryInfo).visibleEntry?.destination?.route,
        )

        // Immediate system back should pop second instead of invoking fallback.
        owner.navigationEventInput.backCompleted()
        assertEquals(listOf(first), navigator.backStack.value)
        assertEquals(0, owner.onBackCompletedFallbackInvocations)
        assertFalse(owner.navigationEventInput.hasEnabledHandlers)

        handler.stopListening()
        handler.remove()
    }

    @Test
    fun popBackStackSynchronouslyDisablesBackHandler() {
        val navigator = ComposeNavigator()
        val state = FakeNavigatorState()
        navigator.onAttach(state)

        val first =
            state.createBackStackEntry(
                navigator.createDestination().apply { route = "first" },
                null,
            )
        val second =
            state.createBackStackEntry(
                navigator.createDestination().apply { route = "second" },
                null,
            )
        navigator.navigate(listOf(first, second), null, null)

        val owner = TestNavigationEventDispatcherOwner()
        val handler = NavHostEventHandler(navigator)
        handler.setStarted(true)
        owner.navigationEventDispatcher.addHandler(handler)
        handler.startListening()

        assertTrue(owner.navigationEventInput.hasEnabledHandlers)

        // Pop back to a single entry without recomposition.
        navigator.popBackStack(second, false)

        assertFalse(owner.navigationEventInput.hasEnabledHandlers)
        owner.navigationEventInput.backCompleted()
        assertEquals(1, owner.onBackCompletedFallbackInvocations)

        handler.stopListening()
        handler.remove()
    }

    @Test
    fun stoppedHandlerRemainsDisabledAcrossNavigateUntilStarted() {
        val navigator = ComposeNavigator()
        val state = FakeNavigatorState()
        navigator.onAttach(state)

        val first =
            state.createBackStackEntry(
                navigator.createDestination().apply { route = "first" },
                null,
            )
        val second =
            state.createBackStackEntry(
                navigator.createDestination().apply { route = "second" },
                null,
            )
        navigator.navigate(listOf(first), null, null)

        val owner = TestNavigationEventDispatcherOwner()
        val handler = NavHostEventHandler(navigator)
        owner.navigationEventDispatcher.addHandler(handler)
        handler.startListening()

        // Navigate while stopped should not enable back handling.
        navigator.navigate(listOf(second), null, null)
        assertFalse(owner.navigationEventInput.hasEnabledHandlers)

        // Starting the lifecycle enables back handling using the latest back stack.
        handler.setStarted(true)
        assertTrue(owner.navigationEventInput.hasEnabledHandlers)

        // Stopping disables it again even with 2 entries on the stack.
        handler.setStarted(false)
        assertFalse(owner.navigationEventInput.hasEnabledHandlers)

        handler.stopListening()
        handler.remove()
    }
}
