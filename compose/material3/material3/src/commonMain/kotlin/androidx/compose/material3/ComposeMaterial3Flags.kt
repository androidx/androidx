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
package androidx.compose.material3

import kotlin.jvm.JvmField

/**
 * The object holding the **feature flags**.
 *
 * Developers can enable or disable experimental or migration-based features by modifying the
 * boolean values within this object. These flags are considered temporary. They are expected to be
 * removed and should not be relied upon as permanent configuration.
 *
 * **Usage:**
 *
 * ```
 * class MyApplication : Application() {
 *     override fun onCreate() {
 *         ComposeMaterial3Flags.someFeatureEnabled = true
 *         super.onCreate()
 *     }
 * }
 * ```
 */
@ExperimentalMaterial3Api
public object ComposeMaterial3Flags {
    /**
     * When the flag is `true`, the [Checkbox] will use Material Design 3 styling, including updated
     * colors and container sizing. When `false`, it uses older Material Design 2 styling. See the
     * [Material Design 2 Checkboxes Specs](https://m2.material.io/components/checkboxes#specs) and
     * the [Material Design 3 Checkboxes Specs](https://m3.material.io/components/checkbox/specs).
     */
    // TODO: b/450332377
    @field:Suppress("MutableBareField")
    @JvmField
    public var isCheckboxStylingFixEnabled: Boolean = false

    /**
     * When this flag is `true`, the [Snackbar] component will use an updated layout implementation
     * that correctly handles vertical alignment for multi-line text.
     */
    // TODO: b/485970632
    @field:Suppress("MutableBareField")
    @JvmField
    public var isSnackbarStylingFixEnabled: Boolean = false

    /**
     * When this flag is true and a precision pointer is present, components are resized accordingly
     */
    // TODO: b/485970768
    @field:Suppress("MutableBareField")
    @JvmField
    public var isPrecisionPointerComponentSizingEnabled: Boolean = false

    /**
     * This flag affects Material3 components that use
     * [androidx.compose.foundation.gestures.anchoredDraggable]. Those are: [BottomSheetScaffold],
     * [ModalBottomSheet], [SwipeToDismissBox] and [WideNavigationRail].
     *
     * When this flag is set to true, these components will require their internal offset to be
     * initialized during measurement before they are placed, throwing an exception if the offset
     * was not initialized in placement. When this flag is set to false, the component will not
     * throw an exception and won't place the content while their internal offset is not
     * initialized. The content will be placed as soon as the offset is initialized.
     *
     * This flag can be helpful if you are encountering a crash with an uninitialized offset (such
     * as https://issuetracker.google.com/issues/477038695) and will be removed when the associated
     * bugs are fixed.
     */
    // TODO: b/485967826
    @field:Suppress("MutableBareField")
    @JvmField
    public var isAnchoredDraggableComponentsStrictOffsetCheckEnabled: Boolean = true

    /**
     * This flag affects Material3 components that use
     * [androidx.compose.foundation.gestures.anchoredDraggable]. Those are: [BottomSheetScaffold],
     * [ModalBottomSheet], [SwipeToDismissBox] and [WideNavigationRail].
     *
     * When this flag is set to true, these components will recalculate their anchor points when the
     * instance of their respective state changes and remeasure. When this flag is set to false, no
     * additional remeasure is performed when the state instance changes.
     */
    // TODO: b/485969385
    @field:Suppress("MutableBareField")
    @JvmField
    public var isAnchoredDraggableComponentsInvalidationFixEnabled: Boolean = true

    /**
     * This flag affects [BottomSheet] and [ModalBottomSheet].
     *
     * When true (default), BottomSheet will always include [SheetValue.PartiallyExpanded] if
     * provided in [SheetState.enabledValues], which will be half the size of the sheet content, at
     * most half of the screen size.
     *
     * When false, the legacy auto-exclusion logic is enabled.
     */
    // TODO: b/512076811
    @field:Suppress("MutableBareField")
    @JvmField
    public var isBottomSheetPartiallyExpandedDeterministicEnabled: Boolean = true

    /**
     * This flag affects [TimePicker].
     *
     * When true (default), TimePicker AM/PM toggle buttons will use shape morph buttons and bold
     * the text of the selected button.
     *
     * When false, the legacy AM/PM toggle items are displayed.
     */
    // TODO: b/521427342
    @field:Suppress("MutableBareField")
    @JvmField
    public var isUpdatedTimepickerToggleEnabled: Boolean = true

    /**
     * This flag affects overloads of [ListItem] and [SegmentedListItem] that use expressive
     * styling.
     *
     * When true (default), list item minimum height will depend on the lines of text in its
     * content.
     *
     * When false, the number of lines in a list item has no effect on its minimum height.
     */
    // TODO: b/524205564
    @field:Suppress("MutableBareField")
    @JvmField
    public var isExpressiveListItemHeightBasedOnTextLinesFixEnabled: Boolean = true

    /**
     * When true (default), ModalBottomSheet will only trigger its initial entrance animation when
     * [SheetState.targetValue] is [SheetValue.Hidden], preserving restored state (e.g. expanded
     * state) across configuration changes or process recreation.
     *
     * When false, the legacy behavior is used where show() is called unconditionally.
     */
    // TODO: b/539999255
    @field:Suppress("MutableBareField")
    @JvmField
    public var isModalBottomSheetStateRestorationFixEnabled: Boolean = true

    /**
     * Whether to use Modifier.Node instead of Modifier.composed in
     * TabRowDefaults.tabIndicatorOffset(TabPosition).
     */
    // TODO: b/574014504
    @field:Suppress("MutableBareField")
    @JvmField
    public var isTabIndicatorOffsetNodeEnabled: Boolean = true

    /**
     * This flag affects [ExpandedDockedSearchBar] and [ExpandedDockedSearchBarWithGap].
     *
     * When true (default), docked expanded search bars always match the width of their connected
     * collapsed search bar (unless overridden by a width modifier on the expanded search bar).
     *
     * When false, the legacy loose width constraint is used when the collapsed search bar does not
     * use [SearchBarWidth.adaptive], allowing the expanded input field to measure narrower than the
     * collapsed search bar.
     */
    // TODO: b/594474383
    @field:Suppress("MutableBareField")
    @JvmField
    public var isDockedSearchBarMatchCollapsedWidthEnabled: Boolean = true
}
