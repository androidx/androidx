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

package androidx.compose.foundation

import kotlin.jvm.JvmField

/**
 * This is a collection of flags which are used to guard against regressions in some of the
 * "riskier" refactors or new feature support that is added to this module. These flags are always
 * "on" in the published artifact of this module, however these flags allow end consumers of this
 * module to toggle them "off" in case this new path is causing a regression.
 *
 * These flags are considered temporary, and there should be no expectation for these flags be
 * around for an extended period of time. If you have a regression that one of these flags fixes, it
 * is strongly encouraged for you to file a bug ASAP.
 *
 * **Usage:**
 *
 * In order to turn a feature off in a debug environment, it is recommended to set this to false in
 * as close to the initial loading of the application as possible. Changing this value after compose
 * library code has already been loaded can result in undefined behavior.
 *
 *      class MyApplication : Application() {
 *          override fun onCreate() {
 *              ComposeFoundationFlags.SomeFeatureEnabled = false
 *              super.onCreate()
 *          }
 *      }
 *
 * In order to turn this off in a release environment, it is recommended to additionally utilize R8
 * rules which force a single value for the entire build artifact. This can result in the new code
 * paths being completely removed from the artifact, which can often have nontrivial positive
 * performance impact.
 *
 *      -assumevalues class androidx.compose.foundation.ComposeFoundationFlags {
 *          public static boolean SomeFeatureEnabled return false
 *      }
 */
@ExperimentalFoundationApi
public object ComposeFoundationFlags {

    /**
     * Whether to use the new context menu API and default implementations in
     * [SelectionContainer][androidx.compose.foundation.text.selection.SelectionContainer], and all
     * [BasicTextField][androidx.compose.foundation.text.BasicTextField]s. If false, the previous
     * context menu that has no public APIs will be used instead.
     */
    // TODO: b/455589857
    @field:Suppress("MutableBareField")
    @JvmField
    public var isNewContextMenuEnabled: Boolean = isNewContextMenuInitiallyEnabled

    /**
     * Whether to use the new smart selection feature in
     * [androidx.compose.foundation.text.selection.SelectionContainer] and all
     * [androidx.compose.foundation.text.BasicTextField]s.
     */
    // TODO: b/455592302
    @field:Suppress("MutableBareField") @JvmField public var isSmartSelectionEnabled: Boolean = true

    /**
     * Whether to support inherited text styles. If enabled, text styles set by the styles API will
     * be inherited by text composables contained in a style box.
     */
    // TODO: b/485968143
    @field:Suppress("MutableBareField")
    @JvmField
    public var isInheritedTextStyleEnabled: Boolean = false

    /**
     * With this flag on, Pager will use
     * [androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow] as the default prefetching
     * strategy, instead of 1 item in the direction of the scroll. The window used will be 1 view
     * port AFTER the currently composed items, this includes visible and items composed through
     * beyond bounds.
     */
    // TODO: b/485967807
    @field:Suppress("MutableBareField")
    @JvmField
    public var isCacheWindowForPagerEnabled: Boolean = true

    /**
     * With this flag on, [androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow] will
     * support multi-lane configurations.
     */
    // TODO: b/522643119
    @field:Suppress("MutableBareField")
    @JvmField
    public var isMultiLaneCacheWindowEnabled: Boolean = true

    /**
     * With this flag enabled, [androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGrid]
     * layouts will make use of a cache window, either a default cache window or the cache window
     * provided by the user via the composable function arguments.
     */
    // TODO: b/530894185
    @field:Suppress("MutableBareField")
    @JvmField
    public var isUsingCacheWindowInStaggeredGrids: Boolean = true

    /**
     * With this flag enabled,
     * [androidx.compose.foundation.gestures.AnchoredDraggableState.targetValue] correctly returns
     * the [androidx.compose.foundation.gestures.AnchoredDraggableState.currentValue] when no
     * [androidx.compose.foundation.gestures.AnchoredDraggableState.anchoredDrag] is in progress.
     * Previously, [androidx.compose.foundation.gestures.AnchoredDraggableState.targetValue]
     * incorrectly returned the last-inserted anchor when there were two or more anchors with the
     * same offset, for example: `DraggableAnchors { Expanded at 100f; HalfExpanded at 0f; Hidden at
     * 0f;}` Disabling the flag restores this previous behavior.
     */
    // TODO: b/485967318
    @field:Suppress("MutableBareField")
    @JvmField
    public var isAnchoredDraggableTargetValueCalculationFixEnabled: Boolean = true

    /**
     * This flag controls performance optimizations related to
     * [androidx.compose.foundation.text.BasicTextField]'s internal min height calculations.
     */
    // TODO: Remove this flag once it has soaked (b/487251541)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isBasicTextFieldMinSizeOptimizationEnabled: Boolean = true

    /**
     * This flag controls performance optimizations related to
     * [androidx.compose.foundation.text.BasicTextField]'s internal calculations of the minimum and
     * maximum height.
     */
    // TODO: Remove this flag once it has soaked (b/501503945)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isBasicTextFieldHeightInLinesOptimizationEnabled: Boolean = true

    /**
     * This flag controls performance optimizations related to squashing multiple modifiers
     * responsible for providing default measurement of the
     * [androidx.compose.foundation.text.BasicTextField] into one.
     */
    // TODO: Remove this flag after 1.12 (b/507967106)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isBasicTextFieldSizeOptimizationEnabled: Boolean = true

    /**
     * This flag controls the fix where we correctly dispatch deltas in pager's default
     * pageNestedScrollConnection by considering the role of reverse layout.
     */
    // TODO: Remove this flag once it has soaked (b/493462428)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isReverseLayoutNestedScrollConnectionInPagerFixEnabled: Boolean = true

    /**
     * This flag controls whether [androidx.compose.foundation.text.BasicTextField]'s formatted text
     * features are enabled.
     */
    // TODO: Remove this flag once it has soaked (b/494340211)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isBasicTextFieldStyledTextEnabled: Boolean = true

    /**
     * This flag controls whether the legacy nodeOffset logic in DragGestureNode and
     * IndirectPointerInputDragCycleDetector is disabled. Previously, VelocityTracker used local
     * coordinates, necessitating manual point adjustment tracking.
     */
    // TODO: Remove this flag once it has soaked (b/457672200)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isDragNodeOffsetDoubleCountingFixEnabled: Boolean = true

    /**
     * This flag controls the fix where we prioritize consumption on initial pass in Draggable. If a
     * drag gesture started immediately, it should block subsequent nested gestures because the
     * initial down was consumed.
     */
    // TODO: Remove this flag once it has soaked (b/518770709)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isDraggableInitialPassConsumptionFixEnabled: Boolean = true

    /**
     * This flag controls whether selecting text in
     * [androidx.compose.foundation.text.selection.SelectionContainer] causes scrollable ancestors
     * of the text to be scrolled when the selecting pointer is dragged outside the scrollable's
     * viewport.
     */
    // TODO: Remove this flag once it has soaked (b/504914051)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isSelectionAutoScrollEnabled: Boolean = true

    /**
     * This flag controls whether the fix for velocity tracker usage in Draggable and related
     * classes is enabled to a) properly track velocity per pointer and b) make sure to also take
     * the pointer events into account that don't move at the beginning of the gesture in order to
     * increase the stability of the computed velocity.
     */
    // TODO: Remove this flag once it has soaked (b/501080937)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isDraggableVelocityTrackerFixEnabled: Boolean = true

    /**
     * This flag controls whether it's possible to start selecting (via the mouse) text in a
     * [androidx.compose.foundation.text.selection.SelectionContainer] by dragging from the areas
     * between the text selectables.
     */
    // TODO: Remove this flag once it has soaked (b/521973612)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isMouseSelectionBetweenTextEnabled: Boolean = true

    /**
     * This flag controls the fix where draggable was ignoring and not consuming zero delta events.
     * This caused issues with the gesture pickup feature. When this flag is enabled, zero delta
     * events will be consumed (after a drag gesture has started).
     */
    // TODO: Remove this flag once it has soaked (b/524219039)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isDraggableZeroDeltaConsumptionEnabled: Boolean = true

    /**
     * This flag controls whether [androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow]
     * checks if the number of visible items has changed across iterations without scroll deltas
     * (such as when changing lookahead window sizes) and refills the cache window if needed.
     */
    // TODO: b/535884139
    @field:Suppress("MutableBareField")
    @JvmField
    public var isCacheWindowLookaheadCheckEnabled: Boolean = false

    /**
     * This flag controls whether [androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow]
     * only executes `keepAroundItems` during non-lookahead (approach) measure passes in
     * [androidx.compose.foundation.lazy.LazyList],
     * [androidx.compose.foundation.lazy.grid.LazyGrid], and
     * [androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGrid].
     */
    // TODO: b/543772810
    @field:Suppress("MutableBareField")
    @JvmField
    public var isKeepAroundDuringLookaheadDisabled: Boolean = true

    /**
     * This flag controls whether [androidx.compose.foundation.lazy.LazyList] prefers using the
     * default [androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow] over
     * [androidx.compose.foundation.lazy.LazyListPrefetchStrategy].
     */
    // TODO: b/536884365
    @field:Suppress("MutableBareField")
    @JvmField
    public var isPreferDefaultCacheWindowOverPrefetchStrategyLazyList: Boolean = true

    /**
     * This flag controls whether [androidx.compose.foundation.lazy.grid.LazyGrid] prefers using the
     * default [androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow] over
     * [androidx.compose.foundation.lazy.grid.LazyGridPrefetchStrategy].
     */
    // TODO: b/543758449
    @field:Suppress("MutableBareField")
    @JvmField
    public var isPreferDefaultCacheWindowOverPrefetchStrategyLazyGrid: Boolean = true

    /**
     * This flag controls whether lazy list measure passes calculate `firstVisibleIndex` and
     * `lastVisibleIndex` from layout visible items before item placement animations run, preventing
     * moving-away items added by [androidx.compose.foundation.lazy.layout.LazyLayoutItemAnimator]
     * from corrupting visible item bounds and causing unwanted composition in prefetch or cache
     * window strategies.
     */
    // TODO: b/543329409
    @field:Suppress("MutableBareField")
    @JvmField
    public var isLazyListItemAnimatorVisibleBoundsFixEnabled: Boolean = true

    /**
     * Controls whether [androidx.compose.foundation.lazy.LazyColumn] and
     * [androidx.compose.foundation.lazy.LazyRow] use a dynamic default cache window.
     *
     * When enabled, the ahead [androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow] size
     * dynamically adapts to the average size of visible items, bounded between 10% and 50% of the
     * viewport, rather than using a static viewport fraction.
     */
    // TODO: b/553939434
    @field:Suppress("MutableBareField")
    @JvmField
    public var isUsingDynamicDefaultCacheWindowInLists: Boolean = true

    /**
     * Controls whether [androidx.compose.foundation.lazy.grid.LazyVerticalGrid] and
     * [androidx.compose.foundation.lazy.grid.LazyHorizontalGrid] use a dynamic default cache
     * window.
     *
     * When enabled, the ahead [androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow] size
     * dynamically adapts to the average main axis size of visible lines, bounded between 10% and
     * 50% of the viewport, rather than using a static viewport fraction.
     */
    // TODO: b/553939434
    @field:Suppress("MutableBareField")
    @JvmField
    public var isUsingDynamicDefaultCacheWindowInGrids: Boolean = true

    /**
     * Controls whether [androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid]
     * and [androidx.compose.foundation.lazy.staggeredgrid.LazyHorizontalStaggeredGrid] use a
     * dynamic default cache window.
     *
     * When enabled, the ahead [androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow] size
     * dynamically adapts to the average size of visible items, bounded between 10% and 50% of the
     * viewport, rather than using a static viewport fraction.
     */
    // TODO: b/553939434
    @field:Suppress("MutableBareField")
    @JvmField
    public var isUsingDynamicDefaultCacheWindowInStaggeredGrids: Boolean = true

    /**
     * Controls whether [androidx.compose.foundation.text.BasicTextField] starts the input session
     * only when the window is focused rather than immediately upon element focus. When enabled, if
     * the element gains focus while the window is not yet focused, starting the input session is
     * deferred until the window gains focus.
     */
    // TODO: Remove this flag once it has soaked (b/560119132)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isTextFieldWaitWindowFocusForInputSessionEnabled: Boolean = true

    /**
     * Controls a fix for using [border] with custom shape implementations that return
     * [androidx.compose.ui.graphics.Outline.Rounded] where the outline does not start at (0,0). For
     * most cases, such as when using a high level
     * [androidx.compose.foundation.shape.RoundedCornerShape], this flag should have no effect.
     */
    // TODO: Remove this flag once it has soaked (b/568463028)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isRoundedRectangleBorderRenderingFixEnabled: Boolean = true
    /**
     * Controls whether lazy layout item animations use the state-based enter and exit transition
     * model.
     *
     * When enabled, [androidx.compose.foundation.lazy.layout.LazyLayoutItemAnimation] tracks
     * transition states with an enum and uses
     * [androidx.compose.foundation.lazy.layout.EnterExitFadeAnimation] to run
     * [androidx.compose.animation.EnterTransition] and [androidx.compose.animation.ExitTransition]
     * animations instead of boolean-based fade tracking.
     */
    // TODO: Remove this flag once it has soaked (b/570486457)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isLazyLayoutItemAnimationEnterExitTransitionsEnabled: Boolean = true

    /**
     * Whether to use an updated implementation to render borders in [border]. If disabled, the old
     * border implementation will be used instead.
     */
    // TODO: Remove this flag once it has soaked (b/569992152)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isNewBorderImplementationEnabled: Boolean = true

    /**
     * Controls whether the new [border] implementation renders using the bounds of the
     * [androidx.compose.ui.graphics.Outline] created by the provided shape. Previously, this
     * behavior was inconsistent and sometimes used the outline bounds, and sometimes used the
     * Modifier bounds. For most cases, when using high level shapes such as
     * [androidx.compose.ui.graphics.RectangleShape] and
     * [androidx.compose.foundation.shape.RoundedCornerShape] this has no effect.
     *
     * This flag only takes effect when [isNewBorderImplementationEnabled] is enabled.
     */
    // TODO: Remove this flag once it has soaked (b/546074983)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isBorderMatchesOutlineBoundsFixEnabled: Boolean = true

    /**
     * Controls whether the new [border] implementation uses a more efficient rendering path for
     * generic shapes / outlines (such as when using a polygon shape). When this flag is true there
     * may be minor antialiasing differences around the edges of the border.
     *
     * This flag has no effect on rectangular or rounded borders, or on Android API levels below 28.
     */
    // TODO: Remove this flag once it has soaked (b/580078347)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isBorderUsesGraphicsLayerForGenericShapesEnabled: Boolean = true

    /**
     * Controls whether [BorderRenderer] and [border] use an updated rendering path for generic
     * shapes / outlines ([androidx.compose.ui.graphics.Outline.Generic]) that improves outer-edge
     * anti-aliasing and bounds alignment. When enabled, there may be minor visual differences in
     * screenshot tests.
     *
     * This flag has no effect on rectangular or rounded borders.
     */
    // TODO: Remove this flag once it has soaked (b/588019717)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isGenericShapeBorderAntiAliasingFixEnabled: Boolean = false

    /**
     * Controls whether [androidx.compose.foundation.text.BasicTextField] and
     * [androidx.compose.foundation.text.BasicSecureTextField] use only
     * [androidx.compose.foundation.text.input.OutputTransformation] internally for single-line line
     * break replacement and glyph-based password obfuscation, rather than the legacy
     * `CodepointTransformation`.
     */
    // TODO: Remove this flag once it has soaked and remove CodepointTransformation entirely
    //  (b/568765731)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isBasicTextFieldOutputTransformationOnlyEnabled: Boolean = true

    /**
     * Whether to use Modifier.Node implementations for internal modifiers used by
     * [androidx.compose.foundation.text.BasicTextField], text selection handles, and text selection
     * magnifiers. If false, the legacy Modifier.composed implementations will be used instead.
     */
    // TODO: b/573996017
    @field:Suppress("MutableBareField")
    @JvmField
    public var isNewTextFieldModifierImplementationEnabled: Boolean = true

    /**
     * Controls whether performance optimizations for [androidx.compose.ui.text.LinkAnnotation] in
     * [androidx.compose.foundation.text.BasicText] are enabled.
     */
    // TODO: Remove this flag once it has soaked (b/581556315)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isLinkPerformanceOptimizationEnabled: Boolean = true

    /**
     * When `true`, text in [androidx.compose.ui.layout.LookaheadScope] lays out once during the
     * lookahead pass. Approach passes reuse that text layout, constrain the node size, and draw at
     * the aligned offset.
     */
    // TODO: Remove this flag once it has soaked (b/546240090)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isTextLookaheadOptimizationEnabled: Boolean = false

    /**
     * Controls whether [androidx.compose.foundation.text.BasicTextField] validates the saved scroll
     * orientation when restoring its internal scroller state. When enabled, restoring a scroller
     * position whose orientation does not match the current single-line configuration falls back to
     * a fresh scroller instead of throwing [IllegalArgumentException].
     */
    // TODO: Remove this flag once it has soaked (b/587839174)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isTextFieldScrollerOrientationRestoreFixEnabled: Boolean = true

    /**
     * Controls whether bring-into-view requests in lazy layouts account for main-axis
     * `contentPadding` when scrolling items into view. When disabled, bring-into-view only accounts
     * for sticky header insets and ignores `contentPadding`.
     */
    // TODO: b/590395235
    @field:Suppress("MutableBareField")
    @JvmField
    public var isLazyLayoutBringIntoViewContentPaddingEnabled: Boolean = true

    /**
     * Controls whether the scroll direction of an indirect pointer swipe in
     * [androidx.compose.foundation.gestures.scrollable] is independent of the layout direction.
     */
    // TODO: Remove this flag once it has soaked (b/590127866)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isIndirectPointerRtlScrollDirectionFixEnabled: Boolean = true

    /**
     * Controls whether the floating text context menu toolbar provided by
     * [androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider]
     * keeps its items and last anchor bounds while fading out on dismiss in
     * [androidx.compose.foundation.text.selection.SelectionContainer] and
     * [androidx.compose.foundation.text.BasicTextField].
     *
     * When true, dismissing the toolbar (such as tapping Copy or clearing selection) lets it fade
     * out cleanly with its items and last position intact. When false, clearing selection may morph
     * the toolbar items or hide the toolbar without a fade animation.
     */
    // TODO: Remove this flag once it has soaked (b/587115296)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isTextContextMenuToolbarDismissAnimationFixEnabled: Boolean = true

    /**
     * Controls whether performance optimizations for
     * [androidx.compose.foundation.text.InlineTextContent] measurement and placement in
     * [androidx.compose.foundation.text.BasicText] are enabled.
     *
     * When enabled, `BasicText` avoids Snapshot state writes and intermediate list/pair allocations
     * when measuring and placing inline content, skips link measurable filtering when no links are
     * present, and guards ellipsized inline children during lookahead measure.
     */
    // TODO: Remove this flag once it has soaked (b/574550484)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isBasicTextInlineContentOptimizationEnabled: Boolean = true
}

/** The initial value of [ComposeFoundationFlags.isNewContextMenuEnabled] */
internal expect val isNewContextMenuInitiallyEnabled: Boolean
