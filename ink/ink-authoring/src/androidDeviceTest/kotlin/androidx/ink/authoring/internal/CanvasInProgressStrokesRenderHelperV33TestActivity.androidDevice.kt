/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.authoring.internal

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.ink.authoring.ExperimentalInkLatencyDataApi
import androidx.ink.authoring.InkInProgressShape
import androidx.ink.authoring.InkInProgressShapeRenderer
import androidx.ink.brush.Brush
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokePaintAnimationClock
import java.util.concurrent.TimeUnit
import org.mockito.kotlin.mock

/** An [Activity] to support [CanvasInProgressStrokesRenderHelperV33]. */
@OptIn(ExperimentalInkAnimationApi::class, ExperimentalInkLatencyDataApi::class)
@SuppressLint("UseSdkSuppress") // SdkSuppress is on the test class.
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class CanvasInProgressStrokesRenderHelperV33TestActivity : Activity() {

    lateinit var rootView: ViewGroup
    lateinit var mainView: ViewGroup
    internal lateinit var renderHelper:
        CanvasInProgressStrokesRenderHelperV33<Brush, InkInProgressShape, Stroke>

    internal var fakeThreads = FakeThreads()

    internal val mockRenderer = mock<CanvasStrokeRenderer> {}
    internal val mockCallback = mock<InProgressStrokesRenderHelper.Callback<Stroke>> {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        rootView = FrameLayout(this)
        mainView = FrameLayout(this)
        rootView.addView(mainView)
        setContentView(rootView)

        renderHelper =
            CanvasInProgressStrokesRenderHelperV33(
                mainView = mainView,
                renderer =
                    InkInProgressShapeRenderer(
                        strokePaintAnimationClock = StrokePaintAnimationClock.STOPPED_CLOCK,
                        canvasStrokeRenderer = mockRenderer,
                    ),
                uiThreadExecutor = fakeThreads.uiThreadExecutor,
                renderThreadExecutorFactory = {
                    fakeThreads.renderThreadExecutorFactoryCallCount++
                    fakeThreads.renderThreadExecutor.apply { isShutdown = false }
                },
                getSystemElapsedTimeNanos = { fakeThreads.clock.currentTimeMillis * 1_000_000L },
            )
        renderHelper.callback = mockCallback
    }

    internal class FakeThreads {
        enum class ThreadId {
            TEST,
            UI,
            RENDER,
        }

        private var currentThreadId = ThreadId.TEST

        val clock =
            FakeClock(1000) { newTimeMillis ->
                uiThreadExecutor.onNewTime(newTimeMillis)
                renderThreadExecutor.onNewTime(newTimeMillis)
            }

        val uiThreadExecutor = FakeScheduledExecutor(ThreadId.UI)

        val renderThreadExecutor = FakeScheduledExecutor(ThreadId.RENDER)

        var renderThreadExecutorFactoryCallCount = 0

        fun uiThreadReadyTaskCount() = uiThreadExecutor.readyTaskCount()

        fun renderThreadReadyTaskCount() = renderThreadExecutor.readyTaskCount()

        fun uiThreadDelayedTaskCount() = uiThreadExecutor.delayedTaskCount()

        fun renderThreadDelayedTaskCount() = renderThreadExecutor.delayedTaskCount()

        fun renderThreadIsShutdown() = renderThreadExecutor.isShutdown

        fun runUiThreadOnce() = runFakeThreadOnce(uiThreadExecutor)

        fun runRenderThreadOnce() = runFakeThreadOnce(renderThreadExecutor)

        fun runUiThreadToIdle() = runFakeThreadToIdle(uiThreadExecutor)

        fun runRenderThreadToIdle() = runFakeThreadToIdle(renderThreadExecutor)

        fun runOnUiThread(block: () -> Unit) {
            val previousThreadId = currentThreadId
            currentThreadId = ThreadId.UI
            try {
                block()
            } finally {
                currentThreadId = previousThreadId
            }
        }

        fun runOnRenderThread(block: () -> Unit) {
            val previousThreadId = currentThreadId
            currentThreadId = ThreadId.RENDER
            try {
                block()
            } finally {
                currentThreadId = previousThreadId
            }
        }

        private fun runFakeThreadOnce(fakeThread: FakeScheduledExecutor): Boolean {
            val task = fakeThread.pollReadyTask() ?: return false
            val previousThreadId = currentThreadId
            currentThreadId = fakeThread.threadId
            try {
                task.run()
            } finally {
                currentThreadId = previousThreadId
            }
            return true
        }

        private fun runFakeThreadToIdle(fakeThread: FakeScheduledExecutor): Boolean {
            var ranAny = false
            while (runFakeThreadOnce(fakeThread)) {
                ranAny = true
            }
            return ranAny
        }

        internal inner class FakeScheduledExecutor(val threadId: ThreadId) :
            CanvasInProgressStrokesRenderHelperV33.ScheduledExecutor {
            // Platform drawAsync and SurfaceControl transaction-commit callbacks invoke execute()
            // from
            // background threads while the test pumps tasks on the UI thread.
            private val lock = Any()
            private val tasks = mutableListOf<Runnable>()
            /** Each element is a delayed runtime (in the [clock] time space) with its task. */
            private val delayedTasks = mutableListOf<Pair<Long, Runnable>>()

            override var isShutdown = false
                get() = synchronized(lock) { field }
                set(value) = synchronized(lock) { field = value }

            fun readyTaskCount() = synchronized(lock) { tasks.size }

            fun delayedTaskCount() = synchronized(lock) { delayedTasks.size }

            fun pollReadyTask(): Runnable? = synchronized(lock) { tasks.removeFirstOrNull() }

            override fun shutdown() {
                synchronized(lock) {
                    tasks.clear()
                    delayedTasks.clear()
                    isShutdown = true
                }
            }

            override fun onThread() = currentThreadId == threadId

            override fun execute(command: Runnable) {
                synchronized(lock) { tasks.add(command) }
            }

            override fun executeDelayed(
                command: Runnable,
                delayTime: Long,
                delayTimeUnit: TimeUnit,
            ) {
                if (delayTime == 0L) {
                    execute(command)
                } else {
                    synchronized(lock) {
                        delayedTasks.add(
                            Pair(
                                clock.currentTimeMillis + delayTimeUnit.toMillis(delayTime),
                                command,
                            )
                        )
                    }
                }
            }

            fun onNewTime(timeMillis: Long) {
                synchronized(lock) {
                    val potentialTasks = delayedTasks.iterator()
                    for ((taskTimeMillis, task) in potentialTasks) {
                        if (taskTimeMillis <= timeMillis) {
                            potentialTasks.remove()
                            tasks.add(task)
                        }
                    }
                }
            }
        }
    }

    internal class FakeClock(initialTimeMillis: Long, private var onNewTime: (Long) -> Unit) {
        var currentTimeMillis = initialTimeMillis
            set(value) {
                field = value
                onNewTime(field)
            }
    }
}
