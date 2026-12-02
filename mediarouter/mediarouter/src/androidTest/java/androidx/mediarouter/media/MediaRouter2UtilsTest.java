/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.mediarouter.media;

import static androidx.mediarouter.media.MediaRouter2Utils.KEY_CONTROL_FILTERS;
import static androidx.mediarouter.media.MediaRouter2Utils.KEY_DEVICE_TYPE;
import static androidx.mediarouter.media.MediaRouter2Utils.KEY_EXTRAS;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.content.Intent;
import android.content.IntentFilter;
import android.media.MediaRoute2Info;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Test for {@link MediaRouter2Utils}. */
@SmallTest
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
@RunWith(AndroidJUnit4.class)
public class MediaRouter2UtilsTest {

    private static final String FAKE_MEDIA_ROUTE_DESCRIPTOR_ID = "fake_id";
    private static final String FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME = "fake_name";
    private static final String FAKE_MEDIA_ROUTE_DESCRIPTION = "fake_description";
    private static final String FAKE_CUSTOM_FEATURE = "androidx.mediarouter.test.CUSTOM_FEATURE";
    private static final String FAKE_EXTRA_KEY = "custom_extra_key";
    private static final String FAKE_EXTRA_VALUE = "custom_extra_value";
    private static final String FAKE_ICON_URI = "https://example.com/icon.png";
    private static final int FAKE_VOLUME = 5;
    private static final int FAKE_VOLUME_MAX = 15;
    private static final String FAKE_PERMISSION_ONE = "some.permission.one";
    private static final String FAKE_PERMISSION_TWO = "some.permission.two";
    private static final String FOREIGN_PARCELABLE_KEY = "foreign_parcelable_key";
    private static final String FAKE_ORIGINAL_ROUTE_ID = "original_route_id";

    /**
     * Placeholder bundle for {@link MediaRouter2Utils#toMediaRouteDescriptor} to treat passed
     * {@link MediaRoute2Info} instances as AndroidX routes.
     */
    private static final Bundle PLACEHOLDER_EXTRAS_BUNDLE;

    static {
        PLACEHOLDER_EXTRAS_BUNDLE = new Bundle();
        PLACEHOLDER_EXTRAS_BUNDLE.putBundle(KEY_EXTRAS, new Bundle());
        PLACEHOLDER_EXTRAS_BUNDLE.putInt(
                KEY_DEVICE_TYPE, MediaRouter.RouteInfo.DEVICE_TYPE_UNKNOWN);
        PLACEHOLDER_EXTRAS_BUNDLE.putParcelableArrayList(KEY_CONTROL_FILTERS, new ArrayList<>());
    }

    @Test
    public void toFwkMediaRoute2Info_withValidDescriptor_returnsInstance() {
        MediaRouteDescriptor descriptor =
                new MediaRouteDescriptor.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .build();
        MediaRoute2Info mediaRoute2Info = MediaRouter2Utils.toFwkMediaRoute2Info(descriptor);
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, mediaRoute2Info.getId());
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME, mediaRoute2Info.getName());
    }

    @Test
    public void toFwkMediaRoute2Info_withEmptyIdOrName_returnsNull() {
        MediaRouteDescriptor descriptorWithEmptyId =
                new MediaRouteDescriptor.Builder(/* id= */ "", FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .build();
        assertNull(MediaRouter2Utils.toFwkMediaRoute2Info(descriptorWithEmptyId));
        MediaRouteDescriptor descriptorWithEmptyName =
                new MediaRouteDescriptor.Builder(FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, /* name= */ "")
                        .build();
        assertNull(MediaRouter2Utils.toFwkMediaRoute2Info(descriptorWithEmptyName));
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, codeName = "UpsideDownCake")
    @Test
    public void toFwkMediaRoute2Info_withDeduplicationIds() {
        HashSet<String> dedupIds = new HashSet<>();
        dedupIds.add("dedup_id1");
        dedupIds.add("dedup_id2");
        MediaRouteDescriptor descriptor =
                new MediaRouteDescriptor.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .setDeduplicationIds(dedupIds)
                        .build();
        assertEquals(
                dedupIds,
                MediaRouter2Utils.toFwkMediaRoute2Info(descriptor).getDeduplicationIds());
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, codeName = "UpsideDownCake")
    @Test
    public void toMediaRouteDescriptor_withDeduplicationIds() {
        HashSet<String> dedupIds = new HashSet<>();
        dedupIds.add("dedup_id1");
        dedupIds.add("dedup_id2");

        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setDeduplicationIds(dedupIds)
                        .setExtras(PLACEHOLDER_EXTRAS_BUNDLE)
                        .build();
        assertEquals(
                dedupIds,
                MediaRouter2Utils.toMediaRouteDescriptor(routeInfo).getDeduplicationIds());
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, codeName = "UpsideDownCake")
    @Test
    public void toMediaRouteDescriptor_withDeviceType_setsCorrectType() {
        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setType(MediaRoute2Info.TYPE_REMOTE_AUDIO_VIDEO_RECEIVER)
                        .setExtras(PLACEHOLDER_EXTRAS_BUNDLE)
                        .build();

        assertEquals(
                MediaRouter.RouteInfo.DEVICE_TYPE_AUDIO_VIDEO_RECEIVER,
                MediaRouter2Utils.toMediaRouteDescriptor(routeInfo).getDeviceType());
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, codeName = "UpsideDownCake")
    @Test
    public void toFwkMediaRoute2Info_withType_setsCorrectDeviceType() {
        MediaRouteDescriptor descriptor =
                new MediaRouteDescriptor.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .setDeviceType(MediaRouter.RouteInfo.DEVICE_TYPE_TV)
                        .build();
        assertEquals(
                MediaRoute2Info.TYPE_REMOTE_TV,
                MediaRouter2Utils.toFwkMediaRoute2Info(descriptor).getType());
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES_FULL.BAKLAVA_1, codeName = "Baklava")
    @Test
    public void toMediaRouteDescriptor_withoutRequiredPermissions_noErrors() {
        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                        FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setExtras(PLACEHOLDER_EXTRAS_BUNDLE)
                        .build();

        MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(routeInfo);

        assertThat(descriptor.getRequiredPermissions()).isEmpty();
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES_FULL.BAKLAVA_1, codeName = "Baklava")
    @Test
    public void toMediaRouteDescriptor_withRequiredPermissions_setsCorrectPermissions() {
        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                        FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setExtras(PLACEHOLDER_EXTRAS_BUNDLE)
                        .setRequiredPermissions(
                                List.of(Set.of(FAKE_PERMISSION_ONE, FAKE_PERMISSION_TWO)))
                        .build();

        MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(routeInfo);
        assertThat(descriptor).isNotNull();
        assertThat(descriptor.getRequiredPermissions()).containsExactlyElementsIn(
                List.of(Set.of(FAKE_PERMISSION_ONE, FAKE_PERMISSION_TWO)));
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES_FULL.BAKLAVA_1, codeName = "Baklava")
    @Test
    public void toFwkMediaRoute2Info_withoutRequiredPermissions_noErrors() {
        MediaRouteDescriptor descriptor =
                new MediaRouteDescriptor.Builder(
                        FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .build();

        // This should not get any exceptions.
        MediaRoute2Info routeInfo = MediaRouter2Utils.toFwkMediaRoute2Info(descriptor);

        assertThat(routeInfo.getRequiredPermissions()).isEmpty();
    }


    @SdkSuppress(minSdkVersion = Build.VERSION_CODES_FULL.BAKLAVA_1, codeName = "Baklava")
    @Test
    public void toFwkMediaRoute2Info_withRequiredPermissions_setsCorrectPermissions() {
        MediaRouteDescriptor descriptor =
                new MediaRouteDescriptor.Builder(
                        FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .setRequiredPermissions(
                                List.of(Set.of(FAKE_PERMISSION_ONE, FAKE_PERMISSION_TWO)))
                        .build();

        MediaRoute2Info routeInfo = MediaRouter2Utils.toFwkMediaRoute2Info(descriptor);

        assertThat(routeInfo.getRequiredPermissions()).containsExactlyElementsIn(
                List.of(Set.of(FAKE_PERMISSION_ONE, FAKE_PERMISSION_TWO)));
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    @Test
    public void toMediaRouteDescriptor_withPollutedControlFilters_ignoresInvalidTypes() {
        Bundle extras = new Bundle();
        extras.putBundle(KEY_EXTRAS, new Bundle());
        extras.putInt(KEY_DEVICE_TYPE, MediaRouter.RouteInfo.DEVICE_TYPE_UNKNOWN);
        ArrayList<Parcelable> pollutedList = new ArrayList<>();
        pollutedList.add(new IntentFilter("fakeControlAction"));
        pollutedList.add(new Intent());
        extras.putParcelableArrayList(KEY_CONTROL_FILTERS, pollutedList);
        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setExtras(extras)
                        .build();

        MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(routeInfo);

        assertThat(descriptor).isNotNull();
        List<IntentFilter> controlFilters = descriptor.getControlFilters();
        assertThat(controlFilters).hasSize(1);
        assertEquals("fakeControlAction", controlFilters.get(0).getAction(0));
    }

    @Test
    public void toMediaRouteDescriptor_withoutAndroidXExtras_convertsStandardFieldsAndFeatures() {
        Bundle rawExtras = new Bundle();
        rawExtras.putString(FAKE_EXTRA_KEY, FAKE_EXTRA_VALUE);
        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .addFeature(FAKE_CUSTOM_FEATURE)
                        .addFeature(MediaRouter2Utils.FEATURE_EMPTY)
                        .setDescription(FAKE_MEDIA_ROUTE_DESCRIPTION)
                        .setIconUri(Uri.parse(FAKE_ICON_URI))
                        .setConnectionState(MediaRoute2Info.CONNECTION_STATE_CONNECTED)
                        .setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
                        .setVolumeMax(FAKE_VOLUME_MAX)
                        .setVolume(FAKE_VOLUME)
                        .setExtras(rawExtras)
                        .build();

        MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(routeInfo);

        assertThat(descriptor).isNotNull();
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, descriptor.getId());
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME, descriptor.getName());
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTION, descriptor.getDescription());
        assertEquals(Uri.parse(FAKE_ICON_URI), descriptor.getIconUri());
        assertEquals(
                MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTED, descriptor.getConnectionState());
        assertEquals(
                MediaRouter.RouteInfo.PLAYBACK_VOLUME_VARIABLE, descriptor.getVolumeHandling());
        assertEquals(FAKE_VOLUME_MAX, descriptor.getVolumeMax());
        assertEquals(FAKE_VOLUME, descriptor.getVolume());
        assertEquals(MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE, descriptor.getPlaybackType());
        assertThat(descriptor.getExtras()).isNotNull();
        assertEquals(FAKE_EXTRA_VALUE, descriptor.getExtras().getString(FAKE_EXTRA_KEY));

        assertThat(getControlFilterCategories(descriptor))
                .containsExactly(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK, FAKE_CUSTOM_FEATURE);
    }

    @Test
    public void toMediaRouteDescriptor_withNullExtras_returnsDescriptor() {
        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(FAKE_CUSTOM_FEATURE)
                        .build();

        MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(routeInfo);

        assertThat(descriptor).isNotNull();
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, descriptor.getId());
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME, descriptor.getName());
        assertThat(descriptor.getExtras()).isNull();
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, codeName = "UpsideDownCake")
    @Test
    public void toMediaRouteDescriptor_withoutAndroidXExtras_setsDeviceType() {
        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setType(MediaRoute2Info.TYPE_REMOTE_SPEAKER)
                        .build();

        MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(routeInfo);

        assertThat(descriptor).isNotNull();
        assertEquals(MediaRouter.RouteInfo.DEVICE_TYPE_REMOTE_SPEAKER, descriptor.getDeviceType());
    }

    @Test
    public void toMediaRouteDescriptor_withoutAndroidXExtras_mapsLiveFeaturesToCategories() {
        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_LIVE_AUDIO)
                        .addFeature(MediaRoute2Info.FEATURE_LIVE_VIDEO)
                        .build();

        MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(routeInfo);

        assertThat(descriptor).isNotNull();
        assertThat(getControlFilterCategories(descriptor))
                .containsExactly(
                        MediaControlIntent.CATEGORY_LIVE_AUDIO,
                        MediaControlIntent.CATEGORY_LIVE_VIDEO);
    }

    @Test
    public void toMediaRouteDescriptor_withUnparcelableAndroidXExtras_fallsBackWithNullExtras() {
        Bundle sourceExtras = new Bundle();
        sourceExtras.putParcelable(FOREIGN_PARCELABLE_KEY, new TestUtils.TestParcelable());
        sourceExtras.putBundle(KEY_EXTRAS, new Bundle());
        sourceExtras.putInt(KEY_DEVICE_TYPE, MediaRouter.RouteInfo.DEVICE_TYPE_TV);
        ArrayList<Parcelable> unparcelableFilters = new ArrayList<>();
        unparcelableFilters.add(new TestUtils.TestParcelable());
        sourceExtras.putParcelableArrayList(KEY_CONTROL_FILTERS, unparcelableFilters);

        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setExtras(TestUtils.parcelAndReadWithBootClassLoader(sourceExtras))
                        .build();

        MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(routeInfo);

        assertThat(descriptor).isNotNull();
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, descriptor.getId());
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME, descriptor.getName());
        assertThat(descriptor.getExtras()).isNull();
        assertEquals(MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE, descriptor.getPlaybackType());
        assertThat(getControlFilterCategories(descriptor))
                .containsExactly(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK);
    }

    @Test
    public void toMediaRouteDescriptor_withoutAndroidXExtras_withForeignParcelable_succeeds() {
        Bundle sourceExtras = new Bundle();
        sourceExtras.putParcelable(FOREIGN_PARCELABLE_KEY, new TestUtils.TestParcelable());

        MediaRoute2Info routeInfo =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(FAKE_CUSTOM_FEATURE)
                        .setExtras(TestUtils.parcelAndReadWithBootClassLoader(sourceExtras))
                        .build();

        MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(routeInfo);

        assertThat(descriptor).isNotNull();
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, descriptor.getId());
        assertEquals(FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME, descriptor.getName());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            assertThat(descriptor.getExtras()).isNull();
        }
        assertThat(getControlFilterCategories(descriptor)).containsExactly(FAKE_CUSTOM_FEATURE);
    }

    @Test
    public void getOriginalRouteId_withNullOrMissingKey_returnsNull() {
        MediaRoute2Info routeWithoutExtras =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .build();
        assertNull(MediaRouter2Utils.getOriginalRouteId(routeWithoutExtras));

        MediaRoute2Info routeWithEmptyExtras =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setExtras(new Bundle())
                        .build();
        assertNull(MediaRouter2Utils.getOriginalRouteId(routeWithEmptyExtras));
    }

    @Test
    public void getOriginalRouteId_withValidKey_returnsOriginalRouteId() {
        Bundle extras = new Bundle();
        extras.putString(MediaRouter2Utils.KEY_ORIGINAL_ROUTE_ID, FAKE_ORIGINAL_ROUTE_ID);
        MediaRoute2Info route =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setExtras(extras)
                        .build();

        assertEquals(FAKE_ORIGINAL_ROUTE_ID, MediaRouter2Utils.getOriginalRouteId(route));
    }

    @Test
    public void getOriginalRouteId_withUnparcelableExtras_returnsNull() {
        Bundle sourceExtras = new Bundle();
        sourceExtras.putParcelable(FOREIGN_PARCELABLE_KEY, new TestUtils.TestParcelable());
        sourceExtras.putParcelable(
                MediaRouter2Utils.KEY_ORIGINAL_ROUTE_ID, new TestUtils.TestParcelable());

        MediaRoute2Info route =
                new MediaRoute2Info.Builder(
                                FAKE_MEDIA_ROUTE_DESCRIPTOR_ID, FAKE_MEDIA_ROUTE_DESCRIPTOR_NAME)
                        .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                        .setExtras(TestUtils.parcelAndReadWithBootClassLoader(sourceExtras))
                        .build();

        assertNull(MediaRouter2Utils.getOriginalRouteId(route));
    }

    private static List<String> getControlFilterCategories(MediaRouteDescriptor descriptor) {
        List<String> categories = new ArrayList<>();
        for (IntentFilter filter : descriptor.getControlFilters()) {
            for (int i = 0; i < filter.countCategories(); i++) {
                categories.add(filter.getCategory(i));
            }
        }
        return categories;
    }
}
