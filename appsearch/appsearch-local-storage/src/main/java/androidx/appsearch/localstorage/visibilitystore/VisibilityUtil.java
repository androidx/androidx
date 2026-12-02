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

package androidx.appsearch.localstorage.visibilitystore;

import androidx.annotation.OptIn;
import androidx.annotation.RestrictTo;
import androidx.appsearch.annotation.HideInPlatform;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.app.InternalVisibilityConfig;
import androidx.appsearch.app.PackageIdentifier;
import androidx.appsearch.app.SchemaVisibilityConfig;
import androidx.appsearch.flags.Flags;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Utilities for working with {@link VisibilityChecker} and {@link VisibilityStore}.
 */
@HideInPlatform
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class VisibilityUtil {
    private VisibilityUtil() {}

    /**
     * Determines whether the calling package has access to the given prefixed schema type.
     *
     * <p>Correctly handles access to own data and the situation that visibilityStore and
     * visibilityChecker are not configured.
     *
     * @param callerAccess      Visibility access info of the calling app
     * @param targetPackageName The package name of the app that owns the data.
     * @param prefixedSchema    The prefixed schema type the caller wants to access.
     * @param visibilityStore   Store for visibility information. If not provided, only
     *                          access to own data will be allowed.
     * @param visibilityChecker Checker for visibility access. If not provided, only access to
     *                          own data will be allowed.
     * @return Whether access by the caller to this prefixed schema should be allowed.
     */
    public static boolean isSchemaSearchableByCaller(
            @NonNull CallerAccess callerAccess,
            @NonNull String targetPackageName,
            @NonNull String prefixedSchema,
            @Nullable VisibilityStore visibilityStore,
            @Nullable VisibilityChecker visibilityChecker) {
        Preconditions.checkNotNull(callerAccess);
        Preconditions.checkNotNull(targetPackageName);
        Preconditions.checkNotNull(prefixedSchema);

        if (!Flags.enablePccDataEncapsulation()) {
            // Before enabling PCC data encapsulation, callers that have self access can retrieve
            // their own data without checking the VisibilityChecker, unless tag-scoped package
            // visibility restricts the owning package via attribution tags.
            if (callerAccess.doesCallerHaveSelfAccess()
                    && callerAccess.getCallingPackageName().equals(targetPackageName)
                    && (!Flags.enableSchemaVisibleToPackageWithTags()
                            || visibilityStore == null
                            || visibilityChecker == null
                            || !hasTagRestrictionForPackage(
                                    visibilityStore.getVisibility(prefixedSchema),
                                    targetPackageName))) {
                return true; // Caller is allowed to retrieve its own data.
            }
            if (visibilityStore == null || visibilityChecker == null) {
                return false; // No visibility is configured at this time; no other access possible.
            }
            return visibilityChecker.isSchemaSearchableByCaller(
                    callerAccess, targetPackageName, prefixedSchema, visibilityStore);
        }

        if (visibilityStore == null || visibilityChecker == null) {
            // No visibility is configured at this time; only access to own data will be allowed.
            // This is the default for local-storage.
            return callerAccess.doesCallerHaveSelfAccess()
                    && callerAccess.getCallingPackageName().equals(targetPackageName);
        }

        // If PCC encapsulation is enabled, self-access is no longer automatic and must be
        // verified by the VisibilityChecker, which takes the writer UID into account and does a
        // per-type check.
        return visibilityChecker.isSchemaSearchableByCaller(
                callerAccess, targetPackageName, prefixedSchema, visibilityStore);
    }

    /**
     * Returns whether {@code internalVisibilityConfig} has any visible-to config that restricts
     * {@code packageName} by attribution tag.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public static boolean hasTagRestrictionForPackage(
            @Nullable InternalVisibilityConfig internalVisibilityConfig,
            @NonNull String packageName) {
        if (internalVisibilityConfig == null) {
            return false;
        }
        for (SchemaVisibilityConfig visibleToConfig :
                internalVisibilityConfig.getVisibleToConfigs()) {
            for (PackageIdentifier pkg : visibleToConfig.getAllowedPackagesWithTags().keySet()) {
                if (pkg.getPackageName().equals(packageName)) {
                    return true;
                }
            }
        }
        return false;
    }
}
