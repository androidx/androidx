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

package androidx.glance.adaptive.appwidget.renderer

import android.content.Context
import android.widget.RemoteViews
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class AppWidgetRenderResultTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun fromRemoteViews_passesContextAndSize() = runTest {
        var observedContext: Context? = null
        var observedSize: GlanceSurfaceSize? = null
        val expected = RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
        val result = AppWidgetRenderResult.fromRemoteViews { ctx, size ->
            yield()
            observedContext = ctx
            observedSize = size
            expected
        }
        val size = GlanceSurfaceSize(widthDp = 240, heightDp = 120)

        val actual = result.toRemoteViews(context, size)

        assertThat(observedContext).isSameInstanceAs(context)
        assertThat(observedSize).isEqualTo(size)
        assertThat(actual).isSameInstanceAs(expected)
    }

    @Test
    fun fromRemoteViews_passesZeroSize() = runTest {
        var observedSize: GlanceSurfaceSize? = null
        val result = AppWidgetRenderResult.fromRemoteViews { ctx, size ->
            observedSize = size
            RemoteViews(ctx.packageName, android.R.layout.simple_list_item_1)
        }

        assertThat(result.toRemoteViews(context, GlanceSurfaceSize(0, 0))).isNotNull()

        assertThat(observedSize).isEqualTo(GlanceSurfaceSize(0, 0))
    }

    @Test
    fun fromRemoteViews_invokesProviderOnEachCallWithoutCaching() = runTest {
        val observedSizes = mutableListOf<GlanceSurfaceSize>()
        val result = AppWidgetRenderResult.fromRemoteViews { ctx, size ->
            observedSizes += size
            RemoteViews(ctx.packageName, android.R.layout.simple_list_item_1)
        }
        assertThat(observedSizes).isEmpty()
        val firstSize = GlanceSurfaceSize(100, 80)
        val secondSize = GlanceSurfaceSize(240, 120)

        val first = result.toRemoteViews(context, firstSize)
        val second = result.toRemoteViews(context, secondSize)
        val repeatedFirst = result.toRemoteViews(context, firstSize)

        assertThat(observedSizes).containsExactly(firstSize, secondSize, firstSize).inOrder()
        assertThat(first).isNotSameInstanceAs(second)
        assertThat(repeatedFirst).isNotSameInstanceAs(first)
    }
}
