/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.compose.material

@Deprecated(
    message =
        "Compose Material 2 (androidx.compose.material) is deprecated and no longer recommended; " +
            "it has been superseded by Material 3. Remove this opt-in annotation when migrating " +
            "to Material 3. " +
            "See https://developer.android.com/develop/ui/compose/designsystems/material2-material3"
)
@RequiresOptIn(
    "This material API is experimental and is likely to change or to be removed in" + " the future."
)
@Retention(AnnotationRetention.BINARY)
public annotation class ExperimentalMaterialApi
