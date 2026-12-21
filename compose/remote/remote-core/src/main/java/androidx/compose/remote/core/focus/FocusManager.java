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
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.PropertyBundleModifierOperation;
import androidx.compose.remote.core.operations.layout.PropertyKeys;
import androidx.compose.remote.core.operations.layout.RootLayoutComponent;
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Focus manager that traverses a {@link CoreDocument}'s {@link Component} tree and moves focus
 * sequentially ({@link FocusDirection#NEXT}, {@link FocusDirection#PREVIOUS}), spatially ({@link
 * FocusDirection#LEFT}, {@link FocusDirection#RIGHT}, {@link FocusDirection#UP}, {@link
 * FocusDirection#DOWN}), or hierarchically ({@link FocusDirection#ENTER}, {@link
 * FocusDirection#EXIT}) across visible components carrying the {@link PropertyKeys#FOCUSED}
 * property in their {@link PropertyBundleModifierOperation}.
 *
 * <p>Focus updates are propagated by setting {@link PropertyKeys#FOCUSED} on the affected
 * components' {@link PropertyBundleModifierOperation}s via {@link
 * PropertyBundleModifierOperation#setValue(RemoteContext, int, int)}.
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
         * Returns whether an external focus target outside the document may be available in {@code
         * direction} before {@link #onMoveOwnerFocus(int)} is invoked.
         *
         * <p>Defaults to {@code true} so callbacks implementing {@link #onMoveOwnerFocus(int)}
         * directly allow ancestor {@code onExit} interception before handing focus off to the host.
         *
         * @param direction one of the {@link FocusDirection} constants
         * @return {@code true} if focus may hand off to an external target in {@code direction}
         */
        default boolean canMoveOwnerFocus(int direction) {
            return true;
        }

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

    /**
     * Sentinel target component ID ({@link Integer#MIN_VALUE}) used in focus traversal properties
     * to stop focus from changing (equivalent to Compose {@code FocusRequester.Cancel}).
     *
     * <p>Uses {@link Integer#MIN_VALUE} (matching {@code ExploreByTouchHelper.INVALID_ID}) so it
     * avoids colliding with document-defined positive component IDs, {@code 0} / {@code -1} unset
     * and self sentinels, and runtime auto-generated negative component IDs starting at {@code -2}.
     */
    public static final int FOCUS_CANCEL_ID = Integer.MIN_VALUE;

    /** Result code indicating no focus target was found in the requested direction. */
    public static final int MOVE_RESULT_NOT_FOUND = 0;

    /** Result code indicating focus moved (directly or via custom enter/exit redirection). */
    public static final int MOVE_RESULT_MOVED = 1;

    /**
     * Result code indicating focus movement was cancelled (for example via {@link #FOCUS_CANCEL_ID}
     * or a failed custom target redirect).
     */
    public static final int MOVE_RESULT_CANCELLED = 2;

    /** Outcome of attempting to assign focus to a candidate component during search. */
    enum FocusAssignResult {
        /** Focus was granted (directly or via custom enter/exit redirect). */
        GRANTED,
        /** Entry into a target group was cancelled via {@code onEnter = CANCEL} (may skip). */
        CANCELLED_ON_ENTER,
        /**
         * Exit was cancelled, a custom redirect failed, or owner focus was rejected (stop searching
         * immediately).
         */
        STOPPED
    }

    /** Outcome of a focus search traversal. */
    enum SearchResult {
        MOVED,
        STOPPED,
        NOT_FOUND
    }

    /** Callback receiving candidate focusable components during 1D or 2D search. */
    interface FocusCandidateConsumer {
        @NonNull FocusAssignResult onCandidate(@NonNull Component candidate);
    }

    /**
     * Maximum nested focus operation depth allowed from synchronous {@link
     * PropertyBundleModifierOperation} listener callbacks to prevent unbounded recursion.
     */
    private static final int MAX_FOCUS_REENTRANCY_DEPTH = 32;

    private final @NonNull CoreDocument mDocument;
    private @Nullable Component mFocusedComponent = null;
    private boolean mHasFocusableContent = false;
    private @Nullable OwnerFocusCallback mOwnerFocusCallback = null;
    private int mLastNotifiedFocusedComponentId = -1;
    private int mReentrancyDepth = 0;
    private int mFocusGeneration = 0;
    private boolean mIsForceClearing = false;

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

    /**
     * Clears any tracked focus state held by this manager and silently resets {@link
     * PropertyKeys#FOCUSED} back to {@link #FOCUSED_FALSE} on any previously focused component via
     * {@link PropertyBundleModifierOperation#resetValue(int, int)}.
     *
     * <p>Unlike {@link #clearFocus(RemoteContext)}, this does not require a {@link RemoteContext}
     * and intentionally does not fire {@link PropertyBundleModifierOperation} listeners or {@link
     * OwnerFocusCallback} notifications. It is used during non-interactive lifecycle transitions
     * where no valid {@link RemoteContext} for this document is available and document actions must
     * not run:
     *
     * <ul>
     *   <li>Document inflation ({@link CoreDocument#initFromBuffer}), before a {@link
     *       RemoteContext} exists.
     *   <li>Context initialization and document re-binding ({@link
     *       CoreDocument#initializeContext}), before data operations initialize variables.
     *   <li>Switching away from a previously bound document in a host player, after the player's
     *       {@link RemoteContext} has already been bound to the replacement document.
     * </ul>
     *
     * <p>Preserves {@link #getOwnerFocusCallback()} and {@link #setHasFocusableContent(boolean)}.
     */
    public void reset() {
        mFocusGeneration++;
        Component previousTracked = mFocusedComponent;
        mFocusedComponent = null;
        mLastNotifiedFocusedComponentId = -1;
        if (previousTracked != null) {
            PropertyBundleModifierOperation bundle = previousTracked.getPropertyBundle();
            if (bundle != null) {
                bundle.resetValue(PropertyKeys.FOCUSED, FOCUSED_FALSE);
            }
        }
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
     * @param context evaluation context used to resolve component visibility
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
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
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
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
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
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
     * @param targetComponentId component identifier of the focus target or focus group
     * @param direction one of the {@link FocusDirection} constants
     * @return {@code true} if focus was granted to the target (or an eligible descendant)
     */
    public boolean requestFocus(
            @NonNull RemoteContext context, int targetComponentId, int direction) {
        if (!mHasFocusableContent
                || mIsForceClearing
                || mReentrancyDepth >= MAX_FOCUS_REENTRANCY_DEPTH
                || !FocusDirection.isValid(direction)
                || targetComponentId == FOCUS_CANCEL_ID) {
            return false;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return false;
        }

        mReentrancyDepth++;
        try {
            ArrayList<Component> focusTargets = new ArrayList<>();
            collectFocusTargetComponents(context, root, focusTargets);
            if (focusTargets.isEmpty()) {
                return false;
            }

            return requestFocusInternal(
                    context,
                    root,
                    focusTargets,
                    targetComponentId,
                    direction,
                    new ArrayList<>(),
                    new ArrayList<>());
        } finally {
            mReentrancyDepth--;
        }
    }

    /**
     * Returns {@code true} if the document currently has a visible focusable component with {@link
     * PropertyKeys#FOCUSED} set to a non-zero value.
     *
     * @param context evaluation context used to resolve component visibility
     * @return {@code true} if a visible component is currently focused
     */
    public boolean hasFocusedComponent(@NonNull RemoteContext context) {
        return getFocusedComponentId(context) != -1;
    }

    /**
     * Returns the component ID of the currently focused visible focusable component, or {@code -1}
     * if no visible focusable component is currently focused.
     *
     * @param context evaluation context used to resolve component visibility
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
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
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
     * <p>When {@code forced} is {@code false}, strict ancestors of the currently focused component
     * are checked bottom-up for custom {@code onExit} properties using {@link FocusDirection#EXIT}:
     * an ancestor specifying {@link #FOCUS_CANCEL_ID} vetoes clearing focus, and an ancestor
     * specifying a target component ID redirects focus to that target instead of clearing. When
     * {@code forced} is {@code true}, {@code onExit} properties are bypassed, re-entrant focus
     * operations triggered by property listeners are ignored, and focus is cleared unconditionally.
     *
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
     * @param forced whether to bypass ancestor {@code onExit} interception and force clearing focus
     * @return {@code true} if an active component's focus state was cleared
     */
    public boolean clearFocus(@NonNull RemoteContext context, boolean forced) {
        return clearFocus(context, forced, /* clearOwnerFocus= */ true);
    }

    /**
     * Clears {@link PropertyKeys#FOCUSED} to {@link #FOCUSED_FALSE} on any currently focused
     * component in the document.
     *
     * <p>When {@code forced} is {@code false}, strict ancestors of the currently focused component
     * are checked bottom-up for custom {@code onExit} properties using {@link FocusDirection#EXIT}:
     * an ancestor specifying {@link #FOCUS_CANCEL_ID} vetoes clearing focus, and an ancestor
     * specifying a target component ID redirects focus to that target instead of clearing. When
     * {@code forced} is {@code true}, {@code onExit} properties are bypassed, re-entrant focus
     * operations triggered by property listeners are ignored, and focus is cleared unconditionally.
     *
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
     * @param forced whether to bypass ancestor {@code onExit} interception and force clearing focus
     * @param clearOwnerFocus if {@code true}, invokes {@link
     *     OwnerFocusCallback#onClearOwnerFocus()} on the registered callback
     * @return {@code true} if an active component's focus state was cleared
     */
    public boolean clearFocus(
            @NonNull RemoteContext context, boolean forced, boolean clearOwnerFocus) {
        if (!mHasFocusableContent
                || mIsForceClearing
                || mReentrancyDepth >= MAX_FOCUS_REENTRANCY_DEPTH) {
            return false;
        }
        mReentrancyDepth++;
        if (forced) {
            mIsForceClearing = true;
        }
        try {
            return clearFocusInternal(context, forced, clearOwnerFocus);
        } finally {
            if (forced) {
                mIsForceClearing = false;
            }
            mReentrancyDepth--;
        }
    }

    private boolean clearFocusInternal(
            @NonNull RemoteContext context, boolean forced, boolean clearOwnerFocus) {
        Component previousTracked = mFocusedComponent;
        RootLayoutComponent root = mDocument.getRootLayoutComponent();

        boolean hadActiveFocused = false;
        int prevComponentId = -1;
        ArrayList<Component> focusTargets = null;
        if (previousTracked != null && root != null && canFocus(previousTracked)) {
            focusTargets = new ArrayList<>();
            collectFocusTargetComponents(context, root, focusTargets);
            if (containsReference(focusTargets, previousTracked)) {
                hadActiveFocused = true;
                prevComponentId = previousTracked.getComponentId();
            }
        }

        if (!forced && hadActiveFocused) {
            SearchResult exitResult =
                    performCustomExitOnAncestors(
                            context,
                            root,
                            focusTargets,
                            previousTracked,
                            FocusDirection.EXIT,
                            new ArrayList<>(),
                            new ArrayList<>());
            if (exitResult != SearchResult.NOT_FOUND) {
                return false;
            }
        }

        int generation = ++mFocusGeneration;
        mFocusedComponent = null;

        if (previousTracked != null) {
            setComponentFocused(context, previousTracked, FOCUSED_FALSE);
            if (mFocusGeneration != generation) {
                context.needsRepaint();
                return mFocusedComponent == null && hadActiveFocused;
            }
        }

        int notifiedPrevId =
                mLastNotifiedFocusedComponentId != -1
                        ? mLastNotifiedFocusedComponentId
                        : prevComponentId;
        mLastNotifiedFocusedComponentId = -1;
        if (mOwnerFocusCallback != null && notifiedPrevId != -1) {
            mOwnerFocusCallback.onFocusedComponentChanged(notifiedPrevId, -1);
        }
        if (clearOwnerFocus && mOwnerFocusCallback != null && mFocusGeneration == generation) {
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
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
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
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
     * @param direction one of the {@link FocusDirection} constants
     * @param wrapAround whether 1D traversal ({@link FocusDirection#NEXT} / {@link
     *     FocusDirection#PREVIOUS}) wraps around at the ends; ignored for 2D directional and
     *     enter/exit moves
     * @return {@code true} if focus was updated
     */
    public boolean moveFocus(@NonNull RemoteContext context, int direction, boolean wrapAround) {
        return moveFocusInternal(context, direction, wrapAround, /* sourceBounds= */ null)
                == MOVE_RESULT_MOVED;
    }

    /**
     * Moves focus within the document and returns a detailed outcome distinguishing between moving
     * focus ({@link #MOVE_RESULT_MOVED}), reaching a boundary with no candidate ({@link
     * #MOVE_RESULT_NOT_FOUND}), and explicit cancellation ({@link #MOVE_RESULT_CANCELLED}).
     *
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
     * @param direction one of the {@link FocusDirection} constants
     * @param wrapAround whether 1D traversal wraps around at the ends
     * @return one of {@link #MOVE_RESULT_MOVED}, {@link #MOVE_RESULT_NOT_FOUND}, or {@link
     *     #MOVE_RESULT_CANCELLED}
     */
    public int moveFocusWithResult(
            @NonNull RemoteContext context, int direction, boolean wrapAround) {
        return moveFocusInternal(context, direction, wrapAround, /* sourceBounds= */ null);
    }

    /**
     * Checks whether any strict ancestor of the currently focused component intercepts focus
     * leaving the document in {@code direction} (for example, before an Android host View hands
     * focus off to an external sibling view).
     *
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
     * @param direction one of the {@link FocusDirection} constants
     * @return {@link #MOVE_RESULT_MOVED} if an ancestor redirected focus, {@link
     *     #MOVE_RESULT_CANCELLED} if an ancestor cancelled exit (or its redirect failed), or {@link
     *     #MOVE_RESULT_NOT_FOUND} if no ancestor intercepted exit
     */
    public int interceptFocusExit(@NonNull RemoteContext context, int direction) {
        if (!mHasFocusableContent
                || mIsForceClearing
                || mReentrancyDepth >= MAX_FOCUS_REENTRANCY_DEPTH
                || !FocusDirection.isValid(direction)) {
            return MOVE_RESULT_NOT_FOUND;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return MOVE_RESULT_NOT_FOUND;
        }
        mReentrancyDepth++;
        try {
            ArrayList<Component> focusTargets = new ArrayList<>();
            collectFocusTargetComponents(context, root, focusTargets);
            Component currentComponent = findCurrentlyFocusedComponent(focusTargets);
            if (currentComponent == null) {
                return MOVE_RESULT_NOT_FOUND;
            }
            SearchResult exitResult =
                    performCustomExitOnAncestors(
                            context,
                            root,
                            focusTargets,
                            currentComponent,
                            direction,
                            new ArrayList<>(),
                            new ArrayList<>());
            return toMoveResult(exitResult);
        } finally {
            mReentrancyDepth--;
        }
    }

    /**
     * Moves focus within the document using an optional {@code sourceBounds} origin rectangle
     * {@code [left, top, right, bottom]} in document coordinates for 2D directional search (for
     * example, when focus enters the document from an adjacent host view).
     *
     * @param context evaluation context used for visibility checks, property notifications, and
     *     repaint requests
     * @param direction one of the {@link FocusDirection} constants
     * @param sourceBounds optional origin rect {@code [left, top, right, bottom]} in document root
     *     coordinates; ignored for 1D and enter/exit directions
     * @return {@code true} if focus was updated
     */
    public boolean moveFocus(
            @NonNull RemoteContext context, int direction, float @Nullable [] sourceBounds) {
        return moveFocusInternal(context, direction, /* wrapAround= */ true, sourceBounds)
                == MOVE_RESULT_MOVED;
    }

    private int moveFocusInternal(
            @NonNull RemoteContext context,
            int direction,
            boolean wrapAround,
            float @Nullable [] sourceBounds) {
        boolean is1d = OneDimensionalFocusSearch.isSupportedDirection(direction);
        boolean is2d = TwoDimensionalFocusSearch.isSupportedDirection(direction);
        boolean isEnter = direction == FocusDirection.ENTER;
        boolean isExit = direction == FocusDirection.EXIT;
        if (!mHasFocusableContent
                || mIsForceClearing
                || mReentrancyDepth >= MAX_FOCUS_REENTRANCY_DEPTH
                || (!is1d && !is2d && !isEnter && !isExit)) {
            return MOVE_RESULT_NOT_FOUND;
        }
        RootLayoutComponent root = mDocument.getRootLayoutComponent();
        if (root == null) {
            return MOVE_RESULT_NOT_FOUND;
        }

        mReentrancyDepth++;
        try {
            return performMoveFocus(
                    context,
                    root,
                    direction,
                    wrapAround,
                    sourceBounds,
                    is1d,
                    is2d,
                    isEnter,
                    isExit);
        } finally {
            mReentrancyDepth--;
        }
    }

    private int performMoveFocus(
            @NonNull RemoteContext context,
            @NonNull RootLayoutComponent root,
            int direction,
            boolean wrapAround,
            float @Nullable [] sourceBounds,
            boolean is1d,
            boolean is2d,
            boolean isEnter,
            boolean isExit) {

        ArrayList<Component> focusTargets = new ArrayList<>();
        collectFocusTargetComponents(context, root, focusTargets);
        if (focusTargets.isEmpty()) {
            return MOVE_RESULT_NOT_FOUND;
        }

        Component currentComponent = findCurrentlyFocusedComponent(focusTargets);
        ArrayList<Component> processingEnter = new ArrayList<>();
        ArrayList<Component> processingExit = new ArrayList<>();

        Integer customTargetId =
                currentComponent != null && (is1d || is2d)
                        ? getCustomFocusTargetId(currentComponent, direction)
                        : null;
        if (customTargetId != null) {
            if (customTargetId == FOCUS_CANCEL_ID) {
                return MOVE_RESULT_CANCELLED;
            }
            boolean moved =
                    requestFocusInternal(
                            context,
                            root,
                            focusTargets,
                            customTargetId,
                            direction,
                            processingEnter,
                            processingExit);
            return moved ? MOVE_RESULT_MOVED : MOVE_RESULT_CANCELLED;
        }

        FocusCandidateConsumer candidateConsumer =
                candidate ->
                        assignFocus(
                                context,
                                root,
                                focusTargets,
                                candidate,
                                direction,
                                processingEnter,
                                processingExit);

        if (isEnter) {
            Component container = currentComponent != null ? currentComponent : root;
            Integer customEnterId = getCustomEnterTargetId(container, FocusDirection.ENTER);
            if (customEnterId != null) {
                if (customEnterId == FOCUS_CANCEL_ID) {
                    return MOVE_RESULT_CANCELLED;
                }
                processingEnter.add(container);
                try {
                    boolean moved =
                            requestFocusInternal(
                                    context,
                                    root,
                                    focusTargets,
                                    customEnterId,
                                    FocusDirection.ENTER,
                                    processingEnter,
                                    processingExit);
                    return moved ? MOVE_RESULT_MOVED : MOVE_RESULT_CANCELLED;
                } finally {
                    processingEnter.remove(processingEnter.size() - 1);
                }
            }
            return toMoveResult(
                    TwoDimensionalFocusSearch.searchChildForFocusEnter(
                            context, container, FocusDirection.ENTER, candidateConsumer));
        }

        if (isExit) {
            if (currentComponent == null) {
                return MOVE_RESULT_NOT_FOUND;
            }
            Integer customExitId = getCustomExitTargetId(currentComponent, FocusDirection.EXIT);
            if (customExitId != null) {
                if (customExitId == FOCUS_CANCEL_ID) {
                    return MOVE_RESULT_CANCELLED;
                }
                processingExit.add(currentComponent);
                try {
                    boolean moved =
                            requestFocusInternal(
                                    context,
                                    root,
                                    focusTargets,
                                    customExitId,
                                    FocusDirection.ENTER,
                                    processingEnter,
                                    processingExit);
                    return moved ? MOVE_RESULT_MOVED : MOVE_RESULT_CANCELLED;
                } finally {
                    processingExit.remove(processingExit.size() - 1);
                }
            }
            Component ancestor = findFocusableAncestor(context, currentComponent);
            if (ancestor == null) {
                return MOVE_RESULT_NOT_FOUND;
            }
            FocusAssignResult assignResult =
                    assignFocus(
                            context,
                            root,
                            focusTargets,
                            ancestor,
                            FocusDirection.EXIT,
                            processingEnter,
                            processingExit);
            return assignResult == FocusAssignResult.GRANTED
                    ? MOVE_RESULT_MOVED
                    : MOVE_RESULT_CANCELLED;
        }

        SearchResult searchResult =
                is2d
                        ? TwoDimensionalFocusSearch.searchNextComponent(
                                context,
                                root,
                                currentComponent,
                                direction,
                                sourceBounds,
                                candidateConsumer)
                        : OneDimensionalFocusSearch.searchNextComponent(
                                focusTargets, currentComponent, direction, candidateConsumer);

        if (searchResult == SearchResult.MOVED) {
            return MOVE_RESULT_MOVED;
        }
        if (searchResult == SearchResult.STOPPED) {
            return MOVE_RESULT_CANCELLED;
        }

        if (currentComponent != null && mOwnerFocusCallback != null) {
            if (hasCustomExitOnAncestors(currentComponent, direction, processingExit)) {
                if (mOwnerFocusCallback.canMoveOwnerFocus(direction)) {
                    SearchResult exitResult =
                            performCustomExitOnAncestors(
                                    context,
                                    root,
                                    focusTargets,
                                    currentComponent,
                                    direction,
                                    processingEnter,
                                    processingExit);
                    if (exitResult == SearchResult.MOVED) {
                        return MOVE_RESULT_MOVED;
                    }
                    if (exitResult == SearchResult.STOPPED) {
                        return MOVE_RESULT_CANCELLED;
                    }
                }
            } else if (mOwnerFocusCallback.onMoveOwnerFocus(direction)) {
                return MOVE_RESULT_MOVED;
            }
        }

        if (is1d && wrapAround && currentComponent != null) {
            SearchResult exitResult =
                    performCustomExitOnAncestors(
                            context,
                            root,
                            focusTargets,
                            currentComponent,
                            direction,
                            processingEnter,
                            processingExit);
            if (exitResult == SearchResult.MOVED) {
                return MOVE_RESULT_MOVED;
            }
            if (exitResult == SearchResult.STOPPED) {
                return MOVE_RESULT_CANCELLED;
            }
            return toMoveResult(
                    OneDimensionalFocusSearch.searchWrapAround(
                            focusTargets, currentComponent, direction, candidateConsumer));
        }

        return MOVE_RESULT_NOT_FOUND;
    }

    private static int toMoveResult(@NonNull SearchResult result) {
        if (result == SearchResult.MOVED) {
            return MOVE_RESULT_MOVED;
        }
        if (result == SearchResult.STOPPED) {
            return MOVE_RESULT_CANCELLED;
        }
        return MOVE_RESULT_NOT_FOUND;
    }

    private boolean requestFocusInternal(
            @NonNull RemoteContext context,
            @NonNull RootLayoutComponent root,
            @NonNull List<Component> focusTargets,
            int targetComponentId,
            int direction,
            @NonNull List<Component> processingEnter,
            @NonNull List<Component> processingExit) {
        if (targetComponentId == FOCUS_CANCEL_ID) {
            return false;
        }
        Component target = findVisibleComponentById(context, root, targetComponentId);
        if (target == null) {
            return false;
        }
        if (canFocus(target)) {
            return assignFocus(
                            context,
                            root,
                            focusTargets,
                            target,
                            direction,
                            processingEnter,
                            processingExit)
                    == FocusAssignResult.GRANTED;
        }
        if (isDeactivatedFocusNode(target) || hasCustomEnter(target, direction)) {
            if (hasCustomEnter(target, direction) && !containsReference(processingEnter, target)) {
                Component current = findCurrentlyFocusedComponent(focusTargets);
                FocusAssignResult customResult =
                        performCustomExitAndEnter(
                                context,
                                root,
                                focusTargets,
                                current,
                                target,
                                direction,
                                /* includeTargetInEnter= */ true,
                                processingEnter,
                                processingExit);
                if (customResult != null) {
                    return customResult == FocusAssignResult.GRANTED;
                }
            }
            ArrayList<Component> directFocusable = new ArrayList<>();
            collectDirectFocusableChildren(context, target, directFocusable);
            if (!directFocusable.isEmpty()) {
                SearchResult childResult =
                        TwoDimensionalFocusSearch.searchChildForFocusEnter(
                                context,
                                target,
                                direction,
                                candidate ->
                                        assignFocus(
                                                context,
                                                root,
                                                focusTargets,
                                                candidate,
                                                direction,
                                                processingEnter,
                                                processingExit));
                return childResult == SearchResult.MOVED;
            }
        }
        return false;
    }

    private @NonNull FocusAssignResult assignFocus(
            @NonNull RemoteContext context,
            @NonNull RootLayoutComponent root,
            @NonNull List<Component> focusTargets,
            @NonNull Component target,
            int direction,
            @NonNull List<Component> processingEnter,
            @NonNull List<Component> processingExit) {
        if (!containsReference(focusTargets, target)) {
            return FocusAssignResult.STOPPED;
        }

        Component current = findCurrentlyFocusedComponent(focusTargets);
        if (current != target) {
            FocusAssignResult customResult =
                    performCustomExitAndEnter(
                            context,
                            root,
                            focusTargets,
                            current,
                            target,
                            direction,
                            /* includeTargetInEnter= */ false,
                            processingEnter,
                            processingExit);
            if (customResult != null) {
                return customResult;
            }
        }

        Component currentForApply = findCurrentlyFocusedComponent(focusTargets);
        return applyFocusChange(context, currentForApply, target)
                ? FocusAssignResult.GRANTED
                : FocusAssignResult.STOPPED;
    }

    private @Nullable FocusAssignResult performCustomExitAndEnter(
            @NonNull RemoteContext context,
            @NonNull RootLayoutComponent root,
            @NonNull List<Component> focusTargets,
            @Nullable Component current,
            @NonNull Component target,
            int direction,
            boolean includeTargetInEnter,
            @NonNull List<Component> processingEnter,
            @NonNull List<Component> processingExit) {
        ArrayList<Component> currentAncestors = collectStrictAncestors(current);
        ArrayList<Component> targetAncestors = collectStrictAncestors(target);

        ArrayList<Component> exited = new ArrayList<>();
        ArrayList<Component> entered = new ArrayList<>();

        if (current != null && containsReference(currentAncestors, target)) {
            // Moving up from descendant `current` to ancestor `target`.
            for (int i = 0; i < currentAncestors.size(); i++) {
                Component ancestor = currentAncestors.get(i);
                if (ancestor == target) {
                    break;
                }
                exited.add(ancestor);
            }
            if (includeTargetInEnter) {
                entered.add(target);
            }
        } else if (current != null && containsReference(targetAncestors, current)) {
            // Moving down from focusable ancestor `current` into descendant `target`.
            entered.add(current);
            int idx = indexOfReference(targetAncestors, current);
            for (int i = idx - 1; i >= 0; i--) {
                entered.add(targetAncestors.get(i));
            }
            if (includeTargetInEnter) {
                entered.add(target);
            }
        } else {
            // General case (including current == null): find lowest common ancestor.
            Component lca = null;
            for (int i = 0; i < currentAncestors.size(); i++) {
                Component ancestor = currentAncestors.get(i);
                if (containsReference(targetAncestors, ancestor)) {
                    lca = ancestor;
                    break;
                }
                exited.add(ancestor);
            }
            int lcaIndexInTarget =
                    lca != null ? indexOfReference(targetAncestors, lca) : targetAncestors.size();
            for (int i = lcaIndexInTarget - 1; i >= 0; i--) {
                entered.add(targetAncestors.get(i));
            }
            if (includeTargetInEnter) {
                entered.add(target);
            }
        }

        // Phase 1: Exiting ancestors (bottom-up, innermost exited ancestor first).
        for (int i = 0; i < exited.size(); i++) {
            Component ancestor = exited.get(i);
            if (containsReference(processingExit, ancestor)) {
                continue;
            }
            Integer exitTargetId = getCustomExitTargetId(ancestor, direction);
            if (exitTargetId != null) {
                if (exitTargetId == FOCUS_CANCEL_ID) {
                    return FocusAssignResult.STOPPED;
                }
                processingExit.add(ancestor);
                try {
                    boolean redirected =
                            requestFocusInternal(
                                    context,
                                    root,
                                    focusTargets,
                                    exitTargetId,
                                    FocusDirection.ENTER,
                                    processingEnter,
                                    processingExit);
                    return redirected ? FocusAssignResult.GRANTED : FocusAssignResult.STOPPED;
                } finally {
                    processingExit.remove(processingExit.size() - 1);
                }
            }
        }

        // Phase 2: Entering ancestors (top-down, outermost entered ancestor first).
        for (int i = 0; i < entered.size(); i++) {
            Component ancestor = entered.get(i);
            if (containsReference(processingEnter, ancestor)) {
                continue;
            }
            Integer enterTargetId = getCustomEnterTargetId(ancestor, direction);
            if (enterTargetId != null) {
                if (enterTargetId == FOCUS_CANCEL_ID) {
                    return FocusAssignResult.CANCELLED_ON_ENTER;
                }
                processingEnter.add(ancestor);
                try {
                    boolean redirected =
                            requestFocusInternal(
                                    context,
                                    root,
                                    focusTargets,
                                    enterTargetId,
                                    FocusDirection.ENTER,
                                    processingEnter,
                                    processingExit);
                    return redirected ? FocusAssignResult.GRANTED : FocusAssignResult.STOPPED;
                } finally {
                    processingEnter.remove(processingEnter.size() - 1);
                }
            }
        }

        return null;
    }

    private static boolean hasCustomExitOnAncestors(
            @NonNull Component current, int direction, @NonNull List<Component> processingExit) {
        ArrayList<Component> ancestors = collectStrictAncestors(current);
        for (int i = 0; i < ancestors.size(); i++) {
            Component ancestor = ancestors.get(i);
            if (containsReference(processingExit, ancestor)) {
                continue;
            }
            if (getCustomExitTargetId(ancestor, direction) != null) {
                return true;
            }
        }
        return false;
    }

    private @NonNull SearchResult performCustomExitOnAncestors(
            @NonNull RemoteContext context,
            @NonNull RootLayoutComponent root,
            @NonNull List<Component> focusTargets,
            @NonNull Component current,
            int direction,
            @NonNull List<Component> processingEnter,
            @NonNull List<Component> processingExit) {
        ArrayList<Component> ancestors = collectStrictAncestors(current);
        for (int i = 0; i < ancestors.size(); i++) {
            Component ancestor = ancestors.get(i);
            if (containsReference(processingExit, ancestor)) {
                continue;
            }
            Integer exitTargetId = getCustomExitTargetId(ancestor, direction);
            if (exitTargetId != null) {
                if (exitTargetId == FOCUS_CANCEL_ID) {
                    return SearchResult.STOPPED;
                }
                processingExit.add(ancestor);
                try {
                    boolean redirected =
                            requestFocusInternal(
                                    context,
                                    root,
                                    focusTargets,
                                    exitTargetId,
                                    FocusDirection.ENTER,
                                    processingEnter,
                                    processingExit);
                    return redirected ? SearchResult.MOVED : SearchResult.STOPPED;
                } finally {
                    processingExit.remove(processingExit.size() - 1);
                }
            }
        }
        return SearchResult.NOT_FOUND;
    }

    private static @NonNull ArrayList<Component> collectStrictAncestors(
            @Nullable Component component) {
        ArrayList<Component> ancestors = new ArrayList<>();
        if (component == null) {
            return ancestors;
        }
        Component parent = component.getParent();
        while (parent != null) {
            ancestors.add(parent);
            parent = parent.getParent();
        }
        return ancestors;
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
            @Nullable Component currentComponent,
            @NonNull Component nextComponent) {
        if (mOwnerFocusCallback != null && !mOwnerFocusCallback.onRequestOwnerFocus()) {
            return false;
        }

        Component previousTracked = mFocusedComponent;
        int prevComponentId = currentComponent != null ? currentComponent.getComponentId() : -1;
        int nextComponentId = nextComponent.getComponentId();

        boolean changed = previousTracked != nextComponent;
        if (changed) {
            int generation = ++mFocusGeneration;
            mFocusedComponent = null;
            if (previousTracked != null) {
                setComponentFocused(context, previousTracked, FOCUSED_FALSE);
                if (mFocusGeneration != generation) {
                    context.needsRepaint();
                    return true;
                }
            }
            mFocusedComponent = nextComponent;
            setComponentFocused(context, nextComponent, FOCUSED_TRUE);
            if (mFocusGeneration != generation) {
                context.needsRepaint();
                return true;
            }
        } else {
            mFocusedComponent = nextComponent;
        }

        if (mOwnerFocusCallback != null && mLastNotifiedFocusedComponentId != nextComponentId) {
            int notifiedPrevId =
                    mLastNotifiedFocusedComponentId != -1
                            ? mLastNotifiedFocusedComponentId
                            : (prevComponentId != nextComponentId ? prevComponentId : -1);
            mLastNotifiedFocusedComponentId = nextComponentId;
            mOwnerFocusCallback.onFocusedComponentChanged(notifiedPrevId, nextComponentId);
        }
        if (changed) {
            context.needsRepaint();
        }
        return true;
    }

    private static boolean containsReference(
            @NonNull List<Component> components, @NonNull Component target) {
        return indexOfReference(components, target) != -1;
    }

    private static @Nullable Component findVisibleComponentById(
            @NonNull RemoteContext context, @NonNull Component root, int targetId) {
        if (targetId == -1
                || targetId == FOCUS_CANCEL_ID
                || !Component.Visibility.isVisible(root.getMeasureVisibility(context))) {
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
            @NonNull RemoteContext context, @NonNull Component component, int newValue) {
        PropertyBundleModifierOperation bundle = component.getPropertyBundle();
        if (bundle != null) {
            bundle.setValue(context, PropertyKeys.FOCUSED, newValue);
        }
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

    static @Nullable Integer getCustomEnterTargetId(@NonNull Component component, int direction) {
        PropertyBundleModifierOperation bundle = component.getPropertyBundle();
        if (bundle == null) {
            return null;
        }
        Integer anyTarget = bundle.getValue(PropertyKeys.FOCUS_ON_ENTER_ANY_ID);
        if (anyTarget != null) {
            return anyTarget;
        }
        int propertyKey = getEnterPropertyKey(direction);
        return propertyKey != -1 ? bundle.getValue(propertyKey) : null;
    }

    static @Nullable Integer getCustomExitTargetId(@NonNull Component component, int direction) {
        PropertyBundleModifierOperation bundle = component.getPropertyBundle();
        if (bundle == null) {
            return null;
        }
        Integer anyTarget = bundle.getValue(PropertyKeys.FOCUS_ON_EXIT_ANY_ID);
        if (anyTarget != null) {
            return anyTarget;
        }
        int propertyKey = getExitPropertyKey(direction);
        return propertyKey != -1 ? bundle.getValue(propertyKey) : null;
    }

    private static boolean hasCustomEnter(@NonNull Component component, int direction) {
        return getCustomEnterTargetId(component, direction) != null;
    }

    private static int getEnterPropertyKey(int direction) {
        switch (direction) {
            case FocusDirection.NEXT:
                return PropertyKeys.FOCUS_ON_ENTER_NEXT_ID;
            case FocusDirection.PREVIOUS:
                return PropertyKeys.FOCUS_ON_ENTER_PREVIOUS_ID;
            case FocusDirection.LEFT:
                return PropertyKeys.FOCUS_ON_ENTER_LEFT_ID;
            case FocusDirection.RIGHT:
                return PropertyKeys.FOCUS_ON_ENTER_RIGHT_ID;
            case FocusDirection.UP:
                return PropertyKeys.FOCUS_ON_ENTER_UP_ID;
            case FocusDirection.DOWN:
                return PropertyKeys.FOCUS_ON_ENTER_DOWN_ID;
            case FocusDirection.ENTER:
                return PropertyKeys.FOCUS_ON_ENTER_ENTER_ID;
            case FocusDirection.EXIT:
                return PropertyKeys.FOCUS_ON_ENTER_EXIT_ID;
            default:
                return -1;
        }
    }

    private static int getExitPropertyKey(int direction) {
        switch (direction) {
            case FocusDirection.NEXT:
                return PropertyKeys.FOCUS_ON_EXIT_NEXT_ID;
            case FocusDirection.PREVIOUS:
                return PropertyKeys.FOCUS_ON_EXIT_PREVIOUS_ID;
            case FocusDirection.LEFT:
                return PropertyKeys.FOCUS_ON_EXIT_LEFT_ID;
            case FocusDirection.RIGHT:
                return PropertyKeys.FOCUS_ON_EXIT_RIGHT_ID;
            case FocusDirection.UP:
                return PropertyKeys.FOCUS_ON_EXIT_UP_ID;
            case FocusDirection.DOWN:
                return PropertyKeys.FOCUS_ON_EXIT_DOWN_ID;
            case FocusDirection.ENTER:
                return PropertyKeys.FOCUS_ON_EXIT_ENTER_ID;
            case FocusDirection.EXIT:
                return PropertyKeys.FOCUS_ON_EXIT_EXIT_ID;
            default:
                return -1;
        }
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
