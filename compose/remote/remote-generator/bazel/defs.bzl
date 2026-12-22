# Copyright 2026 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Core Bazel rules and helpers for RemoteSerializationCodeGenerator.

This file intentionally avoids external @rules_* loads so it can be loaded in
any Bazel workspace without pulling in language-specific rulesets.
"""

GENERATOR_MAIN_CLASS = "androidx.compose.remote.generator.RemoteSerializationCodeGenerator"

GENERATOR_JVM_FLAGS = [
    "-Dfile.encoding=UTF-8",
    "-Duser.timezone=UTC",
    "-Duser.language=en",
    "-Duser.country=US",
]

LANGUAGE_OUTPUTS = {
    "cpp": [
        "WireBuffer.h",
        "WireBuffer.cpp",
        "RemoteComposeOps.h",
        "RemoteComposeOps.cpp",
    ],
    "rust": [
        "remote_compose_operations.rs",
        "op_codes.rs",
    ],
    "python": [
        "remote_compose.py",
    ],
    "swift": [
        "RemoteComposeOperations.swift",
    ],
    "typescript": [
        "remoteComposeOperations.ts",
    ],
}

LANGUAGE_OUTPUT_GROUPS = {
    "cpp": {
        "headers": [
            "WireBuffer.h",
            "RemoteComposeOps.h",
        ],
        "sources": [
            "WireBuffer.cpp",
            "RemoteComposeOps.cpp",
        ],
    },
    "rust": {
        "operations": [
            "remote_compose_operations.rs",
        ],
        "op_codes": [
            "op_codes.rs",
        ],
    },
    "python": {
        "sources": [
            "remote_compose.py",
        ],
    },
    "swift": {
        "sources": [
            "RemoteComposeOperations.swift",
        ],
    },
    "typescript": {
        "sources": [
            "remoteComposeOperations.ts",
        ],
    },
}

VALID_PROFILES = (
    "baseline",
    "widgets",
    "androidx",
    "oem",
    "experimental",
    "deprecated",
    "all",
)

CPP_PROFILE_MACROS = {
    "baseline": "RC_PROFILE_BASELINE",
    "widgets": "RC_PROFILE_WIDGETS",
    "androidx": "RC_PROFILE_ANDROIDX",
    "oem": "RC_PROFILE_OEM",
    "experimental": "RC_PROFILE_EXPERIMENTAL",
    "deprecated": "RC_PROFILE_DEPRECATED",
    "all": "RC_PROFILE_ALL",
}

RUST_PROFILE_CFGS = {
    "baseline": "rc_profile_baseline",
    "widgets": "rc_profile_widgets",
    "androidx": "rc_profile_androidx",
    "oem": "rc_profile_oem",
    "experimental": "rc_profile_experimental",
    "deprecated": "rc_profile_deprecated",
    "all": "rc_profile_all",
}

def cpp_defines_for_profiles(profiles = None, enable_writer = True):
    """Returns C++ preprocessor defines for the requested profiles and writer mode.

    Args:
        profiles: Optional list of profile names from VALID_PROFILES. When None
            or empty, no RC_PROFILE_* define is emitted and the generated header
            defaults to RC_PROFILE_ALL=1.
        enable_writer: Whether to compile write()/save() serialization methods
            (RC_ENABLE_WRITER=1 when True, RC_ENABLE_WRITER=0 when False).

    Returns:
        List of preprocessor macro definitions suitable for cc_library.defines.
    """
    defines = []
    seen = {}
    for profile in (profiles or []):
        if profile not in CPP_PROFILE_MACROS:
            fail(
                "Unknown RemoteCompose profile '%s'. Expected one of: %s" % (
                    profile,
                    ", ".join(VALID_PROFILES),
                ),
            )
        if profile not in seen:
            seen[profile] = True
            defines.append("%s=1" % CPP_PROFILE_MACROS[profile])
    defines.append("RC_ENABLE_WRITER=%d" % (1 if enable_writer else 0))
    return defines

def rust_cfg_flags_for_profiles(profiles = None, enable_writer = True):
    """Returns rustc --cfg flags for the requested profiles and writer mode.

    Args:
        profiles: Optional list of profile names from VALID_PROFILES. When None
            or empty, no rc_profile_* cfg flag is emitted and all operations
            compile by default.
        enable_writer: Whether to compile write()/save() serialization methods.
            When False, adds --cfg=rc_no_writer.

    Returns:
        List of rustc flags suitable for rust_library.rustc_flags.
    """
    flags = []
    seen = {}
    for profile in (profiles or []):
        if profile not in RUST_PROFILE_CFGS:
            fail(
                "Unknown RemoteCompose profile '%s'. Expected one of: %s" % (
                    profile,
                    ", ".join(VALID_PROFILES),
                ),
            )
        if profile not in seen:
            seen[profile] = True
            flags.append("--cfg=%s" % RUST_PROFILE_CFGS[profile])
    if not enable_writer:
        flags.append("--cfg=rc_no_writer")
    return flags

def _resolve_out_dir(out_dir, target_name):
    if not out_dir:
        return target_name
    if out_dir == ".":
        return ""
    if out_dir.startswith("/") or out_dir.endswith("/"):
        fail("out_dir must be a relative path without leading or trailing '/': '%s'" % out_dir)
    for segment in out_dir.split("/"):
        if segment in ("", ".", ".."):
            fail("out_dir contains invalid path segment '%s': '%s'" % (segment, out_dir))
    return out_dir

def _remote_compose_codegen_impl(ctx):
    language = ctx.attr.language
    resolved_out_dir = _resolve_out_dir(ctx.attr.out_dir, ctx.label.name)

    files_by_name = {}
    declared_files = []
    for filename in LANGUAGE_OUTPUTS[language]:
        rel_path = "%s/%s" % (resolved_out_dir, filename) if resolved_out_dir else filename
        out_file = ctx.actions.declare_file(rel_path)
        files_by_name[filename] = out_file
        declared_files.append(out_file)

    output_dir = declared_files[0].dirname
    args = ctx.actions.args()
    args.add("--language", language)
    args.add("--output-dir", output_dir)

    ctx.actions.run(
        executable = ctx.executable.generator,
        arguments = [args],
        outputs = declared_files,
        mnemonic = "RemoteComposeCodegen",
        progress_message = "Generating RemoteCompose %s bindings for %%{label}" % language,
    )

    output_groups = {}
    for group_name, filenames in LANGUAGE_OUTPUT_GROUPS[language].items():
        output_groups[group_name] = depset([files_by_name[f] for f in filenames])

    return [
        DefaultInfo(files = depset(declared_files)),
        OutputGroupInfo(**output_groups),
    ]

remote_compose_codegen = rule(
    implementation = _remote_compose_codegen_impl,
    doc = """Invokes RemoteSerializationCodeGenerator to emit wire-protocol bindings.

Generates deterministic source files for the selected target language into a
subdirectory named after the target (or `out_dir`) and exposes language-specific
`OutputGroupInfo` groups (`headers`/`sources` for C++, `operations`/`op_codes`
for Rust, `sources` for Python/Swift/TypeScript).
""",
    attrs = {
        "generator": attr.label(
            default = Label(":generator"),
            executable = True,
            cfg = "exec",
            doc = "Executable target invoking RemoteSerializationCodeGenerator.",
        ),
        "language": attr.string(
            mandatory = True,
            values = sorted(LANGUAGE_OUTPUTS.keys()),
            doc = "Target language: cpp, rust, python, swift, or typescript.",
        ),
        "out_dir": attr.string(
            default = "",
            doc = (
                "Package-relative output directory for generated files. " +
                "Defaults to the target name to avoid collisions between " +
                "targets in the same package. Set to '.' to emit directly " +
                "into the package root."
            ),
        ),
    },
)

def _to_snake_case(name):
    chars = []
    for i in range(len(name)):
        c = name[i]
        if c.isupper():
            if i > 0 and chars and chars[-1] != "_":
                prev = name[i - 1]
                nxt = name[i + 1] if i + 1 < len(name) else " "
                if prev.islower() or prev.isdigit() or (prev.isupper() and nxt.islower()):
                    chars.append("_")
            chars.append(c.lower())
        else:
            chars.append(c)
    return "".join(chars)

def _remote_compose_extension_codegen_impl(ctx):
    prefix = ctx.attr.prefix
    if not prefix:
        fail("prefix must be non-empty")
    language = ctx.attr.language
    snake = _to_snake_case(prefix)
    parts = snake.split("_")
    camel = parts[0] + "".join([p.capitalize() for p in parts[1:]])
    filenames_by_language = {
        "cpp": ["%sOperations.h" % prefix, "%sOperations.cpp" % prefix],
        "rust": ["%s_operations.rs" % snake],
        "python": ["%s_operations.py" % snake],
        "swift": ["%sOperations.swift" % prefix],
        "typescript": ["%sOperations.ts" % camel],
        "kotlin": ["%sOperations.kt" % prefix],
    }
    filenames = filenames_by_language[language]
    resolved = _resolve_out_dir(ctx.attr.out_dir, ctx.label.name)
    outputs = [
        ctx.actions.declare_file("%s/%s" % (resolved, f) if resolved else f)
        for f in filenames
    ]
    schema_file = ctx.file.extension_schema
    args = ctx.actions.args()
    args.add("--language", language)
    args.add("--output-dir", outputs[0].dirname)
    args.add("--extension-schema", schema_file.path)
    if ctx.attr.package_name:
        args.add("--package", ctx.attr.package_name)
    if ctx.attr.core_import:
        args.add("--core-import", ctx.attr.core_import)
    ctx.actions.run(
        executable = ctx.executable.generator,
        inputs = [schema_file],
        outputs = outputs,
        arguments = [args],
        mnemonic = "RemoteComposeExtensionCodegen",
        progress_message = (
            "Generating RemoteCompose %s extension bindings for %%{label}" % language
        ),
    )
    if language == "cpp":
        groups = {
            "headers": depset([outputs[0]]),
            "sources": depset([outputs[1]]),
        }
    else:
        groups = {"sources": depset(outputs)}
    return [
        DefaultInfo(files = depset(outputs)),
        OutputGroupInfo(**groups),
    ]

remote_compose_extension_codegen = rule(
    implementation = _remote_compose_extension_codegen_impl,
    doc = "Invokes RemoteSerializationCodeGenerator to emit OEM extension bindings.",
    attrs = {
        "core_import": attr.string(
            default = "",
            doc = "Optional core header/crate/module/import override.",
        ),
        "extension_schema": attr.label(
            allow_single_file = [".json"],
            mandatory = True,
            doc = "OEM extension schema JSON file.",
        ),
        "generator": attr.label(
            default = Label(":generator"),
            executable = True,
            cfg = "exec",
            doc = "Executable invoking RemoteSerializationCodeGenerator.",
        ),
        "language": attr.string(
            mandatory = True,
            values = ["cpp", "kotlin", "python", "rust", "swift", "typescript"],
            doc = "Target language: cpp, rust, python, swift, typescript, or kotlin.",
        ),
        "out_dir": attr.string(
            default = "",
            doc = (
                "Package-relative output directory " +
                "(defaults to target name; '.' for package root)."
            ),
        ),
        "package_name": attr.string(
            default = "",
            doc = "Optional package override for generated extension output.",
        ),
        "prefix": attr.string(
            mandatory = True,
            doc = "PascalCase extension prefix matching the schema's prefix field.",
        ),
    },
)
