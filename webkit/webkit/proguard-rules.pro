# Copyright (C) 2018 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

# Prevent WebChromeClientCompat from being renamed, since chromium depends on this name.
-keepnames public class androidx.webkit.WebChromeClientCompat

# Prevent WebViewClientCompat from being renamed, since chromium depends on this name.
-keepnames public class androidx.webkit.WebViewClientCompat

# Prevent ProcessGlobalConfig and member sProcessGlobalConfig from being renamed, since chromium
# depends on this name.
-keepnames public class androidx.webkit.ProcessGlobalConfig {
    private static final *** sProcessGlobalConfig;
}

-keepclassmembers class androidx.webkit.Page {
    private final org.chromium.support_lib_boundary.WebViewPageBoundaryInterface mPageImpl;
}

# Keep VariationsIdBuffer and setConsumer only if the app references VariationsIdBuffer
# (e.g. via WebViewCompat.addVariationsId), so apps that do not use the API can strip it
# and avoid reflection overhead during WebView startup.
-if class androidx.webkit.internal.VariationsIdBuffer
-keep class androidx.webkit.internal.VariationsIdBuffer {
    public static void setConsumer(java.util.function.Consumer);
}
