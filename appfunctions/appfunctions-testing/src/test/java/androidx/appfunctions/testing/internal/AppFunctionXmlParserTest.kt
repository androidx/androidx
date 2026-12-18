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

import android.app.PendingIntent
import android.os.Build
import android.os.PatternMatcher
import androidx.appfunctions.ExperimentalAppFunctionsApi
import androidx.appfunctions.metadata.AppFunctionAllOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionArrayTypeMetadata
import androidx.appfunctions.metadata.AppFunctionBehaviorHintsMetadata
import androidx.appfunctions.metadata.AppFunctionBooleanTypeMetadata
import androidx.appfunctions.metadata.AppFunctionBytesTypeMetadata
import androidx.appfunctions.metadata.AppFunctionDeprecationMetadata
import androidx.appfunctions.metadata.AppFunctionDoubleTypeMetadata
import androidx.appfunctions.metadata.AppFunctionFloatTypeMetadata
import androidx.appfunctions.metadata.AppFunctionIntTypeMetadata
import androidx.appfunctions.metadata.AppFunctionLongTypeMetadata
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionObjectTypeMetadata
import androidx.appfunctions.metadata.AppFunctionOneOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionParameterMetadata
import androidx.appfunctions.metadata.AppFunctionParcelableTypeMetadata
import androidx.appfunctions.metadata.AppFunctionReferenceTypeMetadata
import androidx.appfunctions.metadata.AppFunctionResponseMetadata
import androidx.appfunctions.metadata.AppFunctionSchemaMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata
import androidx.appfunctions.metadata.AppFunctionUnitTypeMetadata
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(minSdk = Build.VERSION_CODES.BAKLAVA)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
@OptIn(ExperimentalAppFunctionsApi::class)
class AppFunctionXmlParserTest {

    @Test
    fun parse_fullFunctionAndComponentsMetadata_succeeds() {
        val xml =
            """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <appfunctions>
                <appfunction>
                    <id>com.example.Service#doWork</id>
                    <enabledByDefault>false</enabledByDefault>
                    <scope>activity</scope>
                    <description>Performs work.</description>
                    <schemaCategory>productivity</schemaCategory>
                    <schemaName>doWork</schemaName>
                    <schemaVersion>2</schemaVersion>
                    <accessLevel>self</accessLevel>
                    <isCompatEnforcementEnabled>false</isCompatEnforcementEnabled>
                    <deprecation>
                        <id>unused</id>
                        <message>Use doWorkV2 instead.</message>
                    </deprecation>
                    <behaviorHints>
                        <id>unused</id>
                        <isReadOnly>true</isReadOnly>
                        <isDestructive>false</isDestructive>
                        <isIdempotent>true</isIdempotent>
                        <isOpenWorld>false</isOpenWorld>
                        <isSelfConfirming>true</isSelfConfirming>
                    </behaviorHints>
                    <parameters>
                        <id>unused</id>
                        <name>status</name>
                        <isRequired>true</isRequired>
                        <description>Status code.</description>
                        <dataTypeMetadata>
                            <id>unused</id>
                            <isNullable>false</isNullable>
                            <enumValues>1</enumValues>
                            <enumValues>2</enumValues>
                            <type>7</type>
                        </dataTypeMetadata>
                    </parameters>
                    <parameters>
                        <id>unused</id>
                        <name>label</name>
                        <isRequired>false</isRequired>
                        <description>Item label.</description>
                        <dataTypeMetadata>
                            <id>unused</id>
                            <isNullable>true</isNullable>
                            <enumValues>A</enumValues>
                            <enumValues>B</enumValues>
                            <patterns>
                                <id>unused</id>
                                <type>1</type>
                                <value>prefix_</value>
                            </patterns>
                            <format>email</format>
                            <type>8</type>
                        </dataTypeMetadata>
                    </parameters>
                    <parameters>
                        <id>unused</id>
                        <name>items</name>
                        <isRequired>true</isRequired>
                        <dataTypeMetadata>
                            <id>unused</id>
                            <isNullable>false</isNullable>
                            <itemType>
                                <id>unused</id>
                                <isNullable>false</isNullable>
                                <dataTypeReference>com.example.Item</dataTypeReference>
                                <type>11</type>
                            </itemType>
                            <type>10</type>
                        </dataTypeMetadata>
                    </parameters>
                    <response>
                        <id>unused</id>
                        <description>Result intent.</description>
                        <valueType>
                            <id>unused</id>
                            <isNullable>true</isNullable>
                            <type>13</type>
                        </valueType>
                    </response>
                    <functionId>com.example.Service#doWork</functionId>
                </appfunction>
                <AppFunctionComponentMetadataDocument>
                    <id>com.example.Service</id>
                    <dataTypes>
                        <id>unused</id>
                        <name>com.example.Item</name>
                        <dataTypeMetadata>
                            <id>unused</id>
                            <isNullable>false</isNullable>
                            <objectQualifiedName>com.example.Item</objectQualifiedName>
                            <description>An item.</description>
                            <properties>
                                <id>unused</id>
                                <name>flag</name>
                                <dataTypeMetadata>
                                    <id>unused</id>
                                    <isNullable>false</isNullable>
                                    <type>1</type>
                                </dataTypeMetadata>
                            </properties>
                            <properties>
                                <id>unused</id>
                                <name>bytes</name>
                                <dataTypeMetadata>
                                    <id>unused</id>
                                    <isNullable>false</isNullable>
                                    <type>2</type>
                                </dataTypeMetadata>
                            </properties>
                            <properties>
                                <id>unused</id>
                                <name>dbl</name>
                                <dataTypeMetadata>
                                    <id>unused</id>
                                    <isNullable>false</isNullable>
                                    <type>4</type>
                                </dataTypeMetadata>
                            </properties>
                            <properties>
                                <id>unused</id>
                                <name>flt</name>
                                <dataTypeMetadata>
                                    <id>unused</id>
                                    <isNullable>false</isNullable>
                                    <type>5</type>
                                </dataTypeMetadata>
                            </properties>
                            <properties>
                                <id>unused</id>
                                <name>lng</name>
                                <dataTypeMetadata>
                                    <id>unused</id>
                                    <isNullable>false</isNullable>
                                    <type>6</type>
                                </dataTypeMetadata>
                            </properties>
                            <required>flag</required>
                            <type>3</type>
                        </dataTypeMetadata>
                    </dataTypes>
                </AppFunctionComponentMetadataDocument>
            </appfunctions>
            """
                .trimIndent()

        val parsed = AppFunctionXmlParser.parse(xml.byteInputStream())

        assertThat(parsed.functions).hasSize(1)
        val fn = parsed.functions.single()
        assertThat(fn.id).isEqualTo("com.example.Service#doWork")
        assertThat(fn.isEnabledByDefault).isFalse()
        assertThat(fn.scope).isEqualTo(AppFunctionMetadata.SCOPE_ACTIVITY)
        assertThat(fn.description).isEqualTo("Performs work.")
        assertThat(fn.schema)
            .isEqualTo(
                AppFunctionSchemaMetadata(
                    category = "productivity",
                    name = "doWork",
                    version = 2L,
                )
            )
        assertThat(fn.accessLevel).isEqualTo(AppFunctionMetadata.ACCESS_LEVEL_SELF)
        assertThat(fn.isCompatEnforcementEnabled).isFalse()
        assertThat(fn.deprecation)
            .isEqualTo(AppFunctionDeprecationMetadata(message = "Use doWorkV2 instead."))
        assertThat(fn.behaviorHints)
            .isEqualTo(
                AppFunctionBehaviorHintsMetadata(
                    isReadOnly = true,
                    isDestructive = false,
                    isIdempotent = true,
                    isOpenWorld = false,
                    isSelfConfirming = true,
                )
            )
        assertThat(fn.parameters)
            .containsExactly(
                AppFunctionParameterMetadata(
                    name = "status",
                    isRequired = true,
                    dataType =
                        AppFunctionIntTypeMetadata(isNullable = false, enumValues = setOf(1, 2)),
                    description = "Status code.",
                ),
                AppFunctionParameterMetadata(
                    name = "label",
                    isRequired = false,
                    dataType =
                        AppFunctionStringTypeMetadata(
                            isNullable = true,
                            enumValues = setOf("A", "B"),
                            patternMatchers =
                                listOf(PatternMatcher("prefix_", PatternMatcher.PATTERN_PREFIX)),
                            format = "email",
                        ),
                    description = "Item label.",
                ),
                AppFunctionParameterMetadata(
                    name = "items",
                    isRequired = true,
                    dataType =
                        AppFunctionArrayTypeMetadata(
                            itemType =
                                AppFunctionReferenceTypeMetadata(
                                    referenceDataType = "com.example.Item",
                                    isNullable = false,
                                ),
                            isNullable = false,
                        ),
                ),
            )
            .inOrder()
        assertThat(fn.response)
            .isEqualTo(
                AppFunctionResponseMetadata(
                    valueType =
                        AppFunctionParcelableTypeMetadata(
                            qualifiedName = PendingIntent::class.java.name,
                            isNullable = true,
                        ),
                    description = "Result intent.",
                )
            )

        val itemType = parsed.components.dataTypes["com.example.Item"]
        assertThat(itemType)
            .isEqualTo(
                AppFunctionObjectTypeMetadata(
                    properties =
                        mapOf(
                            "flag" to AppFunctionBooleanTypeMetadata(isNullable = false),
                            "bytes" to AppFunctionBytesTypeMetadata(isNullable = false),
                            "dbl" to AppFunctionDoubleTypeMetadata(isNullable = false),
                            "flt" to AppFunctionFloatTypeMetadata(isNullable = false),
                            "lng" to AppFunctionLongTypeMetadata(isNullable = false),
                        ),
                    required = listOf("flag"),
                    qualifiedName = "com.example.Item",
                    isNullable = false,
                    description = "An item.",
                )
            )
    }

    @Test
    fun parse_allOfOneOfAndUnitTypes_succeeds() {
        val xml =
            """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <appfunctions>
                <appfunction>
                    <id>com.example.Service#poly</id>
                    <enabledByDefault>true</enabledByDefault>
                    <parameters>
                        <id>unused</id>
                        <name>combined</name>
                        <isRequired>true</isRequired>
                        <dataTypeMetadata>
                            <id>unused</id>
                            <isNullable>false</isNullable>
                            <objectQualifiedName>com.example.Combined</objectQualifiedName>
                            <allOf>
                                <id>unused</id>
                                <isNullable>false</isNullable>
                                <dataTypeReference>com.example.Base</dataTypeReference>
                                <type>11</type>
                            </allOf>
                            <type>12</type>
                        </dataTypeMetadata>
                    </parameters>
                    <parameters>
                        <id>unused</id>
                        <name>choice</name>
                        <isRequired>true</isRequired>
                        <dataTypeMetadata>
                            <id>unused</id>
                            <isNullable>false</isNullable>
                            <objectQualifiedName>com.example.Choice</objectQualifiedName>
                            <oneOf>
                                <id>unused</id>
                                <isNullable>false</isNullable>
                                <dataTypeReference>com.example.OptionA</dataTypeReference>
                                <type>11</type>
                            </oneOf>
                            <type>14</type>
                        </dataTypeMetadata>
                    </parameters>
                    <response>
                        <id>unused</id>
                        <valueType>
                            <id>unused</id>
                            <isNullable>false</isNullable>
                            <type>0</type>
                        </valueType>
                    </response>
                </appfunction>
            </appfunctions>
            """
                .trimIndent()

        val parsed = AppFunctionXmlParser.parse(xml.byteInputStream())
        val fn = parsed.functions.single()

        assertThat(fn.parameters[0].dataType)
            .isEqualTo(
                AppFunctionAllOfTypeMetadata(
                    matchAll =
                        listOf(
                            AppFunctionReferenceTypeMetadata(
                                referenceDataType = "com.example.Base",
                                isNullable = false,
                            )
                        ),
                    qualifiedName = "com.example.Combined",
                    isNullable = false,
                )
            )
        assertThat(fn.parameters[1].dataType)
            .isEqualTo(
                AppFunctionOneOfTypeMetadata(
                    matchOneOf =
                        listOf(
                            AppFunctionReferenceTypeMetadata(
                                referenceDataType = "com.example.OptionA",
                                isNullable = false,
                            )
                        ),
                    qualifiedName = "com.example.Choice",
                    isNullable = false,
                )
            )
        assertThat(fn.response)
            .isEqualTo(
                AppFunctionResponseMetadata(
                    valueType = AppFunctionUnitTypeMetadata(isNullable = false)
                )
            )
    }
}
