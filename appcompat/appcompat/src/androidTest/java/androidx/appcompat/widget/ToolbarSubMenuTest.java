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

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ToolbarSubMenuTest {
    @Test
    public void handledSubMenuWithoutPopup_invokedOncePerDrag() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = new ContextThemeWrapper(
                    InstrumentationRegistry.getInstrumentation().getTargetContext(),
                    androidx.appcompat.R.style.Theme_AppCompat);
            Toolbar toolbar = new Toolbar(context);
            int id = View.generateViewId();
            toolbar.getMenu().addSubMenu(0, id, 0, "Empty").getItem()
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            AtomicInteger calls = new AtomicInteger();
            toolbar.setOnMenuItemClickListener(item -> {
                calls.incrementAndGet();
                return true;
            });
            toolbar.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
            toolbar.layout(0, 0, 1000, 200);
            View item = toolbar.findViewById(id);
            dragOutside(item);
            assertEquals(1, calls.get());
            dragOutside(item);
            assertEquals(2, calls.get());
        });
    }

    private static void dragOutside(View item) {
        long downTime = SystemClock.uptimeMillis();
        send(item, downTime, MotionEvent.ACTION_DOWN, item.getHeight() / 2f);
        send(item, downTime, MotionEvent.ACTION_MOVE, item.getHeight() + 100f);
        send(item, downTime, MotionEvent.ACTION_MOVE, item.getHeight() + 110f);
        send(item, downTime, MotionEvent.ACTION_UP, item.getHeight() + 110f);
    }

    private static void send(View item, long downTime, int action, float y) {
        MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(),
                action, item.getWidth() / 2f, y, 0);
        try {
            item.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }
}
