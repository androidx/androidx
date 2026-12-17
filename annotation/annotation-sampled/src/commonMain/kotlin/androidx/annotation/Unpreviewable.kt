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

package androidx.annotation

/**
 * Denotes that a @[Sampled] `@Composable` function would otherwise require `@Preview`, but
 * previewing it would not make sense (for example, non-visual runtime/state/effect samples,
 * interactive-only focus samples, samples that rely on unprovided ambient state, or samples with
 * required parameters that do not make sense to give default values).
 *
 * Functions whose structural signatures cannot be invoked as standalone previews (such as
 * non-`@Composable` functions, local functions, extension functions with a receiver, generic
 * functions, `inline` or `suspend` functions, or functions with a non-`Unit` return type) should
 * **not** be annotated with `@Unpreviewable`.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.SOURCE)
annotation class Unpreviewable
