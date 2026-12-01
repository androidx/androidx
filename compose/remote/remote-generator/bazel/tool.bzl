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

"""Helper macro for creating a RemoteSerializationCodeGenerator tool binary."""

load(":bazel/defs.bzl", "GENERATOR_JVM_FLAGS", "GENERATOR_MAIN_CLASS")

def remote_compose_generator_binary(
        name,
        java_binary,
        runtime_deps,
        jvm_flags = None,
        visibility = None,
        tags = None,
        testonly = None,
        **kwargs):
    """Defines a java_binary wrapping a prebuilt remote-generator library.

    Use this macro when consuming the published Maven artifact
    (`androidx.compose.remote:remote-generator` via `rules_jvm_external`) or an
    imported library target instead of building from source.

    The caller supplies the `java_binary` rule callable (for example, loaded
    from `@rules_java//java:defs.bzl`) so this module does not force a specific
    version of `rules_java` onto consumers.

    Args:
        name: Target name for the executable java_binary.
        java_binary: Rule callable used to define the Java binary (for example,
            `java_binary` loaded from `@rules_java//java:defs.bzl`).
        runtime_deps: List of library targets providing
            `androidx.compose.remote.generator.RemoteSerializationCodeGenerator`
            and its runtime dependencies.
        jvm_flags: Optional additional JVM flags appended after
            `GENERATOR_JVM_FLAGS` and forwarded to `java_binary`.
        visibility: Optional visibility list.
        tags: Optional tags list.
        testonly: Optional testonly flag.
        **kwargs: Additional keyword arguments forwarded to `java_binary`.
    """
    if not java_binary:
        fail("java_binary rule must be provided.")

    bin_kwargs = dict(kwargs)
    if visibility != None:
        bin_kwargs["visibility"] = visibility
    if tags != None:
        bin_kwargs["tags"] = tags
    if testonly != None:
        bin_kwargs["testonly"] = testonly

    java_binary(
        name = name,
        jvm_flags = GENERATOR_JVM_FLAGS + list(jvm_flags or []),
        main_class = GENERATOR_MAIN_CLASS,
        runtime_deps = runtime_deps,
        **bin_kwargs
    )
