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

package androidx.core.view;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.view.View;
import android.view.WindowInsets;

import androidx.core.graphics.Insets;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, Config.TARGET_SDK})
public final class ViewCompatWindowInsetsTest {
    private final Context mContext = ApplicationProvider.getApplicationContext();

    @Test
    public void dispatchApplyWindowInsets_nullReturnFromView_returnsOriginalInsets() {
        View view = new View(mContext) {
            @Override
            public WindowInsets dispatchApplyWindowInsets(WindowInsets insets) {
                return null;
            }
        };
        WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(10, 20, 30, 40))
                .build();

        assertThat(insets.toWindowInsets()).isNotNull();
        WindowInsetsCompat result = ViewCompat.dispatchApplyWindowInsets(view, insets);
        assertThat(result).isSameInstanceAs(insets);
    }

    @Test
    public void dispatchApplyWindowInsets_nullReturnFromListener_returnsOriginalInsets() {
        View view = new View(mContext);
        view.setOnApplyWindowInsetsListener((v, windowInsets) -> null);
        WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(10, 20, 30, 40))
                .build();

        assertThat(insets.toWindowInsets()).isNotNull();
        WindowInsetsCompat result = ViewCompat.dispatchApplyWindowInsets(view, insets);
        assertThat(result).isSameInstanceAs(insets);
    }

    @Test
    public void onApplyWindowInsets_nullReturnFromView_returnsOriginalInsets() {
        View view = new View(mContext) {
            @Override
            public WindowInsets onApplyWindowInsets(WindowInsets insets) {
                return null;
            }
        };
        WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(10, 20, 30, 40))
                .build();

        assertThat(insets.toWindowInsets()).isNotNull();
        WindowInsetsCompat result = ViewCompat.onApplyWindowInsets(view, insets);
        assertThat(result).isSameInstanceAs(insets);
    }
}
