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

"""Bazel macro for generating and compiling Rust RemoteCompose bindings."""

load(":bazel/defs.bzl", "remote_compose_codegen", "rust_cfg_flags_for_profiles")

def remote_compose_rust_library(
        name,
        rust_library,
        module = "operations",
        profiles = None,
        enable_writer = True,
        crate_name = None,
        edition = "2021",
        generator = None,
        rustc_flags = None,
        deps = None,
        proc_macro_deps = None,
        visibility = None,
        tags = None,
        testonly = None,
        **kwargs):
    """Generates and compiles Rust RemoteCompose bindings as a rust_library.

    Selects either the self-contained `remote_compose_operations.rs` crate
    (`module = "operations"`, default) or the `op_codes.rs` module
    (`module = "op_codes"`, which requires `num_derive` in `proc_macro_deps` and
    `num_traits` in `deps`).

    The caller supplies the `rust_library` rule callable (for example, loaded
    from `@rules_rust//rust:defs.bzl`) so this module does not pull `rules_rust`
    into unrelated consumers.

    Args:
        name: Name of the resulting `rust_library` target.
        rust_library: Rule callable used to compile the generated Rust crate
            (for example, `rust_library` loaded from
            `@rules_rust//rust:defs.bzl`).
        module: Which generated Rust module to compile: `"operations"` (default)
            or `"op_codes"`.
        profiles: Optional list of capability profile names (only valid when
            `module = "operations"`). Defaults to all profiles.
        enable_writer: Whether to enable `write()` / `save()` serialization
            methods (only valid when `module = "operations"`).
        crate_name: Optional Rust crate name. When omitted, `rust_library`
            derives a valid crate name from `name`.
        edition: Rust edition passed to `rust_library`. Defaults to `"2021"`.
        generator: Optional executable target overriding the default generator.
        rustc_flags: Optional additional `rustc` flags forwarded to
            `rust_library`.
        deps: Optional crate dependencies forwarded to `rust_library`.
        proc_macro_deps: Optional proc-macro dependencies forwarded to
            `rust_library`.
        visibility: Optional visibility list for the `rust_library`.
        tags: Optional tags forwarded to generated and library targets.
        testonly: Optional testonly flag forwarded to generated and library
            targets.
        **kwargs: Additional keyword arguments forwarded to `rust_library`.
    """
    if not rust_library:
        fail("rust_library rule must be provided.")

    if module not in ("operations", "op_codes"):
        fail("Unsupported Rust module '%s'. Expected 'operations' or 'op_codes'." % module)

    if module == "operations":
        cfg_flags = rust_cfg_flags_for_profiles(
            profiles = profiles,
            enable_writer = enable_writer,
        )
    else:
        if profiles or not enable_writer:
            fail("profiles and enable_writer=False are only supported when module='operations'.")
        cfg_flags = []

    codegen_name = name + "_codegen"
    src_name = name + "_src"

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
        language = "rust",
        out_dir = codegen_name,
        **codegen_kwargs
    )

    native.filegroup(
        name = src_name,
        srcs = [":" + codegen_name],
        output_group = module,
        **common_private_kwargs
    )

    rust_kwargs = dict(kwargs)
    if crate_name != None:
        rust_kwargs["crate_name"] = crate_name
    all_rustc_flags = cfg_flags + list(rustc_flags or [])
    if all_rustc_flags:
        rust_kwargs["rustc_flags"] = all_rustc_flags
    if deps != None:
        rust_kwargs["deps"] = deps
    if proc_macro_deps != None:
        rust_kwargs["proc_macro_deps"] = proc_macro_deps
    if visibility != None:
        rust_kwargs["visibility"] = visibility
    if tags != None:
        rust_kwargs["tags"] = tags
    if testonly != None:
        rust_kwargs["testonly"] = testonly

    rust_library(
        name = name,
        srcs = [":" + src_name],
        crate_root = ":" + src_name,
        edition = edition,
        **rust_kwargs
    )
