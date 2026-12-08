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

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;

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
import androidx.compose.remote.core.operations.layout.PropertyKeys;
import androidx.compose.remote.core.operations.layout.managers.BoxLayout;
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout;
import androidx.compose.remote.core.operations.layout.managers.RowLayout;
import androidx.compose.remote.creation.RemoteComposeWriter;
import androidx.compose.remote.creation.RemoteComposeWriterAndroid;
import androidx.compose.remote.creation.modifiers.RecordingModifier;
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices;
import androidx.compose.remote.player.core.RemoteDocument;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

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
                1,
                0,
                new int[] {PropertyKeys.FOCUSED},
                new int[] {FocusManager.FOCUSED_TRUE});
        buffer.addContentStart();
        buffer.addPropertyBundleLookupOperation(lookup1, PropertyKeys.FOCUSED, 0);
        buffer.addContainerEnd();
        buffer.addContainerEnd();

        buffer.addBoxStart(3, -1, 0, 0);
        buffer.addPropertyBundleModifierOperation(
                2,
                0,
                new int[] {PropertyKeys.FOCUSED},
                new int[] {FocusManager.FOCUSED_FALSE});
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
        assertThat(rc.getInteger(lookup1)).isEqualTo(1);
        assertThat(rc.getInteger(lookup2)).isEqualTo(0);

        // 1st TAB tap (down + up): moves focus from Box 2 -> Box 3 and persists across redraw
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        view.onDraw(canvas);
        assertThat(rc.getInteger(lookup1)).isEqualTo(0);
        assertThat(rc.getInteger(lookup2)).isEqualTo(1);

        // 2nd TAB tap: wraps focus back from Box 3 -> Box 2 and persists across redraw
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

        int[] lookups = new int[4];
        RemoteComposeWriterAndroid writer = createGridWriter(2, 2, 0, lookups);

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 300, 300);
        Canvas canvas = new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        RemoteContext rc = view.getRemoteContext();
        assertFocusedOnly(rc, lookups, 0);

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
        assertFocusedOnly(rc, lookups, 0);

        // TAB advances 0 -> 1 and updates getFocusedRect
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 1);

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
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 0);

        assertThat(view.dispatchKeyEvent(shiftTabDown)).isTrue();
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 3);

        Rect rect3 = new Rect();
        view.getFocusedRect(rect3);
        assertThat(rect3.top).isGreaterThan(rect1.bottom);
        assertThat(rect3.left).isEqualTo(rect1.left);
    }

    @Test
    public void arrowKeys_moveFocusSpatiallyAndStopAtEdges() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);

        int[] lookups = new int[4];
        RemoteComposeWriterAndroid writer = createGridWriter(2, 2, 0, lookups);

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 300, 300);
        Canvas canvas = new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        RemoteContext rc = view.getRemoteContext();
        assertFocusedOnly(rc, lookups, 0);

        // Left / Up at top-left edge return false and do not wrap.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isFalse();
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
                .isFalse();
        assertFocusedOnly(rc, lookups, 0);

        // Right moves 0 -> 1, then returns false at right edge.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isTrue();
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isFalse();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 1);
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isFalse();
        assertFocusedOnly(rc, lookups, 1);

        // Down moves 1 -> 3, then returns false at bottom edge.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isTrue();
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isFalse();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 3);
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isFalse();
        assertFocusedOnly(rc, lookups, 3);

        // Left moves 3 -> 2, Up moves 2 -> 0.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isTrue();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 2);

        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
                .isTrue();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 0);
    }

    @Test
    public void onFocusChanged_directionalEntryFocusesAlignedComponent() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);

        int[] lookups = new int[4];
        RemoteComposeWriterAndroid writer = createGridWriter(2, 2, -1, lookups);

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 300, 300);
        Canvas canvas = new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        RemoteContext rc = view.getRemoteContext();
        assertFocusedOnly(rc, lookups, -1);

        // Entering upward from a sibling below column 0 focuses bottom-left (Box 2).
        view.onFocusChanged(true, View.FOCUS_UP, new Rect(10, 300, 140, 350));
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 2);

        view.onFocusChanged(false, 0, null);
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, -1);

        // Entering downward from a sibling above column 1 focuses top-right (Box 1).
        view.onFocusChanged(true, View.FOCUS_DOWN, new Rect(160, -50, 290, 0));
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 1);

        view.onFocusChanged(false, 0, null);
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, -1);

        // Entering leftward with null previouslyFocusedRect focuses bottom-right (Box 3).
        view.onFocusChanged(true, View.FOCUS_LEFT, null);
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 3);
    }

    @Test
    public void enterAndEscapeKeys_navigateIntoAndOutOfNestedFocusableBoxes() {
        Context context = ApplicationProvider.getApplicationContext();
        RemoteComposeView view = new RemoteComposeView(context);

        // 0: Outer1, 1: Child1A, 2: Child1B, 3: Outer2
        int[] lookups = new int[4];
        RemoteComposeWriterAndroid writer =
                new RemoteComposeWriterAndroid(
                        new AndroidxRcPlatformServices(),
                        CoreDocument.DOCUMENT_API_LEVEL,
                        RemoteComposeWriter.hTag(Header.DOC_WIDTH, 360),
                        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 220),
                        RemoteComposeWriter.hTag(
                                Header.DOC_CONTENT_DESCRIPTION, "NestedFocusTest"),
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
                                            .size(200, 200)
                                            .propertyBundle(
                                                    1,
                                                    0,
                                                    new int[] {PropertyKeys.FOCUSED},
                                                    new int[] {FocusManager.FOCUSED_TRUE}),
                                    BoxLayout.START,
                                    BoxLayout.TOP,
                                    () -> {
                                        lookups[0] = lookupFocusedId(writer);
                                        writer.row(
                                                new RecordingModifier()
                                                        .padding(10)
                                                        .spacedBy(10f),
                                                RowLayout.START,
                                                RowLayout.TOP,
                                                () -> {
                                                    addFocusableBox(
                                                            writer,
                                                            new RecordingModifier().size(80, 80),
                                                            2,
                                                            FocusManager.FOCUSED_FALSE,
                                                            lookups,
                                                            1);
                                                    addFocusableBox(
                                                            writer,
                                                            new RecordingModifier().size(80, 80),
                                                            3,
                                                            FocusManager.FOCUSED_FALSE,
                                                            lookups,
                                                            2);
                                                });
                                    });
                            addFocusableBox(
                                    writer,
                                    new RecordingModifier().size(120, 200),
                                    4,
                                    FocusManager.FOCUSED_FALSE,
                                    lookups,
                                    3);
                        }));

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 360, 220);
        Canvas canvas = new Canvas(Bitmap.createBitmap(360, 220, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        RemoteContext rc = view.getRemoteContext();
        assertFocusedOnly(rc, lookups, 0);

        // Arrow RIGHT from Outer1 moves to sibling Outer2, not into Child1A/Child1B.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isTrue();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 3);

        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isTrue();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 0);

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
        assertFocusedOnly(rc, lookups, 0);

        // Enter enters Outer1 -> Child1A; Enter on leaf Child1A returns false.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
                .isTrue();
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)))
                .isFalse();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 1);
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
                .isFalse();

        // Arrow RIGHT moves Child1A -> Child1B; Esc exits Child1B -> Outer1.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isTrue();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 2);

        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)))
                .isTrue();
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE)))
                .isFalse();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 0);

        // DPAD_CENTER enters Outer1 -> Child1A and BACK exits Child1A -> Outer1.
        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
                .isTrue();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 1);

        assertThat(
                        view.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
                .isTrue();
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 0);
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
                                        new int[] {FocusManager.FOCUSED_TRUE}),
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

        int[] lookups = new int[3];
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
                            for (int i = 0; i < 3; i++) {
                                addFocusableBox(
                                        writer,
                                        new RecordingModifier().size(80, 80),
                                        i + 1,
                                        FocusManager.FOCUSED_FALSE,
                                        lookups,
                                        i);
                            }
                        }));

        view.setDocument(new RemoteDocument(writer.encodeToByteArray()));
        view.layout(0, 0, 300, 300);
        Canvas canvas = new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888));
        view.onDraw(canvas);

        RemoteContext rc = view.getRemoteContext();
        assertThat(view.getDefaultFocusHighlightEnabled()).isFalse();
        assertFocusedOnly(rc, lookups, -1);

        // Gaining focus forward focuses Box 0 immediately without an extra TAB.
        view.onFocusChanged(true, View.FOCUS_FORWARD, null);
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 0);

        // Losing focus clears Box 0.
        view.onFocusChanged(false, 0, null);
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, -1);

        // Gaining focus backward focuses the last box (Box 2) immediately.
        view.onFocusChanged(true, View.FOCUS_BACKWARD, null);
        view.onDraw(canvas);
        assertFocusedOnly(rc, lookups, 2);
    }

    @Test
    public void tabKeyAtEnd_returnsFalseWhenExternalFocusableSiblingExists() {
        Context context = ApplicationProvider.getApplicationContext();
        LinearLayout parent = new LinearLayout(context);
        parent.setOrientation(LinearLayout.VERTICAL);

        RemoteComposeView view = new RemoteComposeView(context);
        int profileMask = RcProfiles.PROFILE_ANDROIDX | RcProfiles.PROFILE_EXPERIMENTAL;
        int[] lookups = new int[2];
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
                                int initial =
                                        i == 1
                                                ? FocusManager.FOCUSED_TRUE
                                                : FocusManager.FOCUSED_FALSE;
                                addFocusableBox(
                                        writer,
                                        new RecordingModifier().size(80, 80),
                                        i + 1,
                                        initial,
                                        lookups,
                                        i);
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

        RemoteContext rc = view.getRemoteContext();
        assertFocusedOnly(rc, lookups, 1);

        // At last box with an external focusable sibling, TAB returns false instead of wrapping.
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
                .isFalse();
        assertFocusedOnly(rc, lookups, 1);
    }

    private static RemoteComposeWriterAndroid createGridWriter(
            int rows, int cols, int initialFocusedIndex, int[] lookups) {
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
                                                int initial =
                                                        idx == initialFocusedIndex
                                                                ? FocusManager.FOCUSED_TRUE
                                                                : FocusManager.FOCUSED_FALSE;
                                                addFocusableBox(
                                                        writer,
                                                        new RecordingModifier()
                                                                .horizontalWeight(1f)
                                                                .height(100),
                                                        idx + 1,
                                                        initial,
                                                        lookups,
                                                        idx);
                                            }
                                        });
                            }
                        }));
        return writer;
    }

    private static void addFocusableBox(
            RemoteComposeWriterAndroid writer,
            RecordingModifier modifier,
            int bundleId,
            int initialFocused,
            int[] lookups,
            int lookupIndex) {
        writer.box(
                modifier.propertyBundle(
                        bundleId,
                        0,
                        new int[] {PropertyKeys.FOCUSED},
                        new int[] {initialFocused}),
                BoxLayout.START,
                BoxLayout.TOP,
                () -> lookups[lookupIndex] = lookupFocusedId(writer));
    }

    private static int lookupFocusedId(RemoteComposeWriterAndroid writer) {
        long id =
                writer.addPropertyBundleLookup(
                        PropertyKeys.FOCUSED, FocusManager.FOCUSED_FALSE);
        return (int) (id - 0x100000000L);
    }

    private static void assertFocusedOnly(RemoteContext rc, int[] lookups, int expectedIndex) {
        for (int i = 0; i < lookups.length; i++) {
            int expected = (i == expectedIndex) ? 1 : 0;
            assertThat(rc.getInteger(lookups[i])).isEqualTo(expected);
        }
    }
}
