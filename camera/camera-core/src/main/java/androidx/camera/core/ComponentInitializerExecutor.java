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

package androidx.camera.core;

import android.os.Process;

import androidx.annotation.GuardedBy;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.impl.utils.executor.CameraXExecutors;
import androidx.camera.core.impl.utils.futures.Futures;
import androidx.concurrent.futures.CallbackToFutureAdapter;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The background executor that a {@link CameraX} instance gives to its
 * {@link androidx.camera.core.impl.CameraXComponentInitializer}s.
 *
 * <p>If the app configured a camera executor that doesn't run tasks inline, e.g. a managed
 * executor in tests, tasks run on it, so that the app keeps control of the threads. Otherwise they
 * run on a single background-priority thread owned by this executor. That thread is only started
 * when a task is submitted, so an app without component initializers never gets it, and it exits
 * when it has been idle for a while.
 *
 * <p>{@link #shutdown()} is called when the {@link CameraX} instance shuts down. From then on, the
 * executor rejects new tasks, so initializers stop their work, e.g. the remaining steps of a
 * preload.
 */
final class ComponentInitializerExecutor implements Executor {
    private static final String THREAD_NAME = CameraXThreads.TAG + "component_init";
    @VisibleForTesting
    static final long KEEP_ALIVE_MS = 1000L;

    private final @Nullable Executor mConfiguredExecutor;
    // Makes the shutdown check and the dispatch of a task atomic, so that no task is submitted
    // after shutdown() returns.
    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private boolean mIsShutdown = false;
    // Whether tasks run on mConfiguredExecutor. Only resolved when the first task is submitted, so
    // that creating this executor doesn't run anything on the configured executor.
    @GuardedBy("mLock")
    private @Nullable Boolean mUsesConfiguredExecutor = null;

    private CallbackToFutureAdapter.Completer<Void> mTerminatedCompleter;
    private final ListenableFuture<Void> mTerminatedFuture =
            CallbackToFutureAdapter.getFuture(completer -> {
                mTerminatedCompleter = completer;
                return "ComponentInitializerExecutor terminated";
            });

    private final ThreadPoolExecutor mOwnedExecutor =
            new ThreadPoolExecutor(
                    /* corePoolSize= */ 1,
                    /* maximumPoolSize= */ 1,
                    KEEP_ALIVE_MS,
                    TimeUnit.MILLISECONDS,
                    new LinkedBlockingQueue<>(),
                    runnable -> new Thread(() -> {
                        // The work is best-effort, so it mustn't compete with camera or UI work.
                        // The thread would otherwise inherit the priority of the camera thread
                        // that creates it.
                        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                        runnable.run();
                    }, THREAD_NAME)) {
                @Override
                protected void terminated() {
                    super.terminated();
                    mTerminatedCompleter.set(null);
                }
            };

    /**
     * @param configuredExecutor the camera executor configured by the app, or {@code null} if
     *     none was configured.
     */
    ComponentInitializerExecutor(@Nullable Executor configuredExecutor) {
        mConfiguredExecutor = configuredExecutor;
        mOwnedExecutor.allowCoreThreadTimeOut(true);
    }

    /**
     * @throws RejectedExecutionException if the executor has been shut down.
     */
    @Override
    public void execute(@NonNull Runnable command) {
        synchronized (mLock) {
            if (mIsShutdown) {
                throw new RejectedExecutionException("CameraX has shut down.");
            }
            if (usesConfiguredExecutorLocked()) {
                mConfiguredExecutor.execute(command);
            } else {
                mOwnedExecutor.execute(command);
            }
        }
    }

    /** Returns whether tasks run on the camera executor configured by the app. */
    @VisibleForTesting
    boolean usesConfiguredExecutor() {
        synchronized (mLock) {
            return usesConfiguredExecutorLocked();
        }
    }

    @GuardedBy("mLock")
    private boolean usesConfiguredExecutorLocked() {
        if (mUsesConfiguredExecutor == null) {
            mUsesConfiguredExecutor =
                    mConfiguredExecutor != null && !isDirectExecutor(mConfiguredExecutor);
        }
        return mUsesConfiguredExecutor;
    }

    /**
     * Stops accepting tasks. Tasks that are already submitted still run.
     *
     * <p>Tasks that run on the app's configured executor aren't tracked: the app owns its threads.
     *
     * @return a future that completes once the tasks on the owned thread have finished and the
     *     thread, if it was started, is exiting.
     */
    @NonNull ListenableFuture<Void> shutdown() {
        synchronized (mLock) {
            mIsShutdown = true;
            mOwnedExecutor.shutdown();
        }
        return Futures.nonCancellationPropagating(mTerminatedFuture);
    }

    /**
     * Returns whether {@code executor} runs tasks inline on the calling thread. Background work
     * mustn't run on such an executor, since it would block the thread that notifies the
     * initializers.
     */
    private static boolean isDirectExecutor(@NonNull Executor executor) {
        if (executor == CameraXExecutors.directExecutor()) {
            return true;
        }
        Thread callerThread = Thread.currentThread();
        AtomicBoolean inExecute = new AtomicBoolean(true);
        AtomicBoolean ranInline = new AtomicBoolean(false);
        try {
            executor.execute(() -> {
                if (Thread.currentThread() == callerThread && inExecute.get()) {
                    ranInline.set(true);
                }
            });
        } catch (RuntimeException e) {
            return false;
        } finally {
            inExecute.set(false);
        }
        return ranInline.get();
    }
}
