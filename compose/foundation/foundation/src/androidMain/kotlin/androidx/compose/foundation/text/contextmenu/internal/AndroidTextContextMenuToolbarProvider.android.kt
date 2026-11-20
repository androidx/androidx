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

package androidx.compose.foundation.text.contextmenu.internal

import android.app.RemoteAction
import android.content.Context
import android.content.res.Resources
import android.graphics.Rect as AndroidRect
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.LocaleList as AndroidLocaleList
import android.os.Looper
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.textclassifier.TextClassification
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.AndroidComposeFoundationFlags
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.internal.checkPreconditionNotNull
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuData
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSelectionData
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSeparator
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuTextClassificationItem
import androidx.compose.foundation.text.contextmenu.internal.TextToolbarHelperApi28.addMenuItem
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastRoundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext

// TODO(grantapher) Consider making public.
@Composable
internal fun ProvidePlatformTextContextMenuToolbar(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    ProvidePlatformTextContextMenuToolbar(modifier, null, content)
}

/**
 * Sets the [LocalTextContextMenuToolbarProvider] to a provider that uses the platform text toolbar.
 *
 * @param callbackInjector A function that allows installing an interception layer to the
 *   [TextActionModeCallback] used. Useful for testing.
 * @param content The content that will have the provider installed.
 */
@VisibleForTesting
@Composable
internal fun ProvidePlatformTextContextMenuToolbar(
    modifier: Modifier = Modifier,
    callbackInjector: ((TextActionModeCallback) -> TextActionModeCallback)?,
    content: @Composable () -> Unit,
) {
    var layoutCoordinates by remember {
        // onGloballyPositioned may fire with the same LayoutCoordinates containing different
        // positioning data, so always trigger read observation when this is set.
        mutableStateOf<LayoutCoordinates?>(null, policy = neverEqualPolicy())
    }

    val provider =
        platformTextContextMenuToolbarProvider(
            coordinatesProvider = { checkPreconditionNotNull(layoutCoordinates) },
            callbackInjector = callbackInjector,
        )

    CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides provider) {
        Box(
            propagateMinConstraints = true,
            modifier = modifier.onGloballyPositioned { layoutCoordinates = it },
        ) {
            content()
        }
    }
}

@Composable
internal fun platformTextContextMenuToolbarProvider(
    coordinatesProvider: () -> LayoutCoordinates,
    callbackInjector: ((TextActionModeCallback) -> TextActionModeCallback)? = null,
): TextContextMenuProvider {
    val view = LocalView.current
    val provider =
        remember(view) {
            AndroidTextContextMenuToolbarProvider(view, callbackInjector, coordinatesProvider)
        }

    DisposableEffect(provider) {
        provider.start()
        onDispose { provider.dispose() }
    }

    return provider
}

@VisibleForTesting
internal class AndroidTextContextMenuToolbarProvider(
    private val view: View,
    private val callbackInjector: ((TextActionModeCallback) -> TextActionModeCallback)?,
    private val coordinatesProvider: () -> LayoutCoordinates,
) : TextContextMenuProvider, Runnable {
    private val mutatorMutex = MutatorMutex()
    private val snapshotStateObserver =
        SnapshotStateObserver(
            onChangedExecutor = { command ->
                // This is the same executor logic used by AndroidComposeView's
                // OwnerSnapshotObserver, which drives most of the state observation in compose UI.
                if (view.handler?.looper === Looper.myLooper()) {
                    command()
                } else {
                    view.handler?.post(command)
                }
            }
        )

    @Volatile private var pendingInvalidations: Int = 0

    private var actionMode: ActionMode? = null
    @Volatile private var activeSession: TextContextMenuSessionImpl? = null
    private var isDisposed: Boolean = false

    // TODO(b/587115296): Remove once isTextContextMenuToolbarDismissAnimationFixEnabled is removed.
    private var startActionModeRunnable: Runnable? = null
    private var finishActionModeRunnable: Runnable? = null

    private fun isSessionActive(): Boolean = actionMode != null && activeSession?.isActive == true

    @OptIn(ExperimentalFoundationApi::class)
    internal fun onDataChange() {
        if (ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled) {
            scheduleInvalidation(PendingDataInvalidation)
        } else if (activeSession?.isActive == true) {
            actionMode?.invalidate()
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    internal fun onPositionChange() {
        if (ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled) {
            scheduleInvalidation(PendingPositionInvalidation)
        } else if (activeSession?.isActive == true) {
            actionMode?.let(TextToolbarHelper::invalidateContentRect)
        }
    }

    private fun scheduleInvalidation(flag: Int) {
        if (!isSessionActive()) return
        val wasEmpty = pendingInvalidations == 0
        pendingInvalidations = pendingInvalidations or flag
        if (wasEmpty) {
            view.post(this)
        }
    }

    override fun run() {
        val pending = pendingInvalidations
        pendingInvalidations = 0
        if (!isSessionActive()) return
        if ((pending and PendingDataInvalidation) != 0) {
            actionMode?.invalidate()
        }
        if ((pending and PendingPositionInvalidation) != 0) {
            actionMode?.let(TextToolbarHelper::invalidateContentRect)
        }
    }

    private fun clearPendingInvalidations() {
        if (pendingInvalidations != 0) {
            pendingInvalidations = 0
            view.removeCallbacks(this)
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        if (!ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled) {
            showTextContextMenuLegacy(dataProvider)
            return
        }
        mutatorMutex.mutate {
            val uiDispatcher =
                (view.handler ?: Handler(Looper.getMainLooper())).asCoroutineDispatcher().immediate
            withContext(uiDispatcher) {
                if (isDisposed) return@withContext
                val session = TextContextMenuSessionImpl(currentCoroutineContext().job)
                val callback = createActionModeCallback(session, dataProvider)
                var mode: ActionMode? = null
                activeSession = session
                try {
                    mode = TextToolbarHelper.startActionMode(view, callback) ?: return@withContext
                    actionMode = mode
                    session.awaitClose()
                } finally {
                    snapshotStateObserver.clear()
                    clearPendingInvalidations()
                    if (activeSession === session) {
                        activeSession = null
                    }
                    if (mode != null && actionMode === mode) {
                        actionMode = null
                        mode.finish()
                    }
                }
            }
        }
    }

    // TODO(b/587115296): Remove once isTextContextMenuToolbarDismissAnimationFixEnabled is removed.
    private suspend fun showTextContextMenuLegacy(dataProvider: TextContextMenuDataProvider) {
        mutatorMutex.mutate {
            val session = TextContextMenuSessionImpl(currentCoroutineContext().job)
            val callback = createActionModeCallback(session, dataProvider)
            activeSession = session

            try {
                if (Looper.myLooper() !== view.handler?.looper) {
                    val startActionModeRunnable =
                        this.startActionModeRunnable
                            ?: Runnable {
                                val actionMode =
                                    TextToolbarHelper.startActionMode(view, callback).also {
                                        this.actionMode = it
                                    }
                                // Failed to start action mode, close session by us.
                                if (actionMode == null) {
                                    session.close()
                                }
                            }
                                .also { this.startActionModeRunnable = it }
                    view.post(startActionModeRunnable)
                } else {
                    actionMode = TextToolbarHelper.startActionMode(view, callback) ?: return@mutate
                }

                session.awaitClose()
            } finally {
                snapshotStateObserver.clear()
                clearPendingInvalidations()
                activeSession = null
                if (Looper.myLooper() !== view.handler?.looper) {
                    val finishActionModeRunnable =
                        finishActionModeRunnable
                            ?: Runnable { actionMode?.finish() }
                                .also { finishActionModeRunnable = it }
                    view.post(finishActionModeRunnable)
                } else {
                    actionMode?.finish()
                }
                startActionModeRunnable?.let { view.removeCallbacks(it) }
                actionMode = null
            }
        }
    }

    fun start() {
        isDisposed = false
        snapshotStateObserver.start()
    }

    fun dispose() {
        isDisposed = true
        snapshotStateObserver.stop()
        snapshotStateObserver.clear()
        clearPendingInvalidations()
        activeSession?.close()
        activeSession = null
        actionMode?.finish()
        actionMode = null
    }

    private fun createActionModeCallback(
        session: TextContextMenuSessionImpl,
        dataProvider: TextContextMenuDataProvider,
    ): TextActionModeCallback {
        val textCallback =
            TextActionModeCallbackImpl(
                session = session,
                dataBuilder = { observeAndGetData(dataProvider) },
                positioner = { observeAndGetBounds(dataProvider) },
                view = view,
            )
        return callbackInjector?.invoke(textCallback) ?: textCallback
    }

    private fun observeAndGetData(dataProvider: TextContextMenuDataProvider): TextContextMenuData =
        observeReadsAndGet(this, DataChangeObserver) { dataProvider.data() }

    private fun observeAndGetBounds(dataProvider: TextContextMenuDataProvider): Rect =
        observeReadsAndGet(this, PositionChangeObserver) {
            val destinationCoordinates =
                coordinatesProvider().takeIf { it.isAttached }
                    ?: return@observeReadsAndGet Rect.Zero
            val localBoundingBox = dataProvider.contentBounds(destinationCoordinates)
            localBoundingBox.translate(destinationCoordinates.positionInRoot())
        }

    /**
     * Same functionality as [SnapshotStateObserver.observeReads] except this function returns the
     * value returned in [block].
     */
    private fun <T : Any, S : Any> observeReadsAndGet(
        scope: S,
        onValueChanged: (S) -> Unit,
        block: () -> T,
    ): T {
        lateinit var result: T
        snapshotStateObserver.observeReads(scope, onValueChanged) { result = block() }
        return result
    }

    private class TextActionModeCallbackImpl(
        private val session: TextContextMenuSessionImpl,
        private val dataBuilder: () -> TextContextMenuData,
        private var positioner: () -> Rect,
        private val view: View,
    ) : TextActionModeCallback {
        private var previousData: TextContextMenuData? = null
        private var previousTextSelectionData: TextContextMenuSelectionData? = null

        override fun onGetContentRect(mode: ActionMode, view: View?): Rect = positioner()

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            updateMenuItems(mode, menu)
            return menu.size() > 0
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean =
            updateMenuItems(mode, menu)

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean = false

        override fun onDestroyActionMode(mode: ActionMode) {
            if (previousTextSelectionData != null) {
                TextToolbarHelper.clearTextSelection(mode)
                previousTextSelectionData = null
            }
            session.close()
        }

        /** @return whether the menu has changed */
        @OptIn(ExperimentalFoundationApi::class)
        private fun updateMenuItems(mode: ActionMode, menu: Menu): Boolean {
            if (!session.isActive) return false
            val data = dataBuilder()
            if (data == previousData) return false
            if (ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled) {
                previousData = data
            }

            menu.clear()

            val isTextSelectionSupported = TextToolbarHelper.isTextSelectionSupported()
            val validSelectionData =
                if (isTextSelectionSupported) {
                    data.textSelectionData?.takeIf {
                        it.text.isNotEmpty() &&
                            !it.selection.collapsed &&
                            it.selection.min >= 0 &&
                            it.selection.max <= it.text.length
                    }
                } else {
                    null
                }
            if (isTextSelectionSupported) {
                if (validSelectionData != null) {
                    if (validSelectionData != previousTextSelectionData) {
                        TextToolbarHelper.setTextSelection(
                            mode,
                            validSelectionData.text,
                            validSelectionData.selection.min,
                            validSelectionData.selection.max,
                            validSelectionData.localeList.toAndroidLocaleList(),
                        )
                        previousTextSelectionData = validSelectionData
                    }
                } else if (previousTextSelectionData != null) {
                    TextToolbarHelper.clearTextSelection(mode)
                    previousTextSelectionData = null
                }
            }

            var currentGroupId = 1
            var currentOrderId = 1
            data.components.fastForEach { component ->
                when (component) {
                    is TextContextMenuItem -> {
                        val orderId = currentOrderId++
                        val itemId =
                            when (component.key) {
                                TextContextMenuKeys.CutKey -> android.R.id.cut
                                TextContextMenuKeys.CopyKey -> android.R.id.copy
                                TextContextMenuKeys.PasteKey -> android.R.id.paste
                                TextContextMenuKeys.SelectAllKey -> android.R.id.selectAll
                                TextContextMenuKeys.AutofillKey -> android.R.id.autofill
                                TextContextMenuKeys.LookUpKey -> {
                                    // TODO(b/578168517): Replace with android.R.id.lookUpText once
                                    //  it is available in the compile SDK.
                                    val id =
                                        Resources.getSystem()
                                            .getIdentifier("lookUpText", "id", "android")
                                    if (id != 0) id else orderId
                                }
                                else -> orderId
                            }
                        val menuItem =
                            menu.add(
                                /* groupId = */ currentGroupId,
                                // itemId must be unique so that onClick listeners
                                // can be called on the item itself.
                                /* itemId = */ itemId,
                                /* order = */ orderId,
                                /* title = */ component.label,
                            )
                        menuItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                        menuItem.setOnMenuItemClickListener {
                            with(component) { session.onClick() }
                            true
                        }
                    }
                    is TextContextMenuTextClassificationItem -> {
                        if (Build.VERSION.SDK_INT >= 28 && validSelectionData == null) {
                            val orderId = currentOrderId++
                            addMenuItem(
                                menu,
                                orderId,
                                view.context,
                                component.textClassification,
                                component.index,
                                component.icon,
                            )
                        }
                    }
                    is TextContextMenuSeparator -> currentGroupId++
                }
            }

            return true
        }
    }

    private class TextContextMenuSessionImpl(private val job: Job) : TextContextMenuSession {
        private val closed = CompletableDeferred<Unit>()

        val isActive: Boolean
            get() = !closed.isCompleted && job.isActive

        override fun close() {
            closed.complete(Unit)
        }

        suspend fun awaitClose() {
            closed.await()
        }
    }
}

private const val PendingDataInvalidation = 1 shl 0
private const val PendingPositionInvalidation = 1 shl 1

private object DataChangeObserver : (AndroidTextContextMenuToolbarProvider) -> Unit {
    override fun invoke(provider: AndroidTextContextMenuToolbarProvider) {
        provider.onDataChange()
    }
}

private object PositionChangeObserver : (AndroidTextContextMenuToolbarProvider) -> Unit {
    override fun invoke(provider: AndroidTextContextMenuToolbarProvider) {
        provider.onPositionChange()
    }
}

private fun LocaleList.toAndroidLocaleList(): AndroidLocaleList =
    AndroidLocaleList(*map { it.platformLocale }.toTypedArray())

internal object TextToolbarHelper {
    @VisibleForTesting
    var isPlatformTextSelectionSupported: () -> Boolean = {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2
    }

    @OptIn(ExperimentalFoundationApi::class)
    fun isTextSelectionSupported(): Boolean =
        AndroidComposeFoundationFlags.isActionModeTextSelectionForwardingEnabled &&
            isPlatformTextSelectionSupported()

    @VisibleForTesting
    var setTextSelection:
        (
            actionMode: ActionMode,
            text: CharSequence,
            start: Int,
            end: Int,
            locales: AndroidLocaleList,
        ) -> Unit =
        { actionMode, text, start, end, locales ->
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
                    Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2
            ) {
                TextToolbarHelperApi37_2.setTextSelection(actionMode, text, start, end, locales)
            }
        }

    @VisibleForTesting
    var clearTextSelection: (actionMode: ActionMode) -> Unit = { actionMode ->
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2
        ) {
            TextToolbarHelperApi37_2.clearTextSelection(actionMode)
        }
    }

    fun startActionMode(view: View, textActionModeCallback: TextActionModeCallback): ActionMode? =
        if (Build.VERSION.SDK_INT >= 23) {
            TextToolbarHelperApi23.startActionMode(
                view = view,
                actionModeCallback = FloatingTextActionModeCallback(textActionModeCallback),
                type = ActionMode.TYPE_FLOATING,
            )
        } else {
            view.startActionMode(PrimaryTextActionModeCallback(textActionModeCallback))
        }

    fun invalidateContentRect(actionMode: ActionMode) {
        if (Build.VERSION.SDK_INT >= 23) TextToolbarHelperApi23.invalidateContentRect(actionMode)
    }
}

@RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
private object TextToolbarHelperApi37_2 {
    fun setTextSelection(
        actionMode: ActionMode,
        text: CharSequence,
        start: Int,
        end: Int,
        locales: AndroidLocaleList,
    ) {
        actionMode.setTextSelection(text, start, end, locales)
    }

    fun clearTextSelection(actionMode: ActionMode) {
        actionMode.clearTextSelection()
    }
}

@RequiresApi(23)
private object TextToolbarHelperApi23 {
    @RequiresApi(23)
    fun startActionMode(
        view: View,
        actionModeCallback: ActionMode.Callback,
        type: Int,
    ): ActionMode? = view.startActionMode(actionModeCallback, type)

    @RequiresApi(23)
    fun invalidateContentRect(actionMode: ActionMode) {
        actionMode.invalidateContentRect()
    }
}

/**
 * Interface mirroring [ActionMode.Callback2] for API compatibility as well as testing. The only
 * function that doesn't exactly mirror it is [onGetContentRect] which is modified to return a
 * compose [Rect] instead.
 */
@VisibleForTesting
internal interface TextActionModeCallback {
    /** @return where to position the action mode around relative to the root. */
    fun onGetContentRect(mode: ActionMode, view: View?): Rect

    /** @return whether the menu should be created. */
    fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean

    /** @return whether the menu has changed and should be refreshed. */
    fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean

    /** @return whether the click has been handled. */
    fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean

    /** Called when the action mode is about to be destroyed. */
    fun onDestroyActionMode(mode: ActionMode)
}

@RequiresApi(23)
private class FloatingTextActionModeCallback(
    private val textActionModeCallback: TextActionModeCallback
) : ActionMode.Callback2(), ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean =
        textActionModeCallback.onCreateActionMode(mode, menu)

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean =
        textActionModeCallback.onPrepareActionMode(mode, menu)

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean =
        textActionModeCallback.onActionItemClicked(mode, item)

    override fun onDestroyActionMode(mode: ActionMode) =
        textActionModeCallback.onDestroyActionMode(mode)

    override fun onGetContentRect(mode: ActionMode, view: View?, outRect: AndroidRect) {
        val contentRect = textActionModeCallback.onGetContentRect(mode, view)
        outRect.set(
            contentRect.left.fastRoundToInt(),
            contentRect.top.fastRoundToInt(),
            contentRect.right.fastRoundToInt(),
            contentRect.bottom.fastRoundToInt(),
        )
    }
}

@RequiresApi(28)
private object TextToolbarHelperApi28 {
    fun addMenuItem(
        menu: Menu,
        orderId: Int,
        context: Context,
        textClassification: TextClassification,
        index: Int,
        icon: Drawable? = null,
    ) {
        if (index < 0) {
            addLegacyMenuItem(menu, orderId, context, textClassification, icon)
        } else {
            val isPrimary = (index == 0)
            addMenuItem(menu, orderId, isPrimary, textClassification.actions[index], icon)
        }
    }

    fun addMenuItem(
        menu: Menu,
        orderId: Int,
        isPrimary: Boolean,
        remoteAction: RemoteAction,
        icon: Drawable? = null,
    ) {
        val item =
            menu.add(
                android.R.id.textAssist,
                if (isPrimary) android.R.id.textAssist else Menu.NONE,
                orderId,
                remoteAction.title,
            )

        item.setShowAsAction(
            if (isPrimary) MenuItem.SHOW_AS_ACTION_ALWAYS else MenuItem.SHOW_AS_ACTION_NEVER
        )

        if (icon != null) {
            item.icon = icon
        }

        item.setOnMenuItemClickListener {
            TextClassificationHelperApi28.sendPendingIntent(remoteAction.actionIntent)
            true
        }
    }

    @Suppress("DEPRECATION")
    fun addLegacyMenuItem(
        menu: Menu,
        orderId: Int,
        context: Context,
        textClassification: TextClassification,
        icon: Drawable? = null,
    ) {
        val item =
            menu.add(
                android.R.id.textAssist,
                android.R.id.textAssist,
                orderId,
                textClassification.label,
            )

        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        item.icon = icon
        item.setOnMenuItemClickListener {
            TextClassificationHelperApi28.sendLegacyIntent(context, textClassification)
            true
        }
    }
}

private class PrimaryTextActionModeCallback(
    private val textActionModeCallback: TextActionModeCallback
) : ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean =
        textActionModeCallback.onCreateActionMode(mode, menu)

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean =
        textActionModeCallback.onPrepareActionMode(mode, menu)

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean =
        textActionModeCallback.onActionItemClicked(mode, item)

    override fun onDestroyActionMode(mode: ActionMode) {
        textActionModeCallback.onDestroyActionMode(mode)
    }
}
