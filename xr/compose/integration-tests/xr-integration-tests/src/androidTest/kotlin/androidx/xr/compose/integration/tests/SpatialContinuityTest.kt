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

package androidx.xr.compose.integration.tests

import android.app.Activity
import android.content.Intent
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.requestFullSpace
import androidx.xr.compose.spatial.PlanarEmbeddedSubspace
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialColumn
import androidx.xr.compose.subspace.SpatialMainPanel
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.SpatialRow
import androidx.xr.compose.subspace.layout.ExperimentalSpatialContinuityApi
import androidx.xr.compose.subspace.layout.MovePolicy
import androidx.xr.compose.subspace.layout.SpatialContinuityCapturer
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.movable
import androidx.xr.compose.subspace.layout.offset
import androidx.xr.compose.subspace.layout.onGloballyPositioned
import androidx.xr.compose.subspace.layout.spatialContinuityTarget
import androidx.xr.compose.subspace.layout.width
import androidx.xr.compose.subspace.semantics.testTag
import androidx.xr.compose.testing.onSubspaceNodeWithTag
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene
import androidx.xr.testutils.SnapshotXrSpace
import androidx.xr.testutils.XrDeviceTest
import androidx.xr.testutils.performSpatialInteraction
import androidx.xr.testutils.resetSpatialInteraction
import androidx.xr.testutils.waitForSettledSpatialTask
import androidx.xr.testutils.waitForSpatialScene
import androidx.xr.testutils.waitUntil
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/**
 * End-to-end device integration tests for Compose for XR Spatial Continuity
 * ([SubspaceModifier.spatialContinuityTarget] and [SpatialContinuityCapturer]).
 *
 * Covers:
 * - Bidirectional Full Space <-> Home Space continuity after 3D panel and 2D window moves
 * - Outgoing vs. incoming alignment when `captureContinuity(keepInFocus = false)` is used
 * - Default `SpatialMainPanel` continuity, switching between multiple targets, and
 *   [SpatialContinuityCapturer.resetContinuity]
 * - Active continuity panel removal (`onDetach` reset) across Home Space move and Full Space return
 * - Multi-Activity launch chains (`A -> B -> C`) with and without child continuity capture
 * - Layout and parent-child Subspace hierarchies (`SpatialRow` / `SpatialColumn`) preserving
 *   relative child offsets across Activity launch and back navigation
 * - Chained two-Activity continuity (`A -> B -> back to A`) and `BackHandler`
 *   [SpatialContinuityCapturer.resetContinuity] restoring caller placement
 */
@OptIn(ExperimentalSpatialContinuityApi::class)
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest
class SpatialContinuityTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var usedSpatialInteraction = false

    @get:Rule(order = 0)
    val composeTestRule = createAndroidComposeRule<SpatialContinuityTestActivityA>()

    @get:Rule(order = 1) val timeout: Timeout = Timeout.seconds(90)

    @After
    fun tearDown() {
        if (usedSpatialInteraction) {
            resetSpatialInteraction()
            usedSpatialInteraction = false
        }
        finishActivitiesOtherThan(composeTestRule.activity)
        try {
            runBlocking(Dispatchers.Main.immediate) {
                withTimeoutOrNull(SPACE_MODE_TIMEOUT) {
                    composeTestRule.activity.requestFullSpace()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        } catch (_: Throwable) {
            // Best-effort cleanup so tearDown does not mask an earlier test failure.
        }
    }

    /**
     * Scenario 1: Captures continuity on a `SpatialPanel` in Full Space, drags it right, switches
     * to Home Space (verifying the HSM main window spawns at the moved panel location), drags the
     * HSM main window left, and switches back to Full Space (verifying the `SpatialPanel` lands at
     * the moved HSM window location).
     */
    @Test
    fun spatialPanel_fsmToHsmAndBackAfterMove_preservesContinuityBothWays() {
        val capturerRef = AtomicReference<SpatialContinuityCapturer?>()

        composeTestRule.setContent {
            val capturer = remember { SpatialContinuityCapturer() }
            SideEffect { capturerRef.set(capturer) }

            HomeSpacePlaceholder("Activity A Home Space")
            Subspace {
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(300.dp)
                            .height(220.dp)
                            .spatialContinuityTarget(spatialContinuityCapturer = capturer)
                            .movable(movePolicy = MovePolicy.system(scaleWithDistance = false))
                            .testTag(TAG_TARGET_PANEL)
                ) {
                    PanelLabel("Target Panel")
                }
            }
        }
        composeTestRule.waitForIdle()

        val activity = composeTestRule.activity
        val baselineHsmPos = enterHomeSpaceAndSettle().position

        val initialFsmNode =
            singleEmbeddedPanelNode(enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 1))
        captureContinuityOnMainThread(checkNotNull(capturerRef.get()), keepInFocus = true)

        val movedRightFsmNode =
            dragEmbeddedPanelAndWait(
                activity = activity,
                panelNode = initialFsmNode,
                delta = Vector3(RIGHT_DRAG_METERS, 0f, 0f),
                minShiftMeters = MIN_DRAG_DISTANCE_METERS,
            )
        val movedRightFsmPos = movedRightFsmNode.position
        assertThat(movedRightFsmPos.x)
            .isGreaterThan(initialFsmNode.position.x + MIN_CONTINUITY_SHIFT_METERS)

        val hsmAfterRightMove = enterHomeSpaceAndSettle()
        assertWithMessage(
                "HSM window (${hsmAfterRightMove.position}) should shift right from baseline " +
                    "($baselineHsmPos) toward moved SpatialPanel ($movedRightFsmPos)"
            )
            .that((hsmAfterRightMove.position - baselineHsmPos).length)
            .isGreaterThan(MIN_CONTINUITY_SHIFT_METERS)
        assertVector3Within(
            actual = hsmAfterRightMove.position,
            expected = movedRightFsmPos,
            label = "HSM window after dragging FSM SpatialPanel right",
        )

        val movedLeftHsmNode =
            dragHomeSpaceWindowAndWait(
                activity = activity,
                windowNode = hsmAfterRightMove,
                delta = Vector3(OPPOSITE_LEFT_DRAG_METERS, 0f, 0f),
                minShiftMeters = MIN_OPPOSITE_DRAG_DISTANCE_METERS,
            )
        val movedLeftHsmPos = movedLeftHsmNode.position
        assertThat(movedLeftHsmPos.x)
            .isLessThan(hsmAfterRightMove.position.x - MIN_OPPOSITE_X_SEPARATION_METERS)

        enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 1)
        val targetEntity = fetchSubspaceEntity(TAG_TARGET_PANEL)
        waitUntil("Returning to Full Space aligns active keepInFocus target with Activity origin") {
            readEntityPoseInActivitySpace(targetEntity).translation.length < TRANSFORM_EPSILON
        }

        val returnedFsmPos = waitForSingleEmbeddedPanelNode(activity).position
        assertVector3Within(
            actual = returnedFsmPos,
            expected = movedLeftHsmPos,
            label = "Returned FSM SpatialPanel after dragging HSM window left",
        )
    }

    /**
     * Scenario 2: Verifies `captureContinuity(keepInFocus = false)` still uses the associated
     * offset `SpatialPanel` as the outgoing continuity target when switching to Home Space, while
     * incoming space updates on returning to Full Space align the `Subspace` center (`OriginPanel`)
     * with the moved Home Space window rather than centering the offset panel.
     */
    @Test
    fun keepInFocusFalse_fsmToHsmAndBack_usesPanelForOutgoingButAlignsOriginOnReturn() {
        val capturerRef = AtomicReference<SpatialContinuityCapturer?>()

        composeTestRule.setContent {
            val capturer = remember { SpatialContinuityCapturer() }
            SideEffect { capturerRef.set(capturer) }

            HomeSpacePlaceholder("KeepInFocus False Host")
            Subspace {
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(220.dp).height(180.dp).testTag(TAG_ORIGIN_PANEL)
                ) {
                    PanelLabel("Origin Panel")
                }
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(220.dp)
                            .height(180.dp)
                            .offset(x = metersToDp(PANEL_OFFSET_METERS))
                            .spatialContinuityTarget(spatialContinuityCapturer = capturer)
                            .testTag(TAG_TARGET_PANEL)
                ) {
                    PanelLabel("Offset Target")
                }
            }
        }
        composeTestRule.waitForIdle()

        val activity = composeTestRule.activity
        val baselineHsmPos = enterHomeSpaceAndSettle().position

        enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 2)
        val originEntity = fetchSubspaceEntity(TAG_ORIGIN_PANEL)
        val targetEntity = fetchSubspaceEntity(TAG_TARGET_PANEL)

        val originWorldInitial = waitForEmbeddedPanelMatchingEntity(activity, originEntity).position
        val targetWorldInitial = waitForEmbeddedPanelMatchingEntity(activity, targetEntity).position
        assertThat(targetWorldInitial.x - originWorldInitial.x)
            .isGreaterThan(MIN_PANEL_WORLD_SEPARATION_METERS)

        captureContinuityOnMainThread(checkNotNull(capturerRef.get()), keepInFocus = false)

        val hsmNode = enterHomeSpaceAndSettle()
        assertThat((hsmNode.position - baselineHsmPos).length)
            .isGreaterThan(MIN_CONTINUITY_SHIFT_METERS)
        assertVector3Within(
            actual = hsmNode.position,
            expected = targetWorldInitial,
            label = "Outgoing HSM window with keepInFocus = false",
        )

        val movedHsmPos =
            dragHomeSpaceWindowAndWait(
                    activity = activity,
                    windowNode = hsmNode,
                    delta = Vector3(OPPOSITE_LEFT_DRAG_METERS, 0f, 0f),
                    minShiftMeters = MIN_OPPOSITE_DRAG_DISTANCE_METERS,
                )
                .position

        enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 2)
        val returnedOriginWorld =
            waitForEmbeddedPanelMatchingEntity(
                    hostActivity = activity,
                    entity = originEntity,
                    expectedWorldPos = movedHsmPos,
                )
                .position
        val returnedTargetWorld =
            waitForEmbeddedPanelMatchingEntity(activity, targetEntity).position
        composeTestRule.waitForIdle()

        assertVector3Within(
            actual = returnedOriginWorld,
            expected = movedHsmPos,
            label = "Returned OriginPanel with keepInFocus = false",
        )
        assertThat(returnedTargetWorld.x - returnedOriginWorld.x)
            .isGreaterThan(MIN_PANEL_WORLD_SEPARATION_METERS)

        val originActivityPose = readEntityPoseInActivitySpace(originEntity)
        val unscaledTargetOffset = unscaledRelativeOffsetFrom(originEntity, targetEntity)
        assertWithMessage(
                "With keepInFocus = false, Subspace origin panel (${originActivityPose.translation}) " +
                    "should remain centered at ActivitySpace origin"
            )
            .that(originActivityPose.translation.length)
            .isWithin(TRANSFORM_EPSILON)
            .of(0f)
        assertWithMessage(
                "With keepInFocus = false, unscaled offset target panel (${unscaledTargetOffset.x}) " +
                    "should keep its +${PANEL_OFFSET_METERS}m offset from Subspace center"
            )
            .that(unscaledTargetOffset.x)
            .isWithin(LAYOUT_OFFSET_TOLERANCE_METERS)
            .of(PANEL_OFFSET_METERS)
    }

    /**
     * Scenario 3: Verifies default continuity uses `SpatialMainPanel`, calling
     * [SpatialContinuityCapturer.captureContinuity] on Left vs. Right `SpatialPanel`s dynamically
     * switches the active continuity target, and [SpatialContinuityCapturer.resetContinuity]
     * restores `SpatialMainPanel` as the active continuity target.
     */
    @Test
    fun multipleTargetsAndReset_switchesBetweenMainPanelAndSpatialPanels() {
        val sessionRef = AtomicReference<Session?>()
        val leftCapturerRef = AtomicReference<SpatialContinuityCapturer?>()
        val rightCapturerRef = AtomicReference<SpatialContinuityCapturer?>()

        composeTestRule.setContent {
            val session = LocalSession.current
            val leftCapturer = remember { SpatialContinuityCapturer() }
            val rightCapturer = remember { SpatialContinuityCapturer() }
            SideEffect {
                sessionRef.set(session)
                leftCapturerRef.set(leftCapturer)
                rightCapturerRef.set(rightCapturer)
            }

            HomeSpacePlaceholder("Main Panel Content")
            Subspace {
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(200.dp)
                            .height(180.dp)
                            .offset(x = metersToDp(-MULTI_TARGET_SEPARATION_METERS))
                            .spatialContinuityTarget(spatialContinuityCapturer = leftCapturer)
                            .testTag(TAG_LEFT_PANEL)
                ) {
                    PanelLabel("Left Panel")
                }
                SpatialMainPanel(
                    modifier = SubspaceModifier.width(220.dp).height(180.dp).testTag(TAG_MAIN_PANEL)
                )
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(200.dp)
                            .height(180.dp)
                            .offset(x = metersToDp(MULTI_TARGET_SEPARATION_METERS))
                            .spatialContinuityTarget(spatialContinuityCapturer = rightCapturer)
                            .testTag(TAG_RIGHT_PANEL)
                ) {
                    PanelLabel("Right Panel")
                }
            }
        }
        composeTestRule.waitForIdle()

        val activity = composeTestRule.activity

        // 1. Default behavior before any captureContinuity(): SpatialMainPanel is the keyEntity.
        enterFullSpaceAndSettle(
            expectedEmbeddedPanelCount = 2,
            expectedMainPanelVisible = true,
        )
        val session = checkNotNull(sessionRef.get())
        assertThat(readKeyEntityOnMainThread(session))
            .isSameInstanceAs(session.scene.mainPanelEntity)

        val leftEntity = fetchSubspaceEntity(TAG_LEFT_PANEL)
        val mainEntity = fetchSubspaceEntity(TAG_MAIN_PANEL)
        val rightEntity = fetchSubspaceEntity(TAG_RIGHT_PANEL)

        val leftWorld1 = waitForEmbeddedPanelMatchingEntity(activity, leftEntity).position
        val mainWorld1 = waitForMainPanelMatchingEntity(activity, mainEntity).position
        val rightWorld1 = waitForEmbeddedPanelMatchingEntity(activity, rightEntity).position
        assertThat(mainWorld1.x - leftWorld1.x).isGreaterThan(MIN_PANEL_WORLD_SEPARATION_METERS)
        assertThat(rightWorld1.x - mainWorld1.x).isGreaterThan(MIN_PANEL_WORLD_SEPARATION_METERS)

        val defaultHsmPos = enterHomeSpaceAndSettle().position
        assertVector3Within(
            actual = defaultHsmPos,
            expected = mainWorld1,
            label = "Default continuity HSM window",
        )

        // 2. Capture continuity on Left SpatialPanel -> HSM window follows Left panel.
        enterFullSpaceAndSettle(
            expectedEmbeddedPanelCount = 2,
            expectedMainPanelVisible = true,
        )
        captureContinuityOnMainThread(checkNotNull(leftCapturerRef.get()), keepInFocus = true)
        val leftWorld2 = waitForEmbeddedPanelMatchingEntity(activity, leftEntity).position

        val leftHsmPos = enterHomeSpaceAndSettle().position
        assertVector3Within(
            actual = leftHsmPos,
            expected = leftWorld2,
            label = "HSM window after capturing Left SpatialPanel",
        )

        // 3. Switch active continuity to Right SpatialPanel -> HSM window shifts to Right panel.
        enterFullSpaceAndSettle(
            expectedEmbeddedPanelCount = 2,
            expectedMainPanelVisible = true,
        )
        waitUntil("Left panel aligns with Activity origin upon returning to FSM") {
            readEntityPoseInActivitySpace(leftEntity).translation.length < TRANSFORM_EPSILON
        }
        captureContinuityOnMainThread(checkNotNull(rightCapturerRef.get()), keepInFocus = true)
        val rightWorld3 = waitForEmbeddedPanelMatchingEntity(activity, rightEntity).position

        val rightHsmPos = enterHomeSpaceAndSettle().position
        assertVector3Within(
            actual = rightHsmPos,
            expected = rightWorld3,
            label = "HSM window after switching continuity to Right SpatialPanel",
        )

        // 4. Call resetContinuity(session) -> restores SpatialMainPanel as active target.
        enterFullSpaceAndSettle(
            expectedEmbeddedPanelCount = 2,
            expectedMainPanelVisible = true,
        )
        waitUntil("Right panel aligns with Activity origin upon returning to FSM") {
            readEntityPoseInActivitySpace(rightEntity).translation.length < TRANSFORM_EPSILON
        }

        resetContinuityOnMainThread(session)
        assertThat(readKeyEntityOnMainThread(session))
            .isSameInstanceAs(session.scene.mainPanelEntity)

        val mainWorld4 = waitForMainPanelMatchingEntity(activity, mainEntity).position

        val resetHsmPos = enterHomeSpaceAndSettle().position
        assertVector3Within(
            actual = resetHsmPos,
            expected = mainWorld4,
            label = "HSM window after resetContinuity restores SpatialMainPanel",
        )

        // Restore Full Space before completing so subsequent tests inherit the default FSM start
        // mode.
        enterFullSpaceAndSettle(
            expectedEmbeddedPanelCount = 2,
            expectedMainPanelVisible = true,
        )
    }

    /**
     * Scenario 4: Captures continuity on an offset `SpatialPanel` in Full Space, transitions FSM ->
     * HSM -> FSM (so the `Subspace` root is shifted while `TargetPanel` sits at the `ActivitySpace`
     * origin), removes `TargetPanel` from composition (triggering `onDetach` ->
     * [SpatialContinuityCapturer.resetContinuity], which restores `mainPanelEntity` at the shifted
     * `Subspace` center as the outgoing target), switches to HSM, drags the HSM main window, and
     * returns to FSM (verifying the `Subspace` origin / `OriginPanel` resets back to `(0, 0, 0)` in
     * `ActivitySpace` at the moved HSM window location).
     */
    @Test
    fun deleteActiveContinuityPanel_acrossHsmMoveAndFsmReturn_resetsOriginToMovedMainPanel() {
        var showTargetPanel by mutableStateOf(true)
        val sessionRef = AtomicReference<Session?>()
        val capturerRef = AtomicReference<SpatialContinuityCapturer?>()

        composeTestRule.setContent {
            val session = LocalSession.current
            val capturer = remember { SpatialContinuityCapturer() }
            SideEffect {
                sessionRef.set(session)
                capturerRef.set(capturer)
            }

            HomeSpacePlaceholder("Delete Continuity Panel Host")
            Subspace {
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(220.dp).height(180.dp).testTag(TAG_ORIGIN_PANEL)
                ) {
                    PanelLabel("Origin Panel")
                }
                if (showTargetPanel) {
                    SpatialPanel(
                        modifier =
                            SubspaceModifier.width(220.dp)
                                .height(180.dp)
                                .offset(x = metersToDp(PANEL_OFFSET_METERS))
                                .spatialContinuityTarget(spatialContinuityCapturer = capturer)
                                .testTag(TAG_TARGET_PANEL)
                    ) {
                        PanelLabel("Deletable Target Panel")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val activity = composeTestRule.activity
        val baselineHsmPos = enterHomeSpaceAndSettle().position

        enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 2)
        captureContinuityOnMainThread(checkNotNull(capturerRef.get()), keepInFocus = true)
        val originEntity = fetchSubspaceEntity(TAG_ORIGIN_PANEL)
        val targetEntity = fetchSubspaceEntity(TAG_TARGET_PANEL)
        val targetWorldInitial = waitForEmbeddedPanelMatchingEntity(activity, targetEntity).position

        // First FSM -> HSM -> FSM cycle shifts Subspace root so TargetPanel sits at Activity
        // origin, while OriginPanel (and Subspace center / mainPanelEntity) sits to its left.
        val firstHsmPos = enterHomeSpaceAndSettle().position
        assertThat((firstHsmPos - baselineHsmPos).length).isGreaterThan(MIN_CONTINUITY_SHIFT_METERS)
        assertVector3Within(
            actual = firstHsmPos,
            expected = targetWorldInitial,
            label = "First HSM window after capturing TargetPanel",
        )

        enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 2)
        waitUntil("Active TargetPanel aligns with ActivitySpace origin after first HSM -> FSM") {
            readEntityPoseInActivitySpace(targetEntity).translation.length < TRANSFORM_EPSILON
        }
        val deletedPanelWorldPos =
            waitForEmbeddedPanelMatchingEntity(activity, targetEntity).position
        val shiftedOriginWorldPos =
            waitForEmbeddedPanelMatchingEntity(activity, originEntity).position
        assertThat(deletedPanelWorldPos.x - shiftedOriginWorldPos.x)
            .isGreaterThan(MIN_PANEL_WORLD_SEPARATION_METERS)
        // Confirm OriginPanel is currently shifted away from ActivitySpace origin before deletion.
        assertThat(readEntityPoseInActivitySpace(originEntity).translation.length)
            .isGreaterThan(MIN_PANEL_WORLD_SEPARATION_METERS)

        // Delete the active TargetPanel; onDetach calls resetContinuity(session), setting
        // keyEntity = mainPanelEntity (parented to subspaceRootNode at shiftedOriginWorldPos).
        showTargetPanel = false
        composeTestRule.waitForIdle()
        composeTestRule.onSubspaceNodeWithTag(TAG_TARGET_PANEL).assertDoesNotExist()
        waitForSettledSpatialTask(
            activity = activity,
            expectedEmbeddedPanelCount = 1,
            requireFullSpace = true,
            timeout = SCENE_TIMEOUT,
        )
        val session = checkNotNull(sessionRef.get())
        assertThat(readKeyEntityOnMainThread(session))
            .isSameInstanceAs(session.scene.mainPanelEntity)
        awaitContinuityHintPropagation()

        // Switching to HSM after deletion uses the reset default continuity (Subspace center).
        val hsmAfterDelete = enterHomeSpaceAndSettle()
        assertVector3Within(
            actual = hsmAfterDelete.position,
            expected = shiftedOriginWorldPos,
            label = "HSM window after deleting active continuity panel",
        )

        // Move HSM main window to the left and return to FSM -> OriginPanel resets to (0, 0, 0) in
        // ActivitySpace and lands where the HSM main window was moved.
        val movedHsmPos =
            dragHomeSpaceWindowAndWait(
                    activity = activity,
                    windowNode = hsmAfterDelete,
                    delta = Vector3(-RIGHT_DRAG_METERS, 0f, 0f),
                    minShiftMeters = MIN_DRAG_DISTANCE_METERS,
                )
                .position

        enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 1)
        waitUntil("Returning to FSM after target deletion resets OriginPanel to Activity origin") {
            readEntityPoseInActivitySpace(originEntity).translation.length < TRANSFORM_EPSILON
        }

        val returnedOriginWorldPos = waitForSingleEmbeddedPanelNode(activity).position
        assertVector3Within(
            actual = returnedOriginWorldPos,
            expected = movedHsmPos,
            label = "Returned OriginPanel after target deletion and HSM window move",
        )
    }

    /**
     * Scenario 5: Activity A captures continuity on its `SpatialPanel`, drags right, and launches
     * Activity B (verifying B spawns at A's moved panel). Activity B drags its `SpatialPanel` left
     * *without* capturing continuity and launches Activity C (verifying C also spawns at A's panel
     * pose rather than B's moved panel). Navigating back through B to A leaves Activity A's panel
     * where A previously left it.
     */
    @Test
    fun launchActivityChainWithoutChildContinuity_inheritsCallerPoseAndPreservesCallerOnBack() {
        val capturerARef = AtomicReference<SpatialContinuityCapturer?>()

        composeTestRule.setContent {
            val capturerA = remember { SpatialContinuityCapturer() }
            SideEffect { capturerARef.set(capturerA) }

            HomeSpacePlaceholder("Activity A")
            Subspace {
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(280.dp)
                            .height(200.dp)
                            .spatialContinuityTarget(spatialContinuityCapturer = capturerA)
                            .movable(movePolicy = MovePolicy.system(scaleWithDistance = false))
                            .testTag(TAG_TARGET_PANEL)
                ) {
                    PanelLabel("Activity A Panel")
                }
            }
        }
        composeTestRule.waitForIdle()

        val activityA = composeTestRule.activity
        val initialPanelANode =
            singleEmbeddedPanelNode(enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 1))
        val initialPanelAPos = initialPanelANode.position
        captureContinuityOnMainThread(checkNotNull(capturerARef.get()), keepInFocus = true)

        val panelAMovedRightPos =
            dragEmbeddedPanelAndWait(
                    activity = activityA,
                    panelNode = initialPanelANode,
                    delta = Vector3(RIGHT_DRAG_METERS, 0f, 0f),
                    minShiftMeters = MIN_DRAG_DISTANCE_METERS,
                )
                .position

        // Launch Activity B in FSM (B does NOT call captureContinuity).
        val placedB = AtomicBoolean(false)
        val activityB =
            launchSecondaryActivity(
                caller = activityA,
                activityClass = SpatialContinuityTestActivityB::class.java,
                placedFlag = placedB,
            ) {
                Subspace {
                    SpatialPanel(
                        modifier =
                            SubspaceModifier.width(280.dp)
                                .height(200.dp)
                                .movable(movePolicy = MovePolicy.system(scaleWithDistance = false))
                                .onGloballyPositioned { placedB.set(true) }
                    ) {
                        PanelLabel("Activity B Panel")
                    }
                }
            }

        val panelBInitialNode =
            waitForInheritedEmbeddedPanelNode(
                hostActivity = activityB,
                expectedWorldPos = panelAMovedRightPos,
            )
        assertThat((panelBInitialNode.position - initialPanelAPos).length)
            .isGreaterThan(MIN_CONTINUITY_SHIFT_METERS)

        // Move Activity B's panel to the left WITHOUT calling captureContinuity().
        val panelBMovedLeftPos =
            dragEmbeddedPanelAndWait(
                    activity = activityB,
                    panelNode = panelBInitialNode,
                    delta = Vector3(OPPOSITE_LEFT_DRAG_METERS, 0f, 0f),
                    minShiftMeters = MIN_OPPOSITE_PANEL_SHIFT_METERS,
                )
                .position
        assertThat(panelBMovedLeftPos.x)
            .isLessThan(panelAMovedRightPos.x - MIN_OPPOSITE_PANEL_SHIFT_METERS)

        // Launch Activity C from Activity B -> C inherits B's unmoved default origin (= A's pose).
        val placedC = AtomicBoolean(false)
        val activityC =
            launchSecondaryActivity(
                caller = activityB,
                activityClass = SpatialContinuityTestActivityC::class.java,
                placedFlag = placedC,
            ) {
                Subspace {
                    SpatialPanel(
                        modifier =
                            SubspaceModifier.width(260.dp).height(190.dp).onGloballyPositioned {
                                placedC.set(true)
                            }
                    ) {
                        PanelLabel("Activity C Panel")
                    }
                }
            }

        waitForInheritedEmbeddedPanelNode(
            hostActivity = activityC,
            expectedWorldPos = panelAMovedRightPos,
        )

        // Finish C -> B, then B -> A; Activity A remains where A left it.
        finishAndAwaitCallerSettled(finishing = activityC, caller = activityB)
        finishAndAwaitCallerSettled(finishing = activityB, caller = activityA)

        val panelAReturnedPos = waitForSingleEmbeddedPanelNode(activityA).position
        assertVector3Within(
            actual = panelAReturnedPos,
            expected = panelAMovedRightPos,
            label =
                "Activity A panel after returning from Activity B and C without child continuity",
        )
    }

    /**
     * Scenario 6: Applies `spatialContinuityTarget` to an off-center `SpatialPanel` inside a nested
     * `SpatialRow` -> `SpatialColumn` hierarchy that also hosts a child `PlanarEmbeddedSubspace`
     * `SpatialPanel` (having parent layouts, sibling panels, and a child spatial composable).
     * Verifies Activity B spawns at the selected panel's world pose, and navigating back to
     * Activity A preserves the exact relative layout between all siblings, parents, and children.
     */
    @Test
    fun nestedLayoutHierarchy_launchActivityAndNavigateBack_spawnsAtChildAndPreservesRelativeLayout() {
        val selectedCapturerRef = AtomicReference<SpatialContinuityCapturer?>()

        composeTestRule.setContent {
            val selectedCapturer = remember { SpatialContinuityCapturer() }
            SideEffect { selectedCapturerRef.set(selectedCapturer) }

            HomeSpacePlaceholder("Hierarchy Host")
            Subspace {
                SpatialRow(modifier = SubspaceModifier.testTag(TAG_OUTER_ROW)) {
                    SpatialPanel(
                        modifier =
                            SubspaceModifier.width(metersToDp(0.24f))
                                .height(metersToDp(0.18f))
                                .testTag(TAG_LEFT_PANEL)
                    ) {
                        PanelLabel("Row Left Sibling")
                    }
                    SpatialColumn(
                        modifier =
                            SubspaceModifier.offset(x = metersToDp(0.14f))
                                .testTag(TAG_TARGET_COLUMN)
                    ) {
                        SpatialPanel(
                            modifier =
                                SubspaceModifier.width(metersToDp(0.24f))
                                    .height(metersToDp(0.14f))
                                    .spatialContinuityTarget(
                                        spatialContinuityCapturer = selectedCapturer
                                    )
                                    .testTag(TAG_UPPER_CHILD_PANEL)
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("Selected Target Panel")
                                PlanarEmbeddedSubspace {
                                    SpatialPanel(
                                        modifier =
                                            SubspaceModifier.width(metersToDp(0.12f))
                                                .height(metersToDp(0.08f))
                                                .offset(z = metersToDp(0.05f))
                                                .testTag(TAG_NESTED_SUBSPACE_PANEL)
                                    ) {
                                        PanelLabel("Nested Child Panel")
                                    }
                                }
                            }
                        }
                        SpatialPanel(
                            modifier =
                                SubspaceModifier.width(metersToDp(0.24f))
                                    .height(metersToDp(0.12f))
                                    .testTag(TAG_LOWER_CHILD_PANEL)
                        ) {
                            PanelLabel("Lower Sibling Panel")
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val activityA = composeTestRule.activity
        enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 4)

        val leftSiblingEntity = fetchSubspaceEntity(TAG_LEFT_PANEL)
        val parentColumnEntity = fetchSubspaceEntity(TAG_TARGET_COLUMN)
        val selectedTargetEntity = fetchSubspaceEntity(TAG_UPPER_CHILD_PANEL)
        val lowerSiblingEntity = fetchSubspaceEntity(TAG_LOWER_CHILD_PANEL)
        val nestedChildEntity = fetchSubspaceEntity(TAG_NESTED_SUBSPACE_PANEL)

        // Capture initial unscaled relative offsets from selectedTargetEntity in ActivitySpace
        // before continuity shift.
        val initialLeftDelta = unscaledRelativeOffsetFrom(selectedTargetEntity, leftSiblingEntity)
        val initialParentColumnDelta =
            unscaledRelativeOffsetFrom(selectedTargetEntity, parentColumnEntity)
        val initialLowerDelta = unscaledRelativeOffsetFrom(selectedTargetEntity, lowerSiblingEntity)
        val initialNestedChildDelta =
            unscaledRelativeOffsetFrom(selectedTargetEntity, nestedChildEntity)

        val leftWorldBefore =
            waitForEmbeddedPanelMatchingEntity(activityA, leftSiblingEntity).position
        val selectedWorldBefore =
            waitForEmbeddedPanelMatchingEntity(activityA, selectedTargetEntity).position
        assertThat(selectedWorldBefore.x - leftWorldBefore.x)
            .isGreaterThan(MIN_PANEL_WORLD_SEPARATION_METERS)

        captureContinuityOnMainThread(checkNotNull(selectedCapturerRef.get()), keepInFocus = true)

        val placedB = AtomicBoolean(false)
        val activityB =
            launchSecondaryActivity(
                caller = activityA,
                activityClass = SpatialContinuityTestActivityB::class.java,
                placedFlag = placedB,
            ) {
                Subspace {
                    SpatialPanel(
                        modifier =
                            SubspaceModifier.width(260.dp).height(180.dp).onGloballyPositioned {
                                placedB.set(true)
                            }
                    ) {
                        PanelLabel("Activity B From Hierarchy")
                    }
                }
            }

        waitForInheritedEmbeddedPanelNode(
            hostActivity = activityB,
            expectedWorldPos = selectedWorldBefore,
        )

        finishAndAwaitCallerSettled(
            finishing = activityB,
            caller = activityA,
            expectedCallerEmbeddedPanels = 4,
        )

        waitUntil("Selected panel stays aligned with Activity origin on return to Activity A") {
            readEntityPoseInActivitySpace(selectedTargetEntity).translation.length <
                TRANSFORM_EPSILON
        }
        val selectedWorldAfter =
            waitForEmbeddedPanelMatchingEntity(activityA, selectedTargetEntity).position
        assertVector3Within(
            actual = selectedWorldAfter,
            expected = selectedWorldBefore,
            label = "Selected hierarchy panel world pose on return to Activity A",
        )

        val returnedLeftDelta = unscaledRelativeOffsetFrom(selectedTargetEntity, leftSiblingEntity)
        val returnedParentColumnDelta =
            unscaledRelativeOffsetFrom(selectedTargetEntity, parentColumnEntity)
        val returnedLowerDelta =
            unscaledRelativeOffsetFrom(selectedTargetEntity, lowerSiblingEntity)
        val returnedNestedChildDelta =
            unscaledRelativeOffsetFrom(selectedTargetEntity, nestedChildEntity)

        assertVector3Within(
            actual = returnedLeftDelta,
            expected = initialLeftDelta,
            tolerance = LAYOUT_OFFSET_TOLERANCE_METERS,
            label = "Row left sibling relative offset from selected panel",
        )
        assertVector3Within(
            actual = returnedParentColumnDelta,
            expected = initialParentColumnDelta,
            tolerance = LAYOUT_OFFSET_TOLERANCE_METERS,
            label = "Parent column relative offset from selected panel",
        )
        assertVector3Within(
            actual = returnedLowerDelta,
            expected = initialLowerDelta,
            tolerance = LAYOUT_OFFSET_TOLERANCE_METERS,
            label = "Column lower sibling relative offset from selected panel",
        )
        assertVector3Within(
            actual = returnedNestedChildDelta,
            expected = initialNestedChildDelta,
            tolerance = LAYOUT_OFFSET_TOLERANCE_METERS,
            label = "Nested child panel relative offset from selected panel",
        )
    }

    /**
     * Scenario 7a: Activity A captures continuity on its `SpatialPanel` and drags left, then
     * launches Activity B (verifying B spawns at A's left pose). Activity B also captures
     * continuity on its `SpatialPanel` and drags right. Navigating back to Activity A repositions
     * Activity A's `SpatialPanel` to Activity B's right pose.
     */
    @Test
    fun twoActivitiesWithContinuity_navigateBack_updatesCallerPanelToCalleePose() {
        val capturerARef = AtomicReference<SpatialContinuityCapturer?>()

        composeTestRule.setContent {
            val capturerA = remember { SpatialContinuityCapturer() }
            SideEffect { capturerARef.set(capturerA) }

            HomeSpacePlaceholder("Activity A Chained")
            Subspace {
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(280.dp)
                            .height(200.dp)
                            .spatialContinuityTarget(spatialContinuityCapturer = capturerA)
                            .movable(movePolicy = MovePolicy.system(scaleWithDistance = false))
                            .testTag(TAG_TARGET_PANEL)
                ) {
                    PanelLabel("Activity A Chained Panel")
                }
            }
        }
        composeTestRule.waitForIdle()

        val activityA = composeTestRule.activity
        val initialPanelANode =
            singleEmbeddedPanelNode(enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 1))
        captureContinuityOnMainThread(checkNotNull(capturerARef.get()), keepInFocus = true)

        val panelALeftPos =
            dragEmbeddedPanelAndWait(
                    activity = activityA,
                    panelNode = initialPanelANode,
                    delta = Vector3(-RIGHT_DRAG_METERS, 0f, 0f),
                    minShiftMeters = MIN_DRAG_DISTANCE_METERS,
                )
                .position

        val capturerBRef = AtomicReference<SpatialContinuityCapturer?>()
        val placedB = AtomicBoolean(false)
        val activityB =
            launchSecondaryActivity(
                caller = activityA,
                activityClass = SpatialContinuityTestActivityB::class.java,
                placedFlag = placedB,
            ) {
                val capturerB = remember { SpatialContinuityCapturer() }
                SideEffect { capturerBRef.set(capturerB) }
                Subspace {
                    SpatialPanel(
                        modifier =
                            SubspaceModifier.width(280.dp)
                                .height(200.dp)
                                .spatialContinuityTarget(spatialContinuityCapturer = capturerB)
                                .movable(movePolicy = MovePolicy.system(scaleWithDistance = false))
                                .onGloballyPositioned { placedB.set(true) }
                    ) {
                        PanelLabel("Activity B Chained Panel")
                    }
                }
            }

        val panelBInitialNode =
            waitForInheritedEmbeddedPanelNode(
                hostActivity = activityB,
                expectedWorldPos = panelALeftPos,
            )

        captureContinuityOnMainThread(checkNotNull(capturerBRef.get()), keepInFocus = true)
        val panelBRightPos =
            dragEmbeddedPanelAndWait(
                    activity = activityB,
                    panelNode = panelBInitialNode,
                    delta = Vector3(-OPPOSITE_LEFT_DRAG_METERS, 0f, 0f),
                    minShiftMeters = MIN_OPPOSITE_PANEL_SHIFT_METERS,
                )
                .position
        assertThat(panelBRightPos.x)
            .isGreaterThan(panelALeftPos.x + MIN_OPPOSITE_X_SEPARATION_METERS)

        finishAndAwaitCallerSettled(finishing = activityB, caller = activityA)

        val panelAEntity = fetchSubspaceEntity(TAG_TARGET_PANEL)
        waitUntil("Activity A's keepInFocus panel aligns with updated Activity origin from B") {
            readEntityPoseInActivitySpace(panelAEntity).translation.length < TRANSFORM_EPSILON
        }

        val panelAReturnedPos = waitForSingleEmbeddedPanelNode(activityA).position
        assertVector3Within(
            actual = panelAReturnedPos,
            expected = panelBRightPos,
            label = "Activity A panel updated to Activity B continuity pose on back",
        )
    }

    /**
     * Scenario 7b: Activity A captures continuity and drags left -> launches Activity B -> Activity
     * B captures continuity, drags right, and launches Activity C (confirming C spawns at B's right
     * pose) -> returns to Activity B -> triggers Activity B's `BackHandler` calling
     * [SpatialContinuityCapturer.resetContinuity] before `finish()` -> verifies Activity A's panel
     * stays at A's original left pose rather than shifting to B's right pose.
     */
    @Test
    fun resetContinuityInChildActivity_afterChainedLaunch_preservesCallerLayoutOnBack() {
        val capturerARef = AtomicReference<SpatialContinuityCapturer?>()

        composeTestRule.setContent {
            val capturerA = remember { SpatialContinuityCapturer() }
            SideEffect { capturerARef.set(capturerA) }

            HomeSpacePlaceholder("Activity A Reset Chain")
            Subspace {
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(280.dp)
                            .height(200.dp)
                            .spatialContinuityTarget(spatialContinuityCapturer = capturerA)
                            .movable(movePolicy = MovePolicy.system(scaleWithDistance = false))
                            .testTag(TAG_TARGET_PANEL)
                ) {
                    PanelLabel("Activity A Reset Chain Panel")
                }
            }
        }
        composeTestRule.waitForIdle()

        val activityA = composeTestRule.activity
        val initialPanelANode =
            singleEmbeddedPanelNode(enterFullSpaceAndSettle(expectedEmbeddedPanelCount = 1))
        captureContinuityOnMainThread(checkNotNull(capturerARef.get()), keepInFocus = true)

        val panelALeftPos =
            dragEmbeddedPanelAndWait(
                    activity = activityA,
                    panelNode = initialPanelANode,
                    delta = Vector3(-RIGHT_DRAG_METERS, 0f, 0f),
                    minShiftMeters = MIN_DRAG_DISTANCE_METERS,
                )
                .position

        val sessionBRef = AtomicReference<Session?>()
        val capturerBRef = AtomicReference<SpatialContinuityCapturer?>()
        val resetExecuted = AtomicBoolean(false)
        val placedB = AtomicBoolean(false)
        val activityB =
            launchSecondaryActivity(
                caller = activityA,
                activityClass = SpatialContinuityTestActivityB::class.java,
                placedFlag = placedB,
            ) { launchedB ->
                val sessionB = LocalSession.current
                val capturerB = remember { SpatialContinuityCapturer() }
                SideEffect {
                    sessionBRef.set(sessionB)
                    capturerBRef.set(capturerB)
                }
                BackHandler {
                    launchedB.lifecycleScope.launch {
                        if (sessionB != null) {
                            SpatialContinuityCapturer.resetContinuity(sessionB)
                            resetExecuted.set(true)
                            // Allow SpatialSceneRuntime's asynchronous Node.subscribeToTransform
                            // callback on mainPanelEntity to deliver setSpatialContinuityHint
                            // before finish() triggers WMShell's CLOSE transition.
                            delay(CONTINUITY_HINT_SETTLE_MS)
                        }
                        launchedB.finish()
                    }
                }
                Subspace {
                    SpatialPanel(
                        modifier =
                            SubspaceModifier.width(280.dp)
                                .height(200.dp)
                                .spatialContinuityTarget(spatialContinuityCapturer = capturerB)
                                .movable(movePolicy = MovePolicy.system(scaleWithDistance = false))
                                .onGloballyPositioned { placedB.set(true) }
                    ) {
                        PanelLabel("Activity B With BackHandler Reset")
                    }
                }
            }

        val panelBInitialNode =
            waitForInheritedEmbeddedPanelNode(
                hostActivity = activityB,
                expectedWorldPos = panelALeftPos,
            )

        captureContinuityOnMainThread(checkNotNull(capturerBRef.get()), keepInFocus = true)
        val panelBRightPos =
            dragEmbeddedPanelAndWait(
                    activity = activityB,
                    panelNode = panelBInitialNode,
                    delta = Vector3(-OPPOSITE_LEFT_DRAG_METERS, 0f, 0f),
                    minShiftMeters = MIN_OPPOSITE_PANEL_SHIFT_METERS,
                )
                .position
        assertThat(panelBRightPos.x)
            .isGreaterThan(panelALeftPos.x + MIN_OPPOSITE_X_SEPARATION_METERS)

        // Confirm B's continuity is active by launching Activity C and verifying C spawns at B's
        // right pose.
        val placedC = AtomicBoolean(false)
        val activityC =
            launchSecondaryActivity(
                caller = activityB,
                activityClass = SpatialContinuityTestActivityC::class.java,
                placedFlag = placedC,
            ) {
                Subspace {
                    SpatialPanel(
                        modifier =
                            SubspaceModifier.width(260.dp).height(190.dp).onGloballyPositioned {
                                placedC.set(true)
                            }
                    ) {
                        PanelLabel("Activity C")
                    }
                }
            }

        waitForInheritedEmbeddedPanelNode(
            hostActivity = activityC,
            expectedWorldPos = panelBRightPos,
        )

        finishAndAwaitCallerSettled(finishing = activityC, caller = activityB)
        val sessionB = checkNotNull(sessionBRef.get())
        waitUntil(
            "Activity B's Subspace root shifts back to initial origin after returning from C"
        ) {
            readEntityPoseInActivitySpace(sessionB.scene.mainPanelEntity).translation.length >
                MIN_PANEL_WORLD_SEPARATION_METERS
        }
        composeTestRule.waitForIdle()
        val settledTaskB =
            waitForSettledSpatialTask(
                activity = activityB,
                expectedEmbeddedPanelCount = 1,
                requireFullSpace = true,
                timeout = SCENE_TIMEOUT,
            )
        val bOriginNode = checkNotNull(findActiveActivitySpaceOriginNode(settledTaskB))
        val bResetSubspaceWorldPos =
            bOriginNode.transformPointToWorld(
                readEntityPoseInActivitySpace(sessionB.scene.mainPanelEntity).translation
            )

        // Navigate back from B via BackHandler -> calls resetContinuity(sessionB) before finish().
        finishAndAwaitCallerSettled(
            finishing = activityB,
            caller = activityA,
            triggerFinish = { activityB.onBackPressedDispatcher.onBackPressed() },
        )
        assertThat(resetExecuted.get()).isTrue()

        val panelAReturnedPos = waitForSingleEmbeddedPanelNode(activityA).position
        assertVector3Within(
            actual = panelAReturnedPos,
            expected = bResetSubspaceWorldPos,
            label = "Activity A panel aligned with Activity B reset Subspace center",
        )
        // Returning from C to B at a slightly deeper radial distance updates B's distance-based
        // ActivitySpace scale (~3%), shifting B's unscaled -rootFromKeyEntity offset by ~2cm
        // relative to A's initial world pose while still keeping A at its left pose.
        assertVector3Within(
            actual = panelAReturnedPos,
            expected = panelALeftPos,
            tolerance = RADIAL_RESCALE_TOLERANCE_METERS,
            label = "Activity A panel preserved at initial left pose after child resetContinuity",
        )
    }

    // TODO(b/588531760): Add a system recenter integration test verifying that a recenter centers
    //  the active `keepInFocus` continuity target at the recentered origin while preserving
    //  relative Subspace layout once `surfaceflinger --recenter` emits OpenXR
    //  `ReferenceSpaceChangePending` / `SpaceChangeEvent` under `cpm.fake_headtracking`.

    @Composable
    private fun HomeSpacePlaceholder(label: String) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(label) }
    }

    @Composable
    private fun PanelLabel(label: String) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(label) }
    }

    @Composable
    private fun metersToDp(meters: Float): Dp {
        val session = checkNotNull(LocalSession.current) { "LocalSession must be available" }
        val density = LocalDensity.current
        return with(density) {
            session.scene.virtualPixelDensity.convertMetersToPixels(meters).toDp()
        }
    }

    /**
     * Executes [block] synchronously on the main thread, capturing any exception inside
     * `runOnMainSync` and rethrowing it on the caller thread so uncaught exceptions cannot crash
     * the instrumentation looper or skip `@After` cleanup.
     */
    private fun <T> onMainThread(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return block()
        }
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    /**
     * Requests Full Space Mode for [composeTestRule]'s host activity (bounded by
     * [SPACE_MODE_TIMEOUT]) and waits until its spatial task settles in Full Space matching
     * [expectedEmbeddedPanelCount] and [expectedMainPanelVisible].
     */
    private fun enterFullSpaceAndSettle(
        expectedEmbeddedPanelCount: Int? = null,
        expectedMainPanelVisible: Boolean? = null,
    ): SnapshotXrSpace {
        composeTestRule.requestFullSpace()
        return waitForSettledSpatialTask(
            activity = composeTestRule.activity,
            expectedEmbeddedPanelCount = expectedEmbeddedPanelCount,
            expectedMainPanelVisible = expectedMainPanelVisible,
            requireFullSpace = true,
            timeout = SCENE_TIMEOUT,
        )
    }

    /**
     * Requests Home Space Mode for [composeTestRule]'s host activity (bounded by
     * [SPACE_MODE_TIMEOUT]) and waits until its 2D task window settles in Home Space.
     */
    private fun enterHomeSpaceAndSettle(): SnapshotXrSpace {
        composeTestRule.requestHomeSpace()
        return waitForHomeSpaceTaskNode(composeTestRule.activity)
    }

    private fun captureContinuityOnMainThread(
        capturer: SpatialContinuityCapturer,
        keepInFocus: Boolean,
    ) {
        val captured = onMainThread { capturer.captureContinuity(keepInFocus = keepInFocus) }
        assertThat(captured).isTrue()
        composeTestRule.waitForIdle()
        awaitContinuityHintPropagation()
    }

    private fun resetContinuityOnMainThread(session: Session) {
        composeTestRule.runOnIdle { SpatialContinuityCapturer.resetContinuity(session) }
        awaitContinuityHintPropagation()
    }

    /**
     * Allows `SpatialSceneRuntime`'s asynchronous `Node.subscribeToTransform` callback on
     * `scheduledExecutorService` to deliver `setSpatialContinuityHint` to WindowManager before a
     * space or Activity transition snapshots `ActivityRecord`'s continuity hint.
     */
    private fun awaitContinuityHintPropagation() {
        CountDownLatch(1).await(CONTINUITY_HINT_SETTLE_MS, TimeUnit.MILLISECONDS)
    }

    private fun fetchSubspaceEntity(testTag: String): Entity {
        return checkNotNull(
            composeTestRule.onSubspaceNodeWithTag(testTag).fetchSemanticsNode().semanticsEntity
        ) {
            "Expected non-null semanticsEntity for Subspace node '$testTag'"
        }
    }

    private fun readEntityPoseInActivitySpace(entity: Entity): Pose = onMainThread {
        entity.getPose(Space.ACTIVITY)
    }

    private fun readKeyEntityOnMainThread(session: Session): Entity? = onMainThread {
        session.scene.keyEntity
    }

    /**
     * Returns [target]'s origin expressed in [reference]'s unscaled, unrotated local coordinate
     * frame, keeping relative layout offsets invariant under scale and orientation updates.
     */
    private fun unscaledRelativeOffsetFrom(reference: Entity, target: Entity): Vector3 =
        onMainThread {
            target.transformPositionTo(Vector3.Zero, reference)
        }

    /**
     * Waits until [hostActivity]'s spatial task exits Full Space, settles with its main 2D window
     * visible, and exposes a visible task window leash with world extents in CPM.
     */
    private fun waitForHomeSpaceTaskNode(hostActivity: Activity): SnapshotXrSpace {
        return checkNotNull(
            waitForSpatialScene(
                description = "Activity settled in Home Space with visible task window",
                timeout = SCENE_TIMEOUT,
                select = { scene ->
                    val task =
                        scene.findTaskByActivity(hostActivity) ?: return@waitForSpatialScene null
                    if (
                        !task.isFullSpace &&
                            task.isSettled(
                                expectedMainPanelVisible = true,
                                requireFullSpace = false,
                            )
                    ) {
                        resolveTaskWindowNode(task)
                    } else {
                        null
                    }
                },
                until = { it != null },
            )
        )
    }

    /**
     * Returns the single visible, active embedded panel leash from [settledTask], or throws if zero
     * or multiple embedded panels are present.
     */
    private fun singleEmbeddedPanelNode(settledTask: SnapshotXrSpace): SnapshotXrSpace =
        checkNotNull(visibleEmbeddedPanelNodes(settledTask).singleOrNull()) {
            "Expected exactly 1 visible embedded panel leash in settled task ${settledTask.taskId}"
        }

    /**
     * Waits until [hostActivity] settles in Full Space with exactly one visible embedded panel
     * leash and returns that panel node.
     */
    private fun waitForSingleEmbeddedPanelNode(hostActivity: Activity): SnapshotXrSpace =
        singleEmbeddedPanelNode(
            waitForSettledSpatialTask(
                activity = hostActivity,
                expectedEmbeddedPanelCount = 1,
                requireFullSpace = true,
                timeout = SCENE_TIMEOUT,
            )
        )

    /**
     * Waits until a newly launched [hostActivity] settles in Full Space with a single visible
     * embedded panel whose CPM world position matches the caller's inherited continuity
     * [expectedWorldPos] within [tolerance].
     */
    private fun waitForInheritedEmbeddedPanelNode(
        hostActivity: Activity,
        expectedWorldPos: Vector3,
        tolerance: Float = CPM_POSE_TOLERANCE_METERS,
    ): SnapshotXrSpace {
        return checkNotNull(
            waitForSpatialScene(
                description =
                    "${hostActivity.javaClass.simpleName} panel inherits continuity pose " +
                        "$expectedWorldPos (within ${tolerance}m)",
                timeout = SCENE_TIMEOUT,
                select = { scene ->
                    val task =
                        scene.findTaskByActivity(hostActivity) ?: return@waitForSpatialScene null
                    if (!task.isSettled(expectedEmbeddedPanelCount = 1, requireFullSpace = true)) {
                        return@waitForSpatialScene null
                    }
                    visibleEmbeddedPanelNodes(task).singleOrNull()
                },
                until = { node ->
                    node != null && (node.position - expectedWorldPos).length <= tolerance
                },
            )
        )
    }

    /**
     * Waits until [hostActivity] settles in Full Space and exposes an active CPM embedded panel
     * leash whose world position aligns with [entity]'s SceneCore `Space.ACTIVITY` pose transformed
     * through the active `ActivitySpace` origin node (and, when [expectedWorldPos] is non-null,
     * also lies within [expectedWorldTolerance] of [expectedWorldPos]).
     */
    private fun waitForEmbeddedPanelMatchingEntity(
        hostActivity: Activity,
        entity: Entity,
        expectedWorldPos: Vector3? = null,
        expectedWorldTolerance: Float = CPM_POSE_TOLERANCE_METERS,
    ): SnapshotXrSpace {
        return checkNotNull(
            waitForSpatialScene(
                description =
                    if (expectedWorldPos != null) {
                        "Embedded panel leash in CPM aligned with SceneCore Entity pose and " +
                            "$expectedWorldPos (within ${expectedWorldTolerance}m)"
                    } else {
                        "Embedded panel leash in CPM aligned with SceneCore Entity pose"
                    },
                timeout = SCENE_TIMEOUT,
                select = { scene ->
                    val task =
                        scene.findTaskByActivity(hostActivity) ?: return@waitForSpatialScene null
                    if (!task.isSettled(requireFullSpace = true)) return@waitForSpatialScene null
                    val originNode =
                        findActiveActivitySpaceOriginNode(task) ?: return@waitForSpatialScene null
                    val entityActivityPos = readEntityPoseInActivitySpace(entity).translation
                    val entityWorldPos = originNode.transformPointToWorld(entityActivityPos)
                    visibleEmbeddedPanelNodes(task)
                        .minByOrNull { (it.position - entityWorldPos).length }
                        ?.takeIf { node ->
                            (node.position - entityWorldPos).length <
                                ENTITY_CPM_MATCH_TOLERANCE_METERS &&
                                (expectedWorldPos == null ||
                                    (node.position - expectedWorldPos).length <=
                                        expectedWorldTolerance)
                        }
                },
                until = { it != null },
            )
        )
    }

    /**
     * Waits until [hostActivity] settles in Full Space with its main panel visible and its CPM task
     * window leash aligned with [entity]'s SceneCore `Space.ACTIVITY` pose.
     */
    private fun waitForMainPanelMatchingEntity(
        hostActivity: Activity,
        entity: Entity,
    ): SnapshotXrSpace {
        return checkNotNull(
            waitForSpatialScene(
                description = "Main panel leash in CPM aligned with SpatialMainPanel Entity pose",
                timeout = SCENE_TIMEOUT,
                select = { scene ->
                    val task =
                        scene.findTaskByActivity(hostActivity) ?: return@waitForSpatialScene null
                    if (!task.isSettled(expectedMainPanelVisible = true, requireFullSpace = true)) {
                        return@waitForSpatialScene null
                    }
                    val originNode =
                        findActiveActivitySpaceOriginNode(task) ?: return@waitForSpatialScene null
                    val entityActivityPos = readEntityPoseInActivitySpace(entity).translation
                    val expectedWorldPos = originNode.transformPointToWorld(entityActivityPos)
                    resolveTaskWindowNode(task)?.takeIf {
                        (it.position - expectedWorldPos).length < ENTITY_CPM_MATCH_TOLERANCE_METERS
                    }
                },
                until = { it != null },
            )
        )
    }

    /**
     * Waits until [hostActivity]'s single embedded panel reports [SnapshotXrSpace.isMovable] in CPM
     * (ensuring `ReformOptions` has attached before injecting drag input).
     */
    private fun waitForMovableEmbeddedPanelNode(hostActivity: Activity): SnapshotXrSpace {
        return checkNotNull(
            waitForSpatialScene(
                description = "Embedded panel becomes movable in CPM before dragging",
                timeout = SCENE_TIMEOUT,
                select = { scene ->
                    val task =
                        scene.findTaskByActivity(hostActivity) ?: return@waitForSpatialScene null
                    if (!task.isSettled(expectedEmbeddedPanelCount = 1, requireFullSpace = true)) {
                        return@waitForSpatialScene null
                    }
                    visibleEmbeddedPanelNodes(task).singleOrNull()?.takeIf { it.isMovable }
                },
                until = { it != null },
            )
        )
    }

    /**
     * Ensures [panelNode] has attached movability (`isMovable`), drags it by [delta] via spatial
     * interaction, waits until the settled panel moves by at least [minShiftMeters] and the
     * resulting `setSpatialContinuityHint` IPC propagates to WMShell, then returns the settled
     * panel node.
     */
    private fun dragEmbeddedPanelAndWait(
        activity: Activity,
        panelNode: SnapshotXrSpace,
        delta: Vector3,
        minShiftMeters: Float,
    ): SnapshotXrSpace {
        val movableNode =
            if (panelNode.isMovable) panelNode else waitForMovableEmbeddedPanelNode(activity)
        val initialPosition = movableNode.position
        usedSpatialInteraction = true
        movableNode.performSpatialInteraction { moveNodeBy(delta = delta) }
        composeTestRule.waitForIdle()
        waitForSpatialScene(
            description =
                "Embedded panel moved by at least ${minShiftMeters}m from $initialPosition",
            timeout = SCENE_TIMEOUT,
            select = { scene ->
                val task = scene.findTaskByActivity(activity) ?: return@waitForSpatialScene null
                if (!task.isSettled(expectedEmbeddedPanelCount = 1, requireFullSpace = true)) {
                    return@waitForSpatialScene null
                }
                visibleEmbeddedPanelNodes(task).singleOrNull()?.takeIf {
                    (it.position - initialPosition).length >= minShiftMeters
                }
            },
            until = { it != null },
        )
        composeTestRule.waitForIdle()
        // Allow MovableNode.onMoveEnd -> CorePanelEntity placement -> Node.subscribeToTransform ->
        // XrExtensions.setSpatialContinuityHint IPC to settle in WMShell before starting a
        // subsequent Activity or space transition.
        awaitContinuityHintPropagation()
        composeTestRule.waitForIdle()
        return waitForSingleEmbeddedPanelNode(activity)
    }

    /**
     * Ensures [windowNode] reports movability or a visible SystemUI move affordance (`DragBar`),
     * drags the Home Space window by [delta] via spatial interaction, and waits until the settled
     * Home Space window moves by at least [minShiftMeters].
     */
    private fun dragHomeSpaceWindowAndWait(
        activity: Activity,
        windowNode: SnapshotXrSpace,
        delta: Vector3,
        minShiftMeters: Float,
    ): SnapshotXrSpace {
        val movableWindowNode =
            if (windowNode.isMovable || windowNode.moveAffordanceNodes.any { it.isVisible }) {
                windowNode
            } else {
                checkNotNull(
                    waitForSpatialScene(
                        description = "Home Space window move affordance attached in CPM",
                        timeout = SCENE_TIMEOUT,
                        select = { scene ->
                            val task =
                                scene.findTaskByActivity(activity)
                                    ?: return@waitForSpatialScene null
                            if (
                                task.isFullSpace ||
                                    !task.isSettled(
                                        expectedMainPanelVisible = true,
                                        requireFullSpace = false,
                                    )
                            ) {
                                return@waitForSpatialScene null
                            }
                            resolveTaskWindowNode(task)?.takeIf { node ->
                                node.isMovable || node.moveAffordanceNodes.any { it.isVisible }
                            }
                        },
                        until = { it != null },
                    )
                )
            }
        val initialPosition = movableWindowNode.position
        usedSpatialInteraction = true
        movableWindowNode.performSpatialInteraction { moveNodeBy(delta = delta) }
        composeTestRule.waitForIdle()
        val movedNode =
            checkNotNull(
                waitForSpatialScene(
                    description =
                        "Home Space window moved by at least ${minShiftMeters}m from $initialPosition",
                    timeout = SCENE_TIMEOUT,
                    select = { scene ->
                        val task =
                            scene.findTaskByActivity(activity) ?: return@waitForSpatialScene null
                        if (
                            task.isFullSpace ||
                                !task.isSettled(
                                    expectedMainPanelVisible = true,
                                    requireFullSpace = false,
                                )
                        ) {
                            return@waitForSpatialScene null
                        }
                        resolveTaskWindowNode(task)?.takeIf {
                            (it.position - initialPosition).length >= minShiftMeters
                        }
                    },
                    until = { it != null },
                )
            )
        composeTestRule.waitForIdle()
        return movedNode
    }

    /**
     * Launches [activityClass] from [caller], waits for the Activity OPEN transition (launched
     * activity `RESUMED`, [caller] `STOPPED`, and initial 2D task settlement), attaches [content],
     * waits for Compose layout placement ([placedFlag]) and Full Space settlement with
     * [expectedEmbeddedPanelCount] embedded panels, and returns the launched Activity.
     */
    private fun <A : ComponentActivity> launchSecondaryActivity(
        caller: ComponentActivity,
        activityClass: Class<A>,
        placedFlag: AtomicBoolean,
        expectedEmbeddedPanelCount: Int = 1,
        content: @Composable (A) -> Unit,
    ): A {
        val monitor = instrumentation.addMonitor(activityClass.name, null, false)
        val launched: A =
            try {
                onMainThread { caller.startActivity(Intent(caller, activityClass)) }
                @Suppress("UNCHECKED_CAST")
                (instrumentation.waitForMonitorWithTimeout(monitor, ACTIVITY_LAUNCH_TIMEOUT_MS)
                    as? A) ?: error("Timed out waiting for ${activityClass.simpleName} launch")
            } finally {
                instrumentation.removeMonitor(monitor)
            }

        // TODO(b/592341897): Exercise setContent inside Activity.onCreate() once the WMShell
        //  CopyTransform vs. AlignForSpatialContinuity timestamp race is resolved. Until then,
        //  wait for the Activity OPEN transition (and WMShell AlignForSpatialContinuity on the
        //  task transform) to complete before attaching the new Activity's spatial scene via
        //  setContent.
        waitUntil(
            description = "${activityClass.simpleName} RESUMED and caller STOPPED",
            timeout = SCENE_TIMEOUT,
        ) {
            onMainThread {
                launched.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    !caller.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            }
        }
        waitForSettledSpatialTask(
            activity = launched,
            expectedMainPanelVisible = true,
            requireFullSpace = false,
            timeout = SCENE_TIMEOUT,
        )

        onMainThread { launched.setContent { content(launched) } }
        waitUntil(
            description = "${activityClass.simpleName} Subspace placed",
            timeout = SCENE_TIMEOUT,
        ) {
            placedFlag.get()
        }
        composeTestRule.waitForIdle()
        waitForSettledSpatialTask(
            activity = launched,
            expectedEmbeddedPanelCount = expectedEmbeddedPanelCount,
            requireFullSpace = true,
            timeout = SCENE_TIMEOUT,
        )
        return launched
    }

    /**
     * Triggers [triggerFinish] on [finishing], waits until [finishing] is destroyed and [caller]
     * returns to `RESUMED`, and waits until [caller]'s spatial task settles back in Full Space with
     * [expectedCallerEmbeddedPanels] embedded panels.
     */
    private fun finishAndAwaitCallerSettled(
        finishing: ComponentActivity,
        caller: ComponentActivity,
        expectedCallerEmbeddedPanels: Int = 1,
        triggerFinish: () -> Unit = { finishing.finish() },
    ): SnapshotXrSpace {
        onMainThread { triggerFinish() }
        waitUntil(
            description =
                "${finishing.javaClass.simpleName} DESTROYED and ${caller.javaClass.simpleName} RESUMED",
            timeout = SCENE_TIMEOUT,
        ) {
            onMainThread {
                val finishedGone =
                    finishing.isDestroyed ||
                        finishing.lifecycle.currentState == Lifecycle.State.DESTROYED
                val callerResumed = caller.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                finishedGone && callerResumed
            }
        }
        composeTestRule.waitForIdle()
        return waitForSettledSpatialTask(
            activity = caller,
            expectedEmbeddedPanelCount = expectedCallerEmbeddedPanels,
            requireFullSpace = true,
            timeout = SCENE_TIMEOUT,
        )
    }

    /**
     * Finds the latest active, visible `SpatialSceneAndActivitySpaceRootNode` in [task],
     * representing the ActivitySpace origin in CPM world coordinates.
     */
    private fun findActiveActivitySpaceOriginNode(task: SnapshotXrSpace): SnapshotXrSpace? =
        task
            .findNodes {
                it.name.contains(ACTIVITY_SPACE_NODE_NAME, ignoreCase = true) &&
                    it.isVisible &&
                    it.isActive
            }
            .lastOrNull()

    /**
     * Returns all visible, active embedded panel leashes in [task] that have non-null effective
     * surface bounds.
     */
    private fun visibleEmbeddedPanelNodes(task: SnapshotXrSpace): List<SnapshotXrSpace> =
        task.embeddedWindowLeashes.filter {
            it.isVisible && it.isActive && it.effectiveSurfaceBoundsInMeters != null
        }

    /**
     * Resolves the visible top-level task window leash with world extents for [task], preferring
     * `taskWindowLeash` over `topLevelWindowLeashes`.
     */
    private fun resolveTaskWindowNode(task: SnapshotXrSpace): SnapshotXrSpace? =
        task.taskWindowLeash?.takeIf { it.isVisible && it.worldExtents != null }
            ?: task.topLevelWindowLeashes.firstOrNull { it.isVisible && it.worldExtents != null }

    private fun assertVector3Within(
        actual: Vector3,
        expected: Vector3,
        label: String,
        tolerance: Float = CPM_POSE_TOLERANCE_METERS,
    ) {
        assertWithMessage("$label: expected $expected within ${tolerance}m, but was $actual")
            .that((actual - expected).length)
            .isWithin(tolerance)
            .of(0f)
    }

    /**
     * Finishes all non-destroyed secondary activities (other than [hostActivity]) tracked by
     * [ActivityLifecycleMonitorRegistry] and waits until all tracked secondary activities—including
     * any already finishing—reach `isDestroyed`.
     */
    private fun finishActivitiesOtherThan(hostActivity: Activity) {
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val toFinish = mutableSetOf<Activity>()
        onMainThread {
            for (stage in ACTIVE_ACTIVITY_STAGES) {
                for (candidate in monitor.getActivitiesInStage(stage)) {
                    if (candidate !== hostActivity && !candidate.isDestroyed) {
                        toFinish += candidate
                        if (!candidate.isFinishing) {
                            candidate.finish()
                        }
                    }
                }
            }
        }
        if (toFinish.isNotEmpty()) {
            try {
                waitUntil(
                    "Secondary activities destroyed during tearDown",
                    timeout = SCENE_TIMEOUT,
                ) {
                    onMainThread { toFinish.all { it.isDestroyed } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw e
            } catch (_: Throwable) {
                // Best-effort cleanup so tearDown does not mask an earlier test failure.
            }
        }
    }

    private companion object {
        const val TAG_ORIGIN_PANEL = "origin_panel"
        const val TAG_TARGET_PANEL = "target_panel"
        const val TAG_LEFT_PANEL = "left_panel"
        const val TAG_MAIN_PANEL = "main_panel"
        const val TAG_RIGHT_PANEL = "right_panel"
        const val TAG_OUTER_ROW = "outer_row"
        const val TAG_TARGET_COLUMN = "target_column"
        const val TAG_UPPER_CHILD_PANEL = "upper_child_panel"
        const val TAG_LOWER_CHILD_PANEL = "lower_child_panel"
        const val TAG_NESTED_SUBSPACE_PANEL = "nested_subspace_panel"

        const val ACTIVITY_SPACE_NODE_NAME = "SpatialSceneAndActivitySpaceRootNode"
        const val ACTIVITY_LAUNCH_TIMEOUT_MS = 8_000L
        const val CONTINUITY_HINT_SETTLE_MS = 300L

        const val RIGHT_DRAG_METERS = 0.22f
        const val OPPOSITE_LEFT_DRAG_METERS = -0.36f
        const val PANEL_OFFSET_METERS = 0.26f
        const val MULTI_TARGET_SEPARATION_METERS = 0.28f

        const val MIN_DRAG_DISTANCE_METERS = 0.10f
        const val MIN_CONTINUITY_SHIFT_METERS = 0.12f
        const val MIN_OPPOSITE_PANEL_SHIFT_METERS = 0.16f
        const val MIN_OPPOSITE_X_SEPARATION_METERS = 0.18f
        const val MIN_OPPOSITE_DRAG_DISTANCE_METERS = 0.20f
        const val MIN_PANEL_WORLD_SEPARATION_METERS = 0.20f
        const val TRANSFORM_EPSILON = 1e-3f
        const val CPM_POSE_TOLERANCE_METERS = 1e-2f
        const val LAYOUT_OFFSET_TOLERANCE_METERS = 1e-2f
        const val ENTITY_CPM_MATCH_TOLERANCE_METERS = 2e-2f
        const val RADIAL_RESCALE_TOLERANCE_METERS = 3e-2f

        val SCENE_TIMEOUT = 10.seconds
        val ACTIVE_ACTIVITY_STAGES =
            listOf(
                Stage.PRE_ON_CREATE,
                Stage.CREATED,
                Stage.STARTED,
                Stage.RESUMED,
                Stage.PAUSED,
                Stage.STOPPED,
                Stage.RESTARTED,
            )
    }
}
