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

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.operations.layout.CanvasContent;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.Container;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.LayoutComponentContent;
import androidx.compose.remote.core.operations.layout.PropertyBundleLookupOperation;
import androidx.compose.remote.core.operations.layout.PropertyBundleModifierOperation;
import androidx.compose.remote.core.operations.layout.PropertyKeys;
import androidx.compose.remote.core.operations.layout.RootLayoutComponent;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Simple focus manager that traverses a {@link CoreDocument}'s {@link Component} tree in pre-order
 * and moves focus forward ({@link #FOCUS_NEXT}) or backward ({@link #FOCUS_PREVIOUS}) across
 * visible components carrying the {@link PropertyKeys#FOCUSED} property in their {@link
 * PropertyBundleModifierOperation}.
 *
 * <p>Focus updates are propagated to document expressions and modifiers by overriding the output
 * integer variables of matching {@link PropertyBundleLookupOperation}s via {@link
 * RemoteContext#overrideInteger(int, int)}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class FocusManager {

    /** Integer value representing {@code false} (unfocused) for {@link PropertyKeys#FOCUSED}. */
    public static final int FOCUSED_FALSE = 0;

    /** Integer value representing {@code true} (focused) for {@link PropertyKeys#FOCUSED}. */
    public static final int FOCUSED_TRUE = 1;

    /** Move focus forward to the next focusable component in pre-order (wrapping around). */
    public static final int FOCUS_NEXT = 1;

    /** Move focus backward to the previous focusable component in pre-order (wrapping around). */
    public static final int FOCUS_PREVIOUS = 2;

    private final @NonNull CoreDocument mDocument;
    private final @NonNull Map<Component, Integer> mFocusedState = new HashMap<>();
    private boolean mHasPropertyBundles = false;

    /**
     * Creates a {@link FocusManager} bound to {@code document}.
     *
     * @param document owning document
     */
    public FocusManager(@NonNull CoreDocument document) {
        mDocument = document;
    }

    /**
     * Sets whether the owning document contains any {@link PropertyBundleModifierOperation}.
     *
     * <p>When {@code false}, focus queries and operations return {@code false} immediately without
     * traversing the component tree.
     *
     * @param hasPropertyBundles {@code true} if the document contains at least one property bundle
     */
    public void setHasPropertyBundles(boolean hasPropertyBundles) {
        mHasPropertyBundles = hasPropertyBundles;
    }

    /** Clears any tracked fallback focus state held by this manager. */
    public void reset() {
        mFocusedState.clear();
    }

    /**
     * Returns {@code true} if the document contains at least one visible component with a {@link
     * PropertyKeys#FOCUSED} entry in its {@link PropertyBundleModifierOperation}.
     *
     * @return {@code true} if at least one focusable component exists
     */
    public boolean hasFocusableComponents() {
        if (!mHasPropertyBundles) {
            return false;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return false;
        }
        return containsFocusableComponent(null, root);
    }

    /**
     * Populates {@code outBounds} with {@code [left, top, right, bottom]} in document root
     * coordinates for the currently focused visible component.
     *
     * @param context evaluation context holding property lookup variable states
     * @param outBounds 4-element array receiving {@code [left, top, right, bottom]}
     * @return {@code true} if a focused component with non-empty bounds was found
     */
    public boolean getFocusedBounds(@NonNull RemoteContext context, float @NonNull [] outBounds) {
        if (!mHasPropertyBundles || outBounds.length < 4) {
            return false;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return false;
        }
        ArrayList<Component> focusableComponents = new ArrayList<>();
        collectFocusableComponents(context, root, focusableComponents);
        Map<Component, List<PropertyBundleLookupOperation>> focusedLookups = new HashMap<>();
        collectFocusedLookups(mDocument.getOperations(), focusedLookups);

        for (int i = 0; i < focusableComponents.size(); i++) {
            Component component = focusableComponents.get(i);
            if (isComponentFocused(context, component, focusedLookups.get(component))) {
                return getComponentBounds(component, outBounds);
            }
        }
        return false;
    }

    /**
     * Navigates the {@link Component} UI tree of the document in pre-order, clears focus on the
     * currently focused component ({@code false} / {@code 0}), and sets focus on the next focusable
     * component ({@code true} / {@code 1}), wrapping around to the first focusable component after
     * the last.
     *
     * @param context evaluation context holding property lookup variable states
     * @return {@code true} if at least one focusable component was found and focus was updated
     */
    public boolean moveFocus(@NonNull RemoteContext context) {
        return moveFocus(context, FOCUS_NEXT);
    }

    /**
     * Returns {@code true} if the document currently has a visible focusable component with {@link
     * PropertyKeys#FOCUSED} set to a non-zero value.
     *
     * @param context evaluation context holding property lookup variable states
     * @return {@code true} if a visible component is currently focused
     */
    public boolean hasFocusedComponent(@NonNull RemoteContext context) {
        if (!mHasPropertyBundles) {
            return false;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return false;
        }
        ArrayList<Component> focusableComponents = new ArrayList<>();
        collectFocusableComponents(context, root, focusableComponents);
        if (focusableComponents.isEmpty()) {
            return false;
        }
        Map<Component, List<PropertyBundleLookupOperation>> focusedLookups = new HashMap<>();
        collectFocusedLookups(mDocument.getOperations(), focusedLookups);
        for (int i = 0; i < focusableComponents.size(); i++) {
            Component component = focusableComponents.get(i);
            if (isComponentFocused(context, component, focusedLookups.get(component))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Clears {@link PropertyKeys#FOCUSED} to {@link #FOCUSED_FALSE} on any currently focused
     * component in the document.
     *
     * @param context evaluation context holding property lookup variable states
     * @return {@code true} if any component's focus state was cleared
     */
    public boolean clearFocus(@NonNull RemoteContext context) {
        if (!mHasPropertyBundles) {
            return false;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return false;
        }
        ArrayList<Component> focusableComponents = new ArrayList<>();
        collectFocusableComponents(context, root, focusableComponents);
        if (focusableComponents.isEmpty()) {
            return false;
        }
        Map<Component, List<PropertyBundleLookupOperation>> focusedLookups = new HashMap<>();
        collectFocusedLookups(mDocument.getOperations(), focusedLookups);

        boolean changed = false;
        for (int i = 0; i < focusableComponents.size(); i++) {
            Component component = focusableComponents.get(i);
            List<PropertyBundleLookupOperation> compLookups = focusedLookups.get(component);
            if (isComponentFocused(context, component, compLookups)) {
                setComponentFocused(context, component, FOCUSED_FALSE, compLookups);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Moves focus within the document forward ({@link #FOCUS_NEXT}) or backward ({@link
     * #FOCUS_PREVIOUS}) through visible focusable components in pre-order, wrapping around at the
     * ends.
     *
     * @param context evaluation context holding property lookup variable states
     * @param direction {@link #FOCUS_NEXT} or {@link #FOCUS_PREVIOUS}
     * @return {@code true} if focus was updated
     */
    public boolean moveFocus(@NonNull RemoteContext context, int direction) {
        return moveFocus(context, direction, /* wrapAround= */ true);
    }

    /**
     * Moves focus within the document forward ({@link #FOCUS_NEXT}) or backward ({@link
     * #FOCUS_PREVIOUS}) through visible focusable components in pre-order.
     *
     * @param context evaluation context holding property lookup variable states
     * @param direction {@link #FOCUS_NEXT} or {@link #FOCUS_PREVIOUS}
     * @param wrapAround whether to wrap around at the ends; when {@code false}, returns {@code
     *     false} without changing focus when already at the end in {@code direction}
     * @return {@code true} if focus was updated
     */
    public boolean moveFocus(@NonNull RemoteContext context, int direction, boolean wrapAround) {
        if (!mHasPropertyBundles || (direction != FOCUS_NEXT && direction != FOCUS_PREVIOUS)) {
            return false;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return false;
        }

        ArrayList<Component> focusableComponents = new ArrayList<>();
        collectFocusableComponents(context, root, focusableComponents);
        if (focusableComponents.isEmpty()) {
            return false;
        }

        Map<Component, List<PropertyBundleLookupOperation>> focusedLookups = new HashMap<>();
        collectFocusedLookups(mDocument.getOperations(), focusedLookups);

        int currentIndex = -1;
        for (int i = 0; i < focusableComponents.size(); i++) {
            Component component = focusableComponents.get(i);
            if (isComponentFocused(context, component, focusedLookups.get(component))) {
                currentIndex = i;
                break;
            }
        }

        int count = focusableComponents.size();
        int nextIndex;
        if (direction == FOCUS_NEXT) {
            if (currentIndex == -1) {
                nextIndex = 0;
            } else if (currentIndex + 1 < count) {
                nextIndex = currentIndex + 1;
            } else if (wrapAround) {
                nextIndex = 0;
            } else {
                return false;
            }
        } else {
            if (currentIndex == -1) {
                nextIndex = count - 1;
            } else if (currentIndex - 1 >= 0) {
                nextIndex = currentIndex - 1;
            } else if (wrapAround) {
                nextIndex = count - 1;
            } else {
                return false;
            }
        }

        for (int i = 0; i < count; i++) {
            Component component = focusableComponents.get(i);
            List<PropertyBundleLookupOperation> compLookups = focusedLookups.get(component);
            if (i == nextIndex) {
                setComponentFocused(context, component, FOCUSED_TRUE, compLookups);
            } else if (isComponentFocused(context, component, compLookups)) {
                setComponentFocused(context, component, FOCUSED_FALSE, compLookups);
            }
        }

        return true;
    }

    private boolean isComponentFocused(
            @NonNull RemoteContext context,
            @NonNull Component component,
            @Nullable List<PropertyBundleLookupOperation> lookups) {
        if (lookups != null && !lookups.isEmpty()) {
            return context.getInteger(lookups.get(0).getValueId()) != FOCUSED_FALSE;
        }
        Integer tracked = mFocusedState.get(component);
        if (tracked != null) {
            return tracked != FOCUSED_FALSE;
        }
        PropertyBundleModifierOperation bundle = component.getPropertyBundle();
        return bundle != null
                && bundle.getValue(PropertyKeys.FOCUSED, FOCUSED_FALSE) != FOCUSED_FALSE;
    }

    private void setComponentFocused(
            @NonNull RemoteContext context,
            @NonNull Component component,
            int newValue,
            @Nullable List<PropertyBundleLookupOperation> lookups) {
        mFocusedState.put(component, newValue);
        if (lookups != null) {
            for (int i = 0; i < lookups.size(); i++) {
                context.overrideInteger(lookups.get(i).getValueId(), newValue);
            }
        }
    }

    private void collectFocusedLookups(
            @NonNull List<Operation> operations,
            @NonNull Map<Component, List<PropertyBundleLookupOperation>> focusedLookups) {
        for (int i = 0; i < operations.size(); i++) {
            Operation op = operations.get(i);
            if (op instanceof PropertyBundleLookupOperation) {
                PropertyBundleLookupOperation lookup = (PropertyBundleLookupOperation) op;
                if (lookup.getPropertyId() == PropertyKeys.FOCUSED) {
                    Component target = resolveLookupTarget(lookup);
                    if (target != null) {
                        List<PropertyBundleLookupOperation> list = focusedLookups.get(target);
                        if (list == null) {
                            list = new ArrayList<>(1);
                            focusedLookups.put(target, list);
                        }
                        list.add(lookup);
                    }
                }
            }
            if (op instanceof Container) {
                collectFocusedLookups(((Container) op).getList(), focusedLookups);
            }
        }
    }

    private @Nullable Component resolveLookupTarget(
            @NonNull PropertyBundleLookupOperation lookup) {
        Component target = mDocument.getComponent(lookup.getComponentId());
        if (target instanceof LayoutComponentContent || target instanceof CanvasContent) {
            target = target.getParent();
        }
        return target;
    }

    private static boolean getComponentBounds(
            @NonNull Component component, float @NonNull [] outBounds) {
        float width = component.getWidth();
        float height = component.getHeight();
        if (width <= 0f || height <= 0f) {
            return false;
        }
        float x = 0f;
        float y = 0f;
        Component current = component;
        while (current != null) {
            x += current.getX();
            y += current.getY();
            if (current instanceof LayoutComponent && current != component) {
                LayoutComponent layout = (LayoutComponent) current;
                x += layout.getPaddingLeft() + layout.getScrollX();
                y += layout.getPaddingTop() + layout.getScrollY();
            }
            current = current.getParent();
        }
        outBounds[0] = x;
        outBounds[1] = y;
        outBounds[2] = x + width;
        outBounds[3] = y + height;
        return true;
    }

    private static boolean hasFocusedProperty(@NonNull Component component) {
        PropertyBundleModifierOperation bundle = component.getPropertyBundle();
        return bundle != null && bundle.hasProperty(PropertyKeys.FOCUSED);
    }

    private static boolean containsFocusableComponent(
            @Nullable RemoteContext context, @NonNull Component component) {
        if (!Component.Visibility.isVisible(component.getMeasureVisibility(context))) {
            return false;
        }
        if (hasFocusedProperty(component)) {
            return true;
        }
        if (component instanceof LayoutComponent) {
            for (Component child : ((LayoutComponent) component).getChildrenComponents()) {
                if (containsFocusableComponent(context, child)) {
                    return true;
                }
            }
        } else {
            for (Operation op : component.getList()) {
                if (op instanceof Component
                        && containsFocusableComponent(context, (Component) op)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void collectFocusableComponents(
            @NonNull RemoteContext context,
            @NonNull Component component,
            @NonNull List<Component> out) {
        if (!Component.Visibility.isVisible(component.getMeasureVisibility(context))) {
            return;
        }
        if (hasFocusedProperty(component)) {
            out.add(component);
        }
        if (component instanceof LayoutComponent) {
            for (Component child : ((LayoutComponent) component).getChildrenComponents()) {
                collectFocusableComponents(context, child, out);
            }
        } else {
            for (Operation op : component.getList()) {
                if (op instanceof Component) {
                    collectFocusableComponents(context, (Component) op, out);
                }
            }
        }
    }
}
