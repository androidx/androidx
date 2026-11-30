/*
 * Copyright (C) 2026 The Android Open Source Project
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
package androidx.compose.remote.core.operations.layout.managers.policies;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.RootLayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.layout.measure.MeasurePass;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Strategy interface for resolving LayoutManager measurement, layout application, animations, and
 * partial relayout boundaries.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface MeasurePolicy {
    /** Measures the given layout component within constraints. */
    void measure(
            @NonNull LayoutManager layout,
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure);

    /**
     * Returns true if the constraint cache may reuse a previous measure when the cached size fits
     * within wider incoming constraints (legacy pre-v5 behavior). Compositional measure requires
     * exact constraint equality.
     */
    default boolean allowLooseConstraintCache() {
        return true;
    }

    /**
     * Returns true if the constraint cache may skip re-measuring a component that has attached
     * {@code LayoutComputeOperation} modifiers.
     */
    default boolean allowCacheWithComputedLayout() {
        return true;
    }

    /** Applies the measured bounds and visibility of {@code component} for this policy. */
    default void applyLayout(
            @NonNull Component component,
            @NonNull RemoteContext context,
            @NonNull MeasurePass measure) {
        component.applyLegacyLayout(context, measure);
    }

    /** Advances any active bounds/visibility animations on {@code component} before painting. */
    default void animatingBounds(@NonNull Component component, @NonNull RemoteContext context) {
        component.animatingBoundsLegacy(context);
    }

    /** Paints any active bounds/visibility animation on {@code component}. */
    default boolean applyAnimationAsNeeded(
            @NonNull Component component, @NonNull PaintContext context) {
        return component.applyLegacyAnimationAsNeeded(context);
    }

    /** Returns true if {@code component} acts as a relayout boundary during invalidation. */
    default boolean isRelayoutBoundary(
            @NonNull Component component, @Nullable CoreDocument document) {
        return document != null
                ? component.isRelayoutBoundary(document)
                : component.isRelayoutBoundary();
    }

    /** Runs a partial relayout pass over dirty boundaries registered on {@code root}. */
    default void performPartialLayoutPass(
            @NonNull RootLayoutComponent root, @NonNull RemoteContext context) {
        root.performLegacyPartialLayoutPass(context);
    }
}
