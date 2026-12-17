/*
 * Copyright 2018 The Android Open Source Project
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
package androidx.activity

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PictureInPictureUiState
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.IntentSender.SendIntentException
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver.OnDrawListener
import android.view.Window
import androidx.activity.contextaware.ContextAware
import androidx.activity.contextaware.ContextAwareHelper
import androidx.activity.contextaware.OnContextAvailableListener
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.ActivityResultCaller
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions.Companion.ACTION_REQUEST_PERMISSIONS
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions.Companion.EXTRA_PERMISSIONS
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions.Companion.EXTRA_PERMISSION_GRANT_RESULTS
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult.Companion.EXTRA_ACTIVITY_OPTIONS_BUNDLE
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult.Companion.ACTION_INTENT_SENDER_REQUEST
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult.Companion.EXTRA_INTENT_SENDER_REQUEST
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult.Companion.EXTRA_SEND_INTENT_EXCEPTION
import androidx.annotation.CallSuper
import androidx.annotation.ContentView
import androidx.annotation.LayoutRes
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.app.ActivityCompat
import androidx.core.app.ActivityOptionsCompat
import androidx.core.app.MultiWindowModeChangedInfo
import androidx.core.app.OnMultiWindowModeChangedProvider
import androidx.core.app.OnNewIntentProvider
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.app.PictureInPictureParamsCompat
import androidx.core.app.PictureInPictureProvider
import androidx.core.app.PictureInPictureUiStateCompat
import androidx.core.content.OnConfigurationChangedProvider
import androidx.core.content.OnTrimMemoryProvider
import androidx.core.util.Consumer
import androidx.core.view.MenuHost
import androidx.core.view.MenuHostHelper
import androidx.core.view.MenuProvider
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ReportFragment
import androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.enableSavedStateHandles
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.ExperimentalNavigationEventApi
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventHistory
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.setViewTreeNavigationEventDispatcherOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.tracing.Trace
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * Base class for activities that enables composition of higher level components.
 *
 * Rather than all functionality being built directly into this class, only the minimal set of lower
 * level building blocks are included. Higher level components can then be used as needed without
 * enforcing a deep Activity class hierarchy or strong coupling between components.
 */
public open class ComponentActivity() :
    androidx.core.app.ComponentActivity(),
    ContextAware,
    LifecycleOwner,
    ViewModelStoreOwner,
    HasDefaultViewModelProviderFactory,
    SavedStateRegistryOwner,
    OnBackPressedDispatcherOwner,
    NavigationEventDispatcherOwner,
    ActivityResultRegistryOwner,
    ActivityResultCaller,
    OnConfigurationChangedProvider,
    OnTrimMemoryProvider,
    OnNewIntentProvider,
    OnMultiWindowModeChangedProvider,
    PictureInPictureProvider,
    MenuHost,
    FullyDrawnReporterOwner {
    internal class NonConfigurationInstances {
        var custom: Any? = null
        var viewModelStore: ViewModelStore? = null
    }

    private val contextAwareHelper = ContextAwareHelper()
    private val menuHostHelper = MenuHostHelper { invalidateMenu() }
    @Suppress("LeakingThis")
    private val savedStateRegistryController: SavedStateRegistryController =
        SavedStateRegistryController.create(this)

    // Lazily recreated from NonConfigurationInstances by val viewModelStore
    private var _viewModelStore: ViewModelStore? = null
    private val reportFullyDrawnExecutor = createFullyDrawnExecutor()
    override val fullyDrawnReporter: FullyDrawnReporter by lazy {
        FullyDrawnReporter(reportFullyDrawnExecutor) { reportFullyDrawn() }
    }

    @LayoutRes private var contentLayoutId = 0
    private val nextLocalRequestCode = AtomicInteger()

    /**
     * Get the [ActivityResultRegistry] associated with this activity.
     *
     * @return the [ActivityResultRegistry]
     */
    final override val activityResultRegistry: ActivityResultRegistry =
        object : ActivityResultRegistry() {
            @Suppress("deprecation")
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                val activity = this@ComponentActivity

                // Immediate result path
                val synchronousResult = contract.getSynchronousResult(activity, input)
                if (synchronousResult != null) {
                    Handler(Looper.getMainLooper()).post {
                        dispatchResult(requestCode, synchronousResult.value)
                    }
                    return
                }

                // Start activity path
                val intent = contract.createIntent(activity, input)
                var optionsBundle: Bundle? = null
                // If there are any extras, we should defensively set the classLoader
                if (intent.extras != null && intent.extras!!.classLoader == null) {
                    intent.setExtrasClassLoader(activity.classLoader)
                }
                if (intent.hasExtra(EXTRA_ACTIVITY_OPTIONS_BUNDLE)) {
                    optionsBundle = intent.getBundleExtra(EXTRA_ACTIVITY_OPTIONS_BUNDLE)
                    intent.removeExtra(EXTRA_ACTIVITY_OPTIONS_BUNDLE)
                } else if (options != null) {
                    optionsBundle = options.toBundle()
                }
                if (ACTION_REQUEST_PERMISSIONS == intent.action) {
                    // requestPermissions path
                    var permissions = intent.getStringArrayExtra(EXTRA_PERMISSIONS)
                    if (permissions == null) {
                        permissions = arrayOfNulls(0)
                    }
                    ActivityCompat.requestPermissions(activity, permissions, requestCode)
                } else if (ACTION_INTENT_SENDER_REQUEST == intent.action) {
                    val request =
                        intent.getParcelableExtra<IntentSenderRequest>(EXTRA_INTENT_SENDER_REQUEST)
                    try {
                        // startIntentSenderForResult path
                        ActivityCompat.startIntentSenderForResult(
                            activity,
                            request!!.intentSender,
                            requestCode,
                            request.fillInIntent,
                            request.flagsMask,
                            request.flagsValues,
                            0,
                            optionsBundle,
                        )
                    } catch (e: SendIntentException) {
                        Handler(Looper.getMainLooper()).post {
                            dispatchResult(
                                requestCode,
                                RESULT_CANCELED,
                                Intent()
                                    .setAction(ACTION_INTENT_SENDER_REQUEST)
                                    .putExtra(EXTRA_SEND_INTENT_EXCEPTION, e),
                            )
                        }
                    }
                } else {
                    // startActivityForResult path
                    ActivityCompat.startActivityForResult(
                        activity,
                        intent,
                        requestCode,
                        optionsBundle,
                    )
                }
            }
        }
    private val onConfigurationChangedListeners = CopyOnWriteArrayList<Consumer<Configuration>>()
    private val onTrimMemoryListeners = CopyOnWriteArrayList<Consumer<Int>>()
    private val onNewIntentListeners = CopyOnWriteArrayList<Consumer<Intent>>()
    private val onMultiWindowModeChangedListeners =
        CopyOnWriteArrayList<Consumer<MultiWindowModeChangedInfo>>()
    private val onPictureInPictureModeChangedListeners =
        CopyOnWriteArrayList<Consumer<PictureInPictureModeChangedInfo>>()
    private val onPictureInPictureUiStateChangedListeners =
        CopyOnWriteArrayList<Consumer<PictureInPictureUiStateCompat>>()
    private val onUserLeaveHintListeners = CopyOnWriteArrayList<Runnable>()
    private var dispatchingOnMultiWindowModeChanged = false
    private var dispatchingOnPictureInPictureModeChanged = false

    // Inputs from `ComponentActivity.onBackPressed()`, which can get called when API < 33 or
    // when `android:enableOnBackInvokedCallback` is `false`.
    private val onBackPressedInput: DirectNavigationEventInput by lazy {
        val input = DirectNavigationEventInput()
        navigationEventDispatcher.addInput(input)
        input
    }

    private var hasPictureInPictureSystemFeature: Boolean = false

    private val isExported: Boolean by lazy {
        try {
            val info =
                packageManager.getActivityInfo(
                    componentName,
                    PackageManager.MATCH_DIRECT_BOOT_AWARE or
                        PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
                )
            info.exported
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /**
     * Default constructor for ComponentActivity. All Activities must have a default constructor for
     * API 27 and lower devices or when using the default [android.app.AppComponentFactory].
     */
    init {
        @Suppress("RedundantRequireNotNullCall", "LeakingThis")
        checkNotNull(lifecycle) {
            "getLifecycle() returned null in ComponentActivity's " +
                "constructor. Please make sure you are lazily constructing your Lifecycle " +
                "in the first call to getLifecycle() rather than relying on field " +
                "initialization."
        }
        @Suppress("LeakingThis")
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    window?.peekDecorView()?.cancelPendingInputEvents()
                }
            }
        )
        @Suppress("LeakingThis")
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY) {
                    // Clear out the available context
                    contextAwareHelper.clearAvailableContext()
                    // And clear the ViewModelStore
                    if (!isChangingConfigurations) {
                        viewModelStore.clear()
                    }
                    reportFullyDrawnExecutor.activityDestroyed()
                }
            }
        )
        @Suppress("LeakingThis")
        lifecycle.addObserver(
            object : LifecycleEventObserver {
                override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                    ensureViewModelStore()
                    lifecycle.removeObserver(this)
                }
            }
        )
        savedStateRegistryController.performAttach()
        enableSavedStateHandles()
        if (Build.VERSION.SDK_INT == 23) {
            @Suppress("LeakingThis") lifecycle.addObserver(ImmLeaksCleaner(this))
        }
        savedStateRegistry.registerSavedStateProvider(ACTIVITY_RESULT_TAG) {
            val outState = Bundle()
            activityResultRegistry.onSaveInstanceState(outState)
            outState
        }
        addOnContextAvailableListener {
            val savedInstanceState =
                savedStateRegistry.consumeRestoredStateForKey(ACTIVITY_RESULT_TAG)
            if (savedInstanceState != null) {
                activityResultRegistry.onRestoreInstanceState(savedInstanceState)
            }
        }
    }

    /**
     * Alternate constructor that can be used to provide a default layout that will be inflated as
     * part of `super.onCreate(savedInstanceState)`.
     *
     * This should generally be called from your constructor that takes no parameters, as is
     * required for API 27 and lower or when using the default [android.app.AppComponentFactory].
     */
    @ContentView
    public constructor(@LayoutRes contentLayoutId: Int) : this() {
        this.contentLayoutId = contentLayoutId
    }

    /**
     * Called when the activity is starting.
     *
     * If your ComponentActivity is annotated with [ContentView], this will call [setContentView]
     * for you.
     *
     * @param savedInstanceState If the activity is being re-initialized after previously being shut
     *   down then this [Bundle] contains the data it most recently supplied in
     *   [onSaveInstanceState]. ***Note: Otherwise it is null.***
     * @see onStart
     * @see onSaveInstanceState
     * @see onRestoreInstanceState
     * @see onPostCreate
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        // Restore the Saved State first so that it is available to
        // OnContextAvailableListener instances
        savedStateRegistryController.performRestore(savedInstanceState)
        contextAwareHelper.dispatchOnContextAvailable(this)
        super.onCreate(savedInstanceState)
        ReportFragment.injectIfNeededIn(this)
        if (contentLayoutId != 0) {
            setContentView(contentLayoutId)
        }
        hasPictureInPictureSystemFeature =
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    @CallSuper
    override fun onSaveInstanceState(outState: Bundle) {
        if (lifecycle is LifecycleRegistry) {
            (lifecycle as LifecycleRegistry).currentState = Lifecycle.State.CREATED
        }
        super.onSaveInstanceState(outState)
        savedStateRegistryController.performSave(outState)
    }

    /**
     * Retain all appropriate non-config state. You can NOT override this yourself! Use a
     * [androidx.lifecycle.ViewModel] if you want to retain your own non config state.
     */
    @Suppress("deprecation")
    final override fun onRetainNonConfigurationInstance(): Any? {
        // Maintain backward compatibility.
        val custom = onRetainCustomNonConfigurationInstance()
        var viewModelStore = _viewModelStore
        if (viewModelStore == null) {
            // No one called getViewModelStore(), so see if there was an existing
            // ViewModelStore from our last NonConfigurationInstance
            val nc = lastNonConfigurationInstance as NonConfigurationInstances?
            if (nc != null) {
                viewModelStore = nc.viewModelStore
            }
        }
        if (viewModelStore == null && custom == null) {
            return null
        }
        val nci = NonConfigurationInstances()
        nci.custom = custom
        nci.viewModelStore = viewModelStore
        return nci
    }

    /**
     * Use this instead of [onRetainNonConfigurationInstance]. Retrieve later with
     * [lastCustomNonConfigurationInstance].
     */
    @Deprecated("Use a {@link androidx.lifecycle.ViewModel} to store non config state.")
    public open fun onRetainCustomNonConfigurationInstance(): Any? {
        return null
    }

    @get:Deprecated("Use a {@link androidx.lifecycle.ViewModel} to store non config state.")
    public open val lastCustomNonConfigurationInstance: Any?
        /** Return the value previously returned from [onRetainCustomNonConfigurationInstance]. */
        get() {
            val nc = lastNonConfigurationInstance as NonConfigurationInstances?
            return nc?.custom
        }

    override fun setContentView(@LayoutRes layoutResID: Int) {
        initializeViewTreeOwners()
        reportFullyDrawnExecutor.viewCreated(window.decorView)
        super.setContentView(layoutResID)
    }

    override fun setContentView(view: View?) {
        initializeViewTreeOwners()
        reportFullyDrawnExecutor.viewCreated(window.decorView)
        super.setContentView(view)
    }

    override fun setContentView(view: View?, params: ViewGroup.LayoutParams?) {
        initializeViewTreeOwners()
        reportFullyDrawnExecutor.viewCreated(window.decorView)
        super.setContentView(view, params)
    }

    override fun addContentView(view: View?, params: ViewGroup.LayoutParams?) {
        initializeViewTreeOwners()
        reportFullyDrawnExecutor.viewCreated(window.decorView)
        super.addContentView(view, params)
    }

    /**
     * Sets the view tree owners before setting the content view so that the inflation process and
     * attach listeners will see them already present.
     */
    @CallSuper
    public open fun initializeViewTreeOwners() {
        window.decorView.setViewTreeLifecycleOwner(this)
        window.decorView.setViewTreeViewModelStoreOwner(this)
        window.decorView.setViewTreeSavedStateRegistryOwner(this)
        window.decorView.setViewTreeOnBackPressedDispatcherOwner(this)
        window.decorView.setViewTreeFullyDrawnReporterOwner(this)
        window.decorView.setViewTreeNavigationEventDispatcherOwner(this)
    }

    override fun peekAvailableContext(): Context? {
        return contextAwareHelper.peekAvailableContext()
    }

    /**
     * Add a new [OnContextAvailableListener] for receiving a callback for when this class is
     * associated with a [android.content.Context].
     *
     * Listeners are triggered in the order they are added when added before the
     * [android.content.Context] is available. Listeners added after the context has been made
     * available will have the [android.content.Context] synchronously delivered to them as part of
     * this call.
     *
     * Any listener added here will receive a callback as part of `super.onCreate()`, but
     * importantly **before** any other logic is done (including calling through to the framework
     * [Activity.onCreate]) with the exception of restoring the state of the [savedStateRegistry]
     * for use in your listener.
     *
     * @param listener The listener that should be added.
     * @see removeOnContextAvailableListener
     */
    final override fun addOnContextAvailableListener(listener: OnContextAvailableListener) {
        contextAwareHelper.addOnContextAvailableListener(listener)
    }

    final override fun removeOnContextAvailableListener(listener: OnContextAvailableListener) {
        contextAwareHelper.removeOnContextAvailableListener(listener)
    }

    override fun onPreparePanel(featureId: Int, view: View?, menu: Menu): Boolean {
        if (featureId == Window.FEATURE_OPTIONS_PANEL) {
            super.onPreparePanel(featureId, view, menu)
            menuHostHelper.onPrepareMenu(menu)
        }
        return true
    }

    override fun onCreatePanelMenu(featureId: Int, menu: Menu): Boolean {
        if (featureId == Window.FEATURE_OPTIONS_PANEL) {
            super.onCreatePanelMenu(featureId, menu)
            menuHostHelper.onCreateMenu(menu, menuInflater)
        }
        return true
    }

    override fun onMenuItemSelected(featureId: Int, item: MenuItem): Boolean {
        if (super.onMenuItemSelected(featureId, item)) {
            return true
        }
        return if (featureId == Window.FEATURE_OPTIONS_PANEL) {
            menuHostHelper.onMenuItemSelected(item)
        } else false
    }

    override fun onPanelClosed(featureId: Int, menu: Menu) {
        menuHostHelper.onMenuClosed(menu)
        super.onPanelClosed(featureId, menu)
    }

    override fun addMenuProvider(provider: MenuProvider) {
        menuHostHelper.addMenuProvider(provider)
    }

    override fun addMenuProvider(provider: MenuProvider, owner: LifecycleOwner) {
        menuHostHelper.addMenuProvider(provider, owner)
    }

    @SuppressLint("LambdaLast")
    override fun addMenuProvider(
        provider: MenuProvider,
        owner: LifecycleOwner,
        state: Lifecycle.State,
    ) {
        menuHostHelper.addMenuProvider(provider, owner, state)
    }

    override fun removeMenuProvider(provider: MenuProvider) {
        menuHostHelper.removeMenuProvider(provider)
    }

    override fun invalidateMenu() {
        invalidateOptionsMenu()
    }

    /**
     * The [Lifecycle] of this owner.
     *
     * Overriding this method is no longer supported and this method will be made `final` in a
     * future version of ComponentActivity. If you do override this method, you *must*:
     * 1. Return an instance of [LifecycleRegistry]
     * 1. Lazily initialize your LifecycleRegistry object when this is first called.
     *
     * Note that this method will be called in the super classes' constructor, before any field
     * initialization or object state creation is complete.
     */
    override val lifecycle: Lifecycle
        get() = super.lifecycle

    override val viewModelStore: ViewModelStore
        /**
         * Returns the [ViewModelStore] associated with this activity
         *
         * Overriding this method is no longer supported and this method will be made `final` in a
         * future version of ComponentActivity.
         *
         * @return a [ViewModelStore]
         * @throws IllegalStateException if called before the Activity is attached to the
         *   Application instance i.e., before onCreate()
         */
        get() {
            checkNotNull(application) {
                ("Your activity is not yet attached to the " +
                    "Application instance. You can't request ViewModel before onCreate call.")
            }
            ensureViewModelStore()
            return _viewModelStore!!
        }

    private fun ensureViewModelStore() {
        if (_viewModelStore == null) {
            val nc = lastNonConfigurationInstance as NonConfigurationInstances?
            if (nc != null) {
                // Restore the ViewModelStore from NonConfigurationInstances
                _viewModelStore = nc.viewModelStore
            }
            if (_viewModelStore == null) {
                _viewModelStore = ViewModelStore()
            }
        }
    }

    /**
     * The default arguments [Bundle] to pass to [DEFAULT_ARGS_KEY] in
     * [defaultViewModelCreationExtras].
     *
     * For exported activities (activities that can be launched by external applications), this
     * returns `null` by default to prevent untrusted intent extras from populating
     * [androidx.lifecycle.ViewModel] saved state. For non-exported activities, this returns
     * `intent?.extras`.
     *
     * Override this property to explicitly pass or validate intent extras for
     * [androidx.lifecycle.ViewModel]s created by this Activity.
     */
    public open val defaultViewModelArgs: Bundle?
        @Suppress("NullableCollection") /* align with Intent.extras */
        get() =
            if (
                @OptIn(ExperimentalActivityApi::class) @Suppress("DEPRECATION")
                !ActivityFlags.isUntrustedActivityDefaultViewModelArgsEnabled && isExported
            )
                null
            else intent?.extras

    override val defaultViewModelProviderFactory: ViewModelProvider.Factory by lazy {
        SavedStateViewModelFactory(application, this, defaultViewModelArgs)
    }

    @get:CallSuper
    override val defaultViewModelCreationExtras: CreationExtras
        /**
         * The default [CreationExtras] to pass into [ViewModelProvider.Factory.create] when no
         * overriding [CreationExtras] are provided.
         *
         * The extras of [getIntent] when this is first called will be used as the defaults to any
         * [androidx.lifecycle.SavedStateHandle] passed to a view model created using this extra.
         */
        get() {
            val extras = MutableCreationExtras()
            if (application != null) {
                extras[APPLICATION_KEY] = application
            }
            extras[SAVED_STATE_REGISTRY_OWNER_KEY] = this
            extras[VIEW_MODEL_STORE_OWNER_KEY] = this
            val intentExtras = defaultViewModelArgs
            if (intentExtras != null) {
                extras[DEFAULT_ARGS_KEY] = intentExtras
            }
            return extras
        }

    /**
     * Called when the activity has detected the user's press of the back key. The
     * [onBackPressedDispatcher] will be given a chance to handle the back button before the default
     * behavior of [Activity.onBackPressed] is invoked.
     *
     * @see onBackPressedDispatcher
     */
    @MainThread
    @CallSuper
    @Deprecated(
        """This method has been deprecated in favor of using the
      {@link OnBackPressedDispatcher} via {@link #getOnBackPressedDispatcher()}.
      The OnBackPressedDispatcher controls how back button events are dispatched
      to one or more {@link OnBackPressedCallback} objects."""
    )
    override fun onBackPressed() {
        onBackPressedInput.backCompleted()
    }

    /**
     * Retrieve the [OnBackPressedDispatcher] that will be triggered when [onBackPressed] is called.
     *
     * @return The [OnBackPressedDispatcher] associated with this ComponentActivity.
     */
    final override val onBackPressedDispatcher: OnBackPressedDispatcher by lazy {
        OnBackPressedDispatcher(
                fallbackOnBackPressed = {
                    // Calling onBackPressed() on an Activity with its state saved can cause an
                    // error on devices on API levels before 26. We catch that specific error
                    // and throw all others.
                    try {
                        @Suppress("DEPRECATION") super@ComponentActivity.onBackPressed()
                    } catch (e: IllegalStateException) {
                        if (e.message != "Can not perform this action after onSaveInstanceState") {
                            throw e
                        }
                    } catch (e: NullPointerException) {
                        if (
                            e.message !=
                                "Attempt to invoke virtual method 'android.os.Handler " +
                                    "android.app.FragmentHostCallback.getHandler()' on a " +
                                    "null object reference"
                        ) {
                            throw e
                        }
                    }
                }
            )
            .also { dispatcher ->
                if (Looper.myLooper() != Looper.getMainLooper()) {
                    Handler(Looper.getMainLooper()).post {
                        addObserverForNavigationEvent(dispatcher)
                    }
                } else {
                    addObserverForNavigationEvent(dispatcher)
                }
            }
    }

    /**
     * Lazily provides a [NavigationEventDispatcher] for back navigation handling, including support
     * for predictive back gestures introduced in Android 13 (API 33+).
     *
     * This dispatcher acts as the central point for back navigation events. When a navigation event
     * occurs (e.g., a back gesture), it safely invokes [ComponentActivity.onBackPressed].
     *
     * ### Not stable for override
     *
     * **This property is not intended for override.** It is technically `open` for binary
     * compatibility with previous versions, but overriding this property is unsupported.
     */
    override val navigationEventDispatcher: NavigationEventDispatcher
        get() = onBackPressedDispatcher.asNavigationEventDispatcher()

    private fun addObserverForNavigationEvent(dispatcher: OnBackPressedDispatcher) {
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_CREATE) {
                    dispatcher.asNavigationEventDispatcher().addInput(ComponentActivityInput())
                    if (Build.VERSION.SDK_INT >= 33) {
                        dispatcher.setOnBackInvokedDispatcher(onBackInvokedDispatcher)
                    }
                }
            }
        )
    }

    private inner class ComponentActivityInput : NavigationEventInput() {

        // TODO(b/597873461): Remove @OptIn once navigationevent 1.3.0 is released.
        @OptIn(ExperimentalNavigationEventApi::class)
        override fun onHistoryChanged(history: NavigationEventHistory) {
            if (history.currentIndex < 0) return
            val newTitle = history.mergedHistory.getOrNull(history.currentIndex)?.title
            if (newTitle != null) {
                title = newTitle
            }
        }
    }

    final override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    @Deprecated(
        """This method has been deprecated in favor of using the Activity Result API
      which brings increased type safety via an {@link ActivityResultContract} and the prebuilt
      contracts for common intents available in
      {@link androidx.activity.result.contract.ActivityResultContracts}, provides hooks for
      testing, and allow receiving results in separate, testable classes independent from your
      activity. Use
      {@link #registerForActivityResult(ActivityResultContract, ActivityResultCallback)}
      passing in a {@link StartActivityForResult} object for the {@link ActivityResultContract}."""
    )
    override fun startActivityForResult(intent: Intent, requestCode: Int) {
        super.startActivityForResult(intent, requestCode)
    }

    @Deprecated(
        """This method has been deprecated in favor of using the Activity Result API
      which brings increased type safety via an {@link ActivityResultContract} and the prebuilt
      contracts for common intents available in
      {@link androidx.activity.result.contract.ActivityResultContracts}, provides hooks for
      testing, and allow receiving results in separate, testable classes independent from your
      activity. Use
      {@link #registerForActivityResult(ActivityResultContract, ActivityResultCallback)}
      passing in a {@link StartActivityForResult} object for the {@link ActivityResultContract}."""
    )
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        super.startActivityForResult(intent, requestCode, options)
    }

    @Deprecated(
        """This method has been deprecated in favor of using the Activity Result API
      which brings increased type safety via an {@link ActivityResultContract} and the prebuilt
      contracts for common intents available in
      {@link androidx.activity.result.contract.ActivityResultContracts}, provides hooks for
      testing, and allow receiving results in separate, testable classes independent from your
      activity. Use
      {@link #registerForActivityResult(ActivityResultContract, ActivityResultCallback)}
      passing in a {@link StartIntentSenderForResult} object for the
      {@link ActivityResultContract}."""
    )
    @Throws(SendIntentException::class)
    override fun startIntentSenderForResult(
        intent: IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
    ) {
        super.startIntentSenderForResult(
            intent,
            requestCode,
            fillInIntent,
            flagsMask,
            flagsValues,
            extraFlags,
        )
    }

    @Deprecated(
        """This method has been deprecated in favor of using the Activity Result API
      which brings increased type safety via an {@link ActivityResultContract} and the prebuilt
      contracts for common intents available in
      {@link androidx.activity.result.contract.ActivityResultContracts}, provides hooks for
      testing, and allow receiving results in separate, testable classes independent from your
      activity. Use
      {@link #registerForActivityResult(ActivityResultContract, ActivityResultCallback)}
      passing in a {@link StartIntentSenderForResult} object for the
      {@link ActivityResultContract}."""
    )
    @Throws(SendIntentException::class)
    override fun startIntentSenderForResult(
        intent: IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?,
    ) {
        super.startIntentSenderForResult(
            intent,
            requestCode,
            fillInIntent,
            flagsMask,
            flagsValues,
            extraFlags,
            options,
        )
    }

    @CallSuper
    @Deprecated(
        """This method has been deprecated in favor of using the Activity Result API
      which brings increased type safety via an {@link ActivityResultContract} and the prebuilt
      contracts for common intents available in
      {@link androidx.activity.result.contract.ActivityResultContracts}, provides hooks for
      testing, and allow receiving results in separate, testable classes independent from your
      activity. Use
      {@link #registerForActivityResult(ActivityResultContract, ActivityResultCallback)}
      with the appropriate {@link ActivityResultContract} and handling the result in the
      {@link ActivityResultCallback#onActivityResult(Object) callback}."""
    )
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!activityResultRegistry.dispatchResult(requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    @CallSuper
    @Deprecated(
        """This method has been deprecated in favor of using the Activity Result API
      which brings increased type safety via an {@link ActivityResultContract} and the prebuilt
      contracts for common intents available in
      {@link androidx.activity.result.contract.ActivityResultContracts}, provides hooks for
      testing, and allow receiving results in separate, testable classes independent from your
      activity. Use
      {@link #registerForActivityResult(ActivityResultContract, ActivityResultCallback)} passing
      in a {@link RequestMultiplePermissions} object for the {@link ActivityResultContract} and
      handling the result in the {@link ActivityResultCallback#onActivityResult(Object) callback}."""
    )
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        if (
            !activityResultRegistry.dispatchResult(
                requestCode,
                RESULT_OK,
                Intent()
                    .putExtra(EXTRA_PERMISSIONS, permissions)
                    .putExtra(EXTRA_PERMISSION_GRANT_RESULTS, grantResults),
            )
        ) {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        }
    }

    final override fun <I, O> registerForActivityResult(
        contract: ActivityResultContract<I, O>,
        registry: ActivityResultRegistry,
        callback: ActivityResultCallback<O>,
    ): ActivityResultLauncher<I> {
        return registry.register(
            "activity_rq#" + nextLocalRequestCode.getAndIncrement(),
            this,
            contract,
            callback,
        )
    }

    final override fun <I, O> registerForActivityResult(
        contract: ActivityResultContract<I, O>,
        callback: ActivityResultCallback<O>,
    ): ActivityResultLauncher<I> {
        return registerForActivityResult(contract, activityResultRegistry, callback)
    }

    /**
     * Called by the system when the device configuration changes while your activity is running.
     * Note that this will only be called if you have selected configurations you would like to
     * handle with the [android.R.attr.configChanges] attribute in your manifest. If any
     * configuration change occurs that is not selected to be reported by that attribute, then
     * instead of reporting it the system will stop and restart the activity (to have it launched
     * with the new configuration). The only exception is if a size-based configuration is not large
     * enough to be considered significant, in which case the system will not recreate the activity
     * and will instead call this method. For details on this see the documentation on
     * [size-based config change](https://developer.android.com/guide/topics/resources/runtime-changes).
     *
     * At the time that this function has been called, your [android.content.res.Resources] object
     * will have been updated to return resource values matching the new configuration.
     *
     * Dispatches this call to all listeners added via [addOnConfigurationChangedListener].
     *
     * @param newConfig The new device configuration.
     */
    @CallSuper
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        for (listener in onConfigurationChangedListeners) {
            listener.accept(newConfig)
        }
    }

    final override fun addOnConfigurationChangedListener(listener: Consumer<Configuration>) {
        onConfigurationChangedListeners.add(listener)
    }

    final override fun removeOnConfigurationChangedListener(listener: Consumer<Configuration>) {
        onConfigurationChangedListeners.remove(listener)
    }

    /**
     * Called when the operating system has determined that it is a good time for a process to trim
     * unneeded memory from its process.
     *
     * You should never compare to exact values of the level, since new intermediate values may be
     * added -- you will typically want to compare if the value is greater or equal to a level you
     * are interested in.
     *
     * To retrieve the processes current trim level at any point, you can use
     * [android.app.ActivityManager.getMyMemoryState].
     *
     * Dispatches this call to all listeners added via [addOnTrimMemoryListener].
     *
     * @param level The context of the trim, giving a hint of the amount of trimming the application
     *   may like to perform.
     */
    @CallSuper
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        for (listener in onTrimMemoryListeners) {
            listener.accept(level)
        }
    }

    final override fun addOnTrimMemoryListener(listener: Consumer<Int>) {
        onTrimMemoryListeners.add(listener)
    }

    final override fun removeOnTrimMemoryListener(listener: Consumer<Int>) {
        onTrimMemoryListeners.remove(listener)
    }

    /**
     * This is called for activities that set launchMode to "singleTop" in their package, or if a
     * client used the [Intent.FLAG_ACTIVITY_SINGLE_TOP] flag when calling [startActivity]. In
     * either case, when the activity is re-launched while at the top of the activity stack instead
     * of a new instance of the activity being started, [onNewIntent] will be called on the existing
     * instance with the Intent that was used to re-launch it.
     *
     * An activity can never receive a new intent in the resumed state. You can count on [onResume]
     * being called after this method, though not necessarily immediately after the completion of
     * this callback. If the activity was resumed, it will be paused and new intent will be
     * delivered, followed by [onResume]. If the activity wasn't in the resumed state, then new
     * intent can be delivered immediately, with [onResume] called sometime later when activity
     * becomes active again.
     *
     * Note that [getIntent] still returns the original Intent. You can use [setIntent] to update it
     * to this new Intent.
     *
     * Dispatches this call to all listeners added via [addOnNewIntentListener].
     *
     * @param intent The new intent that was used to start the activity
     * @see getIntent
     * @see setIntent
     * @see onResume
     */
    @CallSuper
    override fun onNewIntent(@Suppress("InvalidNullabilityOverride") intent: Intent) {
        super.onNewIntent(intent)
        for (listener in onNewIntentListeners) {
            listener.accept(intent)
        }
    }

    final override fun addOnNewIntentListener(listener: Consumer<Intent>) {
        onNewIntentListeners.add(listener)
    }

    final override fun removeOnNewIntentListener(listener: Consumer<Intent>) {
        onNewIntentListeners.remove(listener)
    }

    /**
     * Called by the system when the activity changes from fullscreen mode to multi-window mode and
     * visa-versa.
     *
     * Dispatches this call to all listeners added via [addOnMultiWindowModeChangedListener].
     *
     * @param isInMultiWindowMode True if the activity is in multi-window mode.
     * @see android.R.attr.resizeableActivity
     * @deprecated Use [onMultiWindowModeChanged] instead.
     */
    @Deprecated("Deprecated in android.app.Activity")
    @CallSuper
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        // We specifically do not call super.onMultiWindowModeChanged() to avoid
        // crashing when this method is manually called prior to API 24 (which is
        // when this method was added to the framework)
        if (dispatchingOnMultiWindowModeChanged) {
            return
        }
        for (listener in onMultiWindowModeChangedListeners) {
            listener.accept(MultiWindowModeChangedInfo(isInMultiWindowMode))
        }
    }

    /**
     * Called by the system when the activity changes from fullscreen mode to multi-window mode and
     * visa-versa. This method provides the same configuration that will be sent in the following
     * [onConfigurationChanged] call after the activity enters this mode.
     *
     * Dispatches this call to all listeners added via [addOnMultiWindowModeChangedListener].
     *
     * @param isInMultiWindowMode True if the activity is in multi-window mode.
     * @param newConfig The new configuration of the activity with the state [isInMultiWindowMode].
     * @see android.R.attr.resizeableActivity
     */
    @RequiresApi(api = Build.VERSION_CODES.O)
    @CallSuper
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        dispatchingOnMultiWindowModeChanged = true
        try {
            // We can unconditionally call super.onMultiWindowModeChanged() here because this
            // function is marked with RequiresApi, meaning we are always on an API level
            // where this call is valid.
            super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        } finally {
            dispatchingOnMultiWindowModeChanged = false
        }
        for (listener in onMultiWindowModeChangedListeners) {
            listener.accept(MultiWindowModeChangedInfo(isInMultiWindowMode, newConfig))
        }
    }

    final override fun addOnMultiWindowModeChangedListener(
        listener: Consumer<MultiWindowModeChangedInfo>
    ) {
        onMultiWindowModeChangedListeners.add(listener)
    }

    final override fun removeOnMultiWindowModeChangedListener(
        listener: Consumer<MultiWindowModeChangedInfo>
    ) {
        onMultiWindowModeChangedListeners.remove(listener)
    }

    /**
     * Called by the system when the activity changes to and from picture-in-picture mode.
     *
     * Dispatches this call to all listeners added via [addOnPictureInPictureModeChangedListener].
     *
     * @param isInPictureInPictureMode True if the activity is in picture-in-picture mode.
     * @see android.R.attr.supportsPictureInPicture
     * @deprecated Use [onPictureInPictureModeChanged] instead.
     */
    @Deprecated("Deprecated in android.app.Activity")
    @CallSuper
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        // We specifically do not call super.onPictureInPictureModeChanged() to avoid
        // crashing when this method is manually called prior to API 24 (which is
        // when this method was added to the framework)
        if (dispatchingOnPictureInPictureModeChanged) {
            return
        }
        for (listener in onPictureInPictureModeChangedListeners) {
            listener.accept(PictureInPictureModeChangedInfo(isInPictureInPictureMode))
        }
    }

    /**
     * Called by the system when the activity changes to and from picture-in-picture mode. This
     * method provides the same configuration that will be sent in the following
     * [onConfigurationChanged] call after the activity enters this mode.
     *
     * Dispatches this call to all listeners added via [addOnPictureInPictureModeChangedListener].
     *
     * @param isInPictureInPictureMode True if the activity is in picture-in-picture mode.
     * @param newConfig The new configuration of the activity with the state
     *   [isInPictureInPictureMode].
     * @see android.R.attr.supportsPictureInPicture
     */
    @RequiresApi(api = Build.VERSION_CODES.O)
    @CallSuper
    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        dispatchingOnPictureInPictureModeChanged = true
        try {
            // We can unconditionally call super.onPictureInPictureModeChanged() here because
            // this function is marked with RequiresApi, meaning we are always on an API level
            // where this call is valid.
            super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        } finally {
            dispatchingOnPictureInPictureModeChanged = false
        }
        for (listener in onPictureInPictureModeChangedListeners) {
            listener.accept(PictureInPictureModeChangedInfo(isInPictureInPictureMode, newConfig))
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.S)
    @CallSuper
    override fun onPictureInPictureUiStateChanged(pipState: PictureInPictureUiState) {
        super.onPictureInPictureUiStateChanged(pipState)
        val pipStateCompat = PictureInPictureUiStateCompat.fromPictureInPictureUiState(pipState)
        for (listener in onPictureInPictureUiStateChangedListeners) {
            listener.accept(pipStateCompat)
        }
    }

    final override fun addOnPictureInPictureModeChangedListener(
        listener: Consumer<PictureInPictureModeChangedInfo>
    ) {
        onPictureInPictureModeChangedListeners.add(listener)
    }

    final override fun removeOnPictureInPictureModeChangedListener(
        listener: Consumer<PictureInPictureModeChangedInfo>
    ) {
        onPictureInPictureModeChangedListeners.remove(listener)
    }

    final override fun addOnPictureInPictureUiStateChangedListener(
        listener: Consumer<PictureInPictureUiStateCompat>
    ) {
        onPictureInPictureUiStateChangedListeners.add(listener)
    }

    final override fun removeOnPictureInPictureUiStateChangedListener(
        listener: Consumer<PictureInPictureUiStateCompat>
    ) {
        onPictureInPictureUiStateChangedListeners.remove(listener)
    }

    final override fun enterPictureInPictureMode(params: PictureInPictureParamsCompat) {
        if (hasPictureInPictureSystemFeature && params.isEnabled) {
            if (Build.VERSION.SDK_INT >= 26) {
                enterPictureInPictureMode(params.toPictureInPictureParams())
            } else if (Build.VERSION.SDK_INT >= 24) {
                @Suppress("deprecation") enterPictureInPictureMode()
            }
        }
    }

    final override fun setPictureInPictureParams(params: PictureInPictureParamsCompat) {
        if (hasPictureInPictureSystemFeature && Build.VERSION.SDK_INT >= 26) {
            setPictureInPictureParams(params.toPictureInPictureParams())
        }
    }

    /**
     * Called as part of the activity lifecycle when an activity is about to go into the background
     * as the result of user choice. For example, when the user presses the Home key,
     * [onUserLeaveHint] will be called, but when an incoming phone call causes the in-call Activity
     * to be automatically brought to the foreground, [onUserLeaveHint] will not be called on the
     * activity being interrupted. In cases when it is invoked, this method is called right before
     * the activity's [onPause] callback.
     *
     * This callback and [onUserInteraction] are intended to help activities manage status bar
     * notifications intelligently; specifically, for helping activities determine the proper time
     * to cancel a notification.
     *
     * Dispatches this call to all listeners added via [addOnUserLeaveHintListener].
     *
     * @see onUserInteraction
     * @see Intent.FLAG_ACTIVITY_NO_USER_ACTION
     */
    @CallSuper
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        for (listener in onUserLeaveHintListeners) {
            listener.run()
        }
    }

    final override fun addOnUserLeaveHintListener(listener: Runnable) {
        onUserLeaveHintListeners.add(listener)
    }

    final override fun removeOnUserLeaveHintListener(listener: Runnable) {
        onUserLeaveHintListeners.remove(listener)
    }

    override fun reportFullyDrawn() {
        try {
            if (Trace.isEnabled()) {
                Trace.beginSection("reportFullyDrawn() for ComponentActivity")
            }
            try {
                reportActivityFullyDrawn()
            } catch (_: SecurityException) {
                // Some devices intermittently throw a SecurityException from
                // IActivityManager.reportActivityFullyDrawn(). Ignore it so reporting completion
                // does not crash the app, and still update FullyDrawnReporter below.
            }
            fullyDrawnReporter.fullyDrawnReported()
        } finally {
            Trace.endSection()
        }
    }

    @VisibleForTesting
    internal open fun reportActivityFullyDrawn() {
        super.reportFullyDrawn()
    }

    private fun createFullyDrawnExecutor(): ReportFullyDrawnExecutor =
        ReportFullyDrawnExecutorImpl()

    private interface ReportFullyDrawnExecutor : Executor {
        fun viewCreated(view: View)

        fun activityDestroyed()
    }

    private inner class ReportFullyDrawnExecutorImpl :
        ReportFullyDrawnExecutor, OnDrawListener, Runnable {
        val endWatchTimeMillis = SystemClock.uptimeMillis() + 10000
        var currentRunnable: Runnable? = null
        var onDrawScheduled = false

        override fun viewCreated(view: View) {
            if (!onDrawScheduled) {
                onDrawScheduled = true
                view.viewTreeObserver.addOnDrawListener(this)
            }
        }

        override fun activityDestroyed() {
            window.decorView.removeCallbacks(this)
            window.decorView.viewTreeObserver.removeOnDrawListener(this)
        }

        /**
         * Called when we want to execute runnable that might call
         * [ComponentActivity.reportFullyDrawn].
         *
         * @param runnable The call to potentially execute reportFullyDrawn().
         */
        override fun execute(runnable: Runnable) {
            currentRunnable = runnable
            val decorView = window.decorView
            if (onDrawScheduled) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    decorView.invalidate()
                } else {
                    decorView.postInvalidate()
                }
            } else {
                // We've already gotten past the 10-second timeout and dropped the
                // OnPreDrawListener, so we just run on the next frame.
                decorView.postOnAnimation {
                    if (currentRunnable != null) {
                        currentRunnable!!.run()
                        currentRunnable = null
                    }
                }
            }
        }

        override fun onDraw() {
            val runnable = currentRunnable
            if (runnable != null) {
                runnable.run()
                currentRunnable = null
                if (fullyDrawnReporter.isFullyDrawnReported) {
                    onDrawScheduled = false
                    window.decorView.post(this) // remove the listener
                }
            } else if (SystemClock.uptimeMillis() > endWatchTimeMillis) {
                // We've gone 10 seconds without calling reportFullyDrawn().
                // We'll just stop doing this check to avoid unnecessary overhead.
                onDrawScheduled = false
                window.decorView.post(this) // remove the listener
            }
        }

        /**
         * Called when we want to remove the OnDrawListener. OnDrawListener can't be removed from
         * within the onDraw() method.
         */
        override fun run() {
            window.decorView.viewTreeObserver.removeOnDrawListener(this)
        }
    }

    private companion object {
        private const val ACTIVITY_RESULT_TAG = "android:support:activity-result"
    }
}
