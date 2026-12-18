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

package androidx.compose.remote.player.view.platform;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.compose.remote.core.CompanionOperation;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.RcProfiles;
import androidx.compose.remote.core.RemoteClock;
import androidx.compose.remote.core.RemoteComposeBuffer;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.SystemClock;
import androidx.compose.remote.core.focus.FocusManager;
import androidx.compose.remote.core.operations.Header;
import androidx.compose.remote.core.operations.RootContentBehavior;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.PropertyKeys;
import androidx.compose.remote.core.operations.layout.managers.BoxLayout;
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout;
import androidx.compose.remote.core.operations.layout.managers.RowLayout;
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection;
import androidx.compose.remote.creation.RemoteComposeWriter;
import androidx.compose.remote.creation.RemoteComposeWriterAndroid;
import androidx.compose.remote.creation.actions.FocusAction;
import androidx.compose.remote.creation.modifiers.RecordingModifier;
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices;
import androidx.compose.remote.player.core.RemoteDocument;
import androidx.compose.remote.player.view.RemoteComposePlayer;
import androidx.compose.remote.player.view.accessibility.platform.AndroidxRemoteComposeTouchHelper;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class RemoteComposeViewTest {

    private static final long VSYNC_INTERVAL_NANOS = 16_666_667L;
    private static final float FLOAT_TOLERANCE = 1e-4f;

    @Test
    public void doFrame_systemClock_usesChoreographerFrameTimeForAnimationTimeAndDelta() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);
        view.setDocument(new RemoteDocument(new CoreDocument(RemoteClock.SYSTEM)));
        view.layout(0, 0, 100, 100);

        Bitmap bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        long startNanos = view.mStart;
        RemoteContext remoteContext = view.getRemoteContext();

        // Simulate a Client-Side Render-Ahead onset burst of 3 back-to-back frames where
        // Choreographer frameTimeNanos advances by one VSYNC interval per frame without waiting
        // for wall-clock System.nanoTime() to elapse.
        long frame1Nanos = startNanos + VSYNC_INTERVAL_NANOS;
        view.mFrameCallback.doFrame(frame1Nanos);
        view.onDraw(canvas);
        long currentTime1 = remoteContext.currentTime;

        float expectedTime1 = VSYNC_INTERVAL_NANOS * 1E-9f;
        assertEquals(expectedTime1, view.getAnimationTime(), FLOAT_TOLERANCE);
        assertEquals(
                expectedTime1,
                remoteContext.getFloat(RemoteContext.ID_ANIMATION_TIME),
                FLOAT_TOLERANCE);

        long frame2Nanos = startNanos + 2 * VSYNC_INTERVAL_NANOS;
        view.mFrameCallback.doFrame(frame2Nanos);
        view.onDraw(canvas);
        long currentTime2 = remoteContext.currentTime;

        float expectedTime2 = (2 * VSYNC_INTERVAL_NANOS) * 1E-9f;
        float expectedDelta = VSYNC_INTERVAL_NANOS * 1E-9f;
        assertEquals(expectedTime2, view.getAnimationTime(), FLOAT_TOLERANCE);
        assertEquals(
                expectedTime2,
                remoteContext.getFloat(RemoteContext.ID_ANIMATION_TIME),
                FLOAT_TOLERANCE);
        assertEquals(
                expectedDelta,
                remoteContext.getFloat(RemoteContext.ID_ANIMATION_DELTA_TIME),
                FLOAT_TOLERANCE);
        assertEquals(16.67, (double) (currentTime2 - currentTime1), 2.5);

        long frame3Nanos = startNanos + 3 * VSYNC_INTERVAL_NANOS;
        view.mFrameCallback.doFrame(frame3Nanos);
        view.onDraw(canvas);
        long currentTime3 = remoteContext.currentTime;

        float expectedTime3 = (3 * VSYNC_INTERVAL_NANOS) * 1E-9f;
        assertEquals(expectedTime3, view.getAnimationTime(), FLOAT_TOLERANCE);
        assertEquals(
                expectedTime3,
                remoteContext.getFloat(RemoteContext.ID_ANIMATION_TIME),
                FLOAT_TOLERANCE);
        assertEquals(
                expectedDelta,
                remoteContext.getFloat(RemoteContext.ID_ANIMATION_DELTA_TIME),
                FLOAT_TOLERANCE);
        assertEquals(16.67, (double) (currentTime3 - currentTime2), 2.5);
    }

    @Test
    public void onDraw_customClock_usesClockNanoTimeInsteadOfChoreographerFrameTime() {
        Context context = ApplicationProvider.getApplicationContext();
        final long[] fakeNanoTime = {1_000_000_000L};
        RemoteClock baseSnapshotClock =
                new SystemClock(Clock.fixed(Instant.ofEpochMilli(1_000L), ZoneOffset.UTC));
        RemoteClock customClock =
                new RemoteClock() {
                    @Override
                    public long millis() {
                        return fakeNanoTime[0] / 1_000_000L;
                    }

                    @Override
                    public long nanoTime() {
                        return fakeNanoTime[0];
                    }

                    @Override
                    public @NonNull String getZoneId() {
                        return "UTC";
                    }

                    @Override
                    public @NonNull TimeSnapshot snapshot(@Nullable Long millis) {
                        return baseSnapshotClock.snapshot(millis);
                    }
                };

        RemoteComposeView view = new RemoteComposeView(context);
        view.setDocument(new RemoteDocument(new CoreDocument(customClock)));
        view.layout(0, 0, 100, 100);

        Bitmap bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        // Even if mFrameCallback.doFrame is invoked with a different timestamp, custom clock
        // documents must continue to use customClock.nanoTime().
        fakeNanoTime[0] = 1_500_000_000L;
        view.mFrameCallback.doFrame(9_000_000_000L);
        view.onDraw(canvas);

        assertEquals(0.5f, view.getAnimationTime(), FLOAT_TOLERANCE);
        assertEquals(
                0.5f,
                view.getRemoteContext().getFloat(RemoteContext.ID_ANIMATION_TIME),
                FLOAT_TOLERANCE);
    }

    @Test
    public void tabKeyTap_callsFocusManagerMoveFocusAndAdvancesFocusedProperty() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);

        // Non-focusable document keeps view non-focusable and ignores TAB
        view.setDocument(new RemoteDocument(new CoreDocument(RemoteClock.SYSTEM)));
        assertThat(view.isFocusable()).isFalse();
        assertThat(view.hasFocusableComponents()).isFalse();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isFalse();

        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;
        RemoteComposeBuffer buffer = new RemoteComposeBuffer();
        Operations.UniqueIntMap<CompanionOperation> map =
                Operations.getOperations(CoreDocument.DOCUMENT_API_LEVEL, profileMask);
        buffer.setVersion(CoreDocument.DOCUMENT_API_LEVEL, profileMask, map.keySet());
        buffer.setVersion(CoreDocument.DOCUMENT_API_LEVEL, profileMask, map);

        int lookup1 = 50;
        int lookup2 = 51;
        buffer.addRootStart();
        buffer.addColumnStart(1, -1, 0, 0, 0f);
        buffer.addContentStart();

        buffer.addBoxStart(2, -1, 0, 0);
        buffer.addPropertyBundleModifierOperation(
                1, 0, new int[] {PropertyKeys.FOCUSED}, new int[] {FocusManager.FOCUSED_FALSE});
        buffer.addContentStart();
        buffer.addPropertyBundleLookupOperation(lookup1, PropertyKeys.FOCUSED, 0);
        buffer.addContainerEnd();
        buffer.addContainerEnd();

        buffer.addBoxStart(3, -1, 0, 0);
        buffer.addPropertyBundleModifierOperation(
                2, 0, new int[] {PropertyKeys.FOCUSED}, new int[] {FocusManager.FOCUSED_FALSE});
        buffer.addContentStart();
        buffer.addPropertyBundleLookupOperation(lookup2, PropertyKeys.FOCUSED, 0);
        buffer.addContainerEnd();
        buffer.addContainerEnd();

        buffer.addContainerEnd();
        buffer.addContainerEnd();
        buffer.addContainerEnd();

        CoreDocument coreDoc = new CoreDocument();
        coreDoc.mProfileMask = profileMask;
        coreDoc.initFromBuffer(buffer);
        view.setDocument(new RemoteDocument(coreDoc));
        view.layout(0, 0, 200, 200);
        Canvas canvas = new Canvas(Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888));

        assertThat(view.isFocusable()).isTrue();
        assertThat(view.isFocusableInTouchMode()).isTrue();
        assertThat(view.hasFocusableComponents()).isTrue();

        RemoteContext rc = view.getRemoteContext();
        assertThat(rc.getInteger(lookup1)).isEqualTo(0);
        assertThat(rc.getInteger(lookup2)).isEqualTo(0);

        // 1st TAB tap (down + up): focuses Box 2 and persists across redraw
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        view.onDraw(canvas);
        assertThat(rc.getInteger(lookup1)).isEqualTo(1);
        assertThat(rc.getInteger(lookup2)).isEqualTo(0);

        // 2nd TAB tap (down + up): moves focus from Box 2 -> Box 3 and persists across redraw
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        view.onDraw(canvas);
        assertThat(rc.getInteger(lookup1)).isEqualTo(0);
        assertThat(rc.getInteger(lookup2)).isEqualTo(1);

        // 3rd TAB tap: wraps focus back from Box 3 -> Box 2 and persists across redraw
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        view.onDraw(canvas);
        assertThat(rc.getInteger(lookup1)).isEqualTo(1);
        assertThat(rc.getInteger(lookup2)).isEqualTo(0);
    }

    @Test
    public void shiftTabKey_movesFocusBackwardAndIgnoresModifiedKeys() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);

        int[] boxIds = new int[4];
        RemoteComposeWriterAndroid writer = createGridWriter(2, 2, -1, boxIds);

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 300, 300);
        Canvas canvas = new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        assertFocusedOnly(view, boxIds, -1);
        assertThat(view.requestFocus()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        Rect rect0 = new Rect();
        view.getFocusedRect(rect0);
        assertThat(rect0.width()).isGreaterThan(0);
        assertThat(rect0.height()).isGreaterThan(0);

        // Modified TAB (Ctrl+TAB) and modified arrow keys (Ctrl+DPAD_RIGHT) are ignored
        KeyEvent ctrlTab =
                new KeyEvent(
                        0L,
                        0L,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_TAB,
                        0,
                        KeyEvent.META_CTRL_ON);
        KeyEvent ctrlRight =
                new KeyEvent(
                        0L,
                        0L,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        0,
                        KeyEvent.META_CTRL_ON);
        assertThat(view.dispatchKeyEvent(ctrlTab)).isFalse();
        assertThat(view.dispatchKeyEvent(ctrlRight)).isFalse();
        assertFocusedOnly(view, boxIds, 0);

        // TAB advances 0 -> 1 and updates getFocusedRect
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 1);

        Rect rect1 = new Rect();
        view.getFocusedRect(rect1);
        assertThat(rect1.left).isGreaterThan(rect0.right);
        assertThat(rect1.top).isEqualTo(rect0.top);

        // Shift+TAB retreats 1 -> 0 -> wraps to 3 (even if Shift is released before TAB up)
        KeyEvent shiftTabDown =
                new KeyEvent(
                        0L,
                        0L,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_TAB,
                        0,
                        KeyEvent.META_SHIFT_ON);
        assertThat(view.dispatchKeyEvent(shiftTabDown)).isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 0);

        assertThat(view.dispatchKeyEvent(shiftTabDown)).isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 3);

        Rect rect3 = new Rect();
        view.getFocusedRect(rect3);
        assertThat(rect3.top).isGreaterThan(rect1.bottom);
        assertThat(rect3.left).isEqualTo(rect1.left);
    }

    @Test
    public void arrowKeys_moveFocusSpatiallyAndStopAtEdges() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);

        int[] boxIds = new int[4];
        RemoteComposeWriterAndroid writer = createGridWriter(2, 2, -1, boxIds);

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 300, 300);
        Canvas canvas = new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        assertFocusedOnly(view, boxIds, -1);
        assertThat(view.requestFocus()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        // Left / Up at top-left edge return false and do not wrap.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isFalse();
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 0);

        // Right moves 0 -> 1, then returns false at right edge.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isTrue();
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 1);
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 1);

        // Down moves 1 -> 3, then returns false at bottom edge.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isTrue();
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 3);
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 3);

        // Left moves 3 -> 2, Up moves 2 -> 0.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 2);

        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 0);
    }

    @Test
    public void onFocusChanged_directionalEntryFocusesAlignedComponent() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);

        int[] boxIds = new int[4];
        RemoteComposeWriterAndroid writer = createGridWriter(2, 2, -1, boxIds);

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 300, 300);
        Canvas canvas = new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        assertFocusedOnly(view, boxIds, -1);

        // Entering upward from a sibling below column 0 focuses bottom-left (Box 2).
        view.onFocusChanged(true, View.FOCUS_UP, new Rect(10, 300, 140, 350));
        assertFocusedOnly(view, boxIds, 2);

        view.onFocusChanged(false, 0, null);
        assertFocusedOnly(view, boxIds, -1);

        // Entering downward from a sibling above column 1 focuses top-right (Box 1).
        view.onFocusChanged(true, View.FOCUS_DOWN, new Rect(160, -50, 290, 0));
        assertFocusedOnly(view, boxIds, 1);

        view.onFocusChanged(false, 0, null);
        assertFocusedOnly(view, boxIds, -1);

        // Entering leftward with null previouslyFocusedRect focuses bottom-right (Box 3).
        view.onFocusChanged(true, View.FOCUS_LEFT, null);
        assertFocusedOnly(view, boxIds, 3);
    }

    @Test
    public void enterAndEscapeKeys_navigateIntoAndOutOfNestedFocusableBoxes() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);

        // 0: Outer1, 1: Child1A, 2: Child1B, 3: Outer2
        int[] boxIds = new int[] {100, 101, 102, 103};
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 360),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 220),
                        RemoteComposeWriter.hTag(Header.DOC_CONTENT_DESCRIPTION, "NestedFocusTest"),
                        RemoteComposeWriter.hTag(
                                Header.DOC_PROFILES,
                                RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL));
        writer.root(() ->
                writer.row(
                        new RecordingModifier().fillMaxSize().spacedBy(20f),
                        RowLayout.START,
                        RowLayout.TOP,
                        () -> {
                            writer.box(
                                    new RecordingModifier()
                                            .componentId(boxIds[0])
                                            .size(200, 200)
                                            .propertyBundle(
                                                    1,
                                                    0,
                                                    new int[] {PropertyKeys.FOCUSED},
                                                    new int[] {FocusManager.FOCUSED_FALSE}),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {
                                        writer.row(
                                                new RecordingModifier().padding(10).spacedBy(10f),
                                                RowLayout.START,
                                                RowLayout.TOP,
                                                () -> {
                                                    addFocusableBox(
                                                            writer,
                                                            new RecordingModifier()
                                                                    .componentId(boxIds[1])
                                                                    .size(80, 80),
                                                            2,
                                                            FocusManager.FOCUSED_FALSE);
                                                    addFocusableBox(
                                                            writer,
                                                            new RecordingModifier()
                                                                    .componentId(boxIds[2])
                                                                    .size(80, 80),
                                                            3,
                                                            FocusManager.FOCUSED_FALSE);
                                                });
                                    });
                            addFocusableBox(
                                    writer,
                                    new RecordingModifier().componentId(boxIds[3]).size(120, 200),
                                    4,
                                    FocusManager.FOCUSED_FALSE);
                        }));

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 360, 220);
        Canvas canvas = new Canvas(Bitmap.createBitmap(360, 220, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        assertFocusedOnly(view, boxIds, -1);
        assertThat(view.requestFocus()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        // Arrow RIGHT from Outer1 moves to sibling Outer2, not into Child1A/Child1B.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 3);

        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 0);

        // Esc at top-level Outer1 returns false; modified Enter is ignored.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)))
                .isFalse();
        KeyEvent ctrlEnter =
                new KeyEvent(
                        0L,
                        0L,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_ENTER,
                        0,
                        KeyEvent.META_CTRL_ON);
        assertThat(view.dispatchKeyEvent(ctrlEnter)).isFalse();
        assertFocusedOnly(view, boxIds, 0);

        // Enter enters Outer1 -> Child1A; Enter on leaf Child1A returns false.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
                .isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 1);
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
                .isFalse();

        // Arrow RIGHT moves Child1A -> Child1B; Esc exits Child1B -> Outer1.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 2);

        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)))
                .isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 0);

        // DPAD_CENTER enters Outer1 -> Child1A and BACK exits Child1A -> Outer1.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 1);

        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 0);
    }

    @Test
    public void documentWithoutPropertyBundle_keepsViewNonFocusableAndResetsOnSwitch() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;

        // Document without PropertyBundleModifierOperation
        RemoteComposeWriterAndroid nonFocusableWriter =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        nonFocusableWriter.root(() ->
                nonFocusableWriter.box(
                        new RecordingModifier().size(80, 80),
                        BoxLayout.START,
                        BoxLayout.TOP,
                        () -> {}));

        view.setDocument(new RemoteDocument(nonFocusableWriter.encodeToByteArray()));
        assertThat(view.isFocusable()).isFalse();
        assertThat(view.hasFocusableComponents()).isFalse();
        assertThat(view.getDefaultFocusHighlightEnabled()).isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isFalse();

        // Switching to a document with PropertyKeys.FOCUSED makes the view focusable and
        // disables the default highlight; switching back to a non-focusable document resets both.
        RemoteComposeWriterAndroid focusableWriter =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        focusableWriter.root(() ->
                focusableWriter.box(
                        new RecordingModifier()
                                .size(80, 80)
                                .propertyBundle(
                                        1,
                                        0,
                                        new int[] {PropertyKeys.FOCUSED},
                                        new int[] {FocusManager.FOCUSED_FALSE}),
                        BoxLayout.START,
                        BoxLayout.TOP,
                        () -> {}));

        view.setDocument(new RemoteDocument(focusableWriter.encodeToByteArray()));
        assertThat(view.isFocusable()).isTrue();
        assertThat(view.hasFocusableComponents()).isTrue();
        assertThat(view.getDefaultFocusHighlightEnabled()).isFalse();

        view.setDocument(new RemoteDocument(nonFocusableWriter.encodeToByteArray()));
        assertThat(view.isFocusable()).isFalse();
        assertThat(view.hasFocusableComponents()).isFalse();
        assertThat(view.getDefaultFocusHighlightEnabled()).isTrue();
    }

    @Test
    public void onFocusChanged_focusesFirstOrLastOnGainAndClearsOnLoss() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;

        int[] boxIds = new int[] {101, 102, 103};
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        writer.root(() ->
                writer.column(
                        new RecordingModifier().fillMaxSize(),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            for (int i = 0; i < boxIds.length; i++) {
                                addFocusableBox(
                                        writer,
                                        new RecordingModifier().componentId(boxIds[i]).size(80, 80),
                                        i + 1,
                                        FocusManager.FOCUSED_FALSE);
                            }
                        }));

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 300, 300);
        Canvas canvas = new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        assertThat(view.getDefaultFocusHighlightEnabled()).isFalse();
        assertFocusedOnly(view, boxIds, -1);

        // Gaining focus forward focuses Box 0 immediately without an extra TAB.
        view.onFocusChanged(true, View.FOCUS_FORWARD, null);
        assertFocusedOnly(view, boxIds, 0);

        // Losing focus clears Box 0.
        view.onFocusChanged(false, 0, null);
        assertFocusedOnly(view, boxIds, -1);

        // Gaining focus backward focuses the last box (Box 2) immediately.
        view.onFocusChanged(true, View.FOCUS_BACKWARD, null);
        assertFocusedOnly(view, boxIds, 2);
    }

    @Test
    public void tabKeyAtEnd_returnsFalseWhenExternalFocusableSiblingExists() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        parent.setOrientation(LinearLayout.VERTICAL);

        RemoteComposeView view = new RemoteComposeView(context);
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;
        int[] boxIds = new int[] {101, 102};
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        writer.root(() ->
                writer.column(
                        new RecordingModifier().fillMaxSize(),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            for (int i = 0; i < boxIds.length; i++) {
                                addFocusableBox(
                                        writer,
                                        new RecordingModifier().componentId(boxIds[i]).size(80, 80),
                                        i + 1,
                                        FocusManager.FOCUSED_FALSE);
                            }
                        }));

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        View externalSibling = new View(context);
        externalSibling.setFocusable(true);
        externalSibling.setFocusableInTouchMode(true);
        parent.addView(view, new LinearLayout.LayoutParams(200, 200));
        parent.addView(externalSibling, new LinearLayout.LayoutParams(200, 100));
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 300);

        assertFocusedOnly(view, boxIds, -1);
        // Focus Box 0 then advance to last box (Box 1).
        assertThat(view.requestFocus()).isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 1);

        // At last box with an external focusable sibling, TAB returns false instead of wrapping.
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        assertFocusedOnly(view, boxIds, 1);
    }

    @Test
    public void focusActionRequestAndClear_synchronizesOwnerViewFocus() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        RemoteComposeView view = new RemoteComposeView(context);
        int[] boxIds = new int[] {101, 102};
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;

        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        writer.root(() ->
                writer.column(
                        new RecordingModifier().fillMaxSize(),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            writer.box(
                                    new RecordingModifier()
                                            .componentId(300)
                                            .size(200, 60)
                                            .onClick(FocusAction.requestFocus(102)),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {});
                            writer.box(
                                    new RecordingModifier()
                                            .componentId(301)
                                            .size(200, 60)
                                            .onClick(FocusAction.clearFocus(true)),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {});
                            for (int i = 0; i < boxIds.length; i++) {
                                addFocusableBox(
                                        writer,
                                        new RecordingModifier()
                                                .componentId(boxIds[i])
                                                .size(200, 60),
                                        i + 1,
                                        FocusManager.FOCUSED_FALSE);
                            }
                        }));

        RemoteDocument doc = new RemoteDocument(writer.encodeToByteArray());
        view.setDocument(doc);
        parent.addView(view, new LinearLayout.LayoutParams(200, 300));
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 300);
        Bitmap bitmap = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));

        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(view, boxIds, -1);

        // Clicking trigger box 300 requests focus on box 102 (index 1) and acquires host View
        // focus without onFocusChanged overwriting it with index 0.
        MotionEvent down1 = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 50f, 30f, 0);
        MotionEvent up1 = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, 50f, 30f, 0);
        view.onTouchEvent(down1);
        view.onTouchEvent(up1);
        down1.recycle();
        up1.recycle();

        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 1);

        // Clicking trigger box 301 runs FocusAction.clearFocus and clears both internal and host
        // View focus.
        MotionEvent down2 = MotionEvent.obtain(20, 20, MotionEvent.ACTION_DOWN, 50f, 90f, 0);
        MotionEvent up2 = MotionEvent.obtain(20, 30, MotionEvent.ACTION_UP, 50f, 90f, 0);
        view.onTouchEvent(down2);
        view.onTouchEvent(up2);
        down2.recycle();
        up2.recycle();

        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(view, boxIds, -1);
    }

    @Test
    public void ownerFocusCallback_syncsExploreByTouchHelperVirtualFocusAndDetachesOnDocChange() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        RemoteComposeView view = new RemoteComposeView(context);
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;

        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        writer.root(() ->
                writer.column(
                        new RecordingModifier().fillMaxSize(),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            for (int i = 0; i < 2; i++) {
                                addFocusableBox(
                                        writer,
                                        new RecordingModifier().componentId(201 + i).size(200, 80),
                                        i + 1,
                                        FocusManager.FOCUSED_FALSE);
                            }
                        }));

        RemoteDocument doc1 = new RemoteDocument(writer.encodeToByteArray());
        view.setDocument(doc1);
        parent.addView(view, new LinearLayout.LayoutParams(200, 200));
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 200);

        ExploreByTouchHelper helper =
                new ExploreByTouchHelper(view) {
                    @Override
                    protected int getVirtualViewAt(float x, float y) {
                        return INVALID_ID;
                    }

                    @Override
                    protected void getVisibleVirtualViews(List<Integer> virtualViewIds) {
                        virtualViewIds.add(201);
                        virtualViewIds.add(202);
                    }

                    @Override
                    protected void onPopulateNodeForVirtualView(
                            int virtualViewId, @NonNull AccessibilityNodeInfoCompat node) {
                        node.setText("item-" + virtualViewId);
                        node.setBoundsInScreen(new Rect(0, 0, 100, 80));
                    }

                    @Override
                    protected boolean onPerformActionForVirtualView(
                            int virtualViewId, int action, @Nullable Bundle arguments) {
                        return false;
                    }
                };
        ViewCompat.setAccessibilityDelegate(view, helper);

        FocusManager fm1 = doc1.getDocument().getFocusManager();
        assertThat(fm1.getOwnerFocusCallback()).isNotNull();

        RemoteContext rc = view.getRemoteContext();
        assertThat(fm1.requestFocus(rc, 202)).isTrue();
        assertThat(helper.getKeyboardFocusedVirtualViewId()).isEqualTo(202);

        new FocusActionOperation(FocusActionOperation.MOVE_PREVIOUS)
                .runAction(rc, doc1.getDocument());
        assertThat(helper.getKeyboardFocusedVirtualViewId()).isEqualTo(201);

        new FocusActionOperation(FocusActionOperation.CLEAR).runAction(rc, doc1.getDocument());
        assertThat(helper.getKeyboardFocusedVirtualViewId())
                .isEqualTo(ExploreByTouchHelper.INVALID_ID);

        // Replacing the document detaches the previous document's OwnerFocusCallback.
        view.setDocument(new RemoteDocument(new CoreDocument(RemoteClock.SYSTEM)));
        assertThat(fm1.getOwnerFocusCallback()).isNull();
    }

    @Test
    public void clearFocus_inNonTouchModeRefocus_doesNotRefocusFirstComponent() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        // Simulate Android's non-touch-mode View.clearFocus() synchronously refocusing the sole
        // focusable view via rootViewRequestFocus() -> onFocusChanged(true, FOCUS_DOWN, null).
        RemoteComposeView view =
                new RemoteComposeView(context) {
                    @Override
                    void clearOwnerFocus() {
                        super.clearOwnerFocus();
                        requestOwnerFocus();
                    }
                };
        int[] boxIds = new int[] {101, 102};
        RemoteDocument doc = createTwoBoxDocument(101, FocusManager.FOCUSED_FALSE, 0);
        view.setDocument(doc);
        parent.addView(view, new LinearLayout.LayoutParams(200, 200));
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 200);

        RemoteContext rc = view.getRemoteContext();
        FocusManager fm = doc.getDocument().getFocusManager();
        assertThat(fm.requestFocus(rc, 102)).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 1);

        assertThat(fm.clearFocus(rc, /* forced= */ true)).isTrue();
        // Even though Android synchronously re-focused the View in non-touch mode, FocusSupport
        // must not snap internal focus back onto box 101.
        assertThat(fm.hasFocusedComponent(rc)).isFalse();
        assertFocusedOnly(view, boxIds, -1);
    }

    @Test
    public void remoteComposePlayer_replacingFocusedDocWithA11yEnabled_syncsNewHelperSafely() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        AccessibilityManager am = activity.getSystemService(AccessibilityManager.class);
        Shadows.shadowOf(am).setEnabled(true);
        try {
            TestRemoteComposePlayer player = new TestRemoteComposePlayer(activity);
            activity.setContentView(player);

            RemoteDocument doc1 = createTwoBoxDocument(101, FocusManager.FOCUSED_FALSE, 0);
            player.setDocument(doc1);
            player.measure(
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
            player.layout(0, 0, 200, 200);

            RemoteComposeView inner = player.getInnerView();
            assertThat(inner.requestFocus()).isTrue();
            assertThat(inner.isFocused()).isTrue();
            AndroidxRemoteComposeTouchHelper<?, ?, ?> helper1 =
                    (AndroidxRemoteComposeTouchHelper<?, ?, ?>)
                            ViewCompat.getAccessibilityDelegate(player);
            assertThat(helper1).isNotNull();
            assertThat(helper1.getKeyboardFocusedVirtualViewId()).isEqualTo(101);

            // Replace with a document using disjoint component IDs (501, 502) while inner retains
            // focus and Accessibility is enabled. Must not crash/abort setDocument(), and must
            // sync virtual keyboard focus onto the new document's touch helper.
            RemoteDocument doc2 = createTwoBoxDocument(501, FocusManager.FOCUSED_FALSE, 0);
            player.setDocument(doc2);

            assertThat(player.getDocument()).isSameInstanceAs(doc2);
            AndroidxRemoteComposeTouchHelper<?, ?, ?> helper2 =
                    (AndroidxRemoteComposeTouchHelper<?, ?, ?>)
                            ViewCompat.getAccessibilityDelegate(player);
            assertThat(helper2).isNotNull();
            assertThat(helper2).isNotSameInstanceAs(helper1);
            assertThat(helper2.isForDocument(doc2.getDocument())).isTrue();
            assertThat(
                            doc2.getDocument()
                                    .getFocusManager()
                                    .getFocusedComponentId(inner.getRemoteContext()))
                    .isEqualTo(501);
            assertThat(helper2.getKeyboardFocusedVirtualViewId()).isEqualTo(501);
        } finally {
            Shadows.shadowOf(am).setEnabled(false);
            controller.destroy();
        }
    }

    @Test
    public void scrollableRemoteComposePlayer_syncsAccessibilityVirtualFocus() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        try {
            TestRemoteComposePlayer player = new TestRemoteComposePlayer(activity);
            activity.setContentView(player);

            RemoteDocument doc =
                    createTwoBoxDocument(
                            601, FocusManager.FOCUSED_FALSE, RootContentBehavior.SCROLL_VERTICAL);
            player.setDocument(doc);
            player.measure(
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
            player.layout(0, 0, 200, 200);

            RemoteComposeView inner = player.getInnerView();
            assertThat(inner.getParent()).isInstanceOf(ScrollView.class);

            FocusManager fm = doc.getDocument().getFocusManager();
            assertThat(fm.requestFocus(inner.getRemoteContext(), 602)).isTrue();
            assertThat(inner.isFocused()).isTrue();

            AndroidxRemoteComposeTouchHelper<?, ?, ?> helper =
                    (AndroidxRemoteComposeTouchHelper<?, ?, ?>)
                            ViewCompat.getAccessibilityDelegate(player);
            assertThat(helper).isNotNull();
            assertThat(helper.getKeyboardFocusedVirtualViewId()).isEqualTo(602);
        } finally {
            controller.destroy();
        }
    }

    @Test
    public void unrelatedParentExploreByTouchHelper_isNotTouchedOrCorrupted() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        parent.setFocusable(true);
        parent.setFocusableInTouchMode(true);

        boolean[] parentPopulateCalled = new boolean[] {false};
        ExploreByTouchHelper parentHelper =
                new ExploreByTouchHelper(parent) {
                    @Override
                    protected int getVirtualViewAt(float x, float y) {
                        return INVALID_ID;
                    }

                    @Override
                    protected void getVisibleVirtualViews(List<Integer> virtualViewIds) {}

                    @Override
                    protected void onPopulateNodeForVirtualView(
                            int virtualViewId, @NonNull AccessibilityNodeInfoCompat node) {
                        parentPopulateCalled[0] = true;
                        node.setText("parent");
                        node.setBoundsInScreen(new Rect(0, 0, 10, 10));
                    }

                    @Override
                    protected boolean onPerformActionForVirtualView(
                            int virtualViewId, int action, @Nullable Bundle arguments) {
                        return false;
                    }
                };
        ViewCompat.setAccessibilityDelegate(parent, parentHelper);

        RemoteComposeView view = new RemoteComposeView(context);
        RemoteDocument doc = createTwoBoxDocument(701, FocusManager.FOCUSED_FALSE, 0);
        view.setDocument(doc);
        parent.addView(view, new LinearLayout.LayoutParams(200, 200));
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 200);

        FocusManager fm = doc.getDocument().getFocusManager();
        assertThat(fm.requestFocus(view.getRemoteContext(), 701)).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, new int[] {701, 702}, 0);
        assertThat(parentHelper.getKeyboardFocusedVirtualViewId())
                .isEqualTo(ExploreByTouchHelper.INVALID_ID);
        assertThat(parentPopulateCalled[0]).isFalse();
    }

    @Test
    public void ownerFocusCallback_unregistersOnDetachAndDoesNotClobberSharedDocumentView() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteDocument sharedDoc = createTwoBoxDocument(801, FocusManager.FOCUSED_FALSE, 0);
        FocusManager fm = sharedDoc.getDocument().getFocusManager();

        RemoteComposeView viewA = new RemoteComposeView(context);
        viewA.setDocument(sharedDoc);
        FocusManager.OwnerFocusCallback callbackA = fm.getOwnerFocusCallback();
        assertThat(callbackA).isNotNull();

        // Detaching viewA clears its callback; re-attaching re-registers a callback.
        viewA.onViewDetachedFromWindow(viewA);
        assertThat(fm.getOwnerFocusCallback()).isNull();
        viewA.onViewAttachedToWindow(viewA);
        assertThat(fm.getOwnerFocusCallback()).isNotNull();

        // Binding sharedDoc to viewB installs viewB's callback; subsequently detaching or
        // changing viewA's document must NOT clobber viewB's live callback.
        RemoteComposeView viewB = new RemoteComposeView(context);
        viewB.setDocument(sharedDoc);
        FocusManager.OwnerFocusCallback callbackB = fm.getOwnerFocusCallback();
        assertThat(callbackB).isNotNull();

        viewA.onViewDetachedFromWindow(viewA);
        assertThat(fm.getOwnerFocusCallback()).isSameInstanceAs(callbackB);

        viewA.setDocument(new RemoteDocument(new CoreDocument(RemoteClock.SYSTEM)));
        assertThat(fm.getOwnerFocusCallback()).isSameInstanceAs(callbackB);

        // RemoteComposePlayer.setDocument(null) detaches the callback and prevents a later
        // detach/re-attach from re-registering it on the cleared document.
        TestRemoteComposePlayer player = new TestRemoteComposePlayer(context);
        player.setDocument(sharedDoc);
        assertThat(fm.getOwnerFocusCallback()).isNotNull();
        assertThat(fm.getOwnerFocusCallback()).isNotSameInstanceAs(callbackB);
        player.setDocument((RemoteDocument) null);
        assertThat(fm.getOwnerFocusCallback()).isNull();
        RemoteComposeView inner = player.getInnerView();
        assertThat(inner.hasFocusableComponents()).isFalse();
        assertThat(inner.isFocusable()).isFalse();

        inner.onViewDetachedFromWindow(inner);
        inner.onViewAttachedToWindow(inner);
        assertThat(fm.getOwnerFocusCallback()).isNull();
        assertThat(inner.hasFocusableComponents()).isFalse();

        // Setting a new document re-enables callback registration and focusability.
        RemoteDocument newDoc = createTwoBoxDocument(861, FocusManager.FOCUSED_FALSE, 0);
        player.setDocument(newDoc);
        assertThat(newDoc.getDocument().getFocusManager().getOwnerFocusCallback()).isNotNull();
        assertThat(inner.hasFocusableComponents()).isTrue();
        assertThat(inner.isFocusable()).isTrue();
    }

    @Test
    public void a11yVirtualFocus_staysSyncedOnRequestFocusAndHiddenClearFocus() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        int[] invalidateCount = new int[] {0};
        RemoteComposeView view =
                new RemoteComposeView(context) {
                    @Override
                    public void invalidate() {
                        invalidateCount[0]++;
                        super.invalidate();
                    }
                };
        int[] boxIds = new int[] {901, 902};
        RemoteDocument doc = createTwoBoxDocument(901, FocusManager.FOCUSED_FALSE, 0);
        view.setDocument(doc);
        parent.addView(view, new LinearLayout.LayoutParams(200, 200));
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 200);
        view.draw(new Canvas(Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)));

        ExploreByTouchHelper helper = createSimpleTouchHelper(view, 901, 902);
        ViewCompat.setAccessibilityDelegate(view, helper);

        FocusManager fm = doc.getDocument().getFocusManager();
        RemoteContext rc = view.getRemoteContext();

        // Document starts unfocused.
        assertThat(view.isFocused()).isFalse();
        assertThat(fm.hasFocusedComponent(rc)).isFalse();
        assertThat(fm.getFocusedComponentId(rc)).isEqualTo(-1);
        assertFocusedOnly(view, boxIds, -1);
        assertThat(helper.getKeyboardFocusedVirtualViewId())
                .isEqualTo(ExploreByTouchHelper.INVALID_ID);

        // Host View gaining focus focuses component 901 via FocusManager and syncs virtual focus.
        assertThat(view.requestFocus()).isTrue();
        assertThat(fm.getFocusedComponentId(rc)).isEqualTo(901);
        assertFocusedOnly(view, boxIds, 0);
        assertThat(helper.getKeyboardFocusedVirtualViewId()).isEqualTo(901);

        // Requesting focus on the already-focused component 901 does not trigger a redundant
        // invalidation since FocusManager already notified the callback.
        invalidateCount[0] = 0;
        assertThat(fm.requestFocus(rc, 901)).isTrue();
        assertThat(invalidateCount[0]).isEqualTo(0);

        // Hiding all focus targets and calling clearFocus() still clears virtual focus in
        // ExploreByTouchHelper.
        doc.getDocument().getComponent(901).mScheduledVisibility = Component.Visibility.GONE;
        doc.getDocument().getComponent(902).mScheduledVisibility = Component.Visibility.GONE;
        assertThat(fm.clearFocus(rc)).isFalse();
        assertThat(helper.getKeyboardFocusedVirtualViewId())
                .isEqualTo(ExploreByTouchHelper.INVALID_ID);
        assertThat(view.isFocused()).isFalse();
    }

    @Test
    public void focusActionMoveFocus_movesToExternalViewsIn1DAnd2DDirections() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        LinearLayout outer = new LinearLayout(activity);
        outer.setOrientation(LinearLayout.VERTICAL);

        // Non-touch-mode focusable Buttons (like Material 3 IconButtons / standard Android Buttons)
        // around the RemoteComposeView.
        Button topButton = new Button(activity);
        topButton.setFocusable(true);
        topButton.setFocusableInTouchMode(false);

        LinearLayout middleRow = new LinearLayout(activity);
        middleRow.setOrientation(LinearLayout.HORIZONTAL);

        Button leftButton = new Button(activity);
        leftButton.setFocusable(true);
        leftButton.setFocusableInTouchMode(false);

        RemoteComposeView view = new RemoteComposeView(activity);
        int[] boxIds = new int[4];
        RemoteComposeWriterAndroid writer = createGridWriter(2, 2, -1, boxIds);
        RemoteDocument doc = new RemoteDocument(writer.encodeToByteArray());
        view.setDocument(doc);

        Button rightButton = new Button(activity);
        rightButton.setFocusable(true);
        rightButton.setFocusableInTouchMode(false);

        Button bottomButton = new Button(activity);
        bottomButton.setFocusable(true);
        bottomButton.setFocusableInTouchMode(false);

        middleRow.addView(leftButton, new LinearLayout.LayoutParams(100, 300));
        middleRow.addView(view, new LinearLayout.LayoutParams(300, 300));
        middleRow.addView(rightButton, new LinearLayout.LayoutParams(100, 300));

        outer.addView(topButton, new LinearLayout.LayoutParams(500, 100));
        outer.addView(middleRow, new LinearLayout.LayoutParams(500, 300));
        outer.addView(bottomButton, new LinearLayout.LayoutParams(500, 100));

        activity.setContentView(outer);
        outer.measure(
                View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY));
        outer.layout(0, 0, 500, 500);
        view.draw(new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)));

        CoreDocument coreDoc = doc.getDocument();
        FocusManager fm = coreDoc.getFocusManager();
        RemoteContext rc = view.getRemoteContext();

        // 1) First box focused -> PREVIOUS moves focus to the view before RemoteComposeView.
        assertThat(view.isInTouchMode()).isTrue();
        assertThat(fm.moveFocus(rc, FocusDirection.NEXT)).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 0);
        new FocusActionOperation(FocusActionOperation.MOVE_PREVIOUS).runAction(rc, coreDoc);
        assertThat(view.isInTouchMode()).isFalse();
        assertThat(leftButton.isFocused()).isTrue();
        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(view, boxIds, -1);

        // 2) Last box focused -> NEXT moves focus to the view after RemoteComposeView.
        assertThat(fm.moveFocus(rc, FocusDirection.PREVIOUS)).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 3);
        new FocusActionOperation(FocusActionOperation.MOVE_NEXT).runAction(rc, coreDoc);
        assertThat(rightButton.isFocused()).isTrue();
        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(view, boxIds, -1);

        // 3) Top-left box focused -> UP moves to topButton; LEFT moves to leftButton.
        assertThat(fm.moveFocus(rc, FocusDirection.NEXT)).isTrue();
        assertFocusedOnly(view, boxIds, 0);
        new FocusActionOperation(FocusActionOperation.MOVE_UP).runAction(rc, coreDoc);
        assertThat(topButton.isFocused()).isTrue();
        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(view, boxIds, -1);

        assertThat(fm.moveFocus(rc, FocusDirection.NEXT)).isTrue();
        assertFocusedOnly(view, boxIds, 0);
        new FocusActionOperation(FocusActionOperation.MOVE_LEFT).runAction(rc, coreDoc);
        assertThat(leftButton.isFocused()).isTrue();
        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(view, boxIds, -1);

        // 4) Bottom-right box focused -> DOWN moves to bottomButton; RIGHT moves to rightButton.
        assertThat(fm.moveFocus(rc, FocusDirection.PREVIOUS)).isTrue();
        assertFocusedOnly(view, boxIds, 3);
        new FocusActionOperation(FocusActionOperation.MOVE_DOWN).runAction(rc, coreDoc);
        assertThat(bottomButton.isFocused()).isTrue();
        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(view, boxIds, -1);

        assertThat(fm.moveFocus(rc, FocusDirection.PREVIOUS)).isTrue();
        assertFocusedOnly(view, boxIds, 3);
        new FocusActionOperation(FocusActionOperation.MOVE_RIGHT).runAction(rc, coreDoc);
        assertThat(rightButton.isFocused()).isTrue();
        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(view, boxIds, -1);

        controller.destroy();
    }

    @Test
    public void focusActionMoveFocus_wrapsInternallyWhenNoExternalFocusableViewExists() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        RemoteComposeView view = new RemoteComposeView(activity);
        int[] boxIds = new int[4];
        RemoteComposeWriterAndroid writer = createGridWriter(2, 2, -1, boxIds);
        RemoteDocument doc = new RemoteDocument(writer.encodeToByteArray());
        view.setDocument(doc);
        activity.setContentView(view);
        view.measure(
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 300, 300);
        view.draw(new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)));

        CoreDocument coreDoc = doc.getDocument();
        FocusManager fm = coreDoc.getFocusManager();
        RemoteContext rc = view.getRemoteContext();

        // First box -> PREVIOUS wraps internally to last box (3) since no external view exists,
        // without kicking the window out of touch mode.
        assertThat(view.isInTouchMode()).isTrue();
        assertThat(fm.moveFocus(rc, FocusDirection.NEXT)).isTrue();
        assertFocusedOnly(view, boxIds, 0);
        new FocusActionOperation(FocusActionOperation.MOVE_PREVIOUS).runAction(rc, coreDoc);
        assertThat(view.isFocused()).isTrue();
        assertThat(view.isInTouchMode()).isTrue();
        assertFocusedOnly(view, boxIds, 3);

        // Last box -> NEXT wraps internally to first box (0) while staying in touch mode.
        new FocusActionOperation(FocusActionOperation.MOVE_NEXT).runAction(rc, coreDoc);
        assertThat(view.isFocused()).isTrue();
        assertThat(view.isInTouchMode()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        // Top box -> UP has no external view above, so focus stays on box 0 and touch mode stays
        // intact.
        assertThat(fm.moveFocus(rc, FocusDirection.UP)).isFalse();
        assertThat(view.isFocused()).isTrue();
        assertThat(view.isInTouchMode()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        controller.destroy();
    }

    @Test
    public void focusActionMoveFocus_betweenAdjacentRemoteComposeViews_preservesAlignment() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);

        int[] topBoxIds = new int[2];
        RemoteComposeView topView = new RemoteComposeView(activity);
        RemoteDocument topDoc =
                new RemoteDocument(createGridWriter(1, 2, -1, topBoxIds).encodeToByteArray());
        topView.setDocument(topDoc);

        int[] bottomBoxIds = new int[2];
        RemoteComposeView bottomView = new RemoteComposeView(activity);
        RemoteDocument bottomDoc =
                new RemoteDocument(createGridWriter(1, 2, -1, bottomBoxIds).encodeToByteArray());
        bottomView.setDocument(bottomDoc);

        column.addView(topView, new LinearLayout.LayoutParams(300, 150));
        column.addView(bottomView, new LinearLayout.LayoutParams(300, 150));
        activity.setContentView(column);
        column.measure(
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        column.layout(0, 0, 300, 300);
        topView.draw(new Canvas(Bitmap.createBitmap(300, 150, Bitmap.Config.ARGB_8888)));
        bottomView.draw(new Canvas(Bitmap.createBitmap(300, 150, Bitmap.Config.ARGB_8888)));

        // Focus right box (index 1) in topView, then move DOWN -> transfers to right box (index 1)
        // in bottomView without exiting touch mode since bottomView is focusable in touch mode.
        assertThat(topView.isInTouchMode()).isTrue();
        FocusManager topFm = topDoc.getDocument().getFocusManager();
        RemoteContext topRc = topView.getRemoteContext();
        assertThat(topFm.moveFocus(topRc, FocusDirection.PREVIOUS)).isTrue();
        assertThat(topView.isFocused()).isTrue();
        assertFocusedOnly(topView, topBoxIds, 1);

        new FocusActionOperation(FocusActionOperation.MOVE_DOWN)
                .runAction(topRc, topDoc.getDocument());
        assertThat(topView.isInTouchMode()).isTrue();
        assertThat(topView.isFocused()).isFalse();
        assertThat(bottomView.isFocused()).isTrue();
        assertFocusedOnly(topView, topBoxIds, -1);
        assertFocusedOnly(bottomView, bottomBoxIds, 1);

        controller.destroy();
    }

    @Test
    public void focusActionMoveFocus_fromTap_handsOffToAncestorFocusSearchWithTranslatedRect() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        int[] requestedDirections = new int[] {0};
        Rect[] requestedRects = new Rect[] {null};
        int[] touchModeSearchCount = new int[] {0};
        int[] nonTouchModeSearchCount = new int[] {0};

        // Custom ancestor ViewGroup modeling AndroidComposeView with Focusability.SystemDefined
        // buttons: returns null from focusSearch in touch mode, and returns `this` once touch mode
        // is exited.
        LinearLayout hostAncestor =
                new LinearLayout(activity) {
                    @Override
                    public View focusSearch(View focused, int direction) {
                        if (isInTouchMode()) {
                            touchModeSearchCount[0]++;
                            return null;
                        }
                        nonTouchModeSearchCount[0]++;
                        if (direction == View.FOCUS_BACKWARD || direction == View.FOCUS_UP) {
                            return this;
                        }
                        return super.focusSearch(focused, direction);
                    }

                    @Override
                    public boolean requestFocus(int direction, Rect previouslyFocusedRect) {
                        requestedDirections[0] = direction;
                        requestedRects[0] =
                                previouslyFocusedRect != null
                                        ? new Rect(previouslyFocusedRect)
                                        : null;
                        return super.requestFocus(direction, previouslyFocusedRect);
                    }
                };
        hostAncestor.setOrientation(LinearLayout.VERTICAL);
        hostAncestor.setFocusable(true);
        hostAncestor.setFocusableInTouchMode(true);
        hostAncestor.setDescendantFocusability(LinearLayout.FOCUS_BEFORE_DESCENDANTS);

        View topHeaderSpacer = new View(activity);
        RemoteComposeView view = new RemoteComposeView(activity);
        int[] boxIds = new int[] {701, 702};
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 240),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        writer.root(() ->
                writer.column(
                        new RecordingModifier().fillMaxSize(),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            addFocusableBox(
                                    writer,
                                    new RecordingModifier().componentId(701).size(100, 80),
                                    1,
                                    FocusManager.FOCUSED_FALSE);
                            addFocusableBox(
                                    writer,
                                    new RecordingModifier().componentId(702).size(100, 80),
                                    2,
                                    FocusManager.FOCUSED_FALSE);
                            writer.box(
                                    new RecordingModifier()
                                            .componentId(703)
                                            .size(200, 80)
                                            .onClick(
                                                    FocusAction.moveFocus(FocusDirection.PREVIOUS)),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {});
                        }));
        RemoteDocument doc = new RemoteDocument(writer.encodeToByteArray());
        view.setDocument(doc);

        hostAncestor.addView(topHeaderSpacer, new LinearLayout.LayoutParams(200, 100));
        hostAncestor.addView(view, new LinearLayout.LayoutParams(200, 240));
        activity.setContentView(hostAncestor);
        hostAncestor.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(340, View.MeasureSpec.EXACTLY));
        hostAncestor.layout(0, 0, 200, 340);
        view.draw(new Canvas(Bitmap.createBitmap(200, 240, Bitmap.Config.ARGB_8888)));

        FocusManager fm = doc.getDocument().getFocusManager();
        RemoteContext rc = view.getRemoteContext();
        assertThat(fm.requestFocus(rc, 701)).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        // Tap the "Previous" action button at (50, 200) inside RemoteComposeView.
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 50f, 200f, 0);
        MotionEvent up = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, 50f, 200f, 0);
        view.onTouchEvent(down);
        view.onTouchEvent(up);
        down.recycle();
        up.recycle();

        assertThat(touchModeSearchCount[0]).isEqualTo(1);
        assertThat(nonTouchModeSearchCount[0]).isEqualTo(1);
        assertThat(requestedDirections[0]).isEqualTo(View.FOCUS_BACKWARD);
        // Box 701 is at (0, 0, 100, 80) inside view, which starts at y = 100 inside hostAncestor.
        assertThat(requestedRects[0]).isEqualTo(new Rect(0, 100, 100, 180));
        assertThat(hostAncestor.isFocused()).isTrue();
        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(view, boxIds, -1);

        controller.destroy();
    }

    @Test
    public void focusActionMoveFocus_whenAncestorKeepsFocusOnView_wraps1DAndReturnsFalse2D() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();

        // Ancestor returns `this` from focusSearch, but with FOCUS_AFTER_DESCENDANTS its
        // requestFocus delegates back to already-focused RemoteComposeView (returning true without
        // actually transferring focus away from RemoteComposeView).
        LinearLayout hostAncestor =
                new LinearLayout(activity) {
                    @Override
                    public View focusSearch(View focused, int direction) {
                        return this;
                    }
                };
        hostAncestor.setFocusable(true);
        hostAncestor.setFocusableInTouchMode(true);
        hostAncestor.setDescendantFocusability(LinearLayout.FOCUS_AFTER_DESCENDANTS);

        RemoteComposeView view = new RemoteComposeView(activity);
        int[] boxIds = new int[4];
        RemoteDocument doc =
                new RemoteDocument(createGridWriter(2, 2, -1, boxIds).encodeToByteArray());
        view.setDocument(doc);
        hostAncestor.addView(view, new LinearLayout.LayoutParams(300, 300));
        activity.setContentView(hostAncestor);
        hostAncestor.measure(
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        hostAncestor.layout(0, 0, 300, 300);
        view.draw(new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)));

        FocusManager fm = doc.getDocument().getFocusManager();
        RemoteContext rc = view.getRemoteContext();
        assertThat(fm.moveFocus(rc, FocusDirection.NEXT)).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        // 2D move at top edge returns false because focus did not leave view.
        assertThat(fm.moveFocus(rc, FocusDirection.UP)).isFalse();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        // 1D PREVIOUS at first box wraps around internally to last box (3) instead of getting
        // stuck.
        assertThat(fm.moveFocus(rc, FocusDirection.PREVIOUS)).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 3);

        // 1D NEXT at last box wraps around internally to first box (0).
        assertThat(fm.moveFocus(rc, FocusDirection.NEXT)).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        controller.destroy();
    }

    @Test
    public void focusActionMoveFocus_deadEnd2DWithNonTouchButtonOpposite_keepsTouchMode() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);

        Button topButton = new Button(activity);
        topButton.setFocusable(true);
        topButton.setFocusableInTouchMode(false);

        RemoteComposeView view = new RemoteComposeView(activity);
        int[] boxIds = new int[4];
        RemoteDocument doc =
                new RemoteDocument(createGridWriter(2, 2, -1, boxIds).encodeToByteArray());
        view.setDocument(doc);

        column.addView(topButton, new LinearLayout.LayoutParams(300, 100));
        column.addView(view, new LinearLayout.LayoutParams(300, 300));
        activity.setContentView(column);
        column.measure(
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        column.layout(0, 0, 300, 400);
        view.draw(new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)));

        FocusManager fm = doc.getDocument().getFocusManager();
        RemoteContext rc = view.getRemoteContext();
        assertThat(fm.moveFocus(rc, FocusDirection.PREVIOUS)).isTrue();
        assertFocusedOnly(view, boxIds, 3);
        assertThat(view.isInTouchMode()).isTrue();

        // Moving DOWN from the bottom edge has no view below RemoteComposeView, so touch mode must
        // not be disturbed even though a non-touch-mode Button exists above.
        assertThat(fm.moveFocus(rc, FocusDirection.DOWN)).isFalse();
        assertThat(view.isInTouchMode()).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 3);

        controller.destroy();
    }

    @Test
    public void remoteComposePlayer_setDocumentNullOnFocusedPlayer_clearsFocusLookupAndA11y() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        TestRemoteComposePlayer player = new TestRemoteComposePlayer(activity);
        int[] boxIds = new int[] {961, 962};
        RemoteDocument doc = createTwoBoxDocument(961, FocusManager.FOCUSED_FALSE, 0);
        player.setDocument(doc);
        activity.setContentView(player);
        player.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        player.layout(0, 0, 200, 200);

        RemoteComposeView inner = player.getInnerView();
        FocusManager fm = doc.getDocument().getFocusManager();
        RemoteContext rc = inner.getRemoteContext();

        assertThat(fm.requestFocus(rc, 961)).isTrue();
        assertThat(inner.isFocused()).isTrue();
        assertThat(fm.hasFocusedComponent(rc)).isTrue();
        assertFocusedOnly(inner, boxIds, 0);

        AndroidxRemoteComposeTouchHelper<?, ?, ?> touchHelper =
                (AndroidxRemoteComposeTouchHelper<?, ?, ?>)
                        ViewCompat.getAccessibilityDelegate(player);
        assertThat(touchHelper).isNotNull();
        assertThat(touchHelper.getKeyboardFocusedVirtualViewId()).isEqualTo(961);

        // Clearing the player document while focused must clear internal focus, property state,
        // and accessibility virtual focus rather than leaving a stale highlight.
        player.setDocument((RemoteDocument) null);
        assertThat(inner.isFocused()).isFalse();
        assertThat(inner.isFocusable()).isFalse();
        assertThat(fm.hasFocusedComponent(rc)).isFalse();
        assertThat(fm.getFocusedComponentId(rc)).isEqualTo(-1);
        assertFocusedOnly(doc.getDocument(), boxIds, -1);
        assertThat(touchHelper.getKeyboardFocusedVirtualViewId())
                .isEqualTo(ExploreByTouchHelper.INVALID_ID);
        assertThat(fm.getOwnerFocusCallback()).isNull();

        // Shared-document safety: detaching View A after View B took ownership must not clear
        // View B's focus or callback.
        RemoteDocument sharedDoc = createTwoBoxDocument(971, FocusManager.FOCUSED_FALSE, 0);
        RemoteComposeView viewA = new RemoteComposeView(activity);
        RemoteComposeView viewB = new RemoteComposeView(activity);
        LinearLayout container = new LinearLayout(activity);
        container.addView(viewA, new LinearLayout.LayoutParams(200, 200));
        container.addView(viewB, new LinearLayout.LayoutParams(200, 200));
        activity.setContentView(container);
        container.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        container.layout(0, 0, 400, 200);

        viewA.setDocument(sharedDoc);
        viewB.setDocument(sharedDoc);
        FocusManager sharedFm = sharedDoc.getDocument().getFocusManager();
        assertThat(sharedFm.requestFocus(viewB.getRemoteContext(), 971)).isTrue();
        assertThat(viewB.isFocused()).isTrue();
        FocusManager.OwnerFocusCallback callbackB = sharedFm.getOwnerFocusCallback();

        viewA.detachFocusCallback();
        assertThat(sharedFm.getOwnerFocusCallback()).isSameInstanceAs(callbackB);
        assertThat(sharedFm.getFocusedComponentId(viewB.getRemoteContext())).isEqualTo(971);
        assertFocusedOnly(viewB, new int[] {971, 972}, 0);

        controller.destroy();
    }

    @Test
    public void programmaticFocusManagerChanges_invalidateRemoteComposeView() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        int[] invalidateCount = new int[] {0};
        RemoteComposeView view =
                new RemoteComposeView(context) {
                    @Override
                    public void invalidate() {
                        invalidateCount[0]++;
                        super.invalidate();
                    }
                };
        RemoteDocument doc = createTwoBoxDocument(951, FocusManager.FOCUSED_FALSE, 0);
        view.setDocument(doc);
        parent.addView(view, new LinearLayout.LayoutParams(200, 200));
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 200);

        FocusManager fm = doc.getDocument().getFocusManager();
        RemoteContext rc = view.getRemoteContext();

        invalidateCount[0] = 0;
        assertThat(fm.requestFocus(rc, 952)).isTrue();
        assertThat(invalidateCount[0]).isGreaterThan(0);

        invalidateCount[0] = 0;
        assertThat(fm.clearFocus(rc)).isTrue();
        assertThat(invalidateCount[0]).isGreaterThan(0);
    }

    private static class TestRemoteComposePlayer extends RemoteComposePlayer {
        TestRemoteComposePlayer(@NonNull Context context) {
            super(context);
        }

        @NonNull RemoteComposeView getInnerView() {
            return mInner;
        }
    }

    private static RemoteDocument createTwoBoxDocument(
            int firstComponentId, int firstInitialFocused, int scrollBehavior) {
        int profileMask =
                RcProfiles.PROFILE_ANDROIDX
                        | RcProfiles.PROFILE_EXPERIMENTAL
                        | (scrollBehavior != 0 ? RcProfiles.PROFILE_DEPRECATED : 0);
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        if (scrollBehavior != 0) {
            writer.setRootContentBehavior(
                    scrollBehavior,
                    RootContentBehavior.ALIGNMENT_CENTER,
                    RootContentBehavior.NONE,
                    RootContentBehavior.NONE);
        }
        writer.root(() ->
                writer.column(
                        new RecordingModifier().fillMaxSize(),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            for (int i = 0; i < 2; i++) {
                                addFocusableBox(
                                        writer,
                                        new RecordingModifier()
                                                .componentId(firstComponentId + i)
                                                .size(200, 80),
                                        i + 1,
                                        i == 0 ? firstInitialFocused : FocusManager.FOCUSED_FALSE);
                            }
                        }));
        return new RemoteDocument(writer.encodeToByteArray());
    }

    private static ExploreByTouchHelper createSimpleTouchHelper(
            RemoteComposeView view, int firstId, int secondId) {
        return new ExploreByTouchHelper(view) {
            @Override
            protected int getVirtualViewAt(float x, float y) {
                return INVALID_ID;
            }

            @Override
            protected void getVisibleVirtualViews(List<Integer> virtualViewIds) {
                virtualViewIds.add(firstId);
                virtualViewIds.add(secondId);
            }

            @Override
            protected void onPopulateNodeForVirtualView(
                    int virtualViewId, @NonNull AccessibilityNodeInfoCompat node) {
                node.setText("item-" + virtualViewId);
                node.setBoundsInScreen(new Rect(0, 0, 100, 80));
            }

            @Override
            protected boolean onPerformActionForVirtualView(
                    int virtualViewId, int action, @Nullable Bundle arguments) {
                return false;
            }
        };
    }

    @Test
    public void keyEvent_cancelOverrideAndOnExitCancel_consumeKeyAndBlockExternalView() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        parent.setOrientation(LinearLayout.VERTICAL);

        RemoteComposeView view = new RemoteComposeView(context);
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;
        int[] boxIds = new int[] {10, 20};
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        writer.root(() ->
                writer.column(
                        new RecordingModifier()
                                .fillMaxSize()
                                .propertyBundle(
                                        1,
                                        0,
                                        new int[] {PropertyKeys.FOCUS_ON_EXIT_NEXT_ID},
                                        new int[] {FocusManager.FOCUS_CANCEL_ID}),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            writer.box(
                                    new RecordingModifier()
                                            .componentId(10)
                                            .size(80, 80)
                                            .propertyBundle(
                                                    2,
                                                    0,
                                                    new int[] {
                                                        PropertyKeys.FOCUSED,
                                                        PropertyKeys.FOCUS_DOWN_ID,
                                                    },
                                                    new int[] {
                                                        FocusManager.FOCUSED_FALSE,
                                                        FocusManager.FOCUS_CANCEL_ID,
                                                    }),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {});
                            writer.box(
                                    new RecordingModifier()
                                            .componentId(20)
                                            .size(80, 80)
                                            .propertyBundle(
                                                    3,
                                                    0,
                                                    new int[] {PropertyKeys.FOCUSED},
                                                    new int[] {FocusManager.FOCUSED_FALSE}),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {});
                        }));

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        View externalSibling = new View(context);
        externalSibling.setFocusable(true);
        externalSibling.setFocusableInTouchMode(true);
        parent.addView(view, new LinearLayout.LayoutParams(200, 200));
        parent.addView(externalSibling, new LinearLayout.LayoutParams(200, 100));
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 300);

        assertThat(view.requestFocus()).isTrue();
        assertFocusedOnly(view, boxIds, 0);

        // DPAD_DOWN on Box 10 is cancelled via FOCUS_DOWN_ID = FOCUS_CANCEL_ID: consumed and
        // unchanged.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 0);

        // TAB advances from Box 10 -> Box 20 inside the group.
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 1);

        // At Box 20 with an external sibling below, column onExit(NEXT)=CANCEL consumes TAB
        // instead of letting Android hand off focus to externalSibling.
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 1);
    }

    @Test
    public void keyEvent_onExitRedirectAtEdge_redirectsInternallyInsteadOfLeavingToExternalView() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        parent.setOrientation(LinearLayout.VERTICAL);

        RemoteComposeView view = new RemoteComposeView(context);
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;
        int[] boxIds = new int[] {10, 20};
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        writer.root(() ->
                writer.column(
                        new RecordingModifier()
                                .fillMaxSize()
                                .propertyBundle(
                                        1,
                                        0,
                                        new int[] {PropertyKeys.FOCUS_ON_EXIT_NEXT_ID},
                                        new int[] {10}),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            writer.box(
                                    new RecordingModifier()
                                            .componentId(10)
                                            .size(80, 80)
                                            .propertyBundle(
                                                    2,
                                                    0,
                                                    new int[] {PropertyKeys.FOCUSED},
                                                    new int[] {FocusManager.FOCUSED_FALSE}),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {});
                            writer.box(
                                    new RecordingModifier()
                                            .componentId(20)
                                            .size(80, 80)
                                            .propertyBundle(
                                                    3,
                                                    0,
                                                    new int[] {PropertyKeys.FOCUSED},
                                                    new int[] {FocusManager.FOCUSED_FALSE}),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {});
                        }));

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        View externalSibling = new View(context);
        externalSibling.setFocusable(true);
        externalSibling.setFocusableInTouchMode(true);
        parent.addView(view, new LinearLayout.LayoutParams(200, 200));
        parent.addView(externalSibling, new LinearLayout.LayoutParams(200, 100));
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 300);

        assertThat(view.requestFocus()).isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 1);

        // At Box 20 with an external sibling below, column onExit(NEXT)=10 redirects back to
        // Box 10.
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertFocusedOnly(view, boxIds, 0);
    }

    @Test
    public void keyEvent_inTouchModeWithNonTouchExternalHost_runsOnExitRedirect() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();

        // Models AndroidComposeView with Focusability.SystemDefined TopAppBar icons: focusSearch
        // returns null while in touch mode and returns `this` once touch mode is exited.
        LinearLayout hostAncestor =
                new LinearLayout(activity) {
                    @Override
                    public View focusSearch(View focused, int direction) {
                        if (isInTouchMode()) {
                            return null;
                        }
                        if (direction == View.FOCUS_LEFT) {
                            return this;
                        }
                        return super.focusSearch(focused, direction);
                    }
                };
        hostAncestor.setOrientation(LinearLayout.VERTICAL);
        hostAncestor.setFocusable(true);
        hostAncestor.setFocusableInTouchMode(true);

        RemoteComposeView view = new RemoteComposeView(activity);
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;
        int[] boxIds = new int[] {10, 30};
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        writer.root(() ->
                writer.column(
                        new RecordingModifier().fillMaxSize(),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            writer.box(
                                    new RecordingModifier()
                                            .componentId(10)
                                            .size(80, 60)
                                            .propertyBundle(
                                                    1,
                                                    0,
                                                    new int[] {PropertyKeys.FOCUSED},
                                                    new int[] {FocusManager.FOCUSED_FALSE}),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {});
                            writer.row(
                                    new RecordingModifier()
                                            .componentId(20)
                                            .propertyBundle(
                                                    2,
                                                    0,
                                                    new int[] {
                                                        PropertyKeys.CAN_FOCUS,
                                                        PropertyKeys.FOCUS_ON_EXIT_LEFT_ID,
                                                    },
                                                    new int[] {
                                                        FocusManager.CAN_FOCUS_FALSE, 10,
                                                    }),
                                    RowLayout.START,
                                    RowLayout.TOP,
                                    () ->
                                            writer.box(
                                                    new RecordingModifier()
                                                            .componentId(30)
                                                            .size(80, 60)
                                                            .propertyBundle(
                                                                    3,
                                                                    0,
                                                                    new int[] {
                                                                        PropertyKeys.FOCUSED
                                                                    },
                                                                    new int[] {
                                                                        FocusManager.FOCUSED_FALSE
                                                                    }),
                                                    BoxLayout.START,
                                                    BoxLayout.TOP,
                                                    () -> {}));
                        }));

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        hostAncestor.addView(view, new LinearLayout.LayoutParams(200, 200));
        activity.setContentView(hostAncestor);
        hostAncestor.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        hostAncestor.layout(0, 0, 200, 200);

        RemoteContext rc = view.getRemoteContext();
        FocusManager fm = view.getDocument().getDocument().getFocusManager();
        assertThat(fm.requestFocus(rc, 30)).isTrue();
        assertThat(view.isFocused()).isTrue();
        assertThat(view.isInTouchMode()).isTrue();
        assertFocusedOnly(view, boxIds, 1);

        // DPAD_LEFT from child 30 in touch mode exits touch mode to query hostAncestor, sees an
        // external left candidate, and triggers Row's onExit(LEFT)=10 redirect instead of leaving.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isTrue();
        assertThat(view.isFocused()).isTrue();
        assertFocusedOnly(view, boxIds, 0);
        controller.destroy();
    }

    private static RemoteComposeWriterAndroid createGridWriter(
            int rows, int cols, int initialFocusedIndex, int[] componentIds) {
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                        RemoteComposeWriter.hTag(Header.DOC_CONTENT_DESCRIPTION, "FocusGridTest"),
                        RemoteComposeWriter.hTag(
                                Header.DOC_PROFILES,
                                RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL));
        writer.root(() ->
                writer.column(
                        new RecordingModifier().fillMaxSize().padding(10).spacedBy(10f),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () -> {
                            for (int row = 0; row < rows; row++) {
                                final int rowIndex = row;
                                writer.row(
                                        new RecordingModifier().fillMaxWidth().spacedBy(10f),
                                        RowLayout.START,
                                        RowLayout.TOP,
                                        () -> {
                                            for (int col = 0; col < cols; col++) {
                                                int idx = rowIndex * cols + col;
                                                int componentId = 100 + idx;
                                                componentIds[idx] = componentId;
                                                int initial =
                                                        idx == initialFocusedIndex
                                                                ? FocusManager.FOCUSED_TRUE
                                                                : FocusManager.FOCUSED_FALSE;
                                                addFocusableBox(
                                                        writer,
                                                        new RecordingModifier()
                                                                .componentId(componentId)
                                                                .horizontalWeight(1f)
                                                                .height(100),
                                                        idx + 1,
                                                        initial);
                                            }
                                        });
                            }
                        }));
        return writer;
    }

    @Test
    public void setDocument_rebindingSameOrDifferentDocument_resetsStaleFocusedProperty() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        RemoteComposeView view = new RemoteComposeView(context);
        parent.addView(view);

        int[] doc1BoxIds = new int[] {710, 711};
        RemoteDocument doc1 =
                createTwoBoxDocument(
                        /* firstComponentId= */ 710,
                        FocusManager.FOCUSED_FALSE,
                        /* scrollBehavior= */ 0);
        int[] doc2BoxIds = new int[] {720, 721};
        RemoteDocument doc2 =
                createTwoBoxDocument(
                        /* firstComponentId= */ 720,
                        FocusManager.FOCUSED_FALSE,
                        /* scrollBehavior= */ 0);

        view.setDocument(doc1);
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 200);
        assertThat(view.requestFocus()).isTrue();
        assertFocusedOnly(view, doc1BoxIds, 0);

        // Advance focus to the second box in doc1.
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertFocusedOnly(view, doc1BoxIds, 1);

        // Re-binding the same document while the view is focused must reset box 711 before
        // focusing box 710 so no two components end up focused simultaneously.
        view.setDocument(doc1);
        assertFocusedOnly(doc1.getDocument(), doc1BoxIds, 0);

        // Advance back to box 711, then switch to doc2; doc1's focused property must be cleared.
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertFocusedOnly(doc1.getDocument(), doc1BoxIds, 1);

        view.setDocument(doc2);
        assertFocusedOnly(doc1.getDocument(), doc1BoxIds, -1);
        assertFocusedOnly(doc2.getDocument(), doc2BoxIds, 0);
    }

    @Test
    public void forcedFocusLossAndSetDocumentNull_cannotBeHijackedByBlurListener() {
        Context context = ApplicationProvider.getApplicationContext();
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask));
        writer.root(() ->
                writer.column(
                        new RecordingModifier().fillMaxSize(),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        () ->
                                writer.box(
                                        new RecordingModifier()
                                                .componentId(730)
                                                .size(200, 100)
                                                .propertyBundle(
                                                        1,
                                                        0,
                                                        new int[] {PropertyKeys.FOCUSED},
                                                        new int[] {FocusManager.FOCUSED_FALSE})
                                                .propertyListener(
                                                        PropertyKeys.FOCUSED,
                                                        FocusAction.requestFocus(730)),
                                        BoxLayout.START,
                                        BoxLayout.TOP,
                                        () -> {})));
        byte[] bytes = writer.encodeToByteArray();
        int[] boxIds = new int[] {730};

        // 1. Transferring focus away from RemoteComposeView must not be hijacked by blur listener.
        LinearLayout parent = new LinearLayout(context);
        parent.setOrientation(LinearLayout.VERTICAL);
        RemoteComposeView view = new RemoteComposeView(context);
        View externalSibling = new View(context);
        externalSibling.setFocusable(true);
        externalSibling.setFocusableInTouchMode(true);
        parent.addView(view, new LinearLayout.LayoutParams(200, 200));
        parent.addView(externalSibling, new LinearLayout.LayoutParams(200, 100));

        RemoteDocument doc1 = new RemoteDocument(bytes);
        view.setDocument(doc1);
        parent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 200, 300);

        assertThat(view.requestFocus()).isTrue();
        assertFocusedOnly(doc1.getDocument(), boxIds, 0);

        assertThat(externalSibling.requestFocus()).isTrue();
        assertThat(externalSibling.isFocused()).isTrue();
        assertThat(view.isFocused()).isFalse();
        assertFocusedOnly(doc1.getDocument(), boxIds, -1);

        // 2. RemoteComposePlayer.setDocument(null) must clear focus cleanly even with blur hijack.
        LinearLayout playerParent = new LinearLayout(context);
        TestRemoteComposePlayer player = new TestRemoteComposePlayer(context);
        playerParent.addView(player, new LinearLayout.LayoutParams(200, 200));

        RemoteDocument doc2 = new RemoteDocument(bytes);
        player.setDocument(doc2);
        playerParent.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        playerParent.layout(0, 0, 200, 200);

        RemoteComposeView inner = player.getInnerView();
        assertThat(inner.requestFocus()).isTrue();
        assertFocusedOnly(doc2.getDocument(), boxIds, 0);

        player.setDocument((RemoteDocument) null);
        assertFocusedOnly(doc2.getDocument(), boxIds, -1);
        assertThat(doc2.getDocument().getFocusManager().getOwnerFocusCallback()).isNull();
    }

    private static void addFocusableBox(
            RemoteComposeWriterAndroid writer,
            RecordingModifier modifier,
            int bundleId,
            int initialFocused) {
        writer.box(
                modifier.propertyBundle(
                        bundleId, 0, new int[] {PropertyKeys.FOCUSED}, new int[] {initialFocused}),
                BoxLayout.START,
                BoxLayout.TOP,
                () -> {});
    }

    private static void assertFocusedOnly(
            RemoteComposeView view, int[] componentIds, int expectedIndex) {
        assertFocusedOnly(view.getDocument().getDocument(), componentIds, expectedIndex);
    }

    private static void assertFocusedOnly(CoreDocument doc, int[] componentIds, int expectedIndex) {
        for (int i = 0; i < componentIds.length; i++) {
            int expected =
                    (i == expectedIndex) ? FocusManager.FOCUSED_TRUE : FocusManager.FOCUSED_FALSE;
            assertThat(
                            doc.getComponent(componentIds[i])
                                    .getPropertyBundle()
                                    .getValue(PropertyKeys.FOCUSED))
                    .isEqualTo(expected);
        }
    }
}
