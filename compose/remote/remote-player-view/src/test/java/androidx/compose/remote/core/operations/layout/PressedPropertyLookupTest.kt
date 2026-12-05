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

package androidx.compose.remote.core.operations.layout

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.player.view.RemoteComposePlayer
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A [PropertyBundleLookupOperation] reads the pressed property that [ClickModifierOperation2] keeps
 * in the property bundle of its component.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [Config.TARGET_SDK])
class PressedPropertyLookupTest {

    private val size = 200
    private lateinit var parent: FrameLayout

    @Test
    fun pressedLookup_followsThePress() {
        // Arrange.
        var pressedId = 0
        val player = createPlayer {
            pressedId = nextId()
            root {
                startBox(
                    RecordingModifier().size(100, 100).onClick(),
                    BoxLayout.START,
                    BoxLayout.TOP,
                )
                addPropertyBundleLookupOperation(pressedId, PropertyKeys.PROPERTY_PRESSED, 0)
                endBox()
            }
        }
        val state = player.document.document.remoteComposeState
        val downTime = SystemClock.uptimeMillis()

        // Act.
        val before = state.getInteger(pressedId)
        dispatch(player, MotionEvent.ACTION_DOWN, downTime, downTime)
        draw()
        val whilePressed = state.getInteger(pressedId)
        dispatch(player, MotionEvent.ACTION_UP, downTime, downTime + 10L)
        draw()
        val afterRelease = state.getInteger(pressedId)

        // Assert.
        assertThat(before).isEqualTo(0)
        assertThat(whilePressed).isEqualTo(1)
        assertThat(afterRelease).isEqualTo(0)
    }

    private fun createPlayer(buildDocument: RemoteComposeWriter.() -> Unit): RemoteComposePlayer {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val unifiedPointerInput = RemoteComposeWriter.hTag(Header.FEATURE_UNIFIED_POINTER_INPUT, 1)
        val profile =
            Profile(CoreDocument.DOCUMENT_API_LEVEL, profileMask, RcPlatformServices.None) {
                displayInfo,
                p,
                _ ->
                RemoteComposeWriter(
                    p,
                    RemoteComposeBuffer(),
                    RemoteComposeWriter.hTag(Header.DOC_WIDTH, displayInfo.width),
                    RemoteComposeWriter.hTag(Header.DOC_HEIGHT, displayInfo.height),
                    RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
                    unifiedPointerInput,
                )
            }
        val writer =
            RemoteComposeWriter(
                profile,
                RemoteComposeBuffer(),
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, size),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, size),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
                unifiedPointerInput,
            )
        writer.buildDocument()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        parent = FrameLayout(activity)
        val player = RemoteComposePlayer(activity)
        player.setDocument(writer.encodeToByteArray())
        parent.addView(player, FrameLayout.LayoutParams(size, size))
        activity.setContentView(parent)
        draw()
        return player
    }

    /** Measures, lays out and draws the player, as a frame does. */
    private fun draw() {
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, size, size)
        parent.draw(Canvas(Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)))
    }

    private fun dispatch(view: View, action: Int, downTime: Long, eventTime: Long) {
        val event = MotionEvent.obtain(downTime, eventTime, action, 25f, 35f, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }
}
