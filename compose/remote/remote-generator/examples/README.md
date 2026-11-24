# Remote Compose Generator Bazel Examples

This standalone Bazel workspace demonstrates using the
`androidx_remote_compose_generator` macros across all supported target languages
by passing each workspace's own language rules into the macros.

## Running the Examples

From this directory (`compose/remote/remote-generator/examples`):

```bash
# C++17 (full read/write library + reader-only widgets profile library + test)
bazel test //cpp:all

# Python 3 (generated module + unittest round-trip test)
bazel test //python:all

# Rust (full crate + reader-only widgets profile crate + cargo-free rust_test)
bazel test //rust:all

# TypeScript (generated bindings + consumer ts_project type-check/compile)
bazel build //typescript:all

# Swift (requires a Swift toolchain, e.g. macOS or Linux with Swift installed)
bazel test //swift:all
```
