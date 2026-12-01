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

package androidx.ink.brush.color.colorspace

import androidx.collection.IntObjectMap
import androidx.collection.MutableIntObjectMap
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Thread-safe, copy-on-write [IntObjectMap] wrapper optimized for small, read-heavy caches.
 *
 * Reads perform a single atomic load with no locks or allocations. Writes copy existing entries
 * into a fresh [MutableIntObjectMap] and publish it via [AtomicReference.compareAndSet]. Published
 * maps are never mutated, guaranteeing safe concurrent reads across JVM, Android, and Native.
 *
 * Callers must not mutate [initialMap] after passing it to this constructor.
 */
internal class CopyOnWriteIntObjectMap<V : Any>(initialMap: IntObjectMap<V>) {
    @OptIn(ExperimentalAtomicApi::class)
    private val mapRef: AtomicReference<IntObjectMap<V>> = AtomicReference(initialMap)

    internal inline fun getOrPut(key: Int, defaultValue: () -> V): V {
        val currentMap = loadMap()
        val existing = currentMap[key]
        if (existing != null) {
            return existing
        }
        return putIfAbsent(key, defaultValue(), currentMap)
    }

    // Exposed as internal so inline getOrPut avoids accessing private mapRef or propagating
    // ExperimentalAtomicApi opt-in to call sites.
    @OptIn(ExperimentalAtomicApi::class) internal fun loadMap(): IntObjectMap<V> = mapRef.load()

    @OptIn(ExperimentalAtomicApi::class)
    internal fun putIfAbsent(key: Int, newValue: V, initialMap: IntObjectMap<V>): V {
        var currentMap = initialMap
        while (true) {
            // Copy entries via inline forEach rather than putAll(), which shrinks capacity to match
            // the
            // empty receiver's size before re-growing.
            val updatedMap = MutableIntObjectMap<V>(currentMap.size + 1)
            currentMap.forEach { k, v -> updatedMap[k] = v }
            updatedMap[key] = newValue
            // Use compareAndSet + load instead of compareAndExchange to stay compatible with
            // Android
            // minSdk 24 (AtomicReference.compareAndExchange requires API 33).
            if (mapRef.compareAndSet(currentMap, updatedMap)) {
                return newValue
            }
            currentMap = mapRef.load()
            val existing = currentMap[key]
            if (existing != null) {
                return existing
            }
        }
    }
}
