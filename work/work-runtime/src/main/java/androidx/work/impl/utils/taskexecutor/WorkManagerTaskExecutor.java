/*
 * Copyright 2017 The Android Open Source Project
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

package androidx.work.impl.utils.taskexecutor;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.RestrictTo;
import androidx.work.impl.utils.SerialExecutorImpl;

import kotlinx.coroutines.CoroutineDispatcher;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.CoroutineScopeKt;
import kotlinx.coroutines.ExecutorsKt;

import org.jspecify.annotations.NonNull;

import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Default Task Executor for executing common tasks in WorkManager
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class WorkManagerTaskExecutor implements TaskExecutor {

    private final SerialExecutorImpl mBackgroundExecutor;
    private final CoroutineDispatcher mEventDispatcher;
    private final CoroutineDispatcher mTaskDispatcher;
    private final CoroutineScope mCoroutineScope;

    public WorkManagerTaskExecutor(@NonNull Executor backgroundExecutor) {
        // Wrap it with a serial executor so we have ordering guarantees on commands
        // being executed.
        mBackgroundExecutor = new SerialExecutorImpl(backgroundExecutor);
        mTaskDispatcher = createCoroutineDispatcher(mBackgroundExecutor, backgroundExecutor);
        // Wrap it with a *separate* serial executor so we still have ordering guarantees on
        // event hooks, but they do not block commands being executed
        mEventDispatcher = createCoroutineDispatcher(
                new SerialExecutorImpl(backgroundExecutor), backgroundExecutor);
        mCoroutineScope = CoroutineScopeKt.CoroutineScope(mTaskDispatcher);
    }

    private static @NonNull CoroutineDispatcher createCoroutineDispatcher(
            @NonNull SerialExecutor serialExecutor,
            @NonNull Executor backingExecutor) {
        if (backingExecutor instanceof ScheduledExecutorService) {
            return ExecutorsKt.from(new SerialScheduledExecutorService(
                    serialExecutor, (ScheduledExecutorService) backingExecutor));
        }
        return ExecutorsKt.from(serialExecutor);
    }

    final Handler mMainThreadHandler = new Handler(Looper.getMainLooper());

    private final Executor mMainThreadExecutor = new Executor() {
        @Override
        public void execute(@NonNull Runnable command) {
            mMainThreadHandler.post(command);
        }
    };

    @Override
    public @NonNull Executor getMainThreadExecutor() {
        return mMainThreadExecutor;
    }

    @Override
    public @NonNull SerialExecutorImpl getSerialTaskExecutor() {
        return mBackgroundExecutor;
    }

    @Override
    public @NonNull CoroutineScope getCoroutineScope() {
        return mCoroutineScope;
    }

    @Override
    public @NonNull CoroutineDispatcher getTaskCoroutineDispatcher() {
        return mTaskDispatcher;
    }

    @Override
    public @NonNull CoroutineDispatcher getEventListenerDispatcher() {
        return mEventDispatcher;
    }
}
