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

package androidx.compose.remote.player.view.platform;

import android.graphics.Rect;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.focus.FocusManager;
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection;
import androidx.compose.remote.player.core.RemoteDocument;
import androidx.compose.remote.player.view.RemoteComposePlayer;
import androidx.compose.remote.player.view.accessibility.platform.AndroidxRemoteComposeAccessibilityRegistrar;
import androidx.compose.remote.player.view.accessibility.platform.AndroidxRemoteComposeTouchHelper;
import androidx.compose.remote.player.view.accessibility.platform.RemoteComposeTouchHelper;
import androidx.customview.widget.ExploreByTouchHelper;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;

/**
 * Coordinates Android {@link View} focus lifecycle, bounds reporting, and keyboard focus navigation
 * for a {@link RemoteComposeView} backed by a {@link FocusManager}.
 */
class FocusSupport {

    private static final int DIRECTION_NONE = -1;

    private final @NonNull RemoteComposeView mView;
    private @Nullable FocusManager mRegisteredFocusManager = null;
    private FocusManager.@Nullable OwnerFocusCallback mOwnerFocusCallback = null;
    private boolean mFocusDetached = false;
    private boolean mIsRequestingOwnerFocus = false;
    private boolean mIsClearingOwnerFocus = false;
    private boolean mIsDispatchingKeyEvent = false;
    private boolean mIsMovingOwnerFocus = false;

    FocusSupport(@NonNull RemoteComposeView view) {
        mView = view;
    }

    /** Updates host view focusability and initializes document focus after a document change. */
    void onDocumentChanged(@Nullable RemoteDocument document, @NonNull RemoteContext context) {
        mFocusDetached = false;
        FocusManager focusManager =
                document != null ? document.getDocument().getFocusManager() : null;
        if (mRegisteredFocusManager != null
                && mRegisteredFocusManager.getOwnerFocusCallback() == mOwnerFocusCallback
                && mRegisteredFocusManager != focusManager) {
            mRegisteredFocusManager.reset();
        }
        detachOwnerFocusCallback();
        if (focusManager != null) {
            focusManager.reset();
        }
        boolean focusEnabled = focusManager != null && focusManager.hasFocusableComponents();
        if (focusEnabled) {
            registerOwnerFocusCallback(document, context, focusManager);
        }
        mView.setFocusable(focusEnabled);
        mView.setFocusableInTouchMode(focusEnabled);
        mView.setDefaultFocusHighlightEnabled(!focusEnabled);
        if (document != null && focusEnabled && mView.isFocused()) {
            focusManager.moveFocus(context, FocusDirection.NEXT);
        }
    }

    /** Re-registers the owner focus callback when the host view attaches to a window. */
    void onAttachedToWindow(@Nullable RemoteDocument document, @NonNull RemoteContext context) {
        if (mFocusDetached || document == null) {
            return;
        }
        FocusManager focusManager = document.getDocument().getFocusManager();
        if (!focusManager.hasFocusableComponents()) {
            return;
        }
        if (mRegisteredFocusManager == focusManager
                && mOwnerFocusCallback != null
                && focusManager.getOwnerFocusCallback() == mOwnerFocusCallback) {
            return;
        }
        detachOwnerFocusCallback();
        registerOwnerFocusCallback(document, context, focusManager);
    }

    /** Unregisters the owner focus callback while the host view is detached from a window. */
    void onDetachedFromWindow() {
        detachOwnerFocusCallback();
    }

    /**
     * Permanently unregisters the owner focus callback and disables view focusability until a new
     * document is bound via {@link #onDocumentChanged(RemoteDocument, RemoteContext)}.
     */
    void onDocumentCleared(@Nullable RemoteDocument document, @NonNull RemoteContext context) {
        mFocusDetached = true;
        if (document != null
                && mRegisteredFocusManager != null
                && mRegisteredFocusManager == document.getDocument().getFocusManager()
                && mRegisteredFocusManager.getOwnerFocusCallback() == mOwnerFocusCallback) {
            if (mRegisteredFocusManager.clearFocus(
                    context, /* forced= */ true, /* clearOwnerFocus= */ false)) {
                notifyFocusChanged(document);
            }
        }
        detachOwnerFocusCallback();
        mView.setFocusable(false);
        mView.setFocusableInTouchMode(false);
        mView.setDefaultFocusHighlightEnabled(true);
    }

    /**
     * Synchronizes accessibility virtual view keyboard focus with the currently focused component
     * (for example, after {@link RemoteComposePlayer} installs a new accessibility delegate).
     */
    void syncAccessibilityFocus(@Nullable RemoteDocument document, @NonNull RemoteContext context) {
        if (mFocusDetached || document == null || !mView.isFocused()) {
            return;
        }
        int focusedComponentId =
                document.getDocument().getFocusManager().getFocusedComponentId(context);
        if (focusedComponentId != -1) {
            notifyAccessibilityFocusChanged(document.getDocument(), -1, focusedComponentId);
        }
    }

    private void registerOwnerFocusCallback(
            @NonNull RemoteDocument document,
            @NonNull RemoteContext context,
            @NonNull FocusManager focusManager) {
        FocusManager.OwnerFocusCallback callback =
                new FocusManager.OwnerFocusCallback() {
                    @Override
                    public boolean onRequestOwnerFocus() {
                        if (mFocusDetached) {
                            return false;
                        }
                        if (mView.isFocused()) {
                            return true;
                        }
                        mIsRequestingOwnerFocus = true;
                        try {
                            return mView.requestOwnerFocus();
                        } finally {
                            mIsRequestingOwnerFocus = false;
                        }
                    }

                    @Override
                    public void onClearOwnerFocus() {
                        if (mView.hasFocus()) {
                            mIsClearingOwnerFocus = true;
                            try {
                                if (!mView.isFocused()) {
                                    View focusedChild = mView.findFocus();
                                    if (focusedChild != null) {
                                        focusedChild.clearFocus();
                                    }
                                }
                                mView.clearOwnerFocus();
                            } finally {
                                mIsClearingOwnerFocus = false;
                            }
                        }
                    }

                    @Override
                    public boolean canMoveOwnerFocus(int direction) {
                        return FocusSupport.this.canMoveOwnerFocus(direction);
                    }

                    @Override
                    public boolean onMoveOwnerFocus(int direction) {
                        return moveOwnerFocus(document, context, direction);
                    }

                    @Override
                    public void onFocusedComponentChanged(
                            int previousComponentId, int currentComponentId) {
                        notifyAccessibilityFocusChanged(
                                document.getDocument(), previousComponentId, currentComponentId);
                        if (context.getMode() != RemoteContext.ContextMode.PAINT) {
                            notifyFocusChanged(document);
                        }
                    }
                };
        mOwnerFocusCallback = callback;
        mRegisteredFocusManager = focusManager;
        focusManager.setOwnerFocusCallback(callback);
    }

    private void detachOwnerFocusCallback() {
        if (mRegisteredFocusManager != null) {
            if (mRegisteredFocusManager.getOwnerFocusCallback() == mOwnerFocusCallback) {
                mRegisteredFocusManager.setOwnerFocusCallback(null);
            }
            mRegisteredFocusManager = null;
            mOwnerFocusCallback = null;
        }
    }

    /**
     * Returns {@code true} if {@code document} contains at least one visible focusable component
     * managed by {@link FocusManager}.
     */
    boolean hasFocusableComponents(@Nullable RemoteDocument document) {
        return !mFocusDetached
                && document != null
                && document.getDocument().getFocusManager().hasFocusableComponents();
    }

    /** Synchronizes document focus state when the host view gains or loses Android focus. */
    void onFocusChanged(
            @Nullable RemoteDocument document,
            @NonNull RemoteContext context,
            boolean gainFocus,
            int direction,
            @Nullable Rect previouslyFocusedRect) {
        if (mFocusDetached || document == null) {
            return;
        }
        FocusManager focusManager = document.getDocument().getFocusManager();
        if (gainFocus) {
            if (!mIsRequestingOwnerFocus
                    && !mIsClearingOwnerFocus
                    && !focusManager.hasFocusedComponent(context)) {
                int focusDirection = toFocusManagerDirection(direction);
                boolean moved = false;
                if (previouslyFocusedRect != null && !isOneDimensionalDirection(focusDirection)) {
                    float[] sourceBounds =
                            new float[] {
                                previouslyFocusedRect.left,
                                previouslyFocusedRect.top,
                                previouslyFocusedRect.right,
                                previouslyFocusedRect.bottom,
                            };
                    moved = focusManager.moveFocus(context, focusDirection, sourceBounds);
                }
                if (!moved) {
                    moved = focusManager.moveFocus(context, focusDirection);
                }
                if (moved) {
                    notifyFocusChanged(document);
                }
            }
        } else {
            if (focusManager.clearFocus(
                    context, /* forced= */ true, /* clearOwnerFocus= */ false)) {
                notifyFocusChanged(document);
            }
        }
    }

    /**
     * Populates {@code outRect} with the focused component's bounds in document coordinates.
     *
     * @return {@code true} if {@code outRect} was populated, {@code false} to fall back to default
     */
    boolean getFocusedRect(
            @Nullable RemoteDocument document,
            @NonNull RemoteContext context,
            @NonNull Rect outRect) {
        if (mFocusDetached || document == null || !hasFocusableComponents(document)) {
            return false;
        }
        float[] focusedBounds = new float[4];
        if (document.getDocument().getFocusManager().getFocusedBounds(context, focusedBounds)) {
            outRect.set(
                    Math.round(focusedBounds[0]),
                    Math.round(focusedBounds[1]),
                    Math.round(focusedBounds[2]),
                    Math.round(focusedBounds[3]));
            return true;
        }
        return false;
    }

    /**
     * Handles TAB, Shift+TAB, arrow-key (DPAD), Enter (focus enter), and Esc/Back (focus exit)
     * navigation for {@code document}.
     *
     * @return {@code true} if the event moved focus within {@code document} and was consumed,
     *     {@code false} if the caller should delegate to {@code super.dispatchKeyEvent(event)}
     */
    boolean dispatchKeyEvent(
            @Nullable RemoteDocument document,
            @NonNull RemoteContext context,
            @NonNull KeyEvent event) {
        if (mFocusDetached
                || mView.getFocusedChild() != null
                || event.getAction() != KeyEvent.ACTION_DOWN
                || document == null) {
            return false;
        }
        int direction = resolveKeyDirection(event);
        if (direction == DIRECTION_NONE) {
            return false;
        }
        FocusManager focusManager = document.getDocument().getFocusManager();
        mIsDispatchingKeyEvent = true;
        try {
            int moveResult =
                    focusManager.moveFocusWithResult(context, direction, /* wrapAround= */ false);
            if (moveResult == FocusManager.MOVE_RESULT_MOVED) {
                notifyFocusChanged(document);
                return true;
            }
            if (moveResult == FocusManager.MOVE_RESULT_CANCELLED) {
                return true;
            }
            int androidDirection = toAndroidFocusDirection(direction);
            if (androidDirection != DIRECTION_NONE
                    && findNextExternalViewForKeyEvent(androidDirection) != null) {
                int exitResult = focusManager.interceptFocusExit(context, direction);
                if (exitResult == FocusManager.MOVE_RESULT_MOVED) {
                    notifyFocusChanged(document);
                    return true;
                }
                if (exitResult == FocusManager.MOVE_RESULT_CANCELLED) {
                    return true;
                }
                return false;
            }
            if (!isOneDimensionalDirection(direction) || !focusManager.hasFocusableComponents()) {
                return false;
            }
            // Only wrap around inside the document for 1D (TAB/Shift+TAB) traversal when no
            // external focusable view would take focus from the framework.
            int wrapResult =
                    focusManager.moveFocusWithResult(context, direction, /* wrapAround= */ true);
            if (wrapResult == FocusManager.MOVE_RESULT_MOVED) {
                notifyFocusChanged(document);
                return true;
            }
            return wrapResult == FocusManager.MOVE_RESULT_CANCELLED;
        } finally {
            mIsDispatchingKeyEvent = false;
        }
    }

    private boolean canMoveOwnerFocus(int direction) {
        if (mIsDispatchingKeyEvent || mIsMovingOwnerFocus) {
            return false;
        }
        int androidDirection = toAndroidFocusDirection(direction);
        if (androidDirection == DIRECTION_NONE) {
            return false;
        }
        if (findNextExternalView(androidDirection) != null) {
            return true;
        }
        return mView.isFocused()
                && mView.isInTouchMode()
                && hasPotentialNonTouchExternalCandidate(androidDirection);
    }

    private boolean moveOwnerFocus(
            @NonNull RemoteDocument document, @NonNull RemoteContext context, int direction) {
        if (mIsDispatchingKeyEvent || mIsMovingOwnerFocus) {
            return false;
        }
        int androidDirection = toAndroidFocusDirection(direction);
        if (androidDirection == DIRECTION_NONE) {
            return false;
        }
        mIsMovingOwnerFocus = true;
        try {
            FocusManager focusManager = document.getDocument().getFocusManager();
            int previousFocusedId = focusManager.getFocusedComponentId(context);

            // First try transferring focus in the current input/touch mode so we do not exit touch
            // mode when a touch-mode-focusable target exists or when no non-touch-mode candidate
            // can take focus.
            View nextView = findNextExternalView(androidDirection);
            if (nextView != null
                    && tryTransferFocusToView(
                            document,
                            context,
                            focusManager,
                            nextView,
                            androidDirection,
                            previousFocusedId)) {
                return true;
            }

            if (mView.isFocused()
                    && mView.isInTouchMode()
                    && hasPotentialNonTouchExternalCandidate(androidDirection)) {
                mIsRequestingOwnerFocus = true;
                try {
                    mView.requestOwnerFocusFromTouch();
                } finally {
                    mIsRequestingOwnerFocus = false;
                }
                nextView = findNextExternalView(androidDirection);
                if (nextView != null) {
                    return tryTransferFocusToView(
                            document,
                            context,
                            focusManager,
                            nextView,
                            androidDirection,
                            previousFocusedId);
                }
            }
            return false;
        } finally {
            mIsMovingOwnerFocus = false;
        }
    }

    private boolean tryTransferFocusToView(
            @NonNull RemoteDocument document,
            @NonNull RemoteContext context,
            @NonNull FocusManager focusManager,
            @NonNull View targetView,
            int androidDirection,
            int previousFocusedId) {
        Rect focusedRect = getFocusedRectInTargetCoords(targetView);
        boolean moved = targetView.requestFocus(androidDirection, focusedRect);
        if (!moved) {
            return false;
        }
        if (!mView.isFocused()) {
            if (focusManager.clearFocus(
                    context, /* forced= */ true, /* clearOwnerFocus= */ false)) {
                notifyFocusChanged(document);
            }
            return true;
        }
        // Focus remained on mView: only report success if the host ancestor cleared and re-entered
        // mView onto a different focused component (e.g. Compose 1D wrap-around).
        return focusManager.getFocusedComponentId(context) != previousFocusedId;
    }

    private boolean hasPotentialNonTouchExternalCandidate(int androidDirection) {
        View ownerScope = findOwningPlayerScope();
        View root = mView.getRootView();
        if (root instanceof ViewGroup) {
            ViewGroup rootGroup = (ViewGroup) root;
            Rect srcRect = null;
            if (androidDirection != View.FOCUS_FORWARD && androidDirection != View.FOCUS_BACKWARD) {
                srcRect = new Rect();
                mView.getFocusedRect(srcRect);
                try {
                    rootGroup.offsetDescendantRectToMyCoords(mView, srcRect);
                } catch (IllegalArgumentException ignored) {
                    srcRect = null;
                }
            }
            Rect candRect = srcRect != null ? new Rect() : null;
            ArrayList<View> focusables = new ArrayList<>();
            rootGroup.addFocusables(focusables, androidDirection, View.FOCUSABLES_ALL);
            for (int i = 0; i < focusables.size(); i++) {
                View candidate = focusables.get(i);
                if (candidate != ownerScope
                        && !isDescendantOf(candidate, ownerScope)
                        && !candidate.isFocusableInTouchMode()) {
                    if (srcRect == null
                            || isCandidateInDirection(
                                    rootGroup, candidate, srcRect, candRect, androidDirection)) {
                        return true;
                    }
                }
            }
        }
        // Also check for a focusable-in-touch-mode ancestor outside RemoteComposePlayer (such as
        // AndroidComposeView), which may omit itself from addFocusables() while touch mode
        // suppresses Focusability.SystemDefined composables.
        ViewParent parent = ownerScope.getParent();
        while (parent instanceof View) {
            View ancestor = (View) parent;
            if (ancestor.isFocusable() && ancestor.isFocusableInTouchMode()) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    private @NonNull View findOwningPlayerScope() {
        ViewParent parent = mView.getParent();
        while (parent != null) {
            if (parent instanceof RemoteComposePlayer) {
                return (View) parent;
            }
            parent = parent.getParent();
        }
        return mView;
    }

    private static boolean isCandidateInDirection(
            @NonNull ViewGroup rootGroup,
            @NonNull View candidate,
            @NonNull Rect srcRect,
            @NonNull Rect candRect,
            int androidDirection) {
        candidate.getFocusedRect(candRect);
        try {
            if (candidate != rootGroup) {
                rootGroup.offsetDescendantRectToMyCoords(candidate, candRect);
            }
        } catch (IllegalArgumentException ignored) {
            return true;
        }
        switch (androidDirection) {
            case View.FOCUS_LEFT:
                return candRect.left < srcRect.left;
            case View.FOCUS_RIGHT:
                return candRect.right > srcRect.right;
            case View.FOCUS_UP:
                return candRect.top < srcRect.top;
            case View.FOCUS_DOWN:
                return candRect.bottom > srcRect.bottom;
            default:
                return true;
        }
    }

    private @Nullable View findNextExternalViewForKeyEvent(int androidDirection) {
        View nextView = findNextExternalView(androidDirection);
        if (nextView != null) {
            return nextView;
        }
        if (mView.isFocused()
                && mView.isInTouchMode()
                && hasPotentialNonTouchExternalCandidate(androidDirection)) {
            mIsRequestingOwnerFocus = true;
            try {
                mView.requestOwnerFocusFromTouch();
            } finally {
                mIsRequestingOwnerFocus = false;
            }
            return findNextExternalView(androidDirection);
        }
        return null;
    }

    private @Nullable View findNextExternalView(int androidDirection) {
        if (androidDirection == DIRECTION_NONE) {
            return null;
        }
        ViewParent parent = mView.getParent();
        View nextView = parent != null ? parent.focusSearch(mView, androidDirection) : null;
        if (nextView == null
                && !mView.isAttachedToWindow()
                && mView.getRootView() instanceof ViewGroup) {
            ViewGroup root = (ViewGroup) mView.getRootView();
            nextView = FocusFinder.getInstance().findNextFocus(root, mView, androidDirection);
        }
        if (nextView == null || nextView == mView || isDescendantOf(nextView, mView)) {
            return null;
        }
        return nextView;
    }

    private @Nullable Rect getFocusedRectInTargetCoords(@NonNull View targetView) {
        Rect focusedRect = new Rect();
        mView.getFocusedRect(focusedRect);
        View root = mView.getRootView();
        if (root instanceof ViewGroup) {
            ViewGroup rootGroup = (ViewGroup) root;
            try {
                rootGroup.offsetDescendantRectToMyCoords(mView, focusedRect);
                if (targetView != rootGroup) {
                    rootGroup.offsetRectIntoDescendantCoords(targetView, focusedRect);
                }
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return focusedRect;
    }

    private static boolean isDescendantOf(@NonNull View view, @NonNull View ancestor) {
        ViewParent parent = view.getParent();
        while (parent != null) {
            if (parent == ancestor) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    private static int toAndroidFocusDirection(int focusDirection) {
        switch (focusDirection) {
            case FocusDirection.NEXT:
                return View.FOCUS_FORWARD;
            case FocusDirection.PREVIOUS:
                return View.FOCUS_BACKWARD;
            case FocusDirection.LEFT:
                return View.FOCUS_LEFT;
            case FocusDirection.RIGHT:
                return View.FOCUS_RIGHT;
            case FocusDirection.UP:
                return View.FOCUS_UP;
            case FocusDirection.DOWN:
                return View.FOCUS_DOWN;
            default:
                return DIRECTION_NONE;
        }
    }

    private static int resolveKeyDirection(@NonNull KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_TAB) {
            if (event.hasNoModifiers()) {
                return FocusDirection.NEXT;
            }
            if (event.hasModifiers(KeyEvent.META_SHIFT_ON)) {
                return FocusDirection.PREVIOUS;
            }
            return DIRECTION_NONE;
        }
        if (!event.hasNoModifiers()) {
            return DIRECTION_NONE;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return FocusDirection.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return FocusDirection.RIGHT;
            case KeyEvent.KEYCODE_DPAD_UP:
                return FocusDirection.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return FocusDirection.DOWN;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return FocusDirection.ENTER;
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_BACK:
                return FocusDirection.EXIT;
            default:
                return DIRECTION_NONE;
        }
    }

    private static int toFocusManagerDirection(int androidDirection) {
        switch (androidDirection) {
            case View.FOCUS_BACKWARD:
                return FocusDirection.PREVIOUS;
            case View.FOCUS_LEFT:
                return FocusDirection.LEFT;
            case View.FOCUS_RIGHT:
                return FocusDirection.RIGHT;
            case View.FOCUS_UP:
                return FocusDirection.UP;
            case View.FOCUS_DOWN:
                return FocusDirection.DOWN;
            default:
                return FocusDirection.NEXT;
        }
    }

    private static boolean isOneDimensionalDirection(int direction) {
        return FocusDirection.isOneDimensional(direction);
    }

    private void notifyAccessibilityFocusChanged(
            @NonNull CoreDocument document, int previousComponentId, int currentComponentId) {
        ExploreByTouchHelper touchHelper = findAccessibilityTouchHelper(document);
        if (touchHelper == null) {
            return;
        }
        if (currentComponentId != -1) {
            if (mView.isFocused()) {
                if (touchHelper instanceof AndroidxRemoteComposeTouchHelper
                        && !((AndroidxRemoteComposeTouchHelper<?, ?, ?>) touchHelper)
                                .hasVirtualView(currentComponentId)) {
                    return;
                }
                touchHelper.requestKeyboardFocusForVirtualView(currentComponentId);
            }
        } else if (previousComponentId != -1) {
            touchHelper.clearKeyboardFocusForVirtualView(previousComponentId);
        }
    }

    private @Nullable ExploreByTouchHelper findAccessibilityTouchHelper(
            @NonNull CoreDocument document) {
        if (!(RemoteComposeTouchHelper.REGISTRAR
                instanceof AndroidxRemoteComposeAccessibilityRegistrar)) {
            return null;
        }
        AndroidxRemoteComposeAccessibilityRegistrar registrar =
                (AndroidxRemoteComposeAccessibilityRegistrar) RemoteComposeTouchHelper.REGISTRAR;
        ViewParent parent = mView.getParent();
        while (parent != null) {
            if (parent instanceof RemoteComposePlayer) {
                ExploreByTouchHelper helper = registrar.getAccessibilityDelegate((View) parent);
                if (helper instanceof AndroidxRemoteComposeTouchHelper
                        && ((AndroidxRemoteComposeTouchHelper<?, ?, ?>) helper)
                                .isForDocument(document)) {
                    return helper;
                }
                return null;
            }
            parent = parent.getParent();
        }
        ExploreByTouchHelper helper = registrar.getAccessibilityDelegate(mView);
        if (helper instanceof AndroidxRemoteComposeTouchHelper
                && !((AndroidxRemoteComposeTouchHelper<?, ?, ?>) helper).isForDocument(document)) {
            return null;
        }
        return helper;
    }

    private void notifyFocusChanged(@NonNull RemoteDocument document) {
        mView.touchBoost();
        document.invalidate();
        mView.invalidate();
    }
}
