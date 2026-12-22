/*
 * Copyright 2018 The Android Open Source Project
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
package androidx.work

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.tracing.Trace
import androidx.work.impl.DefaultRunnableScheduler
import androidx.work.impl.Scheduler
import androidx.work.impl.utils.INITIAL_ID
import androidx.work.multiprocess.RemoteWorkManager.DEFAULT_SESSION_TIMEOUT_MILLIS
import androidx.work.multiprocess.RemoteWorkManager.MAX_SESSION_TIMEOUT_MILLIS
import java.util.concurrent.Executor
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.jvm.JvmStatic
import kotlin.jvm.JvmSynthetic
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.asExecutor

/**
 * The Configuration object used to customize [WorkManager] upon initialization. Configuration
 * contains various parameters used to setup WorkManager. For example, it is possible to customize
 * the [Executor] used by [Worker]s here.
 *
 * To set a custom Configuration for WorkManager, see [WorkManager.initialize].
 */
public class Configuration internal constructor(builder: Builder) {
    /** The [Executor] used by [WorkManager] to execute [Worker]s. */
    public val executor: Executor

    /** The [CoroutineContext] used by [WorkManager] to execute [CoroutineWorker]s. */
    public val workerCoroutineContext: CoroutineContext

    /** The [Executor] used by [WorkManager] for all its internal business logic */
    public val taskExecutor: Executor

    /** The [Clock] used by [WorkManager] to calculate schedules and perform book-keeping. */
    public val clock: Clock

    /** The [WorkerFactory] used by [WorkManager] to create [ListenableWorker]s */
    public val workerFactory: WorkerFactory

    /** The [InputMergerFactory] used by [WorkManager] to create instances of [InputMerger]s. */
    public val inputMergerFactory: InputMergerFactory

    /** The [RunnableScheduler] to keep track of timed work in the in-process scheduler. */
    public val runnableScheduler: RunnableScheduler

    /**
     * The exception handler that is used to intercept exceptions caused when trying to initialize
     * [WorkManager].
     */
    public val initializationExceptionHandler: Consumer<Throwable>?

    /**
     * The exception handler that can be used to intercept exceptions caused when trying to schedule
     * [WorkRequest]s.
     */
    public val schedulingExceptionHandler: Consumer<Throwable>?

    /**
     * The exception handler that can be used to intercept exceptions caused when trying to
     * initialize [ListenableWorker]s.
     */
    public val workerInitializationExceptionHandler: Consumer<WorkerExceptionInfo>?

    /**
     * The exception handler that can be used to intercept exceptions caused when trying to execute
     * [ListenableWorker]s.
     */
    public val workerExecutionExceptionHandler: Consumer<WorkerExceptionInfo>?

    /** The [String] name of the process where work should be scheduled. */
    public val defaultProcessName: String?

    /**
     * The time in milliseconds that the designated process stays active before unbinding when using
     * [androidx.work.multiprocess.RemoteWorkManager].
     *
     * The default timeout is
     * [androidx.work.multiprocess.RemoteWorkManager.DEFAULT_SESSION_TIMEOUT_MILLIS].
     */
    @IntRange(from = 0, to = MAX_SESSION_TIMEOUT_MILLIS) public val remoteSessionTimeoutMillis: Long

    /** The minimum logging level, corresponding to the constants found in [Log] */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val minimumLoggingLevel: Int

    /**
     * The first valid id (inclusive) used by [WorkManager] when creating new instances of
     * [android.app.job.JobInfo]s.
     *
     * If the current `jobId` goes beyond the bounds of the defined range of
     * ([Configuration.minJobSchedulerId], [Configuration.maxJobSchedulerId]), it is reset to
     * ([Configuration.minJobSchedulerId]).
     */
    public val minJobSchedulerId: Int

    /**
     * The last valid id (inclusive) used by [WorkManager] when creating new instances of
     * [android.app.job.JobInfo]s.
     *
     * If the current `jobId` goes beyond the bounds of the defined range of
     * ([Configuration.minJobSchedulerId], [Configuration.maxJobSchedulerId]), it is reset to
     * ([Configuration.minJobSchedulerId]).
     */
    public val maxJobSchedulerId: Int

    /**
     * Maximum number of Workers with [Constraints.contentUriTriggers] that could be enqueued
     * simultaneously.
     *
     * Unlike the other workers Workers with [Constraints.contentUriTriggers] must immediately
     * occupy slots in JobScheduler to avoid missing updates, thus they are separated in its own
     * category.
     */
    public val contentUriTriggerWorkersLimit: Int

    /**
     * The maximum number of system requests which can be enqueued by [WorkManager] when using
     * [android.app.job.JobScheduler] or [android.app.AlarmManager]
     */
    @get:IntRange(from = MIN_SCHEDULER_LIMIT.toLong(), to = Scheduler.MAX_SCHEDULER_LIMIT.toLong())
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val maxSchedulerLimit: Int

    /** @return `true` If the default task [Executor] is being used */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val isUsingDefaultTaskExecutor: Boolean

    /**
     * @return `true` if remote worker cancellation propagation is enabled. Note: This flag guards
     *   the cancellation propagation fix to allow running it experimentally to verify that
     *   reliability metrics remain stable before removing the flag permanently.
     */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val isRemoteCancellationPropagationFixEnabled: Boolean

    /**
     * `true` if multiprocess isolation is enabled. When enabled, every worker process owns an
     * independent [WorkManager] instance and database, and [defaultProcessName] is ignored.
     *
     * Multi-process apps opting into isolation must supply this [Configuration] via
     * [Configuration.Provider] on their [android.app.Application] (and disable the default
     * `WorkManagerInitializer`) so each worker process initializes on demand and non-worker
     * processes can read [Configuration] without constructing a local [WorkManager] instance.
     * Explicit [WorkManager.initialize] remains eager and fails fast in processes without a
     * declared WorkManager job service.
     *
     * Note: `internal` + `@JvmSynthetic` while the feature is validated, so [Configuration] gains
     * no non-synthetic accessor for it before the public API shape is finalized. Java callers in
     * `work-runtime` read it via [androidx.work.impl.IsolationInternalBridge], which (like any
     * `@RestrictTo` API) is enforced by lint only. See the known limitations documented on
     * [androidx.work.impl.utils.ProcessIsolationHelper] before exposing this flag.
     *
     * @return `true` if multiprocess isolation is enabled for [WorkManager].
     */
    @get:JvmSynthetic internal val isProcessIsolationEnabled: Boolean

    // Note: public experimental properties are not allowed because the accessors will not appear
    // experimental to Java clients. There is a public accessor for this property below.
    @property:ExperimentalConfigurationApi
    private val isMarkingJobsAsImportantWhileForeground: Boolean

    /**
     * Specifies whether WorkManager automatically set
     * [android.app.job.JobInfo.Builder.setImportantWhileForeground] for workers that are eligible
     * to run immediately.
     */
    @ExperimentalConfigurationApi
    public fun isMarkingJobsAsImportantWhileForeground(): Boolean {
        return isMarkingJobsAsImportantWhileForeground
    }

    @property:ExperimentalConfigurationApi private val isJobSchedulerPersistenceEnabled: Boolean

    private val jobSchedulerPersistenceLock = Any()

    @Volatile private var effectiveJobSchedulerPersistence: Boolean? = null

    /**
     * Returns `true` if WorkManager persists jobs with JobScheduler instead of rescheduling them on
     * boot. See [Builder.setJobSchedulerPersistenceEnabled].
     */
    @ExperimentalConfigurationApi
    public fun isJobSchedulerPersistenceEnabled(): Boolean {
        return isJobSchedulerPersistenceEnabled
    }

    /**
     * Returns `true` if jobs should be persisted with [android.app.job.JobScheduler].
     *
     * This requires both [isJobSchedulerPersistenceEnabled] and the
     * `android.permission.RECEIVE_BOOT_COMPLETED` permission, without which
     * [android.app.job.JobScheduler] rejects persisted jobs. If the permission was removed from the
     * merged manifest, this logs a warning once and falls back to non-persisted jobs. The
     * permission is checked once per [Configuration] instance, against the [context] of the first
     * call; later calls return the cached result regardless of the [context] passed.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun isJobSchedulerPersistenceEffective(context: Context): Boolean {
        if (!isJobSchedulerPersistenceEnabled) {
            return false
        }
        effectiveJobSchedulerPersistence?.let {
            return it
        }
        return synchronized(jobSchedulerPersistenceLock) {
            effectiveJobSchedulerPersistence
                ?: run {
                    val hasBootPermission =
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECEIVE_BOOT_COMPLETED,
                        ) == PackageManager.PERMISSION_GRANTED
                    if (!hasBootPermission) {
                        Logger.get()
                            .warning(
                                TAG,
                                "JobScheduler persistence is enabled, but " +
                                    "android.permission.RECEIVE_BOOT_COMPLETED is not " +
                                    "granted. Falling back to non-persisted jobs.",
                            )
                    }
                    effectiveJobSchedulerPersistence = hasBootPermission
                    hasBootPermission
                }
        }
    }

    @property:ExperimentalEventsApi private val executionEventListener: ExecutionEventListener?

    /** The [ExecutionEventListener] that listens to work execution events for all workers. */
    @ExperimentalEventsApi
    public fun getExecutionEventListener(): ExecutionEventListener? {
        return executionEventListener
    }

    @property:ExperimentalEventsApi private val scheduleEventListener: ScheduleEventListener?

    /** The [ScheduleEventListener] that listens to work execution events for all workers. */
    @ExperimentalEventsApi
    public fun getScheduleEventListener(): ScheduleEventListener? {
        return scheduleEventListener
    }

    /**
     * @return The [Tracer] instance that can be used by [WorkManager] to record trace spans when
     *   executing [WorkRequest]s.
     */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val tracer: Tracer

    private val enableRepresentativeJobs: Boolean

    private val enableGreedyScheduler: Boolean

    /**
     * Specifies whether WorkManager will prioritize unique constraints when scheduling with
     * JobScheduler. This is intended to reduce the risk of starvation when many jobs with similar
     * constraints are scheduled.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun isRepresentativeJobsEnabled(): Boolean {
        return enableRepresentativeJobs
    }

    /**
     * Specifies whether the in-process opportunistic greedy scheduler is enabled
     *
     * This is enabled by default and should only be disabled for experimental purposes.
     */
    @ExperimentalConfigurationApi
    public fun isGreedySchedulerEnabled(): Boolean {
        return enableGreedyScheduler
    }

    init {
        val builderWorkerDispatcher = builder.workerContext

        executor =
            builder.executor
                ?: builderWorkerDispatcher?.asExecutor()
                ?: Dispatchers.Default.limitedParallelism(calculateExecutorParallelismLimit())
                    .asExecutor()

        workerCoroutineContext =
            when {
                builderWorkerDispatcher != null -> builderWorkerDispatcher
                // we don't want simply always use executor.asCoroutineDispatcher()
                // as compatibility measure
                builder.executor != null -> executor.asCoroutineDispatcher()
                else -> Dispatchers.Default
            }

        isUsingDefaultTaskExecutor = builder.taskExecutor == null
        // This executor is used for *both* WorkManager's tasks and Room's query executor.
        // So this should not be a single threaded executor. Writes will still be serialized
        // as this will be wrapped with an SerialExecutor.
        taskExecutor = builder.taskExecutor ?: Dispatchers.Default.asExecutor()
        clock = builder.clock ?: SystemClock()
        workerFactory = builder.workerFactory ?: DefaultWorkerFactory
        inputMergerFactory = builder.inputMergerFactory ?: NoOpInputMergerFactory
        runnableScheduler = builder.runnableScheduler ?: DefaultRunnableScheduler()
        minimumLoggingLevel = builder.loggingLevel
        minJobSchedulerId = builder.minJobSchedulerId
        maxJobSchedulerId = builder.maxJobSchedulerId
        maxSchedulerLimit =
            if (Build.VERSION.SDK_INT == 23) {
                // We double schedule jobs in SDK 23. So use half the number of max slots specified.
                builder.maxSchedulerLimit / 2
            } else {
                builder.maxSchedulerLimit
            }
        initializationExceptionHandler = builder.initializationExceptionHandler
        schedulingExceptionHandler = builder.schedulingExceptionHandler
        workerInitializationExceptionHandler = builder.workerInitializationExceptionHandler
        workerExecutionExceptionHandler = builder.workerExecutionExceptionHandler
        defaultProcessName = builder.defaultProcessName
        remoteSessionTimeoutMillis = builder.remoteSessionTimeoutMillis
        contentUriTriggerWorkersLimit = builder.contentUriTriggerWorkersLimit
        isMarkingJobsAsImportantWhileForeground = builder.markJobsAsImportantWhileForeground
        isJobSchedulerPersistenceEnabled = builder.jobSchedulerPersistenceEnabled
        executionEventListener = builder.executionEventListener
        scheduleEventListener = builder.scheduleEventListener
        tracer = builder.tracer ?: createDefaultTracer()
        enableRepresentativeJobs = builder.enableRepresentativeJobs
        enableGreedyScheduler = builder.enableGreedyScheduler
        isRemoteCancellationPropagationFixEnabled = builder.remoteCancellationPropagationFixEnabled
        isProcessIsolationEnabled = builder.processIsolationEnabled
    }

    /** A Builder for [Configuration]s. */
    public class Builder {
        internal var executor: Executor? = null
        internal var workerContext: CoroutineContext? = null
        internal var workerFactory: WorkerFactory? = null
        internal var inputMergerFactory: InputMergerFactory? = null
        internal var taskExecutor: Executor? = null
        internal var clock: Clock? = null
        internal var runnableScheduler: RunnableScheduler? = null
        internal var initializationExceptionHandler: Consumer<Throwable>? = null
        internal var schedulingExceptionHandler: Consumer<Throwable>? = null
        internal var workerInitializationExceptionHandler: Consumer<WorkerExceptionInfo>? = null
        internal var workerExecutionExceptionHandler: Consumer<WorkerExceptionInfo>? = null
        internal var defaultProcessName: String? = null
        internal var remoteSessionTimeoutMillis: Long = DEFAULT_SESSION_TIMEOUT_MILLIS
        internal var loggingLevel: Int = Log.INFO
        internal var minJobSchedulerId: Int = INITIAL_ID
        internal var maxJobSchedulerId: Int = Int.MAX_VALUE
        internal var maxSchedulerLimit: Int = MIN_SCHEDULER_LIMIT
        internal var contentUriTriggerWorkersLimit: Int = DEFAULT_CONTENT_URI_TRIGGERS_WORKERS_LIMIT
        internal var markJobsAsImportantWhileForeground: Boolean = true
        internal var jobSchedulerPersistenceEnabled: Boolean = false
        internal var executionEventListener: ExecutionEventListener? = null
        internal var scheduleEventListener: ScheduleEventListener? = null
        internal var tracer: Tracer? = null
        internal var enableRepresentativeJobs: Boolean = false
        internal var enableGreedyScheduler: Boolean = true
        internal var remoteCancellationPropagationFixEnabled: Boolean = false
        internal var processIsolationEnabled: Boolean = false

        /** Creates a new [Configuration.Builder]. */
        public constructor()

        /**
         * Creates a new [Configuration.Builder] with an existing [Configuration] as its template.
         *
         * @param configuration An existing [Configuration] to use as a template
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public constructor(configuration: Configuration) {
            // Note that these must be accessed through fields and not the getters, which can
            // otherwise manipulate the returned value (see getMaxSchedulerLimit(), for example).
            executor = configuration.executor
            workerFactory = configuration.workerFactory
            inputMergerFactory = configuration.inputMergerFactory
            taskExecutor = configuration.taskExecutor
            clock = configuration.clock
            loggingLevel = configuration.minimumLoggingLevel
            minJobSchedulerId = configuration.minJobSchedulerId
            maxJobSchedulerId = configuration.maxJobSchedulerId
            maxSchedulerLimit = configuration.maxSchedulerLimit
            runnableScheduler = configuration.runnableScheduler
            initializationExceptionHandler = configuration.initializationExceptionHandler
            schedulingExceptionHandler = configuration.schedulingExceptionHandler
            workerInitializationExceptionHandler =
                configuration.workerInitializationExceptionHandler
            workerExecutionExceptionHandler = configuration.workerExecutionExceptionHandler
            defaultProcessName = configuration.defaultProcessName
            remoteSessionTimeoutMillis = configuration.remoteSessionTimeoutMillis
            contentUriTriggerWorkersLimit = configuration.contentUriTriggerWorkersLimit
            markJobsAsImportantWhileForeground =
                configuration.isMarkingJobsAsImportantWhileForeground
            jobSchedulerPersistenceEnabled = configuration.isJobSchedulerPersistenceEnabled
            executionEventListener = configuration.executionEventListener
            scheduleEventListener = configuration.scheduleEventListener
            tracer = configuration.tracer
            enableRepresentativeJobs = configuration.isRepresentativeJobsEnabled()
            enableGreedyScheduler = configuration.isGreedySchedulerEnabled()
            remoteCancellationPropagationFixEnabled =
                configuration.isRemoteCancellationPropagationFixEnabled
            processIsolationEnabled = configuration.isProcessIsolationEnabled
        }

        /**
         * Specifies a custom [WorkerFactory] for WorkManager.
         *
         * @param workerFactory A [WorkerFactory] for creating [ListenableWorker]s
         * @return This [Builder] instance
         */
        public fun setWorkerFactory(workerFactory: WorkerFactory): Builder {
            this.workerFactory = workerFactory
            return this
        }

        /**
         * Specifies a custom [InputMergerFactory] for WorkManager.
         *
         * @param inputMergerFactory A [InputMergerFactory] for creating [InputMerger]s
         * @return This [Builder] instance
         */
        public fun setInputMergerFactory(inputMergerFactory: InputMergerFactory): Builder {
            this.inputMergerFactory = inputMergerFactory
            return this
        }

        /**
         * Specifies a custom [Executor] to run [Worker.doWork].
         *
         * If [setWorkerCoroutineContext] wasn't called then the [executor] will be used as
         * [CoroutineDispatcher] to run [CoroutineWorker] as well.
         *
         * @param executor An [Executor] for running [Worker]s
         * @return This [Builder] instance
         */
        public fun setExecutor(executor: Executor): Builder {
            this.executor = executor
            return this
        }

        /**
         * Specifies a custom [CoroutineContext] to run [CoroutineWorker.doWork]. WorkManager will
         * use its own `Job` with the provided [CoroutineContext].
         *
         * If [setExecutor] wasn't called then [context] will be used as [Executor] to run [Worker]
         * as well.
         *
         * @param context A [CoroutineContext] for running [CoroutineWorker]s
         * @return This [Builder] instance
         */
        public fun setWorkerCoroutineContext(context: CoroutineContext): Builder {
            this.workerContext = context
            return this
        }

        /**
         * Specifies a [Executor] which will be used by WorkManager for all its internal
         * book-keeping.
         *
         * For best performance this [Executor] should be bounded.
         *
         * If the provided [Executor] implements [java.util.concurrent.ScheduledExecutorService],
         * [WorkManager] also uses it to schedule internal coroutine delays and timeouts (so its
         * `schedule(Runnable, long, TimeUnit)` must be functional). When it is a
         * [java.util.concurrent.ScheduledThreadPoolExecutor], [WorkManager] enables
         * [java.util.concurrent.ScheduledThreadPoolExecutor.setRemoveOnCancelPolicy] (`true`) on
         * it; wrap or dedicate the executor if you rely on retaining cancelled tasks.
         *
         * For more information look at [androidx.room.RoomDatabase.Builder.setQueryExecutor].
         *
         * @param taskExecutor The [Executor] which will be used by WorkManager for all its internal
         *   book-keeping
         * @return This [Builder] instance
         */
        public fun setTaskExecutor(taskExecutor: Executor): Builder {
            this.taskExecutor = taskExecutor
            return this
        }

        /**
         * Sets a [Clock] for WorkManager to calculate schedules and perform book-keeping.
         *
         * This should only be overridden for testing. It must return the same value as
         * [System.currentTimeMillis] in production code.
         *
         * @param clock The [Clock] to use
         * @return This [Builder] instance
         */
        public fun setClock(clock: Clock): Builder {
            this.clock = clock
            return this
        }

        /**
         * Specifies the range of [android.app.job.JobInfo] IDs that can be used by [WorkManager].
         * WorkManager needs a range of at least `1000` IDs.
         *
         * JobScheduler uses integers as identifiers for jobs, and WorkManager delegates to
         * JobScheduler on certain API levels. In order to not clash job codes used in the rest of
         * your app, you can use this method to tell WorkManager the valid range of job IDs that it
         * can use.
         *
         * The default values are `0` and `Integer#MAX_VALUE`.
         *
         * @param minJobSchedulerId The first valid [android.app.job.JobInfo] ID (inclusive).
         * @param maxJobSchedulerId The last valid [android.app.job.JobInfo] ID (inclusive).
         * @return This [Builder] instance
         * @throws IllegalArgumentException when the size of the range is less than 1000
         */
        public fun setJobSchedulerJobIdRange(
            minJobSchedulerId: Int,
            maxJobSchedulerId: Int,
        ): Builder {
            require(maxJobSchedulerId - minJobSchedulerId >= 1000) {
                "WorkManager needs a range of at least 1000 job ids."
            }
            this.minJobSchedulerId = minJobSchedulerId
            this.maxJobSchedulerId = maxJobSchedulerId
            return this
        }

        /**
         * Specifies the maximum number of system requests made by [WorkManager] when using
         * [android.app.job.JobScheduler] or [android.app.AlarmManager].
         *
         * By default, WorkManager might schedule a large number of alarms or JobScheduler jobs. If
         * your app uses JobScheduler or AlarmManager directly, this might exhaust the OS-enforced
         * limit on the number of jobs or alarms an app is allowed to schedule. To help manage this
         * situation, you can use this method to reduce the number of underlying jobs and alarms
         * that WorkManager might schedule.
         *
         * When the application exceeds this limit, WorkManager maintains an internal queue of
         * [WorkRequest]s, and schedules them when slots become free.
         *
         * WorkManager requires a minimum of [Configuration.MIN_SCHEDULER_LIMIT] slots; this is also
         * the default value. The total number of slots also cannot exceed `50`.
         *
         * @param maxSchedulerLimit The total number of jobs which can be enqueued by [WorkManager]
         *   when using [android.app.job.JobScheduler].
         * @return This [Builder] instance
         * @throws IllegalArgumentException if `maxSchedulerLimit` is less than
         *   [Configuration.MIN_SCHEDULER_LIMIT]
         */
        public fun setMaxSchedulerLimit(maxSchedulerLimit: Int): Builder {
            require(maxSchedulerLimit >= MIN_SCHEDULER_LIMIT) {
                "WorkManager needs to be able to schedule at least 20 jobs in JobScheduler."
            }
            this.maxSchedulerLimit = min(maxSchedulerLimit, Scheduler.MAX_SCHEDULER_LIMIT)
            return this
        }

        /**
         * Specifies the maximum number of Workers with [Constraints.contentUriTriggers] that could
         * be enqueued simultaneously.
         *
         * Unlike the other workers Workers with [Constraints.contentUriTriggers] must immediately
         * occupy slots in JobScheduler to avoid missing updates, thus they are separated in its own
         * category.
         */
        public fun setContentUriTriggerWorkersLimit(contentUriTriggerWorkersLimit: Int): Builder {
            this.contentUriTriggerWorkersLimit = max(contentUriTriggerWorkersLimit, 0)
            return this
        }

        /**
         * Specifies the minimum logging level, corresponding to the constants found in [Log]. For
         * example, specifying [Log.VERBOSE] will log everything, whereas specifying [Log.ERROR]
         * will only log errors and assertions.The default value is [Log.INFO].
         *
         * @param loggingLevel The minimum logging level, corresponding to the constants found in
         *   [Log]
         * @return This [Builder] instance
         */
        public fun setMinimumLoggingLevel(loggingLevel: Int): Builder {
            this.loggingLevel = loggingLevel
            return this
        }

        /**
         * Specifies the [RunnableScheduler] to be used by [WorkManager].
         *
         * This is used by the in-process scheduler to keep track of timed work.
         *
         * @param runnableScheduler The [RunnableScheduler] to be used
         * @return This [Builder] instance
         */
        public fun setRunnableScheduler(runnableScheduler: RunnableScheduler): Builder {
            this.runnableScheduler = runnableScheduler
            return this
        }

        /**
         * Specifies a `Consumer<Throwable>` that can be used to intercept exceptions caused when
         * trying to initialize [WorkManager], that usually happens when WorkManager cannot access
         * its internal datastore.
         *
         * This exception handler will be invoked on a thread bound to [Configuration.taskExecutor].
         *
         * @param exceptionHandler an instance to handle exceptions
         * @return This [Builder] instance
         */
        public fun setInitializationExceptionHandler(
            exceptionHandler: Consumer<Throwable>
        ): Builder {
            this.initializationExceptionHandler = exceptionHandler
            return this
        }

        /**
         * Specifies a `Consumer<Throwable>` that can be used to intercept exceptions caused when
         * trying to schedule [WorkRequest]s.
         *
         * It allows the application to handle a [Throwable] throwable typically caused when trying
         * to schedule [WorkRequest]s.
         *
         * This exception handler will be invoked on a thread bound to [Configuration.taskExecutor].
         *
         * @param schedulingExceptionHandler an instance to handle exceptions
         * @return This [Builder] instance
         */
        public fun setSchedulingExceptionHandler(
            schedulingExceptionHandler: Consumer<Throwable>
        ): Builder {
            this.schedulingExceptionHandler = schedulingExceptionHandler
            return this
        }

        /**
         * Specifies a `WorkerExceptionHandler` that can be used to intercept exceptions caused when
         * trying to initialize [ListenableWorker]s.
         *
         * This exception handler will be invoked on a thread bound to [Configuration.taskExecutor].
         *
         * @param workerExceptionHandler an instance to handle exceptions
         * @return This [Builder] instance
         */
        public fun setWorkerInitializationExceptionHandler(
            workerExceptionHandler: Consumer<WorkerExceptionInfo>
        ): Builder {
            this.workerInitializationExceptionHandler = workerExceptionHandler
            return this
        }

        /**
         * Specifies a `WorkerExceptionHandler` that can be used to intercept exceptions caused when
         * trying to execute [ListenableWorker]s.
         *
         * This exception handler will be invoked on a thread bound to [Configuration.taskExecutor].
         *
         * @param workerExceptionHandler an instance to handle exceptions
         * @return This [Builder] instance
         */
        public fun setWorkerExecutionExceptionHandler(
            workerExceptionHandler: Consumer<WorkerExceptionInfo>
        ): Builder {
            this.workerExecutionExceptionHandler = workerExceptionHandler
            return this
        }

        /**
         * Designates the primary process that [WorkManager] should schedule work in.
         *
         * @param processName The [String] process name.
         * @return This [Builder] instance
         */
        public fun setDefaultProcessName(processName: String): Builder {
            defaultProcessName = processName
            return this
        }

        /**
         * Set how long in milliseconds that a [androidx.work.multiprocess.RemoteWorkManager]
         * binding to the designated process stays active before timing out and unbinding.
         *
         * The default timeout is
         * [androidx.work.multiprocess.RemoteWorkManager.DEFAULT_SESSION_TIMEOUT_MILLIS] and can be
         * configured up to
         * [androidx.work.multiprocess.RemoteWorkManager.MAX_SESSION_TIMEOUT_MILLIS]. A timeout of 0
         * will unbind immediately after each call.
         *
         * @param timeoutMillis Timeout in milliseconds before the session unbinds
         * @return This [Builder] instance
         */
        public fun setRemoteSessionTimeoutMillis(
            @IntRange(from = 0, to = MAX_SESSION_TIMEOUT_MILLIS) timeoutMillis: Long
        ): Builder {
            require(timeoutMillis >= 0) { "The remote session timeout must not be negative." }
            remoteSessionTimeoutMillis = timeoutMillis.coerceAtMost(MAX_SESSION_TIMEOUT_MILLIS)
            return this
        }

        /**
         * Regulates whether WorkManager should automatically set
         * [android.app.job.JobInfo.Builder.setImportantWhileForeground] for workers that are
         * eligible to run immediately.
         *
         * It will have effects only on API levels >= 23.
         *
         * @param markAsImportant whether to mark jobs as important
         * @return This [Builder] instance
         */
        @ExperimentalConfigurationApi
        public fun setMarkingJobsAsImportantWhileForeground(markAsImportant: Boolean): Builder {
            this.markJobsAsImportantWhileForeground = markAsImportant
            return this
        }

        /**
         * Sets whether WorkManager persists jobs with JobScheduler instead of rescheduling them on
         * boot.
         *
         * When `true`, jobs are scheduled with [android.app.job.JobInfo.Builder.setPersisted] and
         * the `BOOT_COMPLETED` receiver is disabled unless there is unfinished work with
         * [Constraints.contentUriTriggers], which JobScheduler cannot persist.
         *
         * * Requires `android.permission.RECEIVE_BOOT_COMPLETED`, which WorkManager declares in its
         *   manifest; JobScheduler rejects persisted jobs without it. If the permission is removed
         *   from the merged manifest, this option has no effect: WorkManager logs a warning and
         *   schedules non-persisted jobs, which are lost on reboot and rescheduled only when the
         *   app process next starts.
         * * Changing this value takes effect on the next initialization: existing JobScheduler jobs
         *   whose persistence does not match are cancelled and rescheduled.
         * * WorkManager no longer initializes on boot, so boot-time cleanup (e.g. resetting work
         *   interrupted by the reboot) runs when the process next starts.
         * * On API levels below 30, the first initialization after a reboot still cancels and
         *   reschedules all jobs.
         *
         * Defaults to `false`.
         *
         * @param enabled `true` to persist jobs with JobScheduler
         * @return this [Builder]
         */
        @ExperimentalConfigurationApi
        public fun setJobSchedulerPersistenceEnabled(enabled: Boolean): Builder {
            this.jobSchedulerPersistenceEnabled = enabled
            return this
        }

        /**
         * Set a [ExecutionEventListener] to run whenever work execution events occur for any
         * worker.
         *
         * These callbacks will be invoked on a thread bound to [Configuration.taskExecutor].
         *
         * @param listener [ExecutionEventListener] to set
         * @return This [Builder] instance
         */
        @SuppressLint("ExecutorRegistration") // Developer can configure taskExecutor directly
        @ExperimentalEventsApi
        public fun setExecutionEventListener(listener: ExecutionEventListener): Builder {
            this.executionEventListener = listener
            return this
        }

        /**
         * Set a [ScheduleEventListener] to run whenever work scheduling events occur for any
         * worker.
         *
         * These callbacks will be invoked on a thread bound to [Configuration.taskExecutor].
         *
         * @param listener [ScheduleEventListener] to set
         * @return This [Builder] instance
         */
        @SuppressLint("ExecutorRegistration") // Developer can configure taskExecutor directly
        @ExperimentalEventsApi
        public fun setScheduleEventListener(listener: ScheduleEventListener): Builder {
            this.scheduleEventListener = listener
            return this
        }

        /**
         * Specifies the [Tracer] that can be used by [WorkManager] to record trace spans.
         *
         * @param tracer The [Tracer] instance to be used.
         * @return This [Builder] instance
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun setTracer(tracer: Tracer): Builder {
            this.tracer = tracer
            return this
        }

        /**
         * Specifies whether WorkManager will prioritize unique constraints when scheduling with
         * JobScheduler. This is intended to reduce the risk of starvation when many jobs with
         * similar constraints are scheduled.
         *
         * @param enabled whether to enable representative jobs
         * @return This [Builder] instance
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun setRepresentativeJobsEnabled(enabled: Boolean): Builder {
            this.enableRepresentativeJobs = enabled
            return this
        }

        /**
         * Specifies whether the in-process opportunistic greedy scheduler should be enabled.
         *
         * This is enabled by default and should only be disabled for experimental purposes.
         *
         * @param enabled whether to enable the greedy scheduler
         * @return This [Builder] instance
         */
        @ExperimentalConfigurationApi
        public fun setGreedySchedulerEnabled(enabled: Boolean): Builder {
            this.enableGreedyScheduler = enabled
            return this
        }

        /**
         * Specifies whether remote worker cancellation propagation is enabled.
         *
         * Note: This flag guards the cancellation propagation fix to allow running it
         * experimentally to verify that reliability metrics remain stable before removing the flag
         * permanently.
         *
         * @param enabled `true` to enable remote worker cancellation propagation
         * @return This [Builder] instance
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun setRemoteCancellationPropagationFixEnabled(enabled: Boolean): Builder {
            this.remoteCancellationPropagationFixEnabled = enabled
            return this
        }

        /**
         * Specifies whether multiprocess isolation is enabled for [WorkManager]. When enabled,
         * every worker process owns an independent [WorkManager] instance and database, and
         * [defaultProcessName] is ignored.
         *
         * Multi-process apps opting into isolation must implement [Configuration.Provider] on their
         * [android.app.Application] (and disable the default `WorkManagerInitializer`) so worker
         * processes initialize on demand and non-worker processes can read [Configuration] without
         * constructing a local [WorkManager] instance. Explicit [WorkManager.initialize] remains
         * eager and fails fast in processes without a declared WorkManager job service.
         *
         * Note: `internal` + `@JvmSynthetic` while the feature is validated, so this function is
         * not part of the public or restricted API surface of [Configuration.Builder] and does not
         * expose a non-synthetic `Builder` setter before the public API shape is finalized.
         *
         * @param enabled `true` to enable multiprocess isolation
         * @return This [Builder] instance
         */
        @JvmSynthetic
        internal fun setProcessIsolationEnabled(enabled: Boolean): Builder {
            this.processIsolationEnabled = enabled
            return this
        }

        /**
         * Builds a [Configuration] object.
         *
         * @return A [Configuration] object with this [Builder]'s parameters.
         */
        public fun build(): Configuration {
            return Configuration(this)
        }
    }

    /**
     * A class that can provide the [Configuration] for WorkManager and allow for on-demand
     * initialization of WorkManager. To do this:
     * - Disable `androidx.work.WorkManagerInitializer` in your manifest
     * - Implement the [Configuration.Provider] interface on your [android.app.Application] class
     * - Use [`WorkManager.getInstance(Context)`](https://developer.android.com/reference/androidx/work/WorkManager#getInstance(android.content.Context))
     *   when accessing WorkManager (NOT
     *   [`WorkManager.getInstance`](https://developer.android.com/reference/androidx/work/WorkManager#getInstance()))
     *
     * Note that on-demand initialization may delay some useful features of WorkManager such as
     * automatic rescheduling of work following a crash and recovery from the application being
     * force-stopped by the user or device.
     *
     * @see WorkManager.initialize
     */
    public interface Provider {
        /** The [Configuration] used to initialize WorkManager */
        public val workManagerConfiguration: Configuration
    }

    public companion object {
        /**
         * The minimum number of system requests which can be enqueued by [WorkManager] when using
         * [android.app.job.JobScheduler] or [android.app.AlarmManager].
         */
        public const val MIN_SCHEDULER_LIMIT: Int = 20

        /** Calculates the maximum number of threads the executor should use. */
        @VisibleForTesting
        @JvmStatic
        @JvmName("calculateExecutorParallelismLimit")
        internal fun calculateExecutorParallelismLimit(): Int {
            // This value is the same as the core pool size for AsyncTask#THREAD_POOL_EXECUTOR.
            return max(1, min(Runtime.getRuntime().availableProcessors() - 1, 4))
        }
    }
}

private val TAG = Logger.tagWithPrefix("Configuration")

internal const val DEFAULT_CONTENT_URI_TRIGGERS_WORKERS_LIMIT = 8

private fun createDefaultTracer(): Tracer {
    // Delegate to AndroidX Tracing while leaving the implementation open-ended for a pluggable
    // implementation.
    val tracer =
        object : Tracer {
            override fun isEnabled(): Boolean {
                return Trace.isEnabled()
            }

            override fun beginSection(label: String) {
                Trace.beginSection(label)
            }

            override fun endSection() {
                Trace.endSection()
            }

            override fun beginAsyncSection(methodName: String, cookie: Int) {
                Trace.beginAsyncSection(methodName, cookie)
            }

            override fun endAsyncSection(methodName: String, cookie: Int) {
                Trace.endAsyncSection(methodName, cookie)
            }
        }
    return tracer
}

private fun CoroutineContext?.asExecutor(): Executor? =
    (this?.get(ContinuationInterceptor) as? CoroutineDispatcher)?.asExecutor()
