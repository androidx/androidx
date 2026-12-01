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

import androidx.annotation.IntDef
import androidx.annotation.RestrictTo
import androidx.compose.remote.generator.codegen.CppGenerator
import androidx.compose.remote.generator.codegen.PythonGenerator
import androidx.compose.remote.generator.codegen.RustGenerator
import androidx.compose.remote.generator.codegen.SwiftGenerator
import androidx.compose.remote.generator.codegen.TypeScriptGenerator
import java.io.IOException
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale
import kotlin.system.exitProcess

/** Generates RemoteCompose wire-protocol serialization bindings for target languages. */
public object RemoteSerializationCodeGenerator {
    /**
     * Generates C++17 bindings (`WireBuffer.h`, `WireBuffer.cpp`, `RemoteComposeOps.h`, and
     * `RemoteComposeOps.cpp`).
     */
    public const val LANGUAGE_CPP: Int = 1

    /** Generates Rust bindings (`remote_compose_operations.rs` and `op_codes.rs`). */
    public const val LANGUAGE_RUST: Int = 2

    /** Generates Python 3 bindings (`remote_compose.py`). */
    public const val LANGUAGE_PYTHON: Int = 3

    /** Generates Swift bindings (`RemoteComposeOperations.swift`). */
    public const val LANGUAGE_SWIFT: Int = 4

    /** Generates TypeScript bindings (`remoteComposeOperations.ts`). */
    public const val LANGUAGE_TYPESCRIPT: Int = 5

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @Retention(AnnotationRetention.SOURCE)
    @IntDef(
        LANGUAGE_CPP,
        LANGUAGE_RUST,
        LANGUAGE_PYTHON,
        LANGUAGE_SWIFT,
        LANGUAGE_TYPESCRIPT,
    )
    public annotation class TargetLanguage

    /**
     * Generates RemoteCompose operation bindings for [language] into [outputDirectory].
     *
     * Creates [outputDirectory] if it does not exist and overwrites target files in place.
     *
     * @param language target language constant ([LANGUAGE_CPP], [LANGUAGE_RUST], [LANGUAGE_PYTHON],
     *   [LANGUAGE_SWIFT], or [LANGUAGE_TYPESCRIPT])
     * @param outputDirectory directory where generated source files are written
     * @throws IllegalArgumentException if [language] is not a supported `LANGUAGE_*` constant
     * @throws IOException if writing to [outputDirectory] fails
     */
    @JvmStatic
    @Throws(IOException::class)
    public fun generate(@TargetLanguage language: Int, outputDirectory: Path) {
        val schema = loadBundledSchema()
        Files.createDirectories(outputDirectory)
        when (language) {
            LANGUAGE_CPP -> {
                val gen = CppGenerator(schema)
                Files.writeString(
                    outputDirectory.resolve("WireBuffer.h"),
                    gen.generateWireBufferHeader(),
                )
                Files.writeString(
                    outputDirectory.resolve("WireBuffer.cpp"),
                    gen.generateWireBufferSource(),
                )
                Files.writeString(
                    outputDirectory.resolve("RemoteComposeOps.h"),
                    gen.generateHeader(),
                )
                Files.writeString(
                    outputDirectory.resolve("RemoteComposeOps.cpp"),
                    gen.generateSource(),
                )
            }
            LANGUAGE_RUST -> {
                val gen = RustGenerator(schema)
                Files.writeString(
                    outputDirectory.resolve("remote_compose_operations.rs"),
                    gen.generate(),
                )
                Files.writeString(
                    outputDirectory.resolve("op_codes.rs"),
                    gen.generateOpCodesModule(),
                )
            }
            LANGUAGE_PYTHON -> {
                val gen = PythonGenerator(schema)
                Files.writeString(outputDirectory.resolve("remote_compose.py"), gen.generate())
            }
            LANGUAGE_SWIFT -> {
                val gen = SwiftGenerator(schema)
                Files.writeString(
                    outputDirectory.resolve("RemoteComposeOperations.swift"),
                    gen.generate(),
                )
            }
            LANGUAGE_TYPESCRIPT -> {
                val gen = TypeScriptGenerator(schema)
                Files.writeString(
                    outputDirectory.resolve("remoteComposeOperations.ts"),
                    gen.generate(),
                )
            }
            else -> throw IllegalArgumentException("Unsupported target language: $language")
        }
    }

    /**
     * Runs code generation from command-line arguments.
     *
     * Supported flags:
     * - `--language=<lang>`: target language (`cpp` for [LANGUAGE_CPP], `rust` for [LANGUAGE_RUST],
     *   `python` for [LANGUAGE_PYTHON], `swift` for [LANGUAGE_SWIFT], or `typescript` for
     *   [LANGUAGE_TYPESCRIPT])
     * - `--output-dir=<path>`: directory where generated source files are written
     * - `--help` / `-h`: prints usage and exits
     *
     * Exits with a non-zero status code when arguments are invalid or writing fails. Use [generate]
     * for programmatic invocation.
     *
     * @param args command-line arguments specifying the target language and output directory
     */
    @JvmStatic
    public fun main(args: Array<String>) {
        val exitCode = runCli(args)
        if (exitCode != 0) {
            exitHandler(exitCode)
        }
    }

    internal var exitHandler: (Int) -> Unit = { exitProcess(it) }

    internal fun runCli(
        args: Array<String>,
        out: PrintStream = System.out,
        err: PrintStream = System.err,
    ): Int {
        val parsedFlags =
            when (val result = parseFlags(args, SUPPORTED_CLI_FLAGS)) {
                CliParseResult.Help -> {
                    out.println(CLI_USAGE)
                    return 0
                }
                is CliParseResult.Error -> {
                    err.println("Error: ${result.message}")
                    err.println(CLI_USAGE)
                    return 1
                }
                is CliParseResult.Success -> result.values
            }

        val languageArg = parsedFlags[FLAG_LANGUAGE]
        if (languageArg.isNullOrEmpty()) {
            err.println("Error: Missing required $FLAG_LANGUAGE flag")
            err.println(CLI_USAGE)
            return 1
        }
        val outputDirArg = parsedFlags[FLAG_OUTPUT_DIR]
        if (outputDirArg.isNullOrEmpty()) {
            err.println("Error: Missing required $FLAG_OUTPUT_DIR flag")
            err.println(CLI_USAGE)
            return 1
        }

        val language =
            parseLanguageName(languageArg)
                ?: run {
                    err.println(
                        "Error: Unsupported language '$languageArg'. Expected one of: " +
                            LANGUAGE_NAMES.keys.joinToString(", ")
                    )
                    return 1
                }

        val outputDir =
            try {
                Paths.get(outputDirArg)
            } catch (e: InvalidPathException) {
                err.println("Error: Invalid $FLAG_OUTPUT_DIR '$outputDirArg': ${e.message}")
                return 1
            }

        return try {
            generate(language, outputDir)
            0
        } catch (e: IOException) {
            err.println("Error: Failed to generate $languageArg bindings: ${e.message}")
            1
        }
    }

    private sealed class CliParseResult {
        object Help : CliParseResult()

        class Success(val values: Map<String, String>) : CliParseResult()

        class Error(val message: String) : CliParseResult()
    }

    private fun parseFlags(args: Array<String>, supportedFlags: Set<String>): CliParseResult {
        val parsed = mutableMapOf<String, String>()
        var i = 0
        while (i < args.size) {
            val arg = args[i]
            if (arg == "--help" || arg == "-h") {
                return CliParseResult.Help
            }
            val eqIdx = arg.indexOf('=')
            val flagName = if (eqIdx >= 0) arg.substring(0, eqIdx) else arg
            if (flagName !in supportedFlags) {
                return CliParseResult.Error("Unknown argument: $arg")
            }
            if (flagName in parsed) {
                return CliParseResult.Error("Duplicate $flagName flag")
            }
            val value =
                if (eqIdx >= 0) {
                    arg.substring(eqIdx + 1)
                } else if (i + 1 < args.size) {
                    args[++i]
                } else {
                    return CliParseResult.Error("Missing value for $flagName")
                }
            parsed[flagName] = value
            i++
        }
        return CliParseResult.Success(parsed)
    }

    private const val FLAG_LANGUAGE: String = "--language"
    private const val FLAG_OUTPUT_DIR: String = "--output-dir"
    private val SUPPORTED_CLI_FLAGS: Set<String> = setOf(FLAG_LANGUAGE, FLAG_OUTPUT_DIR)

    internal fun parseLanguageName(name: String): Int? = LANGUAGE_NAMES[name.lowercase(Locale.ROOT)]

    internal val LANGUAGE_NAMES: Map<String, Int> =
        linkedMapOf(
            "cpp" to LANGUAGE_CPP,
            "rust" to LANGUAGE_RUST,
            "python" to LANGUAGE_PYTHON,
            "swift" to LANGUAGE_SWIFT,
            "typescript" to LANGUAGE_TYPESCRIPT,
        )

    private val CLI_USAGE: String =
        """
        Usage: RemoteSerializationCodeGenerator --language=<lang> --output-dir=<dir>

        Options:
          --language=<lang>    Target language: cpp, rust, python, swift, typescript
          --output-dir=<dir>   Directory where generated source files are written
          -h, --help           Show this help message
        """
            .trimIndent()

    internal fun loadBundledSchema(): OperationSchema {
        val stream =
            checkNotNull(
                RemoteSerializationCodeGenerator::class
                    .java
                    .getResourceAsStream("/schema/operations.json")
            ) {
                "Missing bundled /schema/operations.json resource"
            }
        return stream.use { JsonSchemaParser.parse(it) }
    }
}
