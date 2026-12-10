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

package androidx.compose.remote.core.operations.layout;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.RemoteContext;

import org.jspecify.annotations.NonNull;

/** Listener notified when a property of a {@link PropertyBundleModifierOperation} changes. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface PropertyListener {

    /**
     * Called after a property receives a new value. It is not called when the property is set to
     * the value it already holds.
     *
     * <p>It is also called the first time a property is set, regardless of value, because the
     * property had no value before.
     *
     * @param context the context of the operation that set the property
     * @param key the key of the property
     * @param value the new value stored in the bundle
     */
    void onPropertyChanged(@NonNull RemoteContext context, int key, int value);
}
