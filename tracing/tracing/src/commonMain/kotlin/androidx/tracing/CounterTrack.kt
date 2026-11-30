/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.tracing

import androidx.annotation.RestrictTo
import androidx.annotation.RestrictTo.Scope

/** [Track] representing a numerical value that can change over the duration of the trace. */
@RestrictTo(Scope.LIBRARY_GROUP)
public open class CounterTrack(
    /** The name of the counter track */
    public val name: String,
    /** The parent track the counter belongs to. */
    public val parent: Track,
    /** The initial packet array pool size for this track. */
    initialPoolSize: Int = COUNTER_TRACK_POOL_SIZE,
) :
    Track(
        context = parent.context,
        uuid = monotonicId(),
        initialPoolSize = initialPoolSize,
    ),
    Counter {

    init {
        if (context.isGloballyEnabled) {
            synchronized(lock) {
                val event = obtainTraceEvent()
                if (event != null) {
                    event.setPreamble(
                        TrackDescriptor(
                            name = name,
                            uuid = uuid,
                            parentUuid = parent.uuid,
                            type = TRACK_DESCRIPTOR_TYPE_COUNTER,
                            pid = DEFAULT_INT,
                            tid = DEFAULT_LONG,
                        )
                    )
                    dispatchTraceEvent(event, immediateDispatch = true)
                }
            }
        }
    }

    public override fun setValue(value: Long) {
        if (context.isGloballyEnabled) {
            synchronized(lock) {
                val event = obtainTraceEvent()
                event?.setCounterLong(trackUuid = uuid, value = value)
                dispatchTraceEvent(event)
            }
        }
    }

    public override fun setValue(value: Double) {
        if (context.isGloballyEnabled) {
            synchronized(lock) {
                val event = obtainTraceEvent()
                event?.setCounterDouble(trackUuid = uuid, value = value)
                dispatchTraceEvent(event)
            }
        }
    }

    override fun name(): String {
        return name
    }
}

// An empty counter track when tracing is disabled

private const val EMPTY_COUNTER_NAME = "Empty Counter"

internal class EmptyCounterTrack(process: EmptyProcessTrack) :
    CounterTrack(name = EMPTY_COUNTER_NAME, parent = process) {}
