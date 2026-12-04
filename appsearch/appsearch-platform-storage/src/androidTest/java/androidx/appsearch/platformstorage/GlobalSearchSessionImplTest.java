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
// @exportToFramework:skipFile()
package androidx.appsearch.platformstorage;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.content.Context;
import android.os.Build;

import androidx.annotation.OptIn;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.app.Features;
import androidx.appsearch.app.GlobalSearchSession;
import androidx.appsearch.observer.DocumentChangeResponse;
import androidx.appsearch.observer.ObserverSpec;
import androidx.appsearch.observer.OfflineObserverPaginationToken;
import androidx.appsearch.testutil.TestPlatformApiAdapter;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SdkSuppress;

import org.junit.After;
import org.junit.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
@OptIn(markerClass = ExperimentalAppSearchApi.class)
public class GlobalSearchSessionImplTest {
    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private GlobalSearchSession mGlobalSearchSession;

    @After
    public void tearDown() {
        if (mGlobalSearchSession != null) {
            mGlobalSearchSession.close();
        }
        mExecutor.shutdown();
    }

    @Test
    public void testGetDocumentChangesAsync_defaultAdapter_throwsUnsupported() throws Exception {
        mGlobalSearchSession = PlatformStorage.createGlobalSearchSessionAsync(
                new PlatformStorage.GlobalSearchContext.Builder(mContext)
                        .setWorkerExecutor(mExecutor)
                        .build()).get();

        UnsupportedOperationException e = assertThrows(UnsupportedOperationException.class,
                () -> mGlobalSearchSession.getDocumentChangesAsync(
                        mContext.getPackageName(),
                        new ObserverSpec.Builder().build(),
                        new OfflineObserverPaginationToken(/*lastSyncTimestampMillis=*/0)));
        assertThat(e).hasMessageThat()
                .contains(Features.GLOBAL_SEARCH_SESSION_GET_DOCUMENT_CHANGES);
    }

    @Test
    public void testGetDocumentChangesAsync_delegatesToPlatformApiAdapter() throws Exception {
        TestPlatformApiAdapter adapter = new TestPlatformApiAdapter();
        mGlobalSearchSession = PlatformStorage.createGlobalSearchSessionAsync(
                new PlatformStorage.GlobalSearchContext.Builder(mContext)
                        .setWorkerExecutor(mExecutor)
                        .setPlatformApiAdapter(adapter)
                        .build()).get();
        ObserverSpec spec = new ObserverSpec.Builder().addFilterSchemas("Email").build();
        OfflineObserverPaginationToken token =
                new OfflineObserverPaginationToken(/*lastSyncTimestampMillis=*/1234L);

        DocumentChangeResponse response = mGlobalSearchSession.getDocumentChangesAsync(
                "com.example.target", spec, token).get();

        // The adapter is called exactly once with the session's platform session and executor,
        // and the arguments passed through unchanged.
        assertThat(adapter.getGetDocumentChangesCallCount()).isEqualTo(1);
        assertThat(adapter.getPlatformSession()).isNotNull();
        assertThat(adapter.getTargetPackageName()).isEqualTo("com.example.target");
        assertThat(adapter.getSpec()).isSameInstanceAs(spec);
        assertThat(adapter.getPaginationToken()).isSameInstanceAs(token);
        assertThat(adapter.getExecutor()).isSameInstanceAs(mExecutor);
        // The adapter's result is returned to the caller.
        assertThat(response).isEqualTo(TestPlatformApiAdapter.DOCUMENT_CHANGE_RESPONSE);
    }

    @Test
    public void testGetDocumentChangesAsync_nullArguments_throw() throws Exception {
        TestPlatformApiAdapter adapter = new TestPlatformApiAdapter();
        mGlobalSearchSession = PlatformStorage.createGlobalSearchSessionAsync(
                new PlatformStorage.GlobalSearchContext.Builder(mContext)
                        .setWorkerExecutor(mExecutor)
                        .setPlatformApiAdapter(adapter)
                        .build()).get();
        ObserverSpec spec = new ObserverSpec.Builder().build();
        OfflineObserverPaginationToken token =
                new OfflineObserverPaginationToken(/*lastSyncTimestampMillis=*/0);

        assertThrows(NullPointerException.class,
                () -> mGlobalSearchSession.getDocumentChangesAsync(null, spec, token));
        assertThrows(NullPointerException.class,
                () -> mGlobalSearchSession.getDocumentChangesAsync(
                        mContext.getPackageName(), null, token));
        assertThrows(NullPointerException.class,
                () -> mGlobalSearchSession.getDocumentChangesAsync(
                        mContext.getPackageName(), spec, null));
        assertThat(adapter.getGetDocumentChangesCallCount()).isEqualTo(0);
    }
}
