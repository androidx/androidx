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

/** Property key identifiers used with {@link PropertyBundleModifierOperation}. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PropertyKeys {

    private PropertyKeys() {}

    /**
     * Property bundle key identifying a component's boolean focus state ({@code 0} or {@code 1}).
     */
    public static final int FOCUSED = 1;

    /**
     * Property bundle key identifying a component's pressed state ({@code 0} or {@code 1}).
     * 1 while the component is pressed, 0 otherwise. */
    public static final int PROPERTY_PRESSED = 2;

    /**
     * Property bundle key controlling whether a component can receive focus ({@code 0} for {@code
     * false}, {@code 1} for {@code true}; defaults to {@code true} when {@link #FOCUSED} is
     * present and omitted).
     */
    public static final int CAN_FOCUS = 34;

    /**
     * Property bundle key specifying the target component ID when moving focus forward
     * ({@code FOCUS_NEXT}).
     */
    public static final int FOCUS_NEXT_ID = 35;

    /**
     * Property bundle key specifying the target component ID when moving focus backward
     * ({@code FOCUS_PREVIOUS}).
     */
    public static final int FOCUS_PREVIOUS_ID = 36;

    /**
     * Property bundle key specifying the target component ID when moving focus left
     * ({@code FOCUS_LEFT}).
     */
    public static final int FOCUS_LEFT_ID = 37;

    /**
     * Property bundle key specifying the target component ID when moving focus right
     * ({@code FOCUS_RIGHT}).
     */
    public static final int FOCUS_RIGHT_ID = 38;

    /**
     * Property bundle key specifying the target component ID when moving focus up
     * ({@code FOCUS_UP}).
     */
    public static final int FOCUS_UP_ID = 39;

    /**
     * Property bundle key specifying the target component ID when moving focus down
     * ({@code FOCUS_DOWN}).
     */
    public static final int FOCUS_DOWN_ID = 40;
}
