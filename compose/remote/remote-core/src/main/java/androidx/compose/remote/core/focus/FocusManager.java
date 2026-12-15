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
import androidx.compose.remote.core.operations.layout.CanvasOperations;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.Container;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.LayoutComponentContent;
import androidx.compose.remote.core.operations.layout.PropertyBundleLookupOperation;
import androidx.compose.remote.core.operations.layout.PropertyBundleModifierOperation;
import androidx.compose.remote.core.operations.layout.PropertyKeys;
import androidx.compose.remote.core.operations.layout.RootLayoutComponent;
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Focus manager that traverses a {@link CoreDocument}'s {@link Component} tree and moves focus
 * sequentially ({@link FocusDirection#NEXT}, {@link FocusDirection#PREVIOUS}), spatially ({@link
 * FocusDirection#LEFT}, {@link FocusDirection#RIGHT}, {@link FocusDirection#UP}, {@link
 * FocusDirection#DOWN}), or hierarchically ({@link FocusDirection#ENTER}, {@link
 * FocusDirection#EXIT}) across visible components carrying the {@link PropertyKeys#FOCUSED}
 * property in their {@link PropertyBundleModifierOperation}.
 *
 * <p>Focus updates are propagated to document expressions and modifiers by overriding the output
 * integer variables of matching {@link PropertyBundleLookupOperation}s via {@link
 * RemoteContext#overrideInteger(int, int)}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class FocusManager {

    /**
     * Callback interface implemented by the host player to synchronize internal Remote Compose
     * focus state with the Android View system and accessibility virtual views.
     */
    public interface OwnerFocusCallback {
        /**
         * Requests focus on the host View when focus is granted internally.
         *
         * @return {@code true} if the host View is already focused or successfully took focus,
         *     {@code false} if focus could not be granted
         */
        boolean onRequestOwnerFocus();

        /** Clears focus on the host View when internal focus is cleared. */
        void onClearOwnerFocus();

        /**
         * Requests the host View to move focus outside the document in {@code direction} when no
         * internal focus target exists in that direction.
         *
         * @param direction one of the {@link FocusDirection} constants
         * @return {@code true} if focus moved to an external view, {@code false} otherwise
         */
        default boolean onMoveOwnerFocus(int direction) {
            return false;
        }

        /**
         * Notifies the host View when the focused component ID changes so accessibility helpers can
         * synchronize virtual view keyboard focus.
         *
         * @param previousComponentId previous focused component ID, or {@code -1} if none
         * @param currentComponentId newly focused component ID, or {@code -1} if none
         */
        default void onFocusedComponentChanged(int previousComponentId, int currentComponentId) {}
    }

    /** Integer value representing {@code false} (unfocused) for {@link PropertyKeys#FOCUSED}. */
    public static final int FOCUSED_FALSE = 0;

    /** Integer value representing {@code true} (focused) for {@link PropertyKeys#FOCUSED}. */
    public static final int FOCUSED_TRUE = 1;

    /** Integer value representing {@code false} for {@link PropertyKeys#CAN_FOCUS}. */
    public static final int CAN_FOCUS_FALSE = 0;

    /** Integer value representing {@code true} for {@link PropertyKeys#CAN_FOCUS}. */
    public static final int CAN_FOCUS_TRUE = 1;

    private final @NonNull CoreDocument mDocument;
    private @Nullable Component mFocusedComponent = null;
    private boolean mHasFocusableContent = false;
    private @Nullable OwnerFocusCallback mOwnerFocusCallback = null;
    private int mLastNotifiedFocusedComponentId = -1;

    /**
     * Creates a {@link FocusManager} bound to {@code document}.
     *
     * @param document owning document
     */
    public FocusManager(@NonNull CoreDocument document) {
        mDocument = document;
    }

    /**
     * Sets whether the owning document contains any component whose {@link
     * PropertyBundleModifierOperation} includes {@link PropertyKeys#FOCUSED}.
     *
     * <p>When {@code false}, focus queries and operations return {@code false} immediately without
     * traversing the component tree.
     *
     * @param hasFocusableContent {@code true} if the document contains focusable content
     */
    public void setHasFocusableContent(boolean hasFocusableContent) {
        mHasFocusableContent = hasFocusableContent;
    }

    /** Returns whether the document has focusable content enabled for traversal. */
    boolean hasFocusableContent() {
        return mHasFocusableContent;
    }

    /** Clears any tracked focus state held by this manager. */
    public void reset() {
        mFocusedComponent = null;
        mLastNotifiedFocusedComponentId = -1;
    }

    /**
     * Registers or clears the {@link OwnerFocusCallback} used to synchronize focus with the host
     * player View and accessibility delegates.
     *
     * @param callback host owner focus callback, or {@code null} to clear
     */
    public void setOwnerFocusCallback(@Nullable OwnerFocusCallback callback) {
        mOwnerFocusCallback = callback;
        mLastNotifiedFocusedComponentId = -1;
    }

    /** Returns the currently registered {@link OwnerFocusCallback}, or {@code null} if none. */
    public @Nullable OwnerFocusCallback getOwnerFocusCallback() {
        return mOwnerFocusCallback;
    }

    /**
     * Returns {@code true} if the document contains at least one visible component with a {@link
     * PropertyKeys#FOCUSED} entry in its {@link PropertyBundleModifierOperation}.
     *
     * @return {@code true} if at least one focusable component exists
     */
    public boolean hasFocusableComponents() {
        if (!mHasFocusableContent) {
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
        if (outBounds.length < 4) {
            return false;
        }
        Component focused = getActiveFocusedComponent(context);
        return focused != null && getComponentBounds(focused, outBounds);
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
        return moveFocus(context, FocusDirection.NEXT);
    }

    /**
     * Requests focus on the visible component with {@code targetComponentId} using {@link
     * FocusDirection#ENTER}.
     *
     * <p>If the target component is a deactivated focus group ({@code PropertyKeys.CAN_FOCUS ==
     * 0}), focus is granted to its best eligible focusable descendant.
     *
     * @param context evaluation context holding property lookup variable states
     * @param targetComponentId component identifier of the focus target or focus group
     * @return {@code true} if focus was granted to the target (or an eligible descendant)
     */
    public boolean requestFocus(@NonNull RemoteContext context, int targetComponentId) {
        return requestFocus(context, targetComponentId, FocusDirection.ENTER);
    }

    /**
     * Requests focus on the visible component with {@code targetComponentId} in {@code direction}.
     *
     * <p>If the target component is a deactivated focus group ({@code PropertyKeys.CAN_FOCUS ==
     * 0}), {@code direction} selects the best eligible focusable descendant to enter.
     *
     * @param context evaluation context holding property lookup variable states
     * @param targetComponentId component identifier of the focus target or focus group
     * @param direction one of the {@link FocusDirection} constants
     * @return {@code true} if focus was granted to the target (or an eligible descendant)
     */
    public boolean requestFocus(
            @NonNull RemoteContext context, int targetComponentId, int direction) {
        if (!mHasFocusableContent || !FocusDirection.isValid(direction)) {
            return false;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return false;
        }

        ArrayList<Component> focusTargets = new ArrayList<>();
        collectFocusTargetComponents(context, root, focusTargets);
        if (focusTargets.isEmpty()) {
            return false;
        }

        Component nextComponent =
                resolveCustomFocusTarget(context, root, targetComponentId, direction);
        if (nextComponent == null || !containsReference(focusTargets, nextComponent)) {
            return false;
        }

        Map<Component, List<PropertyBundleLookupOperation>> focusedLookups = new HashMap<>();
        collectFocusedLookups(mDocument.getOperations(), focusedLookups);

        Component currentComponent = findCurrentlyFocusedComponent(focusTargets);

        return applyFocusChange(context, focusedLookups, currentComponent, nextComponent);
    }

    /**
     * Returns {@code true} if the document currently has a visible focusable component with {@link
     * PropertyKeys#FOCUSED} set to a non-zero value.
     *
     * @param context evaluation context holding property lookup variable states
     * @return {@code true} if a visible component is currently focused
     */
    public boolean hasFocusedComponent(@NonNull RemoteContext context) {
        return getFocusedComponentId(context) != -1;
    }

    /**
     * Returns the component ID of the currently focused visible focusable component, or {@code -1}
     * if no visible focusable component is currently focused.
     *
     * @param context evaluation context holding property lookup variable states
     * @return currently focused component ID, or {@code -1} if none
     */
    public int getFocusedComponentId(@NonNull RemoteContext context) {
        Component focused = getActiveFocusedComponent(context);
        return focused != null ? focused.getComponentId() : -1;
    }

    private @Nullable Component getActiveFocusedComponent(@NonNull RemoteContext context) {
        if (!mHasFocusableContent || mFocusedComponent == null || !canFocus(mFocusedComponent)) {
            return null;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return null;
        }
        ArrayList<Component> focusableComponents = new ArrayList<>();
        collectFocusableComponents(context, root, focusableComponents);
        return containsReference(focusableComponents, mFocusedComponent) ? mFocusedComponent : null;
    }

    /**
     * Clears {@link PropertyKeys#FOCUSED} to {@link #FOCUSED_FALSE} on any currently focused
     * component in the document and notifies the {@link OwnerFocusCallback} to clear host view
     * focus.
     *
     * @param context evaluation context holding property lookup variable states
     * @return {@code true} if any component's focus state was cleared
     */
    public boolean clearFocus(@NonNull RemoteContext context) {
        return clearFocus(context, /* forced= */ false, /* clearOwnerFocus= */ true);
    }

    /**
     * Clears {@link PropertyKeys#FOCUSED} to {@link #FOCUSED_FALSE} on any currently focused
     * component in the document and notifies the {@link OwnerFocusCallback} to clear host view
     * focus.
     *
     * <p>{@code forced} is accepted for wire and API parity with {@code focusProperties.onExit}
     * cancellation, which is not yet implemented; focus is currently cleared unconditionally.
     *
     * @param context evaluation context holding property lookup variable states
     * @param forced whether to force clearing focus
     * @return {@code true} if any component's focus state was cleared
     */
    public boolean clearFocus(@NonNull RemoteContext context, boolean forced) {
        return clearFocus(context, forced, /* clearOwnerFocus= */ true);
    }

    /**
     * Clears {@link PropertyKeys#FOCUSED} to {@link #FOCUSED_FALSE} on any currently focused
     * component in the document.
     *
     * <p>{@code forced} is accepted for wire and API parity with {@code focusProperties.onExit}
     * cancellation, which is not yet implemented; focus is currently cleared unconditionally.
     *
     * @param context evaluation context holding property lookup variable states
     * @param forced whether to force clearing focus
     * @param clearOwnerFocus if {@code true}, invokes {@link
     *     OwnerFocusCallback#onClearOwnerFocus()} on the registered callback
     * @return {@code true} if any component's focus state was cleared
     */
    public boolean clearFocus(
            @NonNull RemoteContext context, boolean forced, boolean clearOwnerFocus) {
        if (!mHasFocusableContent) {
            return false;
        }
        Component previousTracked = mFocusedComponent;
        mFocusedComponent = null;

        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        boolean hadActiveFocused = false;
        int prevComponentId = -1;
        if (previousTracked != null) {
            Map<Component, List<PropertyBundleLookupOperation>> focusedLookups = new HashMap<>();
            collectFocusedLookups(mDocument.getOperations(), focusedLookups);
            setComponentFocused(context, FOCUSED_FALSE, focusedLookups.get(previousTracked));
            if (root != null && canFocus(previousTracked)) {
                ArrayList<Component> focusTargets = new ArrayList<>();
                collectFocusTargetComponents(context, root, focusTargets);
                if (containsReference(focusTargets, previousTracked)) {
                    hadActiveFocused = true;
                    prevComponentId = previousTracked.getComponentId();
                }
            }
        }

        int notifiedPrevId =
                prevComponentId != -1 ? prevComponentId : mLastNotifiedFocusedComponentId;
        mLastNotifiedFocusedComponentId = -1;
        if (mOwnerFocusCallback != null && notifiedPrevId != -1) {
            mOwnerFocusCallback.onFocusedComponentChanged(notifiedPrevId, -1);
        }
        if (clearOwnerFocus && mOwnerFocusCallback != null) {
            mOwnerFocusCallback.onClearOwnerFocus();
        }
        if (previousTracked != null) {
            context.needsRepaint();
        }
        return hadActiveFocused;
    }

    /**
     * Moves focus within the document sequentially ({@link FocusDirection#NEXT}, {@link
     * FocusDirection#PREVIOUS}, wrapping around at the ends), spatially ({@link
     * FocusDirection#LEFT}, {@link FocusDirection#RIGHT}, {@link FocusDirection#UP}, {@link
     * FocusDirection#DOWN}, without wrapping), or hierarchically ({@link FocusDirection#ENTER},
     * {@link FocusDirection#EXIT}).
     *
     * @param context evaluation context holding property lookup variable states
     * @param direction one of the {@link FocusDirection} constants
     * @return {@code true} if focus was updated
     */
    public boolean moveFocus(@NonNull RemoteContext context, int direction) {
        return moveFocus(context, direction, /* wrapAround= */ true);
    }

    /**
     * Moves focus within the document sequentially ({@link FocusDirection#NEXT}, {@link
     * FocusDirection#PREVIOUS}), spatially ({@link FocusDirection#LEFT}, {@link
     * FocusDirection#RIGHT}, {@link FocusDirection#UP}, {@link FocusDirection#DOWN}), or
     * hierarchically ({@link FocusDirection#ENTER}, {@link FocusDirection#EXIT}).
     *
     * @param context evaluation context holding property lookup variable states
     * @param direction one of the {@link FocusDirection} constants
     * @param wrapAround whether 1D traversal ({@link FocusDirection#NEXT} / {@link
     *     FocusDirection#PREVIOUS}) wraps around at the ends; ignored for 2D directional and
     *     enter/exit moves
     * @return {@code true} if focus was updated
     */
    public boolean moveFocus(@NonNull RemoteContext context, int direction, boolean wrapAround) {
        return moveFocusInternal(context, direction, wrapAround, /* sourceBounds= */ null);
    }

    /**
     * Moves focus within the document using an optional {@code sourceBounds} origin rectangle
     * {@code [left, top, right, bottom]} in document coordinates for 2D directional search (for
     * example, when focus enters the document from an adjacent host view).
     *
     * @param context evaluation context holding property lookup variable states
     * @param direction one of the {@link FocusDirection} constants
     * @param sourceBounds optional origin rect {@code [left, top, right, bottom]} in document root
     *     coordinates; ignored for 1D and enter/exit directions
     * @return {@code true} if focus was updated
     */
    public boolean moveFocus(
            @NonNull RemoteContext context, int direction, float @Nullable [] sourceBounds) {
        return moveFocusInternal(context, direction, /* wrapAround= */ true, sourceBounds);
    }

    private boolean moveFocusInternal(
            @NonNull RemoteContext context,
            int direction,
            boolean wrapAround,
            float @Nullable [] sourceBounds) {
        boolean is1d = OneDimensionalFocusSearch.isSupportedDirection(direction);
        boolean is2d = TwoDimensionalFocusSearch.isSupportedDirection(direction);
        boolean isEnter = direction == FocusDirection.ENTER;
        boolean isExit = direction == FocusDirection.EXIT;
        if (!mHasFocusableContent || (!is1d && !is2d && !isEnter && !isExit)) {
            return false;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return false;
        }

        ArrayList<Component> focusTargets = new ArrayList<>();
        collectFocusTargetComponents(context, root, focusTargets);
        if (focusTargets.isEmpty()) {
            return false;
        }

        Component currentComponent = findCurrentlyFocusedComponent(focusTargets);

        Component nextComponent;
        Integer customTargetId =
                currentComponent != null && (is1d || is2d)
                        ? getCustomFocusTargetId(currentComponent, direction)
                        : null;
        if (customTargetId != null) {
            nextComponent = resolveCustomFocusTarget(context, root, customTargetId, direction);
        } else if (isEnter) {
            Component container = currentComponent != null ? currentComponent : root;
            nextComponent =
                    TwoDimensionalFocusSearch.findChildForFocusEnter(
                            context, container, FocusDirection.ENTER);
        } else if (isExit) {
            nextComponent =
                    currentComponent != null
                            ? findFocusableAncestor(context, currentComponent)
                            : null;
        } else if (is2d) {
            nextComponent =
                    TwoDimensionalFocusSearch.findNextComponent(
                            context, root, currentComponent, direction, sourceBounds);
        } else {
            nextComponent =
                    OneDimensionalFocusSearch.findNextComponent(
                            focusTargets, currentComponent, direction, /* wrapAround= */ false);
        }

        if (nextComponent == null && customTargetId == null && (is1d || is2d)) {
            if (currentComponent != null
                    && mOwnerFocusCallback != null
                    && mOwnerFocusCallback.onMoveOwnerFocus(direction)) {
                return true;
            }
            if (is1d && wrapAround) {
                nextComponent =
                        OneDimensionalFocusSearch.findNextComponent(
                                focusTargets, currentComponent, direction, /* wrapAround= */ true);
            }
        }
        if (nextComponent == null || !containsReference(focusTargets, nextComponent)) {
            return false;
        }

        Map<Component, List<PropertyBundleLookupOperation>> focusedLookups = new HashMap<>();
        collectFocusedLookups(mDocument.getOperations(), focusedLookups);

        return applyFocusChange(context, focusedLookups, currentComponent, nextComponent);
    }

    private @Nullable Component findCurrentlyFocusedComponent(
            @NonNull List<Component> focusTargets) {
        if (mFocusedComponent != null
                && canFocus(mFocusedComponent)
                && containsReference(focusTargets, mFocusedComponent)) {
            return mFocusedComponent;
        }
        return null;
    }

    private boolean applyFocusChange(
            @NonNull RemoteContext context,
            @NonNull Map<Component, List<PropertyBundleLookupOperation>> focusedLookups,
            @Nullable Component currentComponent,
            @NonNull Component nextComponent) {
        if (mOwnerFocusCallback != null && !mOwnerFocusCallback.onRequestOwnerFocus()) {
            return false;
        }

        Component previousTracked = mFocusedComponent;
        int prevComponentId = currentComponent != null ? currentComponent.getComponentId() : -1;
        int nextComponentId = nextComponent.getComponentId();

        boolean changed = previousTracked != nextComponent;
        if (previousTracked != null && previousTracked != nextComponent) {
            setComponentFocused(context, FOCUSED_FALSE, focusedLookups.get(previousTracked));
        }
        mFocusedComponent = nextComponent;
        if (changed) {
            setComponentFocused(context, FOCUSED_TRUE, focusedLookups.get(nextComponent));
        }

        if (mOwnerFocusCallback != null
                && (prevComponentId != nextComponentId
                        || mLastNotifiedFocusedComponentId != nextComponentId)) {
            int notifiedPrevId =
                    prevComponentId != -1 && prevComponentId != nextComponentId
                            ? prevComponentId
                            : mLastNotifiedFocusedComponentId;
            mLastNotifiedFocusedComponentId = nextComponentId;
            mOwnerFocusCallback.onFocusedComponentChanged(notifiedPrevId, nextComponentId);
        }
        if (changed) {
            context.needsRepaint();
        }
        return true;
    }

    private @Nullable Component resolveCustomFocusTarget(
            @NonNull RemoteContext context,
            @NonNull RootLayoutComponent root,
            int targetId,
            int direction) {
        Component target = findVisibleComponentById(context, root, targetId);
        if (target == null) {
            return null;
        }
        if (canFocus(target)) {
            return target;
        }
        if (isDeactivatedFocusNode(target)) {
            // Target is a deactivated focus group: resolve to best eligible descendant.
            return TwoDimensionalFocusSearch.findChildForFocusEnter(context, target, direction);
        }
        return null;
    }

    private static boolean containsReference(
            @NonNull List<Component> components, @NonNull Component target) {
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i) == target) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable Component findVisibleComponentById(
            @NonNull RemoteContext context, @NonNull Component root, int targetId) {
        if (targetId == -1 || !Component.Visibility.isVisible(root.getMeasureVisibility(context))) {
            return null;
        }
        return findVisibleDescendantById(context, root, targetId);
    }

    private static @Nullable Component findVisibleDescendantById(
            @NonNull RemoteContext context, @NonNull Component container, int targetId) {
        if (container instanceof LayoutComponent) {
            for (Component child : ((LayoutComponent) container).getChildrenComponents()) {
                Component match = matchVisibleSubtreeById(context, child, targetId);
                if (match != null) {
                    return match;
                }
            }
        } else {
            for (Operation op : container.getList()) {
                if (op instanceof Component) {
                    Component match = matchVisibleSubtreeById(context, (Component) op, targetId);
                    if (match != null) {
                        return match;
                    }
                }
            }
        }
        return null;
    }

    private static @Nullable Component matchVisibleSubtreeById(
            @NonNull RemoteContext context, @NonNull Component component, int targetId) {
        if (!Component.Visibility.isVisible(component.getMeasureVisibility(context))) {
            return null;
        }
        if (component.getComponentId() == targetId) {
            return component;
        }
        return findVisibleDescendantById(context, component, targetId);
    }

    private static void setComponentFocused(
            @NonNull RemoteContext context,
            int newValue,
            @Nullable List<PropertyBundleLookupOperation> lookups) {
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
            if (op instanceof LayoutComponent) {
                CanvasOperations canvasOps = ((LayoutComponent) op).getCanvasOperations();
                if (canvasOps != null) {
                    collectFocusedLookups(canvasOps.getList(), focusedLookups);
                }
            }
            if (op instanceof Container) {
                collectFocusedLookups(((Container) op).getList(), focusedLookups);
            }
        }
    }

    private @Nullable Component resolveLookupTarget(@NonNull PropertyBundleLookupOperation lookup) {
        Component target = mDocument.getComponent(lookup.getComponentId());
        if (target instanceof LayoutComponentContent || target instanceof CanvasContent) {
            target = target.getParent();
        }
        return target;
    }

    static boolean getComponentBounds(@NonNull Component component, float @NonNull [] outBounds) {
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

    static boolean canFocus(@NonNull Component component) {
        PropertyBundleModifierOperation bundle = component.getPropertyBundle();
        if (bundle == null || !bundle.hasProperty(PropertyKeys.FOCUSED)) {
            return false;
        }
        return bundle.getValue(PropertyKeys.CAN_FOCUS, CAN_FOCUS_TRUE) != CAN_FOCUS_FALSE;
    }

    private static boolean isDeactivatedFocusNode(@NonNull Component component) {
        PropertyBundleModifierOperation bundle = component.getPropertyBundle();
        return bundle != null
                && bundle.getValue(PropertyKeys.CAN_FOCUS, CAN_FOCUS_TRUE) == CAN_FOCUS_FALSE;
    }

    private static boolean isLaidOutFocusGroup(@NonNull Component component) {
        return isDeactivatedFocusNode(component)
                && component.getWidth() > 0f
                && component.getHeight() > 0f;
    }

    static @Nullable Integer getCustomFocusTargetId(@NonNull Component component, int direction) {
        PropertyBundleModifierOperation bundle = component.getPropertyBundle();
        if (bundle == null) {
            return null;
        }
        int propertyKey;
        switch (direction) {
            case FocusDirection.NEXT:
                propertyKey = PropertyKeys.FOCUS_NEXT_ID;
                break;
            case FocusDirection.PREVIOUS:
                propertyKey = PropertyKeys.FOCUS_PREVIOUS_ID;
                break;
            case FocusDirection.LEFT:
                propertyKey = PropertyKeys.FOCUS_LEFT_ID;
                break;
            case FocusDirection.RIGHT:
                propertyKey = PropertyKeys.FOCUS_RIGHT_ID;
                break;
            case FocusDirection.UP:
                propertyKey = PropertyKeys.FOCUS_UP_ID;
                break;
            case FocusDirection.DOWN:
                propertyKey = PropertyKeys.FOCUS_DOWN_ID;
                break;
            default:
                return null;
        }
        return bundle.getValue(propertyKey);
    }

    private static boolean containsFocusableComponent(
            @Nullable RemoteContext context, @NonNull Component component) {
        if (!Component.Visibility.isVisible(component.getMeasureVisibility(context))) {
            return false;
        }
        if (canFocus(component)) {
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

    static @Nullable Component findFocusableAncestor(
            @NonNull RemoteContext context, @NonNull Component component) {
        Component ancestor = component.getParent();
        while (ancestor != null) {
            if (Component.Visibility.isVisible(ancestor.getMeasureVisibility(context))
                    && canFocus(ancestor)) {
                return ancestor;
            }
            ancestor = ancestor.getParent();
        }
        return null;
    }

    static @Nullable Component findFocusNodeAncestor(
            @NonNull RemoteContext context, @NonNull Component component) {
        Component ancestor = component.getParent();
        while (ancestor != null) {
            if (Component.Visibility.isVisible(ancestor.getMeasureVisibility(context))
                    && (canFocus(ancestor) || isLaidOutFocusGroup(ancestor))) {
                return ancestor;
            }
            ancestor = ancestor.getParent();
        }
        return null;
    }

    static void collectDirectFocusNodes(
            @NonNull RemoteContext context,
            @NonNull Component container,
            @NonNull List<Component> out) {
        if (container instanceof LayoutComponent) {
            for (Component child : ((LayoutComponent) container).getChildrenComponents()) {
                collectDirectFocusNodeSubtree(context, child, out);
            }
        } else {
            for (Operation op : container.getList()) {
                if (op instanceof Component) {
                    collectDirectFocusNodeSubtree(context, (Component) op, out);
                }
            }
        }
    }

    private static void collectDirectFocusNodeSubtree(
            @NonNull RemoteContext context,
            @NonNull Component component,
            @NonNull List<Component> out) {
        if (!Component.Visibility.isVisible(component.getMeasureVisibility(context))) {
            return;
        }
        if (canFocus(component)) {
            out.add(component);
            return;
        }
        if (isLaidOutFocusGroup(component)) {
            out.add(component);
            return;
        }
        collectDirectFocusNodes(context, component, out);
    }

    static void collectDirectFocusableChildren(
            @NonNull RemoteContext context,
            @NonNull Component container,
            @NonNull List<Component> out) {
        if (container instanceof LayoutComponent) {
            for (Component child : ((LayoutComponent) container).getChildrenComponents()) {
                collectDirectFocusableSubtree(context, child, out);
            }
        } else {
            for (Operation op : container.getList()) {
                if (op instanceof Component) {
                    collectDirectFocusableSubtree(context, (Component) op, out);
                }
            }
        }
    }

    private static void collectDirectFocusableSubtree(
            @NonNull RemoteContext context,
            @NonNull Component component,
            @NonNull List<Component> out) {
        if (!Component.Visibility.isVisible(component.getMeasureVisibility(context))) {
            return;
        }
        if (canFocus(component)) {
            out.add(component);
            return;
        }
        collectDirectFocusableChildren(context, component, out);
    }

    static void collectFocusableComponents(
            @NonNull RemoteContext context,
            @NonNull Component component,
            @NonNull List<Component> out) {
        if (!Component.Visibility.isVisible(component.getMeasureVisibility(context))) {
            return;
        }
        if (canFocus(component)) {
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

    private static void collectFocusTargetComponents(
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
                collectFocusTargetComponents(context, child, out);
            }
        } else {
            for (Operation op : component.getList()) {
                if (op instanceof Component) {
                    collectFocusTargetComponents(context, (Component) op, out);
                }
            }
        }
    }
}
