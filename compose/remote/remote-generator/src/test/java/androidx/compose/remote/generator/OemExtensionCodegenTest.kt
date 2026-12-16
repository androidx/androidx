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
import androidx.compose.remote.generator.codegen.CodegenExprUtils
import androidx.compose.remote.generator.codegen.CppGenerator
import androidx.compose.remote.generator.codegen.KotlinGenerator
import androidx.compose.remote.generator.codegen.PythonGenerator
import androidx.compose.remote.generator.codegen.RustGenerator
import androidx.compose.remote.generator.codegen.SwiftGenerator
import androidx.compose.remote.generator.codegen.TypeScriptGenerator
import androidx.kruth.assertThat
import androidx.kruth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.test.assertFailsWith
import org.junit.Assume.assumeNotNull
import org.junit.Test

class OemExtensionCodegenTest {

    // region Shared fixture & helpers

    private val base: OperationSchema by lazy { Gen.loadBundledSchema() }
    private val acme by lazy { JsonSchemaParser.parseExtension(ACME_JSON, base) }
    private val bundledCoreText: String by lazy {
        checkNotNull(Gen::class.java.getResourceAsStream("/schema/operations.json"))
            .bufferedReader()
            .use { it.readText() }
    }

    private fun coreSubset(vararg names: String): OperationSchema =
        OperationSchema(
            base.schemaVersion,
            base.targetApiLevel,
            base.types,
            base.categories,
            names.map { checkNotNull(base.operationsByName[it]) },
            structs = base.structs.filterKeys { it == "HeaderProperty" },
            idEncoding = base.idEncoding,
        )

    private fun extJson(
        vid: String = "\"0x1234\"",
        structs: String = "{}",
        ops: String = """[{"localId":1,"name":"AcmePing"}]""",
        extra: String = "",
    ): String =
        """{"vendorId":$vid,"namespace":"com.acme.remote","prefix":"Acme","version":1$extra,""" +
            """"structs":$structs,"operations":$ops}"""

    private fun withTempDir(prefix: String, block: (File) -> Unit) {
        val dir = Files.createTempDirectory(prefix).toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun runChecked(cmd: List<String>, workDir: File? = null, label: String): String {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).directory(workDir).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor(60, SECONDS) && p.exitValue() == 0) { "$label failed:\n$out" }
        return out
    }

    private fun findOnPath(tool: String): String? = runCatching {
        val p = ProcessBuilder("which", tool).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        if (p.waitFor(5, SECONDS) && p.exitValue() == 0 && out.isNotEmpty()) out else null
    }
        .getOrNull()

    private fun canCompileCpp(cc: File): Boolean = runCatching {
        val src = Files.createTempFile("p", ".cpp").toFile()
        val out = Files.createTempFile("p", ".out").toFile()
        try {
            src.writeText("#include <cstdint>\nint main(){return 0;}\n")
            val cmd = listOf(cc.path, "-std=c++17", src.path, "-o", out.path)
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            p.waitFor(10, SECONDS) && p.exitValue() == 0 && out.canExecute()
        } finally {
            src.delete()
            out.delete()
        }
    }
        .getOrDefault(false)

    private fun findCppCompiler(): String? {
        val ndk =
            "prebuilts/fullsdk-linux/ndk-bundle/toolchains/llvm/prebuilt/linux-x86_64/bin/clang++"
        val pathCcs = listOfNotNull(findOnPath("clang++"), findOnPath("g++")).map(::File)
        val ndkCcs =
            listOf("../../../../..", "../../../..", "../../..", "../..").map { File("$it/$ndk") }
        return (pathCcs + ndkCcs).firstOrNull { it.canExecute() && canCompileCpp(it) }?.absolutePath
    }

    private fun hasAll(text: String, spec: String) =
        spec.split('|').forEach { assertThat(text).contains(it) }

    private fun invokeCli(vararg args: String): Triple<Int, String, String> {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val oPs = PrintStream(out, true, UTF_8.name())
        val ePs = PrintStream(err, true, UTF_8.name())
        return Triple(
            Gen.runCli(arrayOf(*args), oPs, ePs),
            out.toString(UTF_8.name()),
            err.toString(UTF_8.name()),
        )
    }

    private fun projectDir(): File =
        listOf(File("."), File("compose/remote/remote-generator"), File("../remote-generator"))
            .first { File(it, "bazel/defs.bzl").isFile }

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

    // region Section 2: Kotlin

    @Test
    fun kotlin_twoStageStrictCompileAndRuntime() =
        withTempDir("oem-kt") { dir ->
            val ktGen =
                KotlinGenerator(
                    coreSubset("Header", "DrawCircle", "ContainerEnd", "Skip", "PatternDefine")
                )
            val kcp = checkNotNull(System.getProperty("remote.generator.kotlinCompilerClasspath"))
            val java = File(System.getProperty("java.home"), "bin/java").absolutePath
            val baseCp = System.getProperty("java.class.path")
            val sep = File.pathSeparator

            fun kc(tag: String, cp: String, strict: Boolean, src: Map<String, String>): File {
                val out = File(dir, "$tag.jar")
                val sd = File(dir, "s-$tag").apply { mkdirs() }
                val files = src.map { (n, c) -> File(sd, n).apply { writeText(c) }.absolutePath }
                val head = listOf(java, "-cp", kcp, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
                val opts = listOf("-d", "$out", "-classpath", cp, "-no-stdlib", "-no-reflect")
                val extra = if (strict) listOf("-Xexplicit-api=strict") else emptyList()
                runChecked(head + opts + extra + files, label = "kotlinc $tag")
                return out
            }

            val stubs =
                """
                package androidx.compose.remote.document
                import java.io.ByteArrayOutputStream; import java.nio.ByteBuffer
                @JvmInline public value class MaybeVariableFloat(public val rawBits: Int) {
                    public val isVariable: Boolean get() = false
                    public val variableId: Int get() = rawBits and 0x3FFFFF
                    public fun toFloat(): Float = Float.fromBits(rawBits)
                    public companion object {
                        public fun fromRawBits(bits: Int): MaybeVariableFloat =
                            MaybeVariableFloat(bits)
                        public fun fromFloat(v: Float): MaybeVariableFloat =
                            MaybeVariableFloat(v.toRawBits())
                        public fun literal(v: Float): MaybeVariableFloat =
                            MaybeVariableFloat(v.toRawBits())
                        public fun variable(id: Int): MaybeVariableFloat = MaybeVariableFloat(id)
                    }
                }
                public class WireBuffer(bytes: ByteArray? = null) {
                    private val out = ByteArrayOutputStream()
                    private val data: ByteArray = bytes ?: ByteArray(0)
                    public var index: Int = 0
                    private fun b(): ByteArray = if (out.size() > 0) out.toByteArray() else data
                    public fun remaining(): Int = b().size - index
                    public fun size(): Int = b().size
                    public fun cloneBytes(): ByteArray = b().copyOf()
                    public fun start(op: Int): Unit = writeByte(op)
                    public fun writeByte(v: Int): Unit = out.write(v and 0xFF)
                    public fun writeShort(v: Int) { writeByte(v ushr 8); writeByte(v) }
                    public fun writeInt(v: Int) {
                        for (s in 24 downTo 0 step 8) writeByte(v ushr s)
                    }
                    public fun writeLong(v: Long) {
                        writeInt((v ushr 32).toInt())
                        writeInt(v.toInt())
                    }
                    public fun writeFloat(v: Float): Unit = writeInt(v.toRawBits())
                    public fun writeBoolean(v: Boolean): Unit = writeByte(if (v) 1 else 0)
                    public fun writeBuffer(v: ByteArray) { writeInt(v.size); out.write(v) }
                    public fun writeUTF8(v: String): Unit = writeBuffer(v.toByteArray())
                    public fun write(v: ByteArray): Unit = out.write(v)
                    public fun overwriteInt(pos: Int, v: Int) {}
                    public fun skip(n: Int) { index += n }
                    public fun readByte(): Int = b()[index++].toInt()
                    public fun readUnsignedByte(): Int = readByte() and 0xFF
                    public fun readShort(): Int =
                        ((readUnsignedByte() shl 8) or readUnsignedByte()).toShort().toInt()
                    public fun readUnsignedShort(): Int =
                        (readUnsignedByte() shl 8) or readUnsignedByte()
                    public fun readInt(): Int =
                        ByteBuffer.wrap(b(), index, 4).int.also { index += 4 }
                    public fun readLong(): Long =
                        ByteBuffer.wrap(b(), index, 8).long.also { index += 8 }
                    public fun readFloat(): Float = Float.fromBits(readInt())
                    public fun readBoolean(): Boolean = readUnsignedByte() != 0
                    public fun readBytes(n: Int): ByteArray =
                        b().copyOfRange(index, index + n).also { index += n }
                    public fun readBuffer(): ByteArray = readBytes(readInt())
                    public fun readUTF8(max: Int = 0): String = String(readBuffer())
                    public companion object { public fun counting(): WireBuffer = WireBuffer() }
                }
                public data class DocumentHeader(
                    public val apiLevel: Int,
                    public val properties: Map<Short, Any> = emptyMap(),
                ) {
                    public fun write(b: WireBuffer, t: Int) {}
                    public companion object {
                        public const val COMPRESS: Short = 1
                        public const val COMPRESSION_DEFLATE: Int = 1
                    }
                }
                public class RemoteDocument(
                    public val header: DocumentHeader,
                    public val nodes: List<DocumentNode>,
                )
                internal fun visitDeclaredId(id: Int, a: (Int) -> Unit) {}
                internal fun visitIntArrayIds(arr: IntArray, a: (Int) -> Unit) {}
                internal fun visitMaybeVariableFloat(v: MaybeVariableFloat, a: (Int) -> Unit) {}
                internal fun remapDeclaredId(id: Int, t: (Int) -> Int): Int = id
                internal fun remapIntArrayIds(arr: IntArray, t: (Int) -> Int): IntArray = arr
                internal fun remapMaybeVariableFloat(
                    v: MaybeVariableFloat,
                    t: (Int) -> Int,
                ): MaybeVariableFloat = v
                """
                    .trimIndent()
            val harness =
                """
                package com.acme.remote
                import androidx.compose.remote.document.*
                object Harness {
                    private fun expectIae(block: () -> Unit) {
                        val e = runCatching(block).exceptionOrNull()
                        check(e is IllegalArgumentException) { "Expected IAE, got ${'$'}e" }
                    }
                    @JvmStatic fun run() {
                        val nan42 = -0x800000 or 42
                        val rich = AcmeRichNode(
                            id = 10, target = 20, compId = 30, mutId = 40, s = -3, b = 7, l = 99L,
                            f = 1.5f, flag = true, label = "hi", blob = byteArrayOf(1, 2),
                            valOrId = MaybeVariableFloat.fromRawBits(nan42), tint = 0x11223344,
                            pt = AcmePoint(1f, 2f),
                            ints = intArrayOf(4, 5),
                            shorts = shortArrayOf(6),
                            floats = floatArrayOf(7.5f),
                            varFloats = floatArrayOf(Float.fromBits(nan42)),
                            n = 2, counted = intArrayOf(8, 9), pts = listOf(AcmePoint(3f, 4f)),
                        )
                        val nodes =
                            listOf<OperationNode>(
                                AcmePingNode(),
                                rich,
                                AcmeBeginNode(5),
                                AcmeEndNode(),
                            )
                        val buf = WireBuffer()
                        val ws = WireBufferOperationSink(buf)
                        nodes.forEach { it.emitTo(ws) }
                        val raw = buf.cloneBytes()
                        check(
                            RemoteDocument(DocumentHeader(8), nodes)
                                .toByteArray(8)
                                .contentEquals(raw)
                        )
                        val reg = RemoteExtensionRegistry.of(AcmeExtensionModule)
                        val r = WireBuffer(raw)
                        check(nodes.map { OperationNode.readNext(r, 8, reg) } == nodes)
                        val err =
                            runCatching { OperationNode.readNext(WireBuffer(raw), 8) }
                                .exceptionOrNull()
                        check(
                            err is IllegalArgumentException &&
                                "RemoteExtensionRegistry" in err.message.orEmpty()
                        )
                        listOf(
                                byteArrayOf(),
                                byteArrayOf(-1, 0, 1),
                                byteArrayOf(-1, 0, 0, 0, -1),
                                byteArrayOf(-1, 0x7F, -1, 0, 0),
                                byteArrayOf(-1, 0x12, 0x34, 0, 0),
                            )
                            .forEach { x ->
                                expectIae { RemoteExtensionRegistry.readOpcode(WireBuffer(x)) }
                            }
                        val badNode = object : ExtensionOperationNode {
                            override val opcode = 1; override val operationName = "Bad"
                            override val profiles = listOf("oem")
                            override val extensionNamespace = "com.acme.remote"
                            override fun writePayload(buffer: WireBuffer, targetApiLevel: Int) {}
                        }
                        expectIae {
                            RemoteDocument(DocumentHeader(8), listOf(badNode)).toByteArray(8)
                        }
                        expectIae { WireBufferOperationSink(WireBuffer()).extension(badNode) }
                        expectIae { NodeListOperationSink().appendNode(badNode) }
                        val oemOps = RcProfiles.supportedOpcodes(8, RcProfiles.PROFILE_OEM)
                        val baseOps = RcProfiles.supportedOpcodes(8, RcProfiles.PROFILE_BASELINE)
                        WireBufferOperationSink(WireBuffer(), supportedOpcodes = oemOps)
                            .extension(AcmePingNode())
                        NodeListOperationSink(supportedOpcodes = oemOps).apply {
                            extension(AcmePingNode())
                            check(this.nodes.size == 1)
                        }
                        expectIae {
                            WireBufferOperationSink(WireBuffer(), supportedOpcodes = baseOps)
                                .extension(AcmePingNode())
                        }
                        expectIae {
                            NodeListOperationSink(supportedOpcodes = baseOps)
                                .extension(AcmePingNode())
                        }
                        val ls = NodeListOperationSink()
                        val fwd = object : ForwardingOperationSink(ls) {}
                        fwd.extension(AcmePingNode()); rich.emitTo(fwd)
                        check(ls.nodes == listOf<OperationNode>(AcmePingNode(), rich))
                        val decl = mutableListOf<Int>()
                        val ref = mutableListOf<Int>()
                        val comp = mutableListOf<Int>()
                        val mut = mutableListOf<Int>()
                        rich.forEachDeclaredId { decl += it }
                        rich.forEachReferencedId { ref += it }
                        rich.forEachComponentId { comp += it }
                        rich.forEachMutatedId { mut += it }
                        check(
                            decl == listOf(10) &&
                                20 in ref &&
                                42 in ref &&
                                comp == listOf(30) &&
                                mut == listOf(40)
                        )
                        val rm =
                            rich.remapIds(onDeclaredId = { it + 1 }, onReferencedId = { it + 100 })
                        check(
                            rm.id == 11 &&
                                rm.target == 120 &&
                                (rm.valOrId.rawBits and 0x3FFFFF) == 142
                        )
                    }
                }
                """
                    .trimIndent()

            val coreSrc =
                mapOf(
                    "Stubs.kt" to stubs,
                    "Ops.kt" to ktGen.generateAstNodes(),
                    "Writer.kt" to ktGen.generateWriterNodes(),
                    "Sink.kt" to ktGen.generateOperationSink(),
                    "Protocol.kt" to KotlinGenerator(base).generateProtocolConstants(),
                )
            val coreJar = kc("core", baseCp, strict = true, coreSrc)
            val extCode = ktGen.generateExtensionNodes(acme)
            assertThat(extCode).doesNotContain("RemoteOperationSink")
            assertThat(extCode).contains("/ * glob * /")
            val extJar =
                kc("ext", "$coreJar$sep$baseCp", true, mapOf("AcmeOperations.kt" to extCode))
            val hJar = kc("h", "$coreJar$sep$extJar$sep$baseCp", false, mapOf("H.kt" to harness))
            val urls = arrayOf(coreJar, extJar, hJar).map { it.toURI().toURL() }.toTypedArray()
            URLClassLoader(urls, javaClass.classLoader).use { cl ->
                try {
                    cl.loadClass("com.acme.remote.Harness").getMethod("run").invoke(null)
                } catch (e: InvocationTargetException) {
                    throw e.targetException
                }
            }
        }

    // endregion

    // region Section 3: C++17

    private fun buildAndRunCppSample(dir: File, cxx: String, outBin: File) {
        val cpp = CppGenerator(coreSubset("Header", "DrawCircle", "ContainerEnd"))
        val extH = cpp.generateExtensionHeader(acme)
        hasAll(extH, "kAcmeVendorId|kAcmeVersion|kAcmeNamespace|/ * glob * /")
        assertThat(extH).doesNotContain(" kVendorId ")
        assertThat(extH).doesNotContain("/* glob */")
        val cppFiles =
            mapOf(
                "WireBuffer.h" to cpp.generateWireBufferHeader(),
                "WireBuffer.cpp" to cpp.generateWireBufferSource(),
                "RemoteComposeOps.h" to cpp.generateHeader(),
                "RemoteComposeOps.cpp" to cpp.generateSource(),
                "AcmeOperations.h" to extH,
                "AcmeOperations.cpp" to cpp.generateExtensionSource(acme),
                "main.cpp" to
                    """
                    #include <cassert>
                    #include <fstream>
                    #include <string>
                    #include <vector>
                    #include "AcmeOperations.h"
                    using namespace androidx::compose::remote;
                    using namespace com::acme::remote;
                    struct BadOp final : ExtensionOperation {
                        OpCode getOpCode() const override { return static_cast<OpCode>(1u); }
                        const char* getExtensionNamespace() const override {
                            return kAcmeNamespace;
                        }
                        void read(WireBuffer& b) override { (void)b; }
                        void writePayload(WireBuffer& b) const override { (void)b; }
                    };
                    int main(int argc, char** argv) {
                        assert(
                            argc == 2 && kAcmeVendorId == 0x1234u && kAcmeVersion == 1 &&
                            std::string(kAcmeNamespace) == "com.acme.remote");
                        std::vector<uint8_t> rawBlob = {1, 2, 3};
                        RemoteDocument doc; doc.width = 100; doc.height = 200;
                        auto c = std::make_shared<DrawCircle>();
                        c->centerX = 1.f; c->centerY = 2.f; c->radius = 3.f;
                        auto r = std::make_shared<AcmeRich>();
                        r->id = 10; r->target = 20; r->compId = 30; r->mutId = 40;
                        r->s = -3; r->b = 7; r->l = 99;
                        r->f = 1.5f; r->flag = true; r->label = "hi";
                        r->blob = BufferView(rawBlob.data(), rawBlob.size());
                        r->valOrId = 2.5f; r->tint = 0x11223344u; r->pt = AcmePoint{1.f, 2.f};
                        r->ints = {4, 5}; r->shorts = {6};
                        r->floats = {7.5f}; r->varFloats = {8.5f};
                        r->n = 2; r->counted = {8, 9}; r->pts = {AcmePoint{3.f, 4.f}};
                        auto b = std::make_shared<AcmeBegin>(); b->tag = 5;
                        doc.operations = {
                            c, std::make_shared<AcmePing>(), r, b, std::make_shared<AcmeEnd>()};
                        WireBuffer out; doc.save(out);
                        std::ofstream(argv[1], std::ios::binary)
                            .write(
                                reinterpret_cast<const char*>(out.getData()),
                                static_cast<std::streamsize>(out.getSize()));
                        ExtensionRegistry reg; reg.registerModule(createAcmeExtensionModule());
                        WireBuffer in1(out.getData(), out.getSize());
                        auto loaded = RemoteDocument::load(
                            in1, RemoteDocument::kDefaultMaxOperations, &reg);
                        assert(
                            loaded->operations.size() == 5 &&
                            loaded->operations[2]->getOpCode() ==
                                static_cast<OpCode>(0x12340002u));
                        auto* lr = static_cast<AcmeRich*>(loaded->operations[2].get());
                        assert(
                            lr->getVendorId() == 0x1234u && lr->label == "hi" &&
                            lr->counted == r->counted);
                        bool unreg = false;
                        try {
                            WireBuffer in2(out.getData(), out.getSize());
                            RemoteDocument::load(in2);
                        } catch (const std::runtime_error& ex) {
                            unreg =
                                std::string(ex.what())
                                    .find("register via ExtensionRegistry::registerModule") !=
                                std::string::npos;
                        }
                        assert(unreg);
                        RemoteDocument hdr; WireBuffer unk;
                        hdr.save(unk); unk.writeOpCode(0x12340099u);
                        bool unkLocal = false;
                        try {
                            WireBuffer in3(unk.getData(), unk.getSize());
                            RemoteDocument::load(in3, RemoteDocument::kDefaultMaxOperations, &reg);
                        } catch (const std::runtime_error& ex) {
                            std::string m(ex.what());
                            unkLocal =
                                m.find("Unknown localId") != std::string::npos &&
                                m.find("register via ExtensionRegistry::registerModule") ==
                                    std::string::npos;
                        }
                        assert(unkLocal);
                        bool badWrite = false;
                        try {
                            WireBuffer tmp; BadOp().write(tmp);
                        } catch (const std::runtime_error&) {
                            badWrite = true;
                        }
                        assert(badWrite);
                        for (auto bad : std::vector<std::vector<uint8_t>>{
                                 {0xFF, 1},
                                 {0xFF, 0, 0, 0, 0xFF},
                                 {0xFF, 0x7F, 0xFF, 0, 0},
                                 {0xFF, 0x12, 0x34, 0, 0},
                             }) {
                            bool t = false;
                            try {
                                WireBuffer wb(bad);
                                (void)wb.readOpCode();
                            } catch (const std::runtime_error&) {
                                t = true;
                            }
                            assert(t);
                        }
                    }
                    """
                        .trimIndent(),
            )
        cppFiles.forEach { (n, c) -> File(dir, n).writeText(c) }
        val flags = listOf(cxx, "-std=c++17", "-fno-rtti", "-Wall", "-Wextra", "-Werror")
        val srcs = listOf("WireBuffer.cpp", "RemoteComposeOps.cpp", "AcmeOperations.cpp")
        runChecked(flags + srcs + listOf("main.cpp", "-o", "app"), dir, "cpp full")
        val ro = File(dir, "ro").apply { mkdirs() }
        val roFlags = flags + listOf("-DRC_ENABLE_WRITER=0", "-I..", "-c")
        srcs.forEach { s -> runChecked(roFlags + listOf("../$s", "-o", "$s.o"), ro, "cpp ro $s") }
        runChecked(listOf(File(dir, "app").absolutePath, outBin.absolutePath), dir, "cpp run")
    }

    @Test
    fun cpp_compileNoRttiAndRoundTrip() {
        val chunkMod =
            JsonSchemaParser.parseExtension(
                extJson(
                    structs =
                        """{"Chunk":{"fields":[""" +
                            """{"name":"len","type":"int"},""" +
                            """{"name":"data","type":"bytes","countFrom":"len"}]}}"""
                ),
                base,
            )
        assertThat(CodegenExprUtils.minWireElementBytes("Chunk", chunkMod.asScopedSchema(base)))
            .isEqualTo(4)
        val cxx = findCppCompiler().also { assumeNotNull("C++ compiler not found", it) }!!
        withTempDir("oem-cpp") { dir -> buildAndRunCppSample(dir, cxx, File(dir, "doc.bin")) }
    }

    // endregion

    // region Section 4: Python 3

    @Test
    fun python_roundTripAndValidation() {
        val py = findOnPath("python3").also { assumeNotNull("python3 not found", it) }!!
        withTempDir("oem-py") { dir ->
            val pyGen = PythonGenerator(coreSubset("Header", "DrawCircle", "ContainerEnd"))
            File(dir, "remote_compose.py").writeText(pyGen.generate())
            File(dir, "acme_operations.py").writeText(pyGen.generateExtension(acme))
            File(dir, "check.py")
                .writeText(
                    """
                    from remote_compose import (
                        DrawCircle,
                        ExtensionOperation,
                        ExtensionRegistry,
                        RemoteDocument,
                        WireBuffer,
                    )
                    from acme_operations import (
                        AcmeBegin,
                        AcmeEnd,
                        AcmeExtensionModule,
                        AcmePing,
                        AcmePoint,
                        AcmeRich,
                    )
                    assert (
                        chr(34) * 3 in (AcmePing.__doc__ or '')
                        and (AcmePing.__doc__ or '').endswith('\\')
                    )
                    assert (
                        AcmePing.op_code == 0x12340001
                        and AcmePing().op_code == 0x12340001
                        and not hasattr(ExtensionRegistry, 'EMPTY')
                    )
                    doc = RemoteDocument(width=100, height=200)
                    doc.operations = [
                        DrawCircle(center_x=1.0, center_y=2.0, radius=3.0), AcmePing(),
                        AcmeRich(
                            id=10, target=20, comp_id=30, mut_id=40, s=-3, b=7, l=99, f=1.5,
                            flag=True, label='hi', blob=b'\x01\x02\x03', val_or_id=2.5,
                            tint=0x11223344, pt=AcmePoint(1.0, 2.0), ints=[4, 5], shorts=[6],
                            floats=[7.5], var_floats=[8.5], n=2, counted=[8, 9],
                            pts=[AcmePoint(3.0, 4.0)],
                        ),
                        AcmeBegin(tag=5), AcmeEnd(),
                    ]
                    data = doc.save(); reg = ExtensionRegistry.of(AcmeExtensionModule)
                    assert len(RemoteDocument.load(data, extensions=reg).operations) == 5
                    assert RemoteDocument.load(data, extensions=reg).save() == data
                    assert len(
                        RemoteDocument.load(
                            data,
                            extensions=ExtensionRegistry.of(AcmeExtensionModule()),
                        ).operations
                    ) == 5
                    try: RemoteDocument.load(data); raise AssertionError('expected ValueError')
                    except ValueError as e: assert 'ExtensionRegistry.of' in str(e)
                    wb = WireBuffer()
                    wb.write_bytes(RemoteDocument().save())
                    wb.write_opcode(0x12340099)
                    try:
                        RemoteDocument.load(wb.get_bytes(), extensions=reg)
                        raise AssertionError('expected ValueError')
                    except ValueError as e:
                        assert (
                            'Unknown local_id' in str(e)
                            and 'ExtensionRegistry.of' not in str(e)
                        )
                    class BadOp(ExtensionOperation):
                        op_code = 1; EXTENSION_NAMESPACE = 'com.acme.remote'
                        def write_payload(self, buffer): pass
                    try: BadOp().write(WireBuffer()); raise AssertionError('expected ValueError')
                    except ValueError: pass
                    for raw, exc in [
                        (b'\xff\x01', EOFError),
                        (b'\xff\x00\x00\x00\xff', ValueError),
                        (b'\xff\x7f\xff\x00\x00', ValueError),
                        (b'\xff\x12\x34\x00\x00', ValueError),
                    ]:
                        try:
                            WireBuffer.from_bytes(raw).read_opcode()
                            raise AssertionError('expected error')
                        except exc:
                            pass
                    """
                        .trimIndent()
                )
            runChecked(listOf(py, "check.py"), dir, "python3 run")
        }
    }

    @Test
    fun python_cppWireParity() {
        val py = findOnPath("python3").also { assumeNotNull("python3 not found", it) }!!
        val cxx = findCppCompiler().also { assumeNotNull("C++ compiler not found", it) }!!
        withTempDir("oem-parity") { dir ->
            val bin = File(dir, "doc.bin")
            buildAndRunCppSample(dir, cxx, bin)
            val pyGen = PythonGenerator(coreSubset("Header", "DrawCircle", "ContainerEnd"))
            File(dir, "remote_compose.py").writeText(pyGen.generate())
            File(dir, "acme_operations.py").writeText(pyGen.generateExtension(acme))
            val script =
                """
                import sys; from pathlib import Path
                from remote_compose import ExtensionRegistry, RemoteDocument
                from acme_operations import AcmeExtensionModule
                d = Path(sys.argv[1]).read_bytes()
                assert (
                    RemoteDocument.load(
                        d, extensions=ExtensionRegistry.of(AcmeExtensionModule)
                    ).save() == d
                )
                """
                    .trimIndent()
            File(dir, "parity.py").writeText(script)
            runChecked(listOf(py, "parity.py", bin.absolutePath), dir, "cpp-py parity")
        }
    }

    // endregion

    // region Section 5: Rust

    @Test
    fun rust_structuralContract() {
        val core = coreSubset("Header", "DrawCircle", "ContainerEnd")
        val rsCore = RustGenerator(core).generate()
        val rsExt = RustGenerator(core).generateExtension(acme)
        val coreSpec =
            "#[repr(u32)]|OpId|pub fn from_u32(|pub fn as_u32(|UnknownOpCode(u32)|" +
                "pub trait ExtensionOperation|pub struct BoxedExtension|" +
                "pub fn truncate(&mut self, len: usize)|" +
                "pub fn write_opcode(&mut self, op_code: u32) -> Result<(), WireError>|" +
                "/// using the provided extension registry.\n    pub fn load_with_extensions(|" +
                "pub fn load_for_player_with_extensions(|pub fn load_with_limits_and_extensions(|" +
                "pub fn load_for_player_with_limits_and_extensions(|InvalidHeader(op_code as u8)|" +
                "fn write_payload(&self, _buf: &mut WireBuffer) -> Result<(), WireError> {"
        hasAll(rsCore, coreSpec)
        val lines = rsCore.lines()
        assertThat(lines[lines.indexOfFirst { "pub fn write_opcode(" in it } - 1])
            .doesNotContain("#[cfg(")
        val ceBlock = rsCore.substringAfter("impl ContainerEnd {").substringBefore("\n}\n")
        assertThat(ceBlock.substringAfter("pub fn write(")).doesNotContain("let _ = buffer;")
        val extSpec =
            "pub enum AcmeOperation|pub struct AcmeExtensionModule|/ * glob * /|" +
                "/// Encodes and writes this extension operation and its opcode|" +
                "/// Encodes and writes this extension operation's payload"
        hasAll(rsExt, extSpec)
        assertThat(rsExt).doesNotContain("/* glob */")
        val opDoc = Regex("""/// Wire protocol opcode identifier\.\r?\n\s*pub const OP_CODE: u32""")
        assertThat(opDoc.containsMatchIn(rsExt)).isTrue()
    }

    // endregion

    // region Section 6: Swift 6

    @Test
    fun swift_structuralContract() {
        val core = coreSubset("Header", "DrawCircle", "ContainerEnd")
        val swCore = SwiftGenerator(core).generate()
        val swExt = SwiftGenerator(core).generateExtension(acme)
        listOf(swCore, swExt).forEach {
            assertThat(it).doesNotContain("import Foundation")
            assertThat(it).doesNotContain("@unchecked Sendable")
        }
        val coreSpec =
            "OpCode: UInt32|throws(WireError)|AnyExtensionOperation|ObjectIdentifier(type(of:|" +
                "public struct WireDocument|public static func load("
        hasAll(swCore, coreSpec)
        val errAnchor = "extension WireError: CustomStringConvertible"
        val wireErr = swCore.substringAfter(errAnchor).substringBefore("\n}\n")
        val errSpec =
            "underflow(let needed|lengthOutOfRange(let field|indexOutOfBounds(let index|" +
                "invalidLength(let field|invalidUTF8(let field|unknownOpCode(let op)|" +
                "invalidPathEffect(let detail"
        hasAll(wireErr, errSpec)
        assertThat(wireErr).doesNotContain("default:")
        val extCase =
            swCore.substringAfter("case .extension(let e):\n").substringBefore("\n        }")
        hasAll(extCase, "guard WireBuffer.isValidExtendedOpCode(e.opCode) else|if !_committed")
        val extSpec =
            "public enum AcmeOperation|public struct AcmeExtensionModule|/ * glob * /|" +
                "/// Serializes this extension operation and its opcode to the wire buffer.|" +
                "/// Serializes this extension operation's payload without its opcode."
        hasAll(swExt, extSpec)
        assertThat(swExt).doesNotContain("/* glob */")
    }

    // endregion

    // region Section 7: TypeScript

    @Test
    fun typescript_structuralContract() {
        val core = coreSubset("Header", "DrawCircle", "ContainerEnd")
        val tsCore = TypeScriptGenerator(core).generate()
        val tsExt = TypeScriptGenerator(core).generateExtension(acme)
        val coreSpec =
            "export class ExtensionRegistry|>>> 16|hasVendor(vendorId: number): boolean|" +
                "unknown localId for registered vendor|" +
                "vendor not registered; register via ExtensionRegistry.of(...)"
        hasAll(tsCore, coreSpec)
        val extSpec =
            "bigint = 0n|import type|import { WireBuffer }|" +
                "if (!WireBuffer.isValidExtendedOpCode(this.opCode))|" +
                "/** Serializes this extension operation and its opcode to the wire buffer. */|" +
                "/** Serializes this extension operation's payload without its opcode. */|" +
                "export type AcmeOperation|export const AcmeExtensionModule|/ * glob * /"
        hasAll(tsExt, extSpec)
        assertThat(tsExt).doesNotContain("bigint = 0,")
        assertThat(tsExt).doesNotContain("bigint = 0)")
        assertThat(tsExt).doesNotContain("/* glob */")
    }

    @Test
    fun typescript_strictCompileIfAvailable() {
        val tsc = findOnPath("tsc").also { assumeNotNull("tsc not found on PATH", it) }!!
        val core = coreSubset("Header", "DrawCircle", "ContainerEnd")
        withTempDir("oem-ts") { dir ->
            File(dir, "remoteComposeOperations.ts").writeText(TypeScriptGenerator(core).generate())
            File(dir, "acmeOperations.ts")
                .writeText(TypeScriptGenerator(core).generateExtension(acme))
            val cmd =
                listOf(
                    tsc,
                    "--noEmit",
                    "--strict",
                    "--verbatimModuleSyntax",
                    "--target",
                    "ES2022",
                    "--module",
                    "ESNext",
                    "acmeOperations.ts",
                )
            runChecked(cmd, dir, "tsc")
        }
    }

    // endregion

    // region Section 8: API, CLI & Bazel sync

    @Test
    fun apiAndCli_generateValidateAndRejectMisplacedFlags() =
        withTempDir("oem-cli") { dir ->
            val expected =
                mapOf(
                    Gen.LANGUAGE_CPP to setOf("AcmeOperations.h", "AcmeOperations.cpp"),
                    Gen.LANGUAGE_RUST to setOf("acme_operations.rs"),
                    Gen.LANGUAGE_PYTHON to setOf("acme_operations.py"),
                    Gen.LANGUAGE_SWIFT to setOf("AcmeOperations.swift"),
                    Gen.LANGUAGE_TYPESCRIPT to setOf("acmeOperations.ts"),
                    Gen.LANGUAGE_KOTLIN to setOf("AcmeOperations.kt"),
                )
            for ((lang, files) in expected) {
                val out = File(dir, "l-$lang").toPath()
                Gen.generate(lang, out, ACME_JSON)
                assertThat(out.toFile().list()?.toSet()).isEqualTo(files)
            }
            val coreOut = File(dir, "core-py").toPath()
            Gen.generate(Gen.LANGUAGE_PYTHON, coreOut, bundledCoreText)
            assertThat(coreOut.toFile().list()?.toSet()).containsExactly("remote_compose.py")
            assertFailsWith<IllegalArgumentException> {
                Gen.generate(Gen.LANGUAGE_KOTLIN, File(dir, "kt2").toPath())
            }
            assertFailsWith<IllegalArgumentException> {
                Gen.generate(Gen.LANGUAGE_KOTLIN, File(dir, "kt3").toPath(), bundledCoreText)
            }
            assertFailsWith<IllegalArgumentException> {
                Gen.generate(Gen.LANGUAGE_PYTHON, File(dir, "bad").toPath(), extJson("0"))
            }

            val sp = File(dir, "acme.json").apply { writeText(ACME_JSON) }.absolutePath
            val e = "--extension-schema=$sp"
            val lk = "--language=kotlin"
            val lp = "--language=python"
            fun cliOk(vararg args: String) {
                val (rc, _, err) = invokeCli(*args)
                assertWithMessage(err).that(rc).isEqualTo(0)
            }
            cliOk("--validate-only", e)
            val kt = File(dir, "cli-kt")
            cliOk(lk, "--output-dir=$kt", e, "--package=com.custom")
            assertThat(File(kt, "AcmeOperations.kt").readText()).contains("package com.custom")
            val ts = File(dir, "cli-ts")
            cliOk("--language=typescript", "--output-dir=$ts", e, "--core-import=@acme/core")
            assertThat(File(ts, "acmeOperations.ts").readText()).contains("""from "@acme/core"""")

            val bad = File(dir, "bad.json").apply { writeText(extJson("0")) }.absolutePath
            val o = "--output-dir=${File(dir, "rej").absolutePath}"
            val badCli =
                listOf(
                    arrayOf("--validate-only", "--extension-schema=$bad"),
                    arrayOf(lk, o),
                    arrayOf(lp, o, "--package=com.x"),
                    arrayOf(lp, o, "--core-import=foo"),
                    arrayOf(lp, o, e, "--package=com.x"),
                    arrayOf(lk, o, e, "--core-import=foo"),
                    arrayOf("--validate-only", lp),
                )
            for (args in badCli) {
                val (rc, _, err) = invokeCli(*args)
                assertWithMessage(args.joinToString(" ")).that(rc).isNotEqualTo(0)
                assertWithMessage(args.joinToString(" ")).that(err).isNotEmpty()
            }
        }

    @Test
    fun bazelDefs_extensionOutputFileNamesMatchGenerator() {
        val py = findOnPath("python3").also { assumeNotNull("python3 not found", it) }!!
        val root = projectDir()
        withTempDir("oem-bzl") { dir ->
            val h = File(dir, "starlark_test_harness.py")
            val rel = "bazel/starlark_test_harness.py"
            (javaClass.getResourceAsStream("/$rel")
                    ?: File(root, "src/test/resources/$rel").inputStream())
                .use { Files.copy(it, h.toPath()) }
            val prefixes = listOf("LGDisplay", "ACMEFoo", "XRKit")
            val cmd =
                listOf(py, h.absolutePath, "--extension-outputs", root.absolutePath) + prefixes
            val out = runChecked(cmd, label = "starlark --extension-outputs")
            val langIds = Gen.LANGUAGE_NAMES + ("kotlin" to Gen.LANGUAGE_KOTLIN)
            val seen = mutableSetOf<Pair<String, String>>()
            for (line in out.lines()) {
                if (!line.startsWith("EXT_OUTPUTS:")) continue
                val (meta, raw) = line.removePrefix("EXT_OUTPUTS:").split('=', limit = 2)
                val (prefix, lang) = meta.split(':', limit = 2)
                seen += prefix to lang
                val id = checkNotNull(langIds[lang]) { "Unknown lang: $lang" }
                assertWithMessage("$prefix:$lang")
                    .that(raw.split(','))
                    .isEqualTo(Gen.extensionOutputFileNames(id, prefix))
            }
            assertThat(seen).hasSize(prefixes.size * langIds.size)
        }
    }

    // endregion
}
