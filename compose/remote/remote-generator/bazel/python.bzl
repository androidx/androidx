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

"""Bazel macro for generating Python 3 RemoteCompose bindings."""

load(":bazel/defs.bzl", "remote_compose_codegen")

def remote_compose_py_library(
        name,
        py_library,
        generator = None,
        imports = None,
        deps = None,
        visibility = None,
        tags = None,
        testonly = None,
        **kwargs):
    """Generates Python 3 RemoteCompose bindings and exposes a py_library.

    Adds the generated output directory to `imports` so dependents can directly
    `import remote_compose`.

    The caller supplies the `py_library` rule callable (for example, loaded from
    `@rules_python//python:defs.bzl`) so this module does not pull `rules_python`
    into unrelated consumers.

    Args:
        name: Name of the resulting `py_library` target.
        py_library: Rule callable used to define the Python library (for
            example, `py_library` loaded from `@rules_python//python:defs.bzl`).
        generator: Optional executable target overriding the default generator.
        imports: Optional additional import paths forwarded to `py_library`.
        deps: Optional dependencies forwarded to `py_library`.
        visibility: Optional visibility list for the `py_library`.
        tags: Optional tags forwarded to generated and library targets.
        testonly: Optional testonly flag forwarded to generated and library
            targets.
        **kwargs: Additional keyword arguments forwarded to `py_library`.
    """
    if not py_library:
        fail("py_library rule must be provided.")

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
        language = "python",
        out_dir = codegen_name,
        **codegen_kwargs
    )

    py_kwargs = dict(kwargs)
    if deps != None:
        py_kwargs["deps"] = deps
    if visibility != None:
        py_kwargs["visibility"] = visibility
    if tags != None:
        py_kwargs["tags"] = tags
    if testonly != None:
        py_kwargs["testonly"] = testonly

    py_library(
        name = name,
        srcs = [":" + codegen_name],
        imports = [codegen_name] + list(imports or []),
        **py_kwargs
    )
