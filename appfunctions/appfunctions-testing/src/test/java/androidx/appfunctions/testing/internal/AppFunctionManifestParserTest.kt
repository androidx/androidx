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

package androidx.appfunctions.testing.internal

import android.os.Build
import android.util.Xml
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.StringReader
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(minSdk = Build.VERSION_CODES.BAKLAVA)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
class AppFunctionManifestParserTest {
    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun parse_fromTestAppContext_readsServiceV2Properties() {
        val parsed = AppFunctionManifestParser.parse(targetContext)

        assertThat(parsed.serviceToXmlFile)
            .containsExactly(
                "androidx.appfunctions.testing.TestAppFunctionService",
                "test_app_function_service.xml",
                "androidx.appfunctions.testing.DisabledAppFunctionService",
                "disabled_app_function_service.xml",
            )
    }

    @Test
    fun parse_resolvesRelativeAndAbsoluteServiceNames() {
        val xml =
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.example.app">
                <application>
                    <service
                        android:name=".RelativeService"
                        android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
                        <property
                            android:name="android.app.appfunctions.v2"
                            android:value="relative.xml" />
                        <intent-filter>
                            <action android:name="android.app.appfunctions.AppFunctionService" />
                        </intent-filter>
                    </service>
                    <service
                        android:name="SimpleService"
                        android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
                        <property
                            android:name="android.app.appfunctions.v2"
                            android:value=" simple.xml " />
                        <intent-filter>
                            <action android:name="android.app.appfunctions.AppFunctionService" />
                        </intent-filter>
                    </service>
                    <service
                        android:name="com.other.AbsoluteService"
                        android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
                        <property
                            android:name="android.app.appfunctions.v2"
                            android:value="absolute.xml" />
                        <intent-filter>
                            <action android:name="android.app.appfunctions.AppFunctionService" />
                        </intent-filter>
                    </service>
                </application>
            </manifest>
            """
                .trimIndent()

        val parsed = AppFunctionManifestParser.parse(createParser(xml))

        assertThat(parsed.serviceToXmlFile)
            .containsExactly(
                "com.example.app.RelativeService",
                "relative.xml",
                "com.example.app.SimpleService",
                "simple.xml",
                "com.other.AbsoluteService",
                "absolute.xml",
            )
    }

    @Test
    fun parse_ignoresServicesMissingNamePermissionOrIntentAction() {
        val xml =
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.example.app">
                <application>
                    <service
                        android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
                        <property
                            android:name="android.app.appfunctions.v2"
                            android:value="no_name.xml" />
                        <intent-filter>
                            <action android:name="android.app.appfunctions.AppFunctionService" />
                        </intent-filter>
                    </service>
                    <service android:name=".MissingPermissionService">
                        <property
                            android:name="android.app.appfunctions.v2"
                            android:value="no_perm.xml" />
                        <intent-filter>
                            <action android:name="android.app.appfunctions.AppFunctionService" />
                        </intent-filter>
                    </service>
                    <service
                        android:name=".WrongPermissionService"
                        android:permission="android.permission.INTERNET">
                        <property
                            android:name="android.app.appfunctions.v2"
                            android:value="wrong_perm.xml" />
                        <intent-filter>
                            <action android:name="android.app.appfunctions.AppFunctionService" />
                        </intent-filter>
                    </service>
                    <service
                        android:name=".MissingActionService"
                        android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
                        <property
                            android:name="android.app.appfunctions.v2"
                            android:value="no_action.xml" />
                    </service>
                    <service
                        android:name=".MissingPropertyService"
                        android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
                        <intent-filter>
                            <action android:name="android.app.appfunctions.AppFunctionService" />
                        </intent-filter>
                    </service>
                </application>
            </manifest>
            """
                .trimIndent()

        val parsed = AppFunctionManifestParser.parse(createParser(xml))

        assertThat(parsed.serviceToXmlFile).isEmpty()
    }

    @Test
    fun parse_handlesMultipleIntentFiltersAndSiblingTags() {
        val xml =
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.example.app">
                <uses-permission android:name="android.permission.INTERNET" />
                <application>
                    <activity android:name=".MainActivity">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                        </intent-filter>
                    </activity>
                    <service
                        android:name=".MultiFilterService"
                        android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
                        <meta-data android:name="ignored" android:value="ignored" />
                        <property android:name="other.property" android:value="other.xml" />
                        <property
                            android:name="android.app.appfunctions.v2"
                            android:value="service.xml" />
                        <intent-filter>
                            <action android:name="android.app.appfunctions.AppFunctionService" />
                        </intent-filter>
                        <intent-filter>
                            <action android:name="com.example.OTHER_ACTION" />
                        </intent-filter>
                    </service>
                </application>
            </manifest>
            """
                .trimIndent()

        val parsed = AppFunctionManifestParser.parse(createParser(xml))

        assertThat(parsed.serviceToXmlFile)
            .containsExactly("com.example.app.MultiFilterService", "service.xml")
    }

    @Test
    fun parse_nonManifestRoot_returnsEmpty() {
        val nonManifestXml = "<other><application /></other>"

        assertThat(AppFunctionManifestParser.parse(createParser(nonManifestXml)).serviceToXmlFile)
            .isEmpty()
    }

    private fun createParser(xml: String): XmlPullParser =
        Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(StringReader(xml))
        }
}
