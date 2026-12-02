/*
 * Copyright (C) 2016 The Android Open Source Project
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

import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;

import org.jspecify.annotations.NonNull;

public class TestUtils {
    public static MediaRouter.RouteInfo createRouteInfo(String id, String name) {
        MediaRouteDescriptor descriptor = new MediaRouteDescriptor.Builder(id, name).build();
        MediaRouter.RouteInfo routeInfo = new MediaRouter.RouteInfo(null, null, null);
        routeInfo.updateDescriptor(descriptor);
        return routeInfo;
    }

    /**
     * Parcels {@code source} and reads it back with the boot {@link ClassLoader} ({@code null}),
     * simulating a cross-process {@link Bundle} whose custom {@link Parcelable} entries fail to
     * unparcel with {@link android.os.BadParcelableException}.
     */
    public static Bundle parcelAndReadWithBootClassLoader(@NonNull Bundle source) {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(source);
            parcel.setDataPosition(0);
            return parcel.readBundle(/* loader= */ null);
        } finally {
            parcel.recycle();
        }
    }

    /** A custom {@link Parcelable} unknown to the boot {@link ClassLoader}. */
    public static final class TestParcelable implements Parcelable {
        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {}

        public static final Creator<TestParcelable> CREATOR =
                new Creator<TestParcelable>() {
                    @Override
                    public TestParcelable createFromParcel(Parcel in) {
                        return new TestParcelable();
                    }

                    @Override
                    public TestParcelable[] newArray(int size) {
                        return new TestParcelable[size];
                    }
                };
    }
}
