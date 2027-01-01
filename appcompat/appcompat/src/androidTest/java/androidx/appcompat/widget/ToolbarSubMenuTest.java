/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.appcompat.widget;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.appcompat.test.R;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

@LargeTest
@RunWith(AndroidJUnit4.class)
public class ToolbarSubMenuTest {
    @Rule
    public ActivityTestRule<ToolbarTestActivity> mActivityRule =
            new ActivityTestRule<>(ToolbarTestActivity.class);

    private final AtomicInteger mCalls = new AtomicInteger();
    private Toolbar mToolbar;
    private View mAction;

    @Before
    public void setUp() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            mToolbar = mActivityRule.getActivity().findViewById(R.id.toolbar);
            mToolbar.getMenu().clear();
            mCalls.set(0);
            int id = View.generateViewId();
            mToolbar.getMenu().addSubMenu(0, id, 0, "Empty").getItem()
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            mToolbar.setOnMenuItemClickListener(item -> {
                mCalls.incrementAndGet();
                return true;
            });
            mAction = mToolbar.findViewById(id);
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertNotNull(mAction);
        assertTrue(mAction.getWidth() > 0 && mAction.getHeight() > 0);
    }

    @Test
    public void handledSubMenuWithoutPopup_invokedOncePerDrag() {
        onMain(() -> {
            dragOutside(mAction);
            assertEquals(1, mCalls.get());
            dragOutside(mAction);
            assertEquals(2, mCalls.get());
        });
    }

    @Test
    public void populatedSubMenu_childStillSelected() {
        AtomicInteger childCalls = new AtomicInteger();
        onMain(() -> {
            mToolbar.getMenu().clear();
            int id = View.generateViewId();
            android.view.SubMenu subMenu = mToolbar.getMenu().addSubMenu(0, id, 0, "Group");
            subMenu.getItem().setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            subMenu.add(0, id + 1, 0, "Child");
            mToolbar.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == id + 1) {
                    childCalls.incrementAndGet();
                }
                mCalls.incrementAndGet();
                return true;
            });
            mAction = mToolbar.findViewById(id);
            assertNotNull(mAction);
            mAction.performClick();
        });
        onView(withText("Child")).perform(click());
        assertEquals(2, mCalls.get());
        assertEquals(1, childCalls.get());
    }

    @Test
    public void accessibilityClick_invokesOnce() {
        onMain(() -> assertTrue(mAction.performAccessibilityAction(
                AccessibilityNodeInfo.ACTION_CLICK, null)));
        assertEquals(1, mCalls.get());
    }

    @Test
    public void keyboardActivation_invokesOnce() {
        onMain(() -> {
            mAction.setFocusableInTouchMode(true);
            assertTrue(mAction.requestFocus());
            mAction.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
            mAction.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
        });
        assertEquals(1, mCalls.get());
    }

    @Test
    public void cancelBeforeMove_doesNotInvoke() {
        onMain(() -> {
            long down = SystemClock.uptimeMillis();
            send(mAction, down, MotionEvent.ACTION_DOWN, mAction.getHeight() / 2f);
            send(mAction, down, MotionEvent.ACTION_CANCEL, mAction.getHeight() / 2f);
        });
        assertEquals(0, mCalls.get());
    }

    @Test
    public void cancelAfterMove_doesNotRepeatInvocation() {
        onMain(() -> {
            long down = SystemClock.uptimeMillis();
            send(mAction, down, MotionEvent.ACTION_DOWN, mAction.getHeight() / 2f);
            send(mAction, down, MotionEvent.ACTION_MOVE, mAction.getHeight() * 1.5f);
            send(mAction, down, MotionEvent.ACTION_CANCEL, mAction.getHeight() * 1.5f);
        });
        assertEquals(1, mCalls.get());
    }

    private static void dragOutside(View item) {
        long down = SystemClock.uptimeMillis();
        send(item, down, MotionEvent.ACTION_DOWN, item.getHeight() / 2f);
        send(item, down, MotionEvent.ACTION_MOVE, item.getHeight() * 1.5f);
        send(item, down, MotionEvent.ACTION_MOVE, item.getHeight() * 1.75f);
        send(item, down, MotionEvent.ACTION_UP, item.getHeight() * 1.75f);
    }

    private static void send(View item, long down, int action, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                item.getWidth() / 2f, y, 0);
        try {
            item.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void onMain(Runnable action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
    }
}
