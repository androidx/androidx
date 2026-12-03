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

package androidx.test.backup

import android.app.Activity
import android.os.Bundle
import android.os.PersistableBundle
import android.widget.TextView

/** Minimal activity for verifying `ActivityScenario` and Espresso inside device actions. */
public class TestUiActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        onLifecycleEvent?.invoke("onCreate(Bundle)")
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = LABEL_TEXT })
    }

    override fun onCreate(savedInstanceState: Bundle?, persistentState: PersistableBundle?) {
        onLifecycleEvent?.invoke("onCreate(Bundle,PersistableBundle)")
        super.onCreate(savedInstanceState, persistentState)
        setContentView(TextView(this).apply { text = LABEL_TEXT })
    }

    public companion object {
        public const val LABEL_TEXT: String = "Hello Backup Action"

        @JvmStatic internal var onLifecycleEvent: ((String) -> Unit)? = null
    }
}
