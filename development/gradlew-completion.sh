#!/usr/bin/env bash
#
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
#
# Bash and Zsh tab completion for AndroidX's ./gradlew script (b/554104890).
#
# Usage:
#   Linux (Bash) - add to ~/.bashrc:
#     source /path/to/frameworks/support/development/gradlew-completion.sh
#
#   macOS (Bash) - add to ~/.bash_profile:
#     source /path/to/frameworks/support/development/gradlew-completion.sh
#
#   Linux / macOS (Zsh) - add to ~/.zshrc (after compinit / oh-my-zsh):
#     source /path/to/frameworks/support/development/gradlew-completion.sh
#
#   To also enable completion for an alias (e.g. `gw`):
#     Bash: complete -o nospace -F _androidx_gradlew_complete gw
#     Zsh:  compdef _androidx_gradlew_zsh_complete gw
#

# ==============================================================================
# Task registries
#
# To add a new task:
#   - Root task (valid as `./gradlew :<task>` and `./gradlew <task>`):
#       Add to _ANDROIDX_GRADLEW_ROOT_TASKS.
#   - Base task (valid unqualified as `./gradlew <task>`):
#       Add to _ANDROIDX_GRADLEW_BASE_TASKS.
#   - Project task (valid as `./gradlew :<project>:<task>`):
#       Add to the appropriate capability block in
#       _androidx_gradlew_tasks_for_capability (and, if needed, detect a new
#       capability tag in _androidx_gradlew_detect_project_capabilities).
# ==============================================================================

# Tasks registered on the root AndroidX project (`:`). Suggested both when
# typing `./gradlew :` (alongside top-level projects) and `./gradlew ` (no colon).
_ANDROIDX_GRADLEW_ROOT_TASKS=(
  "aswb"
  "bOS"
  "buildOnServer"
  "createAllArchives"
  "createArchive"
  "createProject"
  "dependencies"
  "help"
  "projects"
  "studio"
  "tasks"
)

# Additional unqualified tasks suggested when typing `./gradlew ` (no leading
# colon), in addition to _ANDROIDX_GRADLEW_ROOT_TASKS. These run across
# subprojects rather than on the root project itself.
_ANDROIDX_GRADLEW_BASE_TASKS=(
  "assemble"
  "build"
  "check"
  "checkApi"
  "clean"
  "connectedAndroidTest"
  "connectedCheck"
  "docs"
  "generateApi"
  "javaFormat"
  "ktCheck"
  "ktFormat"
  "lint"
  "publish"
  "publishToMavenLocal"
  "test"
  "updateApi"
  "updateApiLintBaseline"
  "verifyDependencyVersions"
)

# Emit project-scoped tasks enabled by a given capability tag (one per line).
# Capabilities are detected from a project's build.gradle in
# _androidx_gradlew_detect_project_capabilities.
# Arguments:
#   $1 (capability): Capability tag name (e.g. "android_library", "kmp_android").
_androidx_gradlew_tasks_for_capability() {
  case "$1" in
    gradle_project)
      # Available on any project registered in settings.gradle, including
      # container/grouping projects without a build.gradle (e.g. `:compose:ui`).
      printf '%s\n' \
        help \
        projects \
        tasks
      ;;
    build_project)
      # Requires a build.gradle(.kts) (not available on empty container projects).
      printf '%s\n' \
        clean \
        dependencies
      ;;
    androidx)
      printf '%s\n' \
        bOS \
        buildOnServer \
        javaFormat \
        ktCheck \
        ktFormat
      ;;
    docs)
      printf '%s\n' \
        bOS \
        buildOnServer \
        docs
      ;;
    buildable)
      printf '%s\n' \
        assemble \
        build \
        check \
        lint
      ;;
    android_library)
      # In AndroidX, `com.android.library` disables the debug build type and
      # runs tests against the release build type (`testBuildType = "release"`).
      printf '%s\n' \
        assembleAndroidTest \
        assembleRelease \
        bundleReleaseAar \
        compileReleaseAndroidTestSources \
        compileReleaseSources \
        connectedAndroidTest \
        connectedCheck \
        connectedReleaseAndroidTest \
        ftlmediumphoneapi35releaseAndroidTest \
        ftlmediumphoneapi37releaseAndroidTest \
        lintRelease \
        runErrorProneRelease \
        test \
        testReleaseUnitTest
      ;;
    android_app)
      printf '%s\n' \
        assembleAndroidTest \
        assembleDebug \
        assembleRelease \
        compileDebugAndroidTestSources \
        compileReleaseSources \
        connectedAndroidTest \
        connectedCheck \
        connectedDebugAndroidTest \
        ftlmediumphoneapi37debugAndroidTest \
        installDebug \
        installDebugAndroidTest \
        lintDebug \
        lintRelease \
        runErrorProneRelease \
        test \
        testDebugUnitTest
      ;;
    android_test)
      printf '%s\n' \
        assembleDebug \
        assembleRelease \
        compileReleaseSources \
        connectedAndroidTest \
        connectedCheck \
        connectedDebugAndroidTest \
        connectedReleaseAndroidTest \
        installDebug \
        lintDebug \
        lintRelease \
        runErrorProneRelease
      ;;
    jvm)
      printf '%s\n' \
        jar \
        lintJvm \
        runErrorProne \
        test \
        testClasses
      ;;
    kotlin_jvm)
      printf '%s\n' \
        compileKotlin
      ;;
    kmp)
      printf '%s\n' \
        compileCommonMainKotlinMetadata
      ;;
    kmp_android)
      printf '%s\n' \
        compileAndroidDeviceTestSources \
        compileAndroidHostTestSources \
        connectedAndroidDeviceTest \
        connectedCheck \
        ftlmediumphoneapi35androidDeviceTest \
        installAndroidDeviceTest \
        lintAndroidMain \
        testAndroidHostTest
      ;;
    kmp_jvm)
      printf '%s\n' \
        jvmTest \
        lintJvm
      ;;
    kmp_jvm_errorprone)
      printf '%s\n' \
        runErrorProne
      ;;
    kmp_desktop)
      printf '%s\n' \
        desktopTest
      ;;
    kmp_linux_x64)
      printf '%s\n' \
        compileKotlinLinuxX64 \
        compileTestKotlinLinuxX64
      ;;
    kmp_linux_arm64)
      printf '%s\n' \
        compileKotlinLinuxArm64
      ;;
    kmp_linux_x64_stubs)
      printf '%s\n' \
        compileKotlinLinuxx64Stubs \
        compileTestKotlinLinuxx64Stubs
      ;;
    kmp_mingw_x64)
      printf '%s\n' \
        compileKotlinMingwX64
      ;;
    kmp_ios_arm64)
      printf '%s\n' \
        compileKotlinIosArm64
      ;;
    kmp_macos_arm64)
      printf '%s\n' \
        compileKotlinMacosArm64
      ;;
    api_tasks)
      printf '%s\n' \
        checkApi \
        generateApi \
        updateApi \
        updateApiLintBaseline
      ;;
    android_resource_api)
      printf '%s\n' \
        checkResourceApi
      ;;
    kmp_native_abi)
      printf '%s\n' \
        checkAbiNative \
        checkAbiRelease \
        updateAbiNative
      ;;
    publishable)
      printf '%s\n' \
        publish \
        publishToMavenLocal
      ;;
    publishable_non_samples)
      printf '%s\n' \
        verifyDependencyVersions
      ;;
    maven_pom)
      printf '%s\n' \
        generatePomFileForMavenPublication
      ;;
  esac
}

# Walk upward from $PWD to locate the enclosing AndroidX settings.gradle.
# Only activates inside an AndroidX frameworks/support/ checkout whose nearest
# enclosing settings.gradle declares `includeProject(`. Stopping at the first
# settings.gradle(.kts) prevents matching the parent AndroidX root when inside
# a nested standalone Gradle build such as playground-projects/* or buildSrc/.
# Prints the path to settings.gradle on stdout and returns 0, or returns 1 if
# $PWD is not inside an AndroidX frameworks/support/ checkout.
_androidx_gradlew_find_settings() {
  local current_dir="$PWD"
  while [[ "$current_dir" == */frameworks/support ||
           "$current_dir" == */frameworks/support/* ]]; do
    if [[ -f "$current_dir/settings.gradle" ||
          -f "$current_dir/settings.gradle.kts" ]]; then
      if [[ -f "$current_dir/settings.gradle" ]] &&
         command grep -Fq 'includeProject(' "$current_dir/settings.gradle" 2>/dev/null; then
        printf '%s\n' "$current_dir/settings.gradle"
        return 0
      fi
      return 1
    fi
    local parent_dir="${current_dir%/*}"
    if [[ -z "$parent_dir" || "$parent_dir" == "$current_dir" ]]; then
      break
    fi
    current_dir="$parent_dir"
  done
  return 1
}

# Readline (Bash's line editor) splits words on characters in the built-in
# COMP_WORDBREAKS variable (which includes ':' and '=' by default). Because
# Readline only replaces the text *after* the last word-break character when
# applying completions, strip everything up through the rightmost word-break
# character in `cur` from every COMPREPLY element without mutating global
# COMP_WORDBREAKS.
#
# For example, if the user typed `:core:co` or `--tests=foo`, stripping `:core:`
# or `--tests=` prevents Readline from duplicating the prefix.
#
# Arguments:
#   $1 (cur): The full token before the cursor (e.g. ":core:co" or "--tests=a").
# Mutates:
#   COMPREPLY: Bash's built-in output array of completion candidates.
_androidx_gradlew_ltrim_wordbreak_completions() {
  local cur="$1"
  local wordbreaks="${COMP_WORDBREAKS:-}"
  if [[ -z "$cur" || -z "$wordbreaks" ]]; then
    return 0
  fi

  local prefix=""
  local idx=$(( ${#cur} - 1 ))
  while [[ "$idx" -ge 0 ]]; do
    local cur_char="${cur:$idx:1}"
    if [[ "$wordbreaks" == *"$cur_char"* ]]; then
      prefix="${cur:0:$((idx + 1))}"
      break
    fi
    idx=$((idx - 1))
  done

  if [[ -n "$prefix" ]]; then
    local reply_idx=${#COMPREPLY[@]}
    while [[ $((--reply_idx)) -ge 0 ]]; do
      COMPREPLY[$reply_idx]="${COMPREPLY[$reply_idx]#"$prefix"}"
    done
  fi
}

# Complete AndroidX Gradle project paths segment-by-segment from settings.gradle.
# Arguments:
#   $1 (cur): The current argument token being typed (e.g. "", ":co", ":core:co",
#             or "core:co" without a leading colon).
#   $2 (settings_file): Path to AndroidX's settings.gradle.
# Appends matching candidates to Bash's built-in COMPREPLY array.
_androidx_gradlew_complete_projects() {
  local cur="$1"
  local settings_file="$2"

  # Reject inputs with characters that cannot appear in Gradle project paths
  # (`=~` performs regex matching).
  if [[ -n "$cur" && ! "$cur" =~ ^[A-Za-z0-9_.:-]+$ ]]; then
    return 0
  fi

  # Gradle accepts project paths with or without a leading ':' (e.g. both
  # `:core:core` and `core:core`). Normalize to a leading ':' while searching
  # settings.gradle, and remember whether to strip it back off in the output.
  local strip_leading_colon=0
  local search_prefix=""
  if [[ -z "$cur" ]]; then
    search_prefix=":"
  elif [[ "$cur" == :* ]]; then
    search_prefix="$cur"
  else
    strip_leading_colon=1
    search_prefix=":$cur"
  fi

  # `base` is the path up to and including the last ':' in `search_prefix`
  # (e.g. ":core:" when `search_prefix` is ":core:co", or ":" when ":co").
  local after_colon="${search_prefix##*:}"
  local base="${search_prefix%"$after_colon"}"

  # Read each sorted completion line from the subshell into COMPREPLY.
  # - `IFS= read -r` preserves exact characters without trimming or backslash escaping.
  # - `< <(...)` is Bash process substitution: runs the pipeline in a subshell
  #   and feeds its stdout to the `while` loop without creating a subshell for the
  #   loop itself (so edits to COMPREPLY persist in the caller).
  local candidate
  while IFS= read -r candidate; do
    COMPREPLY+=("$candidate")
  done < <(
    # Pass parameters to awk via environment variables (ENVIRON[...]) rather
    # than `-v` so backslashes or special characters are never interpreted.
    # Export inside this subshell rather than prefixing `command awk` because
    # macOS Bash 3.2 drops inline assignments before the `command` builtin.
    export GRADLEC_PREFIX="$search_prefix"
    export GRADLEC_BASE="$base"
    export GRADLEC_STRIP="$strip_leading_colon"
    command awk '
      # Pattern block: runs on every line of settings.gradle declaring an
      # includeProject(":path:to:project", ...) entry.
      /^[ \t]*includeProject\([ \t]*"/ {
        line = $0
        # Strip everything up through the opening quote, then slice up to the closing quote.
        sub(/^[ \t]*includeProject\([ \t]*"/, "", line)
        q = index(line, "\"")
        if (q == 0) next
        proj = substr(line, 1, q - 1)
        if (substr(proj, 1, 1) != ":") next
        projects[proj] = 1
      }
      # END block: runs once after all lines of settings.gradle are collected.
      END {
        prefix = ENVIRON["GRADLEC_PREFIX"]
        base = ENVIRON["GRADLEC_BASE"]
        # `+ 0` coerces the string "0"/"1" from ENVIRON into a numeric boolean.
        strip_colon = ENVIRON["GRADLEC_STRIP"] + 0
        plen = length(prefix)
        blen = length(base)

        for (proj in projects) {
          # Skip projects that do not start with what the user has typed so far.
          if (substr(proj, 1, plen) != prefix) continue

          # Take the portion after `base` (everything after the last typed `:`).
          rest = substr(proj, blen + 1)
          if (rest == "") continue

          # Find the next `:` to emit only one segment at a time.
          cpos = index(rest, ":")
          if (cpos == 0) {
            # No more colons: this is a leaf segment (an actual Gradle project).
            cand = proj
          } else {
            # There are deeper segments. Check if this intermediate prefix is
            # itself a registered project (e.g. `:core:core` alongside
            # `:core:core:integration-tests:testapp`):
            # - If yes, emit `:core:core` without a trailing `:` so the user can
            #   either finish the argument or type `:` for subprojects/tasks.
            # - If no (pure group like `:compose:`), emit with a trailing `:`.
            seg_proj = base substr(rest, 1, cpos - 1)
            if (seg_proj in projects) {
              cand = seg_proj
            } else {
              cand = seg_proj ":"
            }
          }

          # Deduplicate candidates across projects sharing the same group prefix.
          if (!(cand in seen)) {
            seen[cand] = 1
            if (strip_colon) {
              sub(/^:/, "", cand)
            }
            print cand
          }
        }
      }
    # LC_ALL=C ensures deterministic byte-order sorting regardless of user locale.
    ' "$settings_file" | { export LC_ALL=C; command sort; }
  )
}

# Verify that a normalized Gradle project path (e.g. ":core:core" or
# ":compose:material3:material3:material3-samples") is a complete project
# registered via `includeProject(...)` in settings.gradle, and resolve its
# build.gradle (or build.gradle.kts) path.
#
# Handles default paths derived from the project invocation as well as custom
# string paths and `new File(<rootVar>, "...")` entries in settings.gradle.
#
# Arguments:
#   $1 (project_path): Normalized Gradle project path starting with ':'.
#   $2 (settings_file): Path to AndroidX's settings.gradle.
# Prints:
#   Absolute path to the project's build.gradle(.kts) if present, or empty string
#   if the project is registered without a build file.
# Returns:
#   0 if project_path is a registered project in settings.gradle; 1 otherwise.
_androidx_gradlew_resolve_project_build_file() {
  local project_path="$1"
  local settings_file="$2"
  local root_dir="${settings_file%/settings.gradle}"

  local rel_dir
  rel_dir="$(
    export GRADLEC_PROJ="$project_path"
    command awk '
      # Track helper root directory variables such as:
      #   File samplesRoot = new File(rootDir, "samples")
      #   File externalRoot = new File(rootDir, "../../external")
      /^[ \t]*(File|def)[ \t]+[A-Za-z0-9_]+[ \t]*=[ \t]*new[ \t]+File\([ \t]*rootDir[ \t]*,[ \t]*"/ {
        line = $0
        sub(/^[ \t]*(File|def)[ \t]+/, "", line)
        var_name = line
        sub(/[ \t]*=.*/, "", var_name)
        sub(/^[^"]*"/, "", line)
        q = index(line, "\"")
        if (q > 0) {
          roots[var_name] = substr(line, 1, q - 1)
        }
        next
      }

      /^[ \t]*includeProject\([ \t]*"/ {
        line = $0
        sub(/^[ \t]*includeProject\([ \t]*"/, "", line)
        q = index(line, "\"")
        if (q == 0) next
        proj = substr(line, 1, q - 1)
        if (proj != ENVIRON["GRADLEC_PROJ"]) next

        found = 1
        rest = substr(line, q + 1)

        # Custom string path: includeProject(":a:b", "custom/dir", ...)
        if (rest ~ /^[ \t]*,[ \t]*"/) {
          sub(/^[ \t]*,[ \t]*"/, "", rest)
          q2 = index(rest, "\"")
          if (q2 > 0) {
            print substr(rest, 1, q2 - 1)
            exit 0
          }
        }

        # Custom File path: includeProject(":a", new File(samplesRoot, "Dir"), ...)
        if (rest ~ /^[ \t]*,[ \t]*new[ \t]+File\([ \t]*[A-Za-z0-9_]+[ \t]*,[ \t]*"/) {
          sub(/^[ \t]*,[ \t]*new[ \t]+File\([ \t]*/, "", rest)
          var_name = rest
          sub(/[ \t]*,.*/, "", var_name)
          sub(/^[^"]*"/, "", rest)
          q2 = index(rest, "\"")
          if (q2 > 0) {
            sub_dir = substr(rest, 1, q2 - 1)
            if (var_name == "rootDir") {
              print sub_dir
            } else if (var_name in roots) {
              print roots[var_name] "/" sub_dir
            }
            exit 0
          }
        }

        # Default path derived from project invocation (":a:b" -> "a/b").
        default_dir = substr(proj, 2)
        gsub(/:/, "/", default_dir)
        print default_dir
        exit 0
      }

      END {
        if (!found) exit 1
      }
    ' "$settings_file"
  )" || return 1

  if [[ -n "$rel_dir" ]]; then
    if [[ -f "$root_dir/$rel_dir/build.gradle" ]]; then
      printf '%s\n' "$root_dir/$rel_dir/build.gradle"
    elif [[ -f "$root_dir/$rel_dir/build.gradle.kts" ]]; then
      printf '%s\n' "$root_dir/$rel_dir/build.gradle.kts"
    fi
  fi
  return 0
}

# Inspect a project's build.gradle (or build.gradle.kts) and print capability
# tags (one per line) describing which task groups apply to that project.
#
# Arguments:
#   $1 (build_file): Path to build.gradle(.kts), or empty string.
_androidx_gradlew_detect_project_capabilities() {
  local build_file="$1"

  if [[ -z "$build_file" || ! -f "$build_file" ]]; then
    # Registered container project with no build.gradle (e.g. `:compose:ui`):
    # only built-in Gradle project inspection tasks apply.
    printf '%s\n' "gradle_project"
    return 0
  fi

  command awk '
    BEGIN {
      in_block_comment = 0
      in_triple_quote = ""
      brace_depth = 0
      kmp_depth = -1
      bcv_disabled = 0
      is_samples = 0
    }
    {
      raw = $0

      # Strip /* ... */ block comments and // line comments while skipping
      # string literals so /* or // inside quotes (e.g. "jni/**") or after //
      # do not trigger block comment mode.
      if (!in_block_comment && in_triple_quote == "" &&
          index(raw, "/*") == 0 && index(raw, "//") == 0 &&
          index(raw, "\"\"\"") == 0 && index(raw, "\047\047\047") == 0) {
        line = raw
      } else {
        line = ""
        in_quote = ""
        n = length(raw)
        i = 1
        while (i <= n) {
          if (in_block_comment) {
            if (substr(raw, i, 2) == "*/") {
              in_block_comment = 0
              i += 2
            } else {
              i++
            }
            continue
          }
          if (in_triple_quote != "") {
            if (substr(raw, i, 3) == in_triple_quote) {
              line = line in_triple_quote
              in_triple_quote = ""
              i += 3
            } else {
              line = line substr(raw, i, 1)
              i++
            }
            continue
          }
          ch = substr(raw, i, 1)
          if (in_quote != "") {
            if (ch == "\\" && i < n) {
              line = line substr(raw, i, 2)
              i += 2
            } else {
              line = line ch
              if (ch == in_quote) {
                in_quote = ""
              }
              i++
            }
            continue
          }
          two = substr(raw, i, 2)
          if (two == "//") {
            break
          }
          if (two == "/*") {
            in_block_comment = 1
            line = line " "
            i += 2
            continue
          }
          if (ch == "\"" || ch == "\047") {
            three = substr(raw, i, 3)
            if (three == "\"\"\"" || three == "\047\047\047") {
              in_triple_quote = three
              line = line three
              i += 3
            } else {
              in_quote = ch
              line = line ch
              i++
            }
            continue
          }
          line = line ch
          i++
        }
      }

      if (line ~ /^[ \t]*$/) next

      # Detect applied plugins on plugin declaration lines (`id(...)`, `id "..."`,
      # `apply plugin: ...`, `apply(plugin = ...)`).
      if (line ~ /(id[ \t]*(\(|["\047])|plugin[ \t]*[:=])/) {
        if (line ~ /["\047]AndroidXPlugin["\047]/ ||
            line ~ /plugin[ \t]*:[ \t]*AndroidXPlugin([^A-Za-z0-9_]|$)/) {
          caps["androidx"] = 1
        }
        if (line ~ /["\047]AndroidXDocsPlugin["\047]/ ||
            line ~ /plugin[ \t]*:[ \t]*AndroidXDocsPlugin([^A-Za-z0-9_]|$)/) {
          caps["docs"] = 1
        }
        if (line ~ /["\047]com\.android\.library["\047]/) {
          caps["android_library"] = 1
        }
        if (line ~ /["\047]com\.android\.application["\047]/) {
          caps["android_app"] = 1
        }
        if (line ~ /["\047]com\.android\.test["\047]/) {
          caps["android_test"] = 1
        }
        if (line ~ /["\047]com\.android\.kotlin\.multiplatform\.library["\047]/) {
          caps["kmp"] = 1
          caps["kmp_android"] = 1
        }
        if (line ~ /["\047](org\.jetbrains\.kotlin\.multiplatform|kotlin-multiplatform)["\047]/) {
          caps["kmp"] = 1
        }
        if (line ~ /["\047](java|java-library)["\047]/) {
          caps["jvm"] = 1
        }
        if (line ~ /["\047](kotlin|org\.jetbrains\.kotlin\.jvm)["\047]/) {
          caps["kotlin_jvm"] = 1
        }
        if (line ~ /["\047]java-gradle-plugin["\047]/) {
          caps["java_gradle_plugin"] = 1
        }
      }

      # Detect `androidx { type = SoftwareType.<TYPE> }` for API & publishing tasks.
      if (line ~ /type[ \t]*(\.set\(|=[ \t]*)SoftwareType\.[A-Z0-9_]+/ &&
          match(line, /SoftwareType\.[A-Z0-9_]+/)) {
        st = substr(line, RSTART + 13, RLENGTH - 13)
        if (st == "PUBLISHED_LIBRARY" ||
            st == "PUBLISHED_LIBRARY_ONLY_USED_BY_KOTLIN_CONSUMERS" ||
            st == "PUBLISHED_TEST_LIBRARY" ||
            st == "PUBLISHED_KOTLIN_ONLY_TEST_LIBRARY" ||
            st == "SNAPSHOT_ONLY_TEST_LIBRARY_WITH_API_TASKS" ||
            st == "SNAPSHOT_ONLY_LIBRARY_WITH_API_TASKS" ||
            st == "STUBS" ||
            st == "INTERNAL_LIBRARY_WITH_API_TASKS") {
          caps["api_tasks"] = 1
        }
        if (st == "PUBLISHED_LIBRARY" ||
            st == "PUBLISHED_PROTO_LIBRARY" ||
            st == "PUBLISHED_LIBRARY_ONLY_USED_BY_KOTLIN_CONSUMERS" ||
            st == "PUBLISHED_TEST_LIBRARY" ||
            st == "PUBLISHED_KOTLIN_ONLY_TEST_LIBRARY" ||
            st == "SNAPSHOT_ONLY_LIBRARY" ||
            st == "SNAPSHOT_ONLY_LIBRARY_WITH_API_TASKS" ||
            st == "SNAPSHOT_ONLY_LIBRARY_ONLY_USED_BY_KOTLIN_CONSUMERS" ||
            st == "SNAPSHOT_ONLY_TEST_LIBRARY_WITH_API_TASKS" ||
            st == "SAMPLES" ||
            st == "STUBS" ||
            st == "ANNOTATION_PROCESSOR" ||
            st == "ANNOTATION_PROCESSOR_UTILS" ||
            st == "GRADLE_PLUGIN" ||
            st == "OTHER_CODE_PROCESSOR" ||
            st == "STANDALONE_PUBLISHED_LINT") {
          caps["publishable"] = 1
        }
        if (st == "SAMPLES") {
          is_samples = 1
        }
      }

      # Track brace depth (ignoring braces inside quoted strings) so we only
      # inspect direct target declarations inside `androidXMultiplatform { ... }`
      # and avoid false matches inside nested `sourceSets { ... }` blocks.
      brace_line = line
      gsub(/"[^"]*"/, "", brace_line)
      gsub(/\047[^\047]*\047/, "", brace_line)
      tmp_o = brace_line
      opens = gsub(/\{/, "{", tmp_o)
      tmp_c = brace_line
      closes = gsub(/\}/, "}", tmp_c)

      just_entered_kmp = 0
      if (kmp_depth == -1 && line ~ /(^|[^A-Za-z0-9_])androidXMultiplatform[ \t]*\{/) {
        caps["kmp"] = 1
        kmp_depth = brace_depth + 1
        just_entered_kmp = 1
      }

      if (kmp_depth != -1 && (brace_depth == kmp_depth || just_entered_kmp)) {
        if (line ~ /(^|[^A-Za-z0-9_.])androidLibrary[ \t]*(\(|\{)/) {
          caps["kmp_android"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])jvm[ \t]*(\(|\{)/) {
          caps["kmp_jvm"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])desktop[ \t]*(\(|\{)/) {
          caps["kmp_desktop"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])linux[ \t]*(\(|\{)/) {
          caps["kmp_linux_x64"] = 1
          caps["kmp_linux_arm64"] = 1
          caps["kmp_native"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])linuxX64[ \t]*(\(|\{)/) {
          caps["kmp_linux_x64"] = 1
          caps["kmp_native"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])linuxArm64[ \t]*(\(|\{)/) {
          caps["kmp_linux_arm64"] = 1
          caps["kmp_native"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])linuxX64Stubs[ \t]*(\(|\{)/) {
          caps["kmp_linux_x64_stubs"] = 1
          caps["kmp_native"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])mingwX64[ \t]*(\(|\{)/) {
          caps["kmp_mingw_x64"] = 1
          caps["kmp_native"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])ios[ \t]*(\(|\{)/ ||
            line ~ /(^|[^A-Za-z0-9_.])iosArm64[ \t]*(\(|\{)/) {
          caps["kmp_ios_arm64"] = 1
          caps["kmp_native"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])mac[ \t]*(\(|\{)/ ||
            line ~ /(^|[^A-Za-z0-9_.])macosArm64[ \t]*(\(|\{)/) {
          caps["kmp_macos_arm64"] = 1
          caps["kmp_native"] = 1
        }
        if (line ~ /(^|[^A-Za-z0-9_.])(iosSimulatorArm64|watchos|watchosArm64|watchosDeviceArm64|watchosSimulatorArm64|tvos|tvosArm64|tvosSimulatorArm64)[ \t]*(\(|\{)/) {
          caps["kmp_native"] = 1
        }
        if (line ~ /enableBinaryCompatibilityValidator[ \t]*=[ \t]*false/) {
          bcv_disabled = 1
        }
      }

      brace_depth = brace_depth + opens - closes
      if (brace_depth < 0) brace_depth = 0
      if (kmp_depth != -1 && brace_depth < kmp_depth) {
        kmp_depth = -1
      }
    }
    END {
      caps["gradle_project"] = 1
      caps["build_project"] = 1
      if ("docs" in caps) {
        # Docs projects (`:docs-tip-of-tree`, `:docs-public`) disable standard
        # KMP/Android tasks in AndroidXDocsImplPlugin.
        delete caps["kmp"]
        delete caps["kmp_android"]
      } else {
        if (("kotlin_jvm" in caps) || ("java_gradle_plugin" in caps)) {
          caps["jvm"] = 1
        }
        if ("kmp" in caps) {
          # KMP projects do not register standalone non-KMP JVM/Kotlin tasks.
          delete caps["jvm"]
          delete caps["kotlin_jvm"]
        }
        if (("android_library" in caps) || ("android_app" in caps) || ("android_test" in caps) || ("jvm" in caps) || ("kmp" in caps)) {
          caps["buildable"] = 1
        }
        if (("kmp_jvm" in caps) && !("kmp_android" in caps)) {
          caps["kmp_jvm_errorprone"] = 1
        }
        if (("api_tasks" in caps) && (("android_library" in caps) || ("kmp_android" in caps))) {
          caps["android_resource_api"] = 1
        }
        if (("kmp" in caps) && ("kmp_native" in caps) && ("api_tasks" in caps) && !bcv_disabled) {
          caps["kmp_native_abi"] = 1
        }
        if (("publishable" in caps) && !is_samples) {
          caps["publishable_non_samples"] = 1
        }
        if (("publishable" in caps) && !("kmp" in caps) && !("java_gradle_plugin" in caps) && !("android_app" in caps)) {
          caps["maven_pom"] = 1
        }
      }
      for (cap in caps) {
        if (caps[cap]) {
          print cap
        }
      }
    }
  ' "$build_file"
}

# Complete AndroidX Gradle tasks depending on cursor context:
#   1. No colon yet (`./gradlew ` or `./gradlew st`): base tasks + root tasks.
#   2. Single leading colon (`./gradlew :` or `./gradlew :st`): root tasks (`:<task>`).
#   3. `<project>:<task_prefix>` where `<project>` is a complete project in
#      settings.gradle: project tasks matching the project's build.gradle.
#
# Arguments:
#   $1 (cur): The current argument token being typed.
#   $2 (settings_file): Path to AndroidX's settings.gradle.
# Appends matching candidates to Bash's built-in COMPREPLY array.
_androidx_gradlew_complete_tasks() {
  local cur="$1"
  local settings_file="$2"

  if [[ -n "$cur" && ! "$cur" =~ ^[A-Za-z0-9_.:-]+$ ]]; then
    return 0
  fi

  local task

  # Case 1: No colon yet — suggest base tasks (including root tasks) with no
  # leading colon.
  if [[ "$cur" != *:* ]]; then
    while IFS= read -r task; do
      if [[ "$task" == "$cur"* ]]; then
        COMPREPLY+=("$task")
      fi
    done < <(
      printf '%s\n' "${_ANDROIDX_GRADLEW_ROOT_TASKS[@]}" "${_ANDROIDX_GRADLEW_BASE_TASKS[@]}" |
        { export LC_ALL=C; command sort -u; }
    )
    return 0
  fi

  # Case 2: Leading colon with no second colon (e.g. `:` or `:bO`) — suggest
  # root project tasks prefixed with `:`.
  if [[ "$cur" == :* && "${cur#:}" != *:* ]]; then
    local root_prefix="${cur#:}"
    while IFS= read -r task; do
      if [[ "$task" == "$root_prefix"* ]]; then
        COMPREPLY+=(":$task")
      fi
    done < <(
      printf '%s\n' "${_ANDROIDX_GRADLEW_ROOT_TASKS[@]}" | { export LC_ALL=C; command sort -u; }
    )
    return 0
  fi

  # Case 3: `<project>:<task_prefix>` — only suggest tasks if `<project>` is a
  # complete registered project in settings.gradle.
  local task_prefix="${cur##*:}"
  local raw_project="${cur%:"$task_prefix"}"
  local lookup_project="$raw_project"
  if [[ "$lookup_project" != :* ]]; then
    lookup_project=":$lookup_project"
  fi

  local build_file=""
  if ! build_file="$(_androidx_gradlew_resolve_project_build_file "$lookup_project" "$settings_file")"; then
    return 0
  fi

  local cap
  while IFS= read -r task; do
    if [[ "$task" == "$task_prefix"* ]]; then
      COMPREPLY+=("${raw_project}:${task}")
    fi
  done < <(
    while IFS= read -r cap; do
      _androidx_gradlew_tasks_for_capability "$cap"
    done < <(_androidx_gradlew_detect_project_capabilities "$build_file") |
      { export LC_ALL=C; command sort -u; }
  )
}

# Complete common AndroidX gradlew and Gradle CLI flags when typing `-...`.
# Arguments:
#   $1 (cur): The current flag prefix being typed (e.g. "--st" or "-Pandroidx.").
# Appends matching flags to Bash's built-in COMPREPLY array.
_androidx_gradlew_complete_flags() {
  local cur="$1"
  local -a flags
  flags=(
    "--ci"
    "--no-ci"
    "--strict"
    "--clean"
    "--continue"
    "--offline"
    "--refresh-dependencies"
    "--rerun"
    "--rerun-tasks"
    "--no-daemon"
    "--stop"
    "--scan"
    "--dry-run"
    "--info"
    "--debug"
    "--stacktrace"
    "--quiet"
    "--warn"
    "--build-cache"
    "--no-build-cache"
    "--configuration-cache"
    "--no-configuration-cache"
    "--watch-fs"
    "--no-watch-fs"
    "--parallel"
    "--no-parallel"
    "--max-workers="
    "--dependency-verification="
    "--warning-mode="
    "--tests"
    "--help"
    "--version"
    "-Pandroidx.enableAffectedModuleDetection"
    "-Pandroidx.summarizeStderr"
    "-Pandroidx.validateNoUnrecognizedMessages"
    "-Pandroidx.verifyUpToDate"
    "-Pandroidx.useMaxDepVersions"
    "-Pandroidx.displayTestOutput="
    "-Pandroid.testInstrumentationRunnerArguments."
  )

  # if the current flag being typed in already has an `=`, we don't want to have further
  # suggestions, as the current flag is done. If we don't have this conditional, if the user types
  # `--max-workers=` (for example) and presses tab, then `--max-workers=` will appear again
  # immediately after.
  if [[ "$cur" == *=* ]]; then
    return 0
  fi

  local flag
  for flag in "${flags[@]}"; do
    # `== "$cur"*` performs glob prefix matching inside `[[ ... ]]`.
    if [[ "$flag" == "$cur"* ]]; then
      COMPREPLY+=("$flag")
    fi
  done
}

# Resolve target subproject directories from explicit :project:task arguments
# on the command line (honoring custom directory mappings in settings.gradle),
# falling back to the enclosing subproject of $PWD.
# Arguments:
#   $1 (before_cur): Portion of the command line before `cur`.
#   $2 (settings_file): Path to AndroidX's settings.gradle.
# Prints one existing subproject directory path per line.
_androidx_gradlew_resolve_project_dirs() {
  local before_cur="$1"
  local settings_file="$2"
  local build_root="${settings_file%/*}"
  local found_any=0
  local proj_dir

  while IFS= read -r proj_dir; do
    if [[ -n "$proj_dir" && -d "$proj_dir" ]]; then
      printf '%s\n' "$proj_dir"
      found_any=1
    fi
  done < <(
    export GRADLEC_BEFORE_CUR="$before_cur"
    export GRADLEC_BUILD_ROOT="$build_root"
    command awk '
      /^[ \t]*includeProject\([ \t]*"/ {
        line = $0
        sub(/^[ \t]*includeProject\([ \t]*"/, "", line)
        q1 = index(line, "\"")
        if (q1 == 0) next
        proj = substr(line, 1, q1 - 1)
        if (substr(proj, 1, 1) != ":") next
        rest = substr(line, q1 + 1)
        if (rest ~ /^[ \t]*,[ \t]*"/) {
          sub(/^[ \t]*,[ \t]*"/, "", rest)
          q2 = index(rest, "\"")
          if (q2 > 1) {
            proj_dirs[proj] = substr(rest, 1, q2 - 1)
            next
          }
        }
        rel_dir = substr(proj, 2)
        gsub(/:/, "/", rel_dir)
        proj_dirs[proj] = rel_dir
      }
      END {
        build_root = ENVIRON["GRADLEC_BUILD_ROOT"]
        word_count = split(ENVIRON["GRADLEC_BEFORE_CUR"], words, /[ \t\n]+/)
        for (idx = 1; idx <= word_count; idx++) {
          tok = words[idx]
          if (tok == "" || substr(tok, 1, 1) == "-" || index(tok, "=") > 0) continue
          if (index(tok, ":") == 0) continue
          cand = (substr(tok, 1, 1) == ":") ? tok : ":" tok
          sub(/:$/, "", cand)
          matched_dir = ""
          if (cand in proj_dirs) {
            matched_dir = proj_dirs[cand]
          } else {
            stripped = cand
            sub(/:[^:]+$/, "", stripped)
            if (stripped in proj_dirs) {
              matched_dir = proj_dirs[stripped]
            }
          }
          if (matched_dir != "" && !(matched_dir in emitted)) {
            emitted[matched_dir] = 1
            print build_root "/" matched_dir
          }
        }
      }
    ' "$settings_file"
  )

  if [[ "$found_any" -eq 1 ]]; then
    return 0
  fi

  local current_dir="$PWD"
  while [[ "$current_dir" != "$build_root" && "$current_dir" == "$build_root"/* ]]; do
    if [[ -f "$current_dir/build.gradle" || -f "$current_dir/build.gradle.kts" ]]; then
      printf '%s\n' "$current_dir"
      return 0
    fi
    local parent_dir="${current_dir%/*}"
    if [[ -z "$parent_dir" || "$parent_dir" == "$current_dir" ]]; then
      break
    fi
    current_dir="$parent_dir"
  done
  return 1
}

# Emit java/kotlin (or direct) test source roots for matching source-set dirs.
# Returns 0 if at least one existing source-set directory was matched.
_androidx_gradlew_emit_src_roots() {
  local source_set
  local found=0
  for source_set in "$@"; do
    [[ -d "$source_set" ]] || continue
    local added=0
    if [[ -d "$source_set/java" ]]; then
      printf '%s\n' "$source_set/java"
      added=1
    fi
    if [[ -d "$source_set/kotlin" ]]; then
      printf '%s\n' "$source_set/kotlin"
      added=1
    fi
    if [[ "$added" -eq 0 ]]; then
      printf '%s\n' "$source_set"
    fi
    found=1
  done
  [[ "$found" -eq 1 ]]
}

# Collect unit or instrumented test source roots for the given project dirs.
# Arguments:
#   $1 (test_type): "unit" or "instrumented".
#   $2... (proj_dirs): Subproject directory paths.
# Prints one source root directory path per line.
_androidx_gradlew_collect_test_src_roots() {
  local test_type="$1"
  shift
  local proj_dir
  local found_unit=0

  if [[ "$test_type" == "unit" ]]; then
    for proj_dir in "$@"; do
      [[ -d "$proj_dir/src" ]] || continue
      if _androidx_gradlew_emit_src_roots \
          "$proj_dir"/src/test* "$proj_dir"/src/hostTest* \
          "$proj_dir"/src/androidHostTest* "$proj_dir"/src/jvmTest* \
          "$proj_dir"/src/desktopTest* "$proj_dir"/src/commonTest*; then
        found_unit=1
      fi
    done
  fi

  if [[ "$test_type" == "instrumented" || "$found_unit" -eq 0 ]]; then
    for proj_dir in "$@"; do
      [[ -d "$proj_dir/src" ]] || continue
      _androidx_gradlew_emit_src_roots \
        "$proj_dir"/src/androidTest* "$proj_dir"/src/deviceTest* \
        "$proj_dir"/src/androidDeviceTest* "$proj_dir"/src/androidInstrumentedTest* || true
    done
  fi
}

# Locate a test source file for a class name under the given source roots.
# Pipes `find` through `head -n 1` for BSD/macOS compatibility.
# Arguments:
#   $1 (class_name): Fully-qualified or simple test class name.
#   $2 (allow_simple_search): 1 to fall back to basename `find`, 0 for exact path only.
#   $3... (src_roots): Test source root directories.
_androidx_gradlew_find_test_file() {
  local class_name="$1"
  local allow_simple_search="$2"
  shift 2
  local rel_path="${class_name//.//}"
  local src_root

  for src_root in "$@"; do
    if [[ -f "$src_root/${rel_path}.kt" ]]; then
      printf '%s\n' "$src_root/${rel_path}.kt"
      return 0
    elif [[ -f "$src_root/${rel_path}.java" ]]; then
      printf '%s\n' "$src_root/${rel_path}.java"
      return 0
    fi
  done

  if [[ "$allow_simple_search" -eq 1 ]]; then
    local simple_cls="${class_name##*.}"
    if [[ -n "$simple_cls" ]]; then
      local found_file
      found_file="$(
        command find "$@" -type f \( -name "${simple_cls}.kt" -o -name "${simple_cls}.java" \) \
          2>/dev/null | command head -n 1
      )"
      if [[ -n "$found_file" ]]; then
        printf '%s\n' "$found_file"
        return 0
      fi
    fi
  fi
  return 1
}

# Complete test classes, packages, and methods from subproject source sets.
# Arguments:
#   $1 (item_prefix): Leading prefix to prepend to each completion candidate.
#   $2 (item_cur): Current test package/class/method fragment being typed.
#   $3 (mode): "class" or "package".
#   $4 (test_type): "unit" or "instrumented".
#   $5 (before_cur): Command line before `cur` (used to resolve target projects).
#   $6 (settings_file): Path to AndroidX's settings.gradle.
_androidx_gradlew_complete_test_filter() {
  local item_prefix="$1"
  local item_cur="$2"
  local mode="$3"
  local test_type="$4"
  local before_cur="$5"
  local settings_file="$6"

  local -a proj_dirs
  proj_dirs=()
  local proj_dir
  while IFS= read -r proj_dir; do
    [[ -n "$proj_dir" ]] && proj_dirs+=("$proj_dir")
  done < <(_androidx_gradlew_resolve_project_dirs "$before_cur" "$settings_file")
  [[ "${#proj_dirs[@]}" -eq 0 ]] && return 0

  local -a src_roots
  src_roots=()
  local src_root
  while IFS= read -r src_root; do
    [[ -n "$src_root" ]] && src_roots+=("$src_root")
  done < <(_androidx_gradlew_collect_test_src_roots "$test_type" "${proj_dirs[@]}")
  [[ "${#src_roots[@]}" -eq 0 ]] && return 0

  # Detect method completion after `#` (AndroidJUnitRunner / --tests) or after `.`
  # when the prefix before `.` resolves to a unit test class file.
  local target_cls=""
  local method_cur=""
  local method_sep=""
  local test_file=""
  if [[ "$mode" == "class" ]]; then
    if [[ "$item_cur" == *"#"* ]]; then
      target_cls="${item_cur%%#*}"
      method_cur="${item_cur#*#}"
      method_sep="#"
      test_file="$(_androidx_gradlew_find_test_file "$target_cls" 1 "${src_roots[@]}")" || true
    elif [[ "$test_type" == "unit" && "$item_cur" == *.* ]]; then
      local cand_cls="${item_cur%.*}"
      if test_file="$(_androidx_gradlew_find_test_file "$cand_cls" 0 "${src_roots[@]}")"; then
        target_cls="$cand_cls"
        method_cur="${item_cur##*.}"
        method_sep="."
      fi
    fi
  fi

  if [[ -n "$method_sep" ]]; then
    [[ -n "$test_file" && -f "$test_file" ]] || return 0
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=0
    local method_name
    while IFS= read -r method_name; do
      if [[ -n "$method_name" && "$method_name" == "$method_cur"* ]]; then
        COMPREPLY+=("${item_prefix}${target_cls}${method_sep}${method_name}")
      fi
    done < <(
      command awk '
        /^[[:space:]]*\/\// { next }
        /@(org\.junit\.|kotlin\.test\.)?Test([^A-Za-z0-9_]|$)/ { in_test = 1 }
        in_test && /(^|[^A-Za-z0-9_])(fun|void)[[:space:]]+[A-Za-z0-9_]+[[:space:]]*\(/ {
          line = $0
          sub(/.*(^|[^A-Za-z0-9_])(fun|void)[[:space:]]+/, "", line)
          sub(/[[:space:]]*\(.*/, "", line)
          if (line != "") print line
          in_test = 0
        }
        /(^|[^A-Za-z0-9_])(fun|void)[[:space:]]+test[A-Z0-9_][A-Za-z0-9_]*[[:space:]]*\(/ {
          line = $0
          sub(/.*(^|[^A-Za-z0-9_])(fun|void)[[:space:]]+/, "", line)
          sub(/[[:space:]]*\(.*/, "", line)
          if (line != "") print line
        }
      ' "$test_file" 2>/dev/null | { export LC_ALL=C; command sort -u; }
    )
    return 0
  fi

  # Discover fully-qualified test class names in one awk pass.
  local cand_line
  while IFS= read -r cand_line; do
    [[ -z "$cand_line" ]] && continue
    if [[ "$cand_line" == RAW$'\t'* ]]; then
      # shellcheck disable=SC2034
      _androidx_gradlew_zsh_raw=1
      COMPREPLY+=("${cand_line#RAW$'\t'}")
    else
      COMPREPLY+=("$cand_line")
    fi
  done < <(
    export GRADLEC_ITEM_PREFIX="$item_prefix"
    export GRADLEC_ITEM_CUR="$item_cur"
    export GRADLEC_MODE="$mode"
    {
      for src_root in "${src_roots[@]}"; do
        printf 'ROOT\t%s\n' "$src_root"
        command find "$src_root" -type f \( -name '*.kt' -o -name '*.java' \) 2>/dev/null
      done
    } | command awk '
      function parent_pkg(pkg_str, parts, count, res, idx) {
        sub(/\.$/, "", pkg_str)
        count = split(pkg_str, parts, ".")
        if (count <= 1) return ""
        res = parts[1]
        for (idx = 2; idx < count; idx++) {
          res = res "." parts[idx]
        }
        return res "."
      }
      /^ROOT\t/ {
        cur_root = substr($0, 6)
        cur_prefix = cur_root "/"
        next
      }
      {
        path = $0
        if (cur_prefix == "" || index(path, cur_prefix) != 1) next
        rel = substr(path, length(cur_prefix) + 1)
        sub(/\.(kt|java)$/, "", rel)
        seg_count = split(rel, segs, "/")
        cls = segs[seg_count]
        pkg = ""
        if (seg_count > 1) {
          pkg = substr(rel, 1, length(rel) - length(cls) - 1)
          gsub(/\//, ".", pkg)
        }
        fqcn = (pkg != "") ? (pkg "." cls) : cls
        if (pkg != "") packages[pkg] = 1
        if (cls ~ /Tests?$/) {
          test_classes[fqcn] = 1
          has_test_class = 1
        } else {
          other_classes[fqcn] = 1
        }
      }
      END {
        item_prefix = ENVIRON["GRADLEC_ITEM_PREFIX"]
        item_cur = ENVIRON["GRADLEC_ITEM_CUR"]
        mode = ENVIRON["GRADLEC_MODE"]
        cur_len = length(item_cur)

        if (mode == "package") {
          for (pkg in packages) {
            if (cur_len == 0 || substr(pkg, 1, cur_len) == item_cur) {
              print item_prefix pkg
            }
          }
          exit
        }

        if (has_test_class) {
          for (fqcn in test_classes) active[fqcn] = 1
        } else {
          for (fqcn in other_classes) active[fqcn] = 1
        }

        match_count = 0
        for (fqcn in active) {
          if (cur_len == 0 || substr(fqcn, 1, cur_len) == item_cur) {
            matched[++match_count] = fqcn
          }
        }

        if (match_count == 1) {
          print item_prefix matched[1]
        } else if (match_count > 1) {
          common_pkg = parent_pkg(matched[1])
          for (idx = 2; idx <= match_count; idx++) {
            while (common_pkg != "" && substr(matched[idx], 1, length(common_pkg)) != common_pkg) {
              common_pkg = parent_pkg(common_pkg)
            }
          }
          if (length(common_pkg) > cur_len && substr(common_pkg, 1, cur_len) == item_cur) {
            print item_prefix common_pkg
          } else {
            for (idx = 1; idx <= match_count; idx++) {
              rem = substr(matched[idx], length(common_pkg) + 1)
              dot_pos = index(rem, ".")
              if (dot_pos > 0) {
                cand = item_prefix common_pkg substr(rem, 1, dot_pos)
              } else {
                cand = item_prefix common_pkg rem
              }
              if (!(cand in emitted)) {
                emitted[cand] = 1
                print cand
              }
            }
          }
        } else if (cur_len > 0) {
          for (fqcn in active) {
            nparts = split(fqcn, cparts, ".")
            simple = cparts[nparts]
            if (substr(simple, 1, cur_len) == item_cur) {
              print "RAW\t" item_prefix fqcn
            }
          }
        }
      }
    ' | { export LC_ALL=C; command sort -u; }
  )
}

# Complete -Pandroid.testInstrumentationRunnerArguments.* keys and values.
# Arguments:
#   $1 (prop_prefix): "-P" for inline -P..., or "" for space-separated -P ...
#   $2 (prop_cur): Property text after prop_prefix.
#   $3 (before_cur): Command line before `cur`.
#   $4 (settings_file): Path to AndroidX's settings.gradle.
_androidx_gradlew_complete_runner_arg() {
  local prop_prefix="$1"
  local prop_cur="$2"
  local before_cur="$3"
  local settings_file="$4"
  local runner_base="android.testInstrumentationRunnerArguments."

  if [[ "$prop_cur" != "${runner_base}"* ]]; then
    if [[ "$runner_base" == "$prop_cur"* ]]; then
      COMPREPLY+=("${prop_prefix}${runner_base}")
    fi
    return 0
  fi

  local after_base="${prop_cur#"$runner_base"}"
  if [[ "$after_base" != *=* ]]; then
    local runner_key
    for runner_key in class notClass package notPackage size annotation \
        notAnnotation numShards shardIndex debug log tests_regex updateGoldens; do
      if [[ "$runner_key" == "$after_base"* ]]; then
        COMPREPLY+=("${prop_prefix}${runner_base}${runner_key}=")
      fi
    done
    return 0
  fi

  local runner_key="${after_base%%=*}"
  local val_cur="${after_base#*=}"
  local full_key_prefix="${prop_prefix}${runner_base}${runner_key}="

  case "$runner_key" in
    size)
      # shellcheck disable=SC2034
      _androidx_gradlew_nospace=0
      local size_opt
      for size_opt in small medium large; do
        [[ "$size_opt" == "$val_cur"* ]] && COMPREPLY+=("${full_key_prefix}${size_opt}")
      done
      ;;
    debug|log|updateGoldens)
      # shellcheck disable=SC2034
      _androidx_gradlew_nospace=0
      local bool_opt
      for bool_opt in true false; do
        [[ "$bool_opt" == "$val_cur"* ]] && COMPREPLY+=("${full_key_prefix}${bool_opt}")
      done
      ;;
    class|notClass|package|notPackage)
      local list_prefix=""
      local item_cur="$val_cur"
      if [[ "$val_cur" == *,* ]]; then
        list_prefix="${val_cur%,*},"
        item_cur="${val_cur##*,}"
      fi
      local filter_mode="class"
      if [[ "$runner_key" == "package" || "$runner_key" == "notPackage" ]]; then
        filter_mode="package"
      fi
      _androidx_gradlew_complete_test_filter \
        "${full_key_prefix}${list_prefix}" "$item_cur" "$filter_mode" \
        "instrumented" "$before_cur" "$settings_file"
      ;;
  esac
}

# Shared completion dispatcher for Bash and Zsh.
# Arguments:
#   $1 (line): Command line prefix up to the cursor position.
#   $2 (cur): Full whitespace-delimited token before the cursor.
#   $3 (settings_file): Path to AndroidX's settings.gradle.
# Mutates caller-scoped:
#   COMPREPLY: Array of completion candidates.
#   _androidx_gradlew_nospace: 1 to suppress trailing space, 0 to allow trailing
#     space on complete non-prefix matches.
#   _androidx_gradlew_zsh_raw: 1 when candidates do not share `cur` as a prefix
#     (e.g. short class name fallback), requiring `compadd -U` in Zsh.
_androidx_gradlew_complete_core() {
  if [[ -n "${ZSH_VERSION:-}" ]]; then
    emulate -L ksh
    setopt BASH_REMATCH
  fi

  local line="$1"
  local cur="$2"
  local settings_file="$3"

  local before_cur="${line%"$cur"}"
  local trimmed_before="${before_cur%"${before_cur##*[![:space:]]}"}"
  local prev=""
  case "$trimmed_before" in
    *[[:space:]]*)
      prev="${trimmed_before##*[[:space:]]}"
      ;;
    *)
      prev="$trimmed_before"
      ;;
  esac

  if [[ "$cur" == -Pandroid.testInstrumentationRunnerArguments.* ]]; then
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=1
    _androidx_gradlew_complete_runner_arg "-P" "${cur#-P}" "$before_cur" "$settings_file"
    return 0
  elif [[ "$prev" == "-P" && "$cur" != -* ]]; then
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=1
    _androidx_gradlew_complete_runner_arg "" "$cur" "$before_cur" "$settings_file"
    return 0
  fi

  if [[ "$cur" == --tests=* ]]; then
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=1
    _androidx_gradlew_complete_test_filter "--tests=" "${cur#--tests=}" "class" "unit" "$before_cur" "$settings_file"
    return 0
  elif [[ "$prev" == "--tests" && "$cur" != -* ]]; then
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=1
    _androidx_gradlew_complete_test_filter "" "$cur" "class" "unit" "$before_cur" "$settings_file"
    return 0
  fi

  # Inside `[[ ... ]]`, `== -*` is glob matching: true when `cur` starts with `-`
  # (meaning the user is typing a CLI flag/option such as `--strict` or `-P...`).
  if [[ "$cur" == -* ]]; then
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=0
    _androidx_gradlew_complete_flags "$cur"
    return 0
  fi

  # When the user has typed just `./gradlew ` (empty token, no colon), only
  # suggest base tasks rather than listing all top-level projects.
  if [[ -n "$cur" ]]; then
    _androidx_gradlew_complete_projects "$cur" "$settings_file"
  fi
  local project_count="${#COMPREPLY[@]}"

  _androidx_gradlew_complete_tasks "$cur" "$settings_file"
  local total_count="${#COMPREPLY[@]}"
  local task_count=$((total_count - project_count))

  # Merge and deduplicate when both projects and tasks produced candidates
  # (e.g. a project that has both a `:test` subproject and a `test` task).
  if [[ "$project_count" -gt 0 && "$task_count" -gt 0 ]]; then
    local -a deduped
    deduped=()
    local item
    while IFS= read -r item; do
      deduped+=("$item")
    done < <(printf '%s\n' "${COMPREPLY[@]}" | { export LC_ALL=C; command sort -u; })
    COMPREPLY=("${deduped[@]}")
  fi

  if [[ "$project_count" -eq 0 && "$task_count" -gt 0 ]]; then
    # Only task matches: allow a trailing space after a complete task match.
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=0
  else
    # Project path or mixed project/task matches: suppress trailing space so
    # the user can keep drilling into `:subprojects` or append `:taskName`.
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=1
  fi
}

# Inspect the command line up to the cursor for shell command separators
# (`&&`, `;`, `|`) and output redirection (`>`).
#
# - If a command separator appears before the cursor, scopes completion to the
#   segment after the rightmost separator. If that segment is not a `gradlew`
#   invocation (or is still on its command word), signals fallback to default
#   shell completion.
# - If the cursor is completing the target of a `>` redirection (e.g. `> file`,
#   `>> file`, `2> file`, `>file`), signals fallback to default shell completion.
#
# Arguments:
#   $1 (line): Command line prefix up to the cursor position.
#   $2 (active_cmd): Active command word from the shell (COMP_WORDS[0] / words[1]),
#                    used to recognize aliased invocations (e.g. `gw`).
# Mutates caller-scoped:
#   _androidx_gradlew_cmd_line: Active gradlew command segment up to cursor.
#   _androidx_gradlew_cur: Current whitespace-delimited token in that segment.
#   _androidx_gradlew_fallback_cur: Token fragment for Bash 3.2 filename fallback.
#   _androidx_gradlew_fallback_allow_compgen: 1 to allow compgen -f in Bash 3.2,
#     0 if the cursor is directly on an operator token (`>`, `&&`, `;`, `|`).
# Returns:
#   0 if gradlew completion should proceed; 1 if default shell completion should run.
_androidx_gradlew_extract_command_context() {
  if [[ -n "${ZSH_VERSION:-}" ]]; then
    emulate -L ksh
  fi

  local line="$1"
  local active_cmd="${2:-}"

  local seg="$line"
  local has_sep=0
  if [[ "$seg" == *"&&"* || "$seg" == *";"* || "$seg" == *"|"* ]]; then
    has_sep=1
    local rest
    rest="${seg##*&&}"
    if [[ "${#rest}" -lt "${#seg}" ]]; then
      seg="$rest"
    fi
    rest="${seg##*;}"
    if [[ "${#rest}" -lt "${#seg}" ]]; then
      seg="$rest"
    fi
    rest="${seg##*|}"
    if [[ "${#rest}" -lt "${#seg}" ]]; then
      seg="$rest"
    fi
  fi

  local cur=""
  case "$seg" in
    ""|*[[:space:]])
      cur=""
      ;;
    *)
      cur="${seg##*[[:space:]]}"
      ;;
  esac

  if [[ "$has_sep" -eq 1 ]]; then
    local trimmed_seg="${seg#"${seg%%[![:space:]]*}"}"
    local cmd_tok=""
    local rem="$trimmed_seg"
    while true; do
      case "$rem" in
        *[[:space:]]*)
          cmd_tok="${rem%%[[:space:]]*}"
          rem="${rem#"$cmd_tok"}"
          rem="${rem#"${rem%%[![:space:]]*}"}"
          # Skip leading VAR=val environment assignments (e.g. PROJECT_PREFIX=:xr:).
          case "$cmd_tok" in
            [A-Za-z_]*=*)
              cmd_tok=""
              continue
              ;;
          esac
          break
          ;;
        *)
          break
          ;;
      esac
    done

    local is_gradlew_cmd=0
    case "$cmd_tok" in
      gradlew|*/gradlew)
        is_gradlew_cmd=1
        ;;
      *)
        if [[ -n "$cmd_tok" && -n "$active_cmd" && "$cmd_tok" == "$active_cmd" ]]; then
          is_gradlew_cmd=1
        fi
        ;;
    esac

    if [[ "$is_gradlew_cmd" -eq 0 ]]; then
      # shellcheck disable=SC2034
      _androidx_gradlew_fallback_cur="$cur"
      # shellcheck disable=SC2034
      _androidx_gradlew_fallback_allow_compgen=1
      if [[ -z "$seg" ]]; then
        # shellcheck disable=SC2034
        _androidx_gradlew_fallback_allow_compgen=0
      fi
      return 1
    fi
  fi

  local before_cur="${seg%"$cur"}"
  local trimmed_before="${before_cur%"${before_cur##*[![:space:]]}"}"
  local prev=""
  case "$trimmed_before" in
    *[[:space:]]*)
      prev="${trimmed_before##*[[:space:]]}"
      ;;
    *)
      prev="$trimmed_before"
      ;;
  esac

  # Output redirection target after `>` (e.g. `> file`, `>> file`, `2> file`, `>file`).
  if [[ "$cur" == *">"* || "$prev" == *">" ]]; then
    if [[ "$cur" == *">" ]]; then
      # shellcheck disable=SC2034
      _androidx_gradlew_fallback_cur=""
      # shellcheck disable=SC2034
      _androidx_gradlew_fallback_allow_compgen=0
    else
      # shellcheck disable=SC2034
      _androidx_gradlew_fallback_cur="${cur##*>}"
      # shellcheck disable=SC2034
      _androidx_gradlew_fallback_allow_compgen=1
    fi
    return 1
  fi

  # shellcheck disable=SC2034
  _androidx_gradlew_cmd_line="$seg"
  # shellcheck disable=SC2034
  _androidx_gradlew_cur="$cur"
  return 0
}

# Fall back to Bash's default filename/path completion (e.g. outside an AndroidX
# checkout, after a `>` redirection, or after a non-gradlew command following
# `&&`, `;`, or `|`).
# Arguments:
#   $1 (cur): Current token fragment to complete in the Bash 3.2 fallback.
#   $2 (allow_compgen): 1 (default) to populate COMPREPLY via compgen -f when
#                       `compopt` is unavailable; 0 to leave COMPREPLY empty.
_androidx_gradlew_bash_default_complete() {
  local cur="$1"
  local allow_compgen="${2:-1}"
  if type compopt >/dev/null 2>&1; then
    # Bash 4+: `compopt` overrides the `complete` spec for this Tab press only,
    # re-enabling default completion (`-o default`) and normal trailing spaces
    # (`+o nospace`).
    compopt -o default +o nospace 2>/dev/null || true
  elif [[ "$allow_compgen" -eq 1 ]]; then
    # Bash 3.2 fallback (macOS lacks `compopt`): manually populate filename
    # matches via `compgen -f`, appending `/` to directories since `-o nospace`
    # is active on the `complete` registration.
    local match
    while IFS= read -r match; do
      if [[ -d "$match" ]]; then
        COMPREPLY+=("$match/")
      else
        COMPREPLY+=("$match")
      fi
    done < <(compgen -f -- "$cur")
  fi
}

# Fall back to Zsh's default filename/path completion.
_androidx_gradlew_zsh_default_complete() {
  if type _default >/dev/null 2>&1; then
    _default
    return $?
  fi
  return 1
}

# Main Bash programmable completion entrypoint registered via `complete -F`.
# Reads Bash's built-in completion state variables:
#   COMP_LINE  - Full text of the current command line.
#   COMP_POINT - 0-based cursor index within COMP_LINE.
#   COMP_WORDS - Array of words on the command line (split by COMP_WORDBREAKS).
#   COMP_CWORD - Index in COMP_WORDS of the word containing the cursor.
# Populates Bash's built-in COMPREPLY array with completion candidates.
_androidx_gradlew_complete() {
  # Nothing to complete if the cursor is still on the command name itself (word 0).
  [[ "${COMP_CWORD:-0}" -le 0 ]] && return 0

  COMPREPLY=()

  # Extract the full current token up to COMP_POINT without splitting on ':'.
  # We derive `cur` from COMP_LINE/COMP_POINT instead of COMP_WORDS[COMP_CWORD]
  # because COMP_WORDBREAKS normally splits words on ':', which would hide
  # earlier segments like `:core:` from `cur`.
  local full_line="${COMP_LINE:-}"
  local raw_line="${full_line:0:${COMP_POINT:-${#full_line}}}"
  local active_cmd=""
  if [[ -n "${COMP_WORDS+x}" ]]; then
    active_cmd="${COMP_WORDS[0]:-}"
  fi

  local _androidx_gradlew_cmd_line=""
  local _androidx_gradlew_cur=""
  local _androidx_gradlew_fallback_cur=""
  local _androidx_gradlew_fallback_allow_compgen=1
  if ! _androidx_gradlew_extract_command_context "$raw_line" "$active_cmd"; then
    _androidx_gradlew_bash_default_complete \
      "$_androidx_gradlew_fallback_cur" \
      "$_androidx_gradlew_fallback_allow_compgen"
    return 0
  fi

  local line="$_androidx_gradlew_cmd_line"
  local cur="$_androidx_gradlew_cur"

  local settings_file=""
  if ! settings_file="$(_androidx_gradlew_find_settings)"; then
    # Not in an AndroidX frameworks/support/ checkout: restore Bash's default
    # filename/path completion so other Gradle repos (and playground-projects)
    # still get normal tab completion.
    _androidx_gradlew_bash_default_complete "$cur"
    return 0
  fi

  local _androidx_gradlew_nospace=1
  local _androidx_gradlew_zsh_raw=0
  _androidx_gradlew_complete_core "$line" "$cur" "$settings_file"
  _androidx_gradlew_ltrim_wordbreak_completions "$cur"

  # `compopt` (Bash 4+) dynamically toggles completion options per invocation.
  # Guard with `type compopt` because macOS ships Bash 3.2, which lacks it.
  if type compopt >/dev/null 2>&1; then
    if [[ "$_androidx_gradlew_nospace" -eq 0 && "${#COMPREPLY[@]}" -eq 1 ]]; then
      case "${COMPREPLY[0]}" in
        *=|*.)
          # Keep cursor adjacent to `=` or `.` so the user can continue typing.
          compopt -o nospace 2>/dev/null || true
          ;;
        *)
          # Single complete argument: re-enable trailing space after completion.
          compopt +o nospace 2>/dev/null || true
          ;;
      esac
    else
      compopt -o nospace 2>/dev/null || true
    fi
  fi
}

# Main Zsh programmable completion entrypoint registered via `compdef`.
# Reads Zsh's built-in completion state variables (BUFFER, CURSOR, CURRENT) and
# emits completion candidates via `compadd` without mutating global state.
_androidx_gradlew_zsh_complete() {
  # Nothing to complete if the cursor is still on the command name itself (word 1).
  # shellcheck disable=SC2154
  [[ "${CURRENT:-1}" -le 1 ]] && return 0

  # shellcheck disable=SC2154
  local full_line="${BUFFER:-}"
  # shellcheck disable=SC2154
  local raw_line="${full_line:0:${CURSOR:-${#full_line}}}"
  # shellcheck disable=SC2154
  local active_cmd="${words[1]:-}"

  local _androidx_gradlew_cmd_line=""
  local _androidx_gradlew_cur=""
  local _androidx_gradlew_fallback_cur=""
  local _androidx_gradlew_fallback_allow_compgen=1
  if ! _androidx_gradlew_extract_command_context "$raw_line" "$active_cmd"; then
    _androidx_gradlew_zsh_default_complete
    return $?
  fi

  local line="$_androidx_gradlew_cmd_line"
  local cur="$_androidx_gradlew_cur"

  local settings_file=""
  if ! settings_file="$(_androidx_gradlew_find_settings)"; then
    # Not in an AndroidX frameworks/support/ checkout: restore Zsh's default
    # filename/path completion.
    _androidx_gradlew_zsh_default_complete
    return $?
  fi

  local -a COMPREPLY
  COMPREPLY=()
  local _androidx_gradlew_nospace=1
  local _androidx_gradlew_zsh_raw=0
  _androidx_gradlew_complete_core "$line" "$cur" "$settings_file"

  if [[ "${#COMPREPLY[@]}" -eq 0 ]]; then
    return 1
  fi

  local -a compadd_flags
  compadd_flags=()
  if [[ "$_androidx_gradlew_zsh_raw" -eq 1 ]]; then
    compadd_flags+=(-U)
  fi

  if [[ "$_androidx_gradlew_nospace" -eq 1 ]]; then
    compadd ${compadd_flags[@]+"${compadd_flags[@]}"} -S '' -- "${COMPREPLY[@]}"
    return $?
  fi

  local -a no_space_items
  local -a space_items
  no_space_items=()
  space_items=()
  local item
  for item in "${COMPREPLY[@]}"; do
    case "$item" in
      *=|*.)
        no_space_items+=("$item")
        ;;
      *)
        space_items+=("$item")
        ;;
    esac
  done

  local compadd_status=1
  if [[ "${#no_space_items[@]}" -gt 0 ]]; then
    compadd ${compadd_flags[@]+"${compadd_flags[@]}"} -S '' -- "${no_space_items[@]}" && compadd_status=0
  fi
  if [[ "${#space_items[@]}" -gt 0 ]]; then
    compadd ${compadd_flags[@]+"${compadd_flags[@]}"} -S ' ' -- "${space_items[@]}" && compadd_status=0
  fi
  return "$compadd_status"
}

if [[ -n "${ZSH_VERSION:-}" ]]; then
  # Initialize Zsh completion only if `compdef` is not already available,
  # avoiding startup overhead or clobbering an existing `compinit` setup.
  if ! type compdef >/dev/null 2>&1; then
    autoload -Uz compinit && compinit -i 2>/dev/null || true
  fi
  if type compdef >/dev/null 2>&1; then
    compdef _androidx_gradlew_zsh_complete gradlew ./gradlew
  fi
elif [[ -n "${BASH_VERSION:-}" ]]; then
  # Register `_androidx_gradlew_complete` for both bare `gradlew` and `./gradlew`
  # (registering `./gradlew` explicitly is needed on Bash 3.2 on macOS).
  # `-o nospace` prevents Bash from appending a space after partial `:group:` paths.
  complete -o nospace -F _androidx_gradlew_complete gradlew ./gradlew
fi
