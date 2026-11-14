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

package androidx.compose.foundation

import android.os.Build
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.ReusableContentHost
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class AndroidExternalSurfaceChildSurfaceHostTest {
    @get:Rule val rule = createComposeRule()

    private val surfaceDp = 48.dp
    private lateinit var rootView: View
    private val viewHosts = mutableListOf<Any>()

    @After
    fun tearDown() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && viewHosts.isNotEmpty()) {
            rule.runOnUiThread {
                var i = 0
                val count = viewHosts.size
                while (i < count) {
                    (viewHosts[i] as SurfaceControlViewHost).release()
                    i++
                }
            }
        }
    }

    @Test
    @SdkSuppress(maxSdkVersion = Build.VERSION_CODES.Q)
    fun belowApi30_runsOnSurfaceWithoutVerificationError() {
        var surfacesCreated = 0

        rule.setContent {
            rootView = LocalView.current
            AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                onSurface { _, _, _ -> surfacesCreated++ }
            }
        }

        rule.runOnIdle {
            assertNotNull(findSurfaceView())
            assertEquals(1, surfacesCreated)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun session_providesTokensDisplaySize_andAttachesPackage() {
        var scope: ChildSurfaceHostScope? = null
        var pkg: SurfaceControlViewHost.SurfacePackage? = null
        var sessions = 0

        rule.setContent {
            rootView = LocalView.current
            AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                onChildSurfaceHost {
                    sessions++
                    scope = this
                    pkg = newPackage(rootView, viewHosts)
                    setChildSurfacePackage(pkg)
                }
            }
        }

        rule.runOnIdle {
            val sv = findSurfaceView()
            val s = assertNotNull(scope)
            assertEquals(1, sessions)
            assertNotNull(s.hostToken)
            @Suppress("DEPRECATION") assertEquals(sv.hostToken, s.hostToken)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                assertNotNull(s.inputTransferToken)
                assertEquals(sv.rootSurfaceControl!!.inputTransferToken, s.inputTransferToken)
            }
            assertEquals(sv.display.displayId, s.display.displayId)
            assertEquals(IntSize(sv.width, sv.height), s.size)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertSame(pkg, sv.childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertFalse(pkg!!.isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun session_notStartedUntilLaidOutWithNonZeroSize() {
        var sessions = 0
        var currentSize by mutableStateOf(0.dp)

        rule.setContent {
            rootView = LocalView.current
            AndroidExternalSurface(modifier = Modifier.size(currentSize)) {
                onChildSurfaceHost { sessions++ }
            }
        }

        rule.runOnIdle { assertEquals(0, sessions) }

        currentSize = surfaceDp

        rule.runOnIdle { assertEquals(1, sessions) }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun setChildSurfacePackage_null_clearsAndReleases_andSurvivesSurfaceRecreation() {
        var scope: ChildSurfaceHostScope? = null
        var pkg: SurfaceControlViewHost.SurfacePackage? = null
        var surfacesCreated = 0
        var surfacesDestroyed = 0
        var sessions = 0

        rule.setContent {
            rootView = LocalView.current
            AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                onSurface { surface, _, _ ->
                    surfacesCreated++
                    surface.onDestroyed { surfacesDestroyed++ }
                }
                onChildSurfaceHost {
                    sessions++
                    scope = this
                    pkg = newPackage(rootView, viewHosts)
                    setChildSurfacePackage(pkg)
                }
            }
        }

        rule.runOnIdle {
            val sv = findSurfaceView()
            assertEquals(1, surfacesCreated)
            scope!!.setChildSurfacePackage(null)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertNull(sv.childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(pkg!!.isReleased())
            }
            rootView.rootView.visibility = View.INVISIBLE
        }

        rule.runOnIdle {
            assertEquals(1, surfacesDestroyed)
            rootView.rootView.visibility = View.VISIBLE
        }

        rule.runOnIdle {
            assertEquals(2, surfacesCreated)
            assertEquals(1, sessions)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertNull(findSurfaceView().childSurfacePackage)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun setChildSurfacePackage_replace_releasesPrevious() {
        var scope: ChildSurfaceHostScope? = null
        var pkg1: SurfaceControlViewHost.SurfacePackage? = null

        rule.setContent {
            rootView = LocalView.current
            AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                onChildSurfaceHost {
                    scope = this
                    pkg1 = newPackage(rootView, viewHosts, Color.Red)
                    setChildSurfacePackage(pkg1)
                }
            }
        }

        rule.runOnIdle {
            val sv = findSurfaceView()
            // Re-passing the same instance must be a no-op and must not release it.
            scope!!.setChildSurfacePackage(pkg1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertFalse(pkg1!!.isReleased())
            }
            val pkg2 = scope!!.newPackage(rootView, viewHosts, Color.Blue)
            scope!!.setChildSurfacePackage(pkg2)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertSame(pkg2, sv.childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(pkg1!!.isReleased())
                assertFalse(pkg2.isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun setChildSurfacePackage_alreadyReleased_clearedWithoutThrowing() {
        var scope: ChildSurfaceHostScope? = null
        var pkg: SurfaceControlViewHost.SurfacePackage? = null

        rule.setContent {
            rootView = LocalView.current
            AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                onChildSurfaceHost {
                    scope = this
                    pkg = newPackage(rootView, viewHosts)
                    setChildSurfacePackage(pkg)
                }
            }
        }

        rule.runOnIdle {
            pkg!!.release()
            scope!!.setChildSurfacePackage(null)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(pkg!!.isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun session_survivesSurfaceDestruction_packageKeptAndReshown() {
        var pkg: SurfaceControlViewHost.SurfacePackage? = null
        var sessions = 0
        var finallyCount = 0
        var surfacesCreated = 0
        var surfacesDestroyed = 0

        rule.setContent {
            rootView = LocalView.current
            AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                onSurface { surface, _, _ ->
                    surfacesCreated++
                    surface.onDestroyed { surfacesDestroyed++ }
                }
                onChildSurfaceHost {
                    sessions++
                    try {
                        pkg = newPackage(rootView, viewHosts)
                        setChildSurfacePackage(pkg)
                        awaitCancellation()
                    } finally {
                        finallyCount++
                    }
                }
            }
        }

        rule.runOnIdle {
            assertEquals(1, surfacesCreated)
            rootView.rootView.visibility = View.INVISIBLE
        }

        rule.runOnIdle {
            assertEquals(1, surfacesDestroyed)
            rootView.rootView.visibility = View.VISIBLE
        }

        rule.runOnIdle {
            assertEquals(2, surfacesCreated)
            assertEquals(1, sessions)
            assertEquals(0, finallyCount)
            val sv = findSurfaceView()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertSame(pkg, sv.childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertFalse(pkg!!.isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun setChildSurfacePackage_replaceWhileSurfaceDestroyed_releasesPrevious() {
        var scope: ChildSurfaceHostScope? = null
        var pkg1: SurfaceControlViewHost.SurfacePackage? = null
        var pkg2: SurfaceControlViewHost.SurfacePackage? = null
        var surfacesCreated = 0
        var surfacesDestroyed = 0

        rule.setContent {
            rootView = LocalView.current
            AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                onSurface { surface, _, _ ->
                    surfacesCreated++
                    surface.onDestroyed { surfacesDestroyed++ }
                }
                onChildSurfaceHost {
                    scope = this
                    pkg1 = newPackage(rootView, viewHosts, Color.Red)
                    setChildSurfacePackage(pkg1)
                }
            }
        }

        rule.runOnIdle {
            assertEquals(1, surfacesCreated)
            rootView.rootView.visibility = View.INVISIBLE
        }

        rule.runOnIdle {
            assertEquals(1, surfacesDestroyed)
            pkg2 = scope!!.newPackage(rootView, viewHosts, Color.Blue)
            scope!!.setChildSurfacePackage(pkg2)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(pkg1!!.isReleased())
            }
            rootView.rootView.visibility = View.VISIBLE
        }

        rule.runOnIdle {
            assertEquals(2, surfacesCreated)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertSame(pkg2, findSurfaceView().childSurfacePackage)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun session_cancelledWhenRemoved_releasesPackageBeforeFinally_andRejectsStaleCalls() {
        var show by mutableStateOf(true)
        var scope: ChildSurfaceHostScope? = null
        var pkg: SurfaceControlViewHost.SurfacePackage? = null
        var finallyCount = 0
        var releasedBeforeFinally: Boolean? = null

        rule.setContent {
            rootView = LocalView.current
            if (show) {
                AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                    onChildSurfaceHost {
                        scope = this
                        try {
                            pkg = newPackage(rootView, viewHosts)
                            setChildSurfacePackage(pkg)
                            awaitCancellation()
                        } finally {
                            finallyCount++
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                releasedBeforeFinally = pkg?.isReleased()
                            }
                        }
                    }
                }
            }
        }

        rule.runOnIdle { assertTrue(pkg != null) }

        show = false

        rule.runOnIdle {
            assertEquals(1, finallyCount)
            val stalePkg = scope!!.newPackage(rootView, viewHosts)
            scope!!.setChildSurfacePackage(stalePkg)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertEquals(true, releasedBeforeFinally)
                assertTrue(pkg!!.isReleased())
                assertTrue(stalePkg.isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun session_cancelledOnDeactivate_andRestartedOnReuse() {
        var active by mutableStateOf(true)
        val packages = mutableListOf<SurfaceControlViewHost.SurfacePackage>()
        var sessions = 0
        var finallyCount = 0

        rule.setContent {
            rootView = LocalView.current
            ReusableContentHost(active) {
                AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                    onChildSurfaceHost {
                        sessions++
                        try {
                            val pkg = newPackage(rootView, viewHosts)
                            packages += pkg
                            setChildSurfacePackage(pkg)
                            awaitCancellation()
                        } finally {
                            finallyCount++
                        }
                    }
                }
            }
        }

        rule.runOnIdle { assertEquals(1, sessions) }

        active = false

        rule.runOnIdle {
            assertEquals(1, finallyCount)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(packages[0].isReleased())
            }
        }

        active = true

        rule.runOnIdle {
            assertEquals(2, sessions)
            assertEquals(2, packages.size)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertSame(packages[1], findSurfaceView().childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertFalse(packages[1].isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun session_reusedOnKeyChange_unbindsOldStateAndForwardsResizeToNewState() {
        var key by mutableIntStateOf(0)
        var currentDp by mutableStateOf(surfaceDp)
        var expectedPx = 0
        val startedKeys = mutableListOf<Int>()
        val cancelledKeys = mutableListOf<Int>()
        val key1Sizes = mutableListOf<IntSize>()
        val packages = mutableListOf<SurfaceControlViewHost.SurfacePackage>()
        lateinit var firstView: SurfaceView

        rule.setContent {
            rootView = LocalView.current
            expectedPx = with(LocalDensity.current) { currentDp.toPx().roundToInt() }
            ReusableContent(key) {
                val capturedKey = key
                AndroidExternalSurface(modifier = Modifier.size(currentDp)) {
                    onChildSurfaceHost {
                        startedKeys += capturedKey
                        try {
                            val pkg = newPackage(rootView, viewHosts)
                            packages += pkg
                            setChildSurfacePackage(pkg)
                            if (capturedKey == 1) {
                                key1Sizes += size
                                onSizeChanged { key1Sizes += it }
                            }
                            awaitCancellation()
                        } finally {
                            cancelledKeys += capturedKey
                        }
                    }
                }
            }
        }

        rule.runOnIdle {
            firstView = findSurfaceView()
            assertEquals(listOf(0), startedKeys)
            assertTrue(cancelledKeys.isEmpty())
        }

        key = 1
        rule.runOnIdle {
            val reusedView = findSurfaceView()
            assertSame(firstView, reusedView)
            assertEquals(listOf(0, 1), startedKeys)
            assertEquals(listOf(0), cancelledKeys)
            assertEquals(listOf(IntSize(expectedPx, expectedPx)), key1Sizes)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(packages[0].isReleased())
                assertFalse(packages[1].isReleased())
            }
        }

        currentDp = surfaceDp * 2
        rule.runOnIdle {
            assertEquals(IntSize(expectedPx, expectedPx), key1Sizes.last())
            assertEquals(listOf(0), cancelledKeys)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun size_tracksLayoutWhenZero_andTracksSurfaceSizeWhenFixed() {
        var desiredDp by mutableStateOf(surfaceDp)
        var fixedSurfaceSize by mutableStateOf(IntSize.Zero)
        var expectedLayoutPx = 0
        val sizes = mutableListOf<IntSize>()

        rule.setContent {
            rootView = LocalView.current
            expectedLayoutPx = with(LocalDensity.current) { desiredDp.toPx().roundToInt() }
            AndroidExternalSurface(
                modifier = Modifier.size(desiredDp),
                surfaceSize = fixedSurfaceSize,
            ) {
                onChildSurfaceHost {
                    sizes += size
                    onSizeChanged { sizes += it }
                    awaitCancellation()
                }
            }
        }

        rule.runOnIdle { assertEquals(IntSize(expectedLayoutPx, expectedLayoutPx), sizes.last()) }

        desiredDp = surfaceDp * 2
        rule.runOnIdle { assertEquals(IntSize(expectedLayoutPx, expectedLayoutPx), sizes.last()) }

        fixedSurfaceSize = IntSize(24, 16)
        rule.runOnIdle { assertEquals(IntSize(24, 16), sizes.last()) }

        fixedSurfaceSize = IntSize.Zero
        rule.runOnIdle { assertEquals(IntSize(expectedLayoutPx, expectedLayoutPx), sizes.last()) }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun session_selfCancelled_clearsPackage_stopsCallbacks_andDoesNotRestartOnResize() {
        var active by mutableStateOf(true)
        var currentDp by mutableStateOf(surfaceDp)
        var scope: ChildSurfaceHostScope? = null
        val packages = mutableListOf<SurfaceControlViewHost.SurfacePackage>()
        var sessions = 0
        var finallyCount = 0
        var resizeCallbacks = 0

        rule.setContent {
            rootView = LocalView.current
            ReusableContentHost(active) {
                AndroidExternalSurface(modifier = Modifier.size(currentDp)) {
                    onChildSurfaceHost {
                        sessions++
                        scope = this
                        try {
                            val pkg = newPackage(rootView, viewHosts)
                            packages += pkg
                            setChildSurfacePackage(pkg)
                            onSizeChanged { resizeCallbacks++ }
                            awaitCancellation()
                        } finally {
                            finallyCount++
                        }
                    }
                }
            }
        }

        rule.runOnIdle {
            assertEquals(1, sessions)
            assertEquals(1, packages.size)
            scope!!.cancel()
        }

        rule.runOnIdle {
            assertEquals(1, finallyCount)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertNull(findSurfaceView().childSurfacePackage)
            }
            val stalePkg = scope!!.newPackage(rootView, viewHosts, Color.Red)
            scope!!.setChildSurfacePackage(stalePkg)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertNull(findSurfaceView().childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(packages[0].isReleased())
                assertTrue(stalePkg.isReleased())
            }
        }

        currentDp = surfaceDp * 2
        rule.runOnIdle {
            assertEquals(0, resizeCallbacks)
            assertEquals(1, sessions)
        }

        active = false
        rule.runOnIdle { assertEquals(1, sessions) }

        active = true
        rule.runOnIdle {
            assertEquals(2, sessions)
            assertEquals(2, packages.size)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertSame(packages[1], findSurfaceView().childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertFalse(packages[1].isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun setChildSurfacePackage_nullThenNewPackage_attachesReplacement() {
        var scope: ChildSurfaceHostScope? = null
        var pkg1: SurfaceControlViewHost.SurfacePackage? = null

        rule.setContent {
            rootView = LocalView.current
            AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                onChildSurfaceHost {
                    scope = this
                    pkg1 = newPackage(rootView, viewHosts, Color.Red)
                    setChildSurfacePackage(pkg1)
                }
            }
        }

        rule.runOnIdle {
            val sv = findSurfaceView()
            val s = assertNotNull(scope)
            s.setChildSurfacePackage(null)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertNull(sv.childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(pkg1!!.isReleased())
            }

            val pkg2 = s.newPackage(rootView, viewHosts, Color.Blue)
            s.setChildSurfacePackage(pkg2)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertSame(pkg2, sv.childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertFalse(pkg2.isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun session_windowDetachAndReattachWithoutReset_stopsAndRestartsSameState() {
        var inFirstSlot by mutableStateOf(true)
        val packages = mutableListOf<SurfaceControlViewHost.SurfacePackage>()
        var initCount = 0
        var sessions = 0
        var finallyCount = 0
        lateinit var firstView: SurfaceView

        rule.setContent {
            rootView = LocalView.current
            val movable = remember {
                movableContentOf {
                    AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                        initCount++
                        onChildSurfaceHost {
                            sessions++
                            try {
                                val pkg = newPackage(rootView, viewHosts)
                                packages += pkg
                                setChildSurfacePackage(pkg)
                                awaitCancellation()
                            } finally {
                                finallyCount++
                            }
                        }
                    }
                }
            }
            if (inFirstSlot) {
                Box { movable() }
            } else {
                Box { movable() }
            }
        }

        rule.runOnIdle {
            firstView = findSurfaceView()
            assertEquals(1, initCount)
            assertEquals(1, sessions)
            assertEquals(0, finallyCount)
        }

        inFirstSlot = false
        rule.runOnIdle {
            assertSame(firstView, findSurfaceView())
            assertEquals(1, initCount)
            assertEquals(2, sessions)
            assertEquals(1, finallyCount)
            assertEquals(2, packages.size)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertSame(packages[1], findSurfaceView().childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(packages[0].isReleased())
                assertFalse(packages[1].isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun session_reusedOnKeyChange_awaitsSuspendingFinally_andReusesToOnSurfaceOnly() {
        var key by mutableIntStateOf(0)
        val events = mutableListOf<String>()
        val packages = mutableListOf<SurfaceControlViewHost.SurfacePackage>()
        val cleanupGate = CompletableDeferred<Unit>()
        lateinit var firstView: SurfaceView

        rule.setContent {
            rootView = LocalView.current
            ReusableContent(key) {
                val capturedKey = key
                AndroidExternalSurface(modifier = Modifier.size(surfaceDp)) {
                    if (capturedKey < 2) {
                        onChildSurfaceHost {
                            events += "start-$capturedKey"
                            try {
                                val pkg = newPackage(rootView, viewHosts)
                                packages += pkg
                                setChildSurfacePackage(pkg)
                                awaitCancellation()
                            } finally {
                                if (capturedKey == 0) {
                                    withContext(NonCancellable) {
                                        events += "finally-0-start"
                                        cleanupGate.await()
                                        events += "finally-0-end"
                                    }
                                } else {
                                    events += "finally-$capturedKey"
                                }
                            }
                        }
                    } else {
                        onSurface { _, _, _ -> }
                    }
                }
            }
        }

        rule.runOnIdle {
            firstView = findSurfaceView()
            assertEquals(listOf("start-0"), events)
        }

        key = 1
        rule.runOnIdle {
            assertSame(firstView, findSurfaceView())
            assertEquals(listOf("start-0", "finally-0-start"), events)
        }

        cleanupGate.complete(Unit)
        rule.runOnIdle {
            assertEquals(listOf("start-0", "finally-0-start", "finally-0-end", "start-1"), events)
            assertEquals(2, packages.size)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertSame(packages[1], findSurfaceView().childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(packages[0].isReleased())
                assertFalse(packages[1].isReleased())
            }
        }

        key = 2
        rule.runOnIdle {
            assertSame(firstView, findSurfaceView())
            assertEquals(
                listOf("start-0", "finally-0-start", "finally-0-end", "start-1", "finally-1"),
                events,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                assertNull(findSurfaceView().childSurfacePackage)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                assertTrue(packages[1].isReleased())
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun onSizeChanged_edgeCases_fixedSize_zeroDp_andCallbackReplacement() {
        var desiredDp by mutableStateOf(surfaceDp)
        var fixedSurfaceSize by mutableStateOf(IntSize(24, 16))
        var expectedLayoutPx = 0
        var scope: ChildSurfaceHostScope? = null
        val firstCallbacks = mutableListOf<IntSize>()
        val secondCallbacks = mutableListOf<IntSize>()

        rule.setContent {
            rootView = LocalView.current
            expectedLayoutPx = with(LocalDensity.current) { desiredDp.toPx().roundToInt() }
            AndroidExternalSurface(
                modifier = Modifier.size(desiredDp),
                surfaceSize = fixedSurfaceSize,
            ) {
                onChildSurfaceHost {
                    scope = this
                    onSizeChanged { firstCallbacks += it }
                    awaitCancellation()
                }
            }
        }

        rule.runOnIdle {
            assertEquals(IntSize(24, 16), scope!!.size)
            assertTrue(firstCallbacks.isEmpty())
        }

        // Resizing layout while fixedSurfaceSize is non-zero must not fire onSizeChanged.
        desiredDp = surfaceDp * 2
        rule.runOnIdle {
            assertTrue(firstCallbacks.isEmpty())
            // Calling onSizeChanged again replaces the previous callback.
            scope!!.onSizeChanged { secondCallbacks += it }
        }

        fixedSurfaceSize = IntSize.Zero
        rule.runOnIdle {
            assertTrue(firstCallbacks.isEmpty())
            assertEquals(listOf(IntSize(expectedLayoutPx, expectedLayoutPx)), secondCallbacks)
        }

        // Resizing to 0.dp must not emit IntSize.Zero; returning to a different non-zero size must.
        desiredDp = 0.dp
        rule.runOnIdle { assertEquals(1, secondCallbacks.size) }

        desiredDp = surfaceDp
        rule.runOnIdle {
            assertEquals(2, secondCallbacks.size)
            assertEquals(IntSize(expectedLayoutPx, expectedLayoutPx), secondCallbacks.last())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun update_doesNotObserveSnapshotStateReadsInOnHostOrOnSizeChanged() {
        var key by mutableIntStateOf(0)
        var fixedSurfaceSize by mutableStateOf(IntSize.Zero)
        var readInHost by mutableIntStateOf(0)
        var readInSizeChanged by mutableIntStateOf(0)
        var observedHostValue = -1
        var observedSizeValue = -1

        rule.setContent {
            rootView = LocalView.current
            ReusableContent(key) {
                AndroidExternalSurface(
                    modifier = Modifier.size(surfaceDp),
                    surfaceSize = fixedSurfaceSize,
                ) {
                    onChildSurfaceHost {
                        observedHostValue = readInHost
                        onSizeChanged { observedSizeValue = readInSizeChanged }
                        awaitCancellation()
                    }
                }
            }
        }

        rule.runOnIdle { assertEquals(0, observedHostValue) }

        // Reuse in-place so bindChildHost runs synchronously inside AndroidView.update.
        key = 1
        rule.runOnIdle { assertEquals(0, observedHostValue) }

        // Update surfaceSize so onSizeChanged also runs synchronously inside AndroidView.update.
        fixedSurfaceSize = IntSize(20, 20)
        rule.runOnIdle {
            assertEquals(0, observedSizeValue)
            findSurfaceView().holder.setFixedSize(32, 32)
        }

        rule.runOnIdle { assertEquals(32, findSurfaceView().holder.surfaceFrame.width()) }

        // Mutating snapshot state read synchronously inside onHost/onSizeChanged must not trigger
        // AndroidView's update block (which would reset holder.setFixedSize back to 20).
        readInHost = 1
        readInSizeChanged = 1
        rule.runOnIdle { assertEquals(32, findSurfaceView().holder.surfaceFrame.width()) }
    }

    private fun findSurfaceView(): SurfaceView {
        fun find(view: View): SurfaceView? {
            if (view is SurfaceView) return view
            if (view is ViewGroup) {
                var i = 0
                val count = view.childCount
                while (i < count) {
                    find(view.getChildAt(i))?.let {
                        return it
                    }
                    i++
                }
            }
            return null
        }
        return assertNotNull(find(rootView.rootView))
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private fun ChildSurfaceHostScope.newPackage(
    rootView: View,
    viewHosts: MutableList<Any>,
    color: Color = Color.Green,
): SurfaceControlViewHost.SurfacePackage {
    val context = rootView.context
    val host = SurfaceControlViewHost(context, display, hostToken)
    val embeddedView = View(context).apply { setBackgroundColor(color.toArgb()) }
    host.setView(embeddedView, size.width, size.height)
    viewHosts += host
    return host.surfacePackage!!
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun SurfaceControlViewHost.SurfacePackage.isReleased(): Boolean {
    val sc: SurfaceControl? = surfaceControl
    return sc == null || !sc.isValid
}
