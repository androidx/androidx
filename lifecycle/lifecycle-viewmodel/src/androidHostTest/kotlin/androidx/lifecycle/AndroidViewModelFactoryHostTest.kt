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

package androidx.lifecycle

import android.app.Application
import androidx.kruth.assertThat
import org.junit.Test

class AndroidViewModelFactoryHostTest {

    @Test
    fun getInstance_sameApplication_returnsSameFactory() {
        val app = Application()

        val factory1 = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
        val factory2 = ViewModelProvider.AndroidViewModelFactory.getInstance(app)

        assertThat(factory2).isSameInstanceAs(factory1)
    }

    @Test
    fun getInstance_differentApplication_returnsNewFactoryWithUpdatedApplication() {
        val app1 = Application()
        val app2 = Application()

        val factory1 = ViewModelProvider.AndroidViewModelFactory.getInstance(app1)
        val factory2 = ViewModelProvider.AndroidViewModelFactory.getInstance(app2)

        assertThat(factory2).isNotSameInstanceAs(factory1)

        val viewModel = factory2.create(TestAndroidViewModel::class.java)
        assertThat(viewModel.getApplication<Application>()).isSameInstanceAs(app2)
    }

    class TestAndroidViewModel(application: Application) : AndroidViewModel(application)
}
