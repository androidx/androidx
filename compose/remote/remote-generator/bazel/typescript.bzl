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

"""Bazel macro for generating TypeScript RemoteCompose bindings."""

load(":bazel/defs.bzl", "remote_compose_codegen")

def remote_compose_ts_project(
        name,
        ts_project,
        generator = None,
        deps = None,
        visibility = None,
        tags = None,
        testonly = None,
        **kwargs):
    """Generates TypeScript RemoteCompose bindings and compiles a ts_project.

    The caller supplies the `ts_project` rule callable (for example, loaded from
    `@aspect_rules_ts//ts:defs.bzl`) so this module does not pull
    `aspect_rules_ts` into unrelated consumers.

    Args:
        name: Name of the resulting `ts_project` target.
        ts_project: Rule callable used to compile the generated TypeScript
            sources (for example, `ts_project` loaded from
            `@aspect_rules_ts//ts:defs.bzl`).
        generator: Optional executable target overriding the default generator.
        deps: Optional dependencies forwarded to `ts_project`.
        visibility: Optional visibility list for the `ts_project`.
        tags: Optional tags forwarded to generated and library targets.
        testonly: Optional testonly flag forwarded to generated and library
            targets.
        **kwargs: Additional keyword arguments forwarded to `ts_project` (such
            as `tsconfig`, `declaration`, `source_map`, or `transpiler`).
    """
    if not ts_project:
        fail("ts_project rule must be provided.")

    codegen_name = name + "_codegen"

    codegen_kwargs = {
        "visibility": ["//visibility:private"],
    }
    if generator != None:
        codegen_kwargs["generator"] = generator
    if tags != None:
        codegen_kwargs["tags"] = tags
    if testonly != None:
        codegen_kwargs["testonly"] = testonly

    remote_compose_codegen(
        name = codegen_name,
        language = "typescript",
        out_dir = codegen_name,
        **codegen_kwargs
    )

    ts_kwargs = dict(kwargs)
    if deps != None:
        ts_kwargs["deps"] = deps
    if visibility != None:
        ts_kwargs["visibility"] = visibility
    if tags != None:
        ts_kwargs["tags"] = tags
    if testonly != None:
        ts_kwargs["testonly"] = testonly

    ts_project(
        name = name,
        srcs = [":" + codegen_name],
        **ts_kwargs
    )
