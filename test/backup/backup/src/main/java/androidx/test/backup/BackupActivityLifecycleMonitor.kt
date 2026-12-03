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

package androidx.test.backup

import android.app.Activity
import android.os.Looper
import android.util.Log
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitor
import androidx.test.runner.lifecycle.Stage
import java.lang.ref.WeakReference

/**
 * Lightweight [ActivityLifecycleMonitor] backed by [BackupRestoreTestRunner]'s `callActivityOn*`
 * overrides so `ActivityScenario` and Espresso work inside [BackupDeviceAction]s.
 */
internal class BackupActivityLifecycleMonitor(
    private val checkMainThread: () -> Unit = ::assertMainThread
) : ActivityLifecycleMonitor {

    private class ActivityStatus(val activityRef: WeakReference<Activity>, var stage: Stage)

    private val callbacks = mutableListOf<WeakReference<ActivityLifecycleCallback>>()
    private val activityStatuses = mutableListOf<ActivityStatus>()

    override fun addLifecycleCallback(callback: ActivityLifecycleCallback?) {
        requireNotNull(callback) { "callback must not be null" }
        synchronized(callbacks) {
            var present = false
            val iterator = callbacks.iterator()
            while (iterator.hasNext()) {
                val existing = iterator.next().get()
                if (existing == null) {
                    iterator.remove()
                } else if (existing === callback) {
                    present = true
                }
            }
            if (!present) {
                callbacks.add(WeakReference(callback))
            }
        }
    }

    override fun removeLifecycleCallback(callback: ActivityLifecycleCallback?) {
        requireNotNull(callback) { "callback must not be null" }
        synchronized(callbacks) {
            val iterator = callbacks.iterator()
            while (iterator.hasNext()) {
                val existing = iterator.next().get()
                if (existing == null || existing === callback) {
                    iterator.remove()
                }
            }
        }
    }

    override fun getLifecycleStageOf(activity: Activity?): Stage {
        checkMainThread()
        requireNotNull(activity) { "activity must not be null" }
        val iterator = activityStatuses.iterator()
        while (iterator.hasNext()) {
            val status = iterator.next()
            val tracked = status.activityRef.get()
            if (tracked == null) {
                iterator.remove()
            } else if (tracked === activity) {
                return status.stage
            }
        }
        throw IllegalArgumentException("The lifecycle stage of $activity is not known.")
    }

    override fun getActivitiesInStage(stage: Stage?): Collection<Activity> {
        checkMainThread()
        requireNotNull(stage) { "stage must not be null" }
        val result = mutableListOf<Activity>()
        val iterator = activityStatuses.iterator()
        while (iterator.hasNext()) {
            val status = iterator.next()
            val tracked = status.activityRef.get()
            if (tracked == null) {
                iterator.remove()
            } else if (status.stage == stage) {
                result.add(tracked)
            }
        }
        return result
    }

    /** Records [activity] entering [stage] and notifies all registered callbacks. */
    fun signalLifecycleChange(stage: Stage, activity: Activity) {
        var found = false
        val iterator = activityStatuses.iterator()
        while (iterator.hasNext()) {
            val status = iterator.next()
            val tracked = status.activityRef.get()
            if (tracked == null) {
                iterator.remove()
            } else if (tracked === activity) {
                status.stage = stage
                found = true
            }
        }
        if (!found) {
            activityStatuses.add(ActivityStatus(WeakReference(activity), stage))
        }

        val activeCallbacks =
            synchronized(callbacks) {
                buildList {
                    val cbIterator = callbacks.iterator()
                    while (cbIterator.hasNext()) {
                        val cb = cbIterator.next().get()
                        if (cb == null) {
                            cbIterator.remove()
                        } else {
                            add(cb)
                        }
                    }
                }
            }
        for (callback in activeCallbacks) {
            try {
                callback.onActivityLifecycleChanged(activity, stage)
            } catch (e: RuntimeException) {
                Log.e(
                    TAG,
                    "Lifecycle callback $callback threw for $activity in stage $stage",
                    e,
                )
            }
        }
    }

    companion object {
        private const val TAG = "BackupLifecycleMonitor"

        private fun assertMainThread() {
            check(Looper.getMainLooper() == Looper.myLooper()) {
                "Querying activity state off main thread is not allowed."
            }
        }
    }
}
