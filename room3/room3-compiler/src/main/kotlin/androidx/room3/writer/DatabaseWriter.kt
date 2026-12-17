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

package androidx.room3.writer

import androidx.room3.compiler.codegen.CodeLanguage
import androidx.room3.compiler.codegen.KFunSpec
import androidx.room3.compiler.codegen.VisibilityModifier
import androidx.room3.compiler.codegen.XClassName
import androidx.room3.compiler.codegen.XCodeBlock
import androidx.room3.compiler.codegen.XCodeBlock.Builder.Companion.applyTo
import androidx.room3.compiler.codegen.XFunSpec
import androidx.room3.compiler.codegen.XFunSpec.Builder.Companion.applyTo
import androidx.room3.compiler.codegen.XName
import androidx.room3.compiler.codegen.XPropertySpec
import androidx.room3.compiler.codegen.XPropertySpec.Builder.Companion.applyTo
import androidx.room3.compiler.codegen.XTypeName
import androidx.room3.compiler.codegen.XTypeSpec
import androidx.room3.compiler.codegen.XTypeSpec.Builder.Companion.applyTo
import androidx.room3.compiler.codegen.buildCodeBlock
import androidx.room3.compiler.codegen.compat.XConverters.applyToJavaPoet
import androidx.room3.compiler.codegen.compat.XConverters.applyToKotlinPoet
import androidx.room3.compiler.processing.PropertySpecHelper
import androidx.room3.ext.CommonTypeNames
import androidx.room3.ext.KotlinCollectionMemberNames
import androidx.room3.ext.KotlinTypeNames
import androidx.room3.ext.RoomMemberNames
import androidx.room3.ext.RoomTypeNames
import androidx.room3.ext.decapitalize
import androidx.room3.ext.stripNonJava
import androidx.room3.solver.CodeGenScope
import androidx.room3.vo.Dao
import androidx.room3.vo.DaoFunction
import androidx.room3.vo.Database
import java.util.Locale
import javax.lang.model.element.Modifier

/** Writes implementation of classes that were annotated with @Database. */
class DatabaseWriter(val database: Database, writerContext: WriterContext) :
    TypeWriter(writerContext) {
    private val className = database.implTypeName
    override val packageName = className.packageName

    override fun createTypeSpecBuilder(): XTypeSpec.Builder {
        return XTypeSpec.classBuilder(className).apply {
            addOriginatingElement(database.element)
            superclass(database.typeName)
            setVisibility(VisibilityModifier.INTERNAL)
            addFunction(createOpenDelegate())
            addFunction(createCreateInvalidationTracker())
            addFunction(createClearAllTables())
            addFunction(createCreateTypeConvertersMap())
            addFunction(createCreateDaoReturnTypeConvertersMap())
            addFunction(createCreateAutoMigrationSpecsSet())
            addFunction(createGetAutoMigrations())
            addDaoImpls(this)
        }
    }

    private fun createCreateTypeConvertersMap(): XFunSpec =
        createRequiredConvertersMap(
            javaMethodName = "getRequiredColumnTypeConverters",
            kotlinMethodName = "getRequiredColumnTypeConverterClasses",
            tmpVarName = "_columnTypeConvertersMap",
            daoFunctionGetName = DaoWriter.GET_LIST_OF_COLUMN_TYPE_CONVERTERS_FUNCTION,
            getKnownConverters = { it.requiredColumnTypeConverters },
        )

    private fun createCreateDaoReturnTypeConvertersMap(): XFunSpec =
        createRequiredConvertersMap(
            javaMethodName = "getRequiredDaoReturnTypeConverters",
            kotlinMethodName = "getRequiredDaoReturnTypeConverterClasses",
            tmpVarName = "_daoReturnTypeConvertersMap",
            daoFunctionGetName = DaoWriter.GET_LIST_OF_DAO_RETURN_TYPE_CONVERTERS_FUNCTION,
            getKnownConverters = { it.requiredDaoReturnTypeConverters },
        )

    private fun createRequiredConvertersMap(
        javaMethodName: String,
        kotlinMethodName: String,
        tmpVarName: String,
        daoFunctionGetName: String,
        getKnownConverters: (Dao) -> Set<XClassName>?,
    ): XFunSpec {
        val scope = CodeGenScope(this)
        val typeConvertersVar = scope.getTmpVar(tmpVarName)
        val classOfAnyTypeName = CommonTypeNames.KOTLIN_CLASS.parametrizedBy(XTypeName.ANY_WILDCARD)
        val typeConvertersTypeName =
            CommonTypeNames.MUTABLE_MAP.parametrizedBy(
                classOfAnyTypeName,
                CommonTypeNames.LIST.parametrizedBy(classOfAnyTypeName),
            )
        val allKnown = database.daoFunctions.all { getKnownConverters(it.dao) != null }
        val nonEmptyKnown =
            if (allKnown) {
                database.daoFunctions.mapNotNull { daoFn ->
                    val converters = checkNotNull(getKnownConverters(daoFn.dao))
                    if (converters.isNotEmpty()) daoFn to converters else null
                }
            } else {
                null
            }
        val body =
            if (nonEmptyKnown != null && nonEmptyKnown.isEmpty()) {
                XCodeBlock.builder()
                    .addStatement("return %M()", KotlinCollectionMemberNames.EMPTY_MAP)
                    .build()
            } else {
                XCodeBlock.builder()
                    .addLocalVal(
                        typeConvertersVar,
                        typeConvertersTypeName,
                        "%M()",
                        KotlinCollectionMemberNames.MUTABLE_MAP_OF,
                    )
                    .apply {
                        if (nonEmptyKnown != null) {
                            nonEmptyKnown.forEach { (daoFn, converters) ->
                                val placeholders = converters.joinToString(", ") { "%L" }
                                val converterLiterals = converters.map {
                                    XCodeBlock.ofKotlinClassLiteral(it)
                                }
                                addStatement(
                                    "%L.put(%L, %M($placeholders))",
                                    typeConvertersVar,
                                    XCodeBlock.ofKotlinClassLiteral(daoFn.dao.typeName),
                                    KotlinCollectionMemberNames.LIST_OF,
                                    *converterLiterals.toTypedArray(),
                                )
                            }
                        } else {
                            database.daoFunctions.forEach {
                                addStatement(
                                    "%L.put(%L, %T.%L())",
                                    typeConvertersVar,
                                    XCodeBlock.ofKotlinClassLiteral(it.dao.typeName),
                                    it.dao.implTypeName,
                                    daoFunctionGetName,
                                )
                            }
                        }
                    }
                    .addStatement("return %L", typeConvertersVar)
                    .build()
            }
        return XFunSpec.builder(
                name = XName.of(java = javaMethodName, kotlin = kotlinMethodName),
                visibility = VisibilityModifier.PROTECTED,
                isOverride = true,
            )
            .returns(
                CommonTypeNames.MAP.parametrizedBy(
                    classOfAnyTypeName,
                    CommonTypeNames.LIST.parametrizedBy(classOfAnyTypeName),
                )
            )
            .addCode(body)
            .build()
    }

    private fun createCreateAutoMigrationSpecsSet(): XFunSpec {
        val scope = CodeGenScope(this)
        fun classOfAutoMigrationSpecTypeName(language: CodeLanguage) =
            CommonTypeNames.KOTLIN_CLASS.parametrizedBy(
                XTypeName.getProducerExtendsName(RoomTypeNames.AUTO_MIGRATION_SPEC)
            )
        val providedAutoMigrations = database.autoMigrations.filter { it.isSpecProvided }
        val autoMigrationSpecsVar = scope.getTmpVar("_autoMigrationSpecsSet")
        val body = buildCodeBlock { language ->
            if (providedAutoMigrations.isEmpty()) {
                addStatement("return %M()", KotlinCollectionMemberNames.EMPTY_SET)
            } else {
                val classOfAutoMigrationSpecTypeName = classOfAutoMigrationSpecTypeName(language)
                val autoMigrationSpecsTypeName =
                    CommonTypeNames.MUTABLE_SET.parametrizedBy(classOfAutoMigrationSpecTypeName)
                addLocalVal(
                    autoMigrationSpecsVar,
                    autoMigrationSpecsTypeName,
                    "%M()",
                    KotlinCollectionMemberNames.MUTABLE_SET_OF,
                )
                providedAutoMigrations.forEach { autoMigration ->
                    val specClassName = checkNotNull(autoMigration.specClassName)
                    addStatement(
                        "%L.add(%L)",
                        autoMigrationSpecsVar,
                        XCodeBlock.ofKotlinClassLiteral(specClassName),
                    )
                }
                addStatement("return %L", autoMigrationSpecsVar)
            }
        }
        return XFunSpec.builder(
                name =
                    XName.of(
                        java = "getRequiredAutoMigrationSpecs",
                        kotlin = "getRequiredAutoMigrationSpecClasses",
                    ),
                visibility = VisibilityModifier.PUBLIC,
                isOverride = true,
            )
            .applyTo { language ->
                returns(
                    CommonTypeNames.SET.parametrizedBy(classOfAutoMigrationSpecTypeName(language))
                )
                addCode(body)
            }
            .build()
    }

    private fun createClearAllTables(): XFunSpec {
        return XFunSpec.builder(
                name = "clearAllTables",
                visibility = VisibilityModifier.PUBLIC,
                isOverride = true,
                isSuspend = true,
            )
            .apply {
                val tableNames =
                    database.entities.sortedWith(EntityDeleteComparator()).joinToString(", ") {
                        "\"${it.tableName}\""
                    }
                addStatement(
                    "%M(this, %L, %L)",
                    RoomMemberNames.DB_UTIL_PERFORM_CLEAR,
                    database.enableForeignKeys,
                    tableNames,
                )
            }
            .build()
    }

    private fun createCreateInvalidationTracker(): XFunSpec {
        val scope = CodeGenScope(this)
        val body =
            XCodeBlock.builder()
                .apply {
                    val shadowTableNames =
                        database.entities
                            .filter { it.shadowTableName != null }
                            .map { it.tableName to it.shadowTableName }
                    val shadowTablesArg: XCodeBlock =
                        if (shadowTableNames.isEmpty()) {
                            XCodeBlock.of("%M()", KotlinCollectionMemberNames.EMPTY_MAP)
                        } else {
                            val shadowTablesVar = "_shadowTablesMap"
                            val shadowTablesTypeParam =
                                arrayOf(CommonTypeNames.STRING, CommonTypeNames.STRING)
                            val shadowTablesTypeName =
                                CommonTypeNames.MUTABLE_MAP.parametrizedBy(*shadowTablesTypeParam)
                            addLocalVariable(
                                name = shadowTablesVar,
                                typeName = shadowTablesTypeName,
                                assignExpr =
                                    XCodeBlock.of(
                                        "%M()",
                                        KotlinCollectionMemberNames.MUTABLE_MAP_OF,
                                    ),
                            )
                            shadowTableNames.forEach { (tableName, shadowTableName) ->
                                addStatement(
                                    "%L.put(%S, %S)",
                                    shadowTablesVar,
                                    tableName,
                                    shadowTableName,
                                )
                            }
                            XCodeBlock.of("%L", shadowTablesVar)
                        }
                    val viewTablesArg: XCodeBlock =
                        if (database.views.isEmpty()) {
                            XCodeBlock.of("%M()", KotlinCollectionMemberNames.EMPTY_MAP)
                        } else {
                            val viewTablesVar = scope.getTmpVar("_viewTables")
                            val viewTableTypeParam =
                                arrayOf(
                                    CommonTypeNames.STRING,
                                    CommonTypeNames.SET.parametrizedBy(CommonTypeNames.STRING),
                                )
                            val viewTablesTypeName =
                                CommonTypeNames.MUTABLE_MAP.parametrizedBy(*viewTableTypeParam)
                            addLocalVariable(
                                name = viewTablesVar,
                                typeName = viewTablesTypeName,
                                assignExpr =
                                    XCodeBlock.of(
                                        "%M()",
                                        KotlinCollectionMemberNames.MUTABLE_MAP_OF,
                                    ),
                            )
                            val tablesType =
                                CommonTypeNames.MUTABLE_SET.parametrizedBy(CommonTypeNames.STRING)
                            for (view in database.views) {
                                val tablesVar = scope.getTmpVar("_tables")
                                addLocalVariable(
                                    name = tablesVar,
                                    typeName = tablesType,
                                    assignExpr =
                                        XCodeBlock.of(
                                            "%M()",
                                            KotlinCollectionMemberNames.MUTABLE_SET_OF,
                                        ),
                                )
                                for (table in view.tables) {
                                    addStatement("%L.add(%S)", tablesVar, table)
                                }
                                addStatement(
                                    "%L.put(%S, %L)",
                                    viewTablesVar,
                                    view.viewName.lowercase(Locale.US),
                                    tablesVar,
                                )
                            }
                            XCodeBlock.of("%L", viewTablesVar)
                        }
                    val tableNames = database.entities.joinToString(", ") { "\"${it.tableName}\"" }
                    addStatement(
                        "return %L",
                        XCodeBlock.ofNewInstance(
                            RoomTypeNames.INVALIDATION_TRACKER,
                            "this, %L, %L, %L",
                            shadowTablesArg,
                            viewTablesArg,
                            tableNames,
                        ),
                    )
                }
                .build()
        return XFunSpec.builder(
                name = "createInvalidationTracker",
                visibility = VisibilityModifier.PROTECTED,
                isOverride = true,
            )
            .apply {
                returns(RoomTypeNames.INVALIDATION_TRACKER)
                addCode(body)
            }
            .build()
    }

    private fun addDaoImpls(builder: XTypeSpec.Builder) {
        val scope = CodeGenScope(this)
        database.daoFunctions.forEach { function ->
            val name =
                function.dao.typeName.simpleNames.first().decapitalize(Locale.US).stripNonJava()
            val privateDaoProperty =
                XPropertySpec.builder(
                        name = scope.getTmpVar("_$name"),
                        typeName = KotlinTypeNames.LAZY.parametrizedBy(function.dao.typeName),
                        visibility = VisibilityModifier.PRIVATE,
                        isMutable = false,
                    )
                    .applyTo { language ->
                        // For Kotlin we rely on kotlin.Lazy while for Java we'll memoize the dao
                        // impl in the getter.
                        if (language == CodeLanguage.KOTLIN) {
                            val lazyInit =
                                XCodeBlock.builder()
                                    .apply {
                                        beginControlFlow("lazy")
                                        addStatement(
                                            "%L",
                                            XCodeBlock.ofNewInstance(
                                                function.dao.implTypeName,
                                                "this",
                                            ),
                                        )
                                        endControlFlow()
                                    }
                                    .build()
                            initializer(lazyInit)
                        }
                    }
                    // The volatile modifier is needed since in Java the memoization is generated.
                    .applyToJavaPoet { addModifiers(Modifier.VOLATILE) }
                    .build()
            builder.addProperty(privateDaoProperty)
            builder.applyTo { language ->
                if (language == CodeLanguage.KOTLIN && function.isProperty) {
                    applyToKotlinPoet {
                        addProperty(
                            PropertySpecHelper.overriding(function.element, database.type)
                                .getter(
                                    KFunSpec.getterBuilder()
                                        .addCode("return %L.value", privateDaoProperty.name)
                                        .build()
                                )
                                .build()
                        )
                    }
                } else {
                    addFunction(createDaoGetter(function, privateDaoProperty))
                }
            }
        }
    }

    private fun createDaoGetter(function: DaoFunction, daoProperty: XPropertySpec): XFunSpec {
        val body = XCodeBlock.builder().addStatement("return %N.value", daoProperty).build()
        return XFunSpec.overridingBuilder(element = function.element, owner = database.element.type)
            .apply { addCode(body) }
            .build()
    }

    private fun createOpenDelegate(): XFunSpec {
        val scope = CodeGenScope(this)
        val body =
            XCodeBlock.builder()
                .apply {
                    val openDelegateVar = scope.getTmpVar("_openDelegate")
                    val openDelegateCode = scope.fork()
                    OpenDelegateWriter(database).write(openDelegateVar, openDelegateCode)
                    add(openDelegateCode.generate())
                    addStatement("return %L", openDelegateVar)
                }
                .build()
        return XFunSpec.builder(
                name = "createOpenDelegate",
                visibility = VisibilityModifier.PROTECTED,
                isOverride = true,
            )
            .apply {
                returns(RoomTypeNames.ROOM_OPEN_DELEGATE)
                addCode(body)
            }
            .build()
    }

    private fun createGetAutoMigrations(): XFunSpec {
        val scope = CodeGenScope(this)
        val specsMapParamName = "autoMigrationSpecs"
        val listVar = scope.getTmpVar("_autoMigrations")
        val body =
            if (database.autoMigrations.isEmpty()) {
                XCodeBlock.builder()
                    .addStatement("return %M()", KotlinCollectionMemberNames.EMPTY_LIST)
                    .build()
            } else {
                XCodeBlock.builder()
                    .addLocalVal(
                        listVar,
                        CommonTypeNames.MUTABLE_LIST.parametrizedBy(RoomTypeNames.MIGRATION),
                        "%M()",
                        KotlinCollectionMemberNames.MUTABLE_LIST_OF,
                    )
                    .apply {
                        database.autoMigrations.forEach { autoMigrationResult ->
                            val implTypeName =
                                autoMigrationResult.getImplTypeName(database.typeName)
                            val newInstanceCode =
                                if (autoMigrationResult.isSpecProvided) {
                                    val specClassName =
                                        checkNotNull(autoMigrationResult.specClassName)
                                    // For Kotlin use getValue() as the Map's values are never null.
                                    XCodeBlock.ofNewInstance(
                                        implTypeName,
                                        "%L.%L(%L)",
                                        specsMapParamName,
                                        XName.of(java = "get", kotlin = "getValue"),
                                        XCodeBlock.ofKotlinClassLiteral(specClassName),
                                    )
                                } else {
                                    XCodeBlock.ofNewInstance(implTypeName)
                                }
                            addStatement("%L.add(%L)", listVar, newInstanceCode)
                        }
                    }
                    .addStatement("return %L", listVar)
                    .build()
            }

        return XFunSpec.builder(
                name = XName.of(java = "getAutoMigrations", kotlin = "createAutoMigrations"),
                visibility = VisibilityModifier.PUBLIC,
                isOverride = true,
            )
            .applyTo { _ ->
                val classOfAutoMigrationSpecTypeName =
                    CommonTypeNames.KOTLIN_CLASS.parametrizedBy(
                        XTypeName.getProducerExtendsName(RoomTypeNames.AUTO_MIGRATION_SPEC)
                    )
                returns(CommonTypeNames.LIST.parametrizedBy(RoomTypeNames.MIGRATION))
                addParameter(
                    specsMapParamName,
                    CommonTypeNames.MAP.parametrizedBy(
                        classOfAutoMigrationSpecTypeName,
                        RoomTypeNames.AUTO_MIGRATION_SPEC,
                    ),
                )
                addCode(body)
            }
            .build()
    }
}
