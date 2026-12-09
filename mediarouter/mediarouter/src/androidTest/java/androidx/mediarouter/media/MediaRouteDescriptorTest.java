/*
 * Copyright (C) 2017 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;

import androidx.core.os.BundleCompat;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Test for {@link MediaRouteDescriptor}.
 */
@RunWith(AndroidJUnit4.class)
public class MediaRouteDescriptorTest {

    private static final String FAKE_MEDIA_ROUTE_NAME = "fakeMediaRouteName";
    private static final String FAKE_MEDIA_ROUTE_ID_1 = "fakeMediaRouteId1";
    private static final String FAKE_MEDIA_ROUTE_ID_2 = "fakeMediaRouteId2";
    private static final String FAKE_MEDIA_ROUTE_ID_3 = "fakeMediaRouteId3";
    private static final String FAKE_MEDIA_ROUTE_ID_4 = "fakeMediaRouteId4";
    private static final String FAKE_CONTROL_ACTION_1 = "fakeControlAction1";
    private static final String FAKE_CONTROL_ACTION_2 = "fakeControlAction2";
    private static final String FAKE_PACKAGE_NAME = "com.sample.example";
    private static final String FAKE_PERMISSION_ONE = "some.permission.one";
    private static final String FAKE_PERMISSION_TWO = "some.permission.two";

    @Test
    @SmallTest
    public void testBuilder() {
        // Tests addGroupMemberId
        MediaRouteDescriptor routeDescriptor = new MediaRouteDescriptor.Builder(
                FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                .addGroupMemberId(FAKE_MEDIA_ROUTE_ID_2)
                .build();
        final List<String> memberIds1 = routeDescriptor.getGroupMemberIds();
        assertEquals(1, memberIds1.size());
        assertEquals(FAKE_MEDIA_ROUTE_ID_2, memberIds1.get(0));

        // Test addGroupMemberIds
        List<String> addingIds = new ArrayList<>();
        addingIds.add(FAKE_MEDIA_ROUTE_ID_3);
        addingIds.add(FAKE_MEDIA_ROUTE_ID_4);
        routeDescriptor = new MediaRouteDescriptor.Builder(routeDescriptor)
                .addGroupMemberIds(addingIds)
                .build();
        final List<String> memberIds2 = routeDescriptor.getGroupMemberIds();
        assertEquals(3, memberIds2.size());
        assertEquals(FAKE_MEDIA_ROUTE_ID_2, memberIds2.get(0));
        assertEquals(FAKE_MEDIA_ROUTE_ID_3, memberIds2.get(1));
        assertEquals(FAKE_MEDIA_ROUTE_ID_4, memberIds2.get(2));

        // Test removeGroupMemberId
        routeDescriptor = new MediaRouteDescriptor.Builder(routeDescriptor)
                .removeGroupMemberId(FAKE_MEDIA_ROUTE_ID_3)
                .build();
        final List<String> memberIds3 = routeDescriptor.getGroupMemberIds();
        assertEquals(2, memberIds3.size());
        assertEquals(FAKE_MEDIA_ROUTE_ID_2, memberIds3.get(0));
        assertEquals(FAKE_MEDIA_ROUTE_ID_4, memberIds3.get(1));

        // Test clearGroupMemberIds
        routeDescriptor = new MediaRouteDescriptor.Builder(routeDescriptor)
                .clearGroupMemberIds()
                .build();
        final List<String> memberIds4 = routeDescriptor.getGroupMemberIds();
        assertTrue(memberIds4.isEmpty());

        // Test addControlFilter
        routeDescriptor = new MediaRouteDescriptor.Builder(routeDescriptor)
                .addControlFilter(new IntentFilter(FAKE_CONTROL_ACTION_1))
                .addControlFilter(new IntentFilter(FAKE_CONTROL_ACTION_2))
                .build();
        final List<IntentFilter> controlFilters1 = routeDescriptor.getControlFilters();
        assertEquals(2, controlFilters1.size());
        assertEquals(FAKE_CONTROL_ACTION_1, controlFilters1.get(0).getAction(0));
        assertEquals(FAKE_CONTROL_ACTION_2, controlFilters1.get(1).getAction(0));

        // Test clearControlFilters
        routeDescriptor = new MediaRouteDescriptor.Builder(routeDescriptor)
                .clearControlFilters()
                .build();
        final List<IntentFilter> controlFilters2 = routeDescriptor.getControlFilters();
        assertTrue(controlFilters2.isEmpty());
    }

    @Test
    @SmallTest
    public void testDefaultIsSystemRouteReturnsFalse() {
        MediaRouteDescriptor routeDescriptor =
                new MediaRouteDescriptor.Builder(FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                        .build();

        assertFalse(routeDescriptor.isSystemRoute());
    }

    @Test
    @SmallTest
    public void testSetIsSystemRoute() {
        MediaRouteDescriptor routeDescriptor =
                new MediaRouteDescriptor.Builder(FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                        .setIsSystemRoute(true)
                        .build();

        assertTrue(routeDescriptor.isSystemRoute());
    }

    @Test
    @SmallTest
    public void testDefaultVisibilityIsPublic() {
        MediaRouteDescriptor routeDescriptor = new MediaRouteDescriptor.Builder(
                FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                .build();

        assertTrue(routeDescriptor.isVisibilityPublic());
    }

    @Test
    @SmallTest
    public void testIsVisibilityRestricted() {
        Set<String> allowedPackages = new HashSet<>();
        allowedPackages.add(FAKE_PACKAGE_NAME);
        MediaRouteDescriptor routeDescriptor = new MediaRouteDescriptor.Builder(
                FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                .setVisibilityRestricted(allowedPackages)
                .build();

        assertFalse(routeDescriptor.isVisibilityPublic());
    }

    @Test
    @SmallTest
    public void testGetAllowedPackagesReturnsNewInstance() {
        Set<String> sampleAllowedPackages = new HashSet<>();
        sampleAllowedPackages.add(FAKE_PACKAGE_NAME);
        MediaRouteDescriptor routeDescriptor = new MediaRouteDescriptor.Builder(
                FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                .setVisibilityRestricted(sampleAllowedPackages)
                .build();

        Set<String> allowedPackages = routeDescriptor.getAllowedPackages();

        assertEquals(sampleAllowedPackages, allowedPackages);
        assertNotSame(sampleAllowedPackages, allowedPackages);
    }

    @Test
    @SmallTest
    public void testGetRequiredPermissions_withNoneSet_IsNotNull() {
        MediaRouteDescriptor routeDescriptor = new MediaRouteDescriptor.Builder(
                FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME).build();

        List<Set<String>> requiredPermissions = routeDescriptor.getRequiredPermissions();

        assertThat(requiredPermissions).isNotNull();
        assertThat(requiredPermissions).isEmpty();
    }

    @Test
    @SmallTest
    public void testSetRequiredPermissions() {
        MediaRouteDescriptor routeDescriptor = new MediaRouteDescriptor.Builder(
                FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                .setRequiredPermissions(List.of(Set.of(FAKE_PERMISSION_ONE, FAKE_PERMISSION_TWO)))
                .build();

        List<Set<String>> requiredPermissions = routeDescriptor.getRequiredPermissions();

        assertThat(requiredPermissions).containsExactlyElementsIn(
                List.of(Set.of(FAKE_PERMISSION_TWO, FAKE_PERMISSION_ONE)));
    }

    @Test
    @SmallTest
    public void testGetControlFiltersReturnsNewInstance() {
        IntentFilter f1 = new IntentFilter();
        f1.addCategory("com.example.androidx.media.CATEGORY_SAMPLE_ROUTE");
        f1.addAction("com.example.androidx.media.action.TAKE_SNAPSHOT");

        IntentFilter f2 = new IntentFilter();
        f2.addCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK);
        f2.addAction(MediaControlIntent.ACTION_PLAY);
        f2.addDataScheme("http");
        f2.addDataScheme("https");
        f2.addDataScheme("rtsp");
        f2.addDataScheme("file");

        IntentFilter f3 = new IntentFilter();
        f3.addCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK);
        f3.addAction(MediaControlIntent.ACTION_SEEK);
        f3.addAction(MediaControlIntent.ACTION_GET_STATUS);
        f3.addAction(MediaControlIntent.ACTION_PAUSE);
        f3.addAction(MediaControlIntent.ACTION_RESUME);
        f3.addAction(MediaControlIntent.ACTION_STOP);

        List<IntentFilter> sampleControlFilters = new ArrayList<>();
        sampleControlFilters.add(f1);
        sampleControlFilters.add(f2);
        sampleControlFilters.add(f3);

        MediaRouteDescriptor routeDescriptor = new MediaRouteDescriptor.Builder(
                FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                .addControlFilter(f1)
                .addControlFilter(f2)
                .addControlFilter(f3)
                .build();

        List<IntentFilter> controlFilters = routeDescriptor.getControlFilters();

        assertEquals(sampleControlFilters, controlFilters);
        assertNotSame(sampleControlFilters, controlFilters);
    }

    @Test
    @SmallTest
    public void testGetGroupMemberIdsReturnsNewInstance() {
        List<String> sampleGroupMemberIds = new ArrayList<>();
        sampleGroupMemberIds.add(FAKE_MEDIA_ROUTE_ID_2);
        sampleGroupMemberIds.add(FAKE_MEDIA_ROUTE_ID_3);
        sampleGroupMemberIds.add(FAKE_MEDIA_ROUTE_ID_4);
        MediaRouteDescriptor routeDescriptor = new MediaRouteDescriptor.Builder(
                FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                .addGroupMemberId(FAKE_MEDIA_ROUTE_ID_2)
                .addGroupMemberId(FAKE_MEDIA_ROUTE_ID_3)
                .addGroupMemberId(FAKE_MEDIA_ROUTE_ID_4)
                .build();

        List<String> groupMemberIds = routeDescriptor.getGroupMemberIds();

        assertEquals(sampleGroupMemberIds, groupMemberIds);
        assertNotSame(sampleGroupMemberIds, groupMemberIds);
    }

    @Test
    @SmallTest
    public void testConstructorUsingBundleReturnsEmptyCollections() {
        MediaRouteDescriptor routeDescriptor = new MediaRouteDescriptor(new Bundle());

        assertTrue(routeDescriptor.getAllowedPackages().isEmpty());
        assertTrue(routeDescriptor.getControlFilters().isEmpty());
        assertTrue(routeDescriptor.getGroupMemberIds().isEmpty());
    }

    @Test
    @SmallTest
    public void testGetGroupMemberIds_bundleWithWrongDataType_returnsEmptyCollection() {
        Bundle bundle = new Bundle();
        bundle.putInt(MediaRouteDescriptor.KEY_GROUP_MEMBER_IDS, 1);
        MediaRouteDescriptor routeDescriptor = MediaRouteDescriptor.fromBundle(bundle);

        List<String> groupMemberIds = routeDescriptor.getGroupMemberIds();

        assertTrue(groupMemberIds.isEmpty());
    }

    @Test
    @SmallTest
    public void testGetControlFilters_bundleWithWrongDataType_returnsEmptyCollection() {
        Bundle bundle = new Bundle();
        bundle.putInt(MediaRouteDescriptor.KEY_CONTROL_FILTERS, 2);
        MediaRouteDescriptor routeDescriptor = MediaRouteDescriptor.fromBundle(bundle);

        List<IntentFilter> controlFilters = routeDescriptor.getControlFilters();

        assertTrue(controlFilters.isEmpty());
    }

    @Test
    @SmallTest
    public void testGetAllowedPackages_bundleWithWrongDataType_returnsEmptyCollection() {
        Bundle bundle = new Bundle();
        bundle.putInt(MediaRouteDescriptor.KEY_ALLOWED_PACKAGES, 3);
        MediaRouteDescriptor routeDescriptor = MediaRouteDescriptor.fromBundle(bundle);

        Set<String> allowedPackages = routeDescriptor.getAllowedPackages();

        assertTrue(allowedPackages.isEmpty());
    }

    @Test
    @SmallTest
    public void testGetGroupMemberIds_bundleWithValidDataType_returnsCollection() {
        Bundle bundle = new Bundle();
        ArrayList<String> validData = new ArrayList<>();
        validData.add(FAKE_MEDIA_ROUTE_ID_1);
        bundle.putStringArrayList(MediaRouteDescriptor.KEY_GROUP_MEMBER_IDS, validData);
        MediaRouteDescriptor routeDescriptor = MediaRouteDescriptor.fromBundle(bundle);

        List<String> groupMemberIds = routeDescriptor.getGroupMemberIds();

        assertThat(groupMemberIds).containsExactly(FAKE_MEDIA_ROUTE_ID_1);
    }

    @Test
    @SmallTest
    public void testGetControlFilters_bundleWithValidDataType_returnsCollection() {
        Bundle bundle = new Bundle();
        ArrayList<IntentFilter> validData = new ArrayList<>();
        validData.add(new IntentFilter(FAKE_CONTROL_ACTION_1));
        bundle.putParcelableArrayList(MediaRouteDescriptor.KEY_CONTROL_FILTERS, validData);
        MediaRouteDescriptor routeDescriptor = MediaRouteDescriptor.fromBundle(bundle);

        List<IntentFilter> controlFilters = routeDescriptor.getControlFilters();

        assertEquals(1, controlFilters.size());
        assertEquals(FAKE_CONTROL_ACTION_1, controlFilters.get(0).getAction(0));
    }

    @Test
    @SmallTest
    public void testGetAllowedPackages_bundleWithValidDataType_returnsCollection() {
        Bundle bundle = new Bundle();
        ArrayList<String> validData = new ArrayList<>();
        validData.add(FAKE_PACKAGE_NAME);
        bundle.putStringArrayList(MediaRouteDescriptor.KEY_ALLOWED_PACKAGES, validData);
        MediaRouteDescriptor routeDescriptor = MediaRouteDescriptor.fromBundle(bundle);

        Set<String> allowedPackages = routeDescriptor.getAllowedPackages();

        assertThat(allowedPackages).containsExactly(FAKE_PACKAGE_NAME);
    }

    @Test
    @SmallTest
    public void testAddControlFilters_withHeapPollutedCollection_ignoresInvalidTypes() {
        List<Object> rawList = new ArrayList<>();
        rawList.add(new IntentFilter(FAKE_CONTROL_ACTION_1));
        rawList.add(new Intent());
        @SuppressWarnings("unchecked")
        Collection<IntentFilter> pollutedCollection =
                (Collection<IntentFilter>) (Collection<?>) rawList;

        MediaRouteDescriptor routeDescriptor =
                new MediaRouteDescriptor.Builder(FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                        .addControlFilters(pollutedCollection)
                        .build();

        List<IntentFilter> controlFilters = routeDescriptor.getControlFilters();
        assertEquals(1, controlFilters.size());
        assertEquals(FAKE_CONTROL_ACTION_1, controlFilters.get(0).getAction(0));
    }

    @Test
    @SmallTest
    public void testFromBundle_withUnparcelableControlFilters_returnsNull() {
        Bundle source = createDefaultRouteBundle();
        source.putParcelableArrayList(
                MediaRouteDescriptor.KEY_CONTROL_FILTERS,
                parcelableList(new TestUtils.TestParcelable()));

        Bundle parceled = TestUtils.parcelAndReadWithBootClassLoader(source);

        assertNull(MediaRouteDescriptor.fromBundle(parceled));

        // Verify caller's original Bundle was not mutated or locked to the boot ClassLoader.
        parceled.setClassLoader(TestUtils.TestParcelable.class.getClassLoader());
        ArrayList<TestUtils.TestParcelable> restored =
                BundleCompat.getParcelableArrayList(
                        parceled,
                        MediaRouteDescriptor.KEY_CONTROL_FILTERS,
                        TestUtils.TestParcelable.class);
        assertThat(restored).hasSize(1);
    }

    @Test
    @SmallTest
    public void testFromBundle_withUnparcelableSettingsIntent_returnsNull() {
        Bundle source = createDefaultRouteBundle();
        source.putParcelable(
                MediaRouteDescriptor.KEY_SETTINGS_INTENT, new TestUtils.TestParcelable());

        Bundle parceled = TestUtils.parcelAndReadWithBootClassLoader(source);

        assertNull(MediaRouteDescriptor.fromBundle(parceled));
    }

    @Test
    @SmallTest
    public void testFromBundle_withUnparcelableExtrasValue_doesNotThrow() {
        Bundle source = createDefaultRouteBundle();
        source.putParcelable(MediaRouteDescriptor.KEY_EXTRAS, new TestUtils.TestParcelable());

        Bundle parceled = TestUtils.parcelAndReadWithBootClassLoader(source);
        MediaRouteDescriptor descriptor = MediaRouteDescriptor.fromBundle(parceled);

        // On API <= 32, getId() triggers eager unparceling and fromBundle() returns null.
        // On API 33+, Bundle.getBundle() does not unwrap Parcel$LazyValue and returns null safely.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            assertNotNull(descriptor);
            assertNull(descriptor.getExtras());
            assertNotNull(descriptor.toString());
        } else {
            assertNull(descriptor);
        }
    }

    @Test
    @SmallTest
    public void testFromBundle_withForeignParcelableInExtras_preservesExtras() {
        String customKey = "custom_parcelable_key";
        Bundle routeExtras = new Bundle();
        routeExtras.putParcelable(customKey, new TestUtils.TestParcelable());
        Bundle source =
                new MediaRouteDescriptor.Builder(FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                        .setExtras(routeExtras)
                        .build()
                        .asBundle();

        Bundle parceled = TestUtils.parcelAndReadWithBootClassLoader(source);
        MediaRouteDescriptor descriptor = MediaRouteDescriptor.fromBundle(parceled);

        assertNotNull(descriptor);
        assertTrue(descriptor.isValid());
        assertEquals(FAKE_MEDIA_ROUTE_ID_1, descriptor.getId());
        assertEquals(FAKE_MEDIA_ROUTE_NAME, descriptor.getName());
        assertNotNull(descriptor.toString());

        Bundle restoredExtras = descriptor.getExtras();
        assertNotNull(restoredExtras);
        restoredExtras.setClassLoader(TestUtils.TestParcelable.class.getClassLoader());
        assertNotNull(
                BundleCompat.getParcelable(
                        restoredExtras, customKey, TestUtils.TestParcelable.class));
    }

    @Test
    @SmallTest
    public void testGetControlFilters_withPollutedBundleList_ignoresInvalidTypes() {
        MediaRouteDescriptor descriptor =
                MediaRouteDescriptor.fromBundle(createBundleWithPollutedControlFilters());

        assertNotNull(descriptor);
        List<IntentFilter> controlFilters = descriptor.getControlFilters();
        assertEquals(1, controlFilters.size());
        assertEquals(FAKE_CONTROL_ACTION_1, controlFilters.get(0).getAction(0));
    }

    @Test
    @SmallTest
    public void testFromBundle_withParceledPollutedControlFilters_doesNotThrow() {
        Bundle parceled =
                TestUtils.parcelAndReadWithBootClassLoader(
                        createBundleWithPollutedControlFilters());
        MediaRouteDescriptor descriptor = MediaRouteDescriptor.fromBundle(parceled);

        assertNotNull(descriptor);
        assertTrue(descriptor.isValid());
        List<IntentFilter> controlFilters = descriptor.getControlFilters();
        // On API 34+, BundleCompat rejects the entire mismatched ArrayList (returning empty);
        // on API 33 and below, non-IntentFilter elements are filtered out individually.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            assertTrue(controlFilters.isEmpty());
        } else {
            assertEquals(1, controlFilters.size());
            assertEquals(FAKE_CONTROL_ACTION_1, controlFilters.get(0).getAction(0));
        }
    }

    @Test
    @SmallTest
    public void testFromBundle_withUnparcelableStringListFields_returnsNull() {
        String[] stringListKeys = {
            MediaRouteDescriptor.KEY_GROUP_MEMBER_IDS,
            MediaRouteDescriptor.KEY_DEDUPLICATION_IDS,
            MediaRouteDescriptor.KEY_ALLOWED_PACKAGES,
        };
        for (String key : stringListKeys) {
            Bundle source = createDefaultRouteBundle();
            source.putParcelableArrayList(key, parcelableList(new TestUtils.TestParcelable()));

            Bundle parceled = TestUtils.parcelAndReadWithBootClassLoader(source);

            assertNull("Expected null for key=" + key, MediaRouteDescriptor.fromBundle(parceled));
        }
    }

    @Test
    @SmallTest
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void testStringListGetters_withPollutedLists_ignoresInvalidTypes() {
        Bundle inMemory = createDefaultRouteBundle();
        ArrayList polluted = new ArrayList();
        polluted.add("valid_entry");
        polluted.add(new Intent());
        inMemory.putStringArrayList(MediaRouteDescriptor.KEY_GROUP_MEMBER_IDS, polluted);
        inMemory.putStringArrayList(MediaRouteDescriptor.KEY_DEDUPLICATION_IDS, polluted);
        inMemory.putStringArrayList(MediaRouteDescriptor.KEY_ALLOWED_PACKAGES, polluted);

        MediaRouteDescriptor inMemoryDescriptor = MediaRouteDescriptor.fromBundle(inMemory);
        assertNotNull(inMemoryDescriptor);
        assertThat(inMemoryDescriptor.getGroupMemberIds()).containsExactly("valid_entry");
        assertThat(inMemoryDescriptor.getDeduplicationIds()).containsExactly("valid_entry");
        assertThat(inMemoryDescriptor.getAllowedPackages()).containsExactly("valid_entry");

        Bundle parceledSource = createDefaultRouteBundle();
        ArrayList<Parcelable> intentList = parcelableList(new Intent());
        parceledSource.putParcelableArrayList(
                MediaRouteDescriptor.KEY_GROUP_MEMBER_IDS, intentList);
        parceledSource.putParcelableArrayList(
                MediaRouteDescriptor.KEY_DEDUPLICATION_IDS, intentList);
        parceledSource.putParcelableArrayList(
                MediaRouteDescriptor.KEY_ALLOWED_PACKAGES, intentList);

        MediaRouteDescriptor parceledDescriptor =
                MediaRouteDescriptor.fromBundle(
                        TestUtils.parcelAndReadWithBootClassLoader(parceledSource));
        assertNotNull(parceledDescriptor);
        assertThat(parceledDescriptor.getGroupMemberIds()).isEmpty();
        assertThat(parceledDescriptor.getDeduplicationIds()).isEmpty();
        assertThat(parceledDescriptor.getAllowedPackages()).isEmpty();
        assertNotNull(parceledDescriptor.toString());
    }

    private static Bundle createDefaultRouteBundle() {
        return new MediaRouteDescriptor.Builder(FAKE_MEDIA_ROUTE_ID_1, FAKE_MEDIA_ROUTE_NAME)
                .build()
                .asBundle();
    }

    private static Bundle createBundleWithPollutedControlFilters() {
        Bundle bundle = createDefaultRouteBundle();
        bundle.putParcelableArrayList(
                MediaRouteDescriptor.KEY_CONTROL_FILTERS,
                parcelableList(new IntentFilter(FAKE_CONTROL_ACTION_1), new Intent()));
        return bundle;
    }

    private static ArrayList<Parcelable> parcelableList(Parcelable... items) {
        return new ArrayList<>(Arrays.asList(items));
    }
}
