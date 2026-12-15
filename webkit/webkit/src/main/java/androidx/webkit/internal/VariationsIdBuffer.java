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

package androidx.webkit.internal;

import androidx.annotation.GuardedBy;
import androidx.annotation.VisibleForTesting;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

// Reflection ABI contract: Chromium WebView reflects on the exact class name
// androidx.webkit.internal.VariationsIdBuffer and public static void
// setConsumer(java.util.function.Consumer), and webkit/proguard-rules.pro conditionally keeps
// them. Do not rename, move, or narrow visibility of this class, and do not annotate it with
// @Keep (which would prevent R8 from stripping it in apps that never call the API).
/**
 * Buffers externally controlled Variations IDs added prior to WebView initialization and forwards
 * them once the WebView provider connects via {@link #setConsumer(Consumer)}.
 */
public final class VariationsIdBuffer {
    private static final Object sLock = new Object();

    // Exactly one of sBufferedIds and sConsumer will be null at a time.
    // (Besides for the simple switchover which happens under lock.)
    @GuardedBy("sLock")
    private static @Nullable Set<Integer> sBufferedIds = new HashSet<>();
    @GuardedBy("sLock")
    private static @Nullable Consumer<Integer> sConsumer;

    private VariationsIdBuffer() {}

    /**
     * Adds a Variations ID, buffering it until a consumer is connected.
     *
     * <p>Repeat calls with the same ID before a consumer is set are effectively deduplicated by
     * the buffer.
     */
    public static void add(int id) {
        Consumer<Integer> consumer;
        synchronized (sLock) {
            if (sBufferedIds != null) {
                sBufferedIds.add(id);
            }
            consumer = sConsumer;
        }
        if (consumer != null) {
            consumer.accept(id);
        }
    }

    // Reflection ABI contract: Invoked reflectively by Chromium WebView via
    // getMethod("setConsumer", Consumer.class) and referenced by webkit/proguard-rules.pro. Do not
    // rename, narrow visibility, make non-static, or change the parameter or return type.
    /**
     * Connects the WebView provider consumer and replays any buffered IDs synchronously.
     *
     * <p>Subsequent calls update the registered consumer for future {@link #add(int)} calls.
     * Replacing an already-registered consumer should generally be avoided, as a lack of
     * synchronization between consumer lookup and invocation means delayed calls may still
     * arrive on older consumers.
     */
    public static void setConsumer(@NonNull Consumer<Integer> consumer) {
        Objects.requireNonNull(consumer);
        Set<Integer> bufferedIds;
        synchronized (sLock) {
            sConsumer = consumer;
            bufferedIds = sBufferedIds;
            sBufferedIds = null;
        }
        if (bufferedIds != null) {
            for (Integer id : bufferedIds) {
                consumer.accept(id);
            }
        }
    }

    /** Returns whether a consumer is currently registered. */
    @VisibleForTesting
    public static boolean hasConsumerForTesting() {
        synchronized (sLock) {
            return sConsumer != null;
        }
    }

    /** Resets the registered consumer and buffered IDs to their initial state for testing. */
    @VisibleForTesting
    public static void resetForTesting() {
        synchronized (sLock) {
            sConsumer = null;
            sBufferedIds = new HashSet<>();
        }
    }
}
