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

"""Bazel macro for generating Swift RemoteCompose bindings."""

load(":bazel/defs.bzl", "remote_compose_codegen")

def remote_compose_swift_library(
        name,
        swift_library,
        module_name = None,
        generator = None,
        deps = None,
        visibility = None,
        tags = None,
        testonly = None,
        **kwargs):
    """Generates Swift RemoteCompose bindings and compiles a swift_library.

    The caller supplies the `swift_library` rule callable (for example, loaded
    from `@rules_swift//swift:swift_library.bzl`) so this module does not pull
    `rules_swift` into unrelated consumers.

    Args:
        name: Name of the resulting `swift_library` target.
        swift_library: Rule callable used to compile the generated Swift module
            (for example, `swift_library` loaded from
            `@rules_swift//swift:swift_library.bzl`).
        module_name: Optional Swift module name. When omitted, `swift_library`
            derives a valid module name from `name`.
        generator: Optional executable target overriding the default generator.
        deps: Optional dependencies forwarded to `swift_library`.
        visibility: Optional visibility list for the `swift_library`.
        tags: Optional tags forwarded to generated and library targets.
        testonly: Optional testonly flag forwarded to generated and library
            targets.
        **kwargs: Additional keyword arguments forwarded to `swift_library`.
    """
    if not swift_library:
        fail("swift_library rule must be provided.")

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
        language = "swift",
        out_dir = codegen_name,
        **codegen_kwargs
    )

    swift_kwargs = dict(kwargs)
    if module_name != None:
        swift_kwargs["module_name"] = module_name
    if deps != None:
        swift_kwargs["deps"] = deps
    if visibility != None:
        swift_kwargs["visibility"] = visibility
    if tags != None:
        swift_kwargs["tags"] = tags
    if testonly != None:
        swift_kwargs["testonly"] = testonly

    swift_library(
        name = name,
        srcs = [":" + codegen_name],
        **swift_kwargs
    )
