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

package androidx.compose.remote.core.focus;

import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 1D sequential focus search that traverses visible eligible focusable components ({@link
 * FocusManager#canFocus(Component)}) in document pre-order forward ({@link FocusDirection#NEXT}) or
 * reverse pre-order backward ({@link FocusDirection#PREVIOUS}).
 *
 * <p>Components with {@code PropertyKeys.CAN_FOCUS == 0} are skipped, while their visible
 * descendants remain eligible in traversal order.
 */
final class OneDimensionalFocusSearch {

    private OneDimensionalFocusSearch() {}

    static boolean isSupportedDirection(int direction) {
        return FocusDirection.isOneDimensional(direction);
    }

    /**
     * Finds the next eligible focusable component in {@code direction}.
     *
     * @param focusTargets visible focus target components already collected in document pre-order
     * @param currentComponent currently focused component, or {@code null} if none
     * @param direction {@link FocusDirection#NEXT} or {@link FocusDirection#PREVIOUS}
     * @param wrapAround whether traversal wraps around at the ends
     * @return next eligible focusable component, or {@code null} if none found
     */
    static @Nullable Component findNextComponent(
            @NonNull List<Component> focusTargets,
            @Nullable Component currentComponent,
            int direction,
            boolean wrapAround) {
        ArrayList<Component> eligible = new ArrayList<>(focusTargets.size());
        for (int i = 0; i < focusTargets.size(); i++) {
            Component component = focusTargets.get(i);
            if (FocusManager.canFocus(component)) {
                eligible.add(component);
            }
        }
        int count = eligible.size();
        if (count == 0) {
            return null;
        }
        int currentIndex = currentComponent != null ? eligible.indexOf(currentComponent) : -1;
        if (direction == FocusDirection.NEXT) {
            if (currentIndex == -1) {
                return eligible.get(0);
            } else if (currentIndex + 1 < count) {
                return eligible.get(currentIndex + 1);
            } else if (wrapAround) {
                return eligible.get(0);
            }
            return null;
        } else if (direction == FocusDirection.PREVIOUS) {
            if (currentIndex == -1) {
                return eligible.get(count - 1);
            } else if (currentIndex - 1 >= 0) {
                return eligible.get(currentIndex - 1);
            } else if (wrapAround) {
                return eligible.get(count - 1);
            }
            return null;
        }
        return null;
    }
}
