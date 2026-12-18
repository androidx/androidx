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

package androidx.compose.remote.generator.codegen

import androidx.annotation.RestrictTo
import androidx.compose.remote.generator.AstProperty
import androidx.compose.remote.generator.DerivedExpr
import androidx.compose.remote.generator.OperationSchema
import androidx.compose.remote.generator.SchemaBitField
import androidx.compose.remote.generator.SchemaConditionalSkip
import androidx.compose.remote.generator.SchemaExtensionModule
import androidx.compose.remote.generator.SchemaField
import androidx.compose.remote.generator.SchemaOperation
import androidx.compose.remote.generator.SchemaSparseParam
import androidx.compose.remote.generator.SchemaStruct
import com.squareup.kotlinpoet.ANY
import com.squareup.kotlinpoet.AnnotationSpec
import com.squareup.kotlinpoet.BOOLEAN
import com.squareup.kotlinpoet.BYTE
import com.squareup.kotlinpoet.BYTE_ARRAY
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FLOAT
import com.squareup.kotlinpoet.FLOAT_ARRAY
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.INT
import com.squareup.kotlinpoet.INT_ARRAY
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.LIST
import com.squareup.kotlinpoet.LONG
import com.squareup.kotlinpoet.LambdaTypeName
import com.squareup.kotlinpoet.ParameterSpec
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.SHORT
import com.squareup.kotlinpoet.SHORT_ARRAY
import com.squareup.kotlinpoet.STRING
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.UNIT
import com.squareup.kotlinpoet.buildCodeBlock
import com.squareup.kotlinpoet.joinToCode
import java.util.Objects
import java.util.zip.Deflater

/**
 * Generator that transforms an [OperationSchema] into an AndroidX-compliant Kotlin AST:
 * - Sealed interface hierarchy with hidden private subclass (preventing binary compatibility
 *   breakage)
 * - Standard classes with explicit equals/hashCode/toString (avoiding data class ABI hazards)
 * - Declarative WireBuffer serialization and deserialization with zero dependency on `remote-core`
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class KotlinGenerator
private constructor(
    private val schema: OperationSchema,
    private val targetPackage: String,
    private val localStructNames: Set<String>?,
) {
    public constructor(schema: OperationSchema) : this(schema, DOCUMENT_PACKAGE, null)

    private val sharedSparseParams: List<SchemaSparseParam> = run {
        val sparseOps =
            schema.operations.filter {
                !it.sparseParameters.isNullOrEmpty() &&
                    (it.sparseCountType == null || it.sparseCountType == "ushort") &&
                    (it.sparseKeyType == null || it.sparseKeyType == "ubyte")
            }
        if (sparseOps.size < 2) {
            emptyList()
        } else {
            val candidates = sparseOps.first().sparseParameters.orEmpty()
            val common = candidates.filter { cand ->
                sparseOps.all { op ->
                    op.sparseParameters.orEmpty().any {
                        it.id == cand.id &&
                            it.name == cand.name &&
                            it.type == cand.type &&
                            (it.lengthType ?: "ushort") == (cand.lengthType ?: "ushort")
                    }
                }
            }
            if (common.size >= 4) common else emptyList()
        }
    }

    private val sharedSparseIds: Set<Int> = sharedSparseParams.map { it.id }.toSet()

    public fun generateAstNodes(): String {
        val fileBuilder = newFileBuilder("RemoteOperations")
        fileBuilder.addType(buildOperationCategorySpec())
        fileBuilder.addType(buildDocumentNodeSpec())
        fileBuilder.addType(buildOperationNodeSpec())
        fileBuilder.addType(buildComponentNodeSpec())

        for ((_, structDef) in schema.structs) {
            fileBuilder.addType(buildStructTypeSpec(structDef))
        }

        for (op in schema.operations) {
            fileBuilder.addType(buildOperationTypeSpec(op))
        }

        fileBuilder.addFunction(buildFloatArrayRawEqualsFunSpec())
        fileBuilder.addFunction(buildFloatArrayRawHashCodeFunSpec())

        if (sharedSparseParams.isNotEmpty()) {
            fileBuilder.addType(buildSharedSparseTypeSpec())
        }

        KotlinWireCodecsGenerator(schema).appendDocumentSubWireCodecsTo(fileBuilder)

        return renderFile(fileBuilder.build(), EXTENSION_CONTRACT_SOURCE)
    }

    /**
     * Generates split add-on Kotlin AST nodes and helpers for [module].
     *
     * @param module validated extension module to emit
     * @param packageName target Kotlin package name
     * @return generated Kotlin source file text
     */
    public fun generateExtensionNodes(
        module: SchemaExtensionModule,
        packageName: String = module.namespace,
    ): String {
        val extGen =
            KotlinGenerator(module.asScopedSchema(schema), packageName, module.structs.keys)
        val extIface = ClassName(packageName, "${module.prefix}OperationNode")
        val fileBuilder =
            newFileBuilder("${module.prefix}Operations", packageName)
                .addType(
                    TypeSpec.interfaceBuilder(extIface)
                        .addModifiers(KModifier.PUBLIC, KModifier.SEALED)
                        .addSuperinterface(EXTENSION_OPERATION_NODE_CLASS)
                        .build()
                )
        for (s in module.structs.values) fileBuilder.addType(extGen.buildStructTypeSpec(s, true))
        for (op in module.operations) {
            fileBuilder.addType(
                extGen.buildOperationTypeSpec(
                    op,
                    extIface,
                    op.extensionNamespace ?: module.namespace,
                )
            )
        }
        if (packageName != DOCUMENT_PACKAGE) {
            fileBuilder.addImport(DOCUMENT_PACKAGE, "RemoteExtensionModule")
        }
        val fileSpec = fileBuilder.build()
        val vendorHex = "0x${module.vendorId.toString(16).uppercase().padStart(4, '0')}"
        val opcodes = module.operations.joinToString(", ") { "${it.name}Node.OPCODE" }
        val cases =
            module.operations.joinToString("\n") {
                "    ${it.name}Node.OPCODE -> ${it.name}Node.read(buffer, apiLevel)"
            }
        val moduleObj =
            """
            public object ${module.prefix}ExtensionModule : RemoteExtensionModule {
                public const val VENDOR_ID: Int = $vendorHex
                override val vendorId: Int = $vendorHex
                override val namespace: String = ${CodeBlock.of("%S", module.namespace)}
                override val version: Int = ${module.version}
                override val supportedOpcodes: Set<Int> = setOf($opcodes)
                override fun readOperation(
                    opcode: Int,
                    buffer: WireBuffer,
                    apiLevel: Int,
                ): ExtensionOperationNode? =
                    when (opcode) {
            $cases
                        else -> null
                    }
            }
            """
                .trimIndent()
        val extra =
            listOf(moduleObj, extGen.extensionHelpers(fileSpec.toString()))
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")
        return renderFile(fileSpec, extra)
    }

    private fun extensionHelpers(code: String): String {
        val e = schema.idEncoding
        val exp = e?.nanExponent ?: 0x7F800000
        val pfx = e?.nanPrefix ?: -0x800000
        val mask = e?.payloadMask ?: 0x3FFFFF
        val reg = e?.regionMask ?: 0x300000
        val regOp = e?.regionOperation ?: 0x300000
        val helpers =
            mapOf(
                "visitDeclaredId" to
                    """
                    private fun visitDeclaredId(id: Int, action: (Int) -> Unit) {
                        if (id > 0) action(id)
                    }
                    """
                        .trimIndent(),
                "visitReferencedId" to
                    """
                    private fun visitReferencedId(id: Int, action: (Int) -> Unit) {
                        if (id > 0) action(id)
                    }
                    """
                        .trimIndent(),
                "visitNanFloatBits" to
                    """
                    private fun visitNanFloatBits(bits: Int, action: (Int) -> Unit) {
                        if ((bits and $exp) == $exp) {
                            val id = bits and $mask
                            if (id > 0 && (id and $reg) != $regOp) action(id)
                        }
                    }
                    """
                        .trimIndent(),
                "visitMaybeVariableFloat" to
                    """
                    private fun visitMaybeVariableFloat(
                        v: MaybeVariableFloat,
                        action: (Int) -> Unit,
                    ) = visitNanFloatBits(v.rawBits, action)
                    """
                        .trimIndent(),
                "visitIntArrayIds" to
                    """
                    private fun visitIntArrayIds(arr: IntArray, action: (Int) -> Unit) {
                        for (id in arr) action(id)
                    }
                    """
                        .trimIndent(),
                "visitNanFloatArray" to
                    """
                    private fun visitNanFloatArray(arr: FloatArray, action: (Int) -> Unit) {
                        for (v in arr) visitNanFloatBits(v.toRawBits(), action)
                    }
                    """
                        .trimIndent(),
                "remapDeclaredId" to
                    """
                    private fun remapDeclaredId(id: Int, transform: (Int) -> Int): Int =
                        if (id > 0) transform(id) else id
                    """
                        .trimIndent(),
                "remapReferencedId" to
                    """
                    private fun remapReferencedId(id: Int, transform: (Int) -> Int): Int =
                        if (id > 0) transform(id) else id
                    """
                        .trimIndent(),
                "remapNanFloatBits" to
                    """
                    private fun remapNanFloatBits(bits: Int, transform: (Int) -> Int): Int {
                        if ((bits and $exp) != $exp) return bits
                        val id = bits and $mask
                        if (id <= 0 || (id and $reg) == $regOp) return bits
                        val m = transform(id)
                        return if (m == id) bits else $pfx or (m and $mask)
                    }
                    """
                        .trimIndent(),
                "remapMaybeVariableFloat" to
                    """
                    private fun remapMaybeVariableFloat(
                        v: MaybeVariableFloat,
                        transform: (Int) -> Int,
                    ): MaybeVariableFloat {
                        val m = remapNanFloatBits(v.rawBits, transform)
                        return if (m == v.rawBits) v else MaybeVariableFloat.fromRawBits(m)
                    }
                    """
                        .trimIndent(),
                "remapIntArrayIds" to
                    """
                    private fun remapIntArrayIds(
                        arr: IntArray,
                        transform: (Int) -> Int,
                    ): IntArray {
                        var out: IntArray? = null
                        for (i in arr.indices) {
                            val m = transform(arr[i])
                            if (m != arr[i]) (out ?: arr.copyOf().also { out = it })[i] = m
                        }
                        return out ?: arr
                    }
                    """
                        .trimIndent(),
                "remapNanFloatArray" to
                    """
                    private fun remapNanFloatArray(
                        arr: FloatArray,
                        transform: (Int) -> Int,
                    ): FloatArray {
                        var out: FloatArray? = null
                        for (i in arr.indices) {
                            val b = arr[i].toRawBits()
                            val m = remapNanFloatBits(b, transform)
                            if (m != b) {
                                (out ?: arr.copyOf().also { out = it })[i] = Float.fromBits(m)
                            }
                        }
                        return out ?: arr
                    }
                    """
                        .trimIndent(),
                "remapList" to
                    """
                    private inline fun <T> remapList(
                        list: List<T>,
                        transform: (T) -> T,
                    ): List<T> {
                        var out: ArrayList<T>? = null
                        for (i in list.indices) {
                            val old = list[i]
                            val m = transform(old)
                            if (m !== old) {
                                (out ?: ArrayList(list).also { out = it })[i] = m
                            }
                        }
                        return out ?: list
                    }
                    """
                        .trimIndent(),
                "floatArrayRawEquals" to
                    """
                    private fun floatArrayRawEquals(a: FloatArray?, b: FloatArray?): Boolean =
                        a === b ||
                            (a != null &&
                                b != null &&
                                a.size == b.size &&
                                a.indices.all { a[it].toRawBits() == b[it].toRawBits() })
                    """
                        .trimIndent(),
                "floatArrayRawHashCode" to
                    """
                    private fun floatArrayRawHashCode(a: FloatArray?): Int {
                        if (a == null) return 0
                        var r = 1
                        for (x in a) r = 31 * r + x.toRawBits()
                        return r
                    }
                    """
                        .trimIndent(),
            )
        val needed = linkedSetOf<String>()
        while (
            helpers.keys.any { k ->
                k !in needed &&
                    ("$k(" in code || needed.any { "$k(" in helpers[it]!! }) &&
                    needed.add(k)
            }
        ) {}
        return helpers.filterKeys { it in needed }.values.joinToString("\n\n")
    }

    public fun generateProtocolConstants(): String =
        KotlinProtocolAndSinkGenerator(schema).generateProtocolConstants()

    public fun generateOperationSink(): String =
        KotlinProtocolAndSinkGenerator(schema).generateOperationSink()

    public fun generateValidatorOpCodes(): String =
        KotlinValidatorTablesGenerator(schema).generateOpCodes()

    public fun generateValidatorHeaderTags(): String =
        KotlinValidatorTablesGenerator(schema).generateHeaderTags()

    public fun generateValidatorOperationTable(): String =
        KotlinValidatorTablesGenerator(schema).generateOperationTable()

    public fun generateWriterNodes(): String {
        val fileBuilder =
            newFileBuilder("RemoteOperationsWriter")
                .addAnnotation(
                    AnnotationSpec.builder(JvmName::class)
                        .addMember("%S", "RemoteOperationsWriter")
                        .build()
                )

        fileBuilder.addProperty(
            PropertySpec.builder(
                    "DEFAULT_DOCUMENT_API_LEVEL",
                    INT,
                    KModifier.INTERNAL,
                    KModifier.CONST,
                )
                .initializer("%L", 8)
                .build()
        )

        fileBuilder.addFunction(buildToByteArrayFunSpec())
        fileBuilder.addFunction(buildWriteToBufferFunSpec())
        fileBuilder.addFunction(buildMeasureByteSizeFunSpec())
        fileBuilder.addFunction(buildDocumentNodeWriteFunSpec())
        fileBuilder.addFunction(buildOperationNodeWriteFunSpec())
        fileBuilder.addType(buildRemoteDocumentSerializerSpec())

        for ((_, structDef) in schema.structs) {
            fileBuilder.addFunction(buildStructWriterFunSpec(structDef))
        }

        for (op in schema.operations) {
            fileBuilder.addFunction(buildOperationWriterFunSpec(op))
            fileBuilder.addFunction(buildWriteOperationHelperFunSpec(op))
        }

        return renderFile(fileBuilder.build())
    }

    private fun buildDocumentNodeSpec(): TypeSpec =
        TypeSpec.interfaceBuilder("DocumentNode")
            .addKdoc("%L", "Root AST node in a RemoteCompose document.")
            .addModifiers(KModifier.PUBLIC, KModifier.SEALED)
            .addType(
                TypeSpec.classBuilder("Hidden")
                    .addModifiers(KModifier.PRIVATE)
                    .addSuperinterface(DOCUMENT_NODE_CLASS)
                    .build()
            )
            .build()

    private fun buildOperationCategorySpec(): TypeSpec {
        val builder =
            TypeSpec.enumBuilder("OperationCategory")
                .addKdoc(
                    "%L",
                    "High-level schema category of an [OperationNode], derived from " +
                        "`operations.json`.",
                )
                .addAnnotation(RESTRICT_TO_ANNOTATION)
                .addModifiers(KModifier.PUBLIC)
        for (entry in OPERATION_CATEGORY_ENUM_NAMES) {
            builder.addEnumConstant(entry)
        }
        return builder.build()
    }

    private fun buildOperationNodeSpec(): TypeSpec {
        val kdoc =
            """
            Base operation AST node in a RemoteCompose document.

            @property opcode unique wire protocol identifier for this operation
            @property operationName human-readable name of this operation
            @property profiles list of profile names this operation is supported in
            @property isContainer true if this operation opens a nested container scope
            @property isContainerEnd true if this operation closes an open container scope
            """
                .trimIndent()

        val hiddenSpec =
            TypeSpec.classBuilder("Hidden")
                .addModifiers(KModifier.PRIVATE)
                .addSuperinterface(OPERATION_NODE_CLASS)
                .addProperty(
                    PropertySpec.builder("opcode", INT, KModifier.OVERRIDE)
                        .getter(FunSpec.getterBuilder().addStatement("return -1").build())
                        .build()
                )
                .addProperty(
                    PropertySpec.builder("operationName", STRING, KModifier.OVERRIDE)
                        .getter(FunSpec.getterBuilder().addStatement("return %S", "").build())
                        .build()
                )
                .addProperty(
                    PropertySpec.builder(
                            "profiles",
                            LIST.parameterizedBy(STRING),
                            KModifier.OVERRIDE,
                        )
                        .getter(FunSpec.getterBuilder().addStatement("return emptyList()").build())
                        .build()
                )
                .build()

        val extParam =
            ParameterSpec.builder("extensions", REMOTE_EXTENSION_REGISTRY_CLASS)
                .defaultValue("%T.EMPTY", REMOTE_EXTENSION_REGISTRY_CLASS)
                .build()
        val readFun =
            FunSpec.builder("read")
                .addKdoc(
                    "%L",
                    "Reads an [OperationNode] from [buffer] matching [opcode].\n" +
                        "@param opcode wire opcode to decode\n" +
                        "@param buffer source wire buffer\n" +
                        "@param apiLevel protocol API level\n" +
                        "@param extensions registry for extended opcodes\n" +
                        "@return decoded node, or null if unknown",
                )
                .addModifiers(KModifier.PUBLIC)
                .addParameter("opcode", INT)
                .addParameter("buffer", WIRE_BUFFER_CLASS)
                .addParameter(ParameterSpec.builder("apiLevel", INT).defaultValue("%L", 8).build())
                .addParameter(extParam)
                .returns(OPERATION_NODE_CLASS.copy(nullable = true))
                .apply {
                    beginControlFlow("return when (opcode)")
                    for (op in schema.operations) {
                        addStatement(
                            "%L -> %T.read(buffer, apiLevel)",
                            op.id,
                            ClassName(DOCUMENT_PACKAGE, "${op.name}Node"),
                        )
                    }
                    addStatement("else -> extensions.readOperation(opcode, buffer, apiLevel)")
                    endControlFlow()
                }
                .build()
        val unknownMsg =
            "if (opcode >= 256) \"Unknown extended opcode 0x\${opcode.toString(16)} " +
                "(vendor=0x\${(opcode ushr 16).toString(16)}, " +
                "local=0x\${(opcode and 0xFFFF).toString(16)}); " +
                "register it via RemoteExtensionRegistry.of(...)\" " +
                "else \"Unknown opcode: \$opcode\""
        val readNextFun =
            FunSpec.builder("readNext")
                .addKdoc(
                    "%L",
                    "Reads the next opcode and [OperationNode] from [buffer].\n" +
                        "@param buffer source wire buffer\n" +
                        "@param apiLevel protocol API level\n" +
                        "@param extensions registry for extended opcodes\n" +
                        "@return decoded node for the next wire opcode",
                )
                .addModifiers(KModifier.PUBLIC)
                .addParameter("buffer", WIRE_BUFFER_CLASS)
                .addParameter(ParameterSpec.builder("apiLevel", INT).defaultValue("%L", 8).build())
                .addParameter(extParam)
                .returns(OPERATION_NODE_CLASS)
                .addStatement("val opcode = %T.readOpcode(buffer)", REMOTE_EXTENSION_REGISTRY_CLASS)
                .addStatement(
                    "return read(opcode, buffer, apiLevel, extensions) ?: throw %T(%L)",
                    IllegalArgumentException::class,
                    unknownMsg,
                )
                .build()

        val intTransformType = LambdaTypeName.get(parameters = arrayOf(INT), returnType = INT)
        val intConsumerType = LambdaTypeName.get(parameters = arrayOf(INT), returnType = UNIT)
        val categoryProp =
            PropertySpec.builder("category", OPERATION_CATEGORY_CLASS, KModifier.PUBLIC)
                .addKdoc("%L", "Schema category for this operation.")
                .addAnnotation(RESTRICT_TO_GET_ANNOTATION)
                .getter(
                    FunSpec.getterBuilder()
                        .addStatement("return %T.OTHER", OPERATION_CATEGORY_CLASS)
                        .build()
                )
                .build()
        val declaredIdProp =
            PropertySpec.builder("declaredId", INT, KModifier.PUBLIC)
                .addKdoc(
                    "%L",
                    "Primary variable or resource ID declared by this operation, or `-1` if this " +
                        "operation declares none, declares multiple IDs, or only declares an ID " +
                        "conditionally.",
                )
                .addAnnotation(RESTRICT_TO_GET_ANNOTATION)
                .getter(FunSpec.getterBuilder().addStatement("return -1").build())
                .build()
        val forEachDeclaredIdFun =
            FunSpec.builder("forEachDeclaredId")
                .addKdoc(
                    "%L",
                    "Visits every variable or resource ID declared by this [OperationNode].",
                )
                .addAnnotation(RESTRICT_TO_ANNOTATION)
                .addModifiers(KModifier.PUBLIC)
                .addParameter("action", intConsumerType)
                .addStatement("return")
                .build()
        val forEachReferencedIdFun =
            FunSpec.builder("forEachReferencedId")
                .addKdoc(
                    "%L",
                    "Visits every variable or resource ID referenced by this [OperationNode] " +
                        "(including NaN-boxed float IDs, RPN tokens, paint words, and path " +
                        "coordinates).",
                )
                .addAnnotation(RESTRICT_TO_ANNOTATION)
                .addModifiers(KModifier.PUBLIC)
                .addParameter("action", intConsumerType)
                .addStatement("return")
                .build()
        val forEachComponentIdFun =
            FunSpec.builder("forEachComponentId")
                .addKdoc("%L", "Visits every component ID present on this [OperationNode].")
                .addAnnotation(RESTRICT_TO_ANNOTATION)
                .addModifiers(KModifier.PUBLIC)
                .addParameter("action", intConsumerType)
                .addStatement("return")
                .build()
        val forEachMutatedIdFun =
            FunSpec.builder("forEachMutatedId")
                .addKdoc(
                    "%L",
                    "Visits every variable ID directly written or mutated at runtime by this " +
                        "[OperationNode].",
                )
                .addAnnotation(RESTRICT_TO_ANNOTATION)
                .addModifiers(KModifier.PUBLIC)
                .addParameter("action", intConsumerType)
                .addStatement("return")
                .build()
        val isDrawOperationProp =
            PropertySpec.builder("isDrawOperation", BOOLEAN, KModifier.PUBLIC)
                .addKdoc(
                    "%L",
                    "Returns `true` if this operation emits pixels using the active paint state.",
                )
                .addAnnotation(RESTRICT_TO_GET_ANNOTATION)
                .getter(FunSpec.getterBuilder().addStatement("return false").build())
                .build()
        val isLazyDeclarationProp =
            PropertySpec.builder("isLazyDeclaration", BOOLEAN, KModifier.PUBLIC)
                .addKdoc(
                    "%L",
                    "Returns `true` if this operation is a lazily hoisted declaration or " +
                        "path-append node rather than an imperative timeline/layout step.",
                )
                .addAnnotation(RESTRICT_TO_GET_ANNOTATION)
                .getter(FunSpec.getterBuilder().addStatement("return false").build())
                .build()
        val remapIdsFun =
            FunSpec.builder("remapIds")
                .addKdoc(
                    "%L",
                    "Returns a copy of this [OperationNode] with declared variable/resource IDs " +
                        "mapped via [onDeclaredId], referenced variable/resource IDs mapped via " +
                        "[onReferencedId], and component IDs mapped via [onComponentId].\n\n" +
                        "[onComponentId] defaults to [onReferencedId] and receives raw component " +
                        "IDs (including negative auto-generated IDs and `-1` sentinels); pass " +
                        "`onComponentId = { it }` to leave component IDs unchanged.\n\n" +
                        "Returns `this` without allocating a new node when no ID changes.",
                )
                .addAnnotation(RESTRICT_TO_ANNOTATION)
                .addModifiers(KModifier.PUBLIC)
                .addParameter(
                    ParameterSpec.builder("onDeclaredId", intTransformType)
                        .defaultValue("{ it }")
                        .build()
                )
                .addParameter(
                    ParameterSpec.builder("onReferencedId", intTransformType)
                        .defaultValue("{ it }")
                        .build()
                )
                .addParameter(
                    ParameterSpec.builder("onComponentId", intTransformType)
                        .defaultValue("onReferencedId")
                        .build()
                )
                .returns(OPERATION_NODE_CLASS)
                .addStatement("return this")
                .build()

        return TypeSpec.interfaceBuilder("OperationNode")
            .addKdoc("%L", kdoc)
            .addModifiers(KModifier.PUBLIC, KModifier.SEALED)
            .addSuperinterface(DOCUMENT_NODE_CLASS)
            .addProperty(PropertySpec.builder("opcode", INT, KModifier.PUBLIC).build())
            .addProperty(PropertySpec.builder("operationName", STRING, KModifier.PUBLIC).build())
            .addProperty(
                PropertySpec.builder("profiles", LIST.parameterizedBy(STRING), KModifier.PUBLIC)
                    .build()
            )
            .addProperty(
                PropertySpec.builder("isContainer", BOOLEAN, KModifier.PUBLIC)
                    .getter(FunSpec.getterBuilder().addStatement("return false").build())
                    .build()
            )
            .addProperty(
                PropertySpec.builder("isContainerEnd", BOOLEAN, KModifier.PUBLIC)
                    .getter(FunSpec.getterBuilder().addStatement("return false").build())
                    .build()
            )
            .addProperty(categoryProp)
            .addProperty(declaredIdProp)
            .addProperty(isDrawOperationProp)
            .addProperty(isLazyDeclarationProp)
            .addFunction(forEachDeclaredIdFun)
            .addFunction(forEachReferencedIdFun)
            .addFunction(forEachComponentIdFun)
            .addFunction(forEachMutatedIdFun)
            .addFunction(remapIdsFun)
            .addType(hiddenSpec)
            .addType(
                TypeSpec.companionObjectBuilder()
                    .addModifiers(KModifier.PUBLIC)
                    .addFunction(readFun)
                    .addFunction(readNextFun)
                    .build()
            )
            .build()
    }

    private fun buildComponentNodeSpec(): TypeSpec =
        TypeSpec.interfaceBuilder("ComponentNode")
            .addKdoc(
                "%L",
                "An [OperationNode] that opens a layout or leaf UI component (such as " +
                    "`BoxLayout`, `CoreText`, or `ImageLayout`).\n\n" +
                    "Exposes the component and animation IDs uniformly across component " +
                    "operations, including those that declare them as optional sparse parameters.",
            )
            .addAnnotation(RESTRICT_TO_ANNOTATION)
            .addModifiers(KModifier.PUBLIC, KModifier.SEALED)
            .addSuperinterface(OPERATION_NODE_CLASS)
            .addProperty(
                PropertySpec.builder("layoutComponentId", INT, KModifier.PUBLIC)
                    .addKdoc("%L", "Component ID declared by this component, or `-1` if unset.")
                    .build()
            )
            .addProperty(
                PropertySpec.builder("layoutAnimationId", INT, KModifier.PUBLIC)
                    .addKdoc(
                        "%L",
                        "Animation ID declared by this component, or `-1` if unset or if this " +
                            "component kind does not carry one.",
                    )
                    .getter(FunSpec.getterBuilder().addStatement("return -1").build())
                    .build()
            )
            .addFunction(
                FunSpec.builder("withComponentIds")
                    .addKdoc(
                        "%L",
                        "Returns a copy of this [ComponentNode] with [componentId] and " +
                            "[animationId] updated where supported.",
                    )
                    .addModifiers(KModifier.PUBLIC, KModifier.ABSTRACT)
                    .addParameter(
                        ParameterSpec.builder("componentId", INT)
                            .defaultValue("layoutComponentId")
                            .build()
                    )
                    .addParameter(
                        ParameterSpec.builder("animationId", INT)
                            .defaultValue("layoutAnimationId")
                            .build()
                    )
                    .returns(COMPONENT_NODE_CLASS)
                    .build()
            )
            .build()

    private fun addComponentNodeMembers(
        builder: TypeSpec.Builder,
        op: SchemaOperation,
        props: List<AstProperty>,
        classTypeName: ClassName,
    ) {
        check(op.restrictToLibraryGroup) {
            "Component operation ${op.name} must have restrictToLibraryGroup = true to implement " +
                "@RestrictTo ComponentNode"
        }
        val componentId =
            props.firstOrNull { it.name == "componentId" }
                ?: error("Component operation ${op.name} must declare a componentId property")
        val animationId = props.firstOrNull { it.name == "animationId" }
        builder.addSuperinterface(COMPONENT_NODE_CLASS)
        builder.addProperty(buildUnsetDefaultedIdPropertySpec("layoutComponentId", componentId))
        animationId?.let { anim ->
            builder.addProperty(buildUnsetDefaultedIdPropertySpec("layoutAnimationId", anim))
        }
        val compExpr =
            if (componentId.isNullable) {
                "if (componentId == layoutComponentId) this.componentId " +
                    "else componentId.takeIf { it != -1 }"
            } else {
                "componentId"
            }
        val copyFun =
            FunSpec.builder("withComponentIds")
                .addModifiers(KModifier.OVERRIDE)
                .addParameter("componentId", INT)
                .addParameter("animationId", INT)
                .returns(classTypeName)
        if (animationId != null) {
            val animExpr =
                if (animationId.isNullable) {
                    "if (animationId == layoutAnimationId) this.animationId " +
                        "else animationId.takeIf { it != -1 }"
                } else {
                    "animationId"
                }
            copyFun.addStatement(
                "return copy(componentId = %L, animationId = %L)",
                compExpr,
                animExpr,
            )
        } else {
            copyFun.addStatement("return copy(componentId = %L)", compExpr)
        }
        builder.addFunction(copyFun.build())
    }

    private fun buildUnsetDefaultedIdPropertySpec(name: String, source: AstProperty): PropertySpec =
        PropertySpec.builder(name, INT, KModifier.OVERRIDE)
            .getter(
                FunSpec.getterBuilder()
                    .addStatement(
                        if (source.isNullable) "return %L ?: -1" else "return %L",
                        sanitizeIdentifier(source.name),
                    )
                    .build()
            )
            .build()

    private fun buildStructTypeSpec(
        structDef: SchemaStruct,
        isExtension: Boolean = false,
    ): TypeSpec {
        val className = structDef.name
        val classTypeName = ClassName(targetPackage, className)
        val props = structDef.astProperties
        val enumByProp = structDef.fields.associate { it.name to it.enumValues }

        val builder =
            TypeSpec.classBuilder(className)
                .addKdoc(
                    "%L",
                    buildTypeKDoc(structDef.description, props, enumByProp, isStruct = true),
                )
                .apply { if (!isExtension) addAnnotation(RESTRICT_TO_ANNOTATION) }
                .addModifiers(KModifier.PUBLIC)

        configurePrimaryConstructorAndProperties(builder, props)
        addComputedBitProperties(builder, structDef.computedBitProperties, structDef.fields, props)
        builder.addFunction(buildEqualsFunSpec(classTypeName, props))
        builder.addFunction(buildHashCodeFunSpec(props, emptyFallback = "0"))
        builder.addFunction(buildToStringFunSpec(className, props))
        builder.addFunction(buildCopyFunSpec(classTypeName, props))
        for (kind in IdVisitKind.entries) {
            buildForEachIdFunSpec(
                    kind = kind,
                    classTypeName = classTypeName,
                    fields = structDef.fields,
                    sparseParameters = null,
                    props = props,
                    isOverride = false,
                )
                ?.let { builder.addFunction(it) }
        }
        buildRemapIdsFunSpec(
                classTypeName = classTypeName,
                fields = structDef.fields,
                sparseParameters = null,
                props = props,
                isOverride = false,
            )
            ?.let { builder.addFunction(it) }
        if (isExtension) {
            builder.addFunction(
                FunSpec.builder("write")
                    .addKdoc("%L", "Serializes this [$className] into [buffer].")
                    .addModifiers(KModifier.PUBLIC)
                    .addParameter("buffer", WIRE_BUFFER_CLASS)
                    .addParameter(
                        ParameterSpec.builder("targetApiLevel", INT).defaultValue("8").build()
                    )
                    .addCode(buildWriteFieldsCode(structDef.fields, null, props))
                    .build()
            )
        }
        builder.addType(
            TypeSpec.companionObjectBuilder()
                .addModifiers(KModifier.PUBLIC)
                .addFunction(
                    buildReadFunSpec(
                        classTypeName,
                        className,
                        structDef.fields,
                        null,
                        props,
                        visibility = if (isExtension) KModifier.PUBLIC else KModifier.INTERNAL,
                    )
                )
                .build()
        )
        return builder.build()
    }

    private fun buildOperationTypeSpec(
        op: SchemaOperation,
        extensionInterface: ClassName? = null,
        extensionNamespace: String? = null,
    ): TypeSpec {
        val isExtension = extensionInterface != null
        val className = "${op.name}Node"
        val classTypeName = ClassName(targetPackage, className)
        val props = op.astProperties
        val enumByProp = op.fields.associate { it.name to it.enumValues }

        val builder =
            TypeSpec.classBuilder(className)
                .addKdoc("%L", buildTypeKDoc(op.description, props, enumByProp, isStruct = false))
                .apply {
                    if (!isExtension && op.restrictToLibraryGroup) {
                        addAnnotation(RESTRICT_TO_ANNOTATION)
                    }
                }
                .addModifiers(KModifier.PUBLIC)
                .apply {
                    if (extensionInterface != null) {
                        addSuperinterface(extensionInterface)
                    } else if (op.name !in COMPONENT_OPERATION_NAMES) {
                        addSuperinterface(OPERATION_NODE_CLASS)
                    }
                }

        configurePrimaryConstructorAndProperties(builder, props)

        builder.addProperty(
            PropertySpec.builder("opcode", INT, KModifier.OVERRIDE)
                .getter(FunSpec.getterBuilder().addStatement("return Companion.OPCODE").build())
                .build()
        )
        builder.addProperty(
            PropertySpec.builder("operationName", STRING, KModifier.OVERRIDE)
                .getter(FunSpec.getterBuilder().addStatement("return %S", op.name).build())
                .build()
        )
        builder.addProperty(
            PropertySpec.builder("profiles", LIST.parameterizedBy(STRING), KModifier.OVERRIDE)
                .getter(FunSpec.getterBuilder().addStatement("return Companion.profiles").build())
                .build()
        )
        if (op.isContainer) {
            builder.addProperty(
                PropertySpec.builder("isContainer", BOOLEAN, KModifier.OVERRIDE)
                    .getter(FunSpec.getterBuilder().addStatement("return true").build())
                    .build()
            )
        }
        if (op.isContainerEnd) {
            builder.addProperty(
                PropertySpec.builder("isContainerEnd", BOOLEAN, KModifier.OVERRIDE)
                    .getter(FunSpec.getterBuilder().addStatement("return true").build())
                    .build()
            )
        }
        if (op.isDrawOperation) {
            builder.addProperty(
                PropertySpec.builder("isDrawOperation", BOOLEAN, KModifier.OVERRIDE)
                    .apply {
                        if (!op.restrictToLibraryGroup) {
                            addAnnotation(RESTRICT_TO_GET_ANNOTATION)
                        }
                    }
                    .getter(FunSpec.getterBuilder().addStatement("return true").build())
                    .build()
            )
        }
        if (op.isLazyDeclaration) {
            builder.addProperty(
                PropertySpec.builder("isLazyDeclaration", BOOLEAN, KModifier.OVERRIDE)
                    .apply {
                        if (!op.restrictToLibraryGroup) {
                            addAnnotation(RESTRICT_TO_GET_ANNOTATION)
                        }
                    }
                    .getter(FunSpec.getterBuilder().addStatement("return true").build())
                    .build()
            )
        }
        if (!isExtension && op.name in COMPONENT_OPERATION_NAMES) {
            addComponentNodeMembers(builder, op, props, classTypeName)
        }
        val categoryEnumName = mapOperationCategory(op.category)
        if (categoryEnumName != "OTHER") {
            builder.addProperty(
                PropertySpec.builder("category", OPERATION_CATEGORY_CLASS, KModifier.OVERRIDE)
                    .apply {
                        if (!op.restrictToLibraryGroup) {
                            addAnnotation(RESTRICT_TO_GET_ANNOTATION)
                        }
                    }
                    .getter(
                        FunSpec.getterBuilder()
                            .addStatement(
                                "return %T.%L",
                                OPERATION_CATEGORY_CLASS,
                                categoryEnumName,
                            )
                            .build()
                    )
                    .build()
            )
        }
        findSingleDeclaredIdExpr(op.fields, op.sparseParameters, props)?.let { declaredIdExpr ->
            builder.addProperty(
                PropertySpec.builder("declaredId", INT, KModifier.OVERRIDE)
                    .apply {
                        if (!op.restrictToLibraryGroup) {
                            addAnnotation(RESTRICT_TO_GET_ANNOTATION)
                        }
                    }
                    .getter(
                        FunSpec.getterBuilder().addStatement("return %L", declaredIdExpr).build()
                    )
                    .build()
            )
        }

        addComputedBitProperties(builder, op.computedBitProperties, op.fields, props)
        if (op.name == "FloatExpression" && schema.animationSpec != null) {
            builder.addProperty(
                PropertySpec.builder("isSpringAnimation", BOOLEAN, KModifier.PUBLIC)
                    .addKdoc(
                        "%L",
                        "Returns true if [animationSpec] uses the spring wire layout (`SpringStopEngine`).",
                    )
                    .getter(
                        FunSpec.getterBuilder()
                            .addStatement(
                                "return %T.isSpring(animationSpec)",
                                ClassName(DOCUMENT_PACKAGE, "FloatAnimationSpec"),
                            )
                            .build()
                    )
                    .build()
            )
            builder.addFunction(
                FunSpec.builder("unpackAnimationSpec")
                    .addKdoc(
                        "%L",
                        "Unpacks duration-based [animationSpec] into a typed [FloatAnimationSpec].",
                    )
                    .addModifiers(KModifier.PUBLIC)
                    .returns(ClassName(DOCUMENT_PACKAGE, "FloatAnimationSpec"))
                    .addStatement(
                        "return %T.unpack(animationSpec)",
                        ClassName(DOCUMENT_PACKAGE, "FloatAnimationSpec"),
                    )
                    .build()
            )
        }
        if (
            op.name == "BitmapData" &&
                op.fields
                    .firstOrNull { it.name == "widthAndType" }
                    ?.bits
                    ?.firstOrNull { it.name == "imageType" }
                    ?.enumValues != null
        ) {
            builder.addProperty(
                PropertySpec.builder("uncompressedByteSize", LONG, KModifier.PUBLIC)
                    .addKdoc(
                        "%L",
                        "Uncompressed in-memory byte footprint derived from static wire dimensions (`width * height * bytesPerPixel`), or `0` if either dimension is `0`.",
                    )
                    .getter(
                        FunSpec.getterBuilder()
                            .addStatement("val w = width.toLong()")
                            .addStatement("val h = height.toLong()")
                            .addStatement("if (w <= 0L || h <= 0L) return 0L")
                            .addStatement("return w * h * BitmapFormat.bytesPerPixel(imageType)")
                            .build()
                    )
                    .build()
            )
        }
        if (
            (op.name == "PathData" || op.name == "PathAppend") && schema.pathCommands.isNotEmpty()
        ) {
            builder.addFunction(
                FunSpec.builder("decodePathCommands")
                    .addKdoc(
                        "%L",
                        "Decodes [pathData] into an ordered list of [RemotePathCommand]s.",
                    )
                    .addModifiers(KModifier.PUBLIC)
                    .returns(LIST.parameterizedBy(ClassName(DOCUMENT_PACKAGE, "RemotePathCommand")))
                    .addStatement(
                        "return %T.decode(pathData)",
                        ClassName(DOCUMENT_PACKAGE, "RemotePathCommand"),
                    )
                    .build()
            )
        }
        if (op.name == "ColorExpression" && op.fields.any { it.name == "flagsAndMode" }) {
            builder.addProperty(
                PropertySpec.builder("alphaPayload", INT, KModifier.PUBLIC)
                    .addKdoc(
                        "%L",
                        "Packed 8-bit alpha payload (`0..255`, used by `HSV_MODE`) extracted from [flagsAndMode].",
                    )
                    .getter(
                        FunSpec.getterBuilder()
                            .addStatement("return (flagsAndMode ushr 16) and 0xFF")
                            .build()
                    )
                    .build()
            )
        }
        builder.addFunction(buildEqualsFunSpec(classTypeName, props))
        builder.addFunction(buildHashCodeFunSpec(props, emptyFallback = "Companion.OPCODE"))
        builder.addFunction(buildToStringFunSpec(className, props))
        builder.addFunction(buildCopyFunSpec(classTypeName, props))
        for (kind in IdVisitKind.entries) {
            buildForEachIdFunSpec(
                    kind = kind,
                    classTypeName = classTypeName,
                    fields = op.fields,
                    sparseParameters = op.sparseParameters,
                    props = props,
                    isOverride = true,
                    restrictToOverride = !op.restrictToLibraryGroup,
                )
                ?.let { builder.addFunction(it) }
        }
        buildRemapIdsFunSpec(
                classTypeName = classTypeName,
                fields = op.fields,
                sparseParameters = op.sparseParameters,
                props = props,
                isOverride = true,
                restrictToOverride = !op.restrictToLibraryGroup,
            )
            ?.let { builder.addFunction(it) }

        if (isExtension) {
            val ns = extensionNamespace ?: op.extensionNamespace ?: targetPackage
            builder.addProperty(
                PropertySpec.builder("extensionNamespace", STRING, KModifier.OVERRIDE)
                    .getter(FunSpec.getterBuilder().addStatement("return %S", ns).build())
                    .build()
            )
            builder.addFunction(
                FunSpec.builder("writePayload")
                    .addModifiers(KModifier.OVERRIDE)
                    .addParameter("buffer", WIRE_BUFFER_CLASS)
                    .addParameter("targetApiLevel", INT)
                    .addCode(buildWriteFieldsCode(op.fields, op.sparseParameters, props))
                    .build()
            )
        }
        val opcodeLiteral =
            if (isExtension) "0x${op.id.toUInt().toString(16).uppercase().padStart(8, '0')}"
            else op.id.toString()
        val profileArgs = op.profiles.map { CodeBlock.of("%S", it) }.joinToCode(", ")
        val companion =
            TypeSpec.companionObjectBuilder()
                .addModifiers(KModifier.PUBLIC)
                .addProperty(
                    PropertySpec.builder("OPCODE", INT, KModifier.PUBLIC, KModifier.CONST)
                        .initializer("%L", opcodeLiteral)
                        .build()
                )
                .addProperty(
                    PropertySpec.builder(
                            "profiles",
                            LIST.parameterizedBy(STRING),
                            KModifier.INTERNAL,
                        )
                        .initializer("listOf(%L)", profileArgs)
                        .build()
                )
                .addFunction(
                    buildReadFunSpec(
                        classTypeName = classTypeName,
                        className = className,
                        fields = op.fields,
                        sparseParameters = op.sparseParameters,
                        props = props,
                        sparseCountType = op.sparseCountType,
                        sparseKeyType = op.sparseKeyType,
                        emitDefaultSkipTaken = op.conditionalSkip != null,
                        visibility = if (isExtension) KModifier.PUBLIC else KModifier.INTERNAL,
                    )
                )
                .apply {
                    if (op.conditionalSkip != null) {
                        addFunctions(buildConditionalSkipHelperFuns(classTypeName, className, op))
                    }
                }
                .build()

        builder.addType(companion)
        return builder.build()
    }

    private fun buildConditionalSkipHelperFuns(
        classTypeName: ClassName,
        className: String,
        op: SchemaOperation,
    ): List<FunSpec> {
        val cs = op.conditionalSkip ?: return emptyList()
        val condParam = sanitizeIdentifier(cs.conditionField)
        val valParam = sanitizeIdentifier(cs.valueField)
        val condExpr = CodegenExprUtils.extractSkipConditionExpr(cs, condParam, ExprLang.KOTLIN)

        val shouldSkipFun =
            FunSpec.builder("shouldSkip")
                .addKdoc("%L", "Evaluates whether the player should skip this block.")
                .addModifiers(KModifier.INTERNAL)
                .addParameter(cleanIdentifier(cs.conditionField), INT)
                .addParameter(cleanIdentifier(cs.valueField), INT)
                .addParameter("playerApiLevel", INT)
                .addParameter("playerProfiles", INT)
                .returns(BOOLEAN)
                .apply {
                    beginControlFlow("return when (%L)", condExpr)
                    for (b in cs.conditions) {
                        val branchExpr =
                            CodegenExprUtils.evaluateSkipBranchExpr(
                                b,
                                valParam,
                                "playerApiLevel",
                                "playerProfiles",
                                ExprLang.KOTLIN,
                            )
                        addStatement("%L -> %L", b.whenValue, branchExpr)
                    }
                    addStatement("else -> %L", cs.unknownConditionSkips)
                    endControlFlow()
                }
                .build()

        val readForPlayerFun =
            FunSpec.builder("readForPlayer")
                .addKdoc(
                    "%L",
                    "Reads a [$className] evaluating skip condition against the player.",
                )
                .addModifiers(KModifier.INTERNAL)
                .addParameter("buffer", WIRE_BUFFER_CLASS)
                .addParameter(ParameterSpec.builder("apiLevel", INT).defaultValue("%L", 8).build())
                .addParameter(
                    ParameterSpec.builder("playerApiLevel", INT).defaultValue("apiLevel").build()
                )
                .addParameter(
                    ParameterSpec.builder("playerProfiles", INT).defaultValue("%L", 0).build()
                )
                .returns(classTypeName)
                .addCode(
                    buildReadBodyCode(
                        classTypeName = classTypeName,
                        className = className,
                        fields = op.fields,
                        sparseParameters = op.sparseParameters,
                        props = op.astProperties,
                        sparseCountType = op.sparseCountType,
                        sparseKeyType = op.sparseKeyType,
                        emitDefaultSkipTaken = false,
                        conditionalSkip = cs,
                    )
                )
                .build()

        return listOf(shouldSkipFun, readForPlayerFun)
    }

    private fun resolveTypeName(type: String, isNullable: Boolean = false): TypeName =
        mapToKotlinTypeName(type, isNullable, targetPackage, localStructNames)

    private fun configurePrimaryConstructorAndProperties(
        builder: TypeSpec.Builder,
        props: List<AstProperty>,
    ) {
        if (props.isEmpty()) return

        val ctorBuilder = FunSpec.constructorBuilder()
        if (props.any { it.type == "byte" || it.type == "short" }) {
            ctorBuilder.addAnnotation(NO_BYTE_OR_SHORT_ANNOTATION)
        }

        for (p in props) {
            val cleanName = cleanIdentifier(p.name)
            val typeName = resolveTypeName(p.type, p.isNullable)
            val defaultVal = mapToKotlinDefault(p.type, p.isNullable, p.defaultValue)
            ctorBuilder.addParameter(
                ParameterSpec.builder(cleanName, typeName).defaultValue("%L", defaultVal).build()
            )
            builder.addProperty(
                PropertySpec.builder(cleanName, typeName, KModifier.PUBLIC)
                    .initializer("%N", cleanName)
                    .build()
            )
        }
        builder.primaryConstructor(ctorBuilder.build())
    }

    private fun addComputedBitProperties(
        builder: TypeSpec.Builder,
        computedBits: List<Pair<String, SchemaBitField>>,
        fields: List<SchemaField>,
        props: List<AstProperty>,
    ) {
        val byteNames = fields.filter { it.type == "byte" }.map { it.name }.toSet()
        val shortNames = fields.filter { it.type == "short" }.map { it.name }.toSet()
        val nullableNames = props.filter { it.isNullable }.map { it.name }.toSet()
        for ((parentName, bit) in computedBits) {
            val cleanBitName = cleanIdentifier(bit.name)
            val parentIdent = sanitizeIdentifier(parentName)
            val isNullable = parentName in nullableNames
            val baseIdent = if (isNullable) "it" else parentIdent
            val srcExpr =
                when (parentName) {
                    in byteNames -> "($baseIdent.toInt() and 0xFF)"
                    in shortNames -> "$baseIdent.toInt()"
                    else -> baseIdent
                }
            val expr = CodegenExprUtils.extractBitExpr(srcExpr, bit, ExprLang.KOTLIN)
            val unwrapped =
                if (expr.startsWith("(") && expr.endsWith(")")) {
                    expr.substring(1, expr.length - 1)
                } else {
                    expr
                }
            if (isNullable) {
                builder.addProperty(
                    PropertySpec.builder(cleanBitName, INT.copy(nullable = true), KModifier.PUBLIC)
                        .getter(
                            FunSpec.getterBuilder()
                                .addStatement("return %L?.let { %L }", parentIdent, unwrapped)
                                .build()
                        )
                        .build()
                )
            } else {
                builder.addProperty(
                    PropertySpec.builder(cleanBitName, INT, KModifier.PUBLIC)
                        .getter(
                            FunSpec.getterBuilder().addStatement("return %L", unwrapped).build()
                        )
                        .build()
                )
            }
        }
    }

    private fun buildEqualsFunSpec(classTypeName: ClassName, props: List<AstProperty>): FunSpec =
        FunSpec.builder("equals")
            .addModifiers(KModifier.OVERRIDE)
            .addParameter("other", ANY.copy(nullable = true))
            .returns(BOOLEAN)
            .apply {
                addStatement("if (this === other) return true")
                addStatement("if (other !is %T) return false", classTypeName)
                if (props.isEmpty()) {
                    addStatement("return true")
                } else {
                    val checks =
                        props.joinToString(" && ") { prop ->
                            val pName = sanitizeIdentifier(prop.name)
                            equalsCheckExpr(prop, pName, "other.$pName")
                        }
                    addStatement("return %L", checks)
                }
            }
            .build()

    private fun buildHashCodeFunSpec(props: List<AstProperty>, emptyFallback: String): FunSpec =
        FunSpec.builder("hashCode")
            .addModifiers(KModifier.OVERRIDE)
            .returns(INT)
            .apply {
                when {
                    props.isEmpty() -> addStatement("return %L", emptyFallback)
                    props.size == 1 -> {
                        val p = props[0]
                        val pName = sanitizeIdentifier(p.name)
                        val expr = hashArgExpr(p, pName)
                        if (expr != pName) {
                            addStatement("return %L", expr)
                        } else {
                            addStatement("return %T.hash(%L)", Objects::class, pName)
                        }
                    }
                    else -> {
                        val hashArgs =
                            props.joinToString(", ") {
                                hashArgExpr(it, sanitizeIdentifier(it.name))
                            }
                        addStatement("return %T.hash(%L)", Objects::class, hashArgs)
                    }
                }
            }
            .build()

    private fun buildToStringFunSpec(className: String, props: List<AstProperty>): FunSpec {
        val parts = props.map {
            val pName = sanitizeIdentifier(it.name)
            if (it.type in ARRAY_TO_STRING_TYPES) {
                "$pName=\${$pName.contentToString()}"
            } else {
                "$pName=\${$pName}"
            }
        }
        val fieldString = parts.joinToString(", ")
        val singleLiteral = "\"$className($fieldString)\""
        val expr =
            if (8 + singleLiteral.length <= 100) {
                singleLiteral
            } else {
                buildString {
                    append("\"$className(\" +\n")
                    for ((index, part) in parts.withIndex()) {
                        val suffix = if (index < parts.size - 1) ", \" +\n" else ")\""
                        append("\"$part$suffix")
                    }
                }
            }
        return FunSpec.builder("toString")
            .addModifiers(KModifier.OVERRIDE)
            .returns(STRING)
            .addStatement("return %L", expr)
            .build()
    }

    private fun buildCopyFunSpec(classTypeName: ClassName, props: List<AstProperty>): FunSpec {
        if (props.isEmpty()) {
            return FunSpec.builder("copy")
                .addKdoc("%L", "Returns a copy of this instance.")
                .addModifiers(KModifier.PUBLIC)
                .returns(classTypeName)
                .addStatement("return this")
                .build()
        }

        val builder =
            FunSpec.builder("copy")
                .addKdoc("%L", "Returns a copy with optional updated fields.")
                .addModifiers(KModifier.PUBLIC)
                .returns(classTypeName)

        if (props.any { it.type == "byte" || it.type == "short" }) {
            builder.addAnnotation(NO_BYTE_OR_SHORT_ANNOTATION)
        }

        for (p in props) {
            val cleanName = cleanIdentifier(p.name)
            val pName = sanitizeIdentifier(p.name)
            builder.addParameter(
                ParameterSpec.builder(cleanName, resolveTypeName(p.type, p.isNullable))
                    .defaultValue("this.%L", pName)
                    .build()
            )
        }

        val checks =
            props.joinToString(" && ") { prop ->
                val pName = sanitizeIdentifier(prop.name)
                equalsCheckExpr(prop, pName, "this.$pName")
            }
        builder.addStatement("if (%L) return this", checks)

        val ctorArgs =
            props.joinToString(", ") {
                val pName = sanitizeIdentifier(it.name)
                "$pName = $pName"
            }
        builder.addStatement("return %T(%L)", classTypeName, ctorArgs)
        return builder.build()
    }

    private class RemapEntry(
        val prop: AstProperty,
        val localVar: String,
        val code: CodeBlock,
        val refEq: Boolean,
    )

    private fun structHasRemappableIds(
        structDef: SchemaStruct,
        visited: Set<String> = emptySet(),
    ): Boolean {
        if (structDef.name in visited) return false
        return buildRemapEntries(
                structDef.fields,
                null,
                structDef.astProperties,
                visited + structDef.name,
            )
            .isNotEmpty()
    }

    private fun roleScalarExpr(valueExpr: String, role: String?, idKind: String?): String =
        when {
            idKind == "component" -> "onComponentId($valueExpr)"
            role == "idDef" -> "remapDeclaredId($valueExpr, onDeclaredId)"
            else -> "remapReferencedId($valueExpr, onReferencedId)"
        }

    private fun roleArrayElementLambda(role: String?, idKind: String?): String =
        when {
            idKind == "component" -> "onComponentId"
            role == "idDef" -> "{ remapDeclaredId(it, onDeclaredId) }"
            else -> "{ remapReferencedId(it, onReferencedId) }"
        }

    private fun roleBitLambda(role: String?, idKind: String?): String =
        when {
            idKind == "component" -> "onComponentId"
            role == "idDef" -> "onDeclaredId"
            else -> "onReferencedId"
        }

    private fun buildRemapEntries(
        fields: List<SchemaField>,
        sparseParameters: List<SchemaSparseParam>?,
        props: List<AstProperty>,
        visitedStructs: Set<String> = emptySet(),
    ): List<RemapEntry> {
        val propsByName = props.associateBy { it.name }
        val byteNames = fields.filter { it.type == "byte" }.map { it.name }.toSet()
        val shortNames = fields.filter { it.type == "short" }.map { it.name }.toSet()
        val entries = mutableListOf<RemapEntry>()

        fun localVar(propName: String): String =
            "remapped" + cleanIdentifier(propName).replaceFirstChar { it.uppercaseChar() }

        fun translateCond(cond: String): String =
            CodegenExprUtils.translateCondition(
                expr = cond,
                lang = ExprLang.KOTLIN,
                needsKotlinIntCast = { it in shortNames },
                isKotlinUnsignedByte = { it in byteNames },
            ) {
                sanitizeIdentifier(it)
            }

        for (f in fields) {
            if (f.derivedFrom != null) continue
            val bits = f.bits
            if (bits != null && f.unpackBits) {
                for (b in bits) {
                    if (b.derivedFrom != null) continue
                    if (b.role == null) continue
                    val prop = propsByName[b.name] ?: continue
                    val pName = sanitizeIdentifier(prop.name)
                    val lv = localVar(prop.name)
                    val cb =
                        CodeBlock.of(
                            "val %L = %L\n",
                            lv,
                            roleScalarExpr(pName, b.role, b.idKind),
                        )
                    entries.add(RemapEntry(prop, lv, cb, refEq = false))
                }
                continue
            }

            val prop = propsByName[f.name] ?: continue
            val pName = sanitizeIdentifier(prop.name)
            val lv = localVar(prop.name)

            if (bits != null && !f.unpackBits) {
                val remapBits = bits.filter { it.derivedFrom == null && it.role != null }
                if (remapBits.isEmpty()) continue
                val cb = buildCodeBlock {
                    if (prop.isNullable) {
                        beginControlFlow("val %L = %L?.let", lv, pName)
                        addStatement("var bitsVal = it")
                        for (b in remapBits) {
                            addStatement(
                                "bitsVal = remapPackedBitFieldId(bitsVal, %L, %L, %L)",
                                b.lowBit,
                                b.bitWidth,
                                roleBitLambda(b.role, b.idKind),
                            )
                        }
                        addStatement("bitsVal")
                        endControlFlow()
                    } else {
                        addStatement("var %L = %L", lv, pName)
                        for (b in remapBits) {
                            addStatement(
                                "%L = remapPackedBitFieldId(%L, %L, %L, %L)",
                                lv,
                                lv,
                                b.lowBit,
                                b.bitWidth,
                                roleBitLambda(b.role, b.idKind),
                            )
                        }
                    }
                }
                entries.add(RemapEntry(prop, lv, cb, refEq = false))
                continue
            }

            when {
                f.encoding == "paint_bundle" -> {
                    entries.add(
                        RemapEntry(
                            prop,
                            lv,
                            CodeBlock.of(
                                "val %L = remapPaintBundleWords(%L, onReferencedId)\n",
                                lv,
                                pName,
                            ),
                            refEq = true,
                        )
                    )
                }
                f.encoding == "path_commands" -> {
                    entries.add(
                        RemapEntry(
                            prop,
                            lv,
                            CodeBlock.of(
                                "val %L = remapPathDataIds(%L, onReferencedId)\n",
                                lv,
                                pName,
                            ),
                            refEq = true,
                        )
                    )
                }
                f.encoding == "rpn_integer_expression" -> {
                    check("mask" in propsByName) {
                        "Field '${f.name}' uses encoding 'rpn_integer_expression' without a " +
                            "'mask' property"
                    }
                    entries.add(
                        RemapEntry(
                            prop,
                            lv,
                            CodeBlock.of(
                                "val %L = remapIntExpressionValues(mask, %L, onReferencedId)\n",
                                lv,
                                pName,
                            ),
                            refEq = true,
                        )
                    )
                }
                f.encoding == "longEncodedId" -> {
                    val helper = if (f.role == "idRef") "remapLongIdRef" else "remapLongEncodedId"
                    val expr =
                        if (prop.isNullable) "$pName?.let { $helper(it, onReferencedId) }"
                        else "$helper($pName, onReferencedId)"
                    entries.add(
                        RemapEntry(prop, lv, CodeBlock.of("val %L = %L\n", lv, expr), refEq = false)
                    )
                }
                f.type == "float_or_id" -> {
                    val expr =
                        if (prop.isNullable) {
                            "$pName?.let { remapMaybeVariableFloat(it, onReferencedId) }"
                        } else {
                            "remapMaybeVariableFloat($pName, onReferencedId)"
                        }
                    entries.add(
                        RemapEntry(prop, lv, CodeBlock.of("val %L = %L\n", lv, expr), refEq = false)
                    )
                }
                f.type == "float_or_id[]" -> {
                    val expr =
                        if (prop.isNullable)
                            "$pName?.let { remapNanFloatArray(it, onReferencedId) }"
                        else "remapNanFloatArray($pName, onReferencedId)"
                    entries.add(
                        RemapEntry(prop, lv, CodeBlock.of("val %L = %L\n", lv, expr), refEq = true)
                    )
                }
                f.conditionalRoles.isNotEmpty() ||
                    f.conditionalTypes.any { it.type == "float_or_id" } -> {
                    val floatConds = f.conditionalTypes.filter { it.type == "float_or_id" }
                    val cb = buildCodeBlock {
                        if (prop.isNullable) {
                            beginControlFlow("val %L = %L?.let { rawVal ->", lv, pName)
                            beginControlFlow("when")
                            for (cr in f.conditionalRoles) {
                                addStatement(
                                    "%L -> %L",
                                    translateCond(cr.condition),
                                    roleScalarExpr("rawVal", cr.role, cr.idKind),
                                )
                            }
                            for (ct in floatConds) {
                                addStatement(
                                    "%L -> remapNanFloatBits(rawVal, onReferencedId)",
                                    translateCond(ct.condition),
                                )
                            }
                            addStatement("else -> rawVal")
                            endControlFlow()
                            endControlFlow()
                        } else {
                            beginControlFlow("val %L = when", lv)
                            for (cr in f.conditionalRoles) {
                                addStatement(
                                    "%L -> %L",
                                    translateCond(cr.condition),
                                    roleScalarExpr(pName, cr.role, cr.idKind),
                                )
                            }
                            for (ct in floatConds) {
                                addStatement(
                                    "%L -> remapNanFloatBits(%L, onReferencedId)",
                                    translateCond(ct.condition),
                                    pName,
                                )
                            }
                            addStatement("else -> %L", pName)
                            endControlFlow()
                        }
                    }
                    entries.add(RemapEntry(prop, lv, cb, refEq = false))
                }
                f.role != null || f.type == "int_id" || f.type == "int_id[]" -> {
                    if (f.type.endsWith("[]")) {
                        val lam = roleArrayElementLambda(f.role, f.idKind)
                        val expr =
                            if (prop.isNullable) "$pName?.let { remapIntArrayIds(it, $lam) }"
                            else "remapIntArrayIds($pName, $lam)"
                        entries.add(
                            RemapEntry(
                                prop,
                                lv,
                                CodeBlock.of("val %L = %L\n", lv, expr),
                                refEq = true,
                            )
                        )
                    } else {
                        val expr =
                            if (prop.isNullable) {
                                "$pName?.let { ${roleScalarExpr("it", f.role, f.idKind)} }"
                            } else {
                                roleScalarExpr(pName, f.role, f.idKind)
                            }
                        entries.add(
                            RemapEntry(
                                prop,
                                lv,
                                CodeBlock.of("val %L = %L\n", lv, expr),
                                refEq = false,
                            )
                        )
                    }
                }
                else -> {
                    val elemType = f.type.removeSuffix("[]")
                    val structDef = schema.structs[elemType]
                    if (structDef != null && structHasRemappableIds(structDef, visitedStructs)) {
                        val remapCall = "it.remapIds(onDeclaredId, onReferencedId, onComponentId)"
                        val expr =
                            if (f.type.endsWith("[]")) {
                                if (prop.isNullable) {
                                    "$pName?.let { list -> remapList(list) { $remapCall } }"
                                } else {
                                    "remapList($pName) { $remapCall }"
                                }
                            } else {
                                if (prop.isNullable) {
                                    "$pName?.remapIds(onDeclaredId, onReferencedId, onComponentId)"
                                } else {
                                    "$pName.remapIds(onDeclaredId, onReferencedId, onComponentId)"
                                }
                            }
                        entries.add(
                            RemapEntry(
                                prop,
                                lv,
                                CodeBlock.of("val %L = %L\n", lv, expr),
                                refEq = true,
                            )
                        )
                    }
                }
            }
        }

        for (sp in sparseParameters.orEmpty()) {
            if (sp.ignored) continue
            val prop = propsByName[sp.name] ?: continue
            val pName = sanitizeIdentifier(prop.name)
            val lv = localVar(prop.name)
            when {
                sp.type == "float_or_id" -> {
                    entries.add(
                        RemapEntry(
                            prop,
                            lv,
                            CodeBlock.of(
                                "val %L = %L?.let { " +
                                    "remapMaybeVariableFloat(it, onReferencedId) }\n",
                                lv,
                                pName,
                            ),
                            refEq = false,
                        )
                    )
                }
                sp.type == "float_or_id[]" -> {
                    entries.add(
                        RemapEntry(
                            prop,
                            lv,
                            CodeBlock.of(
                                "val %L = %L?.let { remapNanFloatArray(it, onReferencedId) }\n",
                                lv,
                                pName,
                            ),
                            refEq = true,
                        )
                    )
                }
                sp.role != null && sp.type == "int[]" -> {
                    val lam = roleArrayElementLambda(sp.role, sp.idKind)
                    entries.add(
                        RemapEntry(
                            prop,
                            lv,
                            CodeBlock.of(
                                "val %L = %L?.let { remapIntArrayIds(it, %L) }\n",
                                lv,
                                pName,
                                lam,
                            ),
                            refEq = true,
                        )
                    )
                }
                sp.role != null && sp.type == "int" -> {
                    entries.add(
                        RemapEntry(
                            prop,
                            lv,
                            CodeBlock.of(
                                "val %L = %L?.let { %L }\n",
                                lv,
                                pName,
                                roleScalarExpr("it", sp.role, sp.idKind),
                            ),
                            refEq = false,
                        )
                    )
                }
            }
        }

        return entries
    }

    private fun buildRemapIdsFunSpec(
        classTypeName: ClassName,
        fields: List<SchemaField>,
        sparseParameters: List<SchemaSparseParam>?,
        props: List<AstProperty>,
        isOverride: Boolean,
        restrictToOverride: Boolean = false,
    ): FunSpec? {
        val entries = buildRemapEntries(fields, sparseParameters, props)
        if (entries.isEmpty()) return null

        val intTransformType = LambdaTypeName.get(parameters = arrayOf(INT), returnType = INT)
        val builder =
            FunSpec.builder("remapIds").returns(classTypeName).apply {
                if (isOverride) {
                    if (restrictToOverride) {
                        addAnnotation(RESTRICT_TO_ANNOTATION)
                    }
                    addModifiers(KModifier.OVERRIDE)
                    addParameter("onDeclaredId", intTransformType)
                    addParameter("onReferencedId", intTransformType)
                    addParameter("onComponentId", intTransformType)
                } else {
                    addKdoc(
                        "%L",
                        "Returns a copy of this [${classTypeName.simpleName}] with IDs " +
                            "remapped via [onDeclaredId], [onReferencedId], and " +
                            "[onComponentId] (defaulting to [onReferencedId] with raw " +
                            "component IDs), or `this` if unchanged.",
                    )
                    addModifiers(KModifier.PUBLIC)
                    addParameter(
                        ParameterSpec.builder("onDeclaredId", intTransformType)
                            .defaultValue("{ it }")
                            .build()
                    )
                    addParameter(
                        ParameterSpec.builder("onReferencedId", intTransformType)
                            .defaultValue("{ it }")
                            .build()
                    )
                    addParameter(
                        ParameterSpec.builder("onComponentId", intTransformType)
                            .defaultValue("onReferencedId")
                            .build()
                    )
                }
            }

        for (entry in entries) {
            builder.addCode(entry.code)
        }

        val unchangedChecks =
            entries.joinToString(" && ") { entry ->
                val pName = sanitizeIdentifier(entry.prop.name)
                val op = if (entry.refEq) "===" else "=="
                "${entry.localVar} $op $pName"
            }
        builder.addStatement("if (%L) return this", unchangedChecks)

        val remapByProp = entries.associate { it.prop.name to it.localVar }
        val ctorArgs =
            props.joinToString(", ") { prop ->
                val pName = sanitizeIdentifier(prop.name)
                val valExpr = remapByProp[prop.name] ?: pName
                "$pName = $valExpr"
            }
        builder.addStatement("return %T(%L)", classTypeName, ctorArgs)
        return builder.build()
    }

    private enum class IdVisitKind(val methodName: String) {
        DECLARED("forEachDeclaredId"),
        REFERENCED("forEachReferencedId"),
        COMPONENT("forEachComponentId"),
        MUTATED("forEachMutatedId"),
    }

    private fun roleMatchesKind(
        kind: IdVisitKind,
        role: String?,
        idKind: String?,
        isMutated: Boolean = false,
    ): Boolean =
        when (kind) {
            IdVisitKind.COMPONENT -> idKind == "component"
            IdVisitKind.DECLARED -> idKind != "component" && role == "idDef"
            IdVisitKind.REFERENCED -> idKind != "component" && role != "idDef"
            IdVisitKind.MUTATED -> isMutated
        }

    private fun visitScalarStmt(
        kind: IdVisitKind,
        valueExpr: String,
        role: String? = null,
    ): String =
        when (kind) {
            IdVisitKind.COMPONENT -> "action($valueExpr)"
            IdVisitKind.DECLARED -> "visitDeclaredId($valueExpr, action)"
            IdVisitKind.REFERENCED -> "visitReferencedId($valueExpr, action)"
            IdVisitKind.MUTATED ->
                if (role == "idDef") {
                    "visitDeclaredId($valueExpr, action)"
                } else {
                    "visitReferencedId($valueExpr, action)"
                }
        }

    private fun visitArrayLambda(kind: IdVisitKind, role: String? = null): String =
        when (kind) {
            IdVisitKind.COMPONENT -> "action"
            IdVisitKind.DECLARED -> "{ visitDeclaredId(it, action) }"
            IdVisitKind.REFERENCED -> "{ visitReferencedId(it, action) }"
            IdVisitKind.MUTATED ->
                if (role == "idDef") "{ visitDeclaredId(it, action) }"
                else "{ visitReferencedId(it, action) }"
        }

    private fun structHasVisitIds(
        kind: IdVisitKind,
        structDef: SchemaStruct,
        visited: Set<String> = emptySet(),
    ): Boolean {
        if (structDef.name in visited) return false
        return buildVisitIdStatements(
                kind,
                structDef.fields,
                null,
                structDef.astProperties,
                visited + structDef.name,
            )
            .isNotEmpty()
    }

    private fun findSingleDeclaredIdExpr(
        fields: List<SchemaField>,
        sparseParameters: List<SchemaSparseParam>?,
        props: List<AstProperty>,
    ): String? {
        val propsByName = props.associateBy { it.name }
        var candidateExpr: String? = null
        var count = 0

        fun isPrimaryDeclaredId(role: String?, idKind: String?): Boolean =
            roleMatchesKind(IdVisitKind.DECLARED, role, idKind) && idKind != "animation"

        for (f in fields) {
            if (f.derivedFrom != null) continue
            val bits = f.bits
            if (bits != null) {
                for (b in bits) {
                    if (b.derivedFrom != null) continue
                    if (b.role != null && isPrimaryDeclaredId(b.role, b.idKind)) {
                        if (f.unpackBits) {
                            val prop = propsByName[b.name] ?: return null
                            if (prop.isNullable) return null
                            count++
                            candidateExpr = sanitizeIdentifier(prop.name)
                        } else {
                            val containerProp = propsByName[f.name] ?: return null
                            if (containerProp.isNullable) return null
                            count++
                            candidateExpr =
                                if (b.name != f.name) {
                                    sanitizeIdentifier(b.name)
                                } else {
                                    CodegenExprUtils.extractBitExpr(
                                        sanitizeIdentifier(containerProp.name),
                                        b,
                                        ExprLang.KOTLIN,
                                    )
                                }
                        }
                    }
                }
                continue
            }
            if (f.conditionalRoles.any { isPrimaryDeclaredId(it.role, it.idKind) }) {
                return null
            }
            val prop = propsByName[f.name] ?: continue
            if (f.role != null && isPrimaryDeclaredId(f.role, f.idKind)) {
                if (f.type.endsWith("[]") || prop.isNullable) return null
                count++
                candidateExpr = sanitizeIdentifier(prop.name)
                continue
            }
            val elemType = f.type.removeSuffix("[]")
            val structDef = schema.structs[elemType]
            if (structDef != null && structHasVisitIds(IdVisitKind.DECLARED, structDef)) {
                return null
            }
        }
        for (sp in sparseParameters.orEmpty()) {
            if (sp.ignored) continue
            if (sp.role != null && isPrimaryDeclaredId(sp.role, sp.idKind)) {
                return null
            }
        }
        if (count != 1 || candidateExpr == null) return null
        return "if ($candidateExpr > 0) $candidateExpr else -1"
    }

    private fun buildVisitIdStatements(
        kind: IdVisitKind,
        fields: List<SchemaField>,
        sparseParameters: List<SchemaSparseParam>?,
        props: List<AstProperty>,
        visitedStructs: Set<String> = emptySet(),
    ): List<CodeBlock> {
        val propsByName = props.associateBy { it.name }
        val byteNames = fields.filter { it.type == "byte" }.map { it.name }.toSet()
        val shortNames = fields.filter { it.type == "short" }.map { it.name }.toSet()
        val statements = mutableListOf<CodeBlock>()

        fun translateCond(cond: String): String =
            CodegenExprUtils.translateCondition(
                expr = cond,
                lang = ExprLang.KOTLIN,
                needsKotlinIntCast = { it in shortNames },
                isKotlinUnsignedByte = { it in byteNames },
            ) {
                sanitizeIdentifier(it)
            }

        for (f in fields) {
            if (f.derivedFrom != null) continue
            val bits = f.bits
            if (bits != null && f.unpackBits) {
                for (b in bits) {
                    if (b.derivedFrom != null) continue
                    val directMatch = b.role != null && roleMatchesKind(kind, b.role, b.idKind)
                    if (!directMatch) continue
                    val prop = propsByName[b.name] ?: continue
                    val pName = sanitizeIdentifier(prop.name)
                    statements.add(CodeBlock.of("%L\n", visitScalarStmt(kind, pName)))
                }
                continue
            }

            val prop = propsByName[f.name] ?: continue
            val pName = sanitizeIdentifier(prop.name)

            if (bits != null && !f.unpackBits) {
                val matchingBits = bits.filter { b ->
                    b.derivedFrom == null &&
                        b.role != null &&
                        roleMatchesKind(kind, b.role, b.idKind)
                }
                if (matchingBits.isEmpty()) continue
                statements.add(
                    buildCodeBlock {
                        if (prop.isNullable) {
                            beginControlFlow("%L?.let { bitsVal ->", pName)
                            for (b in matchingBits) {
                                addStatement(
                                    "visitPackedBitFieldId(bitsVal, %L, %L, action)",
                                    b.lowBit,
                                    b.bitWidth,
                                )
                            }
                            endControlFlow()
                        } else {
                            for (b in matchingBits) {
                                addStatement(
                                    "visitPackedBitFieldId(%L, %L, %L, action)",
                                    pName,
                                    b.lowBit,
                                    b.bitWidth,
                                )
                            }
                        }
                    }
                )
                continue
            }

            when {
                f.encoding == "paint_bundle" -> {
                    if (kind == IdVisitKind.REFERENCED) {
                        statements.add(
                            CodeBlock.of("forEachPaintBundleWordReferencedId(%L, action)\n", pName)
                        )
                    }
                }
                f.encoding == "path_commands" -> {
                    if (kind == IdVisitKind.REFERENCED) {
                        statements.add(CodeBlock.of("visitPathDataIds(%L, action)\n", pName))
                    }
                }
                f.encoding == "rpn_integer_expression" -> {
                    check("mask" in propsByName) {
                        "Field '${f.name}' uses encoding 'rpn_integer_expression' without a " +
                            "'mask' property"
                    }
                    if (kind == IdVisitKind.REFERENCED) {
                        statements.add(
                            CodeBlock.of("visitIntExpressionValues(mask, %L, action)\n", pName)
                        )
                    }
                }
                f.encoding == "longEncodedId" -> {
                    if (
                        kind == IdVisitKind.REFERENCED ||
                            (kind == IdVisitKind.MUTATED && f.isMutated)
                    ) {
                        val helper =
                            if (f.role == "idRef") "visitLongIdRef" else "visitLongEncodedId"
                        val stmt =
                            if (prop.isNullable) "$pName?.let { $helper(it, action) }"
                            else "$helper($pName, action)"
                        statements.add(CodeBlock.of("%L\n", stmt))
                    }
                }
                f.type == "float_or_id" -> {
                    if (
                        kind == IdVisitKind.REFERENCED ||
                            (kind == IdVisitKind.MUTATED && f.isMutated)
                    ) {
                        val stmt =
                            if (prop.isNullable) {
                                "$pName?.let { visitMaybeVariableFloat(it, action) }"
                            } else {
                                "visitMaybeVariableFloat($pName, action)"
                            }
                        statements.add(CodeBlock.of("%L\n", stmt))
                    }
                }
                f.type == "float_or_id[]" -> {
                    if (
                        kind == IdVisitKind.REFERENCED ||
                            (kind == IdVisitKind.MUTATED && f.isMutated)
                    ) {
                        val stmt =
                            if (prop.isNullable) {
                                "$pName?.let { visitNanFloatArray(it, action) }"
                            } else {
                                "visitNanFloatArray($pName, action)"
                            }
                        statements.add(CodeBlock.of("%L\n", stmt))
                    }
                }
                f.conditionalRoles.isNotEmpty() ||
                    f.conditionalTypes.any { it.type == "float_or_id" } -> {
                    val matchingRoles =
                        f.conditionalRoles.filter { roleMatchesKind(kind, it.role, it.idKind) }
                    val floatConds =
                        if (kind == IdVisitKind.REFERENCED) {
                            f.conditionalTypes.filter { it.type == "float_or_id" }
                        } else {
                            emptyList()
                        }
                    if (matchingRoles.isNotEmpty() || floatConds.isNotEmpty()) {
                        statements.add(
                            buildCodeBlock {
                                if (prop.isNullable) {
                                    beginControlFlow("%L?.let { rawVal ->", pName)
                                    beginControlFlow("when")
                                    for (cr in matchingRoles) {
                                        addStatement(
                                            "%L -> %L",
                                            translateCond(cr.condition),
                                            visitScalarStmt(kind, "rawVal"),
                                        )
                                    }
                                    for (ct in floatConds) {
                                        addStatement(
                                            "%L -> visitNanFloatBits(rawVal, action)",
                                            translateCond(ct.condition),
                                        )
                                    }
                                    endControlFlow()
                                    endControlFlow()
                                } else {
                                    beginControlFlow("when")
                                    for (cr in matchingRoles) {
                                        addStatement(
                                            "%L -> %L",
                                            translateCond(cr.condition),
                                            visitScalarStmt(kind, pName),
                                        )
                                    }
                                    for (ct in floatConds) {
                                        addStatement(
                                            "%L -> visitNanFloatBits(%L, action)",
                                            translateCond(ct.condition),
                                            pName,
                                        )
                                    }
                                    endControlFlow()
                                }
                            }
                        )
                    }
                }
                f.role != null || f.type == "int_id" || f.type == "int_id[]" || f.isMutated -> {
                    if (roleMatchesKind(kind, f.role, f.idKind, f.isMutated)) {
                        if (f.type.endsWith("[]")) {
                            val lam = visitArrayLambda(kind, f.role)
                            val stmt =
                                if (prop.isNullable) "$pName?.let { visitIntArrayIds(it, $lam) }"
                                else "visitIntArrayIds($pName, $lam)"
                            statements.add(CodeBlock.of("%L\n", stmt))
                        } else {
                            val stmt =
                                if (prop.isNullable) {
                                    "$pName?.let { ${visitScalarStmt(kind, "it", f.role)} }"
                                } else {
                                    visitScalarStmt(kind, pName, f.role)
                                }
                            statements.add(CodeBlock.of("%L\n", stmt))
                        }
                    }
                }
                else -> {
                    val elemType = f.type.removeSuffix("[]")
                    val structDef = schema.structs[elemType]
                    if (structDef != null && structHasVisitIds(kind, structDef, visitedStructs)) {
                        val stmt =
                            if (f.type.endsWith("[]")) {
                                if (prop.isNullable) {
                                    "$pName?.forEach { it.${kind.methodName}(action) }"
                                } else {
                                    "$pName.forEach { it.${kind.methodName}(action) }"
                                }
                            } else {
                                if (prop.isNullable) {
                                    "$pName?.${kind.methodName}(action)"
                                } else {
                                    "$pName.${kind.methodName}(action)"
                                }
                            }
                        statements.add(CodeBlock.of("%L\n", stmt))
                    }
                }
            }
        }

        for (sp in sparseParameters.orEmpty()) {
            if (sp.ignored) continue
            val prop = propsByName[sp.name] ?: continue
            val pName = sanitizeIdentifier(prop.name)
            when {
                sp.type == "float_or_id" -> {
                    if (kind == IdVisitKind.REFERENCED) {
                        statements.add(
                            CodeBlock.of(
                                "%L?.let { visitMaybeVariableFloat(it, action) }\n",
                                pName,
                            )
                        )
                    }
                }
                sp.type == "float_or_id[]" -> {
                    if (kind == IdVisitKind.REFERENCED) {
                        statements.add(
                            CodeBlock.of("%L?.let { visitNanFloatArray(it, action) }\n", pName)
                        )
                    }
                }
                sp.role != null && sp.type == "int[]" -> {
                    if (roleMatchesKind(kind, sp.role, sp.idKind)) {
                        val lam = visitArrayLambda(kind)
                        statements.add(
                            CodeBlock.of("%L?.let { visitIntArrayIds(it, %L) }\n", pName, lam)
                        )
                    }
                }
                sp.role != null && sp.type == "int" -> {
                    if (roleMatchesKind(kind, sp.role, sp.idKind)) {
                        statements.add(
                            CodeBlock.of(
                                "%L?.let { %L }\n",
                                pName,
                                visitScalarStmt(kind, "it"),
                            )
                        )
                    }
                }
            }
        }

        return statements
    }

    private fun buildForEachIdFunSpec(
        kind: IdVisitKind,
        classTypeName: ClassName,
        fields: List<SchemaField>,
        sparseParameters: List<SchemaSparseParam>?,
        props: List<AstProperty>,
        isOverride: Boolean,
        restrictToOverride: Boolean = false,
    ): FunSpec? {
        val statements = buildVisitIdStatements(kind, fields, sparseParameters, props)
        if (statements.isEmpty()) return null

        val intConsumerType = LambdaTypeName.get(parameters = arrayOf(INT), returnType = UNIT)
        val builder =
            FunSpec.builder(kind.methodName).addParameter("action", intConsumerType).apply {
                if (isOverride) {
                    if (restrictToOverride) {
                        addAnnotation(RESTRICT_TO_ANNOTATION)
                    }
                    addModifiers(KModifier.OVERRIDE)
                } else {
                    addKdoc(
                        "%L",
                        "Visits every ${kind.name.lowercase()} ID in this " +
                            "[${classTypeName.simpleName}].",
                    )
                    addModifiers(KModifier.PUBLIC)
                }
            }
        for (stmt in statements) {
            builder.addCode(stmt)
        }
        return builder.build()
    }

    private fun buildReadFunSpec(
        classTypeName: ClassName,
        className: String,
        fields: List<SchemaField>,
        sparseParameters: List<SchemaSparseParam>?,
        props: List<AstProperty>,
        sparseCountType: String? = null,
        sparseKeyType: String? = null,
        emitDefaultSkipTaken: Boolean = false,
        visibility: KModifier = KModifier.INTERNAL,
    ): FunSpec =
        FunSpec.builder("read")
            .addKdoc("%L", "Reads a [$className] from [buffer].")
            .addModifiers(visibility)
            .addParameter("buffer", WIRE_BUFFER_CLASS)
            .addParameter(ParameterSpec.builder("apiLevel", INT).defaultValue("%L", 8).build())
            .returns(classTypeName)
            .addCode(
                buildReadBodyCode(
                    classTypeName = classTypeName,
                    className = className,
                    fields = fields,
                    sparseParameters = sparseParameters,
                    props = props,
                    sparseCountType = sparseCountType,
                    sparseKeyType = sparseKeyType,
                    emitDefaultSkipTaken = emitDefaultSkipTaken,
                )
            )
            .build()

    private fun buildReadBodyCode(
        classTypeName: ClassName,
        className: String,
        fields: List<SchemaField>,
        sparseParameters: List<SchemaSparseParam>?,
        props: List<AstProperty>,
        sparseCountType: String? = null,
        sparseKeyType: String? = null,
        emitDefaultSkipTaken: Boolean = false,
        conditionalSkip: SchemaConditionalSkip? = null,
    ): CodeBlock = buildCodeBlock {
        if (emitDefaultSkipTaken) {
            addStatement("val skipTaken = true")
        }

        val byteNames = fields.filter { it.type == "byte" }.map { it.name }.toSet()
        val shortNames = fields.filter { it.type == "short" }.map { it.name }.toSet()

        for (f in fields) {
            if (conditionalSkip != null && f.name == conditionalSkip.payloadField) {
                val condVar = sanitizeIdentifier(conditionalSkip.conditionField)
                val valVar = sanitizeIdentifier(conditionalSkip.valueField)
                addStatement(
                    "val skipTaken = shouldSkip(%L, %L, playerApiLevel, playerProfiles)",
                    condVar,
                    valVar,
                )
            }

            val bits = f.bits
            if (bits != null && f.unpackBits) {
                val rawVar = "raw_${f.name}"
                addStatement("val %L = buffer.readInt()", rawVar)
                if (f.mustBeZeroBits != null) {
                    val badBits =
                        CodegenExprUtils.nonZeroBitsCheckExpr(
                            rawVar,
                            f.mustBeZeroBits,
                            ExprLang.KOTLIN,
                        )
                    beginControlFlow("require(!%L)", badBits)
                    addStatement(
                        "%L",
                        "\"Non-zero reserved bits (${f.mustBeZeroBits}) in $className.${f.name}: \$$rawVar\"",
                    )
                    endControlFlow()
                }
                for (b in bits) {
                    val bName = sanitizeIdentifier(b.name)
                    val extract = CodegenExprUtils.extractBitExpr(rawVar, b, ExprLang.KOTLIN)
                    addStatement("val %L = %L", bName, extract)
                    if (b.strictEnum && !b.enumValues.isNullOrEmpty()) {
                        addStrictBitEnumCheck(this, className, b, bName)
                    }
                }
                continue
            }

            val fName = sanitizeIdentifier(f.name)
            val isNullable =
                f.derivedFrom == null &&
                    f.presentIf != null &&
                    !f.type.endsWith("[]") &&
                    f.defaultValue == null
            val fallback = mapToKotlinDefault(f.type, isNullable, f.defaultValue)

            if (f.presentIf != null) {
                val cond =
                    CodegenExprUtils.translateCondition(
                        f.presentIf,
                        ExprLang.KOTLIN,
                        needsKotlinIntCast = { it in shortNames },
                        isKotlinUnsignedByte = { it in byteNames },
                    ) {
                        sanitizeIdentifier(it)
                    }
                beginControlFlow("val %L = if (%L)", fName, cond)
                if (f.type.endsWith("[]")) {
                    addArrayReadLines(this, f)
                } else {
                    val readExpr = mapToKotlinFieldScalarReadExpr(f)
                    if (hasScalarReadValidations(f)) {
                        addStatement("val parsed = %L", readExpr)
                        addScalarReadValidations(this, className, f, "parsed")
                        addStatement("parsed")
                    } else {
                        addStatement("%L", readExpr)
                    }
                }
                nextControlFlow("else")
                addStatement("%L", fallback)
                endControlFlow()
            } else if (f.addedVersion != null) {
                val readExpr = mapToKotlinFieldScalarReadExpr(f)
                beginControlFlow(
                    "val %L = if (apiLevel >= %L && buffer.available())",
                    fName,
                    f.addedVersion,
                )
                if (hasScalarReadValidations(f)) {
                    addStatement("val parsed = %L", readExpr)
                    addScalarReadValidations(this, className, f, "parsed")
                    addStatement("parsed")
                } else {
                    addStatement("%L", readExpr)
                }
                nextControlFlow("else")
                addStatement("%L", fallback)
                endControlFlow()
            } else if (f.type.endsWith("[]")) {
                beginControlFlow("val %L = run", fName)
                addArrayReadLines(this, f)
                endControlFlow()
            } else {
                val readExpr = mapToKotlinFieldScalarReadExpr(f)
                addStatement("val %L = %L", fName, readExpr)
                addScalarReadValidations(this, className, f, fName)
            }
        }

        val usesSharedSparse =
            sparseParameters != null &&
                (sparseCountType == null || sparseCountType == "ushort") &&
                (sparseKeyType == null || sparseKeyType == "ubyte") &&
                sharedSparseParams.isNotEmpty() &&
                sharedSparseParams.all { s ->
                    sparseParameters.any {
                        it.id == s.id &&
                            it.name == s.name &&
                            it.type == s.type &&
                            (it.lengthType ?: "ushort") == (s.lengthType ?: "ushort")
                    }
                }

        if (sparseParameters != null && usesSharedSparse) {
            val uniqueSparse = sparseParameters.filter { it.id !in sharedSparseIds }
            for (sp in uniqueSparse) {
                addStatement(
                    "var %N: %T = null",
                    cleanIdentifier(sp.name),
                    mapToKotlinTypeName(sp.type, isNullable = true),
                )
            }
            addStatement("val sharedSparse = SharedSparseParams()")
            addStatement("val sparseCount = buffer.readShort() and 0xFFFF")
            beginControlFlow("require(sparseCount <= buffer.remaining() / 2)")
            addStatement(
                "%L",
                "\"Sparse count \$sparseCount exceeds buffer (\${buffer.remaining()})\"",
            )
            endControlFlow()
            beginControlFlow("repeat(sparseCount)")
            addStatement("val paramId = buffer.readByte() and 0xFF")
            beginControlFlow("if (!sharedSparse.read(paramId, buffer))")
            if (uniqueSparse.isEmpty()) {
                addStatement(
                    "throw %T(%L)",
                    IllegalArgumentException::class,
                    "\"Unknown sparse parameter ID: \$paramId\"",
                )
            } else {
                beginControlFlow("when (paramId)")
                for (sp in uniqueSparse) {
                    addSparseWhenBranch(this, sp)
                }
                addStatement(
                    "else -> throw %T(%L)",
                    IllegalArgumentException::class,
                    "\"Unknown sparse parameter ID: \$paramId\"",
                )
                endControlFlow()
            }
            endControlFlow()
            endControlFlow()

            val nonSharedNames = sharedSparseParams.map { sanitizeIdentifier(it.name) }.toSet()
            val nonSharedProps = props.filter { sanitizeIdentifier(it.name) !in nonSharedNames }
            val argsStr =
                nonSharedProps.joinToString(", ") {
                    val pName = sanitizeIdentifier(it.name)
                    "$pName = $pName"
                }
            addStatement("return sharedSparse.to%L(%L)", className, argsStr)
            return@buildCodeBlock
        }

        if (sparseParameters != null) {
            for (sp in sparseParameters) {
                addStatement(
                    "var %N: %T = null",
                    cleanIdentifier(sp.name),
                    mapToKotlinTypeName(sp.type, isNullable = true),
                )
            }
            val effectiveCountType = sparseCountType ?: "ushort"
            val effectiveKeyType = sparseKeyType ?: "ubyte"
            when (effectiveCountType) {
                "int" -> {
                    addStatement("val sparseCount = buffer.readInt()")
                    addStatement(
                        "require(sparseCount >= 0) { %L }",
                        "\"Negative sparse count: \$sparseCount\"",
                    )
                }
                "short" -> {
                    addStatement("val sparseCount = buffer.readShort().toShort().toInt()")
                    addStatement(
                        "require(sparseCount >= 0) { %L }",
                        "\"Negative sparse count: \$sparseCount\"",
                    )
                }
                "byte" -> {
                    addStatement("val sparseCount = buffer.readByte().toByte().toInt()")
                    addStatement(
                        "require(sparseCount >= 0) { %L }",
                        "\"Negative sparse count: \$sparseCount\"",
                    )
                }
                "ubyte" -> addStatement("val sparseCount = buffer.readByte() and 0xFF")
                else -> addStatement("val sparseCount = buffer.readShort() and 0xFFFF")
            }
            val minEntryBytes =
                when (effectiveKeyType) {
                    "int" -> 5
                    "short",
                    "ushort" -> 3
                    else -> 2
                }
            beginControlFlow("require(sparseCount <= buffer.remaining() / %L)", minEntryBytes)
            addStatement(
                "%L",
                "\"Sparse count \$sparseCount exceeds buffer (\${buffer.remaining()})\"",
            )
            endControlFlow()
            beginControlFlow("repeat(sparseCount)")
            val keyReadExpr =
                when (effectiveKeyType) {
                    "int" -> "buffer.readInt()"
                    "ushort" -> "buffer.readShort() and 0xFFFF"
                    "short" -> "buffer.readShort().toShort().toInt()"
                    "byte" -> "buffer.readByte().toByte().toInt()"
                    else -> "buffer.readByte() and 0xFF"
                }
            beginControlFlow("when (val paramId = %L)", keyReadExpr)
            for (sp in sparseParameters) {
                addSparseWhenBranch(this, sp)
            }
            addStatement(
                "else -> throw %T(%L)",
                IllegalArgumentException::class,
                "\"Unknown sparse parameter ID: \$paramId\"",
            )
            endControlFlow()
            endControlFlow()
        }

        val ctorArgs =
            props.joinToString(", ") {
                val pName = sanitizeIdentifier(it.name)
                "$pName = $pName"
            }
        addStatement("return %T(%L)", classTypeName, ctorArgs)
    }

    private fun hasScalarReadValidations(f: SchemaField): Boolean {
        if (f.minValue != null) return true
        if (f.mustBeZeroBits != null) return true
        if (f.strictEnum && !f.enumValues.isNullOrEmpty()) return true
        val bits = f.bits
        return bits != null &&
            !f.unpackBits &&
            bits.any { it.strictEnum && !it.enumValues.isNullOrEmpty() }
    }

    private fun addScalarReadValidations(
        code: CodeBlock.Builder,
        className: String,
        f: SchemaField,
        varName: String,
    ) {
        val intExpr =
            when (f.type) {
                "byte" -> "($varName.toInt() and 0xFF)"
                "short" -> "$varName.toInt()"
                else -> varName
            }
        if (f.minValue != null) {
            code.beginControlFlow("require(%L >= %L)", intExpr, f.minValue)
            code.addStatement(
                "%L",
                "\"Invalid $className.${f.name} (\$$varName) < ${f.minValue}\"",
            )
            code.endControlFlow()
        }
        if (f.mustBeZeroBits != null) {
            val badBits =
                CodegenExprUtils.nonZeroBitsCheckExpr(
                    intExpr,
                    f.mustBeZeroBits,
                    ExprLang.KOTLIN,
                )
            code.beginControlFlow("require(!%L)", badBits)
            code.addStatement(
                "%L",
                "\"Non-zero reserved bits (${f.mustBeZeroBits}) in $className.${f.name}: \$$varName\"",
            )
            code.endControlFlow()
        }
        if (f.strictEnum && !f.enumValues.isNullOrEmpty()) {
            addStrictEnumCheck(code, className, f, varName)
        }
        val bits = f.bits
        if (bits != null && !f.unpackBits) {
            for (b in bits) {
                if (b.strictEnum && !b.enumValues.isNullOrEmpty()) {
                    val bVar = "bit_${cleanIdentifier(b.name)}"
                    val extract = CodegenExprUtils.extractBitExpr(intExpr, b, ExprLang.KOTLIN)
                    code.addStatement("val %L = %L", bVar, extract)
                    addStrictBitEnumCheck(code, className, b, bVar)
                }
            }
        }
    }

    private fun addSparseWhenBranch(code: CodeBlock.Builder, sp: SchemaSparseParam) {
        val spName = sanitizeIdentifier(sp.name)
        if (sp.type.endsWith("[]")) {
            code.beginControlFlow("%L ->", sp.id)
            val syntheticField =
                SchemaField(
                    name = sp.name,
                    type = sp.type,
                    description = sp.description,
                    enumValues = null,
                    lengthType = sp.lengthType ?: "ushort",
                )
            code.beginControlFlow("%L = run", spName)
            addArrayReadLines(code, syntheticField)
            code.endControlFlow()
            code.endControlFlow()
        } else {
            val readExpr = mapToKotlinScalarReadExpr(sp.type)
            code.addStatement("%L -> %L = %L", sp.id, spName, readExpr)
        }
    }

    private fun buildSharedSparseTypeSpec(): TypeSpec {
        val builder = TypeSpec.classBuilder("SharedSparseParams").addModifiers(KModifier.PRIVATE)
        for (sp in sharedSparseParams) {
            builder.addProperty(
                PropertySpec.builder(
                        cleanIdentifier(sp.name),
                        mapToKotlinTypeName(sp.type, isNullable = true),
                    )
                    .mutable(true)
                    .initializer("null")
                    .build()
            )
        }

        val readFun =
            FunSpec.builder("read")
                .addParameter("paramId", INT)
                .addParameter("buffer", WIRE_BUFFER_CLASS)
                .returns(BOOLEAN)
                .addCode(
                    buildCodeBlock {
                        beginControlFlow("when (paramId)")
                        for (sp in sharedSparseParams) {
                            addSparseWhenBranch(this, sp)
                        }
                        addStatement("else -> return false")
                        endControlFlow()
                        addStatement("return true")
                    }
                )
                .build()
        builder.addFunction(readFun)

        val sharedNames = sharedSparseParams.map { sanitizeIdentifier(it.name) }.toSet()
        for (op in schema.operations) {
            val spList = op.sparseParameters ?: continue
            val matchesAll =
                (op.sparseCountType == null || op.sparseCountType == "ushort") &&
                    (op.sparseKeyType == null || op.sparseKeyType == "ubyte") &&
                    sharedSparseParams.all { s ->
                        spList.any {
                            it.id == s.id &&
                                it.name == s.name &&
                                it.type == s.type &&
                                (it.lengthType ?: "ushort") == (s.lengthType ?: "ushort")
                        }
                    }
            if (!matchesAll) continue

            val className = "${op.name}Node"
            val classTypeName = ClassName(DOCUMENT_PACKAGE, className)
            val props = op.astProperties
            val nonSharedProps = props.filter { sanitizeIdentifier(it.name) !in sharedNames }

            val toNodeFun =
                FunSpec.builder("to$className")
                    .returns(classTypeName)
                    .apply {
                        for (p in nonSharedProps) {
                            addParameter(
                                cleanIdentifier(p.name),
                                mapToKotlinTypeName(p.type, p.isNullable),
                            )
                        }
                        val ctorArgs =
                            props.joinToString(", ") {
                                val pName = sanitizeIdentifier(it.name)
                                "$pName = $pName"
                            }
                        addStatement("return %T(%L)", classTypeName, ctorArgs)
                    }
                    .build()
            builder.addFunction(toNodeFun)
        }

        return builder.build()
    }

    private fun addStrictEnumCheck(
        code: CodeBlock.Builder,
        className: String,
        f: SchemaField,
        varName: String,
    ) {
        val enumValues = f.enumValues ?: return
        val checkExpr =
            when (f.type) {
                "byte" -> "($varName.toInt() and 0xFF)"
                "short" -> "$varName.toInt()"
                else -> varName
            }
        addStrictIntEnumCheck(code, className, f.name, enumValues, checkExpr, varName)
    }

    private fun addStrictBitEnumCheck(
        code: CodeBlock.Builder,
        className: String,
        b: SchemaBitField,
        varName: String,
    ) {
        val enumValues = b.enumValues ?: return
        addStrictIntEnumCheck(code, className, b.name, enumValues, varName, varName)
    }

    private fun addStrictIntEnumCheck(
        code: CodeBlock.Builder,
        className: String,
        propName: String,
        enumValues: Map<String, Int>,
        checkExpr: String,
        varName: String,
    ) {
        val sortedValues = enumValues.values.distinct().sorted()
        code.beginControlFlow("when (%L)", checkExpr)
        code.addStatement("%L -> Unit", sortedValues.joinToString(", "))
        code.addStatement(
            "else -> throw %T(%L)",
            IllegalArgumentException::class,
            "\"Invalid $className.$propName: \$$varName\"",
        )
        code.endControlFlow()
    }

    private fun addArrayReadLines(code: CodeBlock.Builder, f: SchemaField) {
        val lenExpr =
            if (f.countFrom != null) {
                sanitizeIdentifier(f.countFrom)
            } else {
                when (f.effectiveLengthType) {
                    "int" -> "buffer.readInt()"
                    "ushort" -> "buffer.readShort() and 0xFFFF"
                    "ubyte" -> "buffer.readByte() and 0xFF"
                    "byte" -> "buffer.readByte().toByte().toInt()"
                    else -> "buffer.readShort().toShort().toInt()"
                }
            }
        val elemType = f.type.removeSuffix("[]")
        val elemMinBytes = CodegenExprUtils.minWireElementBytes(elemType, schema)
        val remainingCap =
            if (elemMinBytes > 1) "buffer.remaining() / $elemMinBytes" else "buffer.remaining()"

        code.addStatement("val count = %L", lenExpr)
        code.addStatement("require(count >= 0) { %L }", "\"Negative array length: \$count\"")
        if (f.minLength != null && f.minLength > 0) {
            code.addStatement(
                "require(count >= %L) { %L }",
                f.minLength,
                "\"Array length \$count below minimum (${f.minLength})\"",
            )
        }
        if (f.maxLength != null) {
            code.addStatement(
                "require(count <= %L) { %L }",
                f.maxLength,
                "\"Array length \$count exceeds maximum (${f.maxLength})\"",
            )
        }
        code.beginControlFlow("require(count <= %L)", remainingCap)
        code.addStatement(
            "%L",
            "\"Array length \$count exceeds buffer (\${buffer.remaining()})\"",
        )
        code.endControlFlow()

        val elemCreation =
            when (f.type) {
                "int[]" -> "IntArray(count) { buffer.readInt() }"
                "short[]" -> "ShortArray(count) { buffer.readShort().toShort() }"
                "float[]",
                "float_or_id[]" -> "FloatArray(count) { Float.fromBits(buffer.readInt()) }"
                else -> "List(count) { $elemType.read(buffer, apiLevel) }"
            }
        code.addStatement("%L", elemCreation)
    }

    private fun buildFloatArrayRawEqualsFunSpec(): FunSpec =
        FunSpec.builder("floatArrayRawEquals")
            .addModifiers(KModifier.PRIVATE)
            .addParameter("a", FLOAT_ARRAY.copy(nullable = true))
            .addParameter("b", FLOAT_ARRAY.copy(nullable = true))
            .returns(BOOLEAN)
            .addStatement("if (a === b) return true")
            .addStatement("if (a == null || b == null || a.size != b.size) return false")
            .beginControlFlow("for (i in a.indices)")
            .addStatement("if (a[i].toRawBits() != b[i].toRawBits()) return false")
            .endControlFlow()
            .addStatement("return true")
            .build()

    private fun buildFloatArrayRawHashCodeFunSpec(): FunSpec =
        FunSpec.builder("floatArrayRawHashCode")
            .addModifiers(KModifier.PRIVATE)
            .addParameter("a", FLOAT_ARRAY.copy(nullable = true))
            .returns(INT)
            .addStatement("if (a == null) return 0")
            .addStatement("var result = 1")
            .beginControlFlow("for (element in a)")
            .addStatement("result = 31 * result + element.toRawBits()")
            .endControlFlow()
            .addStatement("return result")
            .build()

    private fun buildToByteArrayFunSpec(): FunSpec =
        FunSpec.builder("toByteArray")
            .addKdoc(
                "%L",
                "Serializes this [RemoteDocument] into a newly allocated byte array.\n\n" +
                    "@param targetApiLevel wire protocol API level to serialize for " +
                    "(defaults to 8)\n" +
                    "@param compress if `true`, DEFLATE-compresses the operation payload " +
                    "with header property [DocumentHeader.COMPRESS]\n" +
                    "@throws IllegalArgumentException if [compress] is `true` and either " +
                    "[targetApiLevel] or [DocumentHeader.apiLevel] is below 8",
            )
            .addAnnotation(JvmOverloads::class)
            .addModifiers(KModifier.PUBLIC)
            .receiver(REMOTE_DOCUMENT_CLASS)
            .addParameter(
                ParameterSpec.builder("targetApiLevel", INT)
                    .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                    .build()
            )
            .addParameter(ParameterSpec.builder("compress", BOOLEAN).defaultValue("false").build())
            .returns(BYTE_ARRAY)
            .addStatement("val buffer = %T()", WIRE_BUFFER_CLASS)
            .addStatement("writeTo(buffer, targetApiLevel, compress)")
            .addStatement("return buffer.cloneBytes()")
            .build()

    private fun buildWriteToBufferFunSpec(): FunSpec =
        FunSpec.builder("writeTo")
            .addKdoc("%L", "Serializes this [RemoteDocument] into an existing [buffer].")
            .addModifiers(KModifier.INTERNAL)
            .receiver(REMOTE_DOCUMENT_CLASS)
            .addParameter("buffer", WIRE_BUFFER_CLASS)
            .addParameter(
                ParameterSpec.builder("targetApiLevel", INT)
                    .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                    .build()
            )
            .addParameter(ParameterSpec.builder("compress", BOOLEAN).defaultValue("false").build())
            .beginControlFlow("if (compress)")
            .beginControlFlow("require(targetApiLevel >= 8 && header.apiLevel >= 8)")
            .addStatement(
                "%L",
                "\"Compression requires API level 8+ \" +\n" +
                    "\"(targetApiLevel=\$targetApiLevel, header.apiLevel=\${header.apiLevel})\"",
            )
            .endControlFlow()
            .addStatement("val compressedProps = LinkedHashMap(header.properties)")
            .addStatement(
                "compressedProps[%T.COMPRESS] = %T.COMPRESSION_DEFLATE",
                DOCUMENT_HEADER_CLASS,
                DOCUMENT_HEADER_CLASS,
            )
            .addStatement("val compressedHeader = header.copy(properties = compressedProps)")
            .addStatement("compressedHeader.write(buffer, targetApiLevel)")
            .addStatement("val nodesBuffer = %T()", WIRE_BUFFER_CLASS)
            .beginControlFlow("for (node in nodes)")
            .addStatement("node.write(nodesBuffer, targetApiLevel)")
            .endControlFlow()
            .addStatement("val uncompressedBytes = nodesBuffer.cloneBytes()")
            .addComment("Reserved opcode 0x77 marks the start of the compressed stream")
            .addComment("(see Header.COMPRESSED_STREAM_MARKER).")
            .addStatement("buffer.writeByte(0x77)")
            .addStatement("val deflater = %T()", Deflater::class)
            .beginControlFlow("try")
            .addStatement("deflater.setInput(uncompressedBytes)")
            .addStatement("deflater.finish()")
            .addStatement("val chunk = ByteArray(8192)")
            .beginControlFlow("while (!deflater.finished())")
            .addStatement("val count = deflater.deflate(chunk)")
            .beginControlFlow("if (count > 0)")
            .addStatement("val slice = if (count == chunk.size) chunk else chunk.copyOf(count)")
            .addStatement("buffer.write(slice)")
            .endControlFlow()
            .endControlFlow()
            .nextControlFlow("finally")
            .addStatement("deflater.end()")
            .endControlFlow()
            .nextControlFlow("else")
            .addStatement(
                "val uncompressedHeader = if (%T.COMPRESS in header.properties) " +
                    "header.copy(properties = header.properties - %T.COMPRESS) else header",
                DOCUMENT_HEADER_CLASS,
                DOCUMENT_HEADER_CLASS,
            )
            .addStatement("uncompressedHeader.write(buffer, targetApiLevel)")
            .beginControlFlow("for (node in nodes)")
            .addStatement("node.write(buffer, targetApiLevel)")
            .endControlFlow()
            .endControlFlow()
            .build()

    private fun buildMeasureByteSizeFunSpec(): FunSpec =
        FunSpec.builder("measureByteSize")
            .addKdoc(
                "%L",
                "Computes the serialized wire byte size of this [RemoteDocument] for\n" +
                    "[targetApiLevel] without allocating a backing output array.\n\n" +
                    "@param targetApiLevel wire protocol API level to measure for " +
                    "(defaults to 8)\n" +
                    "@param compress if `true`, measures the DEFLATE-compressed wire size\n" +
                    "@return total serialized wire size in bytes\n" +
                    "@throws IllegalArgumentException if [compress] is `true` and either " +
                    "[targetApiLevel] or [DocumentHeader.apiLevel] is below 8",
            )
            .addAnnotation(RESTRICT_TO_ANNOTATION)
            .addAnnotation(JvmOverloads::class)
            .addModifiers(KModifier.PUBLIC)
            .receiver(REMOTE_DOCUMENT_CLASS)
            .addParameter(
                ParameterSpec.builder("targetApiLevel", INT)
                    .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                    .build()
            )
            .addParameter(ParameterSpec.builder("compress", BOOLEAN).defaultValue("false").build())
            .returns(INT)
            .addStatement("val buffer = %T.counting()", WIRE_BUFFER_CLASS)
            .addStatement("writeTo(buffer, targetApiLevel, compress)")
            .addStatement("return buffer.size()")
            .build()

    private fun buildDocumentNodeWriteFunSpec(): FunSpec =
        FunSpec.builder("write")
            .addKdoc("%L", "Serializes a [DocumentNode] into [buffer].")
            .addModifiers(KModifier.INTERNAL)
            .receiver(DOCUMENT_NODE_CLASS)
            .addParameter("buffer", WIRE_BUFFER_CLASS)
            .addParameter(
                ParameterSpec.builder("targetApiLevel", INT)
                    .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                    .build()
            )
            .beginControlFlow("when (this)")
            .addStatement("is %T -> this.write(buffer, targetApiLevel)", OPERATION_NODE_CLASS)
            .addStatement(
                "else -> error(%L)",
                "\"Unsupported DocumentNode: \${this::class.java.name}\"",
            )
            .endControlFlow()
            .build()

    private fun buildOperationNodeWriteFunSpec(): FunSpec =
        FunSpec.builder("write")
            .addKdoc("%L", "Serializes an [OperationNode] into [buffer].")
            .addModifiers(KModifier.INTERNAL)
            .receiver(OPERATION_NODE_CLASS)
            .addParameter("buffer", WIRE_BUFFER_CLASS)
            .addParameter(
                ParameterSpec.builder("targetApiLevel", INT)
                    .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                    .build()
            )
            .apply {
                beginControlFlow("when (this)")
                for (op in schema.operations) {
                    addStatement(
                        "is %T -> this.write(buffer, targetApiLevel)",
                        ClassName(DOCUMENT_PACKAGE, "${op.name}Node"),
                    )
                }
                beginControlFlow("is %T ->", EXTENSION_OPERATION_NODE_CLASS)
                addStatement(
                    "require(%T.isValidExtendedOpcode(opcode)) { %L }",
                    REMOTE_EXTENSION_REGISTRY_CLASS,
                    "\"Invalid extension opcode: 0x\${opcode.toUInt().toString(16)}\"",
                )
                addStatement("%T.writeOpcode(buffer, opcode)", REMOTE_EXTENSION_REGISTRY_CLASS)
                addStatement("writePayload(buffer, targetApiLevel)")
                endControlFlow()
                addStatement(
                    "else -> error(%L)",
                    "\"Unsupported OperationNode: \${this::class.java.name}\"",
                )
                endControlFlow()
            }
            .build()

    private fun buildRemoteDocumentSerializerSpec(): TypeSpec =
        TypeSpec.objectBuilder("RemoteDocumentSerializer")
            .addKdoc("%L", "Serializes RemoteCompose documents and nodes into binary wire format.")
            .addModifiers(KModifier.INTERNAL)
            .addFunction(
                FunSpec.builder("write")
                    .addKdoc("%L", "Serializes [document] into a newly allocated byte array.")
                    .addAnnotation(JvmStatic::class)
                    .addAnnotation(JvmOverloads::class)
                    .addModifiers(KModifier.PUBLIC)
                    .addParameter("document", REMOTE_DOCUMENT_CLASS)
                    .addParameter(
                        ParameterSpec.builder("targetApiLevel", INT)
                            .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                            .build()
                    )
                    .addParameter(
                        ParameterSpec.builder("compress", BOOLEAN).defaultValue("false").build()
                    )
                    .returns(BYTE_ARRAY)
                    .addStatement("return document.toByteArray(targetApiLevel, compress)")
                    .build()
            )
            .addFunction(
                FunSpec.builder("write")
                    .addKdoc("%L", "Serializes [document] into [buffer].")
                    .addModifiers(KModifier.INTERNAL)
                    .addParameter("document", REMOTE_DOCUMENT_CLASS)
                    .addParameter("buffer", WIRE_BUFFER_CLASS)
                    .addParameter(
                        ParameterSpec.builder("targetApiLevel", INT)
                            .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                            .build()
                    )
                    .addParameter(
                        ParameterSpec.builder("compress", BOOLEAN).defaultValue("false").build()
                    )
                    .addStatement("document.writeTo(buffer, targetApiLevel, compress)")
                    .build()
            )
            .addFunction(
                FunSpec.builder("write")
                    .addKdoc("%L", "Serializes [node] into [buffer].")
                    .addModifiers(KModifier.INTERNAL)
                    .addParameter("node", DOCUMENT_NODE_CLASS)
                    .addParameter("buffer", WIRE_BUFFER_CLASS)
                    .addParameter(
                        ParameterSpec.builder("targetApiLevel", INT)
                            .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                            .build()
                    )
                    .addStatement("node.write(buffer, targetApiLevel)")
                    .build()
            )
            .build()

    private fun buildStructWriterFunSpec(structDef: SchemaStruct): FunSpec {
        val className = structDef.name
        val classTypeName = ClassName(DOCUMENT_PACKAGE, className)
        return FunSpec.builder("write")
            .addKdoc("%L", "Serializes this [$className] into [buffer].")
            .addModifiers(KModifier.INTERNAL)
            .receiver(classTypeName)
            .addParameter("buffer", WIRE_BUFFER_CLASS)
            .addParameter(
                ParameterSpec.builder("targetApiLevel", INT)
                    .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                    .build()
            )
            .addCode(buildWriteFieldsCode(structDef.fields, null, structDef.astProperties))
            .build()
    }

    private fun buildOperationWriterFunSpec(op: SchemaOperation): FunSpec {
        val className = "${op.name}Node"
        val classTypeName = ClassName(DOCUMENT_PACKAGE, className)
        val props = op.astProperties
        val callArgs = buildList {
            add("buffer")
            add("targetApiLevel")
            for (p in props) {
                add(sanitizeIdentifier(p.name))
            }
        }
        return FunSpec.builder("write")
            .addKdoc("%L", "Serializes this [$className] into [buffer].")
            .addModifiers(KModifier.INTERNAL)
            .receiver(classTypeName)
            .addParameter("buffer", WIRE_BUFFER_CLASS)
            .addParameter(
                ParameterSpec.builder("targetApiLevel", INT)
                    .defaultValue("%L", "DEFAULT_DOCUMENT_API_LEVEL")
                    .build()
            )
            .addStatement("write%LOperation(%L)", op.name, callArgs.joinToString(", "))
            .build()
    }

    private fun buildWriteOperationHelperFunSpec(op: SchemaOperation): FunSpec {
        val className = "${op.name}Node"
        val classTypeName = ClassName(DOCUMENT_PACKAGE, className)
        val props = op.astProperties
        val builder =
            FunSpec.builder("write${op.name}Operation").addModifiers(KModifier.INTERNAL).apply {
                if (props.any { it.type == "byte" || it.type == "short" }) {
                    addAnnotation(NO_BYTE_OR_SHORT_ANNOTATION)
                }
                addParameter("buffer", WIRE_BUFFER_CLASS)
                addParameter("targetApiLevel", INT)
                for (p in props) {
                    addParameter(
                        cleanIdentifier(p.name),
                        mapToKotlinTypeName(p.type, p.isNullable),
                    )
                }
            }
        builder.addStatement("buffer.start(%T.OPCODE)", classTypeName)
        builder.addCode(
            buildWriteFieldsCode(
                op.fields,
                op.sparseParameters,
                props,
                op.sparseCountType,
                op.sparseKeyType,
                op.conditionalSkip,
            )
        )
        return builder.build()
    }

    private fun buildWriteFieldsCode(
        fields: List<SchemaField>,
        sparseParameters: List<SchemaSparseParam>?,
        props: List<AstProperty>,
        sparseCountType: String? = null,
        sparseKeyType: String? = null,
        conditionalSkip: SchemaConditionalSkip? = null,
    ): CodeBlock = buildCodeBlock {
        val propByName = props.associateBy { it.name }
        val byteNames = fields.filter { it.type == "byte" }.map { it.name }.toSet()
        val shortNames = fields.filter { it.type == "short" }.map { it.name }.toSet()

        val omitZeroFields =
            fields.filter { it.omitIf != null && it.type == "float_or_id" }.map { it.name }.toSet()

        for (rawName in omitZeroFields) {
            val pName = sanitizeIdentifier(rawName)
            val effName = "effective_${cleanIdentifier(rawName)}"
            beginControlFlow(
                "val %L = if (%L != null && !%L.isVariable && %L.floatValue == 0f)",
                effName,
                pName,
                pName,
                pName,
            )
            addStatement("null")
            nextControlFlow("else")
            addStatement("%L", pName)
            endControlFlow()
        }

        fun effectiveVar(rawName: String): String =
            if (rawName in omitZeroFields) {
                "effective_${cleanIdentifier(rawName)}"
            } else {
                sanitizeIdentifier(rawName)
            }

        for (f in fields) {
            val bits = f.bits
            if (bits != null && f.unpackBits) {
                val terms = mutableListOf<Pair<String, SchemaBitField>>()
                for (b in bits) {
                    val bName = sanitizeIdentifier(b.name)
                    if (b.derivedFrom != null) {
                        val expr =
                            derivedExprToKotlin(
                                DerivedExpr.parse(b.derivedFrom),
                                propByName,
                                ::effectiveVar,
                            )
                        addStatement("val %L = %L", bName, expr)
                        terms.add(bName to b)
                    } else {
                        terms.add(bName to b)
                    }
                }
                val packed = CodegenExprUtils.packBitsExpr(terms, ExprLang.KOTLIN)
                addStatement("buffer.writeInt(%L)", packed)
                continue
            }

            if (f.derivedFrom != null) {
                val fName = sanitizeIdentifier(f.name)
                val derivedVal =
                    derivedExprToKotlin(
                        DerivedExpr.parse(f.derivedFrom),
                        propByName,
                        ::effectiveVar,
                    )
                if (f.presentIf != null) {
                    val cond =
                        CodegenExprUtils.translateCondition(
                            f.presentIf,
                            ExprLang.KOTLIN,
                            needsKotlinIntCast = { it in shortNames },
                            isKotlinUnsignedByte = { it in byteNames },
                        ) {
                            sanitizeIdentifier(it)
                        }
                    beginControlFlow("if (%L)", cond)
                    addStatement("%L", mapToKotlinScalarWriteExpr(f.type, derivedVal))
                    endControlFlow()
                } else {
                    addStatement("val %L = %L", fName, derivedVal)
                    addStatement("%L", mapToKotlinScalarWriteExpr(f.type, fName))
                }
                continue
            }

            val fName = effectiveVar(f.name)
            val prop = propByName[f.name]
            val isNullable = prop?.isNullable == true

            if (conditionalSkip != null && f.name == conditionalSkip.lengthField) {
                val payloadVar = effectiveVar(conditionalSkip.payloadField)
                addStatement("buffer.writeInt(%L?.size ?: %L)", payloadVar, fName)
                continue
            }
            if (conditionalSkip != null && f.name == conditionalSkip.payloadField) {
                val localVal = "local_${cleanIdentifier(f.name)}"
                addStatement("val %L = %L", localVal, fName)
                beginControlFlow("if (%L != null)", localVal)
                addStatement("buffer.write(%L)", localVal)
                endControlFlow()
                continue
            }

            if (f.presentIf != null) {
                val cond =
                    CodegenExprUtils.translateCondition(
                        f.presentIf,
                        ExprLang.KOTLIN,
                        needsKotlinIntCast = { it in shortNames },
                        isKotlinUnsignedByte = { it in byteNames },
                    ) {
                        sanitizeIdentifier(it)
                    }
                beginControlFlow("if (%L)", cond)
                if (isNullable) {
                    val localVal = "local_${cleanIdentifier(f.name)}"
                    addStatement(
                        "val %L = requireNotNull(%L) { %S }",
                        localVal,
                        fName,
                        "Missing required field ${f.name}",
                    )
                    addFieldWriteBody(this, f, localVal)
                } else {
                    addFieldWriteBody(this, f, fName)
                }
                endControlFlow()
            } else if (f.addedVersion != null) {
                beginControlFlow("if (targetApiLevel >= %L)", f.addedVersion)
                addFieldWriteBody(this, f, fName)
                endControlFlow()
            } else {
                addFieldWriteBody(this, f, fName)
            }
        }

        if (sparseParameters != null) {
            addStatement("var sparseCount = 0")
            for (sp in sparseParameters) {
                val spName = sanitizeIdentifier(sp.name)
                addStatement("if (%L != null) sparseCount++", spName)
            }
            when (sparseCountType ?: "ushort") {
                "int" -> addStatement("buffer.writeInt(sparseCount)")
                "ubyte",
                "byte" -> addStatement("buffer.writeByte(sparseCount)")
                else -> addStatement("buffer.writeShort(sparseCount)")
            }
            val effectiveKeyType = sparseKeyType ?: "ubyte"
            for (sp in sparseParameters) {
                val spName = sanitizeIdentifier(sp.name)
                val localVar = "sp_${cleanIdentifier(sp.name)}"
                addStatement("val %L = %L", localVar, spName)
                beginControlFlow("if (%L != null)", localVar)
                when (effectiveKeyType) {
                    "int" -> addStatement("buffer.writeInt(%L)", sp.id)
                    "ushort",
                    "short" -> addStatement("buffer.writeShort(%L)", sp.id)
                    else -> addStatement("buffer.writeByte(%L)", sp.id)
                }
                val syntheticField =
                    SchemaField(
                        name = sp.name,
                        type = sp.type,
                        description = sp.description,
                        enumValues = null,
                        lengthType = sp.lengthType ?: "ushort",
                    )
                addFieldWriteBody(this, syntheticField, localVar)
                endControlFlow()
            }
        }
    }

    private fun addFieldWriteBody(code: CodeBlock.Builder, f: SchemaField, varExpr: String) {
        if (f.type.endsWith("[]")) {
            if (f.countFrom == null) {
                when (f.effectiveLengthType) {
                    "int" -> code.addStatement("buffer.writeInt(%L.size)", varExpr)
                    "ubyte",
                    "byte" -> code.addStatement("buffer.writeByte(%L.size)", varExpr)
                    else -> code.addStatement("buffer.writeShort(%L.size)", varExpr)
                }
            }
            code.beginControlFlow("for (item in %L)", varExpr)
            when (f.type) {
                "int[]" -> code.addStatement("buffer.writeInt(item)")
                "short[]" -> code.addStatement("buffer.writeShort(item.toInt())")
                "float[]",
                "float_or_id[]" -> code.addStatement("buffer.writeInt(item.toRawBits())")
                else -> code.addStatement("item.write(buffer, targetApiLevel)")
            }
            code.endControlFlow()
        } else if (f.type == "bytes" && f.countFrom != null) {
            code.addStatement("buffer.write(%L)", varExpr)
        } else {
            code.addStatement("%L", mapToKotlinScalarWriteExpr(f.type, varExpr))
        }
    }

    private fun mapToKotlinFieldScalarReadExpr(f: SchemaField): String {
        if (f.type == "bytes" && f.countFrom != null) {
            return "buffer.readBytes(${sanitizeIdentifier(f.countFrom)})"
        }
        return mapToKotlinScalarReadExpr(f.type, f.maxLength)
    }

    private fun derivedExprToKotlin(
        expr: DerivedExpr,
        propByName: Map<String, AstProperty>,
        resolveTarget: (String) -> String = { sanitizeIdentifier(it) },
    ): String {
        val target = resolveTarget(expr.targetName)
        return when (expr) {
            is DerivedExpr.LengthOf -> "$target.size"
            is DerivedExpr.PresentOf -> "if ($target != null) 1 else 0"
            is DerivedExpr.NonEmptyOf -> {
                val prop = propByName[expr.targetName]
                if (prop?.type?.startsWith("List<") == true || prop?.type?.endsWith("[]") == true) {
                    "if ($target.isNotEmpty()) 1 else 0"
                } else {
                    "if ($target.isNotEmpty()) 1 else 0"
                }
            }
        }
    }

    private fun equalsCheckExpr(prop: AstProperty, lhs: String, rhs: String): String =
        when (prop.type) {
            "bytes",
            "int[]",
            "short[]" -> "$lhs.contentEquals($rhs)"
            "float[]",
            "float_or_id[]" -> "floatArrayRawEquals($lhs, $rhs)"
            "float" ->
                if (prop.isNullable) "$lhs?.toRawBits() == $rhs?.toRawBits()"
                else "$lhs.toRawBits() == $rhs.toRawBits()"
            else -> "$lhs == $rhs"
        }

    private fun hashArgExpr(prop: AstProperty, name: String): String =
        when (prop.type) {
            "bytes",
            "int[]",
            "short[]" -> "$name.contentHashCode()"
            "float[]",
            "float_or_id[]" -> "floatArrayRawHashCode($name)"
            else -> name
        }

    private fun buildTypeKDoc(
        description: String,
        props: List<AstProperty>,
        enumByProp: Map<String, Map<String, Int>?>,
        isStruct: Boolean,
    ): String {
        val cleanDesc =
            if (isStruct) {
                val d = description.trim().replace(WHITESPACE_REGEX, " ")
                if (d.isEmpty()) {
                    "Wire payload element."
                } else {
                    val cap = d.replaceFirstChar { it.uppercaseChar() }
                    if (cap.endsWith('.')) cap else "$cap."
                }
            } else {
                cleanOperationDescription(description).replace(WHITESPACE_REGEX, " ")
            }

        val kdoc = buildString {
            append("Represents an element of the RemoteCompose binary format.\n")
            if (cleanDesc.isNotEmpty()) {
                append("\n")
                append(cleanDesc).append("\n")
            }
            if (props.isNotEmpty()) {
                append("\n")
                for (p in props) {
                    val paramName = sanitizeIdentifier(p.name)
                    val paramDesc =
                        p.description.trim().replace(WHITESPACE_REGEX, " ").let {
                            if (it.isEmpty()) {
                                paramName
                            } else {
                                it.replaceFirstChar { ch -> ch.lowercaseChar() }.trimEnd('.')
                            }
                        }
                    val enumVals = enumByProp[p.name]
                    val enumSuffix =
                        if (!enumVals.isNullOrEmpty()) {
                            val opts =
                                enumVals.entries.joinToString(", ") { "${it.key}=${it.value}" }
                            " (values: $opts)"
                        } else {
                            ""
                        }
                    append("@param $paramName $paramDesc$enumSuffix\n")
                }
            }
        }
        return CodegenExprUtils.escapeBlockComment(kdoc)
    }

    private fun cleanOperationDescription(description: String): String {
        var d = description.trim()
        if (d.isEmpty()) return "Operation AST node."

        val fillerPrefixes =
            listOf(
                "This operation represents a ",
                "This operation represents an ",
                "This operation represents ",
                "This operation contains a ",
                "This operation contains an ",
                "This operation contains ",
                "This operation runs ",
                "This operation will ",
                "This operation ",
                "This modifier will do a ",
                "This modifier will ",
                "A modifier that triggers ",
                "A modifier that ",
                "A class that ",
                "Used to ",
                "Allows the developer to ",
                "Is responsible for ",
            )
        for (filler in fillerPrefixes) {
            if (d.startsWith(filler, ignoreCase = true)) {
                d = d.substring(filler.length).trim()
                break
            }
        }

        when {
            d.startsWith("Padding modifier", ignoreCase = true) ->
                d = "Applies padding to a component."
            d.startsWith("Fixed width modifier", ignoreCase = true) ->
                d = "Sets a fixed width for a component."
            d.startsWith("Fixed height modifier", ignoreCase = true) ->
                d = "Sets a fixed height for a component."
            d.startsWith("Background color modifier", ignoreCase = true) ->
                d = "Applies a background color to a component."
            d.startsWith("Ripple modifier", ignoreCase = true) ->
                d = "Applies a ripple animation modifier on touch."
            d.startsWith("MultiClick modifier", ignoreCase = true) ->
                d = "Dispatches action operations on click."
            d.startsWith("Start of a layout component definition", ignoreCase = true) ->
                d = "Marks the start of a layout component definition."
            d.startsWith("Container end", ignoreCase = true) ->
                d = "Marks the end of a container layout."
            d.startsWith("Canvas implementation", ignoreCase = true) ->
                d = "Lays out a canvas component encapsulating drawing operations."
            d.startsWith("Text layout implementation", ignoreCase = true) ->
                d = "Lays out a text component."
            d.startsWith("Image layout implementation", ignoreCase = true) ->
                d = "Lays out an image component."
            d.startsWith("Root element for a document", ignoreCase = true) ->
                d = "Root layout component for a document."
            d.startsWith("FitBox layout implementation", ignoreCase = true) ->
                d = "Lays out components displaying the first child that fits."
            d.startsWith("Generate an haptic feedback", ignoreCase = true) ||
                d.startsWith("Generate a haptic feedback", ignoreCase = true) ->
                d = "Generates haptic feedback."
            d.startsWith("Draw an arcwhich will be scaled", ignoreCase = true) ||
                d.startsWith("Draw the specified arcwhich", ignoreCase = true) ->
                d = "Draws an arc scaled to fit inside the specified oval."
            d.startsWith("Core document metadata", ignoreCase = true) ->
                d = "Defines document metadata, dimensions, and capability profiles."
            d.startsWith("Multiply the local frame of a 2D mesh", ignoreCase = true) ->
                d = "Multiplies a 2D mesh local frame into canvas matrix for deformation."
            d.startsWith("Active color theme", ignoreCase = true) ->
                d = "Defines the active color theme."
            d.startsWith("Current matrix with the specified skew", ignoreCase = true) ->
                d = "Applies skew to the canvas matrix."
            d.startsWith("A collection of canvas operations", ignoreCase = true) ->
                d = "Encapsulates a collection of canvas drawing operations."
            d.startsWith("A list of IDs", ignoreCase = true) ->
                d = "Defines an indexed list of IDs."
            d.startsWith("A list of floats", ignoreCase = true) ->
                d = "Defines an indexed list of floats."
            d.startsWith("A long and its associated id", ignoreCase = true) ->
                d = "Defines a constant 64-bit integer variable."
            d.startsWith("A constant matrix and its associated id", ignoreCase = true) ->
                d = "Defines a constant transformation matrix."
            d.startsWith("A matrix defined by an expression", ignoreCase = true) ->
                d = "Defines a matrix using dynamic expressions."
            d.startsWith("A dynamic list of floats", ignoreCase = true) ->
                d = "Defines a dynamic list of float values."
            d.startsWith("Flow layout implementation", ignoreCase = true) ->
                d =
                    "Lays out components horizontally, wrapping to next line when space is exhausted."
            d.startsWith("Text style implementation", ignoreCase = true) ->
                d = "Defines styling attributes for text components."
            d.startsWith("Core text layout implementation", ignoreCase = true) ->
                d = "Lays out a core text component with styling."
            d.startsWith("Add additional priority", ignoreCase = true) ->
                d = "Sets layout priority for collapsible layout children."
            d.startsWith("Add additional constraints to the dimensions", ignoreCase = true) ->
                d = "Adds dimension constraints to a component."
            d.startsWith("Add additional constraints to the width", ignoreCase = true) ->
                d = "Adds width constraints to a component."
            d.startsWith("Add additional constraints to the height", ignoreCase = true) ->
                d = "Adds height constraints to a component."
            d.startsWith("Content description of root", ignoreCase = true) ->
                d = "Defines accessibility content description for the root document."
            d.startsWith("Embed a remark or comment", ignoreCase = true) ->
                d = "Embeds a remark or comment string in the document."
        }

        val verbMap =
            listOf(
                "Draw " to "Draws ",
                "Define " to "Defines ",
                "Scale " to "Scales ",
                "Clip " to "Clips ",
                "Multiply " to "Multiplies ",
                "Merge " to "Merges ",
                "Embed " to "Embeds ",
                "Apply " to "Applies ",
                "Preconcat " to "Preconcatenates ",
                "Save " to "Saves ",
                "Restore " to "Restores ",
                "Convert " to "Converts ",
                "Look up " to "Looks up ",
                "Measure " to "Measures ",
                "Create " to "Creates ",
                "Update " to "Updates ",
                "Extract " to "Extracts ",
                "Set " to "Sets ",
                "Start " to "Starts ",
                "Interpolate " to "Interpolates ",
                "Append " to "Appends ",
                "Combine " to "Combines ",
                "Generate " to "Generates ",
                "Print " to "Prints ",
                "Transform " to "Transforms ",
                "Compute " to "Computes ",
                "Add " to "Adds ",
                "Shift " to "Shifts ",
                "Execute " to "Executes ",
                "Encode " to "Encodes ",
                "Expose " to "Exposes ",
                "Get " to "Gets ",
                "Evaluate " to "Evaluates ",
                "Wake up " to "Wakes up ",
                "Compare " to "Compares ",
                "Mark " to "Marks ",
                "Dispatches " to "Dispatches ",
                "Triggers " to "Triggers ",
                "Animates " to "Animates ",
                "Runs " to "Runs ",
                "Run " to "Runs ",
                "Align " to "Aligns ",
            )
        for ((vFrom, vTo) in verbMap) {
            if (d.startsWith(vFrom, ignoreCase = true)) {
                d = vTo + d.substring(vFrom.length)
                break
            }
        }

        val capitalized = d.replaceFirstChar { it.uppercaseChar() }
        return if (capitalized.endsWith('.')) capitalized else "$capitalized."
    }

    internal companion object {
        const val DOCUMENT_PACKAGE: String = "androidx.compose.remote.document"

        val DOCUMENT_NODE_CLASS: ClassName = ClassName(DOCUMENT_PACKAGE, "DocumentNode")
        val OPERATION_NODE_CLASS: ClassName = ClassName(DOCUMENT_PACKAGE, "OperationNode")
        val COMPONENT_NODE_CLASS: ClassName = ClassName(DOCUMENT_PACKAGE, "ComponentNode")
        val EXTENSION_OPERATION_NODE_CLASS: ClassName =
            ClassName(DOCUMENT_PACKAGE, "ExtensionOperationNode")
        val REMOTE_EXTENSION_REGISTRY_CLASS: ClassName =
            ClassName(DOCUMENT_PACKAGE, "RemoteExtensionRegistry")

        /**
         * Operations that open a layout or leaf UI component and implement `ComponentNode`.
         *
         * `operations.json` has no flag for this: `LayoutContent` and `CanvasContent` also declare
         * a component ID and open a container, but they are content scopes inside a component
         * rather than components themselves.
         */
        val COMPONENT_OPERATION_NAMES: Set<String> =
            setOf(
                "RootLayout",
                "BoxLayout",
                "FitBoxLayout",
                "RowLayout",
                "ColumnLayout",
                "CollapsibleRow",
                "CollapsibleColumn",
                "FlowLayout",
                "CanvasLayout",
                "StateLayout",
                "Custom",
                "CoreText",
                "TextLayout",
                "ImageLayout",
                "TextInputLayout",
                "RcDocLayout",
                "ComponentStart",
            )
        val OPERATION_CATEGORY_CLASS: ClassName = ClassName(DOCUMENT_PACKAGE, "OperationCategory")
        val WIRE_BUFFER_CLASS: ClassName = ClassName(DOCUMENT_PACKAGE, "WireBuffer")

        private val OPERATION_CATEGORY_ENUM_NAMES =
            listOf(
                "DOCUMENT_PROTOCOL",
                "DATA",
                "CANVAS",
                "MODIFIER",
                "LAYOUT",
                "LOGIC_AND_EXPRESSIONS",
                "ACTIONS_AND_EVENTS",
                "MATRIX",
                "PAINT_AND_STYLES",
                "TEXT",
                "ANIMATION_AND_PARTICLES",
                "ACCESSIBILITY",
                "OTHER",
            )

        fun mapOperationCategory(schemaCategory: String): String =
            when (schemaCategory) {
                "Document Protocol Operations",
                "Protocol Operations" -> "DOCUMENT_PROTOCOL"
                "Data Operations" -> "DATA"
                "Canvas Operations" -> "CANVAS"
                "Modifier Operations" -> "MODIFIER"
                "Layout Operations",
                "Layout Managers" -> "LAYOUT"
                "Logic & Expressions Operations" -> "LOGIC_AND_EXPRESSIONS"
                "Actions & Events Operations" -> "ACTIONS_AND_EVENTS"
                "Matrix Operations" -> "MATRIX"
                "Paint & Styles Operations" -> "PAINT_AND_STYLES"
                "Text Operations" -> "TEXT"
                "Animation & Particles Operations" -> "ANIMATION_AND_PARTICLES"
                "Accessibility Operations" -> "ACCESSIBILITY"
                else -> "OTHER"
            }

        val REMOTE_DOCUMENT_CLASS: ClassName = ClassName(DOCUMENT_PACKAGE, "RemoteDocument")
        val DOCUMENT_HEADER_CLASS: ClassName = ClassName(DOCUMENT_PACKAGE, "DocumentHeader")
        val MAYBE_VARIABLE_FLOAT_CLASS: ClassName =
            ClassName(DOCUMENT_PACKAGE, "MaybeVariableFloat")

        val RESTRICT_TO_ANNOTATION: AnnotationSpec =
            AnnotationSpec.builder(RestrictTo::class)
                .addMember("%T.Scope.LIBRARY_GROUP", RestrictTo::class)
                .build()

        val RESTRICT_TO_GET_ANNOTATION: AnnotationSpec =
            AnnotationSpec.builder(RestrictTo::class)
                .useSiteTarget(AnnotationSpec.UseSiteTarget.GET)
                .addMember("%T.Scope.LIBRARY_GROUP", RestrictTo::class)
                .build()

        val NO_BYTE_OR_SHORT_ANNOTATION: AnnotationSpec =
            AnnotationSpec.builder(Suppress::class).addMember("%S", "NoByteOrShort").build()

        private val WHITESPACE_REGEX = Regex("\\s+")

        private val ARRAY_TO_STRING_TYPES =
            setOf("bytes", "int[]", "short[]", "float[]", "float_or_id[]")

        private val KOTLIN_KEYWORDS =
            setOf(
                "in",
                "is",
                "as",
                "fun",
                "val",
                "var",
                "class",
                "object",
                "interface",
                "package",
                "super",
                "this",
                "throw",
                "try",
                "catch",
                "finally",
                "null",
                "true",
                "false",
                "for",
                "while",
                "do",
                "when",
                "if",
                "else",
                "return",
                "break",
                "continue",
                "typeof",
            )

        fun newFileBuilder(
            fileName: String,
            packageName: String = DOCUMENT_PACKAGE,
        ): FileSpec.Builder =
            FileSpec.builder(packageName, fileName)
                .indent("    ")
                .addKotlinDefaultImports(includeJvm = true, includeJs = false)
                .addDefaultPackageImport("kotlin.jvm")

        fun renderFile(fileSpec: FileSpec, extraBody: String = ""): String {
            val body =
                fileSpec
                    .toString()
                    .replace("import androidx.`annotation`.", "import androidx.annotation.") +
                    if (extraBody.isEmpty()) "" else "\n$extraBody\n"
            val fullSource =
                GeneratedSourceFormat.APACHE_2_HEADER +
                    "\n// Generated by RemoteCompose Schema Codegen. DO NOT EDIT.\n\n" +
                    body
            return GeneratedSourceFormat.formatKotlin(fullSource)
        }

        fun cleanIdentifier(name: String): String = CodegenExprUtils.cleanSchemaIdentifier(name)

        fun sanitizeIdentifier(name: String): String {
            val clean = CodegenExprUtils.cleanSchemaIdentifier(name)
            return if (clean in KOTLIN_KEYWORDS) "`$clean`" else clean
        }

        fun mapToKotlinTypeName(
            type: String,
            isNullable: Boolean = false,
            structPackage: String = DOCUMENT_PACKAGE,
            localStructNames: Set<String>? = null,
        ): TypeName {
            val base: TypeName =
                when (type) {
                    "int",
                    "int_id",
                    "color" -> INT
                    "short" -> SHORT
                    "byte" -> BYTE
                    "long" -> LONG
                    "float" -> FLOAT
                    "float_or_id" -> MAYBE_VARIABLE_FLOAT_CLASS
                    "boolean" -> BOOLEAN
                    "string" -> STRING
                    "bytes" -> BYTE_ARRAY
                    "int[]" -> INT_ARRAY
                    "short[]" -> SHORT_ARRAY
                    "float[]",
                    "float_or_id[]" -> FLOAT_ARRAY
                    else -> {
                        val raw = type.removeSuffix("[]")
                        val pkg =
                            if (localStructNames == null || raw in localStructNames) structPackage
                            else DOCUMENT_PACKAGE
                        val cls = ClassName(pkg, raw)
                        if (type.endsWith("[]")) LIST.parameterizedBy(cls) else cls
                    }
                }
            return if (isNullable) base.copy(nullable = true) else base
        }

        fun mapToKotlinType(type: String, isNullable: Boolean = false): String {
            val base =
                when (type) {
                    "int",
                    "int_id",
                    "color" -> "Int"
                    "short" -> "Short"
                    "byte" -> "Byte"
                    "long" -> "Long"
                    "float" -> "Float"
                    "float_or_id" -> "MaybeVariableFloat"
                    "boolean" -> "Boolean"
                    "string" -> "String"
                    "bytes" -> "ByteArray"
                    "int[]" -> "IntArray"
                    "short[]" -> "ShortArray"
                    "float[]",
                    "float_or_id[]" -> "FloatArray"
                    else ->
                        if (type.endsWith("[]")) {
                            "List<${type.removeSuffix("[]")}>"
                        } else {
                            type
                        }
                }
            return if (isNullable) "$base?" else base
        }

        fun mapToKotlinDefault(
            type: String,
            isNullable: Boolean = false,
            defaultValue: String? = null,
        ): String {
            if (isNullable) return "null"
            if (defaultValue != null) {
                val dv = defaultValue.trim()
                return when (type) {
                    "float_or_id" -> {
                        val lit = if (dv.endsWith("f") || dv.endsWith("F")) dv else "${dv}f"
                        "MaybeVariableFloat.literal($lit)"
                    }
                    "float" -> if (dv.endsWith("f") || dv.endsWith("F")) dv else "${dv}f"
                    "long" -> if (dv.endsWith("L")) dv else "${dv}L"
                    "string" -> CodeBlock.of("%S", dv).toString()
                    else -> dv
                }
            }
            return when (type) {
                "int",
                "int_id",
                "color" -> "0"
                "short" -> "0"
                "byte" -> "0"
                "long" -> "0L"
                "float" -> "0f"
                "float_or_id" -> "MaybeVariableFloat.literal(0f)"
                "boolean" -> "false"
                "string" -> "\"\""
                "bytes" -> "byteArrayOf()"
                "int[]" -> "intArrayOf()"
                "short[]" -> "shortArrayOf()"
                "float[]",
                "float_or_id[]" -> "floatArrayOf()"
                else ->
                    if (type.endsWith("[]")) {
                        "emptyList()"
                    } else {
                        "$type()"
                    }
            }
        }

        fun mapToKotlinScalarReadExpr(type: String, maxLength: Int? = null): String =
            when (type) {
                "int",
                "int_id",
                "color" -> "buffer.readInt()"
                "short" -> "buffer.readShort().toShort()"
                "byte" -> "buffer.readByte().toByte()"
                "long" -> "buffer.readLong()"
                "float" -> "buffer.readFloat()"
                "float_or_id" -> "MaybeVariableFloat.fromRawBits(buffer.readInt())"
                "boolean" -> "buffer.readBoolean()"
                "string" ->
                    if (maxLength != null) "buffer.readUTF8($maxLength)" else "buffer.readUTF8()"
                "bytes" ->
                    if (maxLength != null) "buffer.readBuffer($maxLength)"
                    else "buffer.readBuffer()"
                else -> "$type.read(buffer, apiLevel)"
            }

        fun mapToKotlinScalarWriteExpr(type: String, varName: String): String =
            when (type) {
                "int",
                "int_id",
                "color" -> "buffer.writeInt($varName)"
                "short" -> "buffer.writeShort($varName.toInt())"
                "byte" -> "buffer.writeByte($varName.toInt())"
                "long" -> "buffer.writeLong($varName)"
                "float" -> "buffer.writeFloat($varName)"
                "float_or_id" -> "buffer.writeInt($varName.rawBits)"
                "boolean" -> "buffer.writeBoolean($varName)"
                "string" -> "buffer.writeUTF8($varName)"
                "bytes" -> "buffer.writeBuffer($varName)"
                else -> "$varName.write(buffer, targetApiLevel)"
            }

        private val EXTENSION_CONTRACT_SOURCE: String =
            """
            /** Represents a vendor-defined [OperationNode] with an extended opcode. */
            public interface ExtensionOperationNode : OperationNode {
                public val vendorId: Int get() = opcode ushr 16
                public val localId: Int get() = opcode and 0xFFFF
                public val extensionNamespace: String

                /**
                 * Writes the operation payload after the opcode into [buffer] at
                 * [targetApiLevel].
                 */
                public fun writePayload(buffer: WireBuffer, targetApiLevel: Int = 8)
            }

            /** Registers decoders and metadata for a single vendor extension module. */
            public interface RemoteExtensionModule {
                public val vendorId: Int
                public val namespace: String
                public val version: Int
                public val supportedOpcodes: Set<Int>

                /** Decodes [opcode] from [buffer] at [apiLevel], or returns null if unhandled. */
                public fun readOperation(
                    opcode: Int,
                    buffer: WireBuffer,
                    apiLevel: Int,
                ): ExtensionOperationNode?
            }

            /** Dispatches extended wire opcodes to registered [RemoteExtensionModule] instances. */
            public class RemoteExtensionRegistry
            private constructor(private val modules: Map<Int, RemoteExtensionModule>) {
                /**
                 * Decodes [opcode] from [buffer] at [apiLevel] using the matching vendor module.
                 */
                public fun readOperation(
                    opcode: Int,
                    buffer: WireBuffer,
                    apiLevel: Int = 8,
                ): ExtensionOperationNode? =
                    modules[opcode ushr 16]?.readOperation(opcode, buffer, apiLevel)

                /** Builds an immutable [RemoteExtensionRegistry]. */
                public class Builder {
                    private val modules = LinkedHashMap<Int, RemoteExtensionModule>()

                    /** Registers [module] under its vendor ID and returns this builder. */
                    public fun register(module: RemoteExtensionModule): Builder {
                        require(module.vendorId in 1..0x7FFE) {
                            "vendorId out of range (1..0x7FFE): ${'$'}{module.vendorId}"
                        }
                        require(module.vendorId !in modules) {
                            "Duplicate vendorId: 0x${'$'}{module.vendorId.toString(16)}"
                        }
                        for (op in module.supportedOpcodes)
                            require((op ushr 16) == module.vendorId && (op and 0xFFFF) != 0) {
                                "Opcode 0x${'$'}{op.toUInt().toString(16)} does not match " +
                                    "vendorId 0x${'$'}{module.vendorId.toString(16)}"
                            }
                        modules[module.vendorId] = module
                        return this
                    }

                    /** Returns a [RemoteExtensionRegistry] containing all registered modules. */
                    public fun build(): RemoteExtensionRegistry =
                        if (modules.isEmpty()) EMPTY
                        else RemoteExtensionRegistry(LinkedHashMap(modules))
                }

                public companion object {
                    /** Holds an empty registry with no registered extension modules. */
                    public val EMPTY: RemoteExtensionRegistry = RemoteExtensionRegistry(emptyMap())

                    /** Creates a registry containing [modules]. */
                    public fun of(vararg modules: RemoteExtensionModule): RemoteExtensionRegistry =
                        if (modules.isEmpty()) EMPTY
                        else Builder().apply { modules.forEach(::register) }.build()

                    /** Returns whether [opcode] is a valid canonical extended opcode. */
                    public fun isValidExtendedOpcode(opcode: Int): Boolean =
                        opcode >= 256 &&
                            opcode < 0x7FFF0000 &&
                            ((opcode ushr 16) == 0 || (opcode and 0xFFFF) != 0)

                    /** Reads a single-byte or escaped 32-bit opcode from [buffer]. */
                    public fun readOpcode(buffer: WireBuffer): Int {
                        require(buffer.remaining() >= 1) { "Truncated opcode" }
                        val first = buffer.readByte() and 0xFF
                        if (first != 0xFF) return first
                        require(buffer.remaining() >= 4) { "Truncated extended opcode" }
                        return buffer.readInt().also {
                            require(isValidExtendedOpcode(it)) {
                                "Invalid extended opcode: 0x${'$'}{it.toUInt().toString(16)}"
                            }
                        }
                    }

                    /** Writes a single-byte or escaped 32-bit [opcode] into [buffer]. */
                    public fun writeOpcode(buffer: WireBuffer, opcode: Int) {
                        if (opcode in 0..254) buffer.writeByte(opcode)
                        else {
                            require(isValidExtendedOpcode(opcode)) {
                                "Invalid extended opcode: 0x${'$'}{opcode.toUInt().toString(16)}"
                            }
                            buffer.writeByte(0xFF)
                            buffer.writeInt(opcode)
                        }
                    }
                }
            }
            """
                .trimIndent()
    }
}
