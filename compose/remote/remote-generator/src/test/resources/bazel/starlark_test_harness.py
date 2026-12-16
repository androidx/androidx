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

"""Offline Starlark execution harness for remote-generator Bazel rules.

Invoked from RemoteSerializationCodeGeneratorCliAndBazelTest under AndroidX
Gradle to parse and execute MODULE.bazel, BUILD.bazel, bazel/*.bzl, and
examples/ without requiring a Bazel installation or network access.
"""

import ast
import glob as py_glob
import os
import subprocess
import sys


class StarlarkFail(Exception):
    """Raised when Starlark code invokes fail(...)."""


class FakeFile:
    def __init__(self, path):
        self.path = path
        self.dirname = os.path.dirname(path)
        self.basename = os.path.basename(path)


class FakeArgs:
    def __init__(self):
        self.values = []

    def add(self, *items):
        self.values.extend(str(x) for x in items)


class FakeActions:
    def __init__(self, bin_root, package):
        self._bin_root = bin_root
        self._package = package
        self.declared_files = []
        self.runs = []

    def declare_file(self, filename):
        full = (
            os.path.join(self._bin_root, self._package, filename)
            if self._package
            else os.path.join(self._bin_root, filename)
        )
        f = FakeFile(full)
        self.declared_files.append(f)
        return f

    def args(self):
        return FakeArgs()

    def run(self, **kwargs):
        self.runs.append(kwargs)


class FakeAttrFactory:
    def label(self, **kwargs):
        return ("attr.label", kwargs)

    def string(self, **kwargs):
        return ("attr.string", kwargs)


class FakeRule:
    def __init__(self, implementation, attrs, doc=""):
        self.implementation = implementation
        self.attrs = attrs
        self.doc = doc
        self.calls = []

    def __call__(self, **kwargs):
        self.calls.append(kwargs)


class FakeProvider:
    def __init__(self, kind, **kwargs):
        self.kind = kind
        self.fields = kwargs
        for k, v in kwargs.items():
            setattr(self, k, v)


class FakeNative:
    def __init__(self):
        self.filegroups = []

    def filegroup(self, **kwargs):
        self.filegroups.append(kwargs)


class FakeLabelObj:
    def __init__(self, name):
        self.name = name


class FakeNamespace:
    def __init__(self, **kwargs):
        for k, v in kwargs.items():
            setattr(self, k, v)


class FakeExtensionProxy:
    def __init__(self):
        self.calls = []

    def __getattr__(self, method_name):
        def _call(**kwargs):
            self.calls.append((method_name, kwargs))

        return _call


def _fail(msg):
    raise StarlarkFail(str(msg))


def _depset(direct=None):
    return tuple(direct or ())


def _load_bzl(path, load_table, extra_globals=None):
    env = {
        "Label": lambda s: ("Label", s),
        "attr": FakeAttrFactory(),
        "rule": lambda implementation, attrs=None, doc="": FakeRule(implementation, attrs or {}, doc),
        "fail": _fail,
        "depset": _depset,
        "DefaultInfo": lambda **kw: FakeProvider("DefaultInfo", **kw),
        "OutputGroupInfo": lambda **kw: FakeProvider("OutputGroupInfo", **kw),
    }
    if extra_globals:
        env.update(extra_globals)

    def _load(module_label, *symbols):
        if module_label not in load_table:
            raise AssertionError(f"Unexpected load({module_label!r}) in {path}")
        mod = load_table[module_label]
        for sym in symbols:
            if sym not in mod:
                raise AssertionError(f"Symbol {sym!r} not exported by {module_label!r}")
            env[sym] = mod[sym]

    env["load"] = _load
    with open(path, "r", encoding="utf-8") as fh:
        source = fh.read()
    exec(compile(source, path, "exec"), env)
    return env


def check_syntax(project_dir):
    files = (
        [
            os.path.join(project_dir, "MODULE.bazel"),
            os.path.join(project_dir, "BUILD.bazel"),
        ]
        + sorted(py_glob.glob(os.path.join(project_dir, "bazel", "*.bzl")))
        + sorted(py_glob.glob(os.path.join(project_dir, "examples", "**", "MODULE.bazel"), recursive=True))
        + sorted(py_glob.glob(os.path.join(project_dir, "examples", "**", "BUILD.bazel"), recursive=True))
    )
    assert len(files) >= 15, f"Expected root and example Bazel files, got {files}"
    for path in files:
        with open(path, "r", encoding="utf-8") as fh:
            ast.parse(fh.read(), filename=path)


def test_defs_and_real_cli_execution(project_dir, java_bin, classpath, work_dir):
    defs_path = os.path.join(project_dir, "bazel", "defs.bzl")
    defs = _load_bzl(defs_path, load_table={})

    # 0. Deterministic JVM flags
    assert defs["GENERATOR_JVM_FLAGS"] == [
        "-Dfile.encoding=UTF-8",
        "-Duser.timezone=UTC",
        "-Duser.language=en",
        "-Duser.country=US",
    ]

    # 1. cpp_defines_for_profiles
    assert defs["cpp_defines_for_profiles"]() == ["RC_ENABLE_WRITER=1"]
    assert defs["cpp_defines_for_profiles"](profiles=[], enable_writer=False) == [
        "RC_ENABLE_WRITER=0",
    ]
    assert defs["cpp_defines_for_profiles"](
        profiles=["widgets", "widgets", "experimental"],
        enable_writer=False,
    ) == [
        "RC_PROFILE_WIDGETS=1",
        "RC_PROFILE_EXPERIMENTAL=1",
        "RC_ENABLE_WRITER=0",
    ]
    try:
        defs["cpp_defines_for_profiles"](profiles=["not_a_profile"])
        raise AssertionError("Expected StarlarkFail for unknown C++ profile")
    except StarlarkFail as exc:
        assert "Unknown RemoteCompose profile 'not_a_profile'" in str(exc)

    # 2. rust_cfg_flags_for_profiles
    assert defs["rust_cfg_flags_for_profiles"]() == []
    assert defs["rust_cfg_flags_for_profiles"](enable_writer=False) == ["--cfg=rc_no_writer"]
    assert defs["rust_cfg_flags_for_profiles"](
        profiles=["androidx", "androidx", "experimental"],
        enable_writer=False,
    ) == [
        "--cfg=rc_profile_androidx",
        "--cfg=rc_profile_experimental",
        "--cfg=rc_no_writer",
    ]
    try:
        defs["rust_cfg_flags_for_profiles"](profiles=["unknown"])
        raise AssertionError("Expected StarlarkFail for unknown Rust profile")
    except StarlarkFail as exc:
        assert "Unknown RemoteCompose profile 'unknown'" in str(exc)

    # 3. _resolve_out_dir validation
    resolve = defs["_resolve_out_dir"]
    assert resolve("", "my_target") == "my_target"
    assert resolve(".", "my_target") == ""
    assert resolve("gen/sub", "my_target") == "gen/sub"
    for bad in ("/abs", "trailing/", "a/../b", "..", "a//b", "a/./b"):
        try:
            resolve(bad, "my_target")
            raise AssertionError(f"Expected StarlarkFail for invalid out_dir {bad!r}")
        except StarlarkFail:
            pass

    # 4. remote_compose_codegen rule implementation + live CLI execution
    rule_obj = defs["remote_compose_codegen"]
    assert rule_obj.attrs["generator"][1]["default"] == ("Label", ":generator")
    assert rule_obj.attrs["generator"][1]["executable"] is True
    assert rule_obj.attrs["generator"][1]["cfg"] == "exec"

    impl = rule_obj.implementation
    for lang, expected_filenames in defs["LANGUAGE_OUTPUTS"].items():
        for target_name, out_dir_attr, expected_rel_prefix in (
            (f"rc_{lang}_default", "", f"rc_{lang}_default"),
            (f"rc_{lang}_root", ".", ""),
            (f"rc_{lang}_nested", "nested/out", "nested/out"),
        ):
            bin_root = os.path.join(work_dir, f"bin_{target_name}")
            actions = FakeActions(bin_root, "my/pkg")
            ctx = FakeNamespace(
                label=FakeLabelObj(target_name),
                attr=FakeNamespace(language=lang, out_dir=out_dir_attr),
                executable=FakeNamespace(generator="FAKE_GEN_EXE"),
                actions=actions,
            )
            providers = impl(ctx)
            assert len(providers) == 2
            default_info, group_info = providers
            assert default_info.kind == "DefaultInfo"
            assert group_info.kind == "OutputGroupInfo"

            declared_paths = [f.path for f in default_info.files]
            expected_dir = (
                os.path.join(bin_root, "my/pkg", expected_rel_prefix)
                if expected_rel_prefix
                else os.path.join(bin_root, "my/pkg")
            )
            expected_paths = [os.path.join(expected_dir, fn) for fn in expected_filenames]
            assert declared_paths == expected_paths, (declared_paths, expected_paths)

            # Check OutputGroupInfo matches LANGUAGE_OUTPUT_GROUPS
            expected_groups = defs["LANGUAGE_OUTPUT_GROUPS"][lang]
            assert set(group_info.fields.keys()) == set(expected_groups.keys())
            for grp, grp_files in expected_groups.items():
                actual_grp_paths = [f.path for f in group_info.fields[grp]]
                assert actual_grp_paths == [os.path.join(expected_dir, fn) for fn in grp_files]

            # Check ctx.actions.run invocation
            assert len(actions.runs) == 1
            run_call = actions.runs[0]
            assert run_call["executable"] == "FAKE_GEN_EXE"
            assert run_call["mnemonic"] == "RemoteComposeCodegen"
            assert [f.path for f in run_call["outputs"]] == expected_paths
            cli_args = run_call["arguments"][0].values
            assert cli_args == ["--language", lang, "--output-dir", expected_dir], cli_args

            # Execute the real Java CLI with the exact args produced by the Bazel rule!
            if out_dir_attr == "":
                proc = subprocess.run(
                    [
                        java_bin,
                        *defs["GENERATOR_JVM_FLAGS"],
                        "-cp",
                        classpath,
                        defs["GENERATOR_MAIN_CLASS"],
                        *cli_args,
                    ],
                    capture_output=True,
                    text=True,
                    check=False,
                )
                assert proc.returncode == 0, (
                    f"Real CLI failed for {lang} with rule args {cli_args}:\n"
                    f"stdout={proc.stdout}\nstderr={proc.stderr}"
                )
                for p in expected_paths:
                    assert os.path.isfile(p) and os.path.getsize(p) > 0, (
                        f"Declared Bazel output missing or empty after CLI run: {p}"
                    )

    return defs


def _assert_no_none_values(call_kwargs, rule_name):
    none_keys = [k for k, v in call_kwargs.items() if v is None]
    assert not none_keys, f"{rule_name} received None for optional args: {none_keys}"


def test_language_macros(project_dir, defs):
    recorded = {}

    def make_recorder(name):
        calls = []
        recorded[name] = calls

        def _rec(**kwargs):
            _assert_no_none_values(kwargs, name)
            calls.append(kwargs)

        return _rec

    java_binary_rule = make_recorder("java_binary")
    cc_library_rule = make_recorder("cc_library")
    rust_library_rule = make_recorder("rust_library")
    py_library_rule = make_recorder("py_library")
    swift_library_rule = make_recorder("swift_library")
    ts_project_rule = make_recorder("ts_project")

    native_mock = FakeNative()
    codegen_calls = []

    def mock_codegen(**kwargs):
        _assert_no_none_values(kwargs, "remote_compose_codegen")
        codegen_calls.append(kwargs)

    defs_exports = dict(defs)
    defs_exports["remote_compose_codegen"] = mock_codegen

    # Macro .bzl files must NOT load any external @rules_* repository.
    load_table = {
        ":bazel/defs.bzl": defs_exports,
    }

    # tool.bzl
    tool_mod = _load_bzl(os.path.join(project_dir, "bazel", "tool.bzl"), load_table)
    tool_mod["remote_compose_generator_binary"](
        name="rc_gen",
        java_binary=java_binary_rule,
        runtime_deps=["@maven//:androidx_compose_remote_remote_generator"],
    )
    assert recorded["java_binary"][-1] == {
        "name": "rc_gen",
        "jvm_flags": defs["GENERATOR_JVM_FLAGS"],
        "main_class": defs["GENERATOR_MAIN_CLASS"],
        "runtime_deps": ["@maven//:androidx_compose_remote_remote_generator"],
    }
    tool_mod["remote_compose_generator_binary"](
        name="rc_gen_custom",
        java_binary=java_binary_rule,
        runtime_deps=[":lib"],
        jvm_flags=["-Xmx512m"],
        tags=["manual"],
        testonly=True,
        visibility=["//visibility:public"],
    )
    assert recorded["java_binary"][-1]["jvm_flags"] == defs["GENERATOR_JVM_FLAGS"] + ["-Xmx512m"]
    assert recorded["java_binary"][-1]["testonly"] is True
    try:
        tool_mod["remote_compose_generator_binary"](
            name="rc_gen_missing_rule",
            java_binary=None,
            runtime_deps=[":lib"],
        )
        raise AssertionError("Expected StarlarkFail when java_binary is None")
    except StarlarkFail:
        pass

    # cc.bzl
    cc_mod = _load_bzl(
        os.path.join(project_dir, "bazel", "cc.bzl"),
        load_table,
        extra_globals={"native": native_mock},
    )
    cc_mod["remote_compose_cc_library"](name="rc_cpp_default", cc_library=cc_library_rule)
    assert codegen_calls[-1] == {
        "name": "rc_cpp_default_codegen",
        "language": "cpp",
        "out_dir": "rc_cpp_default_codegen",
        "visibility": ["//visibility:private"],
    }
    assert native_mock.filegroups[-2]["output_group"] == "headers"
    assert native_mock.filegroups[-1]["output_group"] == "sources"
    assert recorded["cc_library"][-1] == {
        "name": "rc_cpp_default",
        "srcs": [":rc_cpp_default_srcs"],
        "hdrs": [":rc_cpp_default_hdrs"],
        "defines": ["RC_ENABLE_WRITER=1"],
        "strip_include_prefix": "rc_cpp_default_codegen",
    }

    cc_mod["remote_compose_cc_library"](
        name="rc_cpp_widgets",
        cc_library=cc_library_rule,
        profiles=["widgets"],
        enable_writer=False,
        include_prefix="remote_compose",
        generator=":custom_gen",
        defines=["MY_FLAG=1"],
        copts=["-Wall"],
        tags=["manual"],
        testonly=True,
        visibility=["//visibility:public"],
    )
    assert codegen_calls[-1]["generator"] == ":custom_gen"
    assert codegen_calls[-1]["tags"] == ["manual"]
    assert codegen_calls[-1]["testonly"] is True
    assert native_mock.filegroups[-1]["testonly"] is True
    assert recorded["cc_library"][-1]["defines"] == [
        "RC_PROFILE_WIDGETS=1",
        "RC_ENABLE_WRITER=0",
        "MY_FLAG=1",
    ]
    assert recorded["cc_library"][-1]["include_prefix"] == "remote_compose"
    assert recorded["cc_library"][-1]["copts"] == ["-Wall"]
    try:
        cc_mod["remote_compose_cc_library"](name="rc_cpp_missing_rule", cc_library=None)
        raise AssertionError("Expected StarlarkFail when cc_library is None")
    except StarlarkFail:
        pass

    # rust.bzl
    rust_mod = _load_bzl(
        os.path.join(project_dir, "bazel", "rust.bzl"),
        load_table,
        extra_globals={"native": native_mock},
    )
    rust_mod["remote_compose_rust_library"](name="rc-rs-default", rust_library=rust_library_rule)
    assert native_mock.filegroups[-1]["output_group"] == "operations"
    assert recorded["rust_library"][-1] == {
        "name": "rc-rs-default",
        "srcs": [":rc-rs-default_src"],
        "crate_root": ":rc-rs-default_src",
        "edition": "2021",
    }

    rust_mod["remote_compose_rust_library"](
        name="rc_rs_widgets",
        rust_library=rust_library_rule,
        profiles=["widgets"],
        enable_writer=False,
        crate_name="rc_widgets",
        rustc_flags=["-Copt-level=z"],
    )
    assert recorded["rust_library"][-1]["rustc_flags"] == [
        "--cfg=rc_profile_widgets",
        "--cfg=rc_no_writer",
        "-Copt-level=z",
    ]
    assert recorded["rust_library"][-1]["crate_name"] == "rc_widgets"

    rust_mod["remote_compose_rust_library"](
        name="rc_rs_opcodes",
        rust_library=rust_library_rule,
        module="op_codes",
        deps=[":num_traits"],
        proc_macro_deps=[":num_derive"],
    )
    assert native_mock.filegroups[-1]["output_group"] == "op_codes"
    assert recorded["rust_library"][-1]["deps"] == [":num_traits"]
    assert recorded["rust_library"][-1]["proc_macro_deps"] == [":num_derive"]

    for bad_kwargs in (
        {"name": "bad0", "rust_library": None},
        {"name": "bad1", "rust_library": rust_library_rule, "module": "unknown"},
        {
            "name": "bad2",
            "rust_library": rust_library_rule,
            "module": "op_codes",
            "profiles": ["widgets"],
        },
        {
            "name": "bad3",
            "rust_library": rust_library_rule,
            "module": "op_codes",
            "enable_writer": False,
        },
    ):
        try:
            rust_mod["remote_compose_rust_library"](**bad_kwargs)
            raise AssertionError(f"Expected StarlarkFail for {bad_kwargs}")
        except StarlarkFail:
            pass

    # python.bzl
    py_mod = _load_bzl(os.path.join(project_dir, "bazel", "python.bzl"), load_table)
    py_mod["remote_compose_py_library"](name="rc_py", py_library=py_library_rule)
    assert recorded["py_library"][-1] == {
        "name": "rc_py",
        "srcs": [":rc_py_codegen"],
        "imports": ["rc_py_codegen"],
    }
    py_mod["remote_compose_py_library"](
        name="rc_py_extra", py_library=py_library_rule, imports=["extra"]
    )
    assert recorded["py_library"][-1]["imports"] == ["rc_py_extra_codegen", "extra"]
    try:
        py_mod["remote_compose_py_library"](name="rc_py_missing_rule", py_library=None)
        raise AssertionError("Expected StarlarkFail when py_library is None")
    except StarlarkFail:
        pass

    # swift.bzl
    swift_mod = _load_bzl(os.path.join(project_dir, "bazel", "swift.bzl"), load_table)
    swift_mod["remote_compose_swift_library"](name="rc-swift", swift_library=swift_library_rule)
    assert recorded["swift_library"][-1] == {
        "name": "rc-swift",
        "srcs": [":rc-swift_codegen"],
    }
    swift_mod["remote_compose_swift_library"](
        name="rc_swift_custom", swift_library=swift_library_rule, module_name="RemoteCompose"
    )
    assert recorded["swift_library"][-1]["module_name"] == "RemoteCompose"
    try:
        swift_mod["remote_compose_swift_library"](name="rc_swift_missing_rule", swift_library=None)
        raise AssertionError("Expected StarlarkFail when swift_library is None")
    except StarlarkFail:
        pass

    # typescript.bzl
    ts_mod = _load_bzl(os.path.join(project_dir, "bazel", "typescript.bzl"), load_table)
    ts_mod["remote_compose_ts_project"](
        name="rc_ts", ts_project=ts_project_rule, tsconfig=":tsconfig"
    )
    assert recorded["ts_project"][-1] == {
        "name": "rc_ts",
        "srcs": [":rc_ts_codegen"],
        "tsconfig": ":tsconfig",
    }
    try:
        ts_mod["remote_compose_ts_project"](name="rc_ts_missing_rule", ts_project=None)
        raise AssertionError("Expected StarlarkFail when ts_project is None")
    except StarlarkFail:
        pass

    return {
        "cc": cc_mod,
        "python": py_mod,
        "rust": rust_mod,
        "swift": swift_mod,
        "typescript": ts_mod,
        "tool": tool_mod,
    }


def test_build_bazel_in_root_and_subpackage_modes(project_dir, defs):
    build_path = os.path.join(project_dir, "BUILD.bazel")
    expected_bzl_libs = {
        "defs_bzl": (["bazel/defs.bzl"], None),
        "cc_bzl": (["bazel/cc.bzl"], [":defs_bzl"]),
        "python_bzl": (["bazel/python.bzl"], [":defs_bzl"]),
        "rust_bzl": (["bazel/rust.bzl"], [":defs_bzl"]),
        "swift_bzl": (["bazel/swift.bzl"], [":defs_bzl"]),
        "tool_bzl": (["bazel/tool.bzl"], [":defs_bzl"]),
        "typescript_bzl": (["bazel/typescript.bzl"], [":defs_bzl"]),
    }

    for pkg_name, expected_strip_prefix in (
        ("", "src/main/resources"),
        ("compose/remote/remote-generator", "compose/remote/remote-generator/src/main/resources"),
    ):
        bzl_libs = {}
        kt_plugins = []
        kt_libs = []
        java_bins = []
        label_flags = []
        exported = []

        def _glob(patterns):
            matched = []
            for pat in patterns:
                for p in sorted(py_glob.glob(os.path.join(project_dir, pat), recursive=True)):
                    if os.path.isfile(p):
                        matched.append(os.path.relpath(p, project_dir))
            return matched

        def _bzl_library(**kw):
            bzl_libs[kw["name"]] = kw

        load_table = {
            ":bazel/defs.bzl": defs,
            "@bazel_skylib//:bzl_library.bzl": {"bzl_library": _bzl_library},
            "@rules_java//java:defs.bzl": {"java_binary": lambda **kw: java_bins.append(kw)},
            "@rules_kotlin//kotlin:core.bzl": {
                "kt_compiler_plugin": lambda **kw: kt_plugins.append(kw),
            },
            "@rules_kotlin//kotlin:jvm.bzl": {"kt_jvm_library": lambda **kw: kt_libs.append(kw)},
        }
        _load_bzl(
            build_path,
            load_table,
            extra_globals={
                "package": lambda **kw: None,
                "exports_files": lambda files, **kw: exported.extend(files),
                "glob": _glob,
                "package_name": lambda p=pkg_name: p,
                "label_flag": lambda **kw: label_flags.append(kw),
            },
        )

        assert set(bzl_libs.keys()) == set(expected_bzl_libs.keys()), bzl_libs.keys()
        for name, (srcs, deps) in expected_bzl_libs.items():
            assert bzl_libs[name]["srcs"] == srcs
            assert bzl_libs[name].get("deps") == deps

        assert len(kt_plugins) == 1
        assert kt_plugins[0]["name"] == "serialization_plugin"
        assert kt_plugins[0]["id"] == "org.jetbrains.kotlin.serialization"

        assert len(kt_libs) == 1
        lib = kt_libs[0]
        assert lib["name"] == "remote_generator_lib"
        assert lib["plugins"] == [":serialization_plugin"]
        assert lib["resource_strip_prefix"] == expected_strip_prefix
        assert any(s.endswith("RemoteSerializationCodeGenerator.kt") for s in lib["srcs"])
        assert "src/main/resources/schema/operations.json" in lib["resources"]

        assert len(java_bins) == 1
        assert java_bins[0]["name"] == "remote_generator"
        assert java_bins[0]["main_class"] == defs["GENERATOR_MAIN_CLASS"]
        assert java_bins[0]["runtime_deps"] == [":remote_generator_lib"]
        assert java_bins[0]["jvm_flags"] == defs["GENERATOR_JVM_FLAGS"]

        assert len(label_flags) == 1
        assert label_flags[0]["name"] == "generator"
        assert label_flags[0]["build_setting_default"] == ":remote_generator"

        assert "bazel/defs.bzl" in exported
        assert "src/main/resources/schema/operations.json" in exported


def test_examples_workspace(project_dir, defs):
    examples_dir = os.path.join(project_dir, "examples")
    assert os.path.isdir(examples_dir), f"Missing examples directory: {examples_dir}"

    # 1. Evaluate examples/MODULE.bazel
    modules = []
    deps = []
    overrides = []
    extensions = []
    used_repos = []

    def _use_extension(*args, **kwargs):
        proxy = FakeExtensionProxy()
        extensions.append((args, kwargs, proxy))
        return proxy

    _load_bzl(
        os.path.join(examples_dir, "MODULE.bazel"),
        load_table={},
        extra_globals={
            "module": lambda **kw: modules.append(kw),
            "bazel_dep": lambda **kw: deps.append(kw),
            "local_path_override": lambda **kw: overrides.append(kw),
            "use_extension": _use_extension,
            "use_repo": lambda *args, **kw: used_repos.append((args, kw)),
        },
    )
    assert len(modules) == 1
    assert any(d["name"] == "androidx_remote_compose_generator" for d in deps)
    assert any(
        o["module_name"] == "androidx_remote_compose_generator" and o["path"] == ".."
        for o in overrides
    )

    # 2. Evaluate every examples/<lang>/BUILD.bazel against the real bazel/*.bzl macros
    native_mock = FakeNative()
    codegen_calls = []
    defs_exports = dict(defs)
    defs_exports["remote_compose_codegen"] = lambda **kw: codegen_calls.append(kw)
    macro_load_table = {":bazel/defs.bzl": defs_exports}

    macros = {}
    for lang_file in ("cc.bzl", "python.bzl", "rust.bzl", "swift.bzl", "typescript.bzl"):
        macros[lang_file] = _load_bzl(
            os.path.join(project_dir, "bazel", lang_file),
            macro_load_table,
            extra_globals={"native": native_mock},
        )

    recorded = {}

    def make_recorder(name):
        calls = []
        recorded[name] = calls
        return lambda **kw: calls.append(kw)

    example_load_table = {
        "@androidx_remote_compose_generator//:bazel/cc.bzl": macros["cc.bzl"],
        "@androidx_remote_compose_generator//:bazel/python.bzl": macros["python.bzl"],
        "@androidx_remote_compose_generator//:bazel/rust.bzl": macros["rust.bzl"],
        "@androidx_remote_compose_generator//:bazel/swift.bzl": macros["swift.bzl"],
        "@androidx_remote_compose_generator//:bazel/typescript.bzl": macros["typescript.bzl"],
        "@rules_cc//cc:defs.bzl": {
            "cc_library": make_recorder("cc_library"),
            "cc_test": make_recorder("cc_test"),
        },
        "@rules_python//python:defs.bzl": {
            "py_library": make_recorder("py_library"),
            "py_test": make_recorder("py_test"),
        },
        "@rules_rust//rust:defs.bzl": {
            "rust_library": make_recorder("rust_library"),
            "rust_test": make_recorder("rust_test"),
        },
        "@rules_swift//swift:swift_library.bzl": {
            "swift_library": make_recorder("swift_library"),
        },
        "@rules_swift//swift:swift_test.bzl": {
            "swift_test": make_recorder("swift_test"),
        },
        "@aspect_rules_ts//ts:defs.bzl": {
            "ts_project": make_recorder("ts_project"),
        },
    }

    for subpkg in ("cpp", "python", "rust", "swift", "typescript"):
        subpkg_dir = os.path.join(examples_dir, subpkg)
        build_file = os.path.join(subpkg_dir, "BUILD.bazel")
        assert os.path.isfile(build_file), f"Missing {build_file}"
        _load_bzl(build_file, example_load_table)

    # Verify all 5 languages generated bindings and wired consumer targets to existing files
    generated_langs = {c["language"] for c in codegen_calls}
    assert generated_langs == set(defs["LANGUAGE_OUTPUTS"].keys()), generated_langs
    assert len(recorded["cc_library"]) == 2
    assert len(recorded["cc_test"]) == 1
    assert len(recorded["py_library"]) == 1
    assert len(recorded["py_test"]) == 1
    assert len(recorded["rust_library"]) == 2
    assert len(recorded["rust_test"]) == 1
    assert len(recorded["swift_library"]) == 1
    assert len(recorded["swift_test"]) == 1
    assert len(recorded["ts_project"]) == 2

    # Ensure every literal source file referenced by example test/consumer targets exists on disk
    for subpkg, rule_key in (
        ("cpp", "cc_test"),
        ("python", "py_test"),
        ("rust", "rust_test"),
        ("swift", "swift_test"),
        ("typescript", "ts_project"),
    ):
        for call in recorded[rule_key]:
            for src in call.get("srcs", []):
                if not src.startswith(":"):
                    src_path = os.path.join(examples_dir, subpkg, src)
                    assert os.path.isfile(src_path), f"Missing example source file: {src_path}"


def collect_extension_outputs(defs, prefix, work_dir="/tmp/rc_ext_outputs"):
    rule_obj = defs["remote_compose_extension_codegen"]
    schema_file = FakeFile(os.path.join(work_dir, f"{prefix}.json"))
    outputs = {}
    for lang in ("cpp", "rust", "python", "swift", "typescript", "kotlin"):
        actions = FakeActions(os.path.join(work_dir, f"ext_{prefix}_{lang}"), "my/pkg")
        ctx = FakeNamespace(
            label=FakeLabelObj(f"ext_{prefix}_{lang}"),
            attr=FakeNamespace(
                language=lang,
                prefix=prefix,
                out_dir="",
                package_name="",
                core_import="",
            ),
            file=FakeNamespace(extension_schema=schema_file),
            executable=FakeNamespace(generator="FAKE_GEN_EXE"),
            actions=actions,
        )
        default_info, _ = rule_obj.implementation(ctx)
        outputs[lang] = [f.basename for f in default_info.files]
    return outputs


def test_extension_codegen(defs, work_dir):
    snake = defs["_to_snake_case"]
    for raw, exp in (
        ("LGDisplay", "lg_display"),
        ("ACMEFoo", "acme_foo"),
        ("XRKit", "xr_kit"),
        ("Acme", "acme"),
        ("MyExt2", "my_ext2"),
        ("MyExt2Bar", "my_ext2_bar"),
    ):
        assert snake(raw) == exp, (raw, snake(raw), exp)
    rule_obj = defs["remote_compose_extension_codegen"]
    assert rule_obj.attrs["extension_schema"][1]["allow_single_file"] == [".json"]
    assert rule_obj.attrs["extension_schema"][1]["mandatory"] is True
    assert set(rule_obj.attrs["language"][1]["values"]) == {
        "cpp",
        "rust",
        "python",
        "swift",
        "typescript",
        "kotlin",
    }
    expected_by_prefix = {
        "LGDisplay": {
            "cpp": ["LGDisplayOperations.h", "LGDisplayOperations.cpp"],
            "rust": ["lg_display_operations.rs"],
            "python": ["lg_display_operations.py"],
            "swift": ["LGDisplayOperations.swift"],
            "typescript": ["lgDisplayOperations.ts"],
            "kotlin": ["LGDisplayOperations.kt"],
        },
        "ACMEFoo": {
            "cpp": ["ACMEFooOperations.h", "ACMEFooOperations.cpp"],
            "rust": ["acme_foo_operations.rs"],
            "python": ["acme_foo_operations.py"],
            "swift": ["ACMEFooOperations.swift"],
            "typescript": ["acmeFooOperations.ts"],
            "kotlin": ["ACMEFooOperations.kt"],
        },
        "XRKit": {
            "cpp": ["XRKitOperations.h", "XRKitOperations.cpp"],
            "rust": ["xr_kit_operations.rs"],
            "python": ["xr_kit_operations.py"],
            "swift": ["XRKitOperations.swift"],
            "typescript": ["xrKitOperations.ts"],
            "kotlin": ["XRKitOperations.kt"],
        },
    }
    for prefix, expected in expected_by_prefix.items():
        actual = collect_extension_outputs(defs, prefix, work_dir)
        assert actual == expected, (prefix, actual, expected)
        for lang, names in actual.items():
            print(f"EXT_OUTPUTS:{prefix}:{lang}=" + ",".join(names))

    schema_file = FakeFile(os.path.join(work_dir, "lg_display.json"))
    for lang, names in expected_by_prefix["LGDisplay"].items():
        pkg, imp = (
            ("com.lg.ext", "")
            if lang == "kotlin"
            else (("", "core_ref") if lang == "cpp" else ("", ""))
        )
        actions = FakeActions(os.path.join(work_dir, f"ext_{lang}"), "my/pkg")
        ctx = FakeNamespace(
            label=FakeLabelObj(f"ext_{lang}"),
            attr=FakeNamespace(
                language=lang,
                prefix="LGDisplay",
                out_dir="",
                package_name=pkg,
                core_import=imp,
            ),
            file=FakeNamespace(extension_schema=schema_file),
            executable=FakeNamespace(generator="FAKE_GEN_EXE"),
            actions=actions,
        )
        default_info, group_info = rule_obj.implementation(ctx)
        assert [f.basename for f in default_info.files] == names
        assert set(group_info.fields.keys()) == (
            {"headers", "sources"} if lang == "cpp" else {"sources"}
        )
        run_call = actions.runs[0]
        assert run_call["inputs"] == [schema_file]
        out_dir = os.path.join(work_dir, f"ext_{lang}", "my/pkg", f"ext_{lang}")
        want = (
            ["--language", lang, "--output-dir", out_dir, "--extension-schema", schema_file.path]
            + (["--package", pkg] if pkg else [])
            + (["--core-import", imp] if imp else [])
        )
        assert run_call["arguments"][0].values == want


def main():
    if len(sys.argv) >= 3 and sys.argv[1] == "--extension-outputs":
        defs = _load_bzl(os.path.join(sys.argv[2], "bazel", "defs.bzl"), load_table={})
        prefixes = sys.argv[3:] or ["LGDisplay", "ACMEFoo", "XRKit"]
        for prefix in prefixes:
            for lang, names in collect_extension_outputs(defs, prefix).items():
                print(f"EXT_OUTPUTS:{prefix}:{lang}=" + ",".join(names))
        return
    if len(sys.argv) != 5:
        raise SystemExit(
            f"Usage: {sys.argv[0]} <project_dir> <java_bin> <classpath> <work_dir>\n"
            f"       {sys.argv[0]} --extension-outputs <project_dir> [prefix ...]"
        )
    project_dir, java_bin, classpath, work_dir = sys.argv[1:5]
    check_syntax(project_dir)
    defs = test_defs_and_real_cli_execution(project_dir, java_bin, classpath, work_dir)
    test_extension_codegen(defs, work_dir)
    test_language_macros(project_dir, defs)
    test_build_bazel_in_root_and_subpackage_modes(project_dir, defs)
    test_examples_workspace(project_dir, defs)
    print("STARLARK_HARNESS_OK")


if __name__ == "__main__":
    main()
