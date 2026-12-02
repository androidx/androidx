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

package androidx.compose.animation

import kotlin.jvm.JvmField

/**
 * This is a collection of flags which are used to guard against regressions in some of the
 * "riskier" refactors or new feature support that is added to this module. A flag may start "off"
 * while its change rolls out, and is turned "on" once it is safe to do so. Flags that are "on" can
 * be toggled "off" by end consumers of this module in case the new path is causing a regression.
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
 *              ComposeAnimationFlags.SomeFeatureEnabled = false
 *              super.onCreate()
 *          }
 *      }
 *
 * In order to turn this off in a release environment, it is recommended to additionally utilize R8
 * rules which force a single value for the entire build artifact. This can result in the new code
 * paths being completely removed from the artifact, which can often have nontrivial positive
 * performance impact.
 *
 *      -assumevalues class androidx.compose.animation.ComposeAnimationFlags {
 *          public static boolean SomeFeatureEnabled return false
 *      }
 */
@ExperimentalAnimationApi
public object ComposeAnimationFlags {

    /**
     * When enabled, [SharedTransitionScope.sharedBounds] with
     * [SharedTransitionScope.ResizeMode.scaleToBounds] applies its enter/exit fade on the layer
     * that scales the content, instead of on the enter/exit layer. The scale layer keeps its
     * lookahead size for the whole transition, so the renderer rasterizes the faded content once
     * instead of every frame. Pixels may differ slightly from the old path.
     *
     * Disabled by default.
     */
    // TODO: b/591959226 - Cleanup feature flag
    @field:Suppress("MutableBareField")
    @JvmField
    public var isSharedBoundsFadeOnScaleLayerEnabled: Boolean = false
}
