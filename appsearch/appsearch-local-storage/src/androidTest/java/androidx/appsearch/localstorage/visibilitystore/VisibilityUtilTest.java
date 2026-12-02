/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.appsearch.localstorage.visibilitystore;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import androidx.annotation.OptIn;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.app.InternalVisibilityConfig;
import androidx.appsearch.app.PackageIdentifier;
import androidx.appsearch.app.SchemaVisibilityConfig;
import androidx.appsearch.flags.Flags;
import androidx.appsearch.testutil.AppSearchTestUtils;
import androidx.appsearch.testutil.flags.RequiresFlagsDisabled;
import androidx.appsearch.testutil.flags.RequiresFlagsEnabled;

import com.google.common.collect.ImmutableSet;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;

public class VisibilityUtilTest {
    @Rule public final RuleChain mRuleChain = AppSearchTestUtils.createCommonTestRules();

    @Test
    public void testIsSchemaSearchableByCaller_selfAccessDefaultAllowed() {
        CallerAccess callerAccess = new CallerAccess("package1");
        assertThat(VisibilityUtil.isSchemaSearchableByCaller(callerAccess,
                /*targetPackageName=*/ "package1",
                /*prefixedSchema=*/ "schema",
                /*visibilityStore=*/ null,
                /*visibilityChecker=*/ null)).isTrue();
        assertThat(VisibilityUtil.isSchemaSearchableByCaller(callerAccess,
                /*targetPackageName=*/ "package2",
                /*prefixedSchema=*/ "schema",
                /*visibilityStore=*/ null,
                /*visibilityChecker=*/ null)).isFalse();
    }

    @Test
    public void testIsSchemaSearchableByCaller_selfAccessNotAllowed() {
        CallerAccess callerAccess = new CallerAccess("package1") {
            @Override
            public boolean doesCallerHaveSelfAccess() {
                return false;
            }
        };
        assertThat(VisibilityUtil.isSchemaSearchableByCaller(callerAccess,
                /*targetPackageName=*/ "package1",
                /*prefixedSchema=*/ "schema",
                /*visibilityStore=*/ null,
                /*visibilityChecker=*/ null)).isFalse();
        assertThat(VisibilityUtil.isSchemaSearchableByCaller(callerAccess,
                /*targetPackageName=*/ "package2",
                /*prefixedSchema=*/ "schema",
                /*visibilityStore=*/ null,
                /*visibilityChecker=*/ null)).isFalse();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_PCC_DATA_ENCAPSULATION)
    public void testIsSchemaSearchableByCaller_delegatesToVisibilityChecker() {
        CallerAccess callerAccess = new CallerAccess("package");
        VisibilityStore mockVisibilityStore = mock(VisibilityStore.class);
        VisibilityChecker mockVisibilityChecker = mock(VisibilityChecker.class);

        when(mockVisibilityChecker.isSchemaSearchableByCaller(
                        eq(callerAccess),
                        eq("package"),
                        eq("schema"),
                        eq(mockVisibilityStore)))
                .thenReturn(false);

        // Even with same package, when visibilityChecker is provided, it delegates to checker.
        assertThat(
                        VisibilityUtil.isSchemaSearchableByCaller(
                                callerAccess,
                                /* targetPackageName= */ "package",
                                /* prefixedSchema= */ "schema",
                                mockVisibilityStore,
                                mockVisibilityChecker))
                .isFalse();
        verify(mockVisibilityChecker)
                .isSchemaSearchableByCaller(
                        eq(callerAccess),
                        eq("package"),
                        eq("schema"),
                        eq(mockVisibilityStore));
    }

    @Test
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void testHasTagRestrictionForPackage() {
        assertThat(VisibilityUtil.hasTagRestrictionForPackage(
                /* internalVisibilityConfig= */ null, "package")).isFalse();

        InternalVisibilityConfig noTagsConfig =
                new InternalVisibilityConfig.Builder("schema")
                        .addVisibleToConfig(
                                new SchemaVisibilityConfig.Builder()
                                        .addAllowedPackage(
                                                new PackageIdentifier("package", new byte[] {1}))
                                        .build())
                        .build();
        assertThat(VisibilityUtil.hasTagRestrictionForPackage(noTagsConfig, "package")).isFalse();

        InternalVisibilityConfig taggedConfig =
                new InternalVisibilityConfig.Builder("schema")
                        .addVisibleToConfig(
                                new SchemaVisibilityConfig.Builder()
                                        .setAllowedPackageWithTags(
                                                new PackageIdentifier("package", new byte[] {1}),
                                                ImmutableSet.of("tagA"))
                                        .build())
                        .build();
        assertThat(VisibilityUtil.hasTagRestrictionForPackage(taggedConfig, "package")).isTrue();
        assertThat(VisibilityUtil.hasTagRestrictionForPackage(taggedConfig, "other")).isFalse();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMA_VISIBLE_TO_PACKAGE_WITH_TAGS)
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void testIsSchemaSearchableByCaller_packageWithTags_ownPackage_delegatesToChecker() {
        CallerAccess callerAccess = new CallerAccess("package");
        VisibilityStore mockVisibilityStore = mock(VisibilityStore.class);
        VisibilityChecker mockVisibilityChecker = mock(VisibilityChecker.class);

        InternalVisibilityConfig taggedConfig =
                new InternalVisibilityConfig.Builder("schema")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToConfig(
                                new SchemaVisibilityConfig.Builder()
                                        .setAllowedPackageWithTags(
                                                new PackageIdentifier("package", new byte[] {1}),
                                                ImmutableSet.of("tagA"))
                                        .build())
                        .build();
        when(mockVisibilityStore.getVisibility("schema")).thenReturn(taggedConfig);
        when(mockVisibilityChecker.isSchemaSearchableByCaller(
                        eq(callerAccess),
                        eq("package"),
                        eq("schema"),
                        eq(mockVisibilityStore)))
                .thenReturn(false);

        assertThat(
                        VisibilityUtil.isSchemaSearchableByCaller(
                                callerAccess,
                                /* targetPackageName= */ "package",
                                /* prefixedSchema= */ "schema",
                                mockVisibilityStore,
                                mockVisibilityChecker))
                .isFalse();
        verify(mockVisibilityChecker)
                .isSchemaSearchableByCaller(
                        eq(callerAccess),
                        eq("package"),
                        eq("schema"),
                        eq(mockVisibilityStore));

        // Without a VisibilityChecker or VisibilityStore (e.g. Jetpack LocalStorage), self-access
        // remains allowed.
        assertThat(
                        VisibilityUtil.isSchemaSearchableByCaller(
                                callerAccess,
                                /* targetPackageName= */ "package",
                                /* prefixedSchema= */ "schema",
                                mockVisibilityStore,
                                /* visibilityChecker= */ null))
                .isTrue();
        assertThat(
                        VisibilityUtil.isSchemaSearchableByCaller(
                                callerAccess,
                                /* targetPackageName= */ "package",
                                /* prefixedSchema= */ "schema",
                                /* visibilityStore= */ null,
                                mockVisibilityChecker))
                .isTrue();
    }

    @Test
    @RequiresFlagsDisabled({
        Flags.FLAG_ENABLE_SCHEMA_VISIBLE_TO_PACKAGE_WITH_TAGS,
        Flags.FLAG_ENABLE_PCC_DATA_ENCAPSULATION
    })
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void testIsSchemaSearchableByCaller_packageWithTags_flagDisabled_allowsSelfAccess() {
        CallerAccess callerAccess = new CallerAccess("package");
        VisibilityStore mockVisibilityStore = mock(VisibilityStore.class);
        VisibilityChecker mockVisibilityChecker = mock(VisibilityChecker.class);

        InternalVisibilityConfig taggedConfig =
                new InternalVisibilityConfig.Builder("schema")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToConfig(
                                new SchemaVisibilityConfig.Builder()
                                        .setAllowedPackageWithTags(
                                                new PackageIdentifier("package", new byte[] {1}),
                                                ImmutableSet.of("tagA"))
                                        .build())
                        .build();
        when(mockVisibilityStore.getVisibility("schema")).thenReturn(taggedConfig);

        assertThat(
                        VisibilityUtil.isSchemaSearchableByCaller(
                                callerAccess,
                                /* targetPackageName= */ "package",
                                /* prefixedSchema= */ "schema",
                                mockVisibilityStore,
                                mockVisibilityChecker))
                .isTrue();
        verify(mockVisibilityChecker, never())
                .isSchemaSearchableByCaller(any(), any(), any(), any());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMA_VISIBLE_TO_PACKAGE_WITH_TAGS)
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_PCC_DATA_ENCAPSULATION)
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void testIsSchemaSearchableByCaller_packageWithTags_otherPackageOnly_allowsSelfAccess() {
        CallerAccess callerAccess = new CallerAccess("package");
        VisibilityStore mockVisibilityStore = mock(VisibilityStore.class);
        VisibilityChecker mockVisibilityChecker = mock(VisibilityChecker.class);

        InternalVisibilityConfig otherPackageTaggedConfig =
                new InternalVisibilityConfig.Builder("schema")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToConfig(
                                new SchemaVisibilityConfig.Builder()
                                        .setAllowedPackageWithTags(
                                                new PackageIdentifier("other", new byte[] {2}),
                                                ImmutableSet.of("tagOther"))
                                        .build())
                        .build();
        when(mockVisibilityStore.getVisibility("schema")).thenReturn(otherPackageTaggedConfig);

        assertThat(
                        VisibilityUtil.isSchemaSearchableByCaller(
                                callerAccess,
                                /* targetPackageName= */ "package",
                                /* prefixedSchema= */ "schema",
                                mockVisibilityStore,
                                mockVisibilityChecker))
                .isTrue();
        verify(mockVisibilityChecker, never())
                .isSchemaSearchableByCaller(any(), any(), any(), any());
    }
}
