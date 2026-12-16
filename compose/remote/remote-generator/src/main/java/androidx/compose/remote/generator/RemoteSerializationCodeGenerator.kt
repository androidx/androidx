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
import androidx.compose.remote.generator.codegen.CodegenExprUtils
import androidx.compose.remote.generator.codegen.CppGenerator
import androidx.compose.remote.generator.codegen.KotlinGenerator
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

    /** Generates Kotlin bindings for OEM extension schemas (`<Prefix>Operations.kt`). */
    public const val LANGUAGE_KOTLIN: Int = 6

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @Retention(AnnotationRetention.SOURCE)
    @IntDef(
        LANGUAGE_CPP,
        LANGUAGE_RUST,
        LANGUAGE_PYTHON,
        LANGUAGE_SWIFT,
        LANGUAGE_TYPESCRIPT,
        LANGUAGE_KOTLIN,
    )
    public annotation class TargetLanguage

    /**
     * Generates RemoteCompose operation bindings for [language] into [outputDirectory].
     *
     * Creates [outputDirectory] if it does not exist and overwrites target files in place. When
     * [schemaJson] is `null` or omitted, uses the bundled core schema; otherwise auto-detects OEM
     * extension schemas (validated against the bundled core schema) versus core schemas.
     * [LANGUAGE_KOTLIN] is only supported when [schemaJson] is an OEM extension schema.
     *
     * @param language target language constant ([LANGUAGE_CPP], [LANGUAGE_RUST], [LANGUAGE_PYTHON],
     *   [LANGUAGE_SWIFT], [LANGUAGE_TYPESCRIPT], or [LANGUAGE_KOTLIN])
     * @param outputDirectory directory where generated source files are written
     * @param schemaJson optional JSON text of a core or OEM extension schema, or `null` for the
     *   bundled core schema
     * @throws IllegalArgumentException if [language] is unsupported (including [LANGUAGE_KOTLIN]
     *   for a core schema) or [schemaJson] is invalid
     * @throws IOException if writing to [outputDirectory] fails
     */
    @JvmStatic
    @JvmOverloads
    @Throws(IOException::class)
    public fun generate(
        @TargetLanguage language: Int,
        outputDirectory: Path,
        schemaJson: String? = null,
    ) {
        if (schemaJson == null) {
            generateCore(language, loadBundledSchema(), outputDirectory)
            return
        }
        if (JsonSchemaParser.isExtensionSchema(schemaJson)) {
            val coreSchema = loadBundledSchema()
            val module = JsonSchemaParser.parseExtension(schemaJson, coreSchema)
            generateExtensionModule(language, coreSchema, module, outputDirectory)
        } else {
            val errors = JsonSchemaParser.validate(schemaJson)
            require(errors.isEmpty()) { "Invalid schema:\n${errors.joinToString("\n")}" }
            generateCore(language, JsonSchemaParser.parseString(schemaJson), outputDirectory)
        }
    }

    private fun generateCore(language: Int, schema: OperationSchema, outputDirectory: Path) {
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
            LANGUAGE_KOTLIN ->
                throw IllegalArgumentException(
                    "LANGUAGE_KOTLIN is only supported for OEM extension schemas"
                )
            else -> throw IllegalArgumentException("Unsupported target language: $language")
        }
    }

    internal fun extensionOutputFileNames(language: Int, prefix: String): List<String> {
        val snakePrefix = CodegenExprUtils.toSnakeCase(prefix)
        val camelPrefix =
            snakePrefix.replace(SNAKE_SEGMENT_REGEX) { it.groupValues[1].uppercase(Locale.ROOT) }
        return when (language) {
            LANGUAGE_CPP -> listOf("${prefix}Operations.h", "${prefix}Operations.cpp")
            LANGUAGE_RUST -> listOf("${snakePrefix}_operations.rs")
            LANGUAGE_PYTHON -> listOf("${snakePrefix}_operations.py")
            LANGUAGE_SWIFT -> listOf("${prefix}Operations.swift")
            LANGUAGE_TYPESCRIPT -> listOf("${camelPrefix}Operations.ts")
            LANGUAGE_KOTLIN -> listOf("${prefix}Operations.kt")
            else -> throw IllegalArgumentException("Unsupported target language: $language")
        }
    }

    internal fun generateExtensionModule(
        language: Int,
        coreSchema: OperationSchema,
        module: SchemaExtensionModule,
        outputDirectory: Path,
        packageName: String? = null,
        coreImport: String? = null,
    ) {
        val fileNames = extensionOutputFileNames(language, module.prefix)
        Files.createDirectories(outputDirectory)
        val customCoreImport = coreImport?.takeIf { it.isNotBlank() }
        val customPackageName = packageName?.takeIf { it.isNotBlank() }
        when (language) {
            LANGUAGE_CPP -> {
                val generator = CppGenerator(coreSchema)
                val header =
                    if (customCoreImport != null) {
                        generator.generateExtensionHeader(module, customCoreImport)
                    } else {
                        generator.generateExtensionHeader(module)
                    }
                val source = generator.generateExtensionSource(module, fileNames[0])
                Files.writeString(outputDirectory.resolve(fileNames[0]), header)
                Files.writeString(outputDirectory.resolve(fileNames[1]), source)
            }
            LANGUAGE_RUST -> {
                val generator = RustGenerator(coreSchema)
                val content =
                    if (customCoreImport != null) {
                        generator.generateExtension(module, customCoreImport)
                    } else {
                        generator.generateExtension(module)
                    }
                Files.writeString(outputDirectory.resolve(fileNames[0]), content)
            }
            LANGUAGE_PYTHON -> {
                val generator = PythonGenerator(coreSchema)
                val content =
                    if (customCoreImport != null) {
                        generator.generateExtension(module, customCoreImport)
                    } else {
                        generator.generateExtension(module)
                    }
                Files.writeString(outputDirectory.resolve(fileNames[0]), content)
            }
            LANGUAGE_SWIFT -> {
                val generator = SwiftGenerator(coreSchema)
                val content =
                    if (customCoreImport != null) {
                        generator.generateExtension(module, customCoreImport)
                    } else {
                        generator.generateExtension(module)
                    }
                Files.writeString(outputDirectory.resolve(fileNames[0]), content)
            }
            LANGUAGE_TYPESCRIPT -> {
                val generator = TypeScriptGenerator(coreSchema)
                val content =
                    if (customCoreImport != null) {
                        generator.generateExtension(module, customCoreImport)
                    } else {
                        generator.generateExtension(module)
                    }
                Files.writeString(outputDirectory.resolve(fileNames[0]), content)
            }
            LANGUAGE_KOTLIN -> {
                val generator = KotlinGenerator(coreSchema)
                val content =
                    if (customPackageName != null) {
                        generator.generateExtensionNodes(module, customPackageName)
                    } else {
                        generator.generateExtensionNodes(module)
                    }
                Files.writeString(outputDirectory.resolve(fileNames[0]), content)
            }
            else -> throw IllegalArgumentException("Unsupported target language: $language")
        }
    }

    /**
     * Runs code generation from command-line arguments.
     *
     * Supported flags:
     * - `--language=<lang>`: target language (`cpp`, `rust`, `python`, `swift`, `typescript`, or
     *   `kotlin` when `--extension-schema` is provided)
     * - `--output-dir=<path>`: directory where generated source files are written
     * - `--extension-schema=<path>`: optional OEM extension schema JSON file
     * - `--package=<pkg>`: optional package override; applies only to Kotlin extensions
     *   (`--extension-schema` with `--language=kotlin`)
     * - `--core-import=<spec>`: optional core header/crate/module/import override; applies only to
     *   non-Kotlin extensions (`--extension-schema` with a language other than `kotlin`)
     * - `--validate-only`: validates the extension schema when `--extension-schema` is provided, or
     *   the bundled core schema when omitted, without writing files; cannot be combined with
     *   `--language`, `--output-dir`, `--package`, or `--core-import`
     * - `--help` / `-h`: prints usage and exits
     *
     * Exits with a non-zero status code when arguments are invalid, validation fails, or writing
     * fails. Use [generate] for programmatic invocation.
     *
     * @param args command-line arguments specifying the mode, target language, and output directory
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

        val extensionSchemaArg = parsedFlags[FLAG_EXTENSION_SCHEMA]
        if (FLAG_VALIDATE_ONLY in parsedFlags) {
            val disallowedFlags =
                listOf(FLAG_LANGUAGE, FLAG_OUTPUT_DIR, FLAG_PACKAGE, FLAG_CORE_IMPORT).filter {
                    it in parsedFlags
                }
            if (disallowedFlags.isNotEmpty()) {
                err.println(
                    "Error: $FLAG_VALIDATE_ONLY cannot be combined with " +
                        disallowedFlags.joinToString(", ")
                )
                return 1
            }
            if (extensionSchemaArg != null) {
                return if (loadExtension(extensionSchemaArg, loadBundledSchema(), err) != null) {
                    0
                } else {
                    1
                }
            }
            val errors = JsonSchemaParser.validate(readBundledSchemaText())
            if (errors.isNotEmpty()) {
                err.println("Error: Invalid schema:\n${errors.joinToString("\n")}")
                return 1
            }
            return 0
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
                    val expectedLanguages =
                        if (extensionSchemaArg != null) {
                            ALL_LANGUAGE_NAMES.keys
                        } else {
                            LANGUAGE_NAMES.keys
                        }
                    err.println(
                        "Error: Unsupported language '$languageArg'. Expected one of: " +
                            expectedLanguages.joinToString(", ")
                    )
                    return 1
                }

        if (extensionSchemaArg == null) {
            if (language == LANGUAGE_KOTLIN) {
                err.println(
                    "Error: $FLAG_LANGUAGE=kotlin is only supported with $FLAG_EXTENSION_SCHEMA"
                )
                return 1
            }
            if (FLAG_PACKAGE in parsedFlags) {
                err.println("Error: $FLAG_PACKAGE requires $FLAG_EXTENSION_SCHEMA")
                return 1
            }
            if (FLAG_CORE_IMPORT in parsedFlags) {
                err.println("Error: $FLAG_CORE_IMPORT requires $FLAG_EXTENSION_SCHEMA")
                return 1
            }
        } else {
            if (FLAG_PACKAGE in parsedFlags && language != LANGUAGE_KOTLIN) {
                err.println("Error: $FLAG_PACKAGE is only supported with $FLAG_LANGUAGE=kotlin")
                return 1
            }
            if (FLAG_CORE_IMPORT in parsedFlags && language == LANGUAGE_KOTLIN) {
                err.println("Error: $FLAG_CORE_IMPORT is not supported with $FLAG_LANGUAGE=kotlin")
                return 1
            }
        }

        val outputDir =
            try {
                Paths.get(outputDirArg)
            } catch (e: InvalidPathException) {
                err.println("Error: Invalid $FLAG_OUTPUT_DIR '$outputDirArg': ${e.message}")
                return 1
            }

        val packageName = parsedFlags[FLAG_PACKAGE]?.takeIf { it.isNotEmpty() }
        val coreImport = parsedFlags[FLAG_CORE_IMPORT]?.takeIf { it.isNotEmpty() }
        val coreSchema = loadBundledSchema()
        val extensionModule =
            if (extensionSchemaArg != null) {
                loadExtension(extensionSchemaArg, coreSchema, err) ?: return 1
            } else {
                null
            }
        return try {
            if (extensionModule != null) {
                generateExtensionModule(
                    language,
                    coreSchema,
                    extensionModule,
                    outputDir,
                    packageName,
                    coreImport,
                )
            } else {
                generateCore(language, coreSchema, outputDir)
            }
            0
        } catch (e: IOException) {
            err.println("Error: Failed to generate $languageArg bindings: ${e.message}")
            1
        } catch (e: IllegalArgumentException) {
            err.println("Error: ${e.message}")
            1
        }
    }

    private fun loadExtension(
        path: String,
        coreSchema: OperationSchema,
        err: PrintStream,
    ): SchemaExtensionModule? {
        return try {
            require(path.isNotEmpty()) { "Missing value for $FLAG_EXTENSION_SCHEMA" }
            val json = Files.readString(Paths.get(path))
            require(JsonSchemaParser.isExtensionSchema(json)) {
                "Not an extension schema: $path"
            }
            JsonSchemaParser.parseExtension(json, coreSchema)
        } catch (e: InvalidPathException) {
            err.println("Error: Invalid $FLAG_EXTENSION_SCHEMA '$path': ${e.message}")
            null
        } catch (e: IOException) {
            err.println("Error: Failed to read '$path': ${e.message}")
            null
        } catch (e: IllegalArgumentException) {
            err.println("Error: ${e.message}")
            null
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
            if (flagName == FLAG_VALIDATE_ONLY) {
                if (eqIdx >= 0) return CliParseResult.Error("$flagName does not take a value")
                parsed[flagName] = "true"
                i++
                continue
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

    private val SNAKE_SEGMENT_REGEX: Regex = Regex("_([a-z0-9])")
    private const val FLAG_LANGUAGE: String = "--language"
    private const val FLAG_OUTPUT_DIR: String = "--output-dir"
    private const val FLAG_EXTENSION_SCHEMA: String = "--extension-schema"
    private const val FLAG_PACKAGE: String = "--package"
    private const val FLAG_CORE_IMPORT: String = "--core-import"
    private const val FLAG_VALIDATE_ONLY: String = "--validate-only"
    private val SUPPORTED_CLI_FLAGS: Set<String> =
        setOf(
            FLAG_LANGUAGE,
            FLAG_OUTPUT_DIR,
            FLAG_EXTENSION_SCHEMA,
            FLAG_PACKAGE,
            FLAG_CORE_IMPORT,
            FLAG_VALIDATE_ONLY,
        )

    internal fun parseLanguageName(name: String): Int? =
        ALL_LANGUAGE_NAMES[name.lowercase(Locale.ROOT)]

    internal val LANGUAGE_NAMES: Map<String, Int> =
        linkedMapOf(
            "cpp" to LANGUAGE_CPP,
            "rust" to LANGUAGE_RUST,
            "python" to LANGUAGE_PYTHON,
            "swift" to LANGUAGE_SWIFT,
            "typescript" to LANGUAGE_TYPESCRIPT,
        )

    private val ALL_LANGUAGE_NAMES: Map<String, Int> =
        LANGUAGE_NAMES + ("kotlin" to LANGUAGE_KOTLIN)

    private val CLI_USAGE: String =
        """
        Usage:
          RemoteSerializationCodeGenerator --language=<lang> --output-dir=<dir>
          RemoteSerializationCodeGenerator --language=<lang> --output-dir=<dir> \
            --extension-schema=<path> [--package=<pkg> | --core-import=<spec>]
          RemoteSerializationCodeGenerator --validate-only [--extension-schema=<path>]

        Options:
          --language=<lang>          Target language: cpp, rust, python, swift, typescript
                                     (or kotlin with --extension-schema)
          --output-dir=<dir>         Directory where generated source files are written
          --extension-schema=<path>  OEM extension schema JSON file
          --package=<pkg>            Optional package override (Kotlin extensions only)
          --core-import=<spec>       Optional core import override (non-Kotlin extensions only)
          --validate-only            Validate extension schema (or bundled core schema if omitted)
                                     without writing files
          -h, --help                 Show this help message
        """
            .trimIndent()

    internal fun loadBundledSchema(): OperationSchema =
        JsonSchemaParser.parseString(readBundledSchemaText())

    private fun readBundledSchemaText(): String {
        val stream =
            checkNotNull(
                RemoteSerializationCodeGenerator::class
                    .java
                    .getResourceAsStream("/schema/operations.json")
            ) {
                "Missing bundled /schema/operations.json resource"
            }
        return stream.bufferedReader().use { it.readText() }
    }
}
