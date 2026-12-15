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

import androidx.compose.remote.generator.codegen.CppGenerator
import androidx.compose.remote.generator.codegen.RustGenerator
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteSerializationCodeGeneratorCliAndBazelTest {

    @get:Rule val tempFolder: TemporaryFolder = TemporaryFolder()

    private fun invokeCli(vararg args: String): Triple<Int, String, String> {
        val outBuf = ByteArrayOutputStream()
        val errBuf = ByteArrayOutputStream()
        val exitCode =
            RemoteSerializationCodeGenerator.runCli(
                args = arrayOf(*args),
                out = PrintStream(outBuf, true, StandardCharsets.UTF_8.name()),
                err = PrintStream(errBuf, true, StandardCharsets.UTF_8.name()),
            )
        return Triple(
            exitCode,
            outBuf.toString(StandardCharsets.UTF_8.name()),
            errBuf.toString(StandardCharsets.UTF_8.name()),
        )
    }

    private fun locateGeneratorProjectDir(): File {
        val candidates =
            listOf(
                File("."),
                File("compose/remote/remote-generator"),
                File("../remote-generator"),
            )
        return candidates.first { File(it, "bazel/defs.bzl").isFile }
    }

    @Test
    fun testCliGeneratesAllLanguagesAndIsDeterministic() {
        val expectedExtensionsByLanguage =
            mapOf(
                "cpp" to setOf("h", "cpp"),
                "rust" to setOf("rs"),
                "python" to setOf("py"),
                "swift" to setOf("swift"),
                "typescript" to setOf("ts"),
            )
        assertEquals(
            "Expected extensions map must cover all CLI languages",
            RemoteSerializationCodeGenerator.LANGUAGE_NAMES.keys,
            expectedExtensionsByLanguage.keys,
        )

        val tmpDir = tempFolder.newFolder("rc_cli_all_langs_test").toPath()
        for ((lang, expectedExtensions) in expectedExtensionsByLanguage) {
            val out1 = tmpDir.resolve("equals/$lang")
            val (code1, _, err1) =
                invokeCli("--language=$lang", "--output-dir=${out1.toAbsolutePath()}")
            assertEquals("CLI failed for $lang: $err1", 0, code1)
            assertEquals("", err1)

            val generatedFiles1 =
                out1.toFile().listFiles()?.filter { it.isFile }?.map { it.name }?.toSet().orEmpty()
            assertTrue("Expected generated files for $lang", generatedFiles1.isNotEmpty())
            val actualExtensions1 = generatedFiles1.map { File(it).extension }.toSet()
            assertEquals(
                "Unexpected generated file extensions for $lang (files=$generatedFiles1)",
                expectedExtensions,
                actualExtensions1,
            )

            // Separate-token form and uppercase language name must emit byte-identical output.
            val out2 = tmpDir.resolve("separate/$lang")
            val (code2, _, err2) =
                invokeCli(
                    "--language",
                    lang.uppercase(Locale.ROOT),
                    "--output-dir",
                    out2.toAbsolutePath().toString(),
                )
            assertEquals("CLI failed for separate flags ($lang): $err2", 0, code2)

            val generatedFiles2 =
                out2.toFile().listFiles()?.filter { it.isFile }?.map { it.name }?.toSet().orEmpty()
            assertEquals(
                "Generated file set for $lang must match across flag forms",
                generatedFiles1,
                generatedFiles2,
            )

            for (fileName in generatedFiles1) {
                val bytes1 = Files.readAllBytes(out1.resolve(fileName))
                val bytes2 = Files.readAllBytes(out2.resolve(fileName))
                assertTrue("Generated file $fileName should be non-empty", bytes1.isNotEmpty())
                assertArrayEquals(
                    "Generated output for $lang/$fileName must be deterministic",
                    bytes1,
                    bytes2,
                )
            }
        }
    }

    @Test
    fun testCliHelpAndErrorHandling() {
        val (helpCode, helpOut, helpErr) = invokeCli("--help")
        assertEquals(0, helpCode)
        assertTrue(helpOut.contains("--language=<lang>"))
        assertTrue(helpOut.contains("--output-dir=<dir>"))
        assertEquals("", helpErr)

        val (shortHelpCode, shortHelpOut, _) = invokeCli("-h")
        assertEquals(0, shortHelpCode)
        assertTrue(shortHelpOut.contains("Usage:"))

        val tmpDir = tempFolder.newFolder("rc_cli_err_test").toPath()
        val outArg = tmpDir.resolve("out").toString()

        val (missingLangCode, _, missingLangErr) = invokeCli("--output-dir=$outArg")
        assertEquals(1, missingLangCode)
        assertTrue(missingLangErr.contains("Missing required --language"))

        val (missingOutCode, _, missingOutErr) = invokeCli("--language=cpp")
        assertEquals(1, missingOutCode)
        assertTrue(missingOutErr.contains("Missing required --output-dir"))

        val (badLangCode, _, badLangErr) = invokeCli("--language=cobol", "--output-dir=$outArg")
        assertEquals(1, badLangCode)
        assertTrue(badLangErr.contains("Unsupported language 'cobol'"))

        val (unknownArgCode, _, unknownArgErr) =
            invokeCli("--language=cpp", "--output-dir=$outArg", "--bogus")
        assertEquals(1, unknownArgCode)
        assertTrue(unknownArgErr.contains("Unknown argument: --bogus"))

        val (dupLangCode, _, dupLangErr) =
            invokeCli("--language=cpp", "--language=rust", "--output-dir=$outArg")
        assertEquals(1, dupLangCode)
        assertTrue(dupLangErr.contains("Duplicate --language"))

        val (dupOutCode, _, dupOutErr) =
            invokeCli("--language=cpp", "--output-dir=$outArg", "--output-dir=$outArg")
        assertEquals(1, dupOutCode)
        assertTrue(dupOutErr.contains("Duplicate --output-dir"))

        val (danglingLangCode, _, danglingLangErr) = invokeCli("--language")
        assertEquals(1, danglingLangCode)
        assertTrue(danglingLangErr.contains("Missing value for --language"))

        val (danglingOutCode, _, danglingOutErr) = invokeCli("--output-dir")
        assertEquals(1, danglingOutCode)
        assertTrue(danglingOutErr.contains("Missing value for --output-dir"))

        val blockingFile = Files.writeString(tmpDir.resolve("not_a_dir"), "occupied")
        val (ioErrCode, _, ioErrMsg) =
            invokeCli("--language=python", "--output-dir=${blockingFile.toAbsolutePath()}")
        assertEquals(1, ioErrCode)
        assertTrue(ioErrMsg.contains("Failed to generate python bindings"))

        val (invalidPathCode, _, invalidPathErr) =
            invokeCli("--language=python", "--output-dir=bad\u0000path")
        assertEquals(1, invalidPathCode)
        assertTrue(invalidPathErr.contains("Invalid --output-dir"))
    }

    @Test
    fun testMainInProcessSuccessHelpAndFailure() {
        val tmpDir = tempFolder.newFolder("rc_main_in_process_test").toPath()
        val originalOut = System.out
        val originalErr = System.err
        val originalExitHandler = RemoteSerializationCodeGenerator.exitHandler

        fun invokeMainCaptured(vararg args: String): Triple<Int?, String, String> {
            val outBuf = ByteArrayOutputStream()
            val errBuf = ByteArrayOutputStream()
            var exitCode: Int? = null
            System.setOut(PrintStream(outBuf, true, StandardCharsets.UTF_8.name()))
            System.setErr(PrintStream(errBuf, true, StandardCharsets.UTF_8.name()))
            RemoteSerializationCodeGenerator.exitHandler = { code -> exitCode = code }
            try {
                RemoteSerializationCodeGenerator.main(arrayOf(*args))
            } finally {
                RemoteSerializationCodeGenerator.exitHandler = originalExitHandler
                System.setOut(originalOut)
                System.setErr(originalErr)
            }
            return Triple(
                exitCode,
                outBuf.toString(StandardCharsets.UTF_8.name()),
                errBuf.toString(StandardCharsets.UTF_8.name()),
            )
        }

        // Success path: generates files and returns without invoking exitHandler.
        val outDir = tmpDir.resolve("python")
        val (okExit, okOut, okErr) =
            invokeMainCaptured("--language=python", "--output-dir=${outDir.toAbsolutePath()}")
        assertEquals("main() should not exit on success", null, okExit)
        assertEquals("", okOut)
        assertEquals("", okErr)
        val pyFiles = outDir.toFile().listFiles()?.filter { it.isFile }.orEmpty()
        assertEquals(setOf("py"), pyFiles.map { it.extension }.toSet())
        assertTrue("Generated Python file must be non-empty", pyFiles.all { it.length() > 0 })

        // Help path: prints usage to stdout and returns without invoking exitHandler.
        val (helpExit, helpOut, helpErr) = invokeMainCaptured("--help")
        assertEquals("main(--help) should not exit non-zero", null, helpExit)
        assertTrue(helpOut.contains("Usage:"))
        assertEquals("", helpErr)

        // Error path: prints error + usage to stderr and invokes exitHandler with code 1.
        val (errExit, errOut, errErr) =
            invokeMainCaptured("--language=invalid", "--output-dir=${tmpDir.resolve("bad")}")
        assertEquals("main() should exit with code 1 on invalid language", 1, errExit)
        assertEquals("", errOut)
        assertTrue(errErr.contains("Unsupported language 'invalid'"))

        val (missingExit, _, missingErr) = invokeMainCaptured()
        assertEquals("main() should exit with code 1 when flags are missing", 1, missingExit)
        assertTrue(missingErr.contains("Missing required --language"))
    }

    @Test
    fun testCliSubprocessInvocation() {
        val javaBin = File(System.getProperty("java.home"), "bin/java")
        Assume.assumeTrue("java binary not found", javaBin.isFile && javaBin.canExecute())

        val classpath = System.getProperty("java.class.path")
        val mainClass = RemoteSerializationCodeGenerator::class.java.name
        val tmpDir = tempFolder.newFolder("rc_cli_subprocess_test").toPath()

        val outDir = tmpDir.resolve("cpp")
        val okProc =
            ProcessBuilder(
                    javaBin.absolutePath,
                    "-cp",
                    classpath,
                    mainClass,
                    "--language",
                    "cpp",
                    "--output-dir",
                    outDir.toAbsolutePath().toString(),
                )
                .redirectErrorStream(true)
                .start()
        val okOutput = okProc.inputStream.bufferedReader().readText()
        assertTrue("CLI subprocess timed out", okProc.waitFor(30, TimeUnit.SECONDS))
        assertEquals("CLI subprocess failed:\n$okOutput", 0, okProc.exitValue())
        val cppFiles = outDir.toFile().listFiles()?.filter { it.isFile }.orEmpty()
        assertEquals(setOf("h", "cpp"), cppFiles.map { it.extension }.toSet())
        assertTrue("All generated C++ files must be non-empty", cppFiles.all { it.length() > 0 })

        val helpProc =
            ProcessBuilder(javaBin.absolutePath, "-cp", classpath, mainClass, "--help").start()
        val helpStdout = helpProc.inputStream.bufferedReader().readText()
        val helpStderr = helpProc.errorStream.bufferedReader().readText()
        assertTrue("Help CLI subprocess timed out", helpProc.waitFor(30, TimeUnit.SECONDS))
        assertEquals("Help CLI subprocess failed:\n$helpStderr", 0, helpProc.exitValue())
        assertTrue(helpStdout.contains("Usage:"))
        assertTrue(helpStdout.contains("--language=<lang>"))
        assertFalse(
            "Unexpected error output on stderr:\n$helpStderr",
            helpStderr.contains("Error:"),
        )

        val failProc =
            ProcessBuilder(
                    javaBin.absolutePath,
                    "-cp",
                    classpath,
                    mainClass,
                    "--language=invalid",
                    "--output-dir=${tmpDir.resolve("bad")}",
                )
                .redirectErrorStream(true)
                .start()
        val failOutput = failProc.inputStream.bufferedReader().readText()
        assertTrue("Error CLI subprocess timed out", failProc.waitFor(30, TimeUnit.SECONDS))
        assertNotEquals(
            "Expected non-zero exit code for invalid language",
            0,
            failProc.exitValue(),
        )
        assertTrue(failOutput.contains("Unsupported language 'invalid'"))
    }

    @Test
    fun testBazelDefsStayInSyncWithGenerator() {
        val projectDir = locateGeneratorProjectDir()
        val defsFile = File(projectDir, "bazel/defs.bzl")
        val buildFile = File(projectDir, "BUILD.bazel")
        val moduleFile = File(projectDir, "MODULE.bazel")
        val bazelIgnoreFile = File(projectDir, ".bazelignore")
        assertTrue("Missing bazel/defs.bzl", defsFile.isFile)
        assertTrue("Missing BUILD.bazel", buildFile.isFile)
        assertTrue("Missing MODULE.bazel", moduleFile.isFile)
        assertTrue("Missing .bazelignore", bazelIgnoreFile.isFile)
        assertTrue(
            ".bazelignore must exclude examples workspace",
            bazelIgnoreFile.readLines().any { it.trim() == "examples" },
        )

        val defsText = defsFile.readText()
        val buildText = buildFile.readText()
        val moduleText = moduleFile.readText()

        // Main class constant matches RemoteSerializationCodeGenerator JVM name.
        val expectedMainClassLine =
            "GENERATOR_MAIN_CLASS = \"${RemoteSerializationCodeGenerator::class.java.name}\""
        assertTrue(
            "bazel/defs.bzl must declare $expectedMainClassLine",
            defsText.contains(expectedMainClassLine),
        )

        // Root MODULE.bazel sets compatibility_level and avoids pulling language rulesets.
        assertTrue(
            "MODULE.bazel should declare compatibility_level = 1",
            moduleText.contains("compatibility_level = 1"),
        )
        assertTrue(
            "MODULE.bazel should depend on bazel_skylib for bzl_library",
            moduleText.contains("\"bazel_skylib\""),
        )
        for (forbiddenDep in
            listOf("aspect_rules_ts", "rules_cc", "rules_python", "rules_rust", "rules_swift")) {
            assertFalse(
                "Root MODULE.bazel must not depend on language ruleset $forbiddenDep",
                moduleText.contains("\"$forbiddenDep\""),
            )
        }

        // All .bzl files under bazel/ are exported, have bzl_library targets, and have no external
        // @rules_* loads.
        val bzlFiles =
            File(projectDir, "bazel")
                .listFiles { f -> f.isFile && f.name.endsWith(".bzl") }
                ?.sortedBy { it.name }
                .orEmpty()
        assertTrue("Expected .bzl files under bazel/", bzlFiles.isNotEmpty())
        for (bzlFile in bzlFiles) {
            val bzlRelPath = "bazel/${bzlFile.name}"
            assertTrue(
                "BUILD.bazel must export $bzlRelPath",
                buildText.contains("\"$bzlRelPath\""),
            )
            val bzlLibName = "${bzlFile.nameWithoutExtension}_bzl"
            assertTrue(
                "BUILD.bazel must declare bzl_library target $bzlLibName",
                buildText.contains("name = \"$bzlLibName\""),
            )
            val bzlText = bzlFile.readText()
            assertFalse(
                "$bzlRelPath must not load external @rules_* or @aspect_rules_* repositories",
                bzlText.contains("load(\"@"),
            )
        }

        // Declared LANGUAGE_OUTPUTS and LANGUAGE_OUTPUT_GROUPS match actual generated files.
        val languageOutputs = parseStarlarkStringListMap(defsText, "LANGUAGE_OUTPUTS")
        assertEquals(
            "LANGUAGE_OUTPUTS keys must match CLI language names",
            RemoteSerializationCodeGenerator.LANGUAGE_NAMES.keys,
            languageOutputs.keys,
        )

        val tmpDir = tempFolder.newFolder("rc_bazel_sync_test").toPath()
        for ((langName, langId) in RemoteSerializationCodeGenerator.LANGUAGE_NAMES) {
            val outDir = tmpDir.resolve(langName)
            RemoteSerializationCodeGenerator.generate(langId, outDir)
            val actualFiles = outDir.toFile().list()?.toSet().orEmpty()
            assertEquals(
                "LANGUAGE_OUTPUTS[\"$langName\"] in bazel/defs.bzl out of sync with generator",
                actualFiles,
                languageOutputs[langName]?.toSet(),
            )
        }

        val outputGroups = parseStarlarkNestedListMap(defsText, "LANGUAGE_OUTPUT_GROUPS")
        assertEquals(languageOutputs.keys, outputGroups.keys)
        for ((lang, groups) in outputGroups) {
            val allGroupFiles = groups.values.flatten().toSet()
            assertEquals(
                "LANGUAGE_OUTPUT_GROUPS[\"$lang\"] must cover LANGUAGE_OUTPUTS[\"$lang\"]",
                languageOutputs[lang]?.toSet(),
                allGroupFiles,
            )
        }

        // Profile defines/cfgs in bazel/defs.bzl match CppGenerator and RustGenerator guards.
        val schema = RemoteSerializationCodeGenerator.loadBundledSchema()
        val cppHeader = CppGenerator(schema).generateHeader()
        val rustCode = RustGenerator(schema).generate()

        val cppProfileMacros = parseStarlarkStringMap(defsText, "CPP_PROFILE_MACROS")
        assertTrue(cppProfileMacros.isNotEmpty())
        for ((_, macro) in cppProfileMacros) {
            assertTrue(
                "CppGenerator header missing profile macro $macro",
                cppHeader.contains(macro),
            )
        }
        assertTrue(cppHeader.contains("RC_ENABLE_WRITER"))

        val rustProfileCfgs = parseStarlarkStringMap(defsText, "RUST_PROFILE_CFGS")
        assertEquals(cppProfileMacros.keys, rustProfileCfgs.keys)
        for ((_, cfg) in rustProfileCfgs) {
            assertTrue(
                "RustGenerator output missing profile cfg $cfg",
                rustCode.contains(cfg),
            )
        }
        assertTrue(rustCode.contains("rc_no_writer"))
    }

    @Test
    fun testCliGeneratedCppCompilesWithBazelProfileDefines() {
        val compiler = listOf("clang++", "g++").firstNotNullOfOrNull { findExecutableOnPath(it) }
        Assume.assumeNotNull("C++ compiler not found on PATH", compiler)

        val projectDir = locateGeneratorProjectDir()
        val tmpDir = tempFolder.newFolder("rc_bazel_cpp_compile_test").toPath()
        val genDir = tmpDir.resolve("rc_cpp_codegen")
        val (code, _, err) = invokeCli("--language=cpp", "--output-dir=${genDir.toAbsolutePath()}")
        assertEquals("CLI cpp generation failed: $err", 0, code)

        val generatedCppSources =
            genDir
                .toFile()
                .listFiles { f -> f.isFile && f.extension == "cpp" }
                ?.sortedBy { it.name }
                ?.map { it.absolutePath }
                .orEmpty()
        assertTrue("Expected generated .cpp files", generatedCppSources.isNotEmpty())

        val readerDriver = tmpDir.resolve("reader_only.cpp")
        Files.writeString(
            readerDriver,
            """
            #include "RemoteComposeOps.h"
            int main() {
                androidx::compose::remote::WireBuffer buf;
                return static_cast<int>(buf.getSize());
            }
            """
                .trimIndent(),
        )

        // Mirror remote_compose_cc_library(profiles = ["widgets"], enable_writer = False)
        val readerBinary = tmpDir.resolve("reader_only_bin")
        val readerProc =
            ProcessBuilder(
                    listOf(
                        compiler!!.absolutePath,
                        "-std=c++17",
                        "-I",
                        genDir.toAbsolutePath().toString(),
                        "-DRC_PROFILE_WIDGETS=1",
                        "-DRC_ENABLE_WRITER=0",
                    ) +
                        generatedCppSources +
                        listOf(
                            readerDriver.toAbsolutePath().toString(),
                            "-o",
                            readerBinary.toAbsolutePath().toString(),
                        )
                )
                .redirectErrorStream(true)
                .start()
        val readerOutput = readerProc.inputStream.bufferedReader().readText()
        assertTrue("C++ compilation timed out", readerProc.waitFor(60, TimeUnit.SECONDS))
        assertEquals(
            "C++ compilation with Bazel profile defines failed:\n$readerOutput",
            0,
            readerProc.exitValue(),
        )

        // Also compile and execute the checked-in Bazel C++ example test.
        val exampleCppTest = File(projectDir, "examples/cpp/roundtrip_test.cpp")
        assertTrue("Missing examples/cpp/roundtrip_test.cpp", exampleCppTest.isFile)
        val exampleBinary = tmpDir.resolve("example_roundtrip_bin")
        val exampleCompileProc =
            ProcessBuilder(
                    listOf(
                        compiler.absolutePath,
                        "-std=c++17",
                        "-I",
                        genDir.toAbsolutePath().toString(),
                        "-DRC_ENABLE_WRITER=1",
                    ) +
                        generatedCppSources +
                        listOf(
                            exampleCppTest.absolutePath,
                            "-o",
                            exampleBinary.toAbsolutePath().toString(),
                        )
                )
                .redirectErrorStream(true)
                .start()
        val exampleCompileOut = exampleCompileProc.inputStream.bufferedReader().readText()
        assertTrue(
            "C++ example compilation timed out",
            exampleCompileProc.waitFor(60, TimeUnit.SECONDS),
        )
        assertEquals(
            "C++ example compilation failed:\n$exampleCompileOut",
            0,
            exampleCompileProc.exitValue(),
        )

        val exampleRunProc =
            ProcessBuilder(exampleBinary.toAbsolutePath().toString())
                .redirectErrorStream(true)
                .start()
        val exampleRunOut = exampleRunProc.inputStream.bufferedReader().readText()
        assertTrue("C++ example execution timed out", exampleRunProc.waitFor(30, TimeUnit.SECONDS))
        assertEquals("C++ example execution failed:\n$exampleRunOut", 0, exampleRunProc.exitValue())
    }

    @Test
    fun testCliGeneratedPythonImportsViaPythonPath() {
        val python3 = findExecutableOnPath("python3")
        Assume.assumeNotNull("python3 not found on PATH", python3)

        val projectDir = locateGeneratorProjectDir()
        val tmpDir = tempFolder.newFolder("rc_bazel_py_import_test").toPath()
        val genDir = tmpDir.resolve("rc_py_codegen")
        val (code, _, err) =
            invokeCli("--language=python", "--output-dir=${genDir.toAbsolutePath()}")
        assertEquals("CLI python generation failed: $err", 0, code)

        // Run the checked-in Bazel Python example test with PYTHONPATH mirroring
        // remote_compose_py_library(imports = [codegen_name]).
        val examplePyTest = File(projectDir, "examples/python/roundtrip_test.py")
        assertTrue("Missing examples/python/roundtrip_test.py", examplePyTest.isFile)

        val pb = ProcessBuilder(python3!!.absolutePath, examplePyTest.absolutePath)
        pb.environment()["PYTHONPATH"] = genDir.toAbsolutePath().toString()
        pb.redirectErrorStream(true)
        val proc = pb.start()
        val output = proc.inputStream.bufferedReader().readText()
        assertTrue("Python execution timed out", proc.waitFor(30, TimeUnit.SECONDS))
        assertEquals("Python example round-trip test failed:\n$output", 0, proc.exitValue())
    }

    @Test
    fun testStarlarkBehaviorAndMacroExpansionViaPython() {
        val python3 = findExecutableOnPath("python3")
        Assume.assumeNotNull("python3 not found on PATH", python3)
        val javaBin = File(System.getProperty("java.home"), "bin/java")
        Assume.assumeTrue("java binary not found", javaBin.isFile && javaBin.canExecute())

        val projectDir = locateGeneratorProjectDir()
        val harnessStream =
            javaClass.getResourceAsStream("/bazel/starlark_test_harness.py")
                ?: File(projectDir, "src/test/resources/bazel/starlark_test_harness.py")
                    .inputStream()

        val tmpDir = tempFolder.newFolder("rc_starlark_harness_test").toPath()
        val harnessFile = tmpDir.resolve("starlark_test_harness.py")
        harnessStream.use { Files.copy(it, harnessFile) }
        val workDir = Files.createDirectories(tmpDir.resolve("work"))

        val proc =
            ProcessBuilder(
                    python3!!.absolutePath,
                    harnessFile.toAbsolutePath().toString(),
                    projectDir.absolutePath,
                    javaBin.absolutePath,
                    System.getProperty("java.class.path"),
                    workDir.toAbsolutePath().toString(),
                )
                .redirectErrorStream(true)
                .start()
        val output = proc.inputStream.bufferedReader().readText()
        assertTrue("Starlark harness timed out", proc.waitFor(120, TimeUnit.SECONDS))
        assertEquals("Starlark harness failed:\n$output", 0, proc.exitValue())
        assertTrue(
            "Expected STARLARK_HARNESS_OK in output:\n$output",
            output.contains("STARLARK_HARNESS_OK"),
        )
    }

    @Test
    fun testGradleAndBazelDependenciesStayInSync() {
        val projectDir = locateGeneratorProjectDir()
        val gradleText = File(projectDir, "build.gradle").readText()
        val moduleText = File(projectDir, "MODULE.bazel").readText()
        val buildText = File(projectDir, "BUILD.bazel").readText()

        // KMP libraries publish JVM classes in their -jvm artifacts for rules_jvm_external.
        val kmpJvmArtifacts =
            mapOf(
                "androidx.annotation:annotation" to "androidx.annotation:annotation-jvm",
                "org.jetbrains.kotlinx:kotlinx-serialization-core" to
                    "org.jetbrains.kotlinx:kotlinx-serialization-core-jvm",
                "org.jetbrains.kotlinx:kotlinx-serialization-json" to
                    "org.jetbrains.kotlinx:kotlinx-serialization-json-jvm",
            )

        // Extract main (non-test) dependencies declared in build.gradle.
        val gradleCoords = mutableMapOf<String, String>()
        val directDepRegex = Regex("""(?:api|implementation)\("([^:]+):([^:]+):([^"]+)"\)""")
        for (match in directDepRegex.findAll(gradleText)) {
            val coord = "${match.groupValues[1]}:${match.groupValues[2]}"
            gradleCoords[kmpJvmArtifacts[coord] ?: coord] = match.groupValues[3]
        }

        // Resolve libs.* catalog entries referenced by api(libs.X) / implementation(libs.X).
        val libsDepRegex = Regex("""(?:api|implementation)\(libs\.([A-Za-z0-9_]+)\)""")
        val catalogAliases = libsDepRegex.findAll(gradleText).map { it.groupValues[1] }.toList()
        assertTrue("Expected libs.* dependencies in build.gradle", catalogAliases.isNotEmpty())

        val libsToml =
            listOf(
                    File(projectDir, "../../../gradle/libs.versions.toml"),
                    File("gradle/libs.versions.toml"),
                )
                .firstOrNull { it.isFile }
        assertTrue("Could not locate gradle/libs.versions.toml", libsToml != null)
        val tomlText = libsToml!!.readText()
        val versionsSection = tomlText.substringAfter("[versions]", "").substringBefore("\n[", "")
        val versionTable =
            Regex("""(?m)^([A-Za-z0-9_-]+)\s*=\s*"([^"]+)"$""").findAll(versionsSection).associate {
                it.groupValues[1] to it.groupValues[2]
            }
        for (alias in catalogAliases) {
            val inlineRegex =
                Regex(
                    """(?m)^${Regex.escape(alias)}\s*=\s*\{[^}]*module\s*=\s*"([^:]+:[^"]+)"[^}]*version\s*=\s*"([^"]+)"[^}]*\}"""
                )
            val refRegex =
                Regex(
                    """(?m)^${Regex.escape(alias)}\s*=\s*\{[^}]*module\s*=\s*"([^:]+:[^"]+)"[^}]*version\.ref\s*=\s*"([^"]+)"[^}]*\}"""
                )
            val inlineMatch = inlineRegex.find(tomlText)
            if (inlineMatch != null) {
                val coord = inlineMatch.groupValues[1]
                gradleCoords[kmpJvmArtifacts[coord] ?: coord] = inlineMatch.groupValues[2]
            } else {
                val refMatch = refRegex.find(tomlText)
                assertTrue("Could not resolve libs.$alias in libs.versions.toml", refMatch != null)
                val resolvedVersion = versionTable[refMatch!!.groupValues[2]]
                assertTrue(
                    "Could not resolve version.ref '${refMatch.groupValues[2]}' for libs.$alias",
                    resolvedVersion != null,
                )
                val coord = refMatch.groupValues[1]
                gradleCoords[kmpJvmArtifacts[coord] ?: coord] = resolvedVersion!!
            }
        }

        assertTrue("Expected non-empty dependency set from build.gradle", gradleCoords.isNotEmpty())

        for ((coord, version) in gradleCoords) {
            val expectedMavenCoord = "\"$coord:$version\""
            assertTrue(
                "MODULE.bazel is missing Maven artifact $expectedMavenCoord (from build.gradle)",
                moduleText.contains(expectedMavenCoord),
            )
            val bazelTargetName = coord.replace(Regex("[^A-Za-z0-9]"), "_")
            val expectedDep = "\"@remote_generator_maven//:$bazelTargetName\""
            assertTrue(
                "BUILD.bazel :remote_generator_lib is missing dep $expectedDep (from build.gradle)",
                buildText.contains(expectedDep),
            )
        }
    }

    @Test
    fun testBazelFilesPassBuildifierLint() {
        val buildifier = findExecutableOnPath("buildifier")
        Assume.assumeNotNull("buildifier not found on PATH", buildifier)

        val projectDir = locateGeneratorProjectDir()
        val filesToCheck = buildList {
            add(File(projectDir, "MODULE.bazel").absolutePath)
            add(File(projectDir, "BUILD.bazel").absolutePath)
            File(projectDir, "bazel")
                .listFiles { f -> f.isFile && f.name.endsWith(".bzl") }
                ?.sortedBy { it.name }
                ?.forEach { add(it.absolutePath) }
            val examplesDir = File(projectDir, "examples")
            if (examplesDir.isDirectory) {
                examplesDir
                    .walkTopDown()
                    .filter {
                        it.isFile &&
                            (it.name == "MODULE.bazel" ||
                                it.name == "BUILD.bazel" ||
                                it.name.endsWith(".bzl"))
                    }
                    .sortedBy { it.path }
                    .forEach { add(it.absolutePath) }
            }
        }

        val proc =
            ProcessBuilder(
                    listOf(buildifier!!.absolutePath, "--mode=check", "--lint=warn") + filesToCheck
                )
                .redirectErrorStream(true)
                .start()
        val output = proc.inputStream.bufferedReader().readText()
        assertTrue("buildifier timed out", proc.waitFor(30, TimeUnit.SECONDS))
        assertEquals("buildifier lint/format check failed:\n$output", 0, proc.exitValue())
    }

    @Test
    fun testOfflineBazelBuildEndToEnd() {
        val bazel = findExecutableOnPath("bazel")
        Assume.assumeNotNull("Open-source bazel binary not found on PATH", bazel)
        val javaBin = File(System.getProperty("java.home"), "bin/java")
        Assume.assumeTrue("java binary not found", javaBin.isFile && javaBin.canExecute())

        val projectDir = locateGeneratorProjectDir()
        val defsText = File(projectDir, "bazel/defs.bzl").readText()
        val languageOutputs = parseStarlarkStringListMap(defsText, "LANGUAGE_OUTPUTS")

        val tmpRoot = tempFolder.newFolder("rc_bazel_e2e_test").toPath()
        val workspaceDir = Files.createDirectories(tmpRoot.resolve("workspace"))
        val outputUserRoot = Files.createDirectories(tmpRoot.resolve("output_user_root"))
        try {
            // Mirror single-package layout containing bazel/defs.bzl with zero external deps.
            val bazelDir = Files.createDirectories(workspaceDir.resolve("bazel"))
            Files.copy(
                File(projectDir, "bazel/defs.bzl").toPath(),
                bazelDir.resolve("defs.bzl"),
            )
            Files.writeString(
                workspaceDir.resolve("MODULE.bazel"),
                "module(name = \"rc_offline_e2e_test\")\n",
            )
            val classpath = System.getProperty("java.class.path")
            val mainClass = RemoteSerializationCodeGenerator::class.java.name
            val scriptContent =
                "#!/usr/bin/env bash\n" +
                    "set -euo pipefail\n" +
                    "exec \"${javaBin.absolutePath}\" -cp \"$classpath\" $mainClass \"\$@\"\n"
            Files.writeString(
                workspaceDir.resolve("tool.bzl"),
                """
                def _tool_impl(ctx):
                    out = ctx.actions.declare_file(ctx.label.name + ".sh")
                    ctx.actions.write(out, ctx.attr.script, is_executable = True)
                    return [DefaultInfo(executable = out)]

                inline_tool = rule(
                    implementation = _tool_impl,
                    executable = True,
                    attrs = {"script": attr.string(mandatory = True)},
                )
                """
                    .trimIndent() + "\n",
            )

            val escapedScript =
                scriptContent.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
            Files.writeString(
                workspaceDir.resolve("BUILD.bazel"),
                """
                load(":bazel/defs.bzl", "remote_compose_codegen")
                load(":tool.bzl", "inline_tool")

                inline_tool(
                    name = "remote_generator",
                    script = "$escapedScript",
                )

                label_flag(
                    name = "generator",
                    build_setting_default = ":remote_generator",
                )

                remote_compose_codegen(name = "rc_cpp", language = "cpp")
                remote_compose_codegen(name = "rc_rust", language = "rust")
                remote_compose_codegen(name = "rc_python", language = "python")
                remote_compose_codegen(name = "rc_swift", language = "swift")
                remote_compose_codegen(name = "rc_typescript", language = "typescript")

                filegroup(name = "cpp_hdrs", srcs = [":rc_cpp"], output_group = "headers")
                filegroup(name = "cpp_srcs", srcs = [":rc_cpp"], output_group = "sources")
                filegroup(name = "rust_ops", srcs = [":rc_rust"], output_group = "operations")
                filegroup(name = "rust_opcodes", srcs = [":rc_rust"], output_group = "op_codes")
                """
                    .trimIndent() + "\n",
            )

            val buildProc =
                ProcessBuilder(
                        bazel!!.absolutePath,
                        "--output_user_root=${outputUserRoot.toAbsolutePath()}",
                        "build",
                        "//:all",
                    )
                    .directory(workspaceDir.toFile())
                    .redirectErrorStream(true)
                    .start()
            val buildOutput = buildProc.inputStream.bufferedReader().readText()
            assertTrue("bazel build timed out", buildProc.waitFor(180, TimeUnit.SECONDS))
            assertEquals("bazel build //:all failed:\n$buildOutput", 0, buildProc.exitValue())

            val bazelBin = workspaceDir.resolve("bazel-bin")
            for ((lang, filenames) in languageOutputs) {
                for (filename in filenames) {
                    val relPath = "rc_$lang/$filename"
                    val outFile = bazelBin.resolve(relPath)
                    assertTrue(
                        "Expected Bazel output missing: $relPath",
                        Files.isRegularFile(outFile),
                    )
                    assertTrue(
                        "Expected Bazel output non-empty: $relPath",
                        Files.size(outFile) > 0,
                    )
                }
            }
        } finally {
            try {
                ProcessBuilder(
                        bazel!!.absolutePath,
                        "--output_user_root=${outputUserRoot.toAbsolutePath()}",
                        "shutdown",
                    )
                    .directory(workspaceDir.toFile())
                    .start()
                    .waitFor(30, TimeUnit.SECONDS)
            } catch (_: Exception) {}
        }
    }

    private fun findExecutableOnPath(name: String): File? {
        return try {
            val proc = ProcessBuilder("which", name).start()
            val path = proc.inputStream.bufferedReader().readText().trim()
            if (proc.waitFor(5, TimeUnit.SECONDS) && proc.exitValue() == 0 && path.isNotEmpty()) {
                File(path).takeIf { it.isFile && it.canExecute() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractBraceBlock(text: String, symbolName: String): String {
        val anchor = "$symbolName = {"
        val start = text.indexOf(anchor)
        assertTrue("Could not find $anchor in bazel/defs.bzl", start >= 0)
        var depth = 0
        var i = start + anchor.length - 1
        val begin = i
        while (i < text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return text.substring(begin + 1, i)
                    }
                }
            }
            i++
        }
        error("Unclosed brace block for $symbolName")
    }

    private fun parseStarlarkStringMap(text: String, symbolName: String): Map<String, String> {
        val body = extractBraceBlock(text, symbolName)
        val regex = Regex("\"([^\"]+)\"\\s*:\\s*\"([^\"]+)\"")
        return regex.findAll(body).associate { it.groupValues[1] to it.groupValues[2] }
    }

    private fun parseStarlarkStringListMap(
        text: String,
        symbolName: String,
    ): Map<String, List<String>> {
        val body = extractBraceBlock(text, symbolName)
        val entryRegex = Regex("\"([^\"]+)\"\\s*:\\s*\\[([^\\]]*)\\]", RegexOption.DOT_MATCHES_ALL)
        val itemRegex = Regex("\"([^\"]+)\"")
        return entryRegex.findAll(body).associate { match ->
            val key = match.groupValues[1]
            val items = itemRegex.findAll(match.groupValues[2]).map { it.groupValues[1] }.toList()
            key to items
        }
    }

    private fun parseStarlarkNestedListMap(
        text: String,
        symbolName: String,
    ): Map<String, Map<String, List<String>>> {
        val body = extractBraceBlock(text, symbolName)
        val outerRegex = Regex("\"([^\"]+)\"\\s*:\\s*\\{([^}]*)\\}", RegexOption.DOT_MATCHES_ALL)
        val innerEntryRegex =
            Regex("\"([^\"]+)\"\\s*:\\s*\\[([^\\]]*)\\]", RegexOption.DOT_MATCHES_ALL)
        val itemRegex = Regex("\"([^\"]+)\"")
        return outerRegex.findAll(body).associate { outer ->
            val lang = outer.groupValues[1]
            val innerMap =
                innerEntryRegex.findAll(outer.groupValues[2]).associate { inner ->
                    val group = inner.groupValues[1]
                    val items =
                        itemRegex.findAll(inner.groupValues[2]).map { it.groupValues[1] }.toList()
                    group to items
                }
            lang to innerMap
        }
    }
}
