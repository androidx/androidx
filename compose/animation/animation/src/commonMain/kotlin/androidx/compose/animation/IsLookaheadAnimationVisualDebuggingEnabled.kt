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

package androidx.compose.animation

/**
 * True by default, but does not turn on animation visual debugging unless a non-null
 * [LookaheadAnimationVisualDebugConfig] is provided via [LocalLookaheadAnimationVisualDebugConfig].
 * When compiling with R8, this is automatically set to false and all internal visual debugging code
 * is stripped out.
 *
 * Opt out of stripping by adding the following to proguard-rules.pro: `-assumevalues class
 * androidx.compose.animation.IsLookaheadAnimationVisualDebuggingEnabledKt { boolean
 * isLookaheadAnimationVisualDebuggingForceEnabled return true; }`
 */
internal inline val isLookaheadAnimationVisualDebuggingEnabled: Boolean
    get() =
        isLookaheadAnimationVisualDebuggingEnabledDefault ||
            isLookaheadAnimationVisualDebuggingForceEnabled

internal val isLookaheadAnimationVisualDebuggingEnabledDefault: Boolean = true

internal val isLookaheadAnimationVisualDebuggingForceEnabled: Boolean = false
