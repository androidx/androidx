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

package androidx.compose.ui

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
 *              AndroidComposeUiFlags.SomeFeatureEnabled = false
 *              super.onCreate()
 *          }
 *      }
 *
 * In order to turn this off in a release environment, it is recommended to additionally utilize R8
 * rules which force a single value for the entire build artifact. This can result in the new code
 * paths being completely removed from the artifact, which can often have nontrivial positive
 * performance impact.
 *
 *      -assumevalues class androidx.compose.ui.AndroidComposeUiFlags {
 *          public static int isSharedComposeViewContextEnabled return false
 *      }
 */
@ExperimentalComposeUiApi
public object AndroidComposeUiFlags {

    /** This flag enables the Android Framework implementation of [android.view.VelocityTracker]. */
    // TODO: b/483449576
    @field:Suppress("MutableBareField")
    @JvmField
    public var isFrameworkVelocityTrackerEnabled: Boolean = true

    /** Guard for Hardware Navigation system default behavior in Compose. */
    // TODO(b/520209822): Cleanup once proven stable.
    @field:Suppress("MutableBareField")
    @JvmField
    public var isHardwareNavigationHandlingEnabled: Boolean = false

    /**
     * If enabled, the creation of the container for [androidx.compose.ui.viewinterop.AndroidView]s
     * is delayed until an [androidx.compose.ui.viewinterop.AndroidView] is added.
     */
    // TODO: b/529483648
    @field:Suppress("MutableBareField")
    @JvmField
    public var isDelayAndroidViewsHandlerCreationEnabled: Boolean = true

    /** Enables using out of frame scheduler instead of Choreographer for text input events. */
    // TODO(b/513525072): Cleanup once proven stable.
    @field:Suppress("MutableBareField")
    @JvmField
    public var isOutOfFrameSchedulerForTextInputEventsEnabled: Boolean = true

    /**
     * When enabled, focusing a Compose text field in a newly focused `ComposeView` starts a single
     * input method session instead of restarting the session immediately after creation. This
     * prevents the soft keyboard from dropping early keystrokes typed while the keyboard is
     * opening.
     */
    // TODO(b/584257035): Cleanup once proven stable.
    @field:Suppress("MutableBareField")
    @JvmField
    public var isSkipRedundantRestartInputOnInitialFocusEnabled: Boolean = true

    /**
     * With this flag on, a node that gains input focus while it is outside the accessibility tree
     * (for example a lazy list item composed by [androidx.compose.ui.layout.BeyondBoundsLayout] for
     * keyboard navigation) or while it is not visible to the user dispatches `TYPE_VIEW_FOCUSED`
     * once it becomes visible, typically after it has been scrolled into the viewport. This lets
     * screen readers follow keyboard focus into items that were off-screen when they were focused.
     */
    // TODO: b/447669491 - Remove this flag once the behavior has shipped.
    @field:Suppress("MutableBareField")
    @JvmField
    public var isScrollAccessibilityFocusEventEnabled: Boolean = true

    /**
     * Enables dispatching nested scroll events from [androidx.compose.ui.viewinterop.AndroidView]
     * to parent Compose nested scroll connections when the root hosted `View` has
     * `isNestedScrollingEnabled` set to `false` by default (such as `FrameLayout` or
     * `FragmentContainerView` wrapping a scrolling child `View`).
     */
    // TODO(b/541378736): Cleanup feature flag once proven stable.
    @field:Suppress("MutableBareField")
    @JvmField
    public var isNestedScrollInteropViewHolderFixEnabled: Boolean = true

    /**
     * Whether to use Modifier.Node for [androidx.compose.ui.input.pointer.pointerInteropFilter]. If
     * false, the legacy Modifier.composed implementation will be used instead.
     */
    // TODO: b/573988321
    @field:Suppress("MutableBareField")
    @JvmField
    public var isPointerInteropFilterNodeEnabled: Boolean = true

    /**
     * Enables synchronously flushing pending snapshot notifications and running measure and layout
     * when [androidx.compose.ui.viewinterop.AndroidView] dispatches nested pre-scroll and
     * post-scroll deltas to parent Compose nested scroll connections, so the child `View` observes
     * any resulting container window offset synchronously during the nested scroll callback.
     */
    // TODO(b/569795619): Cleanup feature flag once proven stable.
    @field:Suppress("MutableBareField")
    @JvmField
    public var isNestedScrollInteropMeasureAndLayoutEnabled: Boolean = true

    /**
     * Enables batching ContentCapture semantics change checks into the recurring 100ms event loop
     * instead of dispatching on every semantics invalidation.
     */
    // TODO(b/587879235): Cleanup once proven stable.
    @field:Suppress("MutableBareField")
    @JvmField
    public var isContentCaptureSemanticsBatchingEnabled: Boolean = true

    /**
     * Enables Content Capture API v2 reporting in Compose when the platform session reports version
     * 2 (API 37.2+). This flag is off by default, so Compose keeps reporting through Content
     * Capture v1 until it is turned on.
     */
    // TODO(b/587041558): Remove this flag once Content Capture v2 has soaked.
    @field:Suppress("MutableBareField")
    @JvmField
    public var isContentCaptureV2Enabled: Boolean = false

    /**
     * Enables the pure-Kotlin banded integer-rectangle implementation of `SemanticsRegion` on
     * Android instead of wrapping `android.graphics.Region` over JNI during accessibility and
     * ContentCapture semantics traversals.
     */
    // TODO(b/597255111): Cleanup once proven stable.
    @field:Suppress("MutableBareField")
    @JvmField
    public var isPureKotlinSemanticsRegionEnabled: Boolean = true
}
