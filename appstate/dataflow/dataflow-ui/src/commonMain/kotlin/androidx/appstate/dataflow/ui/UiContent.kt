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

package androidx.appstate.dataflow.ui

import androidx.appstate.dataflow.DataKey
import androidx.appstate.dataflow.DataflowRegistry
import androidx.appstate.dataflow.LocalDataflowRegistry
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember

/**
 * Subscribes to data of type [S] for [key] from [registry] and provides it to [content] within a
 * [UiContentScope] that can dispatch events to the active reducer for [key].
 *
 * If the reducer for [key] is not yet active, [content] immediately receives [initialValue] while
 * the reducer's first composition runs asynchronously on [registry]'s `CoroutineContext`. If the
 * reducer is already active, [content] receives its current value immediately and [initialValue] is
 * ignored.
 *
 * Recomposes [content] whenever the reducer for [key] produces new data. Automatically disposes the
 * subscription when this composable leaves the composition.
 *
 * @param S the type of data produced for [key]
 * @param key [DataKey] identifying the data in [registry]
 * @param initialValue initial value if no value has been calculated within the registry.
 * @param registry [DataflowRegistry] used to subscribe to [key] and dispatch events; defaults to
 *   the current [LocalDataflowRegistry]
 * @param content composable invoked with a [UiContentScope] bound to [key] and the latest [S] data
 */
@Composable
public fun <S : Any> UiContent(
    key: DataKey<S>,
    initialValue: S,
    registry: DataflowRegistry = LocalDataflowRegistry.current,
    content: @Composable UiContentScope.(data: S) -> Unit,
) {
    val disposableState = remember(key, registry) { registry.getState(key, initialValue) }
    DisposableEffect(disposableState) { onDispose { disposableState.dispose() } }
    val uiContentScope = remember(key, registry) { UiContentScopeImpl(key, registry) }
    uiContentScope.content(disposableState.value)
}

/**
 * Receiver scope provided inside [UiContent] for dispatching events to the active reducer
 * associated with the subscribed [DataKey].
 */
@Stable
public interface UiContentScope {
    /**
     * Synchronously dispatches [event] starting at the active reducer for this [UiContent]'s
     * [DataKey] in the [DataflowRegistry].
     *
     * Event handling will be performed on the calling thread.
     *
     * @param event the event to dispatch.
     */
    public fun sendEvent(event: Any)
}

@Stable
internal class UiContentScopeImpl(
    private val key: DataKey<*>,
    private val registry: DataflowRegistry,
) : UiContentScope {
    override fun sendEvent(event: Any) {
        registry.sendEvent(key, event)
    }
}
