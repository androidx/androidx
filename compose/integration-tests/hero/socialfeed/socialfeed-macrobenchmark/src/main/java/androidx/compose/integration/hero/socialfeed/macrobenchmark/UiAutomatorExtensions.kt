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

package androidx.compose.integration.hero.socialfeed.macrobenchmark

import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice

/** Throws if [value] is false, after dumping the window hierarchy. */
internal fun checkOrDump(device: UiDevice, value: Boolean, lazyMessage: () -> String) {
    if (!value) {
        device.dumpWindowHierarchy(System.out)
        throw IllegalStateException(lazyMessage())
    }
}

/**
 * Where the avatars on screen are once the feed stops moving: [UiDevice.waitForIdle] can return
 * while the feed still flings after a swipe.
 */
internal fun UiDevice.settledAvatarPositions(): Map<String, Int> {
    var positions = avatarPositions()
    repeat(SettleChecks) {
        Thread.sleep(SettleCheckIntervalMillis)
        val next = avatarPositions()
        if (next == positions) {
            return next
        }
        positions = next
    }
    return positions
}

/** Where the avatars on screen are, by their description, to tell whether the feed moved. */
internal fun UiDevice.avatarPositions(): Map<String, Int> =
    findObjects(By.descStartsWith("Avatar of"))
        .mapNotNull {
            try {
                it.contentDescription to it.visibleBounds.top
            } catch (e: StaleObjectException) {
                // It left the screen or was replaced since it was found.
                null
            }
        }
        .toMap()

private const val SettleChecks = 50
private const val SettleCheckIntervalMillis = 100L
