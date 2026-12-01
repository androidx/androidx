/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.core.app

import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.graphics.Rect
import android.os.Build
import android.util.Rational
import androidx.annotation.NonNull
import androidx.annotation.RequiresApi
import androidx.annotation.RestrictTo

/**
 * Helper class to access the framework [android.app.PictureInPictureParams].
 *
 * [Builder] is offered for a fluent API.
 */
public class PictureInPictureParamsCompat
private constructor(
    /**
     * This field indicates the PiP-able state of the application, and it will be translated to
     * [PictureInPictureParams.isAutoEnterEnabled] on API 31+.
     */
    public val isEnabled: Boolean,
    /**
     * Sets the aspect ratio. This aspect ratio is defined as the desired width / height, and does
     * not change upon device rotation.
     *
     * Compatibility notes: this field is used on API 26+
     */
    public val aspectRatio: Rational?,
    /**
     * Sets the user actions. If there are more than
     * [ComponentActivity.getMaxNumPictureInPictureActions] actions, then the input list will be
     * truncated to that number.
     *
     * Compatibility notes: this field is used on API 26+
     */
    public val actions: List<RemoteAction>,
    /**
     * Sets the primary action to be used as the primary action in the PiP menu. This action MUST be
     * one of the [actions]. This value may be `null`.
     *
     * Compatibility notes: this field is used on API 37.2+
     */
    public val primaryAction: RemoteAction?,
    /**
     * Sets the actions to show in the PiP window overlay. If more than
     * [ComponentActivity.getMaxNumPictureInPictureOverlayActions] actions are provided, the input
     * list will be truncated to that number.
     *
     * Actions in this list are shown without the user tapping on the PiP window; passing an empty
     * list clears the PiP window overlay. Typically, for a media app, this action list contains a
     * Call-To-Action (CTA) and Skip action.
     *
     * Compatibility notes: this field is used on API 37.2+
     */
    public val overlayActions: List<RemoteAction>,
    /**
     * Sets the primary action to be used as the primary action in the PiP window overlay. This
     * action MUST be one of the [overlayActions]. For instance, a media app can use this to
     * highlight a Call-to-Action (CTA) button while an ad is playing.
     *
     * Compatibility notes: this field is used on API 37.2+
     */
    public val primaryOverlayAction: RemoteAction?,
    /**
     * Sets the window-coordinate bounds of an activity transitioning to picture-in-picture. The
     * bounds is the area of an activity that will be visible in the transition to
     * picture-in-picture mode. For the best effect, these bounds should also match the aspect ratio
     * in the arguments.
     *
     * In Android 12+ these bounds are also reused to improve the exit transition from
     * picture-in-picture mode. See the
     * [Picture-in-Picture doc](https://developer.android.com/develop/ui/views/picture-in-picture#set-sourcerecthint)
     * for more details.
     *
     * Compatibility notes: this field is used on API 26+
     */
    public val sourceRectHint: Rect?,
    /**
     * Sets whether the system can seamlessly resize the window while the activity is in
     * picture-in-picture mode. This should normally be the case for video content and when it's set
     * to `false`, system will perform transitions to overcome the artifacts due to resize.
     *
     * Compatibility notes: this field is used on API 31+
     */
    public val isSeamlessResizeEnabled: Boolean,
    /**
     * Sets a close action that should be invoked before the default close PiP action. The custom
     * action must close the activity quickly using [ComponentActivity.finish]. Otherwise, the
     * system will forcibly close the PiP as if no custom close action was provided.
     *
     * If the action matches one set via [actions] it may be shown in place of that custom action in
     * the menu.
     *
     * Compatibility notes: this field is used on API 33+
     */
    public val closeAction: RemoteAction?,
    /**
     * Sets the aspect ratio for the expanded picture-in-picture mode. The aspect ratio is defined
     * as the desired width / height. The aspect ratio cannot be changed from horizontal to vertical
     * or vertical to horizontal while the PIP is shown. Any such changes will be ignored.
     *
     * Setting the expanded ratio shows the activity's support for expanded mode.
     *
     * Compatibility notes: this field is used on API 33+
     */
    public val expandedAspectRatio: Rational?,
    /**
     * Sets a title for the picture-in-picture window, which may be displayed by the system to give
     * the user information about what this PIP is generally being used for.
     *
     * Compatibility notes: this field is used on API 33+
     */
    public val title: CharSequence?,
    /**
     * Sets a subtitle for the picture-in-picture window, which may be displayed by the system to
     * give the user more detailed information about what this PIP is displaying.
     *
     * Compatibility notes: this field is used on API 33+
     */
    public val subTitle: CharSequence?,
) {
    /** Creates an instance with default values. */
    public constructor() :
        this(
            isEnabled = true,
            aspectRatio = null,
            actions = emptyList(),
            primaryAction = null,
            overlayActions = emptyList(),
            primaryOverlayAction = null,
            sourceRectHint = null,
            isSeamlessResizeEnabled = false,
            closeAction = null,
            expandedAspectRatio = null,
            title = null,
            subTitle = null,
        )

    // Preserves binary compatibility for the legacy 9-arg constructor and its default-arg overload.
    /** Creates an instance with the specified parameters. */
    public constructor(
        isEnabled: Boolean = true,
        aspectRatio: Rational? = null,
        actions: List<RemoteAction> = emptyList(),
        sourceRectHint: Rect? = null,
        isSeamlessResizeEnabled: Boolean = false,
        closeAction: RemoteAction? = null,
        expandedAspectRatio: Rational? = null,
        title: CharSequence? = null,
        subTitle: CharSequence? = null,
    ) : this(
        isEnabled = isEnabled,
        aspectRatio = aspectRatio,
        actions = actions,
        primaryAction = null,
        overlayActions = emptyList(),
        primaryOverlayAction = null,
        sourceRectHint = sourceRectHint,
        isSeamlessResizeEnabled = isSeamlessResizeEnabled,
        closeAction = closeAction,
        expandedAspectRatio = expandedAspectRatio,
        title = title,
        subTitle = subTitle,
    )

    /**
     * Provides the [PictureInPictureParams] represented by this object.
     *
     * This method is not supported on devices running SDK < 26 since the platform class will not be
     * available.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
    @RequiresApi(Build.VERSION_CODES.O)
    @NonNull
    public fun toPictureInPictureParams(): PictureInPictureParams {
        val pictureInPictureParams: PictureInPictureParams
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2
        ) {
            // Always check Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA first so apps
            // with minSdk < 36 do not throw NoSuchFieldError on Android 15 (API 35) or lower.
            pictureInPictureParams =
                Api37_2Impl.create(
                    aspectRatio = aspectRatio,
                    actions = actions,
                    primaryAction = primaryAction,
                    overlayActions = overlayActions,
                    primaryOverlayAction = primaryOverlayAction,
                    sourceRectHint = sourceRectHint,
                    autoEnterEnabled = isEnabled,
                    seamlessResizeEnabled = isSeamlessResizeEnabled,
                    expandedAspectRatio = expandedAspectRatio,
                    closeAction = closeAction,
                    title = title,
                    subTitle = subTitle,
                )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pictureInPictureParams =
                Api33Impl.create(
                    aspectRatio = aspectRatio,
                    actions = actions,
                    sourceRectHint = sourceRectHint,
                    autoEnterEnabled = isEnabled,
                    seamlessResizeEnabled = isSeamlessResizeEnabled,
                    expandedAspectRatio = expandedAspectRatio,
                    closeAction = closeAction,
                    title = title,
                    subTitle = subTitle,
                )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            pictureInPictureParams =
                Api31Impl.create(
                    aspectRatio = aspectRatio,
                    actions = actions,
                    sourceRectHint = sourceRectHint,
                    autoEnterEnabled = isEnabled,
                    seamlessResizeEnabled = isSeamlessResizeEnabled,
                )
        } else {
            pictureInPictureParams =
                Api26Impl.create(
                    aspectRatio = aspectRatio,
                    actions = actions,
                    sourceRectHint = sourceRectHint,
                )
        }
        return pictureInPictureParams
    }

    /** Builder class for [PictureInPictureParamsCompat]. */
    public class Builder {
        private var enabled: Boolean = true
        private var aspectRatio: Rational? = null
        private var actions: List<RemoteAction> = emptyList()
        private var primaryAction: RemoteAction? = null
        private var overlayActions: List<RemoteAction> = emptyList()
        private var primaryOverlayAction: RemoteAction? = null
        private var sourceRectHint: Rect? = null
        private var seamlessResizeEnabled: Boolean = false
        private var closeAction: RemoteAction? = null
        private var expandedAspectRatio: Rational? = null
        private var title: CharSequence? = null
        private var subTitle: CharSequence? = null

        /** Sets [PictureInPictureParamsCompat.isEnabled]. */
        public fun setEnabled(enabled: Boolean): Builder = apply { this.enabled = enabled }

        /** Sets [PictureInPictureParamsCompat.aspectRatio]. */
        public fun setAspectRatio(aspectRatio: Rational?): Builder = apply {
            this.aspectRatio = aspectRatio
        }

        /**
         * Sets [PictureInPictureParamsCompat.actions] and clears
         * [PictureInPictureParamsCompat.primaryAction].
         */
        public fun setActions(actions: List<RemoteAction>): Builder = setActions(actions, null)

        /**
         * Sets [PictureInPictureParamsCompat.actions] and
         * [PictureInPictureParamsCompat.primaryAction].
         *
         * @param actions user actions for the Picture-in-Picture menu
         * @param primaryAction primary action for the Picture-in-Picture menu, or `null` for none;
         *   must be one of [actions] when non-null
         * @throws IllegalArgumentException if [primaryAction] is not `null` and is not in [actions]
         */
        public fun setActions(
            actions: List<RemoteAction>,
            primaryAction: RemoteAction?,
        ): Builder = apply {
            require(primaryAction == null || primaryAction in actions) {
                "Primary action must be one of the actions."
            }
            this.actions = actions
            this.primaryAction = primaryAction
        }

        /**
         * Sets [PictureInPictureParamsCompat.overlayActions] and
         * [PictureInPictureParamsCompat.primaryOverlayAction].
         *
         * @param overlayActions actions to show in the Picture-in-Picture window overlay
         * @param primaryOverlayAction primary action for the Picture-in-Picture window overlay, or
         *   `null` for none; must be one of [overlayActions] when non-null
         * @throws IllegalArgumentException if [primaryOverlayAction] is not `null` and is not in
         *   [overlayActions]
         */
        public fun setOverlayActions(
            overlayActions: List<RemoteAction>,
            primaryOverlayAction: RemoteAction?,
        ): Builder = apply {
            require(primaryOverlayAction == null || primaryOverlayAction in overlayActions) {
                "Primary overlay action must be one of the overlay actions."
            }
            this.overlayActions = overlayActions
            this.primaryOverlayAction = primaryOverlayAction
        }

        /** Sets [PictureInPictureParamsCompat.sourceRectHint]. */
        public fun setSourceRectHint(sourceRectHint: Rect?): Builder = apply {
            this.sourceRectHint = sourceRectHint
        }

        /** Sets [PictureInPictureParamsCompat.isSeamlessResizeEnabled]. */
        public fun setSeamlessResizeEnabled(seamlessResizeEnabled: Boolean): Builder = apply {
            this.seamlessResizeEnabled = seamlessResizeEnabled
        }

        /** Sets [PictureInPictureParamsCompat.closeAction]. */
        public fun setCloseAction(closeAction: RemoteAction?): Builder = apply {
            this.closeAction = closeAction
        }

        /** Sets [PictureInPictureParamsCompat.expandedAspectRatio]. */
        public fun setExpandedAspectRatio(expandedAspectRatio: Rational?): Builder = apply {
            this.expandedAspectRatio = expandedAspectRatio
        }

        /** Sets [PictureInPictureParamsCompat.title]. */
        public fun setTitle(title: CharSequence?): Builder = apply { this.title = title }

        /** Sets [PictureInPictureParamsCompat.subTitle]. */
        public fun setSubTitle(subTitle: CharSequence?): Builder = apply {
            this.subTitle = subTitle
        }

        /** Builds [PictureInPictureParamsCompat] instance. */
        public fun build(): PictureInPictureParamsCompat {
            return PictureInPictureParamsCompat(
                isEnabled = enabled,
                aspectRatio = aspectRatio,
                actions = actions,
                primaryAction = primaryAction,
                overlayActions = overlayActions,
                primaryOverlayAction = primaryOverlayAction,
                sourceRectHint = sourceRectHint,
                isSeamlessResizeEnabled = seamlessResizeEnabled,
                closeAction = closeAction,
                expandedAspectRatio = expandedAspectRatio,
                title = title,
                subTitle = subTitle,
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private object Api26Impl {
        @JvmStatic
        fun create(
            aspectRatio: Rational?,
            actions: List<RemoteAction>,
            sourceRectHint: Rect?,
        ): PictureInPictureParams {
            return PictureInPictureParams.Builder()
                .setAspectRatio(aspectRatio)
                .setActions(actions)
                .setSourceRectHint(sourceRectHint)
                .build()
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private object Api31Impl {
        @JvmStatic
        fun create(
            aspectRatio: Rational?,
            actions: List<RemoteAction>,
            sourceRectHint: Rect?,
            autoEnterEnabled: Boolean,
            seamlessResizeEnabled: Boolean,
        ): PictureInPictureParams {
            return PictureInPictureParams.Builder()
                .setAspectRatio(aspectRatio)
                .setActions(actions)
                .setSourceRectHint(sourceRectHint)
                .setAutoEnterEnabled(autoEnterEnabled)
                .setSeamlessResizeEnabled(seamlessResizeEnabled)
                .build()
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private object Api33Impl {
        @JvmStatic
        fun create(
            aspectRatio: Rational?,
            actions: List<RemoteAction>,
            sourceRectHint: Rect?,
            autoEnterEnabled: Boolean,
            seamlessResizeEnabled: Boolean,
            expandedAspectRatio: Rational?,
            closeAction: RemoteAction?,
            title: CharSequence?,
            subTitle: CharSequence?,
        ): PictureInPictureParams {
            return PictureInPictureParams.Builder()
                .setAspectRatio(aspectRatio)
                .setActions(actions)
                .setSourceRectHint(sourceRectHint)
                .setAutoEnterEnabled(autoEnterEnabled)
                .setSeamlessResizeEnabled(seamlessResizeEnabled)
                .setExpandedAspectRatio(expandedAspectRatio)
                .setCloseAction(closeAction)
                .setTitle(title)
                .setSubtitle(subTitle)
                .build()
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    private object Api37_2Impl {
        @JvmStatic
        fun create(
            aspectRatio: Rational?,
            actions: List<RemoteAction>,
            primaryAction: RemoteAction?,
            overlayActions: List<RemoteAction>,
            primaryOverlayAction: RemoteAction?,
            sourceRectHint: Rect?,
            autoEnterEnabled: Boolean,
            seamlessResizeEnabled: Boolean,
            expandedAspectRatio: Rational?,
            closeAction: RemoteAction?,
            title: CharSequence?,
            subTitle: CharSequence?,
        ): PictureInPictureParams {
            return PictureInPictureParams.Builder()
                .setAspectRatio(aspectRatio)
                .setActions(actions, primaryAction)
                .setOverlayActions(overlayActions, primaryOverlayAction)
                .setSourceRectHint(sourceRectHint)
                .setAutoEnterEnabled(autoEnterEnabled)
                .setSeamlessResizeEnabled(seamlessResizeEnabled)
                .setExpandedAspectRatio(expandedAspectRatio)
                .setCloseAction(closeAction)
                .setTitle(title)
                .setSubtitle(subTitle)
                .build()
        }
    }
}
