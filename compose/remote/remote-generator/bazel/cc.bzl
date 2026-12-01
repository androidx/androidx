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

"""Bazel macro for generating and compiling C++17 RemoteCompose bindings."""

load(":bazel/defs.bzl", "cpp_defines_for_profiles", "remote_compose_codegen")

def remote_compose_cc_library(
        name,
        cc_library,
        profiles = None,
        enable_writer = True,
        include_prefix = None,
        generator = None,
        defines = None,
        copts = None,
        deps = None,
        visibility = None,
        tags = None,
        testonly = None,
        **kwargs):
    """Generates and compiles C++17 RemoteCompose bindings as a cc_library.

    Generated headers (`WireBuffer.h`, `RemoteComposeOps.h`) are exposed via
    `strip_include_prefix` so dependents can `#include "RemoteComposeOps.h"` (or
    `#include "<include_prefix>/RemoteComposeOps.h"` when `include_prefix` is
    set). The generated code requires C++17 or newer.

    Profile and writer macros are propagated via `defines` so dependents compile
    against the same operation declarations as the library itself.

    The caller supplies the `cc_library` rule callable (for example, loaded from
    `@rules_cc//cc:defs.bzl`) so this module does not pull `rules_cc` into
    unrelated consumers.

    Args:
        name: Name of the resulting `cc_library` target.
        cc_library: Rule callable used to compile the generated C++ sources (for
            example, `cc_library` loaded from `@rules_cc//cc:defs.bzl`).
        profiles: Optional list of capability profile names (e.g. `["widgets"]`,
            `["widgets", "experimental"]`). Defaults to all profiles.
        enable_writer: Whether to enable `write()` / `save()` serialization
            methods (`RC_ENABLE_WRITER=1` when True, `0` when False).
        include_prefix: Optional virtual include directory prefix for headers.
        generator: Optional executable target overriding the default generator.
        defines: Optional additional preprocessor defines forwarded to
            `cc_library`.
        copts: Optional compiler flags forwarded to `cc_library`.
        deps: Optional dependencies forwarded to `cc_library`.
        visibility: Optional visibility list for the `cc_library`.
        tags: Optional tags forwarded to generated and library targets.
        testonly: Optional testonly flag forwarded to generated and library
            targets.
        **kwargs: Additional keyword arguments forwarded to `cc_library`.
    """
    if not cc_library:
        fail("cc_library rule must be provided.")

    codegen_name = name + "_codegen"
    hdrs_name = name + "_hdrs"
    srcs_name = name + "_srcs"

    common_private_kwargs = {
        "visibility": ["//visibility:private"],
    }
    if tags != None:
        common_private_kwargs["tags"] = tags
    if testonly != None:
        common_private_kwargs["testonly"] = testonly

    codegen_kwargs = dict(common_private_kwargs)
    if generator != None:
        codegen_kwargs["generator"] = generator

    remote_compose_codegen(
        name = codegen_name,
        language = "cpp",
        out_dir = codegen_name,
        **codegen_kwargs
    )

    native.filegroup(
        name = hdrs_name,
        srcs = [":" + codegen_name],
        output_group = "headers",
        **common_private_kwargs
    )

    native.filegroup(
        name = srcs_name,
        srcs = [":" + codegen_name],
        output_group = "sources",
        **common_private_kwargs
    )

    all_defines = cpp_defines_for_profiles(
        profiles = profiles,
        enable_writer = enable_writer,
    ) + list(defines or [])

    cc_kwargs = dict(kwargs)
    if include_prefix != None:
        cc_kwargs["include_prefix"] = include_prefix
    if copts != None:
        cc_kwargs["copts"] = copts
    if deps != None:
        cc_kwargs["deps"] = deps
    if visibility != None:
        cc_kwargs["visibility"] = visibility
    if tags != None:
        cc_kwargs["tags"] = tags
    if testonly != None:
        cc_kwargs["testonly"] = testonly

    cc_library(
        name = name,
        srcs = [":" + srcs_name],
        hdrs = [":" + hdrs_name],
        defines = all_defines,
        strip_include_prefix = codegen_name,
        **cc_kwargs
    )
