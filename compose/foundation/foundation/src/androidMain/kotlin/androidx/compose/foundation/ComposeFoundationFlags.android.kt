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

package androidx.compose.foundation

internal actual val isNewContextMenuInitiallyEnabled: Boolean
    get() = true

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
 *              AndroidComposeFoundationFlags.isPrefetchSchedulerLateFrameDetectionEnabled = false
 *              super.onCreate()
 *          }
 *      }
 *
 * In order to turn this off in a release environment, it is recommended to additionally utilize R8
 * rules which force a single value for the entire build artifact. This can result in the new code
 * paths being completely removed from the artifact, which can often have nontrivial positive
 * performance impact.
 *
 *      -assumevalues class androidx.compose.foundation.AndroidComposeFoundationFlags {
 *          public static boolean isPrefetchSchedulerLateFrameDetectionEnabled return false
 *      }
 */
@ExperimentalFoundationApi
public object AndroidComposeFoundationFlags {
    /**
     * This flag controls a fix in the lazy layout prefetch scheduler's idle detection. When
     * enabled, it prevents the scheduler from incorrectly identifying an idle state when a frame is
     * delayed longer than our idle detection threshold. If disabled, only the idle detection
     * threshold will be used to determine if a frame is idle, which could lead to janky frames when
     * scrolling.
     */
    // TODO: b/531649461
    @field:Suppress("MutableBareField")
    @JvmField
    public var isPrefetchSchedulerLateFrameDetectionEnabled: Boolean = true

    /**
     * This flag controls a fix in the lazy layout prefetch scheduler's draw time calculation. When
     * enabled, `viewDrawTimeNanos` is clamped to at most `System.nanoTime()` so that future frame
     * timestamps (such as when Client-Side Render-Ahead is active) do not inflate the available
     * prefetch time beyond a single frame interval or produce a negative elapsed time since draw.
     */
    // TODO: b/584767519
    @field:Suppress("MutableBareField")
    @JvmField
    public var isPrefetchSchedulerFutureDrawTimeClampingEnabled: Boolean = true

    /**
     * Controls whether [androidx.compose.foundation.text.selection.SelectionContainer] and
     * [androidx.compose.foundation.text.BasicTextField] forward selected text and selection ranges
     * to the platform floating toolbar via `ActionMode.setTextSelection` and
     * `ActionMode.clearTextSelection` on Android 17 (API 37.2+), skipping client-side
     * `TextClassifier` classification for the floating selection toolbar.
     *
     * When `false` or when platform text selection forwarding is unsupported, Compose falls back to
     * client-side `TextClassifier` classification for the floating selection toolbar. This flag has
     * no effect below Android 17 (API 37.2). Password fields (such as
     * [androidx.compose.foundation.text.BasicSecureTextField]) never forward selected text.
     */
    // TODO: Remove this flag once it has soaked (b/594679673)
    @field:Suppress("MutableBareField")
    @JvmField
    public var isActionModeTextSelectionForwardingEnabled: Boolean = true
}
