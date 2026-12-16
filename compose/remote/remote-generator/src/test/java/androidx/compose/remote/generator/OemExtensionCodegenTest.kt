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

package androidx.compose.remote.generator

import androidx.compose.remote.generator.RemoteSerializationCodeGenerator as Gen
import androidx.kruth.assertThat
import androidx.kruth.assertWithMessage
import kotlin.test.assertFailsWith
import org.junit.Test

class OemExtensionCodegenTest {

    // region Shared fixture & helpers

    private val base: OperationSchema by lazy { Gen.loadBundledSchema() }
    private val bundledCoreText: String by lazy {
        checkNotNull(Gen::class.java.getResourceAsStream("/schema/operations.json"))
            .bufferedReader()
            .use { it.readText() }
    }

    private fun extJson(
        vid: String = "\"0x1234\"",
        structs: String = "{}",
        ops: String = """[{"localId":1,"name":"AcmePing"}]""",
        extra: String = "",
    ): String =
        """{"vendorId":$vid,"namespace":"com.acme.remote","prefix":"Acme","version":1$extra,""" +
            """"structs":$structs,"operations":$ops}"""

    private companion object {
        val ACME_JSON =
            """
            {"vendorId":"0x1234","namespace":"com.acme.remote","prefix":"Acme","version":1,
             "structs":{"AcmePoint":{"fields":[
               {"name":"x","type":"float","description":"X coord \\"},
               {"name":"y","type":"float"}]}},
             "operations":[
               {"localId":1,"name":"AcmePing",
                "description":"Zero-field op /* glob */ and \"\"\" quote \\","fields":[]},
               {"localId":2,"name":"AcmeRich","category":"Canvas Operations",
                "isDrawOperation":true,"fields":[
                 {"name":"id","type":"int","role":"idDef"},
                 {"name":"target","type":"int_id","role":"idRef"},
                 {"name":"compId","type":"int","role":"idDef","idKind":"component"},
                 {"name":"mutId","type":"int","role":"idRef","mutated":true},
                 {"name":"s","type":"short"},{"name":"b","type":"byte"},
                 {"name":"l","type":"long","defaultValue":"0"},{"name":"f","type":"float"},
                 {"name":"flag","type":"boolean"},{"name":"label","type":"string"},
                 {"name":"blob","type":"bytes"},{"name":"valOrId","type":"float_or_id"},
                 {"name":"tint","type":"color"},{"name":"pt","type":"AcmePoint"},
                 {"name":"ints","type":"int[]"},{"name":"shorts","type":"short[]"},
                 {"name":"floats","type":"float[]"},{"name":"varFloats","type":"float_or_id[]"},
                 {"name":"n","type":"int"},{"name":"counted","type":"int[]","countFrom":"n"},
                 {"name":"pts","type":"AcmePoint[]"}]},
               {"localId":3,"name":"AcmeBegin","isContainer":true,"closedBy":"AcmeEnd",
                "fields":[{"name":"tag","type":"int"}]},
               {"localId":4,"name":"AcmeEnd","isContainerEnd":true,"fields":[]}]}
            """
                .trimIndent()
    }

    // endregion

    // region Section 1: Schema

    @Test
    fun schema_detectionParsingAndValidation() {
        assertThat(JsonSchemaParser.isExtensionSchema(ACME_JSON)).isTrue()
        assertThat(JsonSchemaParser.isExtensionSchema("""{"extensionSchemaVersion":1}""")).isFalse()
        assertThat(JsonSchemaParser.isExtensionSchema(bundledCoreText)).isFalse()
        assertThat(JsonSchemaParser.isExtensionSchema("not json")).isFalse()

        val mod = JsonSchemaParser.parseExtension(ACME_JSON, base)
        assertThat(mod.vendorId).isEqualTo(0x1234)
        assertThat(JsonSchemaParser.parseExtension(extJson("4660"), base).vendorId)
            .isEqualTo(0x1234)
        assertThat(mod.operations.map { it.id })
            .containsExactly(0x12340001, 0x12340002, 0x12340003, 0x12340004)
            .inOrder()
        assertThat(mod.operations.all { it.isExtension }).isTrue()
        assertThat(base.operations.first().isExtension).isFalse()
        val scoped = mod.asScopedSchema(base)
        assertThat(scoped.operations).hasSize(4)
        assertThat(scoped.structs.keys).containsAtLeast("AcmePoint", "Glyph")
        val ord =
            extJson(
                structs =
                    """{"Outer":{"fields":[{"name":"i","type":"Inner"}]},""" +
                        """"Inner":{"fields":[{"name":"x","type":"int"}]}}"""
            )
        assertThat(JsonSchemaParser.parseExtension(ord, base).structs.keys.toList())
            .containsExactly("Inner", "Outer")
            .inOrder()

        fun q(s: String) = s.replace('\'', '"')
        fun o(s: String) = extJson(ops = "[${q(s)}]")
        fun op1(id: Int, n: String, x: String = "") = q("{'localId':$id,'name':'$n'$x}")
        fun f(s: String) = extJson(ops = "[${op1(1, "AcmeA", ",'fields':[${q(s)}]")}]")
        fun fx(t: String = "int", x: String = "") = f("{'name':'x','type':'$t'$x}")
        fun cf(t: String, arr: String = "int[]") =
            f("{'name':'n','type':'$t'},{'name':'a','type':'$arr','countFrom':'n'}")
        fun st(s: String) = extJson(structs = "{${q(s)}}")
        fun ex(s: String) = extJson(extra = ",${q(s)}")
        val v = "vendorId must be"
        val r = "must be in 1..0xFFFF"
        val c = "collides with"
        val rt = "only supported on int, int_id, or int[]"
        val ct = "must reference an int or int_id"
        val ma = "minApiLevel must be in 1.."
        val bad =
            listOf(
                Triple("vid 0", extJson("0"), v),
                Triple("vid 7FFF", extJson("\"0x7FFF\""), v),
                Triple("vid 8000", extJson("\"0x8000\""), v),
                Triple("vid -1", extJson("-1"), v),
                Triple("id 0", o(op1(0, "AcmeA")), r),
                Triple("id 0x10000", o(op1(65536, "AcmeA")), r),
                Triple("unsorted", o("${op1(2, "AcmeA")},${op1(1, "AcmeB")}"), "> 2"),
                Triple("dup id", o("${op1(1, "AcmeA")},${op1(1, "AcmeB")}"), "> 1"),
                Triple("core name", o(op1(1, "DrawCircle")), c),
                Triple("local name", o("${op1(1, "AcmeA")},${op1(2, "AcmeA")}"), "Duplicate"),
                Triple("reserved op", o(op1(1, "AcmeOperationNode")), c),
                Triple("res struct", st("'AcmeOperation':{'fields':[]}"), c),
                Triple("cycle1", st("'A':{'fields':[{'name':'a','type':'A'}]}"), "Cyclic"),
                Triple(
                    "cycle2",
                    st(
                        "'A':{'fields':[{'name':'b','type':'B[]'}]}," +
                            "'B':{'fields':[{'name':'a','type':'A'}]}"
                    ),
                    "Cyclic",
                ),
                Triple(
                    "dup field",
                    f("{'name':'x','type':'int'},{'name':'x','type':'int'}"),
                    "duplicate",
                ),
                Triple(
                    "countFrom fwd",
                    f("{'name':'a','type':'int[]','countFrom':'n'},{'name':'n','type':'int'}"),
                    "earlier",
                ),
                Triple("presentIf", fx(x = ",'presentIf':'true'"), "Operation AcmeA"),
                Triple("addedVer", fx(x = ",'addedVersion':7"), "'addedVersion' is not supported"),
                Triple("mustBeZero", fx(x = ",'mustBeZeroBits':'0x1'"), "'mustBeZeroBits' is not"),
                Triple("sparse", o(op1(1, "AcmeA", ",'sparseParameters':[]")), "sparseParameters"),
                Triple("core struct", fx("Glyph"), "unsupported type 'Glyph'"),
                Triple("closedBy1", o(op1(1, "AcmeA", ",'closedBy':'ContainerEnd'")), "closedBy"),
                Triple(
                    "closedBy2",
                    o(
                        "${op1(1, "AcmeA", ",'isContainer':true,'closedBy':'AcmeB'")}," +
                            op1(2, "AcmeB")
                    ),
                    "closedBy",
                ),
                Triple("role comp", fx(x = ",'role':'componentId'"), "invalid role 'componentId'"),
                Triple("role mut", fx(x = ",'role':'mutatedId'"), "invalid role 'mutatedId'"),
                Triple("role str", fx("string", ",'role':'idRef'"), rt),
                Triple("role flt", fx("float", ",'role':'idRef'"), rt),
                Triple(
                    "role struct",
                    extJson(
                        structs = q("{'S':{'fields':[]}}"),
                        ops =
                            "[" +
                                op1(
                                    1,
                                    "AcmeA",
                                    ",'fields':[{'name':'x','type':'S','role':'idRef'}]",
                                ) +
                                "]",
                    ),
                    rt,
                ),
                Triple("cf int", cf("int", "int"), "array or bytes"),
                Triple("cf flt", cf("float"), ct),
                Triple("cf str", cf("string"), ct),
                Triple("cf long", cf("long"), ct),
                Triple("no closedBy", o(op1(1, "AcmeA", ",'isContainer':true")), "closedBy"),
                Triple(
                    "cont+end",
                    o(
                        op1(
                            1,
                            "AcmeA",
                            ",'isContainer':true,'isContainerEnd':true,'closedBy':'ContainerEnd'",
                        )
                    ),
                    "both",
                ),
                Triple("extVer", ex("'extensionSchemaVersion':1"), "extensionSchemaVersion"),
                Triple("baseVer", ex("'baseSchemaVersion':1"), "baseSchemaVersion"),
                Triple("hdr desc", ex("'description':'x'"), "description"),
                Triple("minApi 0", ex("'minApiLevel':0"), ma),
                Triple("minApi -1", ex("'minApiLevel':-1"), ma),
                Triple("minApi 999", ex("'minApiLevel':999"), ma),
                Triple("omitIf", fx(x = ",'omitIf':'x==0'"), "'omitIf' is not supported"),
                Triple("lengthType", fx("int[]", ",'lengthType':'short'"), "'lengthType' is not"),
                Triple("res field", f("{'name':'opCode','type':'int'}"), "reserved extension"),
                Triple("node struct", st("'AcmePingNode':{'fields':[]}"), c),
                Triple("res op struct", st("'ExtendedOpcode':{'fields':[]}"), c),
            )
        for ((label, json, expected) in bad) {
            val errors = JsonSchemaParser.validateExtension(json, base)
            assertWithMessage(label).that(errors.joinToString("\n")).contains(expected)
        }
        assertFailsWith<IllegalArgumentException> {
            JsonSchemaParser.parseExtension(extJson("0"), base)
        }
    }

    // endregion
}
