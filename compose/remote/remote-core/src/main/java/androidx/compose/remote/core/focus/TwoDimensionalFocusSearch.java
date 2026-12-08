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

import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.operations.layout.Component;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 2D spatial focus search matching Android {@code FocusFinder} / Compose {@code
 * TwoDimensionalFocusSearch} geometry rules (beam priority plus weighted major/minor axis
 * distance).
 *
 * <p>Bounds arrays are {@code [left, top, right, bottom]} in document root coordinates.
 */
final class TwoDimensionalFocusSearch {

    private static final int LEFT = 0;
    private static final int TOP = 1;
    private static final int RIGHT = 2;
    private static final int BOTTOM = 3;

    private TwoDimensionalFocusSearch() {}

    static boolean isSupportedDirection(int direction) {
        return direction == FocusManager.FOCUS_LEFT
                || direction == FocusManager.FOCUS_RIGHT
                || direction == FocusManager.FOCUS_UP
                || direction == FocusManager.FOCUS_DOWN;
    }

    /**
     * Finds the best spatial focus candidate in {@code direction}, searching siblings at the
     * active focusable's level first and stepping up to focusable ancestors when no sibling exists
     * in {@code direction}.
     *
     * @param context evaluation context for visibility checks
     * @param root document root layout component
     * @param currentComponent currently focused component, or {@code null} if none
     * @param direction one of {@link FocusManager#FOCUS_LEFT}, {@link FocusManager#FOCUS_RIGHT},
     *     {@link FocusManager#FOCUS_UP}, or {@link FocusManager#FOCUS_DOWN}
     * @param sourceBounds optional origin rect {@code [left, top, right, bottom]}; when {@code
     *     null}, uses {@code currentComponent}'s bounds or an entry corner of the top-level
     *     focusable bounding box
     * @return the best focus candidate component, or {@code null} if none found
     */
    static @Nullable Component findNextComponent(
            @NonNull RemoteContext context,
            @NonNull Component root,
            @Nullable Component currentComponent,
            int direction,
            float @Nullable [] sourceBounds) {
        if (currentComponent == null) {
            ArrayList<Component> topLevel = new ArrayList<>();
            FocusManager.collectDirectFocusableChildren(context, root, topLevel);
            if (topLevel.isEmpty()) {
                return null;
            }
            float[] originBounds;
            if (sourceBounds != null && sourceBounds.length >= 4) {
                originBounds = sourceBounds;
            } else {
                originBounds = computeEntryOriginBounds(topLevel, direction);
                if (originBounds == null) {
                    return (direction == FocusManager.FOCUS_LEFT
                                    || direction == FocusManager.FOCUS_UP)
                            ? topLevel.get(topLevel.size() - 1)
                            : topLevel.get(0);
                }
            }
            return findBestCandidate(topLevel, /* excluded= */ null, originBounds, direction);
        }

        float[] originBounds;
        if (sourceBounds != null && sourceBounds.length >= 4) {
            originBounds = sourceBounds;
        } else {
            originBounds = new float[4];
            if (!FocusManager.getComponentBounds(currentComponent, originBounds)) {
                return null;
            }
        }

        Component excluded = currentComponent;
        Component parent = FocusManager.findFocusableAncestor(context, currentComponent);
        ArrayList<Component> siblings = new ArrayList<>();
        while (true) {
            Component container = parent != null ? parent : root;
            siblings.clear();
            FocusManager.collectDirectFocusableChildren(context, container, siblings);
            Component best = findBestCandidate(siblings, excluded, originBounds, direction);
            if (best != null) {
                return best;
            }
            if (parent == null) {
                return null;
            }
            excluded = parent;
            parent = FocusManager.findFocusableAncestor(context, parent);
        }
    }

    /**
     * Finds the best direct focusable child when entering {@code container} via {@link
     * FocusManager#FOCUS_ENTER}.
     *
     * @param context evaluation context for visibility checks
     * @param container focused container component (or document root when nothing is focused)
     * @return the best direct focusable child, or {@code null} if {@code container} has none
     */
    static @Nullable Component findChildForFocusEnter(
            @NonNull RemoteContext context, @NonNull Component container) {
        ArrayList<Component> children = new ArrayList<>();
        FocusManager.collectDirectFocusableChildren(context, container, children);
        if (children.isEmpty()) {
            return null;
        }
        if (children.size() == 1) {
            return children.get(0);
        }
        float[] containerBounds = new float[4];
        float[] originBounds;
        if (FocusManager.getComponentBounds(container, containerBounds)) {
            originBounds =
                    new float[] {
                        containerBounds[LEFT],
                        containerBounds[TOP],
                        containerBounds[LEFT],
                        containerBounds[TOP],
                    };
        } else {
            originBounds = computeEntryOriginBounds(children, FocusManager.FOCUS_RIGHT);
            if (originBounds == null) {
                return children.get(0);
            }
        }
        Component best =
                findBestCandidate(
                        children, /* excluded= */ null, originBounds, FocusManager.FOCUS_RIGHT);
        if (best == null) {
            float[] fallbackOrigin = computeEntryOriginBounds(children, FocusManager.FOCUS_RIGHT);
            if (fallbackOrigin != null) {
                best =
                        findBestCandidate(
                                children,
                                /* excluded= */ null,
                                fallbackOrigin,
                                FocusManager.FOCUS_RIGHT);
            }
        }
        return best != null ? best : children.get(0);
    }

    private static @Nullable Component findBestCandidate(
            @NonNull List<Component> candidates,
            @Nullable Component excluded,
            float @NonNull [] originBounds,
            int direction) {
        Component bestComponent = null;
        float[] bestBounds = null;
        float[] candidateBounds = new float[4];
        for (int i = 0; i < candidates.size(); i++) {
            Component candidate = candidates.get(i);
            if (candidate == excluded) {
                continue;
            }
            if (!FocusManager.getComponentBounds(candidate, candidateBounds)) {
                continue;
            }
            if (isBetterCandidate(candidateBounds, bestBounds, originBounds, direction)) {
                bestComponent = candidate;
                if (bestBounds == null) {
                    bestBounds = new float[4];
                }
                System.arraycopy(candidateBounds, 0, bestBounds, 0, 4);
            }
        }
        return bestComponent;
    }

    private static float @Nullable [] computeEntryOriginBounds(
            @NonNull List<Component> components, int direction) {
        float minLeft = Float.POSITIVE_INFINITY;
        float minTop = Float.POSITIVE_INFINITY;
        float maxRight = Float.NEGATIVE_INFINITY;
        float maxBottom = Float.NEGATIVE_INFINITY;
        float[] bounds = new float[4];
        boolean foundAny = false;
        for (int i = 0; i < components.size(); i++) {
            if (FocusManager.getComponentBounds(components.get(i), bounds)) {
                foundAny = true;
                if (bounds[LEFT] < minLeft) {
                    minLeft = bounds[LEFT];
                }
                if (bounds[TOP] < minTop) {
                    minTop = bounds[TOP];
                }
                if (bounds[RIGHT] > maxRight) {
                    maxRight = bounds[RIGHT];
                }
                if (bounds[BOTTOM] > maxBottom) {
                    maxBottom = bounds[BOTTOM];
                }
            }
        }
        if (!foundAny) {
            return null;
        }
        if (direction == FocusManager.FOCUS_LEFT || direction == FocusManager.FOCUS_UP) {
            return new float[] {maxRight, maxBottom, maxRight, maxBottom};
        }
        return new float[] {minLeft, minTop, minLeft, minTop};
    }

    static boolean isBetterCandidate(
            float @NonNull [] proposed,
            float @Nullable [] current,
            float @NonNull [] source,
            int direction) {
        if (!isCandidate(source, proposed, direction)) {
            return false;
        }
        if (current == null || !isCandidate(source, current, direction)) {
            return true;
        }
        if (beamBeats(source, proposed, current, direction)) {
            return true;
        }
        if (beamBeats(source, current, proposed, direction)) {
            return false;
        }
        return weightedDistance(source, proposed, direction)
                < weightedDistance(source, current, direction);
    }

    private static boolean isCandidate(
            float @NonNull [] source, float @NonNull [] candidate, int direction) {
        switch (direction) {
            case FocusManager.FOCUS_LEFT:
                return (source[RIGHT] > candidate[RIGHT] || source[LEFT] >= candidate[RIGHT])
                        && source[LEFT] > candidate[LEFT];
            case FocusManager.FOCUS_RIGHT:
                return (source[LEFT] < candidate[LEFT] || source[RIGHT] <= candidate[LEFT])
                        && source[RIGHT] < candidate[RIGHT];
            case FocusManager.FOCUS_UP:
                return (source[BOTTOM] > candidate[BOTTOM] || source[TOP] >= candidate[BOTTOM])
                        && source[TOP] > candidate[TOP];
            case FocusManager.FOCUS_DOWN:
                return (source[TOP] < candidate[TOP] || source[BOTTOM] <= candidate[TOP])
                        && source[BOTTOM] < candidate[BOTTOM];
            default:
                return false;
        }
    }

    private static boolean beamBeats(
            float @NonNull [] source,
            float @NonNull [] rect1,
            float @NonNull [] rect2,
            int direction) {
        if (inSourceBeam(source, rect2, direction) || !inSourceBeam(source, rect1, direction)) {
            return false;
        }
        if (!isInDirectionOfSearch(source, rect2, direction)) {
            return true;
        }
        if (direction == FocusManager.FOCUS_LEFT || direction == FocusManager.FOCUS_RIGHT) {
            return true;
        }
        return majorAxisDistance(source, rect1, direction)
                < majorAxisDistanceToFarEdge(source, rect2, direction);
    }

    private static boolean inSourceBeam(
            float @NonNull [] source, float @NonNull [] rect, int direction) {
        if (direction == FocusManager.FOCUS_LEFT || direction == FocusManager.FOCUS_RIGHT) {
            return rect[BOTTOM] > source[TOP] && rect[TOP] < source[BOTTOM];
        }
        return rect[RIGHT] > source[LEFT] && rect[LEFT] < source[RIGHT];
    }

    private static boolean isInDirectionOfSearch(
            float @NonNull [] source, float @NonNull [] rect, int direction) {
        switch (direction) {
            case FocusManager.FOCUS_LEFT:
                return source[LEFT] >= rect[RIGHT];
            case FocusManager.FOCUS_RIGHT:
                return source[RIGHT] <= rect[LEFT];
            case FocusManager.FOCUS_UP:
                return source[TOP] >= rect[BOTTOM];
            case FocusManager.FOCUS_DOWN:
                return source[BOTTOM] <= rect[TOP];
            default:
                return false;
        }
    }

    private static float majorAxisDistance(
            float @NonNull [] source, float @NonNull [] dest, int direction) {
        float distance;
        switch (direction) {
            case FocusManager.FOCUS_LEFT:
                distance = source[LEFT] - dest[RIGHT];
                break;
            case FocusManager.FOCUS_RIGHT:
                distance = dest[LEFT] - source[RIGHT];
                break;
            case FocusManager.FOCUS_UP:
                distance = source[TOP] - dest[BOTTOM];
                break;
            case FocusManager.FOCUS_DOWN:
                distance = dest[TOP] - source[BOTTOM];
                break;
            default:
                return 0f;
        }
        return Math.max(0f, distance);
    }

    private static float majorAxisDistanceToFarEdge(
            float @NonNull [] source, float @NonNull [] dest, int direction) {
        float distance;
        switch (direction) {
            case FocusManager.FOCUS_LEFT:
                distance = source[LEFT] - dest[LEFT];
                break;
            case FocusManager.FOCUS_RIGHT:
                distance = dest[RIGHT] - source[RIGHT];
                break;
            case FocusManager.FOCUS_UP:
                distance = source[TOP] - dest[TOP];
                break;
            case FocusManager.FOCUS_DOWN:
                distance = dest[BOTTOM] - source[BOTTOM];
                break;
            default:
                return 1f;
        }
        return Math.max(1f, distance);
    }

    private static float minorAxisDistance(
            float @NonNull [] source, float @NonNull [] dest, int direction) {
        if (direction == FocusManager.FOCUS_LEFT || direction == FocusManager.FOCUS_RIGHT) {
            return ((source[TOP] + source[BOTTOM]) * 0.5f) - ((dest[TOP] + dest[BOTTOM]) * 0.5f);
        }
        return ((source[LEFT] + source[RIGHT]) * 0.5f) - ((dest[LEFT] + dest[RIGHT]) * 0.5f);
    }

    private static double weightedDistance(
            float @NonNull [] source, float @NonNull [] candidate, int direction) {
        double major = majorAxisDistance(source, candidate, direction);
        double minor = minorAxisDistance(source, candidate, direction);
        return 13.0 * major * major + minor * minor;
    }
}
