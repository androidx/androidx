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

package androidx.compose.remote.creation.compose.capture

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.CalendarSystemClock
import androidx.compose.remote.core.RemoteClock as CoreRemoteClock
import androidx.compose.runtime.Stable
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

/** RemoteCompose concept of the current time used during document capture. */
public interface RemoteClock {
    /** Returns the current wall-clock [Instant]. */
    public fun instant(): Instant

    /**
     * Return `System.nanoTime()`, or something with similar properties such as not being affected
     * by time synchronization such as NTP.
     */
    public fun nanoTime(): Long

    /** The current [ZoneId]. */
    public val zone: ZoneId

    public companion object {
        /** The default system `RemoteClock`. */
        @Stable public val System: RemoteClock = SystemRemoteClock
    }
}

private object SystemRemoteClock : RemoteClock {
    override fun instant(): Instant = Instant.ofEpochMilli(CoreRemoteClock.SYSTEM.millis())

    override fun nanoTime(): Long = CoreRemoteClock.SYSTEM.nanoTime()

    override val zone: ZoneId
        get() = ZoneId.of(CoreRemoteClock.SYSTEM.zoneId)
}

private class CoreClockAdapter(private val coreClock: CoreRemoteClock) : RemoteClock {
    override fun instant(): Instant = Instant.ofEpochMilli(coreClock.millis())

    override fun nanoTime(): Long = coreClock.nanoTime()

    override val zone: ZoneId
        get() = ZoneId.of(coreClock.zoneId)

    fun unwrap(): CoreRemoteClock = coreClock
}

/** Converts this [RemoteClock] to a core [CoreRemoteClock]. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteClock.toCoreRemoteClock(): CoreRemoteClock =
    when (this) {
        is SystemRemoteClock -> CoreRemoteClock.SYSTEM
        is CoreClockAdapter -> unwrap()
        else -> {
            val delegate = this
            object : CoreRemoteClock {
                override fun millis(): Long = delegate.instant().toEpochMilli()

                override fun nanoTime(): Long = delegate.nanoTime()

                override fun getZoneId(): String = delegate.zone.id

                override fun snapshot(millis: Long?): CoreRemoteClock.TimeSnapshot {
                    val at = millis ?: delegate.instant().toEpochMilli()
                    return CalendarSystemClock(TimeZone.getTimeZone(delegate.zone)).snapshot(at)
                }
            }
        }
    }

/** Wraps a core [CoreRemoteClock] as a [RemoteClock]. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun CoreRemoteClock.toRemoteClock(): RemoteClock =
    if (this === CoreRemoteClock.SYSTEM) {
        RemoteClock.System
    } else {
        CoreClockAdapter(this)
    }
