/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.fragment.compose

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commitNow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.addObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

/**
 * Allows for adding a [Fragment] directly into Compose. It creates a fragment of the given class
 * and adds it to the fragment manager.
 *
 * Updating the [T] or [fragmentState] parameters will result in a new fragment instance being added
 * to the fragment manager and invoke the [onUpdate] callback with the new instance.
 *
 * @sample androidx.fragment.compose.samples.BasicAndroidFragment
 * @param modifier the modifier to be applied to the layout
 * @param fragmentState the savedState of the fragment
 * @param arguments args to be passed to the fragment
 * @param onUpdate callback that provides the created fragment
 */
@Composable
@Deprecated(
    message = "Maintained for binary compatibility. Use the overload with `maxLifecycle`.",
    level = DeprecationLevel.HIDDEN,
)
public inline fun <reified T : Fragment> AndroidFragment(
    modifier: Modifier = Modifier,
    fragmentState: FragmentState = rememberFragmentState(),
    arguments: Bundle = Bundle.EMPTY,
    noinline onUpdate: (T) -> Unit = {},
) {
    AndroidFragment(
        clazz = T::class.java,
        modifier,
        fragmentState,
        arguments,
        maxLifecycle = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value,
        onUpdate,
    )
}

/**
 * Allows for adding a [Fragment] directly into Compose. It creates a fragment of the given class
 * and adds it to the fragment manager.
 *
 * Updating the [T] or [fragmentState] parameters will result in a new fragment instance being added
 * to the fragment manager and invoke the [onUpdate] callback with the new instance.
 *
 * @sample androidx.fragment.compose.samples.BasicAndroidFragment
 * @param modifier the modifier to be applied to the layout
 * @param fragmentState the savedState of the fragment
 * @param arguments args to be passed to the fragment
 * @param maxLifecycle the max lifecycle state for the fragment
 * @param onUpdate callback that provides the created fragment
 */
@Composable
public inline fun <reified T : Fragment> AndroidFragment(
    modifier: Modifier = Modifier,
    fragmentState: FragmentState = rememberFragmentState(),
    arguments: Bundle = Bundle.EMPTY,
    maxLifecycle: Lifecycle.State =
        LocalLifecycleOwner.current.lifecycle.currentStateAsState().value,
    noinline onUpdate: (T) -> Unit = {},
) {
    AndroidFragment(
        clazz = T::class.java,
        modifier,
        fragmentState,
        arguments,
        maxLifecycle,
        onUpdate,
    )
}

/**
 * Allows for adding a [Fragment] directly into Compose. It creates a fragment of the given class
 * and adds it to the fragment manager.
 *
 * Updating the [clazz] or [fragmentState] parameters will result in a new fragment instance being
 * added to the fragment manager and invoke the [onUpdate] callback with the new instance.
 *
 * @sample androidx.fragment.compose.samples.BasicAndroidFragment
 * @param clazz fragment class to be created
 * @param modifier the modifier to be applied to the layout
 * @param fragmentState the savedState of the fragment
 * @param arguments args to be passed to the fragment
 * @param onUpdate callback that provides the created fragment
 */
@Composable
@Deprecated(
    message = "Maintained for binary compatibility. Use the overload with `maxLifecycle`.",
    level = DeprecationLevel.HIDDEN,
)
public fun <T : Fragment> AndroidFragment(
    clazz: Class<T>,
    modifier: Modifier = Modifier,
    fragmentState: FragmentState = rememberFragmentState(),
    arguments: Bundle = Bundle.EMPTY,
    onUpdate: (T) -> Unit = {},
) {
    AndroidFragment(
        clazz,
        modifier,
        fragmentState,
        arguments,
        maxLifecycle = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value,
        onUpdate,
    )
}

/**
 * Allows for adding a [Fragment] directly into Compose. It creates a fragment of the given class
 * and adds it to the fragment manager.
 *
 * Updating the [clazz] or [fragmentState] parameters will result in a new fragment instance being
 * added to the fragment manager and invoke the [onUpdate] callback with the new instance.
 *
 * @sample androidx.fragment.compose.samples.BasicAndroidFragment
 * @param clazz fragment class to be created
 * @param modifier the modifier to be applied to the layout
 * @param fragmentState the savedState of the fragment
 * @param arguments args to be passed to the fragment
 * @param maxLifecycle the max lifecycle state for the fragment
 * @param onUpdate callback that provides the created fragment
 */
@Composable
public fun <T : Fragment> AndroidFragment(
    clazz: Class<T>,
    modifier: Modifier = Modifier,
    fragmentState: FragmentState = rememberFragmentState(),
    arguments: Bundle = Bundle.EMPTY,
    maxLifecycle: Lifecycle.State =
        LocalLifecycleOwner.current.lifecycle.currentStateAsState().value,
    onUpdate: (T) -> Unit = {},
) {
    val updateCallback = rememberUpdatedState(onUpdate)
    val view = LocalView.current
    val fragmentManager = remember(view) { FragmentManager.findFragmentManager(view) }
    var containerKey by rememberSaveable { mutableIntStateOf(View.NO_ID) }
    val context = LocalContext.current
    val containerFactory = remember { FragmentContainerViewFactory { containerKey } }
    AndroidView(factory = containerFactory, modifier)

    DisposableEffect(fragmentManager, containerFactory, clazz, fragmentState) {
        if (containerKey == View.NO_ID) {
            // Generate a view ID and save it in rememberSaveable.
            var id = View.generateViewId()
            // Skip any ID already occupied by a restored fragment to avoid clashing IDs.
            while (fragmentManager.findFragmentById(id) != null) {
                id = View.generateViewId()
            }
            containerKey = id
            containerFactory.container.id = id
        }
        var removeEvenIfStateIsSaved = false
        val fragment =
            fragmentManager.findFragmentById(containerFactory.container.id)
                ?: fragmentManager.fragmentFactory
                    .instantiate(context.classLoader, clazz.name)
                    .apply {
                        setInitialSavedState(fragmentState.state.value)
                        setArguments(arguments)
                        val transaction =
                            fragmentManager
                                .beginTransaction()
                                .setReorderingAllowed(true)
                                .add(containerFactory.container, this, "$containerKey")
                        if (maxLifecycle.isAtLeast(Lifecycle.State.CREATED)) {
                            transaction.setMaxLifecycle(this, maxLifecycle)
                        }
                        if (fragmentManager.isStateSaved) {
                            // If the state is saved when we add the fragment,
                            // we want to remove the Fragment in onDispose
                            // if isStateSaved never becomes true for the lifetime
                            // of this AndroidFragment - we use a LifecycleObserver
                            // on the Fragment as a proxy for that signal
                            removeEvenIfStateIsSaved = true
                            lifecycle.addObserver { _, event ->
                                if (event.targetState.isAtLeast(Lifecycle.State.STARTED)) {
                                    removeEvenIfStateIsSaved = false
                                    lifecycle.removeObserver(this)
                                }
                            }
                            transaction.commitNowAllowingStateLoss()
                        } else {
                            transaction.commitNow()
                        }
                    }
        fragmentManager.onContainerAvailable(containerFactory.container)
        @Suppress("UNCHECKED_CAST") updateCallback.value(fragment as T)
        onDispose {
            // TODO(b/596130234): Reevaluate guard once movableContentOf no longer invokes
            // onDispose after the hosting ComposeView and its FragmentManager have been destroyed.
            // Only save state and remove the Fragment if it is still active in this
            // FragmentManager.
            if (
                !fragmentManager.isDestroyed &&
                    fragment.isAdded &&
                    fragmentManager.findFragmentById(containerFactory.container.id) === fragment
            ) {
                val state = fragmentManager.saveFragmentInstanceState(fragment)
                fragmentState.state.value = state
                if (removeEvenIfStateIsSaved) {
                    // The Fragment was added when the state was saved and
                    // isStateSaved never became true for the lifetime of this
                    // AndroidFragment, so we unconditionally remove it here
                    fragmentManager.commitNow(allowStateLoss = true) { remove(fragment) }
                } else if (!fragmentManager.isStateSaved) {
                    // If the state isn't saved, that means that some state change
                    // has removed this Composable from the hierarchy
                    fragmentManager.commitNow { remove(fragment) }
                }
            }
        }
    }

    DisposableEffect(maxLifecycle) {
        val fragment = fragmentManager.findFragmentById(containerFactory.container.id)
        if (
            fragment != null &&
                fragment.isAdded &&
                !fragmentManager.isDestroyed &&
                !fragmentManager.isStateSaved &&
                maxLifecycle.isAtLeast(Lifecycle.State.CREATED)
        ) {
            fragmentManager.commitNow {
                setReorderingAllowed(true)
                setMaxLifecycle(fragment, maxLifecycle)
            }
        }
        onDispose {}
    }
}

private class FragmentContainerViewFactory(private val containerId: () -> Int) : (Context) -> View {

    // Backing field that stores the last created container
    // that is assumed to be created always before it is access
    // via the container property
    private var lastCreatedContainer: FragmentContainerView? = null

    val container: FragmentContainerView
        get() =
            checkNotNull(lastCreatedContainer) {
                "AndroidView has not created a container for ${containerId()} yet"
            }

    override operator fun invoke(context: Context) =
        FragmentContainerView(context).also { container ->
            container.id = containerId()
            lastCreatedContainer = container
        }
}
