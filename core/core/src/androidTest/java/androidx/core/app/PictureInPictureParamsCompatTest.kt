/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.core.app

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.annotation.RequiresApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class PictureInPictureParamsCompatTest {

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun toPictureInPictureParams_api26() {
        val pipParamsCompat = PictureInPictureParamsCompat(aspectRatio = Rational(21, 9))

        assertThat(pipParamsCompat.toPictureInPictureParams()).isNotNull()
        assertThat(pipParamsCompat.aspectRatio).isEqualTo(Rational(21, 9))
    }

    @SdkSuppress(minSdkVersion = 33)
    @Test
    fun toPictureInPictureParams_api33() {
        val pipParamsCompat =
            PictureInPictureParamsCompat(
                aspectRatio = Rational(21, 9),
                sourceRectHint = Rect(0, 0, 100, 100),
                isEnabled = true,
                isSeamlessResizeEnabled = true,
            )

        assertThat(pipParamsCompat.toPictureInPictureParams()).isNotNull()
        assertThat(pipParamsCompat.aspectRatio).isEqualTo(Rational(21, 9))
        assertThat(pipParamsCompat.sourceRectHint).isEqualTo(Rect(0, 0, 100, 100))
        assertThat(pipParamsCompat.isEnabled).isTrue()
        assertThat(pipParamsCompat.isSeamlessResizeEnabled).isTrue()
        assertThat(pipParamsCompat.actions).isEmpty()

        val pipParams: PictureInPictureParams = pipParamsCompat.toPictureInPictureParams()
        assertThat(pipParams.aspectRatio).isEqualTo(Rational(21, 9))
        assertThat(pipParams.sourceRectHint).isEqualTo(Rect(0, 0, 100, 100))
        assertThat(pipParams.isAutoEnterEnabled).isTrue()
        assertThat(pipParams.isSeamlessResizeEnabled).isTrue()
        assertThat(pipParams.actions).isEmpty()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun builder_setActionsWithPrimaryAction() {
        val action1 = Api26Helper.createFakeAction("action1")
        val action2 = Api26Helper.createFakeAction("action2")
        val actions = listOf(action1, action2)

        val params = PictureInPictureParamsCompat.Builder().setActions(actions, action1).build()

        assertThat(params.actions).isEqualTo(actions)
        assertThat(params.primaryAction).isEqualTo(action1)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun builder_setActionsSingleArg_clearsPriorPrimaryAction() {
        val action1 = Api26Helper.createFakeAction("action1")
        val action2 = Api26Helper.createFakeAction("action2")

        val params =
            PictureInPictureParamsCompat.Builder()
                .setActions(listOf(action1, action2), action1)
                .setActions(listOf(action2))
                .build()

        assertThat(params.actions).containsExactly(action2)
        assertThat(params.primaryAction).isNull()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun builder_setActionsWithInvalidPrimaryAction_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            val action1 = Api26Helper.createFakeAction("action1")
            val action2 = Api26Helper.createFakeAction("action2")
            PictureInPictureParamsCompat.Builder().setActions(listOf(action1), action2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            val action1 = Api26Helper.createFakeAction("action1")
            PictureInPictureParamsCompat.Builder().setActions(emptyList(), action1)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun builder_setOverlayActions() {
        val action1 = Api26Helper.createFakeAction("overlay1")
        val action2 = Api26Helper.createFakeAction("overlay2")
        val overlayActions = listOf(action1, action2)

        val paramsWithPrimary =
            PictureInPictureParamsCompat.Builder()
                .setOverlayActions(overlayActions, action1)
                .build()
        assertThat(paramsWithPrimary.overlayActions).isEqualTo(overlayActions)
        assertThat(paramsWithPrimary.primaryOverlayAction).isEqualTo(action1)

        val paramsWithNullPrimary =
            PictureInPictureParamsCompat.Builder().setOverlayActions(overlayActions, null).build()
        assertThat(paramsWithNullPrimary.overlayActions).isEqualTo(overlayActions)
        assertThat(paramsWithNullPrimary.primaryOverlayAction).isNull()

        val clearedParams =
            PictureInPictureParamsCompat.Builder().setOverlayActions(emptyList(), null).build()
        assertThat(clearedParams.overlayActions).isEmpty()
        assertThat(clearedParams.primaryOverlayAction).isNull()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun builder_setOverlayActionsWithInvalidPrimaryOverlayAction_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            val action1 = Api26Helper.createFakeAction("overlay1")
            val action2 = Api26Helper.createFakeAction("overlay2")
            PictureInPictureParamsCompat.Builder().setOverlayActions(listOf(action1), action2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            val action1 = Api26Helper.createFakeAction("overlay1")
            PictureInPictureParamsCompat.Builder().setOverlayActions(emptyList(), action1)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun toPictureInPictureParams_withPrimaryAndOverlayActions() {
        val action1 = Api26Helper.createFakeAction("action1")
        val action2 = Api26Helper.createFakeAction("action2")
        val overlay1 = Api26Helper.createFakeAction("overlay1")
        val overlay2 = Api26Helper.createFakeAction("overlay2")
        val actions = listOf(action1, action2)
        val overlayActions = listOf(overlay1, overlay2)

        val params =
            PictureInPictureParamsCompat.Builder()
                .setActions(actions, action1)
                .setOverlayActions(overlayActions, overlay2)
                .build()

        val platformParams = params.toPictureInPictureParams()
        assertThat(platformParams).isNotNull()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            assertThat(platformParams.actions).isEqualTo(actions)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private object Api26Helper {
        fun createFakeAction(title: String): RemoteAction {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val intent = Intent("TEST_ACTION_$title")
            val pendingIntent =
                PendingIntent.getBroadcast(
                    context,
                    title.hashCode(),
                    intent,
                    PendingIntent.FLAG_IMMUTABLE,
                )
            return RemoteAction(
                Icon.createWithContentUri("content://uri/$title"),
                title,
                "description",
                pendingIntent,
            )
        }
    }
}
