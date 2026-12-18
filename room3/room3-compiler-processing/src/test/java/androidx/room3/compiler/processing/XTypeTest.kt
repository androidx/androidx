/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.room3.compiler.processing

import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import androidx.kruth.assertWithMessage
import androidx.room3.compiler.codegen.XClassName
import androidx.room3.compiler.codegen.XTypeName
import androidx.room3.compiler.codegen.XTypeName.Companion.ANY_OBJECT
import androidx.room3.compiler.processing.compat.XConverters.toKS
import androidx.room3.compiler.processing.javac.JavacTypeArgument
import androidx.room3.compiler.processing.ksp.KspTypeArgument
import androidx.room3.compiler.processing.util.Source
import androidx.room3.compiler.processing.util.XTestInvocation
import androidx.room3.compiler.processing.util.asJClassName
import androidx.room3.compiler.processing.util.asKClassName
import androidx.room3.compiler.processing.util.compileFiles
import androidx.room3.compiler.processing.util.dumpToString
import androidx.room3.compiler.processing.util.getDeclaredField
import androidx.room3.compiler.processing.util.getDeclaredMethodByJvmName
import androidx.room3.compiler.processing.util.getField
import androidx.room3.compiler.processing.util.getMethodByJvmName
import androidx.room3.compiler.processing.util.isCollection
import androidx.room3.compiler.processing.util.javaElementUtils
import androidx.room3.compiler.processing.util.kspProcessingEnv
import androidx.room3.compiler.processing.util.kspResolver
import androidx.room3.compiler.processing.util.runKspTest
import androidx.room3.compiler.processing.util.runProcessorTest
import com.google.devtools.ksp.getClassDeclarationByName
import com.google.devtools.ksp.symbol.Variance
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import com.squareup.javapoet.ClassName
import com.squareup.javapoet.ParameterizedTypeName
import com.squareup.javapoet.TypeVariableName
import com.squareup.javapoet.WildcardTypeName
import com.squareup.kotlinpoet.INT
import com.squareup.kotlinpoet.MUTABLE_SET
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.STAR
import com.squareup.kotlinpoet.javapoet.JClassName
import com.squareup.kotlinpoet.javapoet.JParameterizedTypeName
import com.squareup.kotlinpoet.javapoet.JTypeName
import com.squareup.kotlinpoet.javapoet.JTypeVariableName
import com.squareup.kotlinpoet.javapoet.JWildcardTypeName
import com.squareup.kotlinpoet.javapoet.KClassName
import com.squareup.kotlinpoet.javapoet.KTypeVariableName
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(TestParameterInjector::class)
class XTypeTest {

    private val UNKNOWN = JWildcardTypeName.subtypeOf(JTypeName.OBJECT)

    @Test
    fun typeArguments() {
        val parent =
            Source.java(
                "foo.bar.Parent",
                """
                package foo.bar;
                import java.io.InputStream;
                import java.util.Set;
                import java.util.List;
                class Parent<InputStreamType extends InputStream> {
                    public void wildcardParam(Set<?> param1) {}
                    public void rawParamType(Set param1) {}
                    public void rawParamTypeArgument(List<Set> param1) {}
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(parent)) {
            val type = it.processingEnv.requireType("foo.bar.Parent")
            assertThat(type.asTypeName().java)
                .isEqualTo(
                    JParameterizedTypeName.get(
                        JClassName.get("foo.bar", "Parent"),
                        JClassName.get("", "InputStreamType"),
                    )
                )
            if (it.isKsp) {
                assertThat(type.asTypeName().kotlin)
                    .isEqualTo(
                        KClassName("foo.bar", "Parent")
                            .parameterizedBy(
                                KTypeVariableName(
                                    "InputStreamType",
                                    KClassName("java.io", "InputStream").copy(nullable = true),
                                )
                            )
                    )
            }

            val typeArguments = type.typeArguments
            assertThat(typeArguments).hasSize(1)
            typeArguments.first().let { firstType ->
                val expected =
                    TypeVariableName.get(
                        "InputStreamType",
                        JClassName.get("java.io", "InputStream"),
                    )
                assertThat(firstType.asTypeName().java).isEqualTo(expected)
                // equals in TypeVariableName just checks the string representation but we want
                // to assert the upper bound as well
                assertThat((firstType.asTypeName().java as JTypeVariableName).bounds)
                    .containsExactly(JClassName.get("java.io", "InputStream"))
            }
            if (it.isKsp) {
                typeArguments.first().let { firstType ->
                    val expected =
                        KTypeVariableName(
                            "InputStreamType",
                            KClassName("java.io", "InputStream").copy(nullable = true),
                        )
                    assertThat(firstType.asTypeName().kotlin).isEqualTo(expected)
                    assertThat((firstType.asTypeName().kotlin as KTypeVariableName).bounds)
                        .containsExactly(KClassName("java.io", "InputStream").copy(nullable = true))
                }
            }

            type.typeElement!!.getMethodByJvmName("wildcardParam").let { method ->
                val wildcardParam = method.parameters.first()
                val extendsBoundOrSelf = wildcardParam.type
                assertThat(wildcardParam.type.asTypeName().java)
                    .isEqualTo(
                        JParameterizedTypeName.get(
                            JClassName.get("java.util", "Set"),
                            JWildcardTypeName.subtypeOf(Any::class.java),
                        )
                    )
                if (it.isKsp) {
                    assertThat(wildcardParam.type.asTypeName().kotlin)
                        .isEqualTo(MUTABLE_SET.parameterizedBy(STAR).copy(nullable = true))
                    assertThat(extendsBoundOrSelf.rawType)
                        .isEqualTo(
                            it.processingEnv.requireType("kotlin.collections.MutableSet").rawType
                        )
                } else {
                    assertThat(extendsBoundOrSelf.rawType)
                        .isEqualTo(it.processingEnv.requireType("java.util.Set").rawType)
                }
            }
            type.typeElement!!.getMethodByJvmName("rawParamType").let { method ->
                val rawParamType = method.parameters.first()
                assertThat(rawParamType.type.typeArguments).isEmpty()
                assertThat(rawParamType.type.asTypeName().java)
                    .isEqualTo(JClassName.get("java.util", "Set"))
                if (it.isKsp) {
                    assertThat(rawParamType.type.asTypeName().kotlin)
                        .isEqualTo(
                            KClassName("kotlin.collections", "MutableSet").copy(nullable = true)
                        )
                }
            }
            type.typeElement!!.getMethodByJvmName("rawParamTypeArgument").let { method ->
                val rawParamTypeArgument = method.parameters.first()
                assertThat(rawParamTypeArgument.type.asTypeName().java)
                    .isEqualTo(
                        JParameterizedTypeName.get(
                            JClassName.get("java.util", "List"),
                            JClassName.get("java.util", "Set"),
                        )
                    )
                if (it.isKsp) {
                    assertThat(rawParamTypeArgument.type.asTypeName().kotlin)
                        .isEqualTo(
                            KClassName("kotlin.collections", "MutableList")
                                .parameterizedBy(
                                    KClassName("kotlin.collections", "MutableSet")
                                        .copy(nullable = true)
                                )
                                .copy(nullable = true)
                        )
                }
                val rawTypeArgument = rawParamTypeArgument.type.typeArguments.single()
                assertThat(rawTypeArgument.asTypeName().java)
                    .isEqualTo(JClassName.get("java.util", "Set"))
                if (it.isKsp) {
                    assertThat(rawTypeArgument.asTypeName().kotlin)
                        .isEqualTo(
                            KClassName("kotlin.collections", "MutableSet").copy(nullable = true)
                        )
                }
            }
        }
    }

    @Test
    fun starProjectionsKotlin() {
        val source =
            Source.kotlin(
                "Parent.kt",
                """
                package foo.bar
                interface TUpper
                class FooOut<out T: TUpper>
                class FooIn<in T>
                class Foo<T: TUpper>
                class Test {
                    fun f(): Foo<*> = TODO()
                    fun fIn(): FooIn<*> = TODO()
                    fun fOut(): FooOut<*> = TODO()
                }
                """
                    .trimIndent(),
            )
        fun checkKsp(invocation: XTestInvocation) {
            invocation.processingEnv.requireTypeElement("foo.bar.Test").let { cls ->
                cls.getMethodByJvmName("f").returnType.let { returnType ->
                    returnType.typeArguments.single().let { typeArg ->
                        (typeArg as KspTypeArgument).ksTypeArgument.let { ksTypeArg ->
                            assertThat(ksTypeArg.variance).isEqualTo(Variance.STAR)
                            // The type is resolved to the upper bound in KSP1 but is null in KSP2.
                            if (invocation.kspProcessingEnv.isKsp2) {
                                assertThat(ksTypeArg.type).isNull()
                            } else {
                                assertThat(ksTypeArg.type!!.resolve().toString())
                                    .isEqualTo("TUpper")
                            }
                        }

                        assertThat(typeArg.asTypeName().java).isEqualTo(UNKNOWN)
                        assertThat(typeArg.asTypeName().kotlin).isEqualTo(STAR)
                    }
                }

                cls.getMethodByJvmName("fOut").returnType.let { returnType ->
                    returnType.typeArguments.single().let { typeArg ->
                        (typeArg as KspTypeArgument).ksTypeArgument.let { ksTypeArg ->
                            // The variance doesn't get replaced to OUT/COVARIANT.
                            assertThat(ksTypeArg.variance).isEqualTo(Variance.STAR)
                            if (invocation.kspProcessingEnv.isKsp2) {
                                assertThat(ksTypeArg.type).isNull()
                            } else {
                                assertThat(ksTypeArg.type!!.resolve().toString())
                                    .isEqualTo("TUpper")
                            }
                        }
                        assertThat(typeArg.asTypeName().java).isEqualTo(UNKNOWN)
                        assertThat(typeArg.asTypeName().kotlin).isEqualTo(STAR)
                    }
                }

                cls.getMethodByJvmName("fIn").returnType.let { returnType ->
                    returnType.typeArguments.single().let { typeArg ->
                        (typeArg as KspTypeArgument).ksTypeArgument.let { ksTypeArg ->
                            // The variance doesn't get replaced to IN/CONTRAVARIANT.
                            assertThat(ksTypeArg.variance).isEqualTo(Variance.STAR)
                            if (invocation.kspProcessingEnv.isKsp2) {
                                assertThat(ksTypeArg.type).isNull()
                            } else {
                                // The type is still resolved to the upper bound instead of Nothing.
                                assertThat(ksTypeArg.type!!.resolve().toString()).isEqualTo("Any?")
                            }
                        }
                        assertThat(typeArg.asTypeName().java).isEqualTo(UNKNOWN)
                        assertThat(typeArg.asTypeName().kotlin).isEqualTo(STAR)
                    }
                }
            }
        }
        fun checkJavac(invocation: XTestInvocation) {
            invocation.processingEnv.requireTypeElement("foo.bar.Test").let { cls ->
                listOf("f", "fIn", "fOut").forEach { methodName ->
                    cls.getMethodByJvmName(methodName)
                        .returnType
                        .typeArguments
                        .map { it as JavacTypeArgument }
                        .single()
                        .let {
                            assertThat(it.toString()).isEqualTo("?")
                            assertThat(it.asTypeName().java).isEqualTo(UNKNOWN)
                        }
                }
            }
        }
        fun handler(invocation: XTestInvocation) {
            if (invocation.isKsp) {
                checkKsp(invocation)
            } else {
                checkJavac(invocation)
            }
        }
        runProcessorTest(sources = listOf(source), handler = ::handler)
        runProcessorTest(classpath = compileFiles(listOf(source)), handler = ::handler)
    }

    @Test
    fun starProjectionsJava() {
        val source =
            Source.java(
                "foo.bar.Parent",
                """
                package foo.bar;
                import java.io.InputStream;
                import java.util.Set;
                import java.util.List;

                interface TUpper {}
                class Foo<T extends TUpper> {}
                class Test {
                    Foo<?> f() {
                        throw new RuntimeException();
                    }
                }
                """
                    .trimIndent(),
            )
        fun handler(invocation: XTestInvocation) {
            invocation.processingEnv.requireTypeElement("foo.bar.Test").let { cls ->
                cls.getMethodByJvmName("f").returnType.let { returnType ->
                    returnType.typeArguments.single().let { typeArg ->
                        if (invocation.isKsp) {
                            val kspVersion = invocation.processingEnv.toKS().kspVersion
                            (typeArg as KspTypeArgument).ksTypeArgument.type.let { typeRef ->
                                if (kspVersion >= KotlinVersion(2, 0)) {
                                    assertThat(typeRef).isNull()
                                } else {
                                    assertThat(typeRef!!.resolve().toString())
                                        .isEqualTo("(TUpper..TUpper?)")
                                }
                            }
                            assertThat(typeArg.asTypeName().java).isEqualTo(UNKNOWN)
                            assertThat(typeArg.asTypeName().kotlin).isEqualTo(STAR)
                        } else {
                            assertThat(typeArg.toString()).isEqualTo("?")
                            assertThat(typeArg.asTypeName().java).isEqualTo(UNKNOWN)
                        }
                    }
                }
            }
        }
        runProcessorTest(sources = listOf(source), handler = ::handler)
        runProcessorTest(classpath = compileFiles(listOf(source)), handler = ::handler)
    }

    @Test
    fun errorType() {
        val javaSource =
            Source.java(
                "foo.bar.JavaSource",
                """
                package foo.bar;
                public class JavaSource {
                    qux.NotExistingType badField;
                    qux.NotExistingType badMethod() {
                        throw new RuntimeException("Stub");
                    }
                }
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "foo.bar.KotlinSource.kt",
                """
                package foo.bar
                class KotlinSource {
                    val badField: qux.NotExistingType = TODO()
                    fun badMethod(): qux.NotExistingType = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(
            sources = listOf(javaSource, kotlinSource),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) { invocation ->
            fun testErrorType(source: Source) {
                val errorTypeName =
                    if (source == javaSource) {
                        XClassName.get("qux", "NotExistingType").copy(nullable = true)
                    } else {
                        XClassName.get("qux", "NotExistingType")
                    }
                val sourceName = source.relativePath.substringBeforeLast('.').replace('/', '.')
                val element = invocation.processingEnv.requireTypeElement(sourceName)
                element.getField("badField").let { field ->
                    assertThat(field.type.isError()).isTrue()
                    assertThat(field.type.asTypeName()).isEqualTo(errorTypeName)
                }
                element.getDeclaredMethodByJvmName("badMethod").let { method ->
                    assertThat(method.returnType.isError()).isTrue()
                    assertThat(method.returnType.asTypeName()).isEqualTo(errorTypeName)
                }
            }
            testErrorType(javaSource)
            testErrorType(kotlinSource)
            invocation.assertCompilationResult { compilationDidFail() }
        }
    }

    @Test
    fun multipleSimpleNamesErrorType() {
        val javaSource =
            Source.java(
                "foo.bar.JavaSource",
                """
                package foo.bar;
                public class JavaSource {
                    qux.Outer.NotExistingType badField;
                    qux.Outer.NotExistingType badMethod() {
                        throw new RuntimeException("Stub");
                    }
                }
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "foo.bar.KotlinSource.kt",
                """
                package foo.bar
                class KotlinSource {
                    val badField: qux.Outer.NotExistingType = TODO()
                    fun badMethod(): qux.Outer.NotExistingType = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(
            sources = listOf(javaSource, kotlinSource),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) { invocation ->
            fun testErrorType(source: Source) {
                val errorTypeName =
                    if (source == javaSource) {
                        XClassName.get("qux", "Outer", "NotExistingType").copy(nullable = true)
                    } else {
                        XClassName.get("qux", "Outer", "NotExistingType")
                    }
                val sourceName = source.relativePath.substringBeforeLast('.').replace('/', '.')
                val element = invocation.processingEnv.requireTypeElement(sourceName)
                element.getField("badField").let { field ->
                    assertThat(field.type.isError()).isTrue()
                    assertThat(field.type.asTypeName()).isEqualTo(errorTypeName)
                }
                element.getDeclaredMethodByJvmName("badMethod").let { method ->
                    assertThat(method.returnType.isError()).isTrue()
                    assertThat(method.returnType.asTypeName()).isEqualTo(errorTypeName)
                }
            }
            testErrorType(javaSource)
            testErrorType(kotlinSource)
            invocation.assertCompilationResult { compilationDidFail() }
        }
    }

    @Test
    fun nestedErrorType() {
        val javaSource =
            Source.java(
                "foo.bar.JavaSource",
                """
                package foo.bar;
                public class JavaSource {
                    foo.bar.JavaSource.NotExistingType badField;
                    foo.bar.JavaSource.NotExistingType badMethod() {
                        throw new RuntimeException("Stub");
                    }
                }
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "foo.bar.KotlinSource.kt",
                """
                package foo.bar
                class KotlinSource {
                    val badField: foo.bar.KotlinSource.NotExistingType = TODO()
                    fun badMethod(): foo.bar.KotlinSource.NotExistingType = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(
            sources = listOf(javaSource, kotlinSource),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) { invocation ->
            fun testErrorType(source: Source) {
                val errorTypeName =
                    if (source == javaSource) {
                        XClassName.get("foo.bar", "JavaSource", "NotExistingType")
                            .copy(nullable = true)
                    } else {
                        XClassName.get("foo.bar", "KotlinSource", "NotExistingType")
                    }
                val sourceName = source.relativePath.substringBeforeLast('.').replace('/', '.')
                val element = invocation.processingEnv.requireTypeElement(sourceName)
                element.getField("badField").let { field ->
                    assertThat(field.type.isError()).isTrue()
                    assertThat(field.type.asTypeName()).isEqualTo(errorTypeName)
                }
                element.getDeclaredMethodByJvmName("badMethod").let { method ->
                    assertThat(method.returnType.isError()).isTrue()
                    assertThat(method.returnType.asTypeName()).isEqualTo(errorTypeName)
                }
            }
            testErrorType(javaSource)
            testErrorType(kotlinSource)
            invocation.assertCompilationResult { compilationDidFail() }
        }
    }

    @Test
    fun genericErrorType() {
        val javaSource =
            Source.java(
                "foo.bar.JavaSource",
                """
                package foo.bar;
                import java.util.List;
                public class JavaSource {
                    qux.NotExistingType<List<String>> badField;
                    qux.NotExistingType<List<String>> badMethod() {
                        throw new RuntimeException("Stub");
                    }
                }
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "foo.bar.KotlinSource.kt",
                """
                package foo.bar
                class KotlinSource {
                    val badField: qux.NotExistingType<List<String>> = TODO()
                    fun badMethod(): qux.NotExistingType<List<String>> = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(
            sources = listOf(javaSource, kotlinSource),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) { invocation ->
            fun testErrorType(source: Source) {
                val errorTypeName =
                    if (invocation.isKsp) {
                        if (source == javaSource) {
                            XClassName.get("qux", "NotExistingType").copy(nullable = true)
                        } else {
                            XClassName.get("qux", "NotExistingType")
                        }
                    } else {
                        XClassName.get("qux", "NotExistingType")
                            .parametrizedBy(XTypeName.MUTABLE_LIST.parametrizedBy(XTypeName.STRING))
                    }
                val sourceName = source.relativePath.substringBeforeLast('.').replace('/', '.')
                val element = invocation.processingEnv.requireTypeElement(sourceName)
                element.getField("badField").let { field ->
                    assertThat(field.type.isError()).isTrue()
                    assertThat(field.type.asTypeName()).isEqualTo(errorTypeName)
                }
                element.getDeclaredMethodByJvmName("badMethod").let { method ->
                    assertThat(method.returnType.isError()).isTrue()
                    assertThat(method.returnType.asTypeName()).isEqualTo(errorTypeName)
                }
            }
            testErrorType(javaSource)
            testErrorType(kotlinSource)
            invocation.assertCompilationResult { compilationDidFail() }
        }
    }

    @Test
    fun wildcardErrorType() {
        val javaSource =
            Source.java(
                "foo.bar.JavaSource",
                """
                package foo.bar;
                import java.util.List;
                public class JavaSource {
                    qux.NotExistingType<?> badField;
                    qux.NotExistingType<?> badMethod() {
                        throw new RuntimeException("Stub");
                    }
                }
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "foo.bar.KotlinSource.kt",
                """
                package foo.bar
                class KotlinSource {
                    val badField: qux.NotExistingType<*> = TODO()
                    fun badMethod(): qux.NotExistingType<*> = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(
            sources = listOf(javaSource, kotlinSource),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) { invocation ->
            fun testErrorType(source: Source) {
                val errorTypeName =
                    if (invocation.isKsp) {
                        if (source == javaSource) {
                            XClassName.get("qux", "NotExistingType").copy(nullable = true)
                        } else {
                            XClassName.get("qux", "NotExistingType")
                        }
                    } else {
                        XClassName.get("qux", "NotExistingType")
                            .parametrizedBy(XTypeName.ANY_WILDCARD)
                    }
                val sourceName = source.relativePath.substringBeforeLast('.').replace('/', '.')
                val element = invocation.processingEnv.requireTypeElement(sourceName)
                element.getField("badField").let { field ->
                    assertThat(field.type.isError()).isTrue()
                    assertThat(field.type.asTypeName()).isEqualTo(errorTypeName)
                }
                element.getDeclaredMethodByJvmName("badMethod").let { method ->
                    assertThat(method.returnType.isError()).isTrue()
                    assertThat(method.returnType.asTypeName()).isEqualTo(errorTypeName)
                }
            }
            testErrorType(javaSource)
            testErrorType(kotlinSource)
            invocation.assertCompilationResult { compilationDidFail() }
        }
    }

    @Test
    fun boundErrorType() {
        val javaSource =
            Source.java(
                "foo.bar.JavaSource",
                """
                package foo.bar;
                import java.util.List;
                public class JavaSource {
                    qux.NotExistingType<? extends Number> badField;
                    qux.NotExistingType<? extends Number> badMethod() {
                        throw new RuntimeException("Stub");
                    }
                }
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "foo.bar.KotlinSource.kt",
                """
                package foo.bar
                class KotlinSource {
                    val badField: qux.NotExistingType<out Number> = TODO()
                    fun badMethod(): qux.NotExistingType<out Number> = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(
            sources = listOf(javaSource, kotlinSource),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) { invocation ->
            fun testErrorType(source: Source) {
                val errorTypeName =
                    if (invocation.isKsp) {
                        if (source == javaSource) {
                            XClassName.get("qux", "NotExistingType").copy(nullable = true)
                        } else {
                            XClassName.get("qux", "NotExistingType")
                        }
                    } else {
                        XClassName.get("qux", "NotExistingType")
                            .parametrizedBy(
                                XTypeName.getProducerExtendsName(
                                    XClassName.get("java.lang", "Number")
                                )
                            )
                    }
                val sourceName = source.relativePath.substringBeforeLast('.').replace('/', '.')
                val element = invocation.processingEnv.requireTypeElement(sourceName)
                element.getField("badField").let { field ->
                    assertThat(field.type.isError()).isTrue()
                    assertThat(field.type.asTypeName()).isEqualTo(errorTypeName)
                }
                element.getDeclaredMethodByJvmName("badMethod").let { method ->
                    assertThat(method.returnType.isError()).isTrue()
                    assertThat(method.returnType.asTypeName()).isEqualTo(errorTypeName)
                }
            }
            testErrorType(javaSource)
            testErrorType(kotlinSource)
            invocation.assertCompilationResult { compilationDidFail() }
        }
    }

    @Test
    fun typeArgumentErrorType() {
        val javaSource =
            Source.java(
                "foo.bar.JavaSource",
                """
                package foo.bar;
                import java.util.List;
                public class JavaSource {
                    List<qux.NotExistingType> badField;
                    List<qux.NotExistingType> badMethod() {
                        throw new RuntimeException("Stub");
                    }
                }
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "foo.bar.KotlinSource.kt",
                """
                package foo.bar
                class KotlinSource {
                    val badField: List<qux.NotExistingType> = TODO()
                    fun badMethod(): List<qux.NotExistingType> = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(
            sources = listOf(javaSource, kotlinSource),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) { invocation ->
            fun testErrorType(source: Source) {
                val errorTypeName =
                    if (source == javaSource) {
                        XClassName.get("qux", "NotExistingType").copy(nullable = true)
                    } else {
                        XClassName.get("qux", "NotExistingType")
                    }
                val listOfErrorTypeName =
                    if (source == javaSource) {
                        XTypeName.MUTABLE_LIST.parametrizedBy(errorTypeName).copy(nullable = true)
                    } else {
                        XTypeName.LIST.parametrizedBy(errorTypeName)
                    }
                val sourceName = source.relativePath.substringBeforeLast('.').replace('/', '.')
                val element = invocation.processingEnv.requireTypeElement(sourceName)
                element.getField("badField").let { field ->
                    assertThat(field.type.isError()).isFalse()
                    assertThat(field.type.asTypeName()).isEqualTo(listOfErrorTypeName)
                    assertThat(field.type.typeArguments.single().type.isError()).isTrue()
                    assertThat(field.type.typeArguments.single().asTypeName())
                        .isEqualTo(errorTypeName)
                }
                element.getDeclaredMethodByJvmName("badMethod").let { method ->
                    assertThat(method.returnType.isError()).isFalse()
                    assertThat(method.returnType.asTypeName()).isEqualTo(listOfErrorTypeName)
                    assertThat(method.returnType.typeArguments.single().type.isError()).isTrue()
                    assertThat(method.returnType.typeArguments.single().asTypeName())
                        .isEqualTo(errorTypeName)
                }
            }
            testErrorType(javaSource)
            testErrorType(kotlinSource)
            invocation.assertCompilationResult { compilationDidFail() }
        }
    }

    @Test
    fun genericTypeArgumentErrorType() {
        val javaSource =
            Source.java(
                "foo.bar.JavaSource",
                """
                package foo.bar;
                import java.util.List;
                public class JavaSource {
                    List<qux.NotExistingType<String>> badField;
                    List<qux.NotExistingType<String>> badMethod() {
                        throw new RuntimeException("Stub");
                    }
                }
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "foo.bar.KotlinSource.kt",
                """
                package foo.bar
                class KotlinSource {
                    val badField: List<qux.NotExistingType<String>> = TODO()
                    fun badMethod(): List<qux.NotExistingType<String>> = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(
            sources = listOf(javaSource, kotlinSource),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) { invocation ->
            fun testErrorType(source: Source) {
                val errorTypeName =
                    if (invocation.isKsp) {
                        if (source == javaSource) {
                            XClassName.get("qux", "NotExistingType").copy(nullable = true)
                        } else {
                            XClassName.get("qux", "NotExistingType")
                        }
                    } else {
                        XClassName.get("qux", "NotExistingType").parametrizedBy(XTypeName.STRING)
                    }
                val listOfErrorTypeName =
                    if (source == javaSource) {
                        XTypeName.MUTABLE_LIST.parametrizedBy(errorTypeName).copy(nullable = true)
                    } else {
                        XTypeName.LIST.parametrizedBy(errorTypeName)
                    }
                val sourceName = source.relativePath.substringBeforeLast('.').replace('/', '.')
                val element = invocation.processingEnv.requireTypeElement(sourceName)
                element.getField("badField").let { field ->
                    assertThat(field.type.isError()).isFalse()
                    assertThat(field.type.asTypeName()).isEqualTo(listOfErrorTypeName)
                    assertThat(field.type.typeArguments.single().type.isError()).isTrue()
                    assertThat(field.type.typeArguments.single().asTypeName())
                        .isEqualTo(errorTypeName)
                }
                element.getDeclaredMethodByJvmName("badMethod").let { method ->
                    assertThat(method.returnType.isError()).isFalse()
                    assertThat(method.returnType.asTypeName()).isEqualTo(listOfErrorTypeName)
                    assertThat(method.returnType.typeArguments.single().type.isError()).isTrue()
                    assertThat(method.returnType.typeArguments.single().asTypeName())
                        .isEqualTo(errorTypeName)
                }
            }
            testErrorType(javaSource)
            testErrorType(kotlinSource)
            invocation.assertCompilationResult { compilationDidFail() }
        }
    }

    @Test
    fun sameType() {
        val subject =
            Source.java(
                "foo.bar.Baz",
                """
                package foo.bar;
                interface Baz {
                    void method(String... inputs);
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(subject)) {
            val type = it.processingEnv.requireType("foo.bar.Baz")
            val list = it.processingEnv.requireType("java.util.List")
            val string = it.processingEnv.requireType("java.lang.String")
            assertThat(type.isSameType(type)).isTrue()
            assertThat(type.isSameType(list)).isFalse()
            assertThat(list.isSameType(string)).isFalse()
        }
    }

    @Test
    fun sameType_kotlinJava() {
        val javaSrc =
            Source.java(
                "JavaClass",
                """
                class JavaClass {
                    int intField;
                    Integer integerField;
                }
                """
                    .trimIndent(),
            )
        val kotlinSrc =
            Source.kotlin(
                "Foo.kt",
                """
                class KotlinClass {
                    val intProp: Int = 0
                    val integerProp : Int? = null
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(javaSrc, kotlinSrc)) { invocation ->
            val javaElm = invocation.processingEnv.requireTypeElement("JavaClass")
            val kotlinElm = invocation.processingEnv.requireTypeElement("KotlinClass")
            fun XFieldElement.isSameType(other: XFieldElement): Boolean {
                return type.isSameType(other.type)
            }
            val fields =
                javaElm.getAllFieldsIncludingPrivateSupers() +
                    kotlinElm.getAllFieldsIncludingPrivateSupers()
            val results =
                fields
                    .flatMap { f1 ->
                        fields
                            .map { f2 -> f1 to f2 }
                            .filter { (first, second) -> first.isSameType(second) }
                    }
                    .map { (first, second) -> first.name to second.name }
                    .toList()

            val expected =
                setOf(
                    "intField" to "intProp",
                    "intProp" to "intField",
                    "integerField" to "integerProp",
                    "integerProp" to "integerField",
                ) + fields.map { it.name to it.name }.toSet()
            assertThat(results).containsExactlyElementsIn(expected)
        }
    }

    @Test
    fun isCollection() {
        runProcessorTest {
            it.processingEnv.requireType("java.util.List").let { list ->
                assertThat(list.isCollection()).isTrue()
            }
            it.processingEnv.requireType("java.util.ArrayList").let { list ->
                // isCollection is overloaded name, it is actually just checking list or set.
                assertThat(list.isCollection()).isFalse()
            }
            it.processingEnv.requireType("java.util.Set").let { list ->
                assertThat(list.isCollection()).isTrue()
            }
            it.processingEnv.requireType("java.util.Map").let { list ->
                assertThat(list.isCollection()).isFalse()
            }
        }
    }

    @Test
    fun isCollection_kotlin() {
        runKspTest(sources = emptyList()) { invocation ->
            val subjects = listOf("Map" to false, "List" to true, "Set" to true)
            subjects.forEach { (subject, expected) ->
                invocation.processingEnv.requireType("kotlin.collections.$subject").let { type ->
                    assertWithMessage(type.asTypeName().java.toString())
                        .that(type.isCollection())
                        .isEqualTo(expected)
                    if (invocation.isKsp) {
                        assertWithMessage(type.asTypeName().kotlin.toString())
                            .that(type.isCollection())
                            .isEqualTo(expected)
                    }
                }
            }
        }
    }

    @Test
    fun toStringMatchesUnderlyingElement() {
        runProcessorTest {
            val subject = "java.lang.String"
            val expected =
                if (it.isKsp) {
                    it.kspResolver.getClassDeclarationByName(subject)?.toString()
                } else {
                    it.javaElementUtils.getTypeElement(subject)?.toString()
                }
            val actual = it.processingEnv.requireType(subject).toString()
            assertThat(actual).isEqualTo(expected)
        }
    }

    @Test
    fun errorTypeForSuperJava() {
        val missingSuperClassType =
            Source.java(
                "foo.bar.Baz",
                """
                package foo.bar;
                public class Baz extends IDontExist {
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(missingSuperClassType)) {
            it.assertCompilationResult { compilationDidFail() }
            val element = it.processingEnv.requireTypeElement("foo.bar.Baz")
            assertThat(element.superClass?.isError()).isTrue()
            assertThat(element.superInterfaces).isEmpty()
        }

        val missingSuperInterfaceType =
            Source.java(
                "foo.bar.Baz",
                """
                package foo.bar;
                public class Baz implements IDontExist {
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(missingSuperInterfaceType)) {
            it.assertCompilationResult { compilationDidFail() }
            val element = it.processingEnv.requireTypeElement("foo.bar.Baz")
            if (it.isKsp) { // Due to https://github.com/google/ksp/issues/1443
                assertThat(element.superClass?.isError()).isTrue()
                assertThat(element.superInterfaces).isEmpty()
            } else {
                assertThat(element.superClass?.isError()).isFalse()
                assertThat(element.superInterfaces).isNotEmpty()
                assertThat(element.superInterfaces.single().isError()).isTrue()
            }
        }
    }

    @Test
    fun errorTypeForSuperKotlin() {
        val src =
            Source.kotlin(
                "Subject.kt",
                """
                package test

                interface SubjectInterface : MissingType
                class SubjectClassOne : MissingType
                class SubjectClassTwo : MissingType()
                class SubjectClassThree : ValidSuperClass(), MissingType
                class SubjectClassFour : ValidSuperInterface, MissingType

                abstract class ValidSuperClass
                interface ValidSuperInterface
                """
                    .trimIndent(),
            )
        runProcessorTest(
            sources = listOf(src),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) { invocation ->
            invocation.assertCompilationResult { compilationDidFail() }
            val validSuperClass =
                invocation.processingEnv.requireTypeElement("test.ValidSuperClass")
            val validSuperInterface =
                invocation.processingEnv.requireTypeElement("test.ValidSuperInterface")
            val missingTypeName = XClassName.get("", "MissingType")

            invocation.processingEnv.requireTypeElement("test.SubjectInterface").let {
                assertThat(it.superInterfaces.map { it.asTypeName() })
                    .containsExactly(missingTypeName)
                    .inOrder()
                assertThat(it.superInterfaces.single().isError()).isTrue()
                assertThat(it.superClass).isNull() // interfaces has no super class
            }
            invocation.processingEnv.requireTypeElement("test.SubjectClassOne").let {
                if (invocation.isKsp) {
                    // In KSP regardless of the parenthesis in the super type, they are always
                    // classified as class declarations.
                    assertThat(it.superInterfaces).isEmpty()
                    assertThat(it.superClass).isNotNull()
                    assertThat(it.superClass!!.isError()).isTrue()
                    assertThat(it.superClass!!.asTypeName()).isEqualTo(missingTypeName)
                } else {
                    // In KAPT depending on if the super type has a parenthesis or not, indicating
                    // it is a super class not a super interface, then the stub will correctly
                    // put the reference in 'extends' vs 'implements'.
                    assertThat(it.superInterfaces.map { it.asTypeName() })
                        .containsExactly(missingTypeName)
                        .inOrder()
                    assertThat(it.superInterfaces.single().isError()).isTrue()
                    assertThat(it.superClass).isNotNull()
                    assertThat(it.superClass!!.asTypeName()).isEqualTo(XTypeName.ANY_OBJECT)
                }
            }
            invocation.processingEnv.requireTypeElement("test.SubjectClassTwo").let {
                if (invocation.isKsp) {
                    // In KSP regardless of the parenthesis in the super type, they are always
                    // classified as class declarations.
                    assertThat(it.superInterfaces).isEmpty()
                    assertThat(it.superClass).isNotNull()
                    assertThat(it.superClass!!.isError()).isTrue()
                    assertThat(it.superClass!!.asTypeName())
                        .isEqualTo(XClassName.get("", "MissingType"))
                } else {
                    // In KAPT depending on if the super type has a parenthesis or not, indicating
                    // it is a super class not a super interface, then the stub will correctly
                    // put the reference in 'extends' vs 'implements'.
                    assertThat(it.superInterfaces).isEmpty()
                    assertThat(it.superClass).isNotNull()
                    assertThat(it.superClass!!.isError()).isTrue()
                }
            }
            invocation.processingEnv.requireTypeElement("test.SubjectClassThree").let {
                assertThat(it.superInterfaces.map { it.asTypeName() })
                    .containsExactly(missingTypeName)
                    .inOrder()
                assertThat(it.superInterfaces.single().isError()).isTrue()
                assertThat(it.superClass).isNotNull()
                assertThat(it.superClass!!.asTypeName()).isEqualTo(validSuperClass.asClassName())
            }
            invocation.processingEnv.requireTypeElement("test.SubjectClassFour").let {
                if (invocation.isKsp) {
                    assertThat(it.superInterfaces.map { it.asTypeName() })
                        .containsExactly(validSuperInterface.asClassName())
                        .inOrder()
                    assertThat(it.superInterfaces.single().isError()).isFalse()
                    assertThat(it.superClass).isNotNull()
                    assertThat(it.superClass!!.asTypeName()).isEqualTo(missingTypeName)
                } else {
                    assertThat(it.superInterfaces.map { it.asTypeName() })
                        .containsExactly(validSuperInterface.asClassName(), missingTypeName)
                        .inOrder()
                    assertThat(it.superInterfaces[0].isError()).isFalse()
                    assertThat(it.superInterfaces[1].isError()).isTrue()
                    assertThat(it.superClass).isNotNull()
                    assertThat(it.superClass!!.asTypeName()).isEqualTo(ANY_OBJECT)
                }
            }
        }
    }

    @Test
    fun defaultValues() {
        runProcessorTest {
            assertThat(it.processingEnv.requireType("int").defaultValue()).isEqualTo("0")
            assertThat(it.processingEnv.requireType("java.lang.String").defaultValue())
                .isEqualTo("null")
            assertThat(it.processingEnv.requireType("double").defaultValue()).isEqualTo("0.0")
            assertThat(it.processingEnv.requireType("float").defaultValue()).isEqualTo("0f")
            assertThat(it.processingEnv.requireType("char").defaultValue()).isEqualTo("0")
            assertThat(it.processingEnv.requireType("long").defaultValue()).isEqualTo("0L")
        }
    }

    @Test
    fun boxed() {
        runProcessorTest {
            val intBoxed = it.processingEnv.requireType("int").boxed()
            val stringBoxed = it.processingEnv.requireType("java.lang.String").boxed()
            assertThat(intBoxed.asTypeName().java).isEqualTo(Integer::class.asJClassName())
            assertThat(stringBoxed.asTypeName().java).isEqualTo(String::class.asJClassName())
            if (it.isKsp) {
                assertThat(intBoxed.asTypeName().kotlin).isEqualTo(Integer::class.asKClassName())
                assertThat(stringBoxed.asTypeName().kotlin).isEqualTo(String::class.asKClassName())
            }
        }
    }

    @Test
    fun rawType() {
        runProcessorTest {
            val subject =
                it.processingEnv.getDeclaredType(
                    it.processingEnv.requireTypeElement(List::class),
                    it.processingEnv.requireType(String::class),
                )
            assertThat(subject.asTypeName().java)
                .isEqualTo(
                    ParameterizedTypeName.get(
                        List::class.asJClassName(),
                        String::class.asJClassName(),
                    )
                )
            assertThat(subject.rawType.asTypeName().java).isEqualTo(List::class.asJClassName())
            if (it.isKsp) {
                assertThat(subject.asTypeName().kotlin)
                    .isEqualTo(
                        KClassName("kotlin.collections", "MutableList")
                            .parameterizedBy(String::class.asKClassName())
                    )
                assertThat(subject.rawType.asTypeName().kotlin)
                    .isEqualTo(KClassName("kotlin.collections", "MutableList"))
            }

            val listOfInts =
                it.processingEnv.getDeclaredType(
                    it.processingEnv.requireTypeElement(List::class),
                    it.processingEnv.requireType(Integer::class),
                )
            assertThat(subject.rawType).isEqualTo(listOfInts.rawType)

            val setOfStrings =
                it.processingEnv.getDeclaredType(
                    it.processingEnv.requireTypeElement(Set::class),
                    it.processingEnv.requireType(String::class),
                )
            assertThat(subject.rawType).isNotEqualTo(setOfStrings.rawType)
        }
    }

    @Test
    fun rawTypeSuperType() {
        runProcessorTest(
            sources =
                listOf(
                    Source.java(
                        "test.Subject",
                        """
                        package test;
                        import java.util.HashSet;
                        import java.util.Set;
                        class Subject {
                            Foo rawFoo;
                        }
                        interface Foo<T> extends FooSuper<T> {}
                        interface FooSuper<T> {}
                        """
                            .trimIndent(),
                    )
                )
        ) { invocation ->
            val subject = invocation.processingEnv.requireTypeElement("test.Subject")
            val rawFoo = subject.getDeclaredField("rawFoo")

            assertThat(rawFoo.type.asTypeName())
                .isEqualTo(XClassName.get("test", "Foo").copy(nullable = true))
            assertThat(rawFoo.type.superTypes.map { it.asTypeName() })
                .containsExactly(
                    ANY_OBJECT,
                    // In KSP there's no API for creating java raw KSTypes, so the FooSuper we
                    // create for XType#superTypes is forced to contain type arguments.
                    if (invocation.isKsp) {
                        XClassName.get("test", "FooSuper")
                            .parametrizedBy(ANY_OBJECT.copy(nullable = true))
                    } else {
                        XClassName.get("test", "FooSuper")
                    },
                )
                .inOrder()
        }
    }

    @Test
    fun rawTypeSuperType_singleBounds() {
        runProcessorTest(
            sources =
                listOf(
                    Source.java(
                        "test.Subject",
                        """
                        package test;
                        import java.util.HashSet;
                        import java.util.Set;
                        class Subject {
                            Foo rawFoo;
                        }
                        interface Foo<T extends Bar> extends FooSuper<T> {}
                        interface FooSuper<T> {}
                        interface Bar {}
                        """
                            .trimIndent(),
                    )
                )
        ) { invocation ->
            val subject = invocation.processingEnv.requireTypeElement("test.Subject")
            val rawFoo = subject.getDeclaredField("rawFoo")

            assertThat(rawFoo.type.asTypeName())
                .isEqualTo(XClassName.get("test", "Foo").copy(nullable = true))
            assertThat(rawFoo.type.superTypes.map { it.asTypeName() })
                .containsExactly(
                    ANY_OBJECT,
                    // In KSP there's no API for creating java raw KSTypes, so the FooSuper we
                    // create for XType#superTypes is forced to contain type arguments.
                    if (invocation.isKsp) {
                        XClassName.get("test", "FooSuper")
                            .parametrizedBy(XClassName.get("test", "Bar").copy(nullable = true))
                    } else {
                        XClassName.get("test", "FooSuper")
                    },
                )
                .inOrder()
        }
    }

    @Test
    fun rawTypeSuperType_multipleBounds() {
        runProcessorTest(
            sources =
                listOf(
                    Source.java(
                        "test.Subject",
                        """
                        package test;
                        import java.util.HashSet;
                        import java.util.Set;
                        class Subject {
                            Foo rawFoo;
                        }
                        interface Foo<T extends Bar & Baz> extends FooSuper<T> {}
                        interface FooSuper<T> {}
                        interface Bar {}
                        interface Baz {}
                        """
                            .trimIndent(),
                    )
                )
        ) { invocation ->
            val subject = invocation.processingEnv.requireTypeElement("test.Subject")
            val rawFoo = subject.getDeclaredField("rawFoo")

            assertThat(rawFoo.type.asTypeName())
                .isEqualTo(XClassName.get("test", "Foo").copy(nullable = true))
            assertThat(rawFoo.type.superTypes.map { it.asTypeName() })
                .containsExactly(
                    ANY_OBJECT,
                    // In KSP there's no API for creating java raw KSTypes, so the FooSuper we
                    // create for XType#superTypes is forced to contain type arguments.
                    if (invocation.isKsp) {
                        XClassName.get("test", "FooSuper")
                            .parametrizedBy(XClassName.get("test", "Bar").copy(nullable = true))
                    } else {
                        XClassName.get("test", "FooSuper")
                    },
                )
                .inOrder()
        }
    }

    // Not in KspTypeNamesGoldenTest because KSP and KAPT produce different supertypes for raw Java
    // types: KSP has no API to create raw KSTypes, so it substitutes each type parameter's upper
    // bound (e.g. `PairSuper<Bar, Baz>`), while KAPT/javac return raw `PairSuper` (matching the
    // other `rawTypeSuperType*` tests above).
    @Test
    fun rawTypeSuperType_innerClass() {
        val source =
            Source.java(
                "test.Subject",
                """
                package test;
                class Subject {
                    Outer.Inner rawInner;
                    Outer.InnerNoParams rawInnerNoParams;
                    GenericSubBase<String> genericSubRawBase;
                    GenericSubInner<String> genericSubRawInner;
                    GenericSubInnerNoParams<String> genericSubRawInnerNoParams;
                }
                class SingleBase<A extends Bar> implements SingleSuper<A> {}
                class GenericSubBase<T> extends SingleBase {}
                class GenericSubInner<T> extends Outer.Inner {
                    GenericSubInner(Outer o) {
                        o.super();
                    }
                }
                class GenericSubInnerNoParams<T> extends Outer.InnerNoParams {
                    GenericSubInnerNoParams(Outer o) {
                        o.super();
                    }
                }
                class Outer<A extends Bar> {
                    class Inner<B extends Baz> implements PairSuper<A, B> {}
                    class InnerNoParams implements SingleSuper<A> {}
                }
                interface PairSuper<A, B> {}
                interface SingleSuper<A> {}
                interface Bar {}
                interface Baz {}
                """
                    .trimIndent(),
            )
        fun handler(invocation: XTestInvocation) {
            val subject = invocation.processingEnv.requireTypeElement("test.Subject")
            val rawInner = subject.getDeclaredField("rawInner")
            val rawInnerNoParams = subject.getDeclaredField("rawInnerNoParams")
            val bar = XClassName.get("test", "Bar").copy(nullable = true)
            val baz = XClassName.get("test", "Baz").copy(nullable = true)

            assertThat(rawInner.type.asTypeName())
                .isEqualTo(XClassName.get("test", "Outer", "Inner").copy(nullable = true))
            assertThat(rawInner.type.superTypes.map { it.asTypeName() })
                .containsExactly(
                    ANY_OBJECT,
                    // In KSP there's no API for creating java raw KSTypes, so the PairSuper we
                    // create for XType#superTypes is forced to contain type arguments.
                    if (invocation.isKsp) {
                        XClassName.get("test", "PairSuper").parametrizedBy(bar, baz)
                    } else {
                        XClassName.get("test", "PairSuper")
                    },
                )
                .inOrder()

            assertThat(rawInnerNoParams.type.asTypeName())
                .isEqualTo(XClassName.get("test", "Outer", "InnerNoParams").copy(nullable = true))
            assertThat(rawInnerNoParams.type.superTypes.map { it.asTypeName() })
                .containsExactly(
                    ANY_OBJECT,
                    if (invocation.isKsp) {
                        XClassName.get("test", "SingleSuper").parametrizedBy(bar)
                    } else {
                        XClassName.get("test", "SingleSuper")
                    },
                )
                .inOrder()

            // Generic subclasses extending raw Java supertypes must preserve rawness across
            // supertype argument substitution (avoiding KSP2's `replace(emptyList())` bug).
            val rawBaseSuper =
                subject.getDeclaredField("genericSubRawBase").type.superTypes.single()
            assertThat(rawBaseSuper.asTypeName()).isEqualTo(XClassName.get("test", "SingleBase"))
            assertThat(rawBaseSuper.superTypes.map { it.asTypeName() })
                .containsExactly(
                    ANY_OBJECT,
                    if (invocation.isKsp) {
                        XClassName.get("test", "SingleSuper").parametrizedBy(bar)
                    } else {
                        XClassName.get("test", "SingleSuper")
                    },
                )
                .inOrder()

            val rawInnerSuper =
                subject.getDeclaredField("genericSubRawInner").type.superTypes.single()
            assertThat(rawInnerSuper.asTypeName())
                .isEqualTo(XClassName.get("test", "Outer", "Inner"))
            assertThat(rawInnerSuper.superTypes.map { it.asTypeName() })
                .containsExactly(
                    ANY_OBJECT,
                    if (invocation.isKsp) {
                        XClassName.get("test", "PairSuper").parametrizedBy(bar, baz)
                    } else {
                        XClassName.get("test", "PairSuper")
                    },
                )
                .inOrder()

            val rawInnerNoParamsSuper =
                subject.getDeclaredField("genericSubRawInnerNoParams").type.superTypes.single()
            assertThat(rawInnerNoParamsSuper.asTypeName())
                .isEqualTo(XClassName.get("test", "Outer", "InnerNoParams"))
            assertThat(rawInnerNoParamsSuper.superTypes.map { it.asTypeName() })
                .containsExactly(
                    ANY_OBJECT,
                    if (invocation.isKsp) {
                        XClassName.get("test", "SingleSuper").parametrizedBy(bar)
                    } else {
                        XClassName.get("test", "SingleSuper")
                    },
                )
                .inOrder()
        }
        runProcessorTest(sources = listOf(source), handler = ::handler)
        runProcessorTest(classpath = compileFiles(listOf(source)), handler = ::handler)
    }

    @Test
    fun innerClassElementTypeAndTypeArguments() {
        val kotlinSource =
            Source.kotlin(
                "KotlinOuter.kt",
                """
                package test
                class KotlinOuter<A> {
                    inner class Inner<B>
                    inner class InnerNoParams
                }
                class GrandOuter<A> {
                    inner class MidNoParams {
                        inner class DeepInner<C>
                    }
                }
                class Holder {
                    val ktInner: KotlinOuter<String>.Inner<Int> = TODO()
                    val ktInnerNoParams: KotlinOuter<String>.InnerNoParams = TODO()
                    val javaInner: JavaOuter<String>.JavaInner<Int> = TODO()
                    val javaInnerNoParams: JavaOuter<String>.JavaInnerNoParams = TODO()
                    val javaGrandMidNoParamsDeep: JavaGrand<String>.JavaMidNoParams.JavaDeep<Int> = TODO()
                    val javaGrandMidDeep: JavaGrand<String>.JavaMid<Long>.JavaDeepGeneric<Int> = TODO()
                }
                """
                    .trimIndent(),
            )
        val javaSource =
            Source.java(
                "test.JavaOuter",
                """
                package test;
                public class JavaOuter<A> {
                    public class JavaInner<B> {}
                    public class JavaInnerNoParams {}
                }
                """
                    .trimIndent(),
            )
        val javaGrandSource =
            Source.java(
                "test.JavaGrand",
                """
                package test;
                public class JavaGrand<A> {
                    public class JavaMidNoParams {
                        public class JavaDeep<C> {}
                    }
                    public class JavaMid<B> {
                        public class JavaDeepGeneric<C> {}
                    }
                }
                """
                    .trimIndent(),
            )
        val sources = listOf(kotlinSource, javaSource, javaGrandSource)
        fun handler(invocation: XTestInvocation) {
            val env = invocation.processingEnv
            val elementNames =
                listOf(
                    "test.KotlinOuter.Inner",
                    "test.KotlinOuter.InnerNoParams",
                    "test.JavaOuter.JavaInner",
                    "test.JavaOuter.JavaInnerNoParams",
                    "test.GrandOuter.MidNoParams.DeepInner",
                    "test.JavaGrand.JavaMidNoParams.JavaDeep",
                    "test.JavaGrand.JavaMid.JavaDeepGeneric",
                )
            val actualElementJava = elementNames.associateWith {
                env.requireTypeElement(it).type.asTypeName().java.toString()
            }
            assertThat(actualElementJava)
                .containsExactlyEntriesIn(
                    mapOf(
                        "test.KotlinOuter.Inner" to "test.KotlinOuter<A>.Inner<B>",
                        "test.KotlinOuter.InnerNoParams" to "test.KotlinOuter<A>.InnerNoParams",
                        "test.JavaOuter.JavaInner" to "test.JavaOuter<A>.JavaInner<B>",
                        "test.JavaOuter.JavaInnerNoParams" to "test.JavaOuter<A>.JavaInnerNoParams",
                        "test.GrandOuter.MidNoParams.DeepInner" to
                            "test.GrandOuter<A>.MidNoParams.DeepInner<C>",
                        "test.JavaGrand.JavaMidNoParams.JavaDeep" to
                            "test.JavaGrand<A>.JavaMidNoParams.JavaDeep<C>",
                        "test.JavaGrand.JavaMid.JavaDeepGeneric" to
                            "test.JavaGrand<A>.JavaMid<B>.JavaDeepGeneric<C>",
                    )
                )
            if (invocation.isKsp) {
                val actualElementKotlin = elementNames.associateWith {
                    env.requireTypeElement(it).type.asTypeName().kotlin.toString()
                }
                assertThat(actualElementKotlin)
                    .containsExactlyEntriesIn(
                        mapOf(
                            "test.KotlinOuter.Inner" to "test.KotlinOuter<A>.Inner<B>",
                            "test.KotlinOuter.InnerNoParams" to "test.KotlinOuter<A>.InnerNoParams",
                            "test.JavaOuter.JavaInner" to "test.JavaOuter<A>.JavaInner<B>",
                            "test.JavaOuter.JavaInnerNoParams" to
                                "test.JavaOuter<A>.JavaInnerNoParams",
                            "test.GrandOuter.MidNoParams.DeepInner" to
                                "test.GrandOuter<A>.MidNoParams.DeepInner<C>",
                            "test.JavaGrand.JavaMidNoParams.JavaDeep" to
                                "test.JavaGrand<A>.JavaMidNoParams.JavaDeep<C>",
                            "test.JavaGrand.JavaMid.JavaDeepGeneric" to
                                "test.JavaGrand<A>.JavaMid<B>.JavaDeepGeneric<C>",
                        )
                    )
            }
            val holder = env.requireTypeElement("test.Holder")
            val actualTypeArgs =
                holder.getDeclaredFields().associate { field ->
                    field.name to field.type.typeArguments.map { it.asTypeName().java.toString() }
                }
            assertThat(actualTypeArgs)
                .containsExactlyEntriesIn(
                    mapOf(
                        "ktInner" to listOf("java.lang.Integer"),
                        "ktInnerNoParams" to emptyList(),
                        "javaInner" to listOf("java.lang.Integer"),
                        "javaInnerNoParams" to emptyList(),
                        "javaGrandMidNoParamsDeep" to listOf("java.lang.Integer"),
                        "javaGrandMidDeep" to listOf("java.lang.Integer"),
                    )
                )
            if (invocation.isKsp) {
                assertThat(
                        holder
                            .getDeclaredField("javaGrandMidNoParamsDeep")
                            .type
                            .asTypeName()
                            .kotlin
                            .toString()
                    )
                    .isEqualTo("test.JavaGrand<kotlin.String>.JavaMidNoParams.JavaDeep<kotlin.Int>")
                assertThat(
                        holder
                            .getDeclaredField("javaGrandMidDeep")
                            .type
                            .asTypeName()
                            .kotlin
                            .toString()
                    )
                    .isEqualTo(
                        "test.JavaGrand<kotlin.String>.JavaMid<kotlin.Long>.JavaDeepGeneric<kotlin.Int>"
                    )
            }
        }
        runProcessorTest(sources = sources, handler = ::handler)
        runProcessorTest(classpath = compileFiles(sources), handler = ::handler)
    }

    // Not in KspTypeNamesGoldenTest because JVM generic signatures encode type variables by name
    // only. For cases like `class Outer<T> { inner class Inner<T> : BaseInner() }`, where the inner
    // and outer classes share the same type parameter name `T`, KAPT/javac cannot distinguish the
    // outer `T` from the shadowing inner `T`. They resolve `BaseInner`'s enclosing type to the
    // inner `T` (`Number`), while KSP resolves by symbol and preserves the outer `T` (`Integer`).
    @Test
    fun innerClassShadowedTypeParameterSuperTypes() {
        val kotlinSource =
            Source.kotlin(
                "OuterShadowed.kt",
                """
                package test
                open class BaseClass<X>
                interface Factory<X>
                open class OuterShadowed<T> {
                    open inner class BaseInner : BaseClass<T>()
                    open inner class InnerShadowed<T> : BaseInner(), Factory<T>
                }
                class Holder {
                    val shadowed: OuterShadowed<Int>.InnerShadowed<Number> = TODO()
                }
                """
                    .trimIndent(),
            )
        fun handler(invocation: XTestInvocation) {
            val shadowed =
                invocation.processingEnv
                    .requireTypeElement("test.Holder")
                    .getDeclaredField("shadowed")
                    .type
            val expectedOuterJava =
                if (invocation.isKsp) "java.lang.Integer" else "java.lang.Number"
            assertThat(shadowed.superTypes.map { it.asTypeName().java.toString() })
                .containsExactly(
                    "test.OuterShadowed<$expectedOuterJava>.BaseInner",
                    "test.Factory<java.lang.Number>",
                )
                .inOrder()
            assertThat(shadowed.superTypes[0].superTypes.map { it.asTypeName().java.toString() })
                .containsExactly("test.BaseClass<$expectedOuterJava>")
            if (invocation.isKsp) {
                assertThat(shadowed.superTypes.map { it.asTypeName().kotlin.toString() })
                    .containsExactly(
                        "test.OuterShadowed<kotlin.Int>.BaseInner",
                        "test.Factory<kotlin.Number>",
                    )
                    .inOrder()
                assertThat(
                        shadowed.superTypes[0].superTypes.map { it.asTypeName().kotlin.toString() }
                    )
                    .containsExactly("test.BaseClass<kotlin.Int>")
            }
        }
        runProcessorTest(sources = listOf(kotlinSource), handler = ::handler)
        runProcessorTest(classpath = compileFiles(listOf(kotlinSource)), handler = ::handler)
    }

    @Test
    fun isStar() {
        val javaSource =
            Source.java(
                "test.Usage",
                """
                package test;
                class Usage {
                  Foo<?> fooStar = null;
                  Foo<Bar> fooBar = null;
                  Foo<? extends Object> fooExtendsObject = null;
                  Foo<? extends Bar> fooExtendsBar = null;
                  Foo<? super Bar> fooSuperBar = null;
                }
                interface Foo<T> {}
                interface Bar {}
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "test.Usage.kt",
                """
                package test
                class Usage {
                    val fooStar: Foo<*> = TODO()
                    val fooBar: Foo<Bar> = TODO()
                    val fooExtendsObject: Foo<out Any?> = TODO()
                    val fooExtendsBar: Foo<out Bar> = TODO()
                    val fooSuperBar: Foo<in Bar> = TODO()

                    // For kotlin-specific tests
                    val fooInBar: FooIn<Bar> = TODO()
                    val fooOutBar: FooOut<Bar> = TODO()
                    val fooOutJvmWildcardBar: Foo<@JvmWildcard Bar> = TODO()
                    val jvmSuppressWildcardsFooStar: @JvmSuppressWildcards Foo<*> = TODO()
                }
                interface Foo<T>
                interface FooIn<in T>
                interface FooOut<out T>
                interface Bar
                """
                    .trimIndent(),
            )
        fun runTests(source: Source) {
            runProcessorTest(sources = listOf(source)) { invocation ->
                val usage = invocation.processingEnv.requireTypeElement("test.Usage")

                usage.getDeclaredField("fooStar").type.let { type ->
                    type.typeArguments.single().let { typeArg ->
                        assertThat(typeArg.isStar()).isTrue()
                        assertThat(typeArg.extendsBound()).isNull()
                    }
                }
                usage.getDeclaredField("fooBar").type.let { type ->
                    type.typeArguments.single().let { typeArg ->
                        assertThat(typeArg.isStar()).isFalse()
                        assertThat(typeArg.extendsBound()).isNull()
                    }
                }
                usage.getDeclaredField("fooExtendsObject").type.let { type ->
                    type.typeArguments.single().let { typeArg ->
                        assertThat(typeArg.isStar()).isFalse()
                        assertThat(typeArg.extendsBound()).isNotNull()
                    }
                }
                usage.getDeclaredField("fooExtendsBar").type.let { type ->
                    type.typeArguments.single().let { typeArg ->
                        assertThat(typeArg.isStar()).isFalse()
                        assertThat(typeArg.extendsBound()).isNotNull()
                    }
                }
                usage.getDeclaredField("fooSuperBar").type.let { type ->
                    type.typeArguments.single().let { typeArg ->
                        assertThat(typeArg.isStar()).isFalse()
                        assertThat(typeArg.extendsBound()).isNotNull()
                    }
                }

                // Additional tests that only apply to Kotlin sources
                if (source is Source.KotlinSource) {
                    usage.getDeclaredField("fooInBar").type.let { type ->
                        type.typeArguments.single().let { typeArg ->
                            assertThat(typeArg.isStar()).isFalse()
                            assertThat(typeArg.extendsBound()).isNull()
                        }
                    }
                    usage.getDeclaredField("fooOutBar").type.let { type ->
                        type.typeArguments.single().let { typeArg ->
                            assertThat(typeArg.isStar()).isFalse()
                            assertThat(typeArg.extendsBound()).isNull()
                        }
                    }
                    usage.getDeclaredField("fooOutJvmWildcardBar").type.let { type ->
                        type.typeArguments.single().let { typeArg ->
                            assertThat(typeArg.isStar()).isFalse()
                            assertThat(typeArg.extendsBound()).isNull()
                        }
                    }
                    usage.getDeclaredField("jvmSuppressWildcardsFooStar").type.let { type ->
                        type.typeArguments.single().let { typeArg ->
                            assertThat(typeArg.isStar()).isTrue()
                            assertThat(typeArg.extendsBound()).isNull()
                        }
                    }
                }
            }
        }
        runTests(javaSource)
        runTests(kotlinSource)
    }

    @Test
    fun isKotlinUnit() {
        val kotlinSubject =
            Source.kotlin(
                "Subject.kt",
                """
                class KotlinSubject {
                    suspend fun unitSuspend() {}
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(kotlinSubject)) { invocation ->
            invocation.processingEnv.requireTypeElement("KotlinSubject").let {
                val continuationParam = it.getMethodByJvmName("unitSuspend").parameters.last()
                val typeArg = continuationParam.type.typeArguments.first()
                // KAPT will include the bounds directly whereas in KSP, we use bounds
                // only when resolving the jvm wildcard type.
                if (invocation.isKsp) {
                    // In KSP, continuation should've had no bounds
                    assertThat(typeArg.extendsBound()).isNull()
                } else {
                    // In KAPT, continuation should've had an extends bound
                    assertThat(typeArg.extendsBound()).isNotNull()
                }
                assertThat(typeArg.type.isKotlinUnit()).isTrue()
            }
        }
    }

    @Test
    fun isVoidObject() {
        val javaBase =
            Source.java(
                "JavaInterface",
                """
                import java.lang.Void;
                interface JavaInterface {
                    Void getVoid();
                    Void anotherVoid();
                }
                """
                    .trimIndent(),
            )
        val kotlinSubject =
            Source.kotlin(
                "Subject.kt",
                """
                abstract class KotlinSubject: JavaInterface {
                    fun voidMethod() {}
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(javaBase, kotlinSubject)) { invocation ->
            invocation.processingEnv.requireTypeElement("KotlinSubject").let {
                it.getMethodByJvmName("voidMethod").returnType.let {
                    assertThat(it.isVoidObject()).isFalse()
                    assertThat(it.isVoid()).isTrue()
                    assertThat(it.isKotlinUnit()).isFalse()
                }
                val method = it.getMethodByJvmName("getVoid")
                method.returnType.let {
                    assertThat(it.isVoidObject()).isTrue()
                    assertThat(it.isVoid()).isFalse()
                    assertThat(it.isKotlinUnit()).isFalse()
                }
                it.getMethodByJvmName("anotherVoid").returnType.let {
                    assertThat(it.isVoidObject()).isTrue()
                    assertThat(it.isVoid()).isFalse()
                    assertThat(it.isKotlinUnit()).isFalse()
                }
            }
        }
    }

    @Test
    fun selfReferencingType_kotlin() {
        val src =
            Source.kotlin(
                "Foo.kt",
                """
                class SelfReferencing<T : SelfReferencing<T>> {
                    fun method(sr: SelfReferencing<*>) { TODO() }
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(src)) { invocation ->
            val typeElement = invocation.processingEnv.requireTypeElement("SelfReferencing")
            val parameter = typeElement.getMethodByJvmName("method").parameters.single()
            val expectedTypeStringDump =
                """
                SelfReferencing<T>
                | T
                | > SelfReferencing<T>
                | > | T
                | > | > SelfReferencing<T>
                | > | > | T
                """
                    .trimIndent()
            assertThat(typeElement.type.asTypeName().java.dumpToString(5))
                .isEqualTo(expectedTypeStringDump)
            if (invocation.isKsp) {
                assertThat(typeElement.type.asTypeName().kotlin.dumpToString(5))
                    .isEqualTo(expectedTypeStringDump)
            }
            assertThat(parameter.type.asTypeName().java.dumpToString(5))
                .isEqualTo(
                    """
                    SelfReferencing<?>
                    | ?
                    """
                        .trimIndent()
                )
            if (invocation.isKsp) {
                assertThat(parameter.type.asTypeName().kotlin.dumpToString(5))
                    .isEqualTo(
                        """
                        SelfReferencing<*>
                        | *
                        """
                            .trimIndent()
                    )
            }
        }
    }

    @Test
    fun selfReferencingType_java() {
        val src =
            Source.java(
                "SelfReferencing",
                """
                class SelfReferencing<T extends SelfReferencing<T>> {
                    static void method(SelfReferencing sr) {}
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(src)) { invocation ->
            val typeElement = invocation.processingEnv.requireTypeElement("SelfReferencing")
            val parameter = typeElement.getMethodByJvmName("method").parameters.single()
            val expectedTypeStringDump =
                """
                SelfReferencing<T>
                | T
                | > SelfReferencing<T>
                | > | T
                | > | > SelfReferencing<T>
                | > | > | T
                """
                    .trimIndent()
            assertThat(typeElement.type.asTypeName().java.dumpToString(5))
                .isEqualTo(expectedTypeStringDump)
            if (invocation.isKsp) {
                val expectedTypeStringDumpKotlin =
                    """
                    SelfReferencing<T>
                    | T
                    | > SelfReferencing<T?>?
                    | > | T?
                    | > | > SelfReferencing<T?>?
                    | > | > | T?
                    """
                        .trimIndent()
                assertThat(typeElement.type.asTypeName().kotlin.dumpToString(5))
                    .isEqualTo(expectedTypeStringDumpKotlin)
            }
            assertThat(parameter.type.asTypeName().java.dumpToString(5))
                .isEqualTo("SelfReferencing")
            if (invocation.isKsp) {
                assertThat(parameter.type.asTypeName().kotlin.dumpToString(5))
                    .isEqualTo("SelfReferencing?")
            }
        }
    }

    @Test
    fun multiLevelSelfReferencingType() {
        val src =
            Source.kotlin(
                "Foo.kt",
                """
                open class Node<TX : Node<TX, RX>, RX : Node<RX, TX>> {
                    fun allStar(node : Node<*, *>) { TODO() }
                    fun secondStar(node : Node<TX, *>) { TODO() }
                    fun firstStar(node : Node<*, RX>) { TODO() }
                    fun noStar(node : Node<TX, RX>) { TODO() }
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(src)) { invocation ->
            val nodeElm = invocation.processingEnv.requireTypeElement("Node")
            val expectedStringDump =
                """
                Node<TX, RX>
                | TX
                | > Node<TX, RX>
                | > | TX
                | > | > Node<TX, RX>
                | > | > | TX
                | > | > | RX
                | > | RX
                | > | > Node<RX, TX>
                | > | > | RX
                | > | > | TX
                | RX
                | > Node<RX, TX>
                | > | RX
                | > | > Node<RX, TX>
                | > | > | RX
                | > | > | TX
                | > | TX
                | > | > Node<TX, RX>
                | > | > | TX
                | > | > | RX
                """
                    .trimIndent()
            assertThat(nodeElm.type.asTypeName().java.dumpToString(5)).isEqualTo(expectedStringDump)
            if (invocation.isKsp) {
                assertThat(nodeElm.type.asTypeName().kotlin.dumpToString(5))
                    .isEqualTo(expectedStringDump)
            }
            val expectedStringDumps =
                mapOf(
                    "allStar" to
                        """
                        Node<?, ?>
                        | ?
                        | ?
                        """
                            .trimIndent(),
                    "firstStar" to
                        """
                        Node<?, RX>
                        | ?
                        | RX
                        | > Node<RX, TX>
                        | > | RX
                        | > | > Node<RX, TX>
                        | > | > | RX
                        | > | > | TX
                        | > | TX
                        | > | > Node<TX, RX>
                        | > | > | TX
                        | > | > | RX
                        """
                            .trimIndent(),
                    "secondStar" to
                        """
                        Node<TX, ?>
                        | TX
                        | > Node<TX, RX>
                        | > | TX
                        | > | > Node<TX, RX>
                        | > | > | TX
                        | > | > | RX
                        | > | RX
                        | > | > Node<RX, TX>
                        | > | > | RX
                        | > | > | TX
                        | ?
                        """
                            .trimIndent(),
                    "noStar" to
                        """
                        Node<TX, RX>
                        | TX
                        | > Node<TX, RX>
                        | > | TX
                        | > | > Node<TX, RX>
                        | > | > | TX
                        | > | > | RX
                        | > | RX
                        | > | > Node<RX, TX>
                        | > | > | RX
                        | > | > | TX
                        | RX
                        | > Node<RX, TX>
                        | > | RX
                        | > | > Node<RX, TX>
                        | > | > | RX
                        | > | > | TX
                        | > | TX
                        | > | > Node<TX, RX>
                        | > | > | TX
                        | > | > | RX
                        """
                            .trimIndent(),
                )
            nodeElm
                .getDeclaredMethods()
                .associate { it.name to it.parameters.single().type.asTypeName() }
                .let {
                    assertThat(it.mapValues { entry -> entry.value.java.dumpToString(5) })
                        .containsExactlyEntriesIn(expectedStringDumps)
                    if (invocation.isKsp) {
                        assertThat(it.mapValues { entry -> entry.value.kotlin.dumpToString(5) })
                            .containsExactlyEntriesIn(
                                // Quick replace ? to * to correctly compare with KotlinPoet
                                expectedStringDumps.mapValues { entry ->
                                    entry.value.replace('?', '*')
                                }
                            )
                    }
                }
        }
    }

    @Test
    fun selfReferencing_withGenericClassBounds() {
        val src =
            Source.kotlin(
                "SelfReferencing.kt",
                """
                class SelfReferencing<TX : SelfReferencing<TX, RX>, RX : List<TX>>
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(src)) { invocation ->
            val elm = invocation.processingEnv.requireTypeElement("SelfReferencing")
            val typeDump = elm.type.typeName.dumpToString(5)
            // KSP and Javac diverge here when the generic type parameter in the declaration has
            // variance. This test is kept here to know that the difference is expected.
            // KAPT generates a wildcard for the List<T> from the variance of it. In XProcessing,
            // such resolution is expected to happen at code generation time.
            //
            // This inconsistency is not great but it is fairly complicated to do variance
            // resolution (see: OverrideVarianceResolver.kt) and this level of detail almost
            // never matters.
            if (invocation.isKsp) {
                assertThat(typeDump)
                    .isEqualTo(
                        """
                        SelfReferencing<TX, RX>
                        | TX
                        | > SelfReferencing<TX, RX>
                        | > | TX
                        | > | > SelfReferencing<TX, RX>
                        | > | > | TX
                        | > | > | RX
                        | > | RX
                        | > | > java.util.List<TX>
                        | > | > | TX
                        | RX
                        | > java.util.List<TX>
                        | > | TX
                        | > | > SelfReferencing<TX, RX>
                        | > | > | TX
                        | > | > | RX
                        """
                            .trimIndent()
                    )
            } else {
                assertThat(typeDump)
                    .isEqualTo(
                        """
                        SelfReferencing<TX, RX>
                        | TX
                        | > SelfReferencing<TX, RX>
                        | > | TX
                        | > | > SelfReferencing<TX, RX>
                        | > | > | TX
                        | > | > | RX
                        | > | RX
                        | > | > java.util.List<? extends TX>
                        | > | > | ? extends TX
                        | RX
                        | > java.util.List<? extends TX>
                        | > | ? extends TX
                        """
                            .trimIndent()
                    )
            }
        }
    }

    @Test
    fun selfReferencing_withGeneric() {
        val src =
            Source.kotlin(
                "SelfReferencing.kt",
                """
                class Generic<T>
                class SelfReferencing<TX : SelfReferencing<TX, RX>, RX : Generic<TX>>
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(src)) { invocation ->
            val elm = invocation.processingEnv.requireTypeElement("SelfReferencing")
            val expected =
                """
                SelfReferencing<TX, RX>
                | TX
                | > SelfReferencing<TX, RX>
                | > | TX
                | > | > SelfReferencing<TX, RX>
                | > | > | TX
                | > | > | RX
                | > | RX
                | > | > Generic<TX>
                | > | > | TX
                | RX
                | > Generic<TX>
                | > | TX
                | > | > SelfReferencing<TX, RX>
                | > | > | TX
                | > | > | RX
                """
                    .trimIndent()
            assertThat(elm.type.asTypeName().java.dumpToString(5)).isEqualTo(expected)
            if (invocation.isKsp) {
                assertThat(elm.type.asTypeName().kotlin.dumpToString(5)).isEqualTo(expected)
            }
        }
    }

    /** Repro for b/208207043 */
    @Test
    fun selfReferencing_starProjectedJava() {
        val src =
            Source.kotlin(
                "StyleBuilder.kt",
                """
                class StyleApplier<X, Y>
                class StyleBuilder<out B : StyleBuilder<B, A>, out A : StyleApplier<*, *>>
                class KotlinSubject {
                    fun subject_1(builder: StyleBuilder<*, *>)  {
                    }
                }
                """
                    .trimIndent(),
            )
        val javaSource =
            Source.java(
                "JavaSubject",
                """
                public class JavaSubject {
                    static void subject_1(StyleBuilder<?, ?> builder)  {
                    }
                    static void subject_2(StyleBuilder builder)  {
                    }
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(src, javaSource)) { invocation ->
            val styleApplier = invocation.processingEnv.requireType("StyleApplier")
            val styleBuilder = invocation.processingEnv.requireType("StyleBuilder")
            assertThat(styleApplier.typeName.dumpToString(5))
                .isEqualTo(
                    """
                    StyleApplier<X, Y>
                    | X
                    | Y
                    """
                        .trimIndent()
                )
            // we don't match what kapt generates here so this test is kept here to acknowledge the
            // skew. Otoh, definition of B extending a type that has a type parameter that
            // extends B is very very weird in practice :).
            val bArgSignature =
                if (invocation.isKsp) {
                    "StyleBuilder<B, A>"
                } else {
                    "StyleBuilder<? extends B, ? extends A>"
                }
            assertThat(styleBuilder.typeName.dumpToString(2))
                .isEqualTo(
                    """
                StyleBuilder<B, A>
                | B
                | > $bArgSignature
                | A
                | > StyleApplier<?, ?>
                """
                        .trimIndent()
                )

            val javaSubject = invocation.processingEnv.requireTypeElement("JavaSubject")
            val kotlinSubject = invocation.processingEnv.requireTypeElement("KotlinSubject")
            // detect raw java types properly to be consistent
            assertThat(
                    javaSubject
                        .getMethodByJvmName("subject_2")
                        .parameters
                        .single()
                        .type
                        .typeName
                        .dumpToString(5)
                )
                .isEqualTo("StyleBuilder")

            val javaTypeName =
                javaSubject
                    .getMethodByJvmName("subject_1")
                    .parameters
                    .single()
                    .type
                    .typeName
                    .dumpToString(5)
            val kotlinTypeName =
                kotlinSubject
                    .getMethodByJvmName("subject_1")
                    .parameters
                    .single()
                    .type
                    .typeName
                    .dumpToString(5)
            assertThat(javaTypeName)
                .isEqualTo(
                    """
                    StyleBuilder<?, ?>
                    | ?
                    | ?
                    """
                        .trimIndent()
                )
            assertThat(kotlinTypeName)
                .isEqualTo(
                    """
                    StyleBuilder<?, ?>
                    | ?
                    | ?
                    """
                        .trimIndent()
                )
        }
    }

    /** Reproduces the first bug in b/204415667 */
    @Test
    fun starVarianceInParameter() {
        val libSource =
            Source.kotlin(
                "lib.kt",
                """
                class MyClass<R> {
                    fun setLists(starList: List<*>, rList: List<R>) {}
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(listOf(libSource)) { invocation ->
            val actual =
                invocation.processingEnv
                    .requireTypeElement("MyClass")
                    .getDeclaredMethodByJvmName("setLists")
                    .parameters
                    .associate { it.name to it.type.asTypeName() }
            assertThat(actual["starList"]?.java.toString()).isEqualTo("java.util.List<?>")
            assertThat(actual["rList"]?.java.toString()).isEqualTo("java.util.List<? extends R>")
            if (invocation.isKsp) {
                assertThat(actual["starList"]?.kotlin.toString())
                    .isEqualTo("kotlin.collections.List<*>")
                assertThat(actual["rList"]?.kotlin.toString())
                    .isEqualTo("kotlin.collections.List<R>")
            }
        }
    }

    @Test
    fun superTypes() {
        val libSource =
            Source.kotlin(
                "foo.kt",
                """
                package foo.bar;
                class Baz : MyInterface, AbstractClass<String>() {
                }
                abstract class AbstractClass<T> {}
                interface MyInterface {}
                """
                    .trimIndent(),
            )
        runProcessorTest(listOf(libSource)) { invocation ->
            invocation.processingEnv.requireType("foo.bar.Baz").let {
                val superTypes = it.superTypes
                assertThat(superTypes).hasSize(2)
                val superClass = superTypes.first { type ->
                    type.rawType.toString() == "foo.bar.AbstractClass"
                }
                val superInterface = superTypes.first { type ->
                    type.rawType.toString() == "foo.bar.MyInterface"
                }
                assertThat(superClass.typeArguments).hasSize(1)
                assertThat(superClass.typeArguments[0].asTypeName().java)
                    .isEqualTo(JClassName.get("java.lang", "String"))
                if (invocation.isKsp) {
                    assertThat(superClass.typeArguments[0].asTypeName().kotlin)
                        .isEqualTo(KClassName("kotlin", "String"))
                }
                assertThat(superInterface.typeArguments).isEmpty()
            }
        }
    }

    @Test
    fun arrayTypes() {
        // Used to test both java and kotlin sources.
        fun XTestInvocation.checkArrayTypesTest() {
            val fooElement = processingEnv.requireTypeElement("foo.bar.Foo")
            val barElement = processingEnv.requireTypeElement("foo.bar.Bar")
            val barType = fooElement.getField("bar").type
            val barArrayType = fooElement.getField("barArray").type

            assertThat(barType.typeElement).isEqualTo(barElement)
            assertThat(barType.isArray()).isFalse()
            assertThat(barArrayType.typeElement).isNull()
            assertThat(barArrayType.isArray()).isTrue()
        }

        runProcessorTest(
            listOf(
                Source.java(
                    "foo.bar.Foo",
                    """
                    package foo.bar;
                    class Foo {
                      Bar bar;
                      Bar[] barArray;
                    }
                    class Bar {}
                    """
                        .trimIndent(),
                )
            )
        ) {
            it.checkArrayTypesTest()
        }

        runProcessorTest(
            listOf(
                Source.kotlin(
                    "foo.bar.Foo.kt",
                    """
                    package foo.bar;
                    class Foo {
                      val bar: Bar = TODO()
                      val barArray: Array<Bar> = TODO()
                    }
                    class Bar
                    """
                        .trimIndent(),
                )
            )
        ) {
            it.checkArrayTypesTest()
        }
    }

    @Test
    fun primitiveTypes() {
        fun XTestInvocation.checkPrimitiveType() {
            val fooElement = processingEnv.requireTypeElement("foo.bar.Foo")
            val primitiveType = fooElement.getField("i").type
            assertThat(primitiveType.asTypeName().java).isEqualTo(JTypeName.INT)
            if (isKsp) {
                assertThat(primitiveType.asTypeName().kotlin).isEqualTo(INT)
            }
            assertThat(primitiveType.typeElement).isNull()
        }

        runProcessorTest(
            listOf(
                Source.java(
                    "foo.bar.Foo",
                    """
                    package foo.bar;
                    class Foo {
                      int i;
                    }
                    """
                        .trimIndent(),
                )
            )
        ) {
            it.checkPrimitiveType()
        }

        runProcessorTest(
            listOf(
                Source.kotlin(
                    "foo.bar.Foo.kt",
                    """
                    package foo.bar
                    class Foo {
                      val i: Int = TODO()
                    }
                    """
                        .trimIndent(),
                )
            )
        ) {
            it.checkPrimitiveType()
        }
    }

    @Test
    fun setSuperTypeNames() {
        fun superTypeHierarchy(type: XType, depth: Int = 0): String {
            val sb: StringBuilder = StringBuilder()
            sb.append("${"  ".repeat(depth)}> ${type.typeName}")
            type.superTypes.forEach { sb.append("\n").append(superTypeHierarchy(it, depth + 1)) }
            return sb.toString()
        }

        fun XTestInvocation.checkType() {
            val fooElement = processingEnv.requireTypeElement("test.Foo")
            val method1 = fooElement.getMethodByJvmName("method1")
            val method2 = fooElement.getMethodByJvmName("method2")

            // Check the return types of the unresolved methods
            assertThat(method1.returnType.typeName).isEqualTo(TypeVariableName.get("T1"))
            assertThat(method2.returnType.typeName).isEqualTo(TypeVariableName.get("T2"))

            // Check the return types of the methods resolved into Usage
            val usageElement = processingEnv.requireTypeElement("test.Usage")
            assertThat(method1.asMemberOf(usageElement.type).returnType.typeName.toString())
                .isEqualTo("test.Baz<java.lang.Long, java.lang.Number>")
            assertThat(method2.asMemberOf(usageElement.type).returnType.typeName.toString())
                .isEqualTo("java.lang.Integer")

            // Check the supertypes of the unresolved Foo
            assertThat(superTypeHierarchy(fooElement.type))
                .isEqualTo(
                    """
                    > test.Foo<V1, V2>
                      > java.lang.Object
                      > test.Bar<test.Baz<V1, java.lang.Number>, V2>
                        > java.lang.Object
                        > test.Baz<test.Baz<V1, java.lang.Number>, V2>
                          > java.lang.Object
                    """
                        .trimIndent()
                )

            // Check the supertypes of Foo<Long, Integer>
            assertThat(superTypeHierarchy(usageElement.type))
                .isEqualTo(
                    """
                    > test.Usage
                      > java.lang.Object
                      > test.Foo<java.lang.Long, java.lang.Integer>
                        > java.lang.Object
                        > test.Bar<test.Baz<java.lang.Long, java.lang.Number>, java.lang.Integer>
                          > java.lang.Object
                          > test.Baz<test.Baz<java.lang.Long, java.lang.Number>, java.lang.Integer>
                            > java.lang.Object
                    """
                        .trimIndent()
                )

            // Check the supertypes of Foo<String, Integer>
            val methodFoo = usageElement.getMethodByJvmName("foo")
            assertThat(superTypeHierarchy(methodFoo.returnType))
                .isEqualTo(
                    """
                    > test.Foo<java.lang.String, java.lang.Integer>
                      > java.lang.Object
                      > test.Bar<test.Baz<java.lang.String, java.lang.Number>, java.lang.Integer>
                        > java.lang.Object
                        > test.Baz<test.Baz<java.lang.String, java.lang.Number>, java.lang.Integer>
                          > java.lang.Object
                    """
                        .trimIndent()
                )

            // Check the supertypes of Foo<Double, Integer>
            assertThat(superTypeHierarchy(methodFoo.parameters[0].type))
                .isEqualTo(
                    """
                    > test.Foo<java.lang.Double, java.lang.Integer>
                      > java.lang.Object
                      > test.Bar<test.Baz<java.lang.Double, java.lang.Number>, java.lang.Integer>
                        > java.lang.Object
                        > test.Baz<test.Baz<java.lang.Double, java.lang.Number>, java.lang.Integer>
                          > java.lang.Object
                    """
                        .trimIndent()
                )
        }

        runProcessorTest(
            listOf(
                Source.java(
                    "test.Usage",
                    """
                    package test;
                    interface Usage extends Foo<Long, Integer> {
                        Foo<String, Integer> foo(Foo<Double, Integer> param);
                    }
                    interface Foo<V1, V2 extends Integer> extends Bar<Baz<V1, Number>, V2> {}
                    interface Bar<U1, U2 extends Integer> extends Baz<U1, U2> {}
                    interface Baz<T1, T2 extends Number> {
                        T1 method1();
                        T2 method2();
                    }
                    """
                        .trimIndent(),
                )
            )
        ) {
            it.checkType()
        }

        runProcessorTest(
            listOf(
                Source.kotlin(
                    "test.Usage.kt",
                    """
                    package test
                    interface Usage : Foo<Long, Integer> {
                        fun foo(param: Foo<Double, Integer>): Foo<String, Integer>
                    }
                    interface Foo<V1, V2: Integer> : Bar<Baz<V1, Number>, V2> {}
                    interface Bar<U1, U2: Integer> : Baz<U1, U2> {}
                    interface Baz<T1, T2: Number> {
                        fun method1(): T1
                        fun method2(): T2
                    }
                    """
                        .trimIndent(),
                )
            )
        ) {
            it.checkType()
        }
    }

    @Test
    fun typeArgumentMissingType() {
        class TypeArgumentProcessingStep : XProcessingStep {
            override fun annotations() = setOf("test.Inspect")

            override fun process(
                env: XProcessingEnv,
                elementsByAnnotation: Map<String, Set<XElement>>,
                isLastRound: Boolean,
            ): Set<XElement> {
                val barElement = env.requireTypeElement("test.Bar")
                val missingTypeName = ClassName.get("", "MissingType")
                val barType = barElement.type
                val fooTypeName =
                    ParameterizedTypeName.get(ClassName.get("test", "Foo"), missingTypeName)

                val fooType = barType.superTypes.single()
                assertThat(fooType.typeName).isEqualTo(fooTypeName)
                assertThat(fooType.isError()).isFalse()

                val typeArgument = fooType.typeArguments.single()
                assertThat(typeArgument.type.typeName).isEqualTo(missingTypeName)
                assertThat(typeArgument.type.isError()).isTrue()

                return emptySet()
            }
        }

        val step = TypeArgumentProcessingStep()
        runProcessorTest(
            sources =
                listOf(
                    Source.java(
                        "test.Foo",
                        """
                        package test;
                        @Inspect
                        class Bar extends Foo<MissingType> {}
                        class Foo<T> {}
                        @interface Inspect {}
                        """
                            .trimIndent(),
                    )
                )
        ) { invocation ->
            val elements =
                step.annotations().associateWith { annotation ->
                    invocation.roundEnv
                        .getElementsAnnotatedWith(annotation)
                        .filterIsInstance<XTypeElement>()
                        .toSet()
                }
            step.process(
                env = invocation.processingEnv,
                elementsByAnnotation = elements,
                isLastRound = false,
            )
            invocation.assertCompilationResult {
                hasError()
                hasErrorCount(1)
                hasErrorContaining("cannot find symbol")
            }
        }

        runProcessorTest(
            sources =
                listOf(
                    Source.kotlin(
                        "test.Foo.kt",
                        """
                        package test
                        class Bar : Foo<MissingType>()
                        open class Foo<T>
                        """
                            .trimIndent(),
                    )
                ),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
            createProcessingSteps = { listOf(TypeArgumentProcessingStep()) },
        ) { result ->
            result.hasError()
            result.hasErrorCount(1)
            result.hasErrorContaining("Unresolved reference")
        }
    }

    @Test
    fun wildcardWithMissingType() {
        class WildcardProcessingStep : XProcessingStep {
            override fun annotations() = setOf("test.Inspect")

            override fun process(
                env: XProcessingEnv,
                elementsByAnnotation: Map<String, Set<XElement>>,
                isLastRound: Boolean,
            ): Set<XElement> {
                val missingTypeName = ClassName.get("", "MissingType")
                val wildcardTypeName = WildcardTypeName.subtypeOf(missingTypeName)
                val fooTypeName =
                    ParameterizedTypeName.get(ClassName.get("test", "Foo"), wildcardTypeName)

                val fooElement = env.requireTypeElement("test.Foo")
                val fooType = fooElement.getField("foo").type
                assertThat(fooType.typeName).isEqualTo(fooTypeName)
                assertThat(fooType.isError()).isFalse()

                val wildcardType = fooType.typeArguments.single()
                assertThat(wildcardType.asTypeName().java).isEqualTo(wildcardTypeName)
                assertThat(wildcardType.type.isError()).isTrue()

                assertThat(wildcardType.extendsBound()).isNotNull()
                val errorType = wildcardType.extendsBound()!!
                assertThat(errorType.typeName).isEqualTo(missingTypeName)
                assertThat(errorType.isError()).isTrue()

                return emptySet()
            }
        }

        runProcessorTest(
            sources =
                listOf(
                    Source.java(
                        "test.Foo",
                        """
                        package test;
                        @Inspect
                        class Foo<T> {
                          Foo<? extends MissingType> foo;
                        }
                        @interface Inspect {}
                        """
                            .trimIndent(),
                    )
                ),
            createProcessingSteps = { listOf(WildcardProcessingStep()) },
        ) { result ->
            result.hasError()
            result.hasErrorCount(1)
            result.hasErrorContaining("cannot find symbol")
        }

        runProcessorTest(
            sources =
                listOf(
                    Source.kotlin(
                        "test.Foo.kt",
                        """
                        package test
                        class Foo<T> {
                          val foo: Foo<out MissingType> = TODO()
                        }
                        """
                            .trimIndent(),
                    )
                ),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
            createProcessingSteps = { listOf(WildcardProcessingStep()) },
        ) { result ->
            result.hasError()
            result.hasErrorCount(1)
            result.hasErrorContaining("Unresolved reference")
        }
    }

    @Test
    fun getWildcardType() {
        fun XTestInvocation.checkType(isJavaSrc: Boolean) {
            val usageElement = processingEnv.requireTypeElement("test.Usage")
            val fooElement = processingEnv.requireTypeElement("test.Foo")
            val barType =
                processingEnv.requireType("test.Bar").run {
                    if (isJavaSrc) makeNullable() else makeNonNullable()
                }

            // Test a manually constructed Foo<Bar>
            val fooBarType =
                processingEnv.getDeclaredType(fooElement, barType).run {
                    if (isJavaSrc) makeNullable() else makeNonNullable()
                }
            val fooBarUsageType = usageElement.getDeclaredField("fooBar").type
            assertThat(fooBarUsageType.asTypeName()).isEqualTo(fooBarType.asTypeName())

            // Test a manually constructed Foo<? extends Bar>
            val fooExtendsBarType =
                processingEnv
                    .getDeclaredType(
                        fooElement,
                        processingEnv.getWildcardType(producerExtends = barType),
                    )
                    .run { if (isJavaSrc) makeNullable() else makeNonNullable() }
            val fooExtendsBarUsageType = usageElement.getDeclaredField("fooExtendsBar").type
            assertThat(fooExtendsBarUsageType.asTypeName())
                .isEqualTo(fooExtendsBarType.asTypeName())

            // Test a manually constructed Foo<? super Bar>
            val fooSuperBarType =
                processingEnv
                    .getDeclaredType(
                        fooElement,
                        processingEnv.getWildcardType(consumerSuper = barType),
                    )
                    .run { if (isJavaSrc) makeNullable() else makeNonNullable() }
            val fooSuperBarUsageType = usageElement.getDeclaredField("fooSuperBar").type
            assertThat(fooSuperBarUsageType.asTypeName()).isEqualTo(fooSuperBarType.asTypeName())

            // Test a manually constructed Foo<?>
            val fooUnboundedType =
                processingEnv.getDeclaredType(fooElement, processingEnv.getWildcardType()).run {
                    if (isJavaSrc) makeNullable() else makeNonNullable()
                }
            val fooUnboundedUsageType = usageElement.getDeclaredField("fooUnbounded").type
            assertThat(fooUnboundedType.asTypeName()).isEqualTo(fooUnboundedUsageType.asTypeName())
        }

        runProcessorTest(
            listOf(
                Source.java(
                    "test.Foo",
                    """
                    package test;
                    class Usage {
                      Foo<?> fooUnbounded;
                      Foo<Bar> fooBar;
                      Foo<? extends Bar> fooExtendsBar;
                      Foo<? super Bar> fooSuperBar;
                    }
                    interface Foo<T> {}
                    interface Bar {}
                    """
                        .trimIndent(),
                )
            )
        ) {
            it.checkType(isJavaSrc = true)
        }

        runProcessorTest(
            listOf(
                Source.kotlin(
                    "Usage.kt",
                    """
                    package test
                    class Usage {
                      val fooUnbounded: Foo<*> = TODO()
                      val fooBar: Foo<Bar> = TODO()
                      val fooExtendsBar: Foo<out Bar> = TODO()
                      val fooSuperBar: Foo<in Bar> = TODO()
                    }
                    interface Foo<T>
                    interface Bar
                    """
                        .trimIndent(),
                )
            )
        ) {
            it.checkType(isJavaSrc = false)
        }
    }

    @Test
    fun isTypeVariable() {
        val javaSubject =
            Source.java(
                "test.JavaFoo",
                """
                package test;
                class JavaFoo<T> {
                    T field;
                    T method(T param) {
                        return null;
                    }
                }
                """
                    .trimIndent(),
            )
        val javaImplSubject =
            Source.java(
                "test.JavaFooImpl",
                """
                package test;
                class JavaFooImpl extends JavaFoo<String> {
                }
                """
                    .trimIndent(),
            )
        val kotlinSubject =
            Source.kotlin(
                "Foo.kt",
                """
                package test
                open class KotlinFoo<T> {
                    val field: T = TODO();
                    fun method(param: T): T {
                        TODO()
                    }
                }

                class KotlinFooImpl : KotlinFoo<String>()
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(javaSubject, javaImplSubject, kotlinSubject)) { invocation
            ->
            listOf("test.JavaFoo", "test.KotlinFoo").forEach { fqn ->
                val typeElement = invocation.processingEnv.requireTypeElement(fqn)
                typeElement.getDeclaredField("field").let {
                    assertThat(it.type.isTypeVariable()).isTrue()
                    val asMemberOf =
                        it.asMemberOf(invocation.processingEnv.requireType(fqn + "Impl"))
                    assertThat(asMemberOf.isTypeVariable()).isFalse()
                }
                typeElement.getDeclaredMethodByJvmName("method").let {
                    assertThat(it.returnType.isTypeVariable()).isTrue()
                    assertThat(it.parameters.single().type.isTypeVariable()).isTrue()
                    val asMemberOf =
                        it.asMemberOf(invocation.processingEnv.requireType(fqn + "Impl"))
                    assertThat(asMemberOf.returnType.isTypeVariable()).isFalse()
                    assertThat(asMemberOf.parameterTypes.single().isTypeVariable()).isFalse()
                }
            }
        }
    }

    @Test
    fun typeParameter_extendBound() {
        val src =
            Source.kotlin(
                "Foo.kt",
                """
                class Foo<E> {
                    fun justOneGeneric(): E = TODO()
                    fun listOfGeneric(): List<E> = TODO()
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(src)) {
            val fooTypeElement = it.processingEnv.requireTypeElement("Foo")
            fooTypeElement.getMethodByJvmName("listOfGeneric").returnType.let { type ->
                type.typeArguments.forEach { typeArg ->
                    assertThat(typeArg.extendsBound()).isNull()
                }
            }
        }
    }

    @Test
    fun missingTypes_names() {
        val src =
            Source.kotlin(
                "Foo.kt",
                """
                package test

                class Foo {
                  fun bar(missing: MissingType) = TODO()
                  fun barQualified(missing: bar.MissingType) = TODO()
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(
            sources = listOf(src),
            kotlincArguments =
                listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true"),
        ) {
            val fooTypeElement = it.processingEnv.requireTypeElement("test.Foo")
            fooTypeElement.getMethodByJvmName("bar").parameters.single().let { param ->
                assertThat(param.type.asTypeName()).isEqualTo(XClassName.get("", "MissingType"))
            }
            fooTypeElement.getMethodByJvmName("barQualified").parameters.single().let { param ->
                assertThat(param.type.asTypeName()).isEqualTo(XClassName.get("bar", "MissingType"))
            }
            it.assertCompilationResult { hasErrorContaining("Unresolved reference 'MissingType'") }
        }
    }

    @Test
    fun rawTypeNames() {
        val src =
            Source.java(
                "test.Subject",
                """
                package test;
                import java.util.Set;
                @SuppressWarnings("rawtypes")
                class Subject {
                    Foo foo;
                    Foo<Foo> fooFoo;
                    Foo<Foo<Foo>> fooFooFoo;
                    Bar<Foo, Foo> barFooFoo;
                }
                class Foo<T> {}
                class Bar<T1, T2> {}
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(src)) { invocation ->
            val fooTypeName = XClassName.get("test", "Foo")
            val barTypeName = XClassName.get("test", "Bar")

            fun assertHasTypeName(type: XType, expectedTypeName: XTypeName) {
                assertThat(type.asTypeName()).isEqualTo(expectedTypeName)
            }

            val subject = invocation.processingEnv.requireTypeElement("test.Subject")
            assertHasTypeName(
                type = subject.getDeclaredField("foo").type,
                expectedTypeName = fooTypeName.copy(nullable = true),
            )
            assertHasTypeName(
                type = subject.getDeclaredField("fooFoo").type,
                expectedTypeName =
                    fooTypeName
                        .parametrizedBy(fooTypeName.copy(nullable = true))
                        .copy(nullable = true),
            )
            assertHasTypeName(
                type = subject.getDeclaredField("fooFooFoo").type,
                expectedTypeName =
                    fooTypeName
                        .parametrizedBy(
                            fooTypeName
                                .parametrizedBy(fooTypeName.copy(nullable = true))
                                .copy(nullable = true)
                        )
                        .copy(nullable = true),
            )
            assertHasTypeName(
                type = subject.getDeclaredField("barFooFoo").type,
                expectedTypeName =
                    barTypeName
                        .parametrizedBy(
                            fooTypeName.copy(nullable = true),
                            fooTypeName.copy(nullable = true),
                        )
                        .copy(nullable = true),
            )

            // Test manually wrapping raw type using XProcessingEnv#getDeclaredType()
            subject.getDeclaredField("foo").type.let { foo ->
                val fooTypeElement = invocation.processingEnv.requireTypeElement("test.Foo")
                val fooFoo: XType = invocation.processingEnv.getDeclaredType(fooTypeElement, foo)
                assertHasTypeName(
                    type = fooFoo,
                    expectedTypeName =
                        fooTypeName.parametrizedBy(fooTypeName.copy(nullable = true)),
                )

                val fooFooFoo: XType =
                    invocation.processingEnv.getDeclaredType(fooTypeElement, fooFoo)
                assertHasTypeName(
                    type = fooFooFoo,
                    expectedTypeName =
                        fooTypeName.parametrizedBy(
                            fooTypeName.parametrizedBy(fooTypeName.copy(nullable = true))
                        ),
                )

                val barTypeElement = invocation.processingEnv.requireTypeElement("test.Bar")
                val barFooFoo: XType =
                    invocation.processingEnv.getDeclaredType(barTypeElement, foo, foo)
                assertHasTypeName(
                    type = barFooFoo,
                    expectedTypeName =
                        barTypeName.parametrizedBy(
                            fooTypeName.copy(nullable = true),
                            fooTypeName.copy(nullable = true),
                        ),
                )
            }

            // Test manually unwrapping a type with a raw type argument:
            subject.getDeclaredField("fooFoo").type.let { fooFoo ->
                assertHasTypeName(
                    type = fooFoo.typeArguments.single().type,
                    expectedTypeName = fooTypeName.copy(nullable = true),
                )
            }
            subject.getDeclaredField("barFooFoo").type.let { barFooFoo ->
                assertThat(barFooFoo.typeArguments).hasSize(2)
                assertHasTypeName(
                    type = barFooFoo.typeArguments[0].type,
                    expectedTypeName = fooTypeName.copy(nullable = true),
                )
                assertHasTypeName(
                    type = barFooFoo.typeArguments[1].type,
                    expectedTypeName = fooTypeName.copy(nullable = true),
                )
            }
        }
    }

    @Test
    fun hasAnnotationWithPackage() {
        val kotlinSrc =
            Source.kotlin(
                "KotlinClass.kt",
                """
                package foo.bar
                interface KotlinInterface
                open class KotlinBase
                @Target(AnnotationTarget.TYPE)
                annotation class KotlinAnnotation {
                    @Target(AnnotationTarget.TYPE)
                    annotation class KotlinNestedAnnotation
                }
                class KotlinClass : @KotlinAnnotation.KotlinNestedAnnotation KotlinBase(),
                        @KotlinAnnotation KotlinInterface {
                    inner class KotlinInner : @KotlinAnnotation KotlinInterface
                    class KotlinNested : @KotlinAnnotation KotlinInterface
                }
                """
                    .trimIndent(),
            )
        // KSP can't read nested annotations in Java sources if the filename does not match
        // the outer class.
        val javaAnnotationSource =
            Source.java(
                "foo.bar.JavaAnnotation",
                """
                package foo.bar;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;
                @Target(ElementType.TYPE_USE)
                @interface JavaAnnotation {
                    @Target(ElementType.TYPE_USE)
                    @interface JavaNestedAnnotation {}
                }
                """
                    .trimIndent(),
            )
        val javaSrc =
            Source.java(
                "foo.bar.JavaClass",
                """
                package foo.bar;
                interface JavaInterface {}
                class JavaBase {}
                class JavaClass extends @JavaAnnotation.JavaNestedAnnotation JavaBase
                    implements @JavaAnnotation JavaInterface {}
                """
                    .trimIndent(),
            )
        fun checkKotlin(invocation: XTestInvocation) {
            val kotlinTypeElement =
                invocation.processingEnv.requireTypeElement("foo.bar.KotlinClass")
            kotlinTypeElement.superInterfaces.single().let {
                assertThat(it.getAllAnnotations().single().typeElement.packageName)
                    .isEqualTo("foo.bar")
                assertThat(it.getAllAnnotations().single().typeElement.qualifiedName)
                    .isEqualTo("foo.bar.KotlinAnnotation")

                assertThat(it.hasAnnotationWithPackage("foo.bar.KotlinAnnotation")).isFalse()
                assertThat(it.hasAnnotationWithPackage("foo.bar")).isTrue()
                assertThat(it.hasAnnotationWithPackage("foo")).isFalse()
            }
            kotlinTypeElement.superClass!!.let {
                assertThat(it.getAllAnnotations().single().typeElement.packageName)
                    .isEqualTo("foo.bar")
                assertThat(it.getAllAnnotations().single().typeElement.qualifiedName)
                    .isEqualTo("foo.bar.KotlinAnnotation.KotlinNestedAnnotation")

                assertThat(it.getAllAnnotations().single().typeElement.packageName)
                    .isEqualTo("foo.bar")
                assertThat(it.getAllAnnotations().single().typeElement.qualifiedName)
                    .isEqualTo("foo.bar.KotlinAnnotation.KotlinNestedAnnotation")
            }
        }
        fun checkJava(invocation: XTestInvocation) {
            val javaTypeElement = invocation.processingEnv.requireTypeElement("foo.bar.JavaClass")
            javaTypeElement.superInterfaces.first().let {
                assertThat(it.getAllAnnotations().single().typeElement.packageName)
                    .isEqualTo("foo.bar")
                assertThat(it.getAllAnnotations().single().typeElement.qualifiedName)
                    .isEqualTo("foo.bar.JavaAnnotation")

                assertThat(it.hasAnnotationWithPackage("foo.bar.JavaClass")).isFalse()
                assertThat(it.hasAnnotationWithPackage("foo.bar")).isTrue()
                assertThat(it.hasAnnotationWithPackage("foo")).isFalse()
            }
            javaTypeElement.superClass!!.let {
                assertThat(it.getAllAnnotations().single().typeElement.packageName)
                    .isEqualTo("foo.bar")
                assertThat(it.getAllAnnotations().single().typeElement.qualifiedName)
                    .isEqualTo("foo.bar.JavaAnnotation.JavaNestedAnnotation")

                assertThat(it.hasAnnotationWithPackage("foo.bar.JavaClass")).isFalse()
                assertThat(it.hasAnnotationWithPackage("foo.bar")).isTrue()
                assertThat(it.hasAnnotationWithPackage("foo")).isFalse()
            }
        }
        runProcessorTest(
            sources = listOf(kotlinSrc, javaAnnotationSource, javaSrc),
            handler = {
                checkKotlin(it)
                checkJava(it)
            },
        )
        runProcessorTest(
            classpath = compileFiles(listOf(kotlinSrc)),
            handler = {
                // We can't see type annotations from precompiled Java classes. Skipping it
                // for now: https://github.com/google/ksp/issues/1296
                checkKotlin(it)
            },
        )
    }

    @Test
    fun selfReferenceTypesDoesNotInfinitelyRecurse() {
        fun runTest(src: Source) {
            runProcessorTest(sources = listOf(src)) { invocation ->
                val fooTypeElement = invocation.processingEnv.requireTypeElement("test.Usage")
                val fooType = fooTypeElement.getDeclaredField("foo").type

                assertThat(fooType.asTypeName().java)
                    .isEqualTo(
                        JParameterizedTypeName.get(
                            JClassName.get("test", "Foo"),
                            JWildcardTypeName.subtypeOf(JClassName.OBJECT),
                        )
                    )

                val typeParam = fooType.typeArguments.single()
                assertThat(typeParam.asTypeName().java)
                    .isEqualTo(JWildcardTypeName.subtypeOf(JClassName.OBJECT))

                assertThat(typeParam.extendsBound()).isNull()
            }
        }
        runTest(
            Source.java(
                "test.Usage",
                """
                package test;
                public final class Usage {
                  private final Foo<?> foo = null;
                  private final Foo<? extends Foo<?>> fooExtendsFoo = null;
                }
                abstract class Foo<T extends Foo<T>> {}
                """
                    .trimIndent(),
            )
        )
        runTest(
            Source.kotlin(
                "test.Foo.kt",
                """
                package test
                class Usage {
                    val foo: Foo<*> = TODO()
                    val fooExtendsFoo: Foo<out Foo<*>> = TODO()
                }
                abstract class Foo<T: Foo<T>>
                """
                    .trimIndent(),
            )
        )
    }

    @Test
    fun selfReferenceSuperTypesDoesNotInfinitelyRecurse() {
        val baseInterface =
            Source.java(
                "test.BaseInterface",
                """
                package test;
                public interface BaseInterface<T> {}
                """
                    .trimIndent(),
            )
        val selfReferenceClass =
            Source.java(
                "test.SelfRef",
                """
                package test;
                public abstract class SelfRef<T extends SelfRef<T>> { }
                """
                    .trimIndent(),
            )
        val source =
            Source.java(
                "test.Subject",
                """
                package test;
                public final class Subject implements BaseInterface<SelfRef<?>> { }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(baseInterface, selfReferenceClass, source)) {
            val subject = it.processingEnv.requireTypeElement("test.Subject")
            val superType =
                subject.type.superTypes
                    .map { it.asTypeName() }
                    .filterNot { it == ANY_OBJECT }
                    .single()
            assertThat(superType.java)
                .isEqualTo(
                    JParameterizedTypeName.get(
                        JClassName.get("test", "BaseInterface"),
                        JParameterizedTypeName.get(
                            JClassName.get("test", "SelfRef"),
                            JWildcardTypeName.subtypeOf(JClassName.OBJECT),
                        ),
                    )
                )
        }
    }

    @Test
    fun valueTypes(@TestParameter isPrecompiled: Boolean) {
        val kotlinSrc =
            Source.kotlin(
                "KotlinClass.kt",
                """
                @JvmInline value class PackageName(val value: String)
                class KotlinClass {
                    fun getPackageNames(): Set<PackageName> = emptySet()
                    fun setPackageNames(pkgNames: Set<PackageName>) { }
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(
            sources =
                if (isPrecompiled) {
                    emptyList()
                } else {
                    listOf(kotlinSrc)
                },
            classpath =
                if (isPrecompiled) {
                    compileFiles(listOf(kotlinSrc))
                } else {
                    emptyList()
                },
        ) { invocation ->
            val kotlinElm = invocation.processingEnv.requireTypeElement("KotlinClass")

            kotlinElm.getMethodByJvmName("getPackageNames").apply {
                assertThat(returnType.typeName.toString()).isEqualTo("java.util.Set<PackageName>")
                assertThat(returnType.typeArguments.single().asTypeName().java.toString())
                    .isEqualTo("PackageName")
            }
            kotlinElm.getMethodByJvmName("setPackageNames").apply {
                val paramType = parameters.single().type
                assertThat(paramType.typeName.toString()).isEqualTo("java.util.Set<PackageName>")
                assertThat(paramType.typeArguments.single().asTypeName().java.toString())
                    .isEqualTo("PackageName")
            }
        }
    }

    @Test
    fun jvmTypes(@TestParameter isPrecompiled: Boolean) {
        val kotlinSrc =
            Source.kotlin(
                "KotlinClass.kt",
                """
                @JvmInline value class MyInlineClass(val value: Int)
                @JvmInline value class MyGenericInlineClass<T: Number>(val value: T)
                class KotlinClass {
                    // @JvmName disables name mangling for functions that use inline classes directly
                    // and make them visible to Java:
                    // https://kotlinlang.org/docs/inline-classes.html#calling-from-java-code
                    @JvmName("kotlinValueClassDirectUsage")
                    fun kotlinValueClassDirectUsage(): UInt = TODO()
                    fun kotlinValueClassIndirectUsage(): List<UInt> = TODO()
                    fun kotlinNonValueClassDirectUsage(): String = TODO()
                    fun kotlinNonValueClassIndirectUsage(): List<String> = TODO()
                    @JvmName("kotlinGenericValueClassDirectUsage")
                    fun kotlinGenericValueClassDirectUsage(): Result<Int> = TODO()
                    fun kotlinGenericValueClassIndirectUsage(): List<Result<Int>> = TODO()
                    @JvmName("nonKotlinValueClassDirectUsage")
                    fun nonKotlinValueClassDirectUsage(): MyInlineClass = TODO()
                    fun nonKotlinValueClassIndirectUsage(): List<MyInlineClass> = TODO()
                    @JvmName("nonKotlinGenericValueClassDirectUsage")
                    fun nonKotlinGenericValueClassDirectUsage(): MyGenericInlineClass<Int> = TODO()
                    fun nonKotlinGenericValueClassIndirectUsage(): List<MyGenericInlineClass<Int>> = TODO()
                }
                """
                    .trimIndent(),
            )
        val javaSrc =
            Source.java(
                "JavaClass",
                """
                import java.util.List;
                import kotlin.Result;
                import kotlin.UInt;
                interface JavaClass {
                    UInt inlineClassDirectUsage();
                    List<UInt> inlineClassIndirectUsage();
                    Result<Integer> genericInlineClassDirectUsage();
                    List<Result<Integer>> genericInlineClassIndirectUsage();

                    MyInlineClass customInlineClassDirectUsage();
                    List<MyInlineClass> customInlineClassIndirectUsage();
                    MyGenericInlineClass<Integer> customGenericInlineClassDirectUsage();
                    List<MyGenericInlineClass<Integer>> customGenericInlineClassIndirectUsage();
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(
            sources =
                if (isPrecompiled) {
                    emptyList()
                } else {
                    listOf(kotlinSrc, javaSrc)
                },
            classpath =
                if (isPrecompiled) {
                    compileFiles(listOf(kotlinSrc, javaSrc))
                } else {
                    emptyList()
                },
        ) { invocation ->
            val kotlinElm = invocation.processingEnv.requireTypeElement("KotlinClass")
            kotlinElm.getMethodByJvmName("kotlinValueClassDirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString()).isEqualTo("int")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString()).isEqualTo("kotlin.UInt")
                }
            }
            kotlinElm.getMethodByJvmName("kotlinValueClassIndirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString())
                    .isEqualTo("java.util.List<kotlin.UInt>")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString())
                        .isEqualTo("kotlin.collections.List<kotlin.UInt>")
                }
            }
            kotlinElm.getMethodByJvmName("kotlinNonValueClassDirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString()).isEqualTo("java.lang.String")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString()).isEqualTo("kotlin.String")
                }
            }
            kotlinElm.getMethodByJvmName("kotlinNonValueClassIndirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString())
                    .isEqualTo("java.util.List<java.lang.String>")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString())
                        .isEqualTo("kotlin.collections.List<kotlin.String>")
                }
            }
            kotlinElm.getMethodByJvmName("kotlinGenericValueClassDirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString()).isEqualTo("java.lang.Object")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString())
                        .isEqualTo("kotlin.Result<kotlin.Int>")
                }
            }
            kotlinElm.getMethodByJvmName("kotlinGenericValueClassIndirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString())
                    .isEqualTo("java.util.List<kotlin.Result<java.lang.Integer>>")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString())
                        .isEqualTo("kotlin.collections.List<kotlin.Result<kotlin.Int>>")
                }
            }
            kotlinElm.getMethodByJvmName("nonKotlinValueClassDirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString()).isEqualTo("int")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString()).isEqualTo("MyInlineClass")
                }
            }
            kotlinElm.getMethodByJvmName("nonKotlinValueClassIndirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString())
                    .isEqualTo("java.util.List<MyInlineClass>")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString())
                        .isEqualTo("kotlin.collections.List<MyInlineClass>")
                }
            }
            kotlinElm.getMethodByJvmName("nonKotlinGenericValueClassDirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString()).isEqualTo("java.lang.Number")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString())
                        .isEqualTo("MyGenericInlineClass<kotlin.Int>")
                }
            }
            kotlinElm.getMethodByJvmName("nonKotlinGenericValueClassIndirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString())
                    .isEqualTo("java.util.List<MyGenericInlineClass<java.lang.Integer>>")
                if (invocation.isKsp) {
                    assertThat(returnType.asTypeName().kotlin.toString())
                        .isEqualTo("kotlin.collections.List<MyGenericInlineClass<kotlin.Int>>")
                }
            }

            val javaElm = invocation.processingEnv.requireTypeElement("JavaClass")
            javaElm.getMethodByJvmName("inlineClassDirectUsage").apply {
                if (invocation.isKsp) {
                    // TODO(kuanyingchou): When an inline type is used in Java we shouldn't replace
                    // it with the JVM type.
                    assertThat(returnType.asTypeName().java.toString()).isEqualTo("int")
                } else {
                    assertThat(returnType.asTypeName().java.toString()).isEqualTo("kotlin.UInt")
                }
            }
            javaElm.getMethodByJvmName("inlineClassIndirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString())
                    .isEqualTo("java.util.List<kotlin.UInt>")
            }
            javaElm.getMethodByJvmName("customInlineClassDirectUsage").apply {
                if (invocation.isKsp) {
                    // TODO(kuanyingchou): When an inline type is used in Java we shouldn't replace
                    // it with the JVM type.
                    assertThat(returnType.asTypeName().java.toString()).isEqualTo("int")
                } else {
                    assertThat(returnType.asTypeName().java.toString()).isEqualTo("MyInlineClass")
                }
            }
            javaElm.getMethodByJvmName("customInlineClassIndirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString())
                    .isEqualTo("java.util.List<MyInlineClass>")
            }
            javaElm.getMethodByJvmName("customGenericInlineClassDirectUsage").apply {
                if (invocation.isKsp) {
                    // TODO(kuanyingchou): When an inline type is used in Java we shouldn't replace
                    // it with the JVM type.
                    assertThat(returnType.asTypeName().java.toString())
                        .isEqualTo("java.lang.Number")
                } else {
                    assertThat(returnType.asTypeName().java.toString())
                        .isEqualTo("MyGenericInlineClass<java.lang.Integer>")
                }
            }
            javaElm.getMethodByJvmName("customGenericInlineClassIndirectUsage").apply {
                assertThat(returnType.asTypeName().java.toString())
                    .isEqualTo("java.util.List<MyGenericInlineClass<java.lang.Integer>>")
            }
        }
    }

    @Test
    fun innerTypeNames(@TestParameter isPrecompiled: Boolean) {
        val kotlinSrc =
            Source.kotlin(
                "KotlinOuter.kt",
                """
                class KotlinOuter<T> {
                    inner class Inner<P> {
                        inner class InnerAgain<Q>
                    }
                    inner class InnerWithoutArgs
                }
                class KotlinOuterWithoutArgs {
                    inner class Inner<P> {
                        inner class InnerAgain<Q>
                    }
                    inner class InnerWithoutArgs
                }
                class KotlinClient {
                    fun outer(): KotlinOuter<String> = TODO()
                    fun inner(): KotlinOuter<String>.Inner<Number> = TODO()
                    fun innerAgain(): KotlinOuter<String>.Inner<Number>.InnerAgain<Boolean> = TODO()
                    fun innerWithoutArgs(): KotlinOuter<String>.InnerWithoutArgs = TODO()
                    fun outerWithoutArgs(): KotlinOuterWithoutArgs = TODO()
                    fun innerInOuterWithoutArgs(): KotlinOuterWithoutArgs.Inner<String> = TODO()
                    fun innerAgainInOuterWithoutArgs(): KotlinOuterWithoutArgs.Inner<String>.InnerAgain<Number> = TODO()
                    fun innerWithoutArgsInOuterWithoutArgs(): KotlinOuterWithoutArgs.InnerWithoutArgs = TODO()
                }
                """
                    .trimIndent(),
            )
        val javaSrc =
            Source.java(
                "JavaOuter",
                """
                class JavaOuter<T> {
                    class Nested<P> {
                        class NestedAgain<Q> {}
                        class NestedAgainWithoutArgs {}
                    }
                    class NestedWithoutArgs {}
                }
                class JavaOuterWithoutArgs {
                    class Nested<P> {
                        class NestedAgain<Q> {}
                    }
                    class NestedWithoutArgs {}
                }
                class JavaClient {
                    JavaOuter<String> javaOuter() { throw new RuntimeException("Stub"); }
                    JavaOuter<String>.Nested<Number> nested() { throw new RuntimeException("Stub"); }
                    JavaOuter<String>.Nested<Number>.NestedAgain<Boolean> nestedAgain() { throw new RuntimeException("Stub"); }
                    JavaOuter<String>.Nested<Number>.NestedAgainWithoutArgs nestedAgainWithoutArgs() { throw new RuntimeException("Stub"); }
                    JavaOuter<String>.NestedWithoutArgs nestedWithoutArgs() { throw new RuntimeException("Stub"); }
                    JavaOuter javaOuterRaw() { throw new RuntimeException("Stub"); }
                    JavaOuterWithoutArgs javaOuterWithoutArgs() { throw new RuntimeException("Stub"); }
                    JavaOuterWithoutArgs.Nested<String> nestedInOuterWithoutArgs() { throw new RuntimeException("Stub"); }
                    JavaOuterWithoutArgs.Nested<String>.NestedAgain<Boolean> nestedAgainInOuterWithoutArgs() { throw new RuntimeException("Stub"); }
                    JavaOuterWithoutArgs.NestedWithoutArgs nestedWithoutArgsInOuterWithoutArgs() { throw new RuntimeException("Stub"); }
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(
            sources =
                if (isPrecompiled) {
                    emptyList()
                } else {
                    listOf(kotlinSrc, javaSrc)
                },
            classpath =
                if (isPrecompiled) {
                    compileFiles(listOf(kotlinSrc, javaSrc))
                } else {
                    emptyList()
                },
        ) { invocation ->
            invocation.processingEnv.requireTypeElement("KotlinClient").let { cls ->
                cls.getDeclaredMethodByJvmName("outer").returnType.asTypeName().let { typeName ->
                    assertThat(typeName.java.toString()).isEqualTo("KotlinOuter<java.lang.String>")
                    if (invocation.isKsp) {
                        assertThat(typeName.kotlin.toString())
                            .isEqualTo("KotlinOuter<kotlin.String>")
                    }
                }

                cls.getDeclaredMethodByJvmName("inner").returnType.asTypeName().let { typeName ->
                    assertThat(typeName.java.toString())
                        .isEqualTo("KotlinOuter<java.lang.String>.Inner<java.lang.Number>")
                    if (invocation.isKsp) {
                        assertThat(typeName.kotlin.toString())
                            .isEqualTo("KotlinOuter<kotlin.String>.Inner<kotlin.Number>")
                    }
                }

                cls.getDeclaredMethodByJvmName("innerAgain").returnType.asTypeName().let { typeName
                    ->
                    assertThat(typeName.java.toString())
                        .isEqualTo(
                            "KotlinOuter<java.lang.String>.Inner<java.lang.Number>.InnerAgain<java.lang.Boolean>"
                        )
                    if (invocation.isKsp) {
                        assertThat(typeName.kotlin.toString())
                            .isEqualTo(
                                "KotlinOuter<kotlin.String>.Inner<kotlin.Number>.InnerAgain<kotlin.Boolean>"
                            )
                    }
                }

                cls.getDeclaredMethodByJvmName("innerWithoutArgs").returnType.asTypeName().let {
                    typeName ->
                    assertThat(typeName.java.toString())
                        .isEqualTo("KotlinOuter<java.lang.String>.InnerWithoutArgs")
                    if (invocation.isKsp) {
                        assertThat(typeName.kotlin.toString())
                            .isEqualTo("KotlinOuter<kotlin.String>.InnerWithoutArgs")
                    }
                }

                cls.getDeclaredMethodByJvmName("outerWithoutArgs").returnType.asTypeName().let {
                    typeName ->
                    assertThat(typeName.java.toString()).isEqualTo("KotlinOuterWithoutArgs")
                    if (invocation.isKsp) {
                        assertThat(typeName.kotlin.toString()).isEqualTo("KotlinOuterWithoutArgs")
                    }
                }

                cls.getDeclaredMethodByJvmName("innerInOuterWithoutArgs")
                    .returnType
                    .asTypeName()
                    .let { typeName ->
                        assertThat(typeName.java.toString())
                            .isEqualTo("KotlinOuterWithoutArgs.Inner<java.lang.String>")
                        if (invocation.isKsp) {
                            assertThat(typeName.kotlin.toString())
                                .isEqualTo("KotlinOuterWithoutArgs.Inner<kotlin.String>")
                        }
                    }

                cls.getDeclaredMethodByJvmName("innerAgainInOuterWithoutArgs")
                    .returnType
                    .asTypeName()
                    .let { typeName ->
                        assertThat(typeName.java.toString())
                            .isEqualTo(
                                "KotlinOuterWithoutArgs.Inner<java.lang.String>.InnerAgain<java.lang.Number>"
                            )
                        if (invocation.isKsp) {
                            assertThat(typeName.kotlin.toString())
                                .isEqualTo(
                                    "KotlinOuterWithoutArgs.Inner<kotlin.String>.InnerAgain<kotlin.Number>"
                                )
                        }
                    }

                cls.getDeclaredMethodByJvmName("innerWithoutArgsInOuterWithoutArgs")
                    .returnType
                    .asTypeName()
                    .let { typeName ->
                        assertThat(typeName.java.toString())
                            .isEqualTo("KotlinOuterWithoutArgs.InnerWithoutArgs")
                        if (invocation.isKsp) {
                            assertThat(typeName.kotlin.toString())
                                .isEqualTo("KotlinOuterWithoutArgs.InnerWithoutArgs")
                        }
                    }
            }

            invocation.processingEnv.requireTypeElement("JavaClient").let { cls ->
                cls.getDeclaredMethodByJvmName("javaOuter").returnType.asTypeName().let { typeName
                    ->
                    assertThat(typeName.java.toString()).isEqualTo("JavaOuter<java.lang.String>")
                    if (invocation.isKsp)
                        assertThat(typeName.kotlin.toString())
                            .isEqualTo("JavaOuter<kotlin.String?>?")
                }

                if (!isPrecompiled && invocation.isKsp) {
                    // https://github.com/google/ksp/issues/2066
                } else {
                    cls.getDeclaredMethodByJvmName("nested").returnType.asTypeName().let { typeName
                        ->
                        assertThat(typeName.java.toString())
                            .isEqualTo("JavaOuter<java.lang.String>.Nested<java.lang.Number>")
                        if (invocation.isKsp) {
                            assertThat(typeName.kotlin.toString())
                                .isEqualTo("JavaOuter<kotlin.String?>.Nested<kotlin.Number?>?")
                        }
                    }

                    cls.getDeclaredMethodByJvmName("nestedAgain").returnType.asTypeName().let {
                        typeName ->
                        assertThat(typeName.java.toString())
                            .isEqualTo(
                                "JavaOuter<java.lang.String>.Nested<java.lang.Number>.NestedAgain<java.lang.Boolean>"
                            )
                        if (invocation.isKsp) {
                            assertThat(typeName.kotlin.toString())
                                .isEqualTo(
                                    "JavaOuter<kotlin.String?>.Nested<kotlin.Number?>.NestedAgain<kotlin.Boolean?>?"
                                )
                        }
                    }

                    cls.getDeclaredMethodByJvmName("nestedWithoutArgs")
                        .returnType
                        .asTypeName()
                        .let { typeName ->
                            assertThat(typeName.java.toString())
                                .isEqualTo("JavaOuter<java.lang.String>.NestedWithoutArgs")
                            if (invocation.isKsp) {
                                assertThat(typeName.kotlin.toString())
                                    .isEqualTo("JavaOuter<kotlin.String?>.NestedWithoutArgs?")
                            }
                        }

                    cls.getDeclaredMethodByJvmName("javaOuterRaw").returnType.asTypeName().let {
                        typeName ->
                        assertThat(typeName.java.toString()).isEqualTo("JavaOuter")
                        if (invocation.isKsp) {
                            // TODO: This is wrong as Kotlin doesn't allow raw types, but it's
                            // probably not possible for us to know what type arg to fill when the\
                            // type parameter has multiple bounds.
                            assertThat(typeName.kotlin.toString()).isEqualTo("JavaOuter?")
                        }
                    }

                    cls.getDeclaredMethodByJvmName("javaOuterWithoutArgs")
                        .returnType
                        .asTypeName()
                        .let { typeName ->
                            assertThat(typeName.java.toString()).isEqualTo("JavaOuterWithoutArgs")
                            if (invocation.isKsp) {
                                assertThat(typeName.kotlin.toString())
                                    .isEqualTo("JavaOuterWithoutArgs?")
                            }
                        }

                    cls.getDeclaredMethodByJvmName("nestedInOuterWithoutArgs")
                        .returnType
                        .asTypeName()
                        .let { typeName ->
                            assertThat(typeName.java.toString())
                                .isEqualTo("JavaOuterWithoutArgs.Nested<java.lang.String>")
                            if (invocation.isKsp) {
                                assertThat(typeName.kotlin.toString())
                                    .isEqualTo("JavaOuterWithoutArgs.Nested<kotlin.String?>?")
                            }
                        }
                    cls.getDeclaredMethodByJvmName("nestedAgainInOuterWithoutArgs")
                        .returnType
                        .asTypeName()
                        .let { typeName ->
                            assertThat(typeName.java.toString())
                                .isEqualTo(
                                    "JavaOuterWithoutArgs.Nested<java.lang.String>.NestedAgain<java.lang.Boolean>"
                                )
                            if (invocation.isKsp) {
                                assertThat(typeName.kotlin.toString())
                                    .isEqualTo(
                                        "JavaOuterWithoutArgs.Nested<kotlin.String?>.NestedAgain<kotlin.Boolean?>?"
                                    )
                            }
                        }
                    cls.getDeclaredMethodByJvmName("nestedWithoutArgsInOuterWithoutArgs")
                        .returnType
                        .asTypeName()
                        .let { typeName ->
                            assertThat(typeName.java.toString())
                                .isEqualTo("JavaOuterWithoutArgs.NestedWithoutArgs")
                            if (invocation.isKsp) {
                                assertThat(typeName.kotlin.toString())
                                    .isEqualTo("JavaOuterWithoutArgs.NestedWithoutArgs?")
                            }
                        }
                    cls.getDeclaredMethodByJvmName("nestedAgainWithoutArgs")
                        .returnType
                        .asTypeName()
                        .let { typeName ->
                            assertThat(typeName.java.toString())
                                .isEqualTo(
                                    "JavaOuter<java.lang.String>.Nested<java.lang.Number>.NestedAgainWithoutArgs"
                                )
                            if (invocation.isKsp) {
                                assertThat(typeName.kotlin.toString())
                                    .isEqualTo(
                                        "JavaOuter<kotlin.String?>.Nested<kotlin.Number?>.NestedAgainWithoutArgs?"
                                    )
                            }
                        }
                }
            }
        }
    }

    @Test
    fun unwrappedType_typeArgumentVariance() {
        val source =
            Source.kotlin(
                "test.Subject.kt",
                """
                package test
                interface Foo
                interface Subject {
                    // The parameter tests List<? extends Foo> and return type to tests List<Foo>.
                    fun method(param: List<Foo>): List<Foo> = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(sources = listOf(source)) { invocation ->
            val env = invocation.processingEnv
            val subject = env.requireTypeElement("test.Subject")
            val method = subject.getDeclaredMethodByJvmName("method")
            val returnType = method.returnType
            val paramType = method.parameters.single().type
            val returnTypeArg = returnType.typeArguments.single()
            val paramTypeArg = paramType.typeArguments.single()

            val foo = XClassName.get("test", "Foo")
            val listFoo = XTypeName.LIST.parametrizedBy(foo)
            // For the parameter, test that only the java TypeName extends foo
            val javaExtendsFoo =
                XTypeName(java = XTypeName.getProducerExtendsName(foo).java, kotlin = foo.kotlin)
            val javaListExtendsFoo = XTypeName.LIST.parametrizedBy(javaExtendsFoo)

            // Assert Type
            assertThat(returnType.asTypeName()).isEqualTo(listFoo)
            assertThat(paramType.asTypeName()).isEqualTo(javaListExtendsFoo)

            // 2. Assert Type Argument
            assertThat(returnTypeArg.asTypeName()).isEqualTo(foo)
            assertThat(paramTypeArg.asTypeName()).isEqualTo(javaExtendsFoo)

            // 3. Assert Type Argument Type (strips bounds)
            assertThat(returnTypeArg.type.asTypeName()).isEqualTo(foo)
            assertThat(paramTypeArg.type.asTypeName()).isEqualTo(foo)
        }
    }

    @Test
    fun wrappedType_typeArgumentVariance() {
        val source =
            Source.kotlin(
                "test.Subject.kt",
                """
                package test
                interface Foo
                interface Subject {
                    fun method(param: List<Foo>): List<Foo> = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(sources = listOf(source)) { invocation ->
            val env = invocation.processingEnv
            val subject = env.requireTypeElement("test.Subject")
            val method = subject.getDeclaredMethodByJvmName("method")
            val returnType = method.returnType
            val paramType = method.parameters.single().type

            val foo = XClassName.get("test", "Foo")
            val listFoo = XTypeName.LIST.parametrizedBy(foo)
            // For the parameter, test that only the java TypeName extends foo
            val javaExtendsFoo =
                XTypeName(java = XTypeName.getProducerExtendsName(foo).java, kotlin = foo.kotlin)
            val javaListExtendsFoo = XTypeName.LIST.parametrizedBy(javaExtendsFoo)

            // Programmatically create List<List<Foo>>
            fun wrapInList(valueType: XType): XType {
                val list = env.requireTypeElement(XTypeName.LIST)
                return env.getDeclaredType(list, valueType)
            }

            // Assert the nested explicit type name is preserved!
            assertThat(wrapInList(returnType).asTypeName())
                .isEqualTo(XTypeName.LIST.parametrizedBy(listFoo))
            assertThat(wrapInList(paramType).asTypeName())
                .isEqualTo(XTypeName.LIST.parametrizedBy(javaListExtendsFoo))
        }
    }

    @Test
    fun wrappedTypeArgument_typeArgumentVariance() {
        val source =
            Source.kotlin(
                "test.Subject.kt",
                """
                package test
                interface Foo
                interface Subject {
                    fun method(param: List<Foo>): List<Foo> = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(sources = listOf(source)) { invocation ->
            val env = invocation.processingEnv
            val subject = env.requireTypeElement("test.Subject")
            val method = subject.getDeclaredMethodByJvmName("method")
            val returnType = method.returnType
            val paramType = method.parameters.single().type

            val foo = XClassName.get("test", "Foo")
            val listFoo = XTypeName.LIST.parametrizedBy(foo)
            val extendsFoo =
                XTypeName(java = XTypeName.getProducerExtendsName(foo).java, kotlin = foo.kotlin)
            val listExtendsFoo = XTypeName.LIST.parametrizedBy(extendsFoo)

            // Programmatically create List<List<Foo>>
            fun wrapInList(valueType: XTypeArgument): XTypeName {
                val list = env.requireTypeElement(XTypeName.LIST)
                return env.getDeclaredType(list, valueType).asTypeName()
            }

            // Expected: List<List<Foo>>
            val listListFoo = XTypeName.LIST.parametrizedBy(listFoo)
            assertThat(wrapInList(env.createTypeArgument(returnType, XVariance.INVARIANT)))
                .isEqualTo(listListFoo)

            // Expected: List<List<? extends Foo>>
            val listListExtendsFoo = XTypeName.LIST.parametrizedBy(listExtendsFoo)
            assertThat(wrapInList(env.createTypeArgument(paramType, XVariance.INVARIANT)))
                .isEqualTo(listListExtendsFoo)

            // Expected: List<? extends List<Foo>>
            val listExtendsListFoo =
                XTypeName.LIST.parametrizedBy(XTypeName.getProducerExtendsName(listFoo))
            assertThat(wrapInList(env.createTypeArgument(returnType, XVariance.OUT)))
                .isEqualTo(listExtendsListFoo)

            // Expected: List<? extends List<? extends Foo>>
            val listExtendsListExtendsFoo =
                XTypeName.LIST.parametrizedBy(XTypeName.getProducerExtendsName(listExtendsFoo))
            assertThat(wrapInList(env.createTypeArgument(paramType, XVariance.OUT)))
                .isEqualTo(listExtendsListExtendsFoo)
        }
    }

    @Test
    fun wildcard_typeArgumentVariance() {
        val source =
            Source.kotlin(
                "test.Subject.kt",
                """
                package test
                interface Foo
                interface Subject {
                    fun method(param: List<Foo>): List<Foo> = TODO()
                }
                """
                    .trimIndent(),
            )

        runProcessorTest(sources = listOf(source)) { invocation ->
            val env = invocation.processingEnv
            val subject = env.requireTypeElement("test.Subject")
            val method = subject.getDeclaredMethodByJvmName("method")
            val returnType = method.returnType
            val paramType = method.parameters.single().type

            val foo = XClassName.get("test", "Foo")
            val listFoo = XTypeName.LIST.parametrizedBy(foo)
            val extendsFoo =
                XTypeName(java = XTypeName.getProducerExtendsName(foo).java, kotlin = foo.kotlin)
            val listExtendsFoo = XTypeName.LIST.parametrizedBy(extendsFoo)

            // Expected: `? extends List<Foo>`
            val extendsListFoo = XTypeName.getProducerExtendsName(listFoo)
            assertThat(env.getWildcardType(producerExtends = returnType).asTypeName())
                .isEqualTo(extendsListFoo)
            assertThat(env.createTypeArgument(returnType, XVariance.OUT).asTypeName())
                .isEqualTo(extendsListFoo)

            // Expected: `? extends List<? extends Foo>`
            val extendsListExtendsFoo = XTypeName.getProducerExtendsName(listExtendsFoo)
            assertThat(env.getWildcardType(producerExtends = paramType).asTypeName())
                .isEqualTo(extendsListExtendsFoo)
            assertThat(env.createTypeArgument(paramType, XVariance.OUT).asTypeName())
                .isEqualTo(extendsListExtendsFoo)

            // Expected: `? super List<Foo>`
            val superListFoo = XTypeName.getConsumerSuperName(listFoo)
            assertThat(env.getWildcardType(consumerSuper = returnType).asTypeName())
                .isEqualTo(superListFoo)
            assertThat(env.createTypeArgument(returnType, XVariance.IN).asTypeName())
                .isEqualTo(superListFoo)

            // Expected: `? super List<? extends Foo>`
            val superListExtendsFoo = XTypeName.getConsumerSuperName(listExtendsFoo)
            assertThat(env.getWildcardType(consumerSuper = paramType).asTypeName())
                .isEqualTo(superListExtendsFoo)
            assertThat(env.createTypeArgument(paramType, XVariance.IN).asTypeName())
                .isEqualTo(superListExtendsFoo)

            // Expected: ?
            assertThat(env.getWildcardType().asTypeName()).isEqualTo(XTypeName.ANY_WILDCARD)
        }
    }

    @Test
    fun valueClassGenericErasure_typeArguments() {
        val source =
            Source.kotlin(
                "test/Subject.kt",
                """
                package test
                @JvmInline value class Box<T>(val value: T)
                interface Subject {
                    fun method(): Box<String>
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(source)) { invocation ->
            val subject = invocation.processingEnv.requireTypeElement("test.Subject")
            if (invocation.isKsp) {
                assertThat(subject.getDeclaredMethods()).hasSize(1)
                val boxType = subject.getDeclaredMethods().single().returnType

                // XType.typeArguments should still return the Kotlin argument (String)
                val anyNullable = ANY_OBJECT.copy(nullable = true)
                val boxString = XClassName.get("test", "Box").parametrizedBy(XTypeName.STRING)
                assertThat(boxType.asTypeName())
                    .isEqualTo(XTypeName(java = anyNullable.java, kotlin = boxString.kotlin))
                assertThat(boxType.typeArguments.single().asTypeName()).isEqualTo(XTypeName.STRING)

                // XTypeName.typeArguments should be null due to JVM erasure mismatch
                assertThat(boxType.asTypeName().typeArguments).isNull()
            } else {
                assertThat(subject.getDeclaredMethods()).isEmpty()
            }
        }
    }

    @Test
    fun primitiveArrayType() {
        runProcessorTest { invocation ->
            val booleanType = invocation.processingEnv.requireType(XTypeName.PRIMITIVE_BOOLEAN)
            assertThat(booleanType.asTypeName()).isEqualTo(XTypeName.PRIMITIVE_BOOLEAN)
            assertThat(invocation.processingEnv.getArrayType(booleanType).asTypeName())
                .isEqualTo(XTypeName.getArrayName(XTypeName.PRIMITIVE_BOOLEAN))
        }
    }

    @Test
    fun primitiveTypeArgumentToBoxedArrayType() {
        runProcessorTest { invocation ->
            val booleanTypeArgument =
                invocation.processingEnv.createTypeArgument(
                    invocation.processingEnv.requireType(XTypeName.PRIMITIVE_BOOLEAN),
                    XVariance.INVARIANT,
                )
            assertThat(booleanTypeArgument.asTypeName()).isEqualTo(XTypeName.BOXED_BOOLEAN)
            assertThat(invocation.processingEnv.getArrayType(booleanTypeArgument).asTypeName())
                .isEqualTo(XTypeName.getArrayName(XTypeName.BOXED_BOOLEAN))

            val boxedBooleanTypeArgument =
                invocation.processingEnv.createTypeArgument(
                    booleanTypeArgument.type.boxed(),
                    booleanTypeArgument.variance,
                )
            assertThat(boxedBooleanTypeArgument.asTypeName()).isEqualTo(XTypeName.BOXED_BOOLEAN)

            val boxedBooleanArrayType =
                invocation.processingEnv.getArrayType(boxedBooleanTypeArgument)
            assertThat(boxedBooleanArrayType.asTypeName())
                .isEqualTo(XTypeName.getArrayName(XTypeName.BOXED_BOOLEAN))
        }
    }

    @Test
    fun supertypes_interfaceBeforeSuperClass() {
        val kotlinSource =
            Source.kotlin(
                "test/Subject.kt",
                """
                package test
                open class BaseClass
                interface MyInterface
                class Subject : MyInterface, BaseClass()
                """
                    .trimIndent(),
            )
        runProcessorTest(
            sources = listOf(kotlinSource),
            kotlincArguments = ENABLE_CORRECT_ERROR_TYPES,
        ) { invocation ->
            val subject = invocation.processingEnv.requireTypeElement("test.Subject")
            val baseClass = invocation.processingEnv.requireTypeElement("test.BaseClass")
            val myInterface = invocation.processingEnv.requireTypeElement("test.MyInterface")

            assertThat(subject.type.superTypes.map { it.asTypeName() })
                .containsExactly(baseClass.asClassName(), myInterface.asClassName())
                .inOrder()
            assertThat(subject.superClass?.asTypeName()).isEqualTo(baseClass.asClassName())
            assertThat(subject.superInterfaces.map { it.asTypeName() })
                .containsExactly(myInterface.asClassName())
                .inOrder()
        }
    }

    @Test
    fun supertypes_unresolvedInterfaceBeforeSuperclass() {
        val kotlinSource =
            Source.kotlin(
                "test/Subject.kt",
                """
                package test
                open class BaseClass
                class Subject : UnresolvedInterface, BaseClass()
                """
                    .trimIndent(),
            )
        runProcessorTest(
            sources = listOf(kotlinSource),
            kotlincArguments = ENABLE_CORRECT_ERROR_TYPES,
        ) { invocation ->
            // We expect the compilation to fail due to the unresolved type.
            invocation.assertCompilationResult { compilationDidFail() }

            val subject = invocation.processingEnv.requireTypeElement("test.Subject")
            val baseClass = invocation.processingEnv.requireTypeElement("test.BaseClass")
            val unresolvedInterface = XClassName.get("", "UnresolvedInterface")

            assertThat(subject.type.superTypes.map { it.asTypeName() })
                .containsExactly(baseClass.asClassName())
                .inOrder()
            assertThat(subject.superClass?.asTypeName()).isEqualTo(baseClass.asClassName())
            assertThat(subject.superInterfaces.map { it.asTypeName() })
                .containsExactly(unresolvedInterface)
                .inOrder()
        }
    }

    @Test
    fun supertypes_unresolvedInterfaceWithBaseClass() {
        val kotlinSource =
            Source.kotlin(
                "test/Subject.kt",
                """
                package test
                open class BaseClass
                class Subject : BaseClass(), UnresolvedInterface
                """
                    .trimIndent(),
            )
        val javaSource =
            Source.java(
                "test.Subject",
                """
                package test;
                class BaseClass {}
                class Subject extends BaseClass implements UnresolvedInterface {}
                """
                    .trimIndent(),
            )
        listOf(javaSource, kotlinSource).forEach { source ->
            runProcessorTest(
                sources = listOf(source),
                kotlincArguments = ENABLE_CORRECT_ERROR_TYPES,
            ) { invocation ->
                // We expect the compilation to fail due to the unresolved type.
                invocation.assertCompilationResult { compilationDidFail() }

                val subject = invocation.processingEnv.requireTypeElement("test.Subject")
                val baseClass = invocation.processingEnv.requireTypeElement("test.BaseClass")
                val unresolvedTypeName = XClassName.get("", "UnresolvedInterface")

                assertThat(subject.type.superTypes.map { it.asTypeName() })
                    .containsExactly(baseClass.asClassName())
                    .inOrder()
                assertThat(subject.superClass?.asTypeName()).isEqualTo(baseClass.asClassName())
                assertThat(subject.superInterfaces.map { it.asTypeName() })
                    .containsExactly(unresolvedTypeName)
                    .inOrder()
            }
        }
    }

    @Test
    fun supertypes_unresolvedBaseClassWithInterface() {
        val kotlinSource =
            Source.kotlin(
                "test/Subject.kt",
                """
                package test
                interface MyInterface
                class Subject : UnresolvedBaseClass(), MyInterface
                """
                    .trimIndent(),
            )
        val javaSource =
            Source.java(
                "test.Subject",
                """
                package test;
                interface MyInterface {}
                class Subject extends UnresolvedBaseClass implements MyInterface {}
                """
                    .trimIndent(),
            )
        listOf(javaSource, kotlinSource).forEach { source ->
            runProcessorTest(
                sources = listOf(source),
                kotlincArguments = ENABLE_CORRECT_ERROR_TYPES,
            ) { invocation ->
                // We expect the compilation to fail due to the unresolved type.
                invocation.assertCompilationResult { compilationDidFail() }

                val subject = invocation.processingEnv.requireTypeElement("test.Subject")
                val myInterface = invocation.processingEnv.requireTypeElement("test.MyInterface")
                val unresolvedBaseClassName = XClassName.get("", "UnresolvedBaseClass")

                assertThat(subject.type.superTypes.map { it.asTypeName() })
                    .containsExactly(unresolvedBaseClassName, myInterface.asClassName())
                    .inOrder()
                assertThat(subject.superClass?.asTypeName()).isEqualTo(unresolvedBaseClassName)
                assertThat(subject.superInterfaces.map { it.asTypeName() })
                    .containsExactly(myInterface.asClassName())
                    .inOrder()
            }
        }
    }

    @Test
    fun superTypes_classWithUnresolvedInterfaceAndNoSuperclass() {
        val javaSource =
            Source.java(
                "test.Subject",
                """
                package test;
                interface Interface1 {}
                interface Interface2 {}
                class Subject implements UnresolvedInterface, Interface1, Interface2 {}
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "test/Subject.kt",
                """
                package test
                interface Interface1
                interface Interface2
                class Subject : UnresolvedInterface, Interface1, Interface2
                """
                    .trimIndent(),
            )
        listOf(javaSource, kotlinSource).forEach { source ->
            runProcessorTest(
                sources = listOf(source),
                kotlincArguments = ENABLE_CORRECT_ERROR_TYPES,
            ) { invocation ->
                // We expect the compilation to fail due to the unresolved type.
                invocation.assertCompilationResult { compilationDidFail() }

                val subject = invocation.processingEnv.requireTypeElement("test.Subject")
                val interface1 = invocation.processingEnv.requireTypeElement("test.Interface1")
                val interface2 = invocation.processingEnv.requireTypeElement("test.Interface2")
                val unresolvedInterface = XClassName.get("", "UnresolvedInterface")
                val isKapt = source is Source.KotlinSource && !invocation.isKsp

                // Note: KSP doesn't distinguish between 'UnresolvedType()' (i.e. superclass) and
                // 'UnresolvedType' (i.e. superinterface) usages, but KAPT does. Thus, in KSP we
                // always treat the first error type as a super class.
                assertThat(subject.type.superTypes.map { it.asTypeName() })
                    .containsExactly(
                        if (invocation.isKsp) unresolvedInterface else ANY_OBJECT,
                        interface1.asClassName(),
                        interface2.asClassName(),
                    )
                    .inOrder()
                assertThat(subject.superClass?.asTypeName())
                    .isEqualTo(if (invocation.isKsp) unresolvedInterface else ANY_OBJECT)
                assertThat(subject.superInterfaces.map { it.asTypeName() })
                    .containsExactlyElementsIn(
                        buildList {
                            if (!invocation.isKsp && !isKapt) {
                                add(unresolvedInterface)
                            }
                            add(interface1.asClassName())
                            add(interface2.asClassName())
                            if (isKapt) {
                                add(unresolvedInterface)
                            }
                        }
                    )
                    .inOrder()
            }
        }
    }

    @Test
    fun superTypes_interfaceWithUnresolvedInterface() {
        val javaSource =
            Source.java(
                "test.Subject",
                """
                package test;
                interface Interface1 {}
                interface Interface2 {}
                interface Subject extends UnresolvedInterface, Interface1, Interface2 {}
                """
                    .trimIndent(),
            )
        val kotlinSource =
            Source.kotlin(
                "test/Subject.kt",
                """
                package test
                interface Interface1
                interface Interface2
                interface Subject : UnresolvedInterface, Interface1, Interface2
                """
                    .trimIndent(),
            )
        listOf(javaSource, kotlinSource).forEach { source ->
            runProcessorTest(
                sources = listOf(source),
                kotlincArguments = ENABLE_CORRECT_ERROR_TYPES,
            ) { invocation ->
                // We expect the compilation to fail due to the unresolved type.
                invocation.assertCompilationResult { compilationDidFail() }

                val subject = invocation.processingEnv.requireTypeElement("test.Subject")
                val interface1 = invocation.processingEnv.requireTypeElement("test.Interface1")
                val interface2 = invocation.processingEnv.requireTypeElement("test.Interface2")
                val unresolvedTypeName = XClassName.get("", "UnresolvedInterface")
                val isKapt = source is Source.KotlinSource && !invocation.isKsp

                assertThat(subject.type.superTypes.map { it.asTypeName() })
                    .containsExactly(ANY_OBJECT, interface1.asClassName(), interface2.asClassName())
                    .inOrder()
                assertThat(subject.superClass?.asTypeName()).isNull()
                assertThat(subject.superInterfaces.map { it.asTypeName() })
                    .containsExactlyElementsIn(
                        buildList {
                            if (isKapt) {
                                add(interface1.asClassName())
                                add(interface2.asClassName())
                                add(unresolvedTypeName)
                            } else {
                                add(unresolvedTypeName)
                                add(interface1.asClassName())
                                add(interface2.asClassName())
                            }
                        }
                    )
                    .inOrder()
            }
        }
    }

    @Test
    fun supertypes_multipleSuperclasses() {
        val kotlinSource =
            Source.kotlin(
                "test/Subject.kt",
                """
                package test
                open class BaseClass1
                open class BaseClass2
                interface Interface1
                interface Interface2
                class Subject : BaseClass1(), BaseClass2(), Interface1, Interface2
                """
                    .trimIndent(),
            )
        runProcessorTest(
            sources = listOf(kotlinSource),
            kotlincArguments = ENABLE_CORRECT_ERROR_TYPES,
        ) { invocation ->
            // We expect the compilation to fail due to the unresolved type.
            invocation.assertCompilationResult { compilationDidFail() }

            val subject = invocation.processingEnv.requireTypeElement("test.Subject")
            val baseClass1 = invocation.processingEnv.requireTypeElement("test.BaseClass1")
            val interface1 = invocation.processingEnv.requireTypeElement("test.Interface1")
            val interface2 = invocation.processingEnv.requireTypeElement("test.Interface2")

            if (invocation.isKsp) {
                val expectedErrorMessage =
                    "There are multiple valid super classes defined in test.Subject: " +
                        "[test.BaseClass1, test.BaseClass2]"
                assertThrows<IllegalStateException> { subject.type.superTypes }
                    .hasMessageThat()
                    .contains(expectedErrorMessage)
                assertThrows<IllegalStateException> { subject.superClass }
                    .hasMessageThat()
                    .contains(expectedErrorMessage)
            } else {
                // KAPT can't detect multiple super classes, it just elides the additional ones.
                assertThat(subject.type.superTypes.map { it.asTypeName() })
                    .containsExactlyElementsIn(
                        buildList {
                            add(baseClass1.asClassName())
                            add(interface1.asClassName())
                            add(interface2.asClassName())
                        }
                    )
                    .inOrder()
                assertThat(subject.superClass?.asTypeName()).isEqualTo(baseClass1.asClassName())
            }
            assertThat(subject.superInterfaces.map { it.asTypeName() })
                .containsExactly(interface1.asClassName(), interface2.asClassName())
                .inOrder()
        }
    }

    // Not in KspTypeNamesGoldenTest because existing bugs cause KAPT/KSP type name mismatches on
    // other subjects when calling asMemberOf() on supertypes:
    // 1. Wildcard resolution is skipped for Java supertypes implemented in Kotlin.
    // 2. KSP2's asMemberOf cache drops type annotations such as @JvmSuppressWildcards.
    // Move this into KspTypeNamesGoldenTest once those existing bugs are fixed.
    @Test
    fun memberAsMemberOfSuperType() {
        val kotlinSource =
            Source.kotlin(
                "Subject.kt",
                """
                package test
                interface MyInterface
                open class Base<T> {
                    open fun getList(): List<T> = TODO()
                    open fun takeList(list: List<T>) {}
                    open fun getT(): T = TODO()
                    open fun takeT(t: T) {}
                }
                class Sub : Base<List<MyInterface>>()
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(kotlinSource)) { invocation ->
            val base = invocation.processingEnv.requireTypeElement("test.Base")
            val sub = invocation.processingEnv.requireTypeElement("test.Sub")
            val superClass = sub.superClass!!
            fun XTypeName.withJavaExtends() =
                XTypeName(java = JWildcardTypeName.subtypeOf(java), kotlin = kotlin)

            val myInterface = XClassName.get("test", "MyInterface")
            val listOfExtendsInterface =
                XTypeName.LIST.parametrizedBy(myInterface.withJavaExtends())

            val actual =
                mapOf(
                    "getList" to
                        base
                            .getDeclaredMethodByJvmName("getList")
                            .asMemberOf(superClass)
                            .returnType
                            .asTypeName(),
                    "takeList" to
                        base
                            .getDeclaredMethodByJvmName("takeList")
                            .asMemberOf(superClass)
                            .parameterTypes
                            .single()
                            .asTypeName(),
                    "getT" to
                        base
                            .getDeclaredMethodByJvmName("getT")
                            .asMemberOf(superClass)
                            .returnType
                            .asTypeName(),
                    "takeT" to
                        base
                            .getDeclaredMethodByJvmName("takeT")
                            .asMemberOf(superClass)
                            .parameterTypes
                            .single()
                            .asTypeName(),
                )
            assertThat(actual)
                .containsExactlyEntriesIn(
                    mapOf(
                        "getList" to XTypeName.LIST.parametrizedBy(listOfExtendsInterface),
                        "takeList" to
                            XTypeName.LIST.parametrizedBy(listOfExtendsInterface.withJavaExtends()),
                        "getT" to listOfExtendsInterface,
                        "takeT" to listOfExtendsInterface,
                    )
                )
        }
    }

    // Not in KspTypeNamesGoldenTest because an existing javac bug causes KAPT/KSP type name
    // mismatches on these inputs: javac's Types.directSupertypes() emits nested wildcards (e.g.
    // `? extends ? super`), while KSP collapses them into valid Java wildcards. This test also
    // verifies KSP Kotlin type names and unwrapped XVariance, which KspTypeNamesGoldenTest does
    // not compare.
    @Test
    fun superTypesWithNestedWildcardSubstitution() {
        val kotlinSource =
            Source.kotlin(
                "Subject.kt",
                """
                package test
                class Box<T>
                class Consumer<in E>
                class OuterOut<out A> {
                    inner class Inner<B>
                }
                open class Base<T>
                open class SubList<T> : Base<List<T>>()
                open class SubConsumer<T> : Base<Consumer<T>>()
                open class SubOuterOut<T> : Base<OuterOut<T>.Inner<String>>()
                open class SubOut<T> : Base<Box<out T>>()
                open class SubIn<T> : Base<Box<in T>>()
                class Holder {
                    val listInString: SubList<in String> = TODO()
                    val listOutString: SubList<out String> = TODO()
                    val consumerOutString: SubConsumer<out String> = TODO()
                    val consumerInString: SubConsumer<in String> = TODO()
                    val outerOutInString: SubOuterOut<in String> = TODO()
                    val outerOutOutString: SubOuterOut<out String> = TODO()
                    val inInNumber: SubIn<in Number> = TODO()
                    val inOutNumber: SubIn<out Number> = TODO()
                    val outInNumber: SubOut<in Number> = TODO()
                }
                """
                    .trimIndent(),
            )
        runProcessorTest(sources = listOf(kotlinSource)) { invocation ->
            val holder = invocation.processingEnv.requireTypeElement("test.Holder")
            val superTypesByField =
                holder.getDeclaredFields().associate { field ->
                    field.name to field.type.superTypes.single()
                }
            val actualJava = superTypesByField.mapValues { (_, t) ->
                t.asTypeName().java.toString()
            }
            val expectedJava =
                if (invocation.isKsp) {
                    mapOf(
                        "listInString" to "test.Base<java.util.List<?>>",
                        "listOutString" to "test.Base<java.util.List<? extends java.lang.String>>",
                        "consumerOutString" to "test.Base<test.Consumer<?>>",
                        "consumerInString" to "test.Base<test.Consumer<? super java.lang.String>>",
                        "outerOutInString" to "test.Base<test.OuterOut<?>.Inner<java.lang.String>>",
                        "outerOutOutString" to
                            "test.Base<test.OuterOut<? extends java.lang.String>.Inner<java.lang.String>>",
                        "inInNumber" to "test.Base<test.Box<? super java.lang.Number>>",
                        "inOutNumber" to "test.Base<test.Box<?>>",
                        "outInNumber" to "test.Base<test.Box<?>>",
                    )
                } else {
                    mapOf(
                        "listInString" to
                            "test.Base<java.util.List<? extends ? super java.lang.String>>",
                        "listOutString" to "test.Base<java.util.List<? extends java.lang.String>>",
                        "consumerOutString" to
                            "test.Base<test.Consumer<? super ? extends java.lang.String>>",
                        "consumerInString" to
                            "test.Base<test.Consumer<? super ? super java.lang.String>>",
                        "outerOutInString" to
                            "test.Base<test.OuterOut<? extends ? super java.lang.String>.Inner<java.lang.String>>",
                        "outerOutOutString" to
                            "test.Base<test.OuterOut<? extends java.lang.String>.Inner<java.lang.String>>",
                        "inInNumber" to "test.Base<test.Box<? super ? super java.lang.Number>>",
                        "inOutNumber" to "test.Base<test.Box<? super ? extends java.lang.Number>>",
                        "outInNumber" to "test.Base<test.Box<? extends ? super java.lang.Number>>",
                    )
                }
            assertThat(actualJava).containsExactlyEntriesIn(expectedJava)
            if (invocation.isKsp) {
                val actualKotlin = superTypesByField.mapValues { (_, t) ->
                    val innerArg = t.typeArguments.single().type.typeArguments.single()
                    t.asTypeName().kotlin.toString() to innerArg.variance
                }
                assertThat(actualKotlin)
                    .containsExactlyEntriesIn(
                        mapOf(
                            "listInString" to
                                ("test.Base<kotlin.collections.List<*>>" to XVariance.STAR),
                            "listOutString" to
                                ("test.Base<kotlin.collections.List<kotlin.String>>" to
                                    XVariance.INVARIANT),
                            "consumerOutString" to
                                ("test.Base<test.Consumer<*>>" to XVariance.STAR),
                            "consumerInString" to
                                ("test.Base<test.Consumer<kotlin.String>>" to XVariance.INVARIANT),
                            "outerOutInString" to
                                ("test.Base<test.OuterOut<*>.Inner<kotlin.String>>" to
                                    XVariance.INVARIANT),
                            "outerOutOutString" to
                                ("test.Base<test.OuterOut<kotlin.String>.Inner<kotlin.String>>" to
                                    XVariance.INVARIANT),
                            "inInNumber" to
                                ("test.Base<test.Box<in kotlin.Number>>" to XVariance.IN),
                            "inOutNumber" to ("test.Base<test.Box<*>>" to XVariance.STAR),
                            "outInNumber" to ("test.Base<test.Box<*>>" to XVariance.STAR),
                        )
                    )
                assertThat(
                        superTypesByField
                            .getValue("outerOutInString")
                            .typeArguments
                            .single()
                            .type
                            .toKS()
                            .arguments[1]
                            .variance
                    )
                    .isEqualTo(Variance.STAR)
                assertThat(
                        superTypesByField
                            .getValue("outerOutOutString")
                            .typeArguments
                            .single()
                            .type
                            .toKS()
                            .arguments[1]
                            .variance
                    )
                    .isEqualTo(Variance.INVARIANT)
            }
        }
    }

    companion object {
        val ENABLE_CORRECT_ERROR_TYPES =
            listOf("-P", "plugin:org.jetbrains.kotlin.kapt3:correctErrorTypes=true")
    }
}
