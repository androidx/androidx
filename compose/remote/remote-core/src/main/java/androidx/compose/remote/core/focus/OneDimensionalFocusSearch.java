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

import org.jspecify.annotations.NonNull;

import java.util.List;

/**
 * 1D sequential focus search that traverses visible focusable components in document pre-order
 * forward ({@link FocusManager#FOCUS_NEXT}) or backward ({@link FocusManager#FOCUS_PREVIOUS}).
 */
final class OneDimensionalFocusSearch {

    private OneDimensionalFocusSearch() {}

    static boolean isSupportedDirection(int direction) {
        return direction == FocusManager.FOCUS_NEXT || direction == FocusManager.FOCUS_PREVIOUS;
    }

    /**
     * Finds the index of the next focusable component in {@code direction}.
     *
     * @param components visible focusable components in document pre-order
     * @param currentIndex index of the currently focused component, or {@code -1} if none
     * @param direction {@link FocusManager#FOCUS_NEXT} or {@link FocusManager#FOCUS_PREVIOUS}
     * @param wrapAround whether traversal wraps around at the ends
     * @return index of the next component in {@code components}, or {@code -1} if none found
     */
    static int findNextIndex(
            @NonNull List<Component> components,
            int currentIndex,
            int direction,
            boolean wrapAround) {
        int count = components.size();
        if (count == 0) {
            return -1;
        }
        if (direction == FocusManager.FOCUS_NEXT) {
            if (currentIndex == -1) {
                return 0;
            } else if (currentIndex + 1 < count) {
                return currentIndex + 1;
            } else if (wrapAround) {
                return 0;
            }
            return -1;
        } else if (direction == FocusManager.FOCUS_PREVIOUS) {
            if (currentIndex == -1) {
                return count - 1;
            } else if (currentIndex - 1 >= 0) {
                return currentIndex - 1;
            } else if (wrapAround) {
                return count - 1;
            }
            return -1;
        }
        return -1;
    }
}
