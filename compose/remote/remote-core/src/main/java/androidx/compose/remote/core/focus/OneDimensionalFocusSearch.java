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

import androidx.compose.remote.core.focus.FocusManager.FocusAssignResult;
import androidx.compose.remote.core.focus.FocusManager.FocusCandidateConsumer;
import androidx.compose.remote.core.focus.FocusManager.SearchResult;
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
     * Searches forward ({@link FocusDirection#NEXT}) or backward ({@link FocusDirection#PREVIOUS})
     * from {@code currentComponent} without wrapping around, invoking {@code consumer} on each
     * candidate until focus is granted, stopped, or the boundary is reached.
     *
     * @param focusTargets visible focus target components already collected in document pre-order
     * @param currentComponent currently focused component, or {@code null} if none
     * @param direction {@link FocusDirection#NEXT} or {@link FocusDirection#PREVIOUS}
     * @param consumer candidate handler returning the assignment outcome
     * @return {@link SearchResult#MOVED}, {@link SearchResult#STOPPED}, or {@link
     *     SearchResult#NOT_FOUND}
     */
    static @NonNull SearchResult searchNextComponent(
            @NonNull List<Component> focusTargets,
            @Nullable Component currentComponent,
            int direction,
            @NonNull FocusCandidateConsumer consumer) {
        ArrayList<Component> eligible = collectEligible(focusTargets);
        int count = eligible.size();
        if (count == 0) {
            return SearchResult.NOT_FOUND;
        }
        int currentIndex =
                currentComponent != null ? indexOfReference(eligible, currentComponent) : -1;
        if (direction == FocusDirection.NEXT) {
            int start = currentIndex == -1 ? 0 : currentIndex + 1;
            for (int i = start; i < count; i++) {
                FocusAssignResult result = consumer.onCandidate(eligible.get(i));
                if (result == FocusAssignResult.GRANTED) {
                    return SearchResult.MOVED;
                }
                if (result == FocusAssignResult.STOPPED) {
                    return SearchResult.STOPPED;
                }
            }
            return SearchResult.NOT_FOUND;
        } else if (direction == FocusDirection.PREVIOUS) {
            int start = currentIndex == -1 ? count - 1 : currentIndex - 1;
            for (int i = start; i >= 0; i--) {
                FocusAssignResult result = consumer.onCandidate(eligible.get(i));
                if (result == FocusAssignResult.GRANTED) {
                    return SearchResult.MOVED;
                }
                if (result == FocusAssignResult.STOPPED) {
                    return SearchResult.STOPPED;
                }
            }
            return SearchResult.NOT_FOUND;
        }
        return SearchResult.NOT_FOUND;
    }

    /**
     * Searches the wrapped portion of 1D traversal (from the start up to {@code currentComponent}
     * for {@link FocusDirection#NEXT}, or from the end down to {@code currentComponent} for {@link
     * FocusDirection#PREVIOUS}).
     *
     * @param focusTargets visible focus target components already collected in document pre-order
     * @param currentComponent currently focused component, or {@code null} if none
     * @param direction {@link FocusDirection#NEXT} or {@link FocusDirection#PREVIOUS}
     * @param consumer candidate handler returning the assignment outcome
     * @return {@link SearchResult#MOVED}, {@link SearchResult#STOPPED}, or {@link
     *     SearchResult#NOT_FOUND}
     */
    static @NonNull SearchResult searchWrapAround(
            @NonNull List<Component> focusTargets,
            @Nullable Component currentComponent,
            int direction,
            @NonNull FocusCandidateConsumer consumer) {
        ArrayList<Component> eligible = collectEligible(focusTargets);
        int count = eligible.size();
        if (count == 0 || currentComponent == null) {
            return SearchResult.NOT_FOUND;
        }
        int currentIndex = indexOfReference(eligible, currentComponent);
        if (currentIndex == -1) {
            return SearchResult.NOT_FOUND;
        }
        if (direction == FocusDirection.NEXT) {
            for (int i = 0; i <= currentIndex; i++) {
                FocusAssignResult result = consumer.onCandidate(eligible.get(i));
                if (result == FocusAssignResult.GRANTED) {
                    return SearchResult.MOVED;
                }
                if (result == FocusAssignResult.STOPPED) {
                    return SearchResult.STOPPED;
                }
            }
            return SearchResult.NOT_FOUND;
        } else if (direction == FocusDirection.PREVIOUS) {
            for (int i = count - 1; i >= currentIndex; i--) {
                FocusAssignResult result = consumer.onCandidate(eligible.get(i));
                if (result == FocusAssignResult.GRANTED) {
                    return SearchResult.MOVED;
                }
                if (result == FocusAssignResult.STOPPED) {
                    return SearchResult.STOPPED;
                }
            }
            return SearchResult.NOT_FOUND;
        }
        return SearchResult.NOT_FOUND;
    }

    private static @NonNull ArrayList<Component> collectEligible(
            @NonNull List<Component> focusTargets) {
        ArrayList<Component> eligible = new ArrayList<>(focusTargets.size());
        for (int i = 0; i < focusTargets.size(); i++) {
            Component component = focusTargets.get(i);
            if (FocusManager.canFocus(component)) {
                eligible.add(component);
            }
        }
        return eligible;
    }

    private static int indexOfReference(
            @NonNull List<Component> components, @NonNull Component target) {
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i) == target) {
                return i;
            }
        }
        return -1;
    }
}
