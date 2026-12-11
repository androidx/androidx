/*
 * Copyright 2025 The Android Open Source Project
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

@file:JvmName("NavDisplayKt")
@file:JvmMultifileClass

package androidx.navigation3.ui

import androidx.collection.mutableObjectFloatMapOf
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.DeferredAnimatedContent
import androidx.compose.animation.MutableContentTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.DeferredTransitionState
import androidx.compose.animation.core.rememberDeferredTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachReversed
import androidx.compose.ui.util.fastMap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigation3.runtime.MetadataScope
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavMetadataKey
import androidx.navigation3.runtime.get
import androidx.navigation3.runtime.metadata
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.LocalCurrentScene
import androidx.navigation3.scene.LocalEntriesToExcludeFromCurrentScene
import androidx.navigation3.scene.NavigationBackHandler
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneDecoratorStrategy
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.scene.SceneState
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberNavigationEventState
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay.popTransitionSpec
import androidx.navigation3.ui.NavDisplay.predictivePopTransformSpec
import androidx.navigation3.ui.NavDisplay.predictivePopTransitionSpec
import androidx.navigation3.ui.NavDisplay.transitionSpec
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventTransitionState.InProgress
import androidx.navigationevent.compose.NavigationEventState
import kotlin.jvm.JvmMultifileClass
import kotlin.jvm.JvmName
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.filter

/** Object that indicates the features that can be handled by the [NavDisplay] */
public object NavDisplay {
    /**
     * The key for [NavEntry.metadata] or [Scene.metadata] to notify the [NavDisplay] of how the
     * content should be animated when adding to the backstack.
     *
     * **IMPORTANT** [NavDisplay] only looks at the [Scene.metadata] to determine the final
     * [ContentTransform]. It is the responsibility of the [Scene.metadata] to decide which
     * [ContentTransform] to return, whether that be from the [NavEntry.metadata] or something
     * custom.
     *
     * **HOW TO USE** Within the [metadata] DSL, invoke [MetadataScope.put] and pass [TransitionKey]
     * as the key. The `value: AnimatedContentTransitionScope<Scene<*>>.() -> ContentTransform?`
     * should be the [ContentTransform] to be used when adding to the backstack.
     *
     * @sample androidx.navigation3.ui.samples.SceneOverrideEntryTransitionsSample
     */
    public object TransitionKey :
        NavMetadataKey<AnimatedContentTransitionScope<Scene<*>>.() -> ContentTransform>

    /**
     * The key for [NavEntry.metadata] or [Scene.metadata] to notify the [NavDisplay] of how the
     * content should be animated when popping from backstack with a back press or after a
     * predictive back gesture is committed.
     *
     * **IMPORTANT** [NavDisplay] only looks at the [Scene.metadata] to determine the final
     * [ContentTransform]. It is the responsibility of the [Scene.metadata] to decide which
     * [ContentTransform] to return, whether that be from the [NavEntry.metadata] or something
     * custom.
     *
     * **HOW TO USE** Within the [metadata] DSL, invoke [MetadataScope.put] and pass
     * [PopTransitionKey] as the key. The `value: AnimatedContentTransitionScope<Scene<*>>.() ->
     * ContentTransform?` should be the [ContentTransform] to be used when popping from the
     * backstack.
     *
     * @sample androidx.navigation3.ui.samples.SceneOverrideEntryTransitionsSample
     */
    public object PopTransitionKey :
        NavMetadataKey<AnimatedContentTransitionScope<Scene<*>>.() -> ContentTransform>

    /**
     * The key for [NavEntry.metadata] or [Scene.metadata] to notify the [NavDisplay] to animate the
     * content with a [ContentTransform] during a predictive back gesture. Handovers to the
     * transition defined with [PopTransitionKey] when the back gesture is committed.
     *
     * **IMPORTANT** [NavDisplay] only looks at the [Scene.metadata] to determine the final
     * [ContentTransform]. It is the responsibility of the [Scene.metadata] to decide which
     * [ContentTransform] to return, whether that be from the [NavEntry.metadata] or something
     * custom. When both [PredictivePopTransformKey] and [PredictivePopTransitionKey] are present in
     * [Scene.metadata], [PredictivePopTransformKey] takes precedence.
     *
     * **HOW TO USE** Within the [metadata] DSL, invoke [MetadataScope.put] and pass
     * [PredictivePopTransitionKey] as the key. The `value:
     * AnimatedContentTransitionScope<Scene<*>>.(Int) -> ContentTransform?` should be the
     * [ContentTransform] to be used when popping from backstack using a Predictive back gesture.
     *
     * @sample androidx.navigation3.ui.samples.SceneOverrideEntryTransitionsSample
     */
    public object PredictivePopTransitionKey :
        NavMetadataKey<
            AnimatedContentTransitionScope<Scene<*>>.(
                @NavigationEvent.SwipeEdge Int
            ) -> ContentTransform?
        >

    /**
     * The key for [NavEntry.metadata] or [Scene.metadata] to notify the [NavDisplay] to animate the
     * content with a [MutableContentTransform] during a predictive back gesture. Handovers to the
     * transition defined with [PopTransitionKey] when the back gesture is committed.
     *
     * **IMPORTANT** [NavDisplay] only looks at the [Scene.metadata] to determine the final
     * [MutableContentTransform]. It is the responsibility of the [Scene.metadata] to decide which
     * [MutableContentTransform] to return, whether that be from the [NavEntry.metadata] or
     * something custom. When both [PredictivePopTransformKey] and [PredictivePopTransitionKey] are
     * present in [Scene.metadata], [PredictivePopTransformKey] takes precedence.
     *
     * **HOW TO USE** Within the [metadata] DSL, invoke [MetadataScope.put] with
     * [PredictivePopTransformKey] and provide an `AnimatedContentTransitionScope<Scene<*>>.(
     * backEvent: () -> NavigationEvent) -> MutableContentTransform?` lambda.
     *
     * @sample androidx.navigation3.ui.samples.ScenePredictivePopTransformSample
     */
    public object PredictivePopTransformKey :
        NavMetadataKey<
            AnimatedContentTransitionScope<Scene<*>>.(
                backEvent: () -> NavigationEvent
            ) -> MutableContentTransform?
        >

    /**
     * Function to be called on the [NavEntry.metadata] or [Scene.metadata] to notify the
     * [NavDisplay] of how the content should be animated using the provided [ContentTransform].
     *
     * **IMPORTANT** [NavDisplay] only looks at the [Scene.metadata] to determine the
     * [transitionSpec], it is the responsibility of the [Scene.metadata] to decide which
     * [transitionSpec] to return, whether that be from the [NavEntry.metadata] or something custom.
     *
     * @param transitionSpec the [ContentTransform] to be used when adding to the backstack. If this
     *   is null, the transition will fallback to the transition set on the [NavDisplay]
     */
    public fun transitionSpec(
        transitionSpec: AnimatedContentTransitionScope<Scene<*>>.() -> ContentTransform?
    ): Map<String, Any> = mapOf(TRANSITION_SPEC.toString() to transitionSpec)

    /**
     * Function to be called on the [NavEntry.metadata] or [Scene.metadata] to notify the
     * [NavDisplay] that, when popping from backstack, the content should be animated using the
     * provided [ContentTransform].
     *
     * **IMPORTANT** [NavDisplay] only looks at the [Scene.metadata] to determine the
     * [popTransitionSpec], it is the responsibility of the [Scene.metadata] to decide which
     * [popTransitionSpec] to return, whether that be from the [NavEntry.metadata] or something
     * custom.
     *
     * @param popTransitionSpec the [ContentTransform] to be used when popping from backstack. If
     *   this is null, the transition will fallback to the transition set on the [NavDisplay]
     */
    public fun popTransitionSpec(
        popTransitionSpec: AnimatedContentTransitionScope<Scene<*>>.() -> ContentTransform?
    ): Map<String, Any> = mapOf(POP_TRANSITION_SPEC.toString() to popTransitionSpec)

    /**
     * Function to be called on the [NavEntry.metadata] or [Scene.metadata] to notify the
     * [NavDisplay] that, when popping from backstack using a Predictive back gesture, the content
     * should be animated using the provided [ContentTransform].
     *
     * **IMPORTANT** [NavDisplay] only looks at the [Scene.metadata] to determine the
     * [predictivePopTransitionSpec], it is the responsibility of the [Scene.metadata] to decide
     * which [predictivePopTransitionSpec] to return, whether that be from the [NavEntry.metadata]
     * or something custom.
     *
     * @param predictivePopTransitionSpec the [ContentTransform] to be used when popping from
     *   backStack with predictive back gesture. If this is null, the transition will fallback to
     *   the transition set on the [NavDisplay]
     */
    public fun predictivePopTransitionSpec(
        predictivePopTransitionSpec:
            AnimatedContentTransitionScope<Scene<*>>.(
                @NavigationEvent.SwipeEdge Int
            ) -> ContentTransform?
    ): Map<String, Any> =
        mapOf(PREDICTIVE_POP_TRANSITION_SPEC.toString() to predictivePopTransitionSpec)

    /**
     * Function to be called on the [NavEntry.metadata] or [Scene.metadata] to notify the
     * [NavDisplay] that, during a predictive back gesture, the content should be animated using the
     * provided [MutableContentTransform].
     *
     * **IMPORTANT** [NavDisplay] only looks at the [Scene.metadata] to determine the
     * [predictivePopTransformSpec], it is the responsibility of the [Scene.metadata] to decide
     * which [predictivePopTransformSpec] to return, whether that be from the [NavEntry.metadata] or
     * something custom.
     *
     * @param predictivePopTransformSpec the [MutableContentTransform] to be used during a
     *   predictive back gesture. If this is null, transition will fallback to
     *   [PredictivePopTransitionKey] or the [NavDisplay] default
     * @return a metadata map containing the [predictivePopTransformSpec]
     * @sample androidx.navigation3.ui.samples.ScenePredictivePopTransformSample
     */
    public fun predictivePopTransformSpec(
        predictivePopTransformSpec:
            AnimatedContentTransitionScope<Scene<*>>.(
                backEvent: () -> NavigationEvent
            ) -> MutableContentTransform?
    ): Map<String, Any> =
        mapOf(PREDICTIVE_POP_TRANSFORM_SPEC.toString() to predictivePopTransformSpec)

    internal val TRANSITION_SPEC = TransitionKey
    internal val POP_TRANSITION_SPEC = PopTransitionKey
    internal val PREDICTIVE_POP_TRANSITION_SPEC = PredictivePopTransitionKey
    internal val PREDICTIVE_POP_TRANSFORM_SPEC = PredictivePopTransformKey
}

/**
 * A nav display that renders and animates between different [Scene]s, each of which can render one
 * or more [NavEntry]s.
 *
 * The [Scene]s are calculated with the given [SceneStrategy], which may be an assembled delegated
 * chain of [SceneStrategy]s. If no [Scene] is calculated, the fallback will be to a
 * [SinglePaneSceneStrategy].
 *
 * It is allowable for different [Scene]s to render the same [NavEntry]s, perhaps on some conditions
 * as determined by the [sceneStrategy] based on window size, form factor, other arbitrary logic.
 *
 * If this happens, and these [Scene]s are rendered at the same time due to animation or predictive
 * back, then the content for the [NavEntry] will only be rendered in the most recent [Scene] that
 * is the target for being the current scene as determined by [sceneStrategy]. This enforces a
 * unique invocation of each [NavEntry], even if it is displayable by two different [Scene]s.
 *
 * By default, AnimatedContent transitions are prioritized in this order:
 * ```
 * transitioning [NavEntry.metadata] > current [Scene.metadata] > NavDisplay defaults
 * ```
 *
 * However, a [Scene.metadata] does have the ability to override [NavEntry.metadata]. Nevertheless,
 * the final fallback will always be the NavDisplay's default transitions.
 *
 * @param backStack the collection of keys that represents the state that needs to be handled
 * @param modifier the modifier to be applied to the layout.
 * @param contentAlignment The [Alignment] of the [AnimatedContent]
 * @param onBack a callback for handling system back press. By default, this pops a single item off
 *   of the given back stack if it is a [MutableList], otherwise you should provide this parameter.
 * @param entryDecorators list of [NavEntryDecorator] to add information to the entry content
 * @param sceneStrategy the [SceneStrategy] to determine which scene to render a list of entries.
 * @param sizeTransform the [SizeTransform] for the [AnimatedContent].
 * @param transitionSpec Default [ContentTransform] when navigating to [NavEntry]s.
 * @param popTransitionSpec Default [ContentTransform] when popping [NavEntry]s.
 * @param predictivePopTransitionSpec Default [ContentTransform] when popping with predictive back
 *   [NavEntry]s.
 * @param entryProvider lambda used to construct each possible [NavEntry]
 * @sample androidx.navigation3.ui.samples.SceneNav
 * @sample androidx.navigation3.ui.samples.SceneNavSharedElementSample
 */
@Deprecated(
    message =
        "Deprecated in favor of NavDisplay that supports sharedTransitionScope and takes " +
            "a List<SceneStrategy>",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun <T : Any> NavDisplay(
    backStack: List<T>,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    onBack: () -> Unit = {
        if (backStack is MutableList<T>) {
            backStack.removeLastOrNull()
        }
    },
    entryDecorators: List<NavEntryDecorator<T>> =
        listOf(rememberSaveableStateHolderNavEntryDecorator()),
    sceneStrategy: SceneStrategy<T> = SinglePaneSceneStrategy(),
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    predictivePopTransitionSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform =
        defaultPredictivePopTransitionSpec(),
    entryProvider: (key: T) -> NavEntry<T>,
) {
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        contentAlignment = contentAlignment,
        onBack = onBack,
        entryDecorators = entryDecorators,
        sceneStrategies = listOf(sceneStrategy),
        sharedTransitionScope = null,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = resolvePredictivePopTransformSpec(predictivePopTransitionSpec),
        entryProvider = entryProvider,
    )
}

/**
 * A nav display that renders and animates between different [Scene]s, each of which can render one
 * or more [NavEntry]s.
 *
 * The [Scene]s are calculated with the given list of [SceneStrategy] in the order of the list. If
 * no [Scene] is calculated, the fallback will be to a [SinglePaneSceneStrategy].
 *
 * It is allowable for different [Scene]s to render the same [NavEntry]s, perhaps on some conditions
 * as determined by the [sceneStrategies] based on window size, form factor, other arbitrary logic.
 *
 * If this happens, and these [Scene]s are rendered at the same time due to animation or predictive
 * back, then the content for the [NavEntry] will only be rendered in the most recent [Scene] that
 * is the target for being the current scene as determined by [sceneStrategies]. This enforces a
 * unique invocation of each [NavEntry], even if it is displayable by two different [Scene]s.
 *
 * By default, AnimatedContent transitions are prioritized in this order:
 * ```
 * transitioning [NavEntry.metadata] > current [Scene.metadata] > NavDisplay defaults
 * ```
 *
 * However, a [Scene.metadata] does have the ability to override [NavEntry.metadata]. Nevertheless,
 * the final fallback will always be the NavDisplay's default transitions.
 *
 * @param backStack the collection of keys that represents the state that needs to be handled
 * @param predictivePopTransitionSpec Default [ContentTransform] when popping with predictive back
 *   [NavEntry]s.
 * @param modifier the modifier to be applied to the layout.
 * @param contentAlignment The [Alignment] of the [AnimatedContent]
 * @param onBack a callback for handling system back press. By default, this pops a single item off
 *   of the given back stack if it is a [MutableList], otherwise you should provide this parameter.
 * @param entryDecorators list of [NavEntryDecorator] to add information to the entry content
 * @param sceneStrategies the list of [SceneStrategy] to determine which scene to render a list of
 *   entries.
 * @param sceneDecoratorStrategies list of [SceneDecoratorStrategy] to add content to the scene.
 * @param sharedTransitionScope the [SharedTransitionScope] to allow transitions between scenes.
 * @param sizeTransform the [SizeTransform] for the [AnimatedContent].
 * @param transitionSpec Default [ContentTransform] when navigating to [NavEntry]s.
 * @param popTransitionSpec Default [ContentTransform] when popping [NavEntry]s.
 * @param entryProvider lambda used to construct each possible [NavEntry]
 * @sample androidx.navigation3.ui.samples.SceneNav
 * @sample androidx.navigation3.ui.samples.SceneNavSharedEntrySample
 * @sample androidx.navigation3.ui.samples.SceneNavSharedElementSample
 */
@Composable
public fun <T : Any> NavDisplay(
    backStack: List<T>,
    predictivePopTransitionSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    onBack: () -> Unit = {
        if (backStack is MutableList<T>) {
            backStack.removeLastOrNull()
        }
    },
    entryDecorators: List<NavEntryDecorator<T>> =
        listOf(rememberSaveableStateHolderNavEntryDecorator()),
    sceneStrategies: List<SceneStrategy<T>> = listOf(SinglePaneSceneStrategy()),
    sceneDecoratorStrategies: List<SceneDecoratorStrategy<T>> = emptyList(),
    sharedTransitionScope: SharedTransitionScope? = null,
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    entryProvider: (key: T) -> NavEntry<T>,
) {
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        contentAlignment = contentAlignment,
        onBack = onBack,
        entryDecorators = entryDecorators,
        sceneStrategies = sceneStrategies,
        sceneDecoratorStrategies = sceneDecoratorStrategies,
        sharedTransitionScope = sharedTransitionScope,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = { backEvent ->
            predictivePopTransitionSpec(backEvent().swipeEdge).toMutableTransform {
                backEvent().progress
            }
        },
        entryProvider = entryProvider,
    )
}

@Deprecated(
    message = "Deprecated in favor of NavDisplay that supports predictivePopTransformSpec",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun <T : Any> NavDisplay(
    backStack: List<T>,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    onBack: () -> Unit = {
        if (backStack is MutableList<T>) {
            backStack.removeLastOrNull()
        }
    },
    entryDecorators: List<NavEntryDecorator<T>> =
        listOf(rememberSaveableStateHolderNavEntryDecorator()),
    sceneStrategies: List<SceneStrategy<T>> = listOf(SinglePaneSceneStrategy()),
    sceneDecoratorStrategies: List<SceneDecoratorStrategy<T>> = emptyList(),
    sharedTransitionScope: SharedTransitionScope? = null,
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    predictivePopTransitionSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform =
        defaultPredictivePopTransitionSpec(),
    entryProvider: (key: T) -> NavEntry<T>,
) {
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        contentAlignment = contentAlignment,
        onBack = onBack,
        entryDecorators = entryDecorators,
        sceneStrategies = sceneStrategies,
        sceneDecoratorStrategies = sceneDecoratorStrategies,
        sharedTransitionScope = sharedTransitionScope,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = resolvePredictivePopTransformSpec(predictivePopTransitionSpec),
        entryProvider = entryProvider,
    )
}

/**
 * A nav display that renders and animates between different [Scene]s, each of which can render one
 * or more [NavEntry]s.
 *
 * The [Scene]s are calculated with the given list of [SceneStrategy] in the order of the list. If
 * no [Scene] is calculated, the fallback will be to a [SinglePaneSceneStrategy].
 *
 * It is allowable for different [Scene]s to render the same [NavEntry]s, perhaps on some conditions
 * as determined by the [sceneStrategies] based on window size, form factor, other arbitrary logic.
 *
 * If this happens, and these [Scene]s are rendered at the same time due to animation or predictive
 * back, then the content for the [NavEntry] will only be rendered in the most recent [Scene] that
 * is the target for being the current scene as determined by [sceneStrategies]. This enforces a
 * unique invocation of each [NavEntry], even if it is displayable by two different [Scene]s.
 *
 * By default, AnimatedContent transitions are prioritized in this order:
 * ```
 * transitioning [NavEntry.metadata] > current [Scene.metadata] > NavDisplay defaults
 * ```
 *
 * However, a [Scene.metadata] does have the ability to override [NavEntry.metadata]. Nevertheless,
 * the final fallback will always be the NavDisplay's default transitions.
 *
 * @param backStack the collection of keys that represents the state that needs to be handled
 * @param modifier the modifier to be applied to the layout.
 * @param contentAlignment The [Alignment] of the [AnimatedContent]
 * @param onBack a callback for handling system back press. By default, this pops a single item off
 *   of the given back stack if it is a [MutableList], otherwise you should provide this parameter.
 * @param entryDecorators list of [NavEntryDecorator] to add information to the entry content
 * @param sceneStrategies the list of [SceneStrategy] to determine which scene to render a list of
 *   entries.
 * @param sceneDecoratorStrategies list of [SceneDecoratorStrategy] to add content to the scene.
 * @param sharedTransitionScope the [SharedTransitionScope] to allow transitions between scenes.
 * @param sizeTransform the [SizeTransform] for the [AnimatedContent].
 * @param transitionSpec Default [ContentTransform] when navigating to [NavEntry]s.
 * @param popTransitionSpec Default [ContentTransform] when popping [NavEntry]s.
 * @param predictivePopTransformSpec Default [MutableContentTransform] when popping with predictive
 *   back [NavEntry]s.
 * @param entryProvider lambda used to construct each possible [NavEntry]
 * @sample androidx.navigation3.ui.samples.SceneNav
 * @sample androidx.navigation3.ui.samples.SceneNavSharedEntrySample
 * @sample androidx.navigation3.ui.samples.SceneNavSharedElementSample
 * @sample androidx.navigation3.ui.samples.ScenePredictivePopTransformSample
 */
@JvmName("NavDisplayTransform")
@Composable
public fun <T : Any> NavDisplay(
    backStack: List<T>,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    onBack: () -> Unit = {
        if (backStack is MutableList<T>) {
            backStack.removeLastOrNull()
        }
    },
    entryDecorators: List<NavEntryDecorator<T>> =
        listOf(rememberSaveableStateHolderNavEntryDecorator()),
    sceneStrategies: List<SceneStrategy<T>> = listOf(SinglePaneSceneStrategy()),
    sceneDecoratorStrategies: List<SceneDecoratorStrategy<T>> = emptyList(),
    sharedTransitionScope: SharedTransitionScope? = null,
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    predictivePopTransformSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            backEvent: () -> NavigationEvent
        ) -> MutableContentTransform =
        defaultPredictivePopTransformSpec(),
    entryProvider: (key: T) -> NavEntry<T>,
) {
    require(backStack.isNotEmpty()) { "NavDisplay backstack cannot be empty" }

    val entries =
        rememberDecoratedNavEntries(
            backStack = backStack,
            entryDecorators = entryDecorators,
            entryProvider = entryProvider,
        )

    NavDisplay(
        entries = entries,
        sceneStrategies = sceneStrategies,
        sceneDecoratorStrategies = sceneDecoratorStrategies,
        sharedTransitionScope = sharedTransitionScope,
        modifier = modifier,
        contentAlignment = contentAlignment,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = predictivePopTransformSpec,
        onBack = onBack,
    )
}

/**
 * A nav display that renders and animates between different [Scene]s, each of which can render one
 * or more [NavEntry]s.
 *
 * The [Scene]s are calculated with the given [SceneStrategy], which may be an assembled delegated
 * chain of [SceneStrategy]s. If no [Scene] is calculated, the fallback will be to a
 * [SinglePaneSceneStrategy].
 *
 * It is allowable for different [Scene]s to render the same [NavEntry]s, perhaps on some conditions
 * as determined by the [sceneStrategy] based on window size, form factor, other arbitrary logic.
 *
 * If this happens, and these [Scene]s are rendered at the same time due to animation or predictive
 * back, then the content for the [NavEntry] will only be rendered in the most recent [Scene] that
 * is the target for being the current scene as determined by [sceneStrategy]. This enforces a
 * unique invocation of each [NavEntry], even if it is displayable by two different [Scene]s.
 *
 * By default, AnimatedContent transitions are prioritized in this order:
 * ```
 * transitioning [NavEntry.metadata] > current [Scene.metadata] > NavDisplay defaults
 * ```
 *
 * However, a [Scene.metadata] does have the ability to override [NavEntry.metadata]. Nevertheless,
 * the final fallback will always be the NavDisplay's default transitions.
 *
 * **WHEN TO USE** This overload can be used when you need to switch between different backStacks
 * and each with their own separate decorator states, or when you want to concatenate backStacks and
 * their states to form a larger backstack.
 *
 * **HOW TO USE** The [entries] can first be created via [rememberDecoratedNavEntries] in order to
 * associate a backStack with a particular set of states.
 *
 * @param entries the list of [NavEntry] built from a backStack. The entries can be created from a
 *   backStack decorated with [NavEntryDecorator] via [rememberDecoratedNavEntries].
 * @param modifier the modifier to be applied to the layout.
 * @param contentAlignment The [Alignment] of the [AnimatedContent]
 * @param sceneStrategy the [SceneStrategy] to determine which scene to render a list of entries.
 * @param sizeTransform the [SizeTransform] for the [AnimatedContent].
 * @param transitionSpec Default [ContentTransform] when navigating to [NavEntry]s.
 * @param popTransitionSpec Default [ContentTransform] when popping [NavEntry]s.
 * @param predictivePopTransitionSpec Default [ContentTransform] when popping with predictive back
 *   [NavEntry]s.
 * @param onBack a callback for handling system back press.
 * @sample androidx.navigation3.ui.samples.MultipleBackStackSample
 * @sample androidx.navigation3.ui.samples.ConcatenatedBackStackSample
 * @see [rememberDecoratedNavEntries]
 */
@Deprecated(
    message =
        "Deprecated in favor of NavDisplay that supports sharedTransitionScope and takes " +
            "a List<SceneStrategy>",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun <T : Any> NavDisplay(
    entries: List<NavEntry<T>>,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    sceneStrategy: SceneStrategy<T> = SinglePaneSceneStrategy(),
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    predictivePopTransitionSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform =
        defaultPredictivePopTransitionSpec(),
    onBack: () -> Unit,
) {
    NavDisplay(
        entries = entries,
        sceneStrategies = listOf(sceneStrategy),
        sharedTransitionScope = null,
        modifier = modifier,
        contentAlignment = contentAlignment,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = resolvePredictivePopTransformSpec(predictivePopTransitionSpec),
        onBack = onBack,
    )
}

/**
 * A nav display that renders and animates between different [Scene]s, each of which can render one
 * or more [NavEntry]s.
 *
 * The [Scene]s are calculated with the given list of [SceneStrategy] in the order of the list. If
 * no [Scene] is calculated, the fallback will be to a [SinglePaneSceneStrategy].
 *
 * It is allowable for different [Scene]s to render the same [NavEntry]s, perhaps on some conditions
 * as determined by the [sceneStrategies] based on window size, form factor, other arbitrary logic.
 *
 * If this happens, and these [Scene]s are rendered at the same time due to animation or predictive
 * back, then the content for the [NavEntry] will only be rendered in the most recent [Scene] that
 * is the target for being the current scene as determined by [sceneStrategies]. This enforces a
 * unique invocation of each [NavEntry], even if it is displayable by two different [Scene]s.
 *
 * By default, AnimatedContent transitions are prioritized in this order:
 * ```
 * transitioning [NavEntry.metadata] > current [Scene.metadata] > NavDisplay defaults
 * ```
 *
 * However, a [Scene.metadata] does have the ability to override [NavEntry.metadata]. Nevertheless,
 * the final fallback will always be the NavDisplay's default transitions.
 *
 * **WHEN TO USE** This overload can be used when you need to switch between different backStacks
 * and each with their own separate decorator states, or when you want to concatenate backStacks and
 * their states to form a larger backstack.
 *
 * **HOW TO USE** The [entries] can first be created via [rememberDecoratedNavEntries] in order to
 * associate a backStack with a particular set of states.
 *
 * @param entries the list of [NavEntry] built from a backStack. The entries can be created from a
 *   backStack decorated with [NavEntryDecorator] via [rememberDecoratedNavEntries].
 * @param predictivePopTransitionSpec Default [ContentTransform] when popping with predictive back
 *   [NavEntry]s.
 * @param modifier the modifier to be applied to the layout.
 * @param contentAlignment The [Alignment] of the [AnimatedContent]
 * @param sceneStrategies the list of [SceneStrategy] to determine which scene to render a list of
 *   entries.
 * @param sceneDecoratorStrategies list of [SceneDecoratorStrategy] to add content to the scene.
 * @param sharedTransitionScope the [SharedTransitionScope] to allow transitions between scenes.
 * @param sizeTransform the [SizeTransform] for the [AnimatedContent].
 * @param transitionSpec Default [ContentTransform] when navigating to [NavEntry]s.
 * @param popTransitionSpec Default [ContentTransform] when popping [NavEntry]s.
 * @param onBack a callback for handling system back press.
 * @sample androidx.navigation3.ui.samples.MultipleBackStackSample
 * @sample androidx.navigation3.ui.samples.ConcatenatedBackStackSample
 * @sample androidx.navigation3.ui.samples.SceneNavSharedEntrySample
 * @see [rememberDecoratedNavEntries]
 */
@Composable
public fun <T : Any> NavDisplay(
    entries: List<NavEntry<T>>,
    predictivePopTransitionSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    sceneStrategies: List<SceneStrategy<T>> = listOf(SinglePaneSceneStrategy()),
    sceneDecoratorStrategies: List<SceneDecoratorStrategy<T>> = emptyList(),
    sharedTransitionScope: SharedTransitionScope? = null,
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    onBack: () -> Unit,
) {
    NavDisplay(
        entries = entries,
        modifier = modifier,
        contentAlignment = contentAlignment,
        sceneStrategies = sceneStrategies,
        sceneDecoratorStrategies = sceneDecoratorStrategies,
        sharedTransitionScope = sharedTransitionScope,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = { backEvent ->
            predictivePopTransitionSpec(backEvent().swipeEdge).toMutableTransform {
                backEvent().progress
            }
        },
        onBack = onBack,
    )
}

@Deprecated(
    message = "Deprecated in favor of NavDisplay that supports predictivePopTransformSpec",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun <T : Any> NavDisplay(
    entries: List<NavEntry<T>>,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    sceneStrategies: List<SceneStrategy<T>> = listOf(SinglePaneSceneStrategy()),
    sceneDecoratorStrategies: List<SceneDecoratorStrategy<T>> = emptyList(),
    sharedTransitionScope: SharedTransitionScope? = null,
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    predictivePopTransitionSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform =
        defaultPredictivePopTransitionSpec(),
    onBack: () -> Unit,
) {
    NavDisplay(
        entries = entries,
        modifier = modifier,
        contentAlignment = contentAlignment,
        sceneStrategies = sceneStrategies,
        sceneDecoratorStrategies = sceneDecoratorStrategies,
        sharedTransitionScope = sharedTransitionScope,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = resolvePredictivePopTransformSpec(predictivePopTransitionSpec),
        onBack = onBack,
    )
}

/**
 * A nav display that renders and animates between different [Scene]s, each of which can render one
 * or more [NavEntry]s.
 *
 * The [Scene]s are calculated with the given list of [SceneStrategy] in the order of the list. If
 * no [Scene] is calculated, the fallback will be to a [SinglePaneSceneStrategy].
 *
 * It is allowable for different [Scene]s to render the same [NavEntry]s, perhaps on some conditions
 * as determined by the [sceneStrategies] based on window size, form factor, other arbitrary logic.
 *
 * If this happens, and these [Scene]s are rendered at the same time due to animation or predictive
 * back, then the content for the [NavEntry] will only be rendered in the most recent [Scene] that
 * is the target for being the current scene as determined by [sceneStrategies]. This enforces a
 * unique invocation of each [NavEntry], even if it is displayable by two different [Scene]s.
 *
 * By default, AnimatedContent transitions are prioritized in this order:
 * ```
 * transitioning [NavEntry.metadata] > current [Scene.metadata] > NavDisplay defaults
 * ```
 *
 * However, a [Scene.metadata] does have the ability to override [NavEntry.metadata]. Nevertheless,
 * the final fallback will always be the NavDisplay's default transitions.
 *
 * **WHEN TO USE** This overload can be used when you need to switch between different backStacks
 * and each with their own separate decorator states, or when you want to concatenate backStacks and
 * their states to form a larger backstack.
 *
 * **HOW TO USE** The [entries] can first be created via [rememberDecoratedNavEntries] in order to
 * associate a backStack with a particular set of states.
 *
 * @param entries the list of [NavEntry] built from a backStack. The entries can be created from a
 *   backStack decorated with [NavEntryDecorator] via [rememberDecoratedNavEntries].
 * @param modifier the modifier to be applied to the layout.
 * @param contentAlignment The [Alignment] of the [AnimatedContent]
 * @param sceneStrategies the list of [SceneStrategy] to determine which scene to render a list of
 *   entries.
 * @param sceneDecoratorStrategies list of [SceneDecoratorStrategy] to add content to the scene.
 * @param sharedTransitionScope the [SharedTransitionScope] to allow transitions between scenes.
 * @param sizeTransform the [SizeTransform] for the [AnimatedContent].
 * @param transitionSpec Default [ContentTransform] when navigating to [NavEntry]s.
 * @param popTransitionSpec Default [ContentTransform] when popping [NavEntry]s.
 * @param predictivePopTransformSpec Default [MutableContentTransform] when popping with predictive
 *   back [NavEntry]s.
 * @param onBack a callback for handling system back press.
 * @sample androidx.navigation3.ui.samples.MultipleBackStackSample
 * @sample androidx.navigation3.ui.samples.ConcatenatedBackStackSample
 * @sample androidx.navigation3.ui.samples.SceneNavSharedEntrySample
 * @see [rememberDecoratedNavEntries]
 */
@JvmName("NavDisplayTransform")
@Composable
public fun <T : Any> NavDisplay(
    entries: List<NavEntry<T>>,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    sceneStrategies: List<SceneStrategy<T>> = listOf(SinglePaneSceneStrategy()),
    sceneDecoratorStrategies: List<SceneDecoratorStrategy<T>> = emptyList(),
    sharedTransitionScope: SharedTransitionScope? = null,
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    predictivePopTransformSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            backEvent: () -> NavigationEvent
        ) -> MutableContentTransform =
        defaultPredictivePopTransformSpec(),
    onBack: () -> Unit,
) {
    require(entries.isNotEmpty()) { "NavDisplay entries cannot be empty" }

    val sceneState =
        rememberSceneState(
            entries,
            sceneStrategies,
            sceneDecoratorStrategies,
            sharedTransitionScope,
            onBack,
        )

    // Predictive Back Handling
    val navigationEventState = rememberNavigationEventState(sceneState)
    NavigationBackHandler(sceneState, navigationEventState, onBackCompleted = onBack)

    NavDisplay(
        sceneState = sceneState,
        navigationEventState = navigationEventState,
        modifier = modifier,
        contentAlignment = contentAlignment,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = predictivePopTransformSpec,
    )
}

/**
 * A nav display that renders and animates between different [Scene]s, each of which can render one
 * or more [NavEntry]s.
 *
 * By default, AnimatedContent transitions are prioritized in this order:
 * ```
 * transitioning [NavEntry.metadata] > current [Scene.metadata] > NavDisplay defaults
 * ```
 *
 * However, a [Scene.metadata] does have the ability to override [NavEntry.metadata]. Nevertheless,
 * the final fallback will always be the NavDisplay's default transitions.
 *
 * @param sceneState the state that determines what current scene of the NavDisplay.
 * @param navigationEventState the [NavigationEventState] responsible for handling back navigation
 * @param predictivePopTransitionSpec Default [ContentTransform] when popping with predictive back
 *   [NavEntry]s.
 * @param modifier the modifier to be applied to the layout.
 * @param contentAlignment The [Alignment] of the [AnimatedContent]
 * @param sizeTransform the [SizeTransform] for the [AnimatedContent].
 * @param transitionSpec Default [ContentTransform] when navigating to [NavEntry]s.
 * @param popTransitionSpec Default [ContentTransform] when popping [NavEntry]s.
 * @sample androidx.navigation3.scene.samples.SceneStateSample
 * @see [rememberSceneState]
 */
@Composable
public fun <T : Any> NavDisplay(
    sceneState: SceneState<T>,
    navigationEventState: NavigationEventState<SceneInfo<T>>,
    predictivePopTransitionSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
) {
    NavDisplay(
        sceneState = sceneState,
        navigationEventState = navigationEventState,
        modifier = modifier,
        contentAlignment = contentAlignment,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = { backEvent ->
            predictivePopTransitionSpec(backEvent().swipeEdge).toMutableTransform {
                backEvent().progress
            }
        },
    )
}

@Deprecated(
    message = "Deprecated in favor of NavDisplay that supports predictivePopTransformSpec",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun <T : Any> NavDisplay(
    sceneState: SceneState<T>,
    navigationEventState: NavigationEventState<SceneInfo<T>>,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    predictivePopTransitionSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform =
        defaultPredictivePopTransitionSpec(),
) {
    NavDisplay(
        sceneState = sceneState,
        navigationEventState = navigationEventState,
        modifier = modifier,
        contentAlignment = contentAlignment,
        sizeTransform = sizeTransform,
        transitionSpec = transitionSpec,
        popTransitionSpec = popTransitionSpec,
        predictivePopTransformSpec = resolvePredictivePopTransformSpec(predictivePopTransitionSpec),
    )
}

/**
 * A nav display that renders and animates between different [Scene]s, each of which can render one
 * or more [NavEntry]s.
 *
 * By default, AnimatedContent transitions are prioritized in this order:
 * ```
 * transitioning [NavEntry.metadata] > current [Scene.metadata] > NavDisplay defaults
 * ```
 *
 * However, a [Scene.metadata] does have the ability to override [NavEntry.metadata]. Nevertheless,
 * the final fallback will always be the NavDisplay's default transitions.
 *
 * @param sceneState the state that determines what current scene of the NavDisplay.
 * @param navigationEventState the [NavigationEventState] responsible for handling back navigation
 * @param modifier the modifier to be applied to the layout.
 * @param contentAlignment The [Alignment] of the [AnimatedContent]
 * @param sizeTransform the [SizeTransform] for the [AnimatedContent].
 * @param transitionSpec Default [ContentTransform] when navigating to [NavEntry]s.
 * @param popTransitionSpec Default [ContentTransform] when popping [NavEntry]s.
 * @param predictivePopTransformSpec Default [MutableContentTransform] when popping with predictive
 *   back [NavEntry]s.
 * @sample androidx.navigation3.scene.samples.SceneStateSample
 * @see [rememberSceneState]
 */
@JvmName("NavDisplayTransform")
@Composable
public fun <T : Any> NavDisplay(
    sceneState: SceneState<T>,
    navigationEventState: NavigationEventState<SceneInfo<T>>,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    sizeTransform: SizeTransform? = null,
    transitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultTransitionSpec(),
    popTransitionSpec: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform =
        defaultPopTransitionSpec(),
    predictivePopTransformSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            backEvent: () -> NavigationEvent
        ) -> MutableContentTransform =
        defaultPredictivePopTransformSpec(),
) {
    // Calculate current Scene and set up transitions
    val scene = sceneState.currentScene
    val transitionState = remember {
        // The state returned here cannot be nullable cause it produces the input of the
        // transitionSpec passed into the AnimatedContent and that must match the non-nullable
        // scope exposed by the transitions on the NavHost and composable APIs.
        DeferredTransitionState(scene)
    }

    // Transition Handling

    // Set up Gesture Back tracking
    val previousScene = sceneState.previousScenes.lastOrNull()

    val inPredictiveBackGesturePhase by
        remember(previousScene, navigationEventState) {
            computedStateOf {
                navigationEventState.transitionState is InProgress && previousScene != null
            }
        }

    // Determine target scene based on gesture
    val targetScene = if (inPredictiveBackGesturePhase) previousScene!! else sceneState.currentScene

    if (inPredictiveBackGesturePhase) {
        transitionState.defer(targetScene)
    } else {
        transitionState.animateTo(targetScene)
    }

    val transition = rememberDeferredTransition(transitionState, label = "scene")

    // Determine if this should be a pop or not.
    // Keep track of the previous entries for the current scene.
    val previousEntries = remember { mutableStateOf(sceneState.entries.map { it.contentKey }) }

    val isPop =
        remember(sceneState.entries) {
            val oldBackStack = previousEntries.value
            val newBackStack = sceneState.entries.map { it.contentKey }
            val result = isPop(oldBackStack, newBackStack)
            previousEntries.value = newBackStack
            result
        }

    // Track currently rendered Scenes and their ZIndices
    val sceneMap = remember { mutableStateMapOf<AnimatedSceneKey, Scene<T>>() }
    val zIndices = remember { mutableObjectFloatMapOf<AnimatedSceneKey>() }
    val initialKey = AnimatedSceneKey(transition.currentState)
    val targetKey = AnimatedSceneKey(targetScene)

    val initialZIndex = zIndices.getOrPut(initialKey) { 0f }
    val targetZIndex =
        when {
            // AnimatedContent does not change the zIndex of content that is already on the
            // screen, regardless of what you pass as the targetZIndex. So we need to check
            // if the target is mid-transition and if it is, re-use the previously calculated
            // zIndex. This ensures that `zIndices` is tracking the correct zIndex and that
            // it matches the actual zIndex running in AnimatedContent.
            zIndices.contains(targetKey) -> zIndices[targetKey]
            isPop || inPredictiveBackGesturePhase ->
                (sceneMap.keys.minOfOrNull { zIndices[it] } ?: initialZIndex) - 1f
            else -> (sceneMap.keys.maxOfOrNull { zIndices[it] } ?: initialZIndex) + 1f
        }

    sceneMap[targetKey] = targetScene
    zIndices[targetKey] = targetZIndex

    // overlay scenes that are still on the backStack
    val overlayScenes = sceneState.overlayScenes
    // includes overlay scenes that are already popped off backStack but still animating out
    val currentOverlayScenes = remember { SnapshotStateList<OverlayScene<T>>() }

    LaunchedEffect(overlayScenes) {
        // we want a unique set of overlay scenes, but it needs to be ordered to preserve z-order
        overlayScenes.fastForEach {
            if (
                !currentOverlayScenes
                    .toList()
                    .fastMap { currScene -> currScene.key }
                    .contains(it.key)
            ) {
                currentOverlayScenes.add(it)
            }
        }
    }

    // Determine which entries should be rendered within each currently rendered scene,
    // using the z-index of each screen to always show the entry on the topmost screen
    // The map is AnimatedSceneKey to a Set of NavEntry.key values
    val sceneToExcludedEntryMap =
        remember(
            sceneMap.entries.toList(),
            currentOverlayScenes.toList(),
            zIndices.toString(),
            transition.targetState,
            transition.pendingTargetState,
        ) {
            buildMap {
                val scenes = mutableListOf<Scene<T>>()
                // First sort the non-overlay scenes by z-order in descending order.
                sceneMap.entries
                    .sortedByDescending { zIndices[it.key] }
                    .map { it.value }
                    .forEach { if (!scenes.contains(it)) scenes.add(it) }

                val isPop =
                    (transition.pendingTargetState ?: transition.targetState) != scenes.first()

                // At this point we have a list in this order
                // [zIndex larger --> zIndex smaller]

                // Then combine them with overlay scenes to get the complete order of scenes in
                // z-order
                // overlayScenes is already in order of [top most overlay ---> lowest overlay],
                // so we put overlayScenes in front, and then add the scenes after.
                // During pops, we reverse the scene order so the incoming destination scene
                // (lowest z-index) claims its entry keys first, allowing shared elements to
                // render in the target scene and excluding them from outgoing higher z-index
                // scenes.
                val scenesInZOrder =
                    (currentOverlayScenes + scenes).let { if (isPop) it.reversed() else it }
                // At this point we have a list of all scenes in this order
                // [top most overlay ---> lowest overlay, other scenes zIndex larger --> zIndex
                // smaller], or vice versa if we are popping.

                // Then we track which entries are already covered
                val coveredEntryKeys = mutableSetOf<Any>()

                // In scenesInZOrder, go through each scene, marking all of the entries not
                // already covered as associated with that scene. This ensures that each unique
                // contentKey will only be rendered by one scene.
                scenesInZOrder.fastForEach { scene ->
                    put(AnimatedSceneKey(scene), coveredEntryKeys.toMutableSet())
                    coveredEntryKeys.addAll(scene.entries.fastMap { it.contentKey })
                }
            }
        }

    val contentTransform: AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform = {
        val initialZIndexLocal = zIndices[AnimatedSceneKey(initialState)]
        val targetZIndexLocal = zIndices[AnimatedSceneKey(targetState)]
        val isPopLocal = targetZIndexLocal < initialZIndexLocal
        val transitionSceneLocal =
            if (initialZIndexLocal >= targetZIndexLocal) initialState else targetState

        when {
            isPopLocal -> {
                transitionSceneLocal.contentTransform(NavDisplay.PopTransitionKey)?.invoke(this)
                    ?: popTransitionSpec(this)
            }
            else -> {
                transitionSceneLocal.contentTransform(NavDisplay.TransitionKey)?.invoke(this)
                    ?: transitionSpec(this)
            }
        }
    }

    // allows OverlayScenes to access animatedContentScope even if it's no-op so that
    // LocalNavAnimatedContentScope doesn't need to be nullable
    lateinit var animatedContentScope: AnimatedContentScope

    val backEventProvider: () -> NavigationEvent =
        remember(navigationEventState) {
            var lastEvent: NavigationEvent? = null
            return@remember {
                val currentState = navigationEventState.transitionState
                if (currentState is InProgress) {
                    lastEvent = currentState.latestEvent
                }
                checkNotNull(lastEvent) {
                    "backEvent() can only be read after a predictive back gesture has started."
                }
            }
        }

    transition.DeferredAnimatedContent(
        contentKey = { scene -> AnimatedSceneKey(scene) },
        contentAlignment = contentAlignment,
        modifier = modifier,
        mutableTransformSpec = {
            if (inPredictiveBackGesturePhase) {
                initialState.predictivePopTransformSpec()?.invoke(this, backEventProvider)
                    ?: initialState
                        .predictivePopSpec()
                        ?.invoke(this, backEventProvider().swipeEdge)
                        ?.toMutableTransform { backEventProvider().progress }
                    ?: predictivePopTransformSpec(this, backEventProvider)
            } else {
                null
            }
        },
        transitionSpec = {
            val transform = contentTransform(this)
            ContentTransform(
                targetContentEnter = transform.targetContentEnter,
                initialContentExit = transform.initialContentExit,
                // z-index increases during navigate and decreases during pop.
                targetContentZIndex = targetZIndex,
                sizeTransform = sizeTransform,
            )
        },
    ) { targetScene ->
        // If there is a transition in progress, set the maximum state of the scene (and every
        // entry within the scene) to STARTED - only allow the RESUMED state when the
        // AnimatedContent has settled into its final state
        val isSettled =
            transition.currentState == transition.targetState && !inPredictiveBackGesturePhase
        val sceneLifecycleOwner =
            rememberLifecycleOwner(
                maxLifecycle =
                    if (isSettled && currentOverlayScenes.isEmpty()) Lifecycle.State.RESUMED
                    else Lifecycle.State.STARTED
            )
        animatedContentScope = remember { this }
        CompositionLocalProvider(
            LocalLifecycleOwner provides sceneLifecycleOwner,
            LocalNavAnimatedContentScope provides animatedContentScope,
            LocalCurrentScene provides targetScene,
            LocalEntriesToExcludeFromCurrentScene provides
                sceneToExcludedEntryMap.getValue(AnimatedSceneKey(targetScene)),
        ) {
            targetScene.content()
        }
    }

    // Clean-up scene book-keeping once the transition is finished
    LaunchedEffect(transition) {
        snapshotFlow {
            transition.currentState == transition.targetState &&
                transition.pendingTargetState == null
        }
            .filter { it }
            .collect {
                val targetKey = AnimatedSceneKey(transition.targetState)
                // Creating a copy to avoid ConcurrentModificationException
                @Suppress("ListIterator")
                sceneMap.keys.toList().forEach { key ->
                    if (key != targetKey) {
                        sceneMap.remove(key)
                    }
                }
                // Creating a copy to avoid ConcurrentModificationException
                zIndices.removeIf { key, _ -> key != targetKey }
            }
    }

    // Show all OverlayScene instances above the AnimatedContent
    currentOverlayScenes.toList().fastForEachReversed { overlayScene ->
        key(overlayScene) {
            val overlaySceneLifecycleOwner =
                rememberLifecycleOwner(
                    maxLifecycle =
                        if (overlayScenes.firstOrNull() == overlayScene) Lifecycle.State.RESUMED
                        else Lifecycle.State.STARTED
                )

            CompositionLocalProvider(
                LocalLifecycleOwner provides overlaySceneLifecycleOwner,
                LocalEntriesToExcludeFromCurrentScene provides
                    sceneToExcludedEntryMap.getValue(AnimatedSceneKey(overlayScene)),
                LocalCurrentScene provides overlayScene,
                LocalNavAnimatedContentScope provides animatedContentScope,
            ) {
                overlayScene.content()
            }
        }
        // if the overlay scene is popped, let onRemoved finish before
        // removing from composition to ensure animations can complete
        if (overlayScene.key !in overlayScenes.fastMap { it.key }) {
            LaunchedEffect(overlayScene.key) {
                overlayScene.onRemove()
                currentOverlayScenes.remove(overlayScene)
            }
        }
    }
}

private fun <T : Any> isPop(oldBackStack: List<T>, newBackStack: List<T>): Boolean {
    // entire stack replaced
    if (oldBackStack.first() != newBackStack.first()) return false
    // navigated
    if (newBackStack.size > oldBackStack.size) return false

    val divergingIndex =
        newBackStack.indices.firstOrNull { index -> newBackStack[index] != oldBackStack[index] }
    // if newBackStack never diverged from oldBackStack, then it is a clean subset of the oldStack
    // and is a pop
    return divergingIndex == null && newBackStack.size != oldBackStack.size
}

@Suppress("UNCHECKED_CAST")
private fun <T : Any> Scene<T>.contentTransform(
    key: NavMetadataKey<AnimatedContentTransitionScope<Scene<*>>.() -> ContentTransform>
): (AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform)? {
    return metadata[key] as? AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform
}

@Suppress("UNCHECKED_CAST")
private fun <T : Any> Scene<T>.predictivePopSpec():
    (AnimatedContentTransitionScope<Scene<T>>.(
        @NavigationEvent.SwipeEdge Int
    ) -> ContentTransform?)? {
    return metadata[NavDisplay.PredictivePopTransitionKey]
        as?
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform?
}

@Suppress("UNCHECKED_CAST")
private fun <T : Any> Scene<T>.predictivePopTransformSpec():
    (AnimatedContentTransitionScope<Scene<T>>.(
        backEvent: () -> NavigationEvent
    ) -> MutableContentTransform?)? {
    return metadata[NavDisplay.PredictivePopTransformKey]
        as?
        AnimatedContentTransitionScope<Scene<T>>.(
            backEvent: () -> NavigationEvent
        ) -> MutableContentTransform?
}

/** Default [transitionSpec] for forward navigation to be used by [NavDisplay]. */
public expect fun <T : Any> defaultTransitionSpec():
    AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform

/** Default [transitionSpec] for pop navigation to be used by [NavDisplay]. */
public expect fun <T : Any> defaultPopTransitionSpec():
    AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform

/** Default [transitionSpec] for predictive pop navigation to be used by [NavDisplay]. */
public expect fun <T : Any> defaultPredictivePopTransitionSpec():
    AnimatedContentTransitionScope<Scene<T>>.(@NavigationEvent.SwipeEdge Int) -> ContentTransform

/**
 * Returns the default [predictivePopTransformSpec] for predictive back navigation in [NavDisplay].
 *
 * @return a transform lambda returning a [MutableContentTransform] driven by the latest
 *   [NavigationEvent]
 */
@Composable
public expect fun <T : Any> defaultPredictivePopTransformSpec():
    AnimatedContentTransitionScope<Scene<T>>.(
        backEvent: () -> NavigationEvent
    ) -> MutableContentTransform

/**
 * Returns whether [spec] is the singleton instance returned by
 * [defaultPredictivePopTransitionSpec].
 */
internal expect fun isDefaultPredictivePopTransitionSpec(spec: Any): Boolean

/**
 * Resolves a [ContentTransform]-based [predictivePopTransitionSpec] from a deprecated binary-compat
 * [NavDisplay] overload into a [MutableContentTransform]-based spec.
 *
 * When [isDefaultPredictivePopTransitionSpec] returns `true` for [predictivePopTransitionSpec],
 * this upgrades it to [defaultPredictivePopTransformSpec] so callers using default transitions
 * receive the default predictive back animation. Custom lambdas are preserved and converted via
 * [toMutableTransform].
 */
@Composable
private fun <T : Any> resolvePredictivePopTransformSpec(
    predictivePopTransitionSpec:
        AnimatedContentTransitionScope<Scene<T>>.(
            @NavigationEvent.SwipeEdge Int
        ) -> ContentTransform
): AnimatedContentTransitionScope<Scene<T>>.(
    backEvent: () -> NavigationEvent
) -> MutableContentTransform =
    if (isDefaultPredictivePopTransitionSpec(predictivePopTransitionSpec)) {
        defaultPredictivePopTransformSpec()
    } else {
        { backEvent ->
            predictivePopTransitionSpec(backEvent().swipeEdge).toMutableTransform {
                backEvent().progress
            }
        }
    }

internal data class AnimatedSceneKey(val clazz: KClass<*>, val key: Any) {
    constructor(scene: Scene<*>) : this(scene::class, scene.key)
}
