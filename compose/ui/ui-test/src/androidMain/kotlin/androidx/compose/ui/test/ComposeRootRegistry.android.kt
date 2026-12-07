/*
 * Copyright 2023 The Android Open Source Project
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

import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.platform.makeSynchronizedObject
import androidx.compose.ui.test.platform.synchronized
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import java.util.Collections
import java.util.WeakHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Registry where all views implementing [ViewRootForTest] should be registered while they are
 * attached to the window. This registry is used by the testing library to query the roots' state.
 */
@Suppress("VisibleForTests")
internal class ComposeRootRegistry {

    private val lock = makeSynchronizedObject()
    private val allRoots = Collections.newSetFromMap(WeakHashMap<ViewRootForTest, Boolean>())
    private val resumedRoots = mutableSetOf<ViewRootForTest>()
    private val registryListeners = mutableSetOf<OnRegistrationChangedListener>()

    /**
     * Set of [ViewRootForTest]s that were registered right before [tearDownRegistry] was called.
     */
    private var registeredComposeRootsBeforeTearDown: Set<ViewRootForTest> = emptySet()

    /**
     * Returns the set of [ViewRootForTest]s currently registered, or the snapshot captured before
     * teardown if the registry is no longer set up.
     */
    internal fun getCurrentOrPreTearDownRoots(): Set<ViewRootForTest> {
        return synchronized(lock) {
            if (isSetUp) {
                resumedRoots.toSet().ifEmpty { getCreatedComposeRoots() }
            } else {
                registeredComposeRootsBeforeTearDown
            }
        }
    }

    /** Returns if the registry is setup to receive registrations from [ViewRootForTest]s */
    val isSetUp: Boolean
        get() = ViewRootForTest.onViewCreatedCallback == ::onViewRootCreated

    /** Sets up this registry to be notified of any [ViewRootForTest] created */
    private fun setupRegistry() {
        synchronized(lock) {
            registeredComposeRootsBeforeTearDown = emptySet()
            ViewRootForTest.onViewCreatedCallback = ::onViewRootCreated
        }
    }

    /** Cleans up the changes made by [setupRegistry]. Call this after your test has run. */
    @VisibleForTesting
    internal fun tearDownRegistry() {
        synchronized(lock) {
            registeredComposeRootsBeforeTearDown = getRegisteredComposeRoots()
            // Stop accepting new roots
            ViewRootForTest.onViewCreatedCallback = null
            // Unregister the world
            getCreatedComposeRoots().forEach { unregisterComposeRoot(it) }
            // Clear all references
            allRoots.clear()
            resumedRoots.clear()
            registryListeners.clear()
        }
    }

    /** Clears the captured roots to avoid leaking View hierarchies after the test completes. */
    internal fun clearRegisteredComposeRootsBeforeTearDown() {
        synchronized(lock) { registeredComposeRootsBeforeTearDown = emptySet() }
    }

    private fun onViewRootCreated(root: ViewRootForTest) {
        // Need to register immediately to accommodate ViewRoots that have delayed
        // setContent until they are attached to the window (e.g. popups and dialogs).
        synchronized(lock) {
            if (isSetUp) {
                allRoots.add(root)
                root.view.addOnAttachStateChangeListener(StateChangeHandler(root))
            }
        }
    }

    /**
     * Returns a copy of the set of all created [ViewRootForTest]s, including ones that are normally
     * not relevant (like those whose lifecycle state is not RESUMED). You probably need
     * [getRegisteredComposeRoots] though. Do not store any of these results, always call this
     * method again if you need access to anything in this set.
     */
    fun getCreatedComposeRoots(): Set<ViewRootForTest> {
        synchronized(lock) {
            while (true) {
                try {
                    return allRoots.toSet()
                } catch (_: ConcurrentModificationException) {
                    // A weakly referenced key may have been cleared while copying the set
                    // Keep trying until we succeed
                } catch (_: NoSuchElementException) {
                    // Same as above
                }
            }
        }
    }

    /**
     * Returns a copy of the set of all registered [ViewRootForTest]s that can be interacted with.
     * This method is almost always preferred over [getCreatedComposeRoots].
     */
    fun getRegisteredComposeRoots(): Set<ViewRootForTest> {
        return synchronized(lock) { resumedRoots.toSet() }
    }

    /**
     * Registers the [composeRoot] in this registry. Must be called from [View.onAttachedToWindow].
     */
    internal fun registerComposeRoot(composeRoot: ViewRootForTest) {
        synchronized(lock) {
            if (isSetUp && resumedRoots.add(composeRoot)) {
                dispatchOnRegistrationChanged(composeRoot, true)
            }
        }
    }

    /**
     * Unregisters the [composeRoot] from this registry. Must be called from
     * [View.onDetachedFromWindow].
     */
    internal fun unregisterComposeRoot(composeRoot: ViewRootForTest) {
        synchronized(lock) {
            if (resumedRoots.remove(composeRoot)) {
                dispatchOnRegistrationChanged(composeRoot, false)
            }
        }
    }

    inline fun <R> withRegistry(block: () -> R): R {
        try {
            setupRegistry()
            return block()
        } finally {
            tearDownRegistry()
        }
    }

    /**
     * Interface to be implemented by components that want to be notified when an [ViewRootForTest]
     * registers or unregisters at this registry.
     */
    interface OnRegistrationChangedListener {
        fun onRegistrationChanged(composeRoot: ViewRootForTest, registered: Boolean)
    }

    /**
     * Adds the given [listener], to be notified when an [ViewRootForTest] registers or unregisters.
     */
    fun addOnRegistrationChangedListener(listener: OnRegistrationChangedListener) {
        synchronized(lock) { registryListeners.add(listener) }
    }

    /** Removes the given [listener]. */
    fun removeOnRegistrationChangedListener(listener: OnRegistrationChangedListener) {
        synchronized(lock) { registryListeners.remove(listener) }
    }

    private fun dispatchOnRegistrationChanged(composeRoot: ViewRootForTest, isRegistered: Boolean) {
        synchronized(lock) { registryListeners.toList() }
            .forEach { it.onRegistrationChanged(composeRoot, isRegistered) }
    }

    private inner class StateChangeHandler(private val composeRoot: ViewRootForTest) :
        View.OnAttachStateChangeListener, LifecycleEventObserver, OnRegistrationChangedListener {
        private var removeObserver: (() -> Unit)? = null

        override fun onViewAttachedToWindow(view: View) {
            // Only add lifecycle observer. If the root is resumed,
            // the lifecycle observer will get notified.
            // TODO: This can be missing if the ComposeView is in a ViewOverlay.
            // If so, we do nothing and bail.
            val lifecycle = view.findViewTreeLifecycleOwner()?.lifecycle ?: return
            lifecycle.addObserver(this)
            // Setup a lambda to remove the observer when we're detached from the window. When
            // that happens, we won't have access to the lifecycle anymore.
            removeObserver = { lifecycle.removeObserver(this) }
        }

        override fun onViewDetachedFromWindow(view: View) {
            removeLifecycleObserver()
            // Also unregister the root, as we won't receive lifecycle events anymore
            unregisterComposeRoot()
        }

        override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
            if (event == Lifecycle.Event.ON_RESUME) {
                registerComposeRoot(composeRoot)
                // Listen to when it is unregistered: it happens
                // when the registry is torn down prematurely
                addOnRegistrationChangedListener(this)
            } else {
                unregisterComposeRoot()
            }
        }

        override fun onRegistrationChanged(composeRoot: ViewRootForTest, registered: Boolean) {
            if (composeRoot == this.composeRoot && !registered) {
                // If we are unregistered, stop observing the lifecycle
                removeLifecycleObserver()
            }
        }

        private fun unregisterComposeRoot() {
            removeOnRegistrationChangedListener(this)
            unregisterComposeRoot(composeRoot)
        }

        private fun removeLifecycleObserver() {
            // Lifecycle observers can only be added/removed on the main thread, but
            // this method can be called from any thread when the registry is torn down.
            if (Looper.myLooper() != Looper.getMainLooper()) {
                // Post at front of queue to make sure we remove
                // the observer before it can receive new events
                Handler(Looper.getMainLooper()).postAtFrontOfQueue {
                    removeLifecycleObserverMainThread()
                }
            } else {
                removeLifecycleObserverMainThread()
            }
        }

        private fun removeLifecycleObserverMainThread() {
            removeObserver?.invoke()?.also { removeObserver = null }
        }
    }
}

private val ComposeRootRegistry.hasComposeRoots: Boolean
    get() = getRegisteredComposeRoots().isNotEmpty()

private fun ComposeRootRegistry.ensureComposeRootRegistryIsSetUp() {
    check(isSetUp) {
        "Test not setup properly. Use a ComposeTestRule in your test to be able to interact " +
            "with composables. Also ensure that you are not using a ComposeTestRule " +
            "(e.g. createComposeRule) inside a ComposeUiTest scope (e.g. in runComposeUiTest " +
            "block) or any of their respective variants. Since these APIs independently " +
            "manage the test environment, use one or the other, but not both simultaneously in a " +
            "test case."
    }
}

/**
 * Waits until a compose root is registered, e.g. while an Activity is starting.
 *
 * @param atLeastOneRootExpected whether to wait for up to 2 seconds, instead of 500 milliseconds
 * @param runMainThreadWork runs the main thread's due work while waiting on the main thread
 */
internal fun ComposeRootRegistry.waitForComposeRoots(
    atLeastOneRootExpected: Boolean,
    runMainThreadWork: () -> Unit = ::runDueMainThreadWork,
) {
    ensureComposeRootRegistryIsSetUp()

    if (!hasComposeRoots) {
        val timeoutMillis =
            if (atLeastOneRootExpected) RootExpectedTimeoutMillis else NoRootExpectedTimeoutMillis
        waitUntilKeepingMainThreadRunning(timeoutMillis, runMainThreadWork) { hasComposeRoots }
    }
}

/**
 * Suspends until a compose root is registered, for at most 2 seconds, e.g. while an Activity is
 * starting. Checks for coroutine cancellation while waiting.
 *
 * @param runMainThreadWork runs the main thread's due work while waiting on the main thread
 */
internal suspend fun ComposeRootRegistry.awaitComposeRoots(
    runMainThreadWork: () -> Unit = ::runDueMainThreadWork
) {
    ensureComposeRootRegistryIsSetUp()

    val coroutineContext = currentCoroutineContext()
    coroutineContext.ensureActive()
    if (!hasComposeRoots) {
        waitUntilKeepingMainThreadRunning(RootExpectedTimeoutMillis, runMainThreadWork) {
            coroutineContext.ensureActive()
            hasComposeRoots
        }
        coroutineContext.ensureActive()
    }
}

private fun runDueMainThreadWork() {
    if (HasRobolectricFingerprint) {
        drainRobolectricMainLooperOnce()
    } else {
        runEspressoOnIdle()
    }
}

private const val RootExpectedTimeoutMillis = 2_000L
private const val NoRootExpectedTimeoutMillis = 500L
