/*
 * Copyright (C) 2017 The Android Open Source Project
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
package androidx.work.impl.constraints

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.annotation.GuardedBy
import androidx.annotation.RequiresApi
import androidx.work.Constraints
import androidx.work.Logger
import androidx.work.NetworkType
import androidx.work.StopReason
import androidx.work.WorkInfo.Companion.STOP_REASON_CONSTRAINT_CONNECTIVITY
import androidx.work.impl.constraints.ConstraintsState.ConstraintsMet
import androidx.work.impl.constraints.ConstraintsState.ConstraintsNotMet
import androidx.work.impl.constraints.controllers.BatteryChargingController
import androidx.work.impl.constraints.controllers.BatteryNotLowController
import androidx.work.impl.constraints.controllers.ConstraintController
import androidx.work.impl.constraints.controllers.NetworkConnectedControllerPre28
import androidx.work.impl.constraints.controllers.NetworkMeteredControllerPre28
import androidx.work.impl.constraints.controllers.NetworkNotRoamingControllerPre28
import androidx.work.impl.constraints.controllers.NetworkUnmeteredControllerPre28
import androidx.work.impl.constraints.controllers.StorageNotLowController
import androidx.work.impl.constraints.trackers.Trackers
import androidx.work.impl.model.WorkSpec
import androidx.work.impl.utils.toNetworkRequest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private typealias OnConstraintState = (ConstraintsState) -> Unit

public sealed class ConstraintsState {
    public object ConstraintsMet : ConstraintsState()

    public data class ConstraintsNotMet(@StopReason val reason: Int) : ConstraintsState()
}

public fun WorkConstraintsTracker.listen(
    spec: WorkSpec,
    dispatcher: CoroutineDispatcher,
    listener: OnConstraintsStateChangedListener,
): Job {
    return CoroutineScope(dispatcher).launch {
        track(spec).collect { listener.onConstraintsStateChanged(spec, it) }
    }
}

public fun interface OnConstraintsStateChangedListener {
    public fun onConstraintsStateChanged(workSpec: WorkSpec, state: ConstraintsState)
}

public class WorkConstraintsTracker(private val controllers: List<ConstraintController>) {
    /** @param trackers Constraints trackers */
    public constructor(trackers: Trackers) : this(createControllers(trackers))

    public fun track(spec: WorkSpec): Flow<ConstraintsState> {
        val flows = controllers.filter { it.hasConstraint(spec) }.map { it.track(spec.constraints) }
        return combine(flows) { states ->
                states.firstOrNull { it != ConstraintsMet } ?: ConstraintsMet
            }
            .distinctUntilChanged()
    }

    public fun areAllConstraintsMet(workSpec: WorkSpec): Boolean {
        val controllers = controllers.filter { it.isCurrentlyConstrained(workSpec) }

        if (controllers.isNotEmpty()) {
            Logger.get()
                .debug(
                    TAG,
                    "Work ${workSpec.id} constrained by " +
                        controllers.joinToString { it.javaClass.simpleName },
                )
        }
        return controllers.isEmpty()
    }
}

private fun createControllers(trackers: Trackers): List<ConstraintController> {
    val controllers: MutableList<ConstraintController> =
        mutableListOf(
            BatteryChargingController(trackers.batteryChargingTracker),
            BatteryNotLowController(trackers.batteryNotLowTracker),
            StorageNotLowController(trackers.storageNotLowTracker),
        )
    if (Build.VERSION.SDK_INT >= 28) {
        controllers.add(NetworkRequestConstraintController(trackers.context))
    } else {
        controllers.addAll(
            listOf(
                NetworkConnectedControllerPre28(trackers.networkStateTracker!!),
                NetworkUnmeteredControllerPre28(trackers.networkStateTracker),
                NetworkNotRoamingControllerPre28(trackers.networkStateTracker),
                NetworkMeteredControllerPre28(trackers.networkStateTracker),
            )
        )
    }
    return controllers
}

private val TAG = Logger.tagWithPrefix("WorkConstraintsTracker")

@RequiresApi(28)
public fun NetworkRequestConstraintController(
    context: Context
): NetworkRequestConstraintController {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    return NetworkRequestConstraintController(manager)
}

private const val DefaultNetworkRequestTimeoutMs = 1000L

// Due to foreground workers constraint tracking we can't simply rely on JobScheduler to kick off
// workers. For APIs 28 and 29 the tracker is not shared because we rely on registerNetworkCallback
// with specific a NetworkRequest to get a signal that required Network is available. However, for
// APIs 30+ we rely on registerDefaultNetwork with a single shared tracker and check if network
// satisfies requirement via request.canBeSatisfiedBy(). Using a shared network callback avoids the
// TooManyRequestsException error that can occur when too many callbacks are registered
// (b/231499040).
@RequiresApi(28)
public class NetworkRequestConstraintController(
    private val connManager: ConnectivityManager,
    private val timeoutMs: Long = DefaultNetworkRequestTimeoutMs,
) : ConstraintController {
    override fun track(constraints: Constraints): Flow<ConstraintsState> = callbackFlow {
        val networkRequest =
            constraints.requiredNetworkRequest ?: constraints.requiredNetworkType.toNetworkRequest()
        if (networkRequest == null) {
            channel.close()
            return@callbackFlow
        }
        // we don't want immediately send ConstraintsNotMet, because it will immediately
        // stop the work in case foreground worker, even though network could be present
        // However, we need to send it eventually, because otherwise we won't stop foreground
        // worker at all, if there is no available network.
        val timeoutJob = launch {
            delay(timeoutMs)
            Logger.get()
                .debug(
                    TAG,
                    "NetworkRequestConstraintController didn't receive " +
                        "neither onCapabilitiesChanged/onLost callback, sending " +
                        "`ConstraintsNotMet` after $timeoutMs ms",
                )
            trySend(ConstraintsNotMet(STOP_REASON_CONSTRAINT_CONNECTIVITY))
        }

        val onConstraintState: (ConstraintsState) -> Unit = {
            timeoutJob.cancel()
            trySend(it)
        }
        val tryUnregister =
            if (Build.VERSION.SDK_INT >= 30) {
                SharedNetworkCallback.addCallback(
                    connManager = connManager,
                    networkRequest = networkRequest,
                    onConstraintState = onConstraintState,
                )
            } else {
                IndividualNetworkCallback.addCallback(
                    connManager = connManager,
                    networkRequest = networkRequest,
                    onConstraintState = onConstraintState,
                )
            }
        awaitClose { tryUnregister() }
    }

    override fun hasConstraint(workSpec: WorkSpec): Boolean =
        workSpec.constraints.requiredNetworkRequest != null ||
            workSpec.constraints.requiredNetworkType != NetworkType.NOT_REQUIRED

    override fun isCurrentlyConstrained(workSpec: WorkSpec): Boolean {
        // It happens because ConstraintTrackingWorker can still run on API level 28
        // after OS upgrade, because we're wrapping workers as ConstraintTrackingWorker at
        // the enqueue time instead of execution time.
        // However, ConstraintTrackingWorker won't have requiredNetworkRequest set
        // because they were enqueued on APIs 23..25, in this case we don't throw.
        if (!hasConstraint(workSpec)) return false
        throw IllegalStateException(
            "isCurrentlyConstrained() must never be called on" +
                "NetworkRequestConstraintController. isCurrentlyConstrained() is called only " +
                "on older platforms where NetworkRequest isn't supported"
        )
    }
}

/**
 * Registers a network callback via [register], catching [SecurityException] and the hidden
 * `ConnectivityManager.TooManyRequestsException` and notifying [onConstraintState] with
 * [ConstraintsNotMet].
 *
 * @return `true` if registration succeeded, `false` otherwise.
 */
private inline fun guardNetworkCallbackRegistration(
    onConstraintState: OnConstraintState,
    register: () -> Unit,
): Boolean {
    return try {
        register()
        true
    } catch (ex: SecurityException) {
        Logger.get().error(TAG, "NetworkRequestConstraintController couldn't register callback", ex)
        onConstraintState(ConstraintsNotMet(STOP_REASON_CONSTRAINT_CONNECTIVITY))
        false
    } catch (ex: RuntimeException) {
        // Catch TooManyRequestsException since there is an app limit of 100 registered
        // callbacks. Since the limit is shared with other libraries and app code, we try to
        // avoid crashing. The constraint will timeout and the work won't be done
        // opportunistically but will eventually execute through its Job.
        if (ex.javaClass.name.endsWith("TooManyRequestsException")) {
            Logger.get()
                .debug(
                    TAG,
                    "NetworkRequestConstraintController couldn't register callback",
                    ex,
                )
            onConstraintState(ConstraintsNotMet(STOP_REASON_CONSTRAINT_CONNECTIVITY))
            false
        } else {
            throw ex
        }
    }
}

/**
 * A [ConnectivityManager.NetworkCallback] used to track network constraints for workers with
 * [NetworkRequest] on API 28-29.
 */
@RequiresApi(28)
private class IndividualNetworkCallback
private constructor(private val onConstraintState: OnConstraintState) :
    ConnectivityManager.NetworkCallback() {
    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        Logger.get().debug(TAG, "NetworkRequestConstraintController onCapabilitiesChanged callback")
        onConstraintState(ConstraintsMet)
    }

    override fun onLost(network: Network) {
        Logger.get().debug(TAG, "NetworkRequestConstraintController onLost callback")
        onConstraintState(ConstraintsNotMet(STOP_REASON_CONSTRAINT_CONNECTIVITY))
    }

    companion object {
        fun addCallback(
            connManager: ConnectivityManager,
            networkRequest: NetworkRequest,
            onConstraintState: OnConstraintState,
        ): () -> Unit {
            val networkCallback = IndividualNetworkCallback(onConstraintState)
            val callbackRegistered =
                guardNetworkCallbackRegistration(onConstraintState) {
                    Logger.get().debug(TAG, "NetworkRequestConstraintController register callback")
                    connManager.registerNetworkCallback(networkRequest, networkCallback)
                }
            return {
                if (callbackRegistered) {
                    Logger.get()
                        .debug(TAG, "NetworkRequestConstraintController unregister callback")
                    connManager.unregisterNetworkCallback(networkCallback)
                }
            }
        }
    }
}

/**
 * A singleton [ConnectivityManager.NetworkCallback] used to track network constraints for all
 * workers with [NetworkRequest] on API 30+. Using a shared callback avoids the app hitting the app
 * limit of registered callbacks (b/231499040).
 */
@RequiresApi(30)
private object SharedNetworkCallback : ConnectivityManager.NetworkCallback() {

    private val requestsLock = Any()
    @GuardedBy("requestsLock")
    private val requests = mutableMapOf<OnConstraintState, NetworkRequest>()
    @GuardedBy("requestsLock") var cachedCapabilities: NetworkCapabilities? = null
    @GuardedBy("requestsLock") var capabilitiesInitialized = false
    @GuardedBy("requestsLock") private var isBlocked: Boolean? = null

    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        Logger.get().debug(TAG, "NetworkRequestConstraintController onCapabilitiesChanged callback")
        synchronized(requestsLock) {
            cachedCapabilities = networkCapabilities
            capabilitiesInitialized = true
        }
        dispatchOnConstraintState()
    }

    override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
        Logger.get()
            .debug(
                TAG,
                "NetworkRequestConstraintController onBlockedStatusChanged callback " + blocked,
            )
        synchronized(requestsLock) {
            if (isBlocked == blocked) return
            isBlocked = blocked
        }
        dispatchOnConstraintState()
    }

    override fun onLost(network: Network) {
        Logger.get().debug(TAG, "NetworkRequestConstraintController onLost callback")
        synchronized(requestsLock) {
            cachedCapabilities = null
            requests.keys.forEach { it(ConstraintsNotMet(STOP_REASON_CONSTRAINT_CONNECTIVITY)) }
        }
    }

    @GuardedBy("requestsLock")
    private fun dispatchOnConstraintState() {
        val updatesToDispatch = mutableListOf<Pair<OnConstraintState, ConstraintsState>>()
        synchronized(requestsLock) {
            if (!capabilitiesInitialized || isBlocked == null) {
                // We haven't gotten a valid initial value yet for everything to be able to say
                // whether we have network or not so no-op for now.
                Logger.get()
                    .debug(
                        TAG,
                        "Not dispatching constraint state yet: " +
                            "isBlocked=$isBlocked, capabilitiesInitialized=$capabilitiesInitialized",
                    )
                return
            }
            requests.entries.forEach { (onConstraintState, request) ->
                val state =
                    if (areNetworkConstraintsSatisfied(request, cachedCapabilities)) {
                        ConstraintsMet
                    } else {
                        ConstraintsNotMet(STOP_REASON_CONSTRAINT_CONNECTIVITY)
                    }
                updatesToDispatch.add(onConstraintState to state)
            }
        }
        updatesToDispatch.forEach { (onConstraintState, state) -> onConstraintState(state) }
    }

    private fun areNetworkConstraintsSatisfied(
        request: NetworkRequest,
        capabilities: NetworkCapabilities?,
    ): Boolean {
        return !isBlocked!! && request.canBeSatisfiedBy(capabilities)
    }

    fun addCallback(
        connManager: ConnectivityManager,
        networkRequest: NetworkRequest,
        onConstraintState: OnConstraintState,
    ): () -> Unit {
        synchronized(requestsLock) {
            if (requests.isEmpty()) {
                val registered =
                    guardNetworkCallbackRegistration(onConstraintState) {
                        Logger.get()
                            .debug(
                                TAG,
                                "NetworkRequestConstraintController register shared callback",
                            )
                        connManager.registerDefaultNetworkCallback(this)
                    }
                if (!registered) return {}
            } else if (capabilitiesInitialized && isBlocked != null) {
                // onCapabilitiesChanged is only guaranteed to be called the first time we register
                // so we need to send the current constraint state immediately for the initial
                // value if we've already received it
                Logger.get()
                    .debug(TAG, "NetworkRequestConstraintController send initial capabilities")
                val currentCapabilities = cachedCapabilities
                onConstraintState(
                    if (areNetworkConstraintsSatisfied(networkRequest, currentCapabilities)) {
                        ConstraintsMet
                    } else {
                        ConstraintsNotMet(STOP_REASON_CONSTRAINT_CONNECTIVITY)
                    }
                )
            }
            requests.put(onConstraintState, networkRequest)
        }
        return {
            synchronized(requestsLock) {
                requests.remove(onConstraintState)
                if (requests.isEmpty()) {
                    Logger.get()
                        .debug(TAG, "NetworkRequestConstraintController unregister shared callback")
                    connManager.unregisterNetworkCallback(this)
                    isBlocked = null
                    cachedCapabilities = null
                    capabilitiesInitialized = false
                }
            }
        }
    }
}
