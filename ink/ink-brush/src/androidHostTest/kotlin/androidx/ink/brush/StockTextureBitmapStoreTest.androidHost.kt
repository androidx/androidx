/*
 * Copyright (C) 2025 The Android Open Source Project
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

package androidx.ink.brush

import android.graphics.BitmapFactory
import androidx.ink.brush.test.R
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalInkCustomBrushApi::class)
class StockTextureBitmapStoreTest {
    val resources = RuntimeEnvironment.getApplication().resources
    val textureStore = StockTextureBitmapStore(resources)

    @Test
    fun get_returnsNullForUnknownTextureId() {
        val id = "nonsense"

        assertThat(textureStore.contains(id)).isFalse()
        assertThat(textureStore.get(id)).isNull()
    }

    @Test
    fun addTexture_addsTexture() {
        val id = "custom texture ID"
        val bitmap = checkNotNull(BitmapFactory.decodeResource(resources, R.drawable.emoji_check))

        assertThat(textureStore.contains(id)).isFalse()
        assertThat(textureStore.addTexture(id, bitmap)).isNull()
        assertThat(textureStore.contains(id)).isTrue()
        assertThat(textureStore.get(id)).isEqualTo(bitmap)
    }

    @Test
    fun addTexture_overwritesTexture() {
        val id = "custom texture ID"
        val bitmap1 = checkNotNull(BitmapFactory.decodeResource(resources, R.drawable.emoji_check))
        val bitmap2 = checkNotNull(BitmapFactory.decodeResource(resources, R.drawable.emoji_heart))

        assertThat(textureStore.addTexture(id, bitmap1)).isNull()
        assertThat(textureStore.addTexture(id, bitmap2)).isEqualTo(bitmap1)
        assertThat(textureStore.get(id)).isEqualTo(bitmap2)
    }
}
