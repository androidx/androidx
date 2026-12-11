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

package androidx.xr.arcore.integration.tests

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle

/** Facilitator activities declared in the test app manifest. */
object LifecycleFacilitatorActivities {
    internal const val ACTION_OPAQUE_FACILITATOR_RESUMED =
        "androidx.xr.arcore.integration.tests.ACTION_OPAQUE_FACILITATOR_RESUMED"
    internal const val ACTION_FLOATING_FACILITATOR_RESUMED =
        "androidx.xr.arcore.integration.tests.ACTION_FLOATING_FACILITATOR_RESUMED"
    internal const val ACTION_FINISH_FACILITATOR_ACTIVITIES =
        "androidx.xr.arcore.integration.tests.ACTION_FINISH_FACILITATOR_ACTIVITIES"

    /** Base facilitator activity that signals resume and finishes on a test broadcast. */
    abstract class FacilitatorActivity internal constructor(private val resumedAction: String) :
        Activity() {
        private var receiverRegistered = false
        private val finishReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    finish()
                }
            }

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            registerReceiver(
                finishReceiver,
                IntentFilter(ACTION_FINISH_FACILITATOR_ACTIVITIES),
                Context.RECEIVER_EXPORTED,
            )
            receiverRegistered = true
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        }

        override fun finish() {
            super.finish()
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }

        override fun onResume() {
            super.onResume()
            sendBroadcast(Intent(resumedAction))
        }

        override fun onDestroy() {
            if (receiverRegistered) {
                unregisterReceiver(finishReceiver)
                receiverRegistered = false
            }
            super.onDestroy()
        }
    }

    /** Fullscreen opaque facilitator that stops the underlying test activity. */
    class OpaqueFacilitatorActivity : FacilitatorActivity(ACTION_OPAQUE_FACILITATOR_RESUMED)

    /** Floating dialog-themed facilitator that pauses without stopping the underlying activity. */
    class FloatingFacilitatorActivity : FacilitatorActivity(ACTION_FLOATING_FACILITATOR_RESUMED)
}
