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

package androidx.mediarouter.app;

import static com.google.common.truth.Truth.assertThat;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.IntentFilter;
import android.os.Looper;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ListView;

import androidx.mediarouter.R;
import androidx.mediarouter.media.MediaRouteDescriptor;
import androidx.mediarouter.media.MediaRouteProvider;
import androidx.mediarouter.media.MediaRouteProviderDescriptor;
import androidx.mediarouter.media.MediaRouteSelector;
import androidx.mediarouter.media.MediaRouter;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Config.TARGET_SDK})
public class MediaRouteChooserDialogTest {
    private static final String TEST_CATEGORY = "androidx.mediarouter.test.CATEGORY_TEST";
    private static final String TEST_ROUTE_ID = "test_route_id";
    private static final String TEST_ROUTE_NAME = "Family room TV";

    private Activity mActivity;
    private MediaRouter mRouter;
    private FakeMediaRouteProvider mProvider;
    private MediaRouteChooserDialog mDialog;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mActivity.setTheme(androidx.appcompat.R.style.Theme_AppCompat);
        AccessibilityManager accessibilityManager =
                mActivity.getSystemService(AccessibilityManager.class);
        shadowOf(accessibilityManager).setEnabled(true);
        mRouter = MediaRouter.getInstance(mActivity);
        mProvider = new FakeMediaRouteProvider(mActivity);
        mRouter.addProvider(mProvider);
    }

    @After
    public void tearDown() {
        if (mDialog != null && mDialog.isShowing()) {
            mDialog.dismiss();
        }
        mRouter.removeProvider(mProvider);
        MediaRouter.resetGlobalRouter();
    }

    @Test
    public void routeItem_accessibilityNodeInfo_hasButtonRoleAndClickAction() {
        View itemView = showDialogAndGetFirstRouteItemView(new MediaRouteChooserDialog(mActivity));

        AccessibilityNodeInfo nodeInfo = itemView.createAccessibilityNodeInfo();

        assertThat(nodeInfo.getClassName().toString()).isEqualTo(Button.class.getName());
        assertThat(nodeInfo.isClickable()).isTrue();
        assertThat(nodeInfo.getActionList())
                .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
    }

    @Test
    public void routeItem_performAccessibilityClick_selectsRoute() {
        View itemView = showDialogAndGetFirstRouteItemView(new MediaRouteChooserDialog(mActivity));

        boolean performed =
                itemView.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_CLICK, /* arguments= */ null);

        assertThat(performed).isTrue();
        assertThat(mProvider.mSelectedRouteId).isEqualTo(TEST_ROUTE_ID);
    }

    @Test
    public void routeAdapter_attachedToPlainListView_preservesButtonRoleAndAccessibilityClick() {
        ListView dialogListView = showDialogAndGetListView(new MediaRouteChooserDialog(mActivity));
        ListView plainListView = new ListView(mDialog.getContext());
        plainListView.setAdapter(dialogListView.getAdapter());
        plainListView.setOnItemClickListener(dialogListView.getOnItemClickListener());
        mDialog.setContentView(plainListView);
        View itemView = layoutListViewAndGetFirstChild(plainListView);

        AccessibilityNodeInfo nodeInfo = itemView.createAccessibilityNodeInfo();
        boolean performed =
                itemView.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_CLICK, /* arguments= */ null);

        assertThat(nodeInfo.getClassName().toString()).isEqualTo(Button.class.getName());
        assertThat(nodeInfo.isClickable()).isTrue();
        assertThat(nodeInfo.getActionList())
                .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
        assertThat(performed).isTrue();
        assertThat(mProvider.mSelectedRouteId).isEqualTo(TEST_ROUTE_ID);
    }

    @Test
    public void disabledRouteItem_accessibilityNodeInfo_notClickableAndClickActionIgnored() {
        mProvider.setRouteEnabled(false);
        MediaRouteChooserDialog dialog =
                new MediaRouteChooserDialog(mActivity) {
                    @Override
                    public boolean onFilterRoute(MediaRouter.@NonNull RouteInfo route) {
                        return !route.isDefaultOrBluetooth()
                                && route.matchesSelector(getRouteSelector());
                    }
                };
        View itemView = showDialogAndGetFirstRouteItemView(dialog);

        AccessibilityNodeInfo nodeInfo = itemView.createAccessibilityNodeInfo();
        boolean performed =
                itemView.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_CLICK, /* arguments= */ null);

        assertThat(nodeInfo.getClassName().toString()).isEqualTo(Button.class.getName());
        assertThat(nodeInfo.isEnabled()).isFalse();
        assertThat(nodeInfo.isClickable()).isFalse();
        assertThat(nodeInfo.getActionList())
                .doesNotContain(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
        assertThat(performed).isFalse();
        assertThat(mProvider.mSelectedRouteId).isNull();
    }

    private View showDialogAndGetFirstRouteItemView(MediaRouteChooserDialog dialog) {
        return layoutListViewAndGetFirstChild(showDialogAndGetListView(dialog));
    }

    private ListView showDialogAndGetListView(MediaRouteChooserDialog dialog) {
        MediaRouteSelector selector =
                new MediaRouteSelector.Builder().addControlCategory(TEST_CATEGORY).build();
        // Advance past MediaRouteChooserDialog.UPDATE_ROUTES_DELAY_MS (300 ms).
        shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        mDialog = dialog;
        mDialog.setRouteSelector(selector);
        mDialog.show();
        shadowOf(Looper.getMainLooper()).idle();
        ListView listView = mDialog.findViewById(R.id.mr_chooser_list);
        assertThat(listView).isNotNull();
        assertThat(listView.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(listView.getAdapter().getCount()).isEqualTo(1);
        return listView;
    }

    private static View layoutListViewAndGetFirstChild(ListView listView) {
        listView.measure(
                View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY));
        listView.layout(0, 0, 500, 500);
        assertThat(listView.getChildCount()).isGreaterThan(0);
        return listView.getChildAt(0);
    }

    private static final class FakeMediaRouteProvider extends MediaRouteProvider {
        @Nullable String mSelectedRouteId;

        FakeMediaRouteProvider(@NonNull Context context) {
            super(context);
            setRouteEnabled(true);
        }

        void setRouteEnabled(boolean enabled) {
            IntentFilter controlFilter = new IntentFilter();
            controlFilter.addCategory(TEST_CATEGORY);
            MediaRouteDescriptor routeDescriptor =
                    new MediaRouteDescriptor.Builder(TEST_ROUTE_ID, TEST_ROUTE_NAME)
                            .addControlFilter(controlFilter)
                            .setEnabled(enabled)
                            .build();
            setDescriptor(
                    new MediaRouteProviderDescriptor.Builder().addRoute(routeDescriptor).build());
        }

        @Override
        public @NonNull RouteController onCreateRouteController(@NonNull String routeId) {
            return new RouteController() {
                @Override
                public void onSelect() {
                    mSelectedRouteId = routeId;
                }
            };
        }
    }
}
