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

    /**
     * Property bundle key specifying a target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus enters this component from any direction. When present,
     * direction-specific {@code FOCUS_ON_ENTER_*_ID} keys in the same bundle are ignored.
     */
    public static final int FOCUS_ON_ENTER_ANY_ID = 41;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus enters this component in {@code FocusDirection.NEXT}.
     */
    public static final int FOCUS_ON_ENTER_NEXT_ID = 42;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus enters this component in {@code FocusDirection.PREVIOUS}.
     */
    public static final int FOCUS_ON_ENTER_PREVIOUS_ID = 43;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus enters this component in {@code FocusDirection.LEFT}.
     */
    public static final int FOCUS_ON_ENTER_LEFT_ID = 44;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus enters this component in {@code FocusDirection.RIGHT}.
     */
    public static final int FOCUS_ON_ENTER_RIGHT_ID = 45;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus enters this component in {@code FocusDirection.UP}.
     */
    public static final int FOCUS_ON_ENTER_UP_ID = 46;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus enters this component in {@code FocusDirection.DOWN}.
     */
    public static final int FOCUS_ON_ENTER_DOWN_ID = 47;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus enters this component in {@code FocusDirection.ENTER}.
     */
    public static final int FOCUS_ON_ENTER_ENTER_ID = 48;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus enters this component in {@code FocusDirection.EXIT}.
     */
    public static final int FOCUS_ON_ENTER_EXIT_ID = 49;

    /**
     * Property bundle key specifying a target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus exits this component in any direction. When present,
     * direction-specific {@code FOCUS_ON_EXIT_*_ID} keys in the same bundle are ignored.
     */
    public static final int FOCUS_ON_EXIT_ANY_ID = 50;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus exits this component in {@code FocusDirection.NEXT}.
     */
    public static final int FOCUS_ON_EXIT_NEXT_ID = 51;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus exits this component in {@code FocusDirection.PREVIOUS}.
     */
    public static final int FOCUS_ON_EXIT_PREVIOUS_ID = 52;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus exits this component in {@code FocusDirection.LEFT}.
     */
    public static final int FOCUS_ON_EXIT_LEFT_ID = 53;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus exits this component in {@code FocusDirection.RIGHT}.
     */
    public static final int FOCUS_ON_EXIT_RIGHT_ID = 54;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus exits this component in {@code FocusDirection.UP}.
     */
    public static final int FOCUS_ON_EXIT_UP_ID = 55;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus exits this component in {@code FocusDirection.DOWN}.
     */
    public static final int FOCUS_ON_EXIT_DOWN_ID = 56;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus exits this component in {@code FocusDirection.ENTER}.
     */
    public static final int FOCUS_ON_EXIT_ENTER_ID = 57;

    /**
     * Property bundle key specifying the target component ID (or {@code Integer.MIN_VALUE} to
     * cancel focus change) when focus exits this component in {@code FocusDirection.EXIT}.
     */
    public static final int FOCUS_ON_EXIT_EXIT_ID = 58;
}
