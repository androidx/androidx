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
    GRADLEC_PREFIX="$search_prefix" \
    GRADLEC_BASE="$base" \
    GRADLEC_STRIP="$strip_leading_colon" \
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
    ' "$settings_file" | LC_ALL=C command sort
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
    "-Pandroid.testInstrumentationRunnerArguments.class="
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
    GRADLEC_BEFORE_CUR="$before_cur" \
    GRADLEC_BUILD_ROOT="$build_root" \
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

# Complete test classes and methods from subproject source sets.
# Arguments:
#   $1 (item_prefix): Leading prefix to prepend to each completion candidate.
#   $2 (item_cur): Current test class or method fragment being typed.
#   $3 (test_type): "unit" or "instrumented".
#   $4 (before_cur): Command line before `cur` (used to resolve target projects).
#   $5 (settings_file): Path to AndroidX's settings.gradle.
_androidx_gradlew_complete_test_filter() {
  local item_prefix="$1"
  local item_cur="$2"
  local test_type="$3"
  local before_cur="$4"
  local settings_file="$5"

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

  # Detect method completion after `#` or after `.` when the prefix before `.`
  # resolves to a unit test class file.
  local target_cls=""
  local method_cur=""
  local method_sep=""
  local test_file=""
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
      ' "$test_file" 2>/dev/null | LC_ALL=C command sort -u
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
    {
      for src_root in "${src_roots[@]}"; do
        printf 'ROOT\t%s\n' "$src_root"
        command find "$src_root" -type f \( -name '*.kt' -o -name '*.java' \) 2>/dev/null
      done
    } | GRADLEC_ITEM_PREFIX="$item_prefix" \
        GRADLEC_ITEM_CUR="$item_cur" \
        command awk '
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
        cur_len = length(item_cur)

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
    ' | LC_ALL=C command sort -u
  )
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

  if [[ "$cur" == --tests=* ]]; then
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=1
    _androidx_gradlew_complete_test_filter "--tests=" "${cur#--tests=}" "unit" "$before_cur" "$settings_file"
    return 0
  elif [[ "$prev" == "--tests" && "$cur" != -* ]]; then
    # shellcheck disable=SC2034
    _androidx_gradlew_nospace=1
    _androidx_gradlew_complete_test_filter "" "$cur" "unit" "$before_cur" "$settings_file"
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

  # shellcheck disable=SC2034
  _androidx_gradlew_nospace=1
  _androidx_gradlew_complete_projects "$cur" "$settings_file"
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
  local line="${full_line:0:${COMP_POINT:-${#full_line}}}"
  local cur=""
  case "$line" in
    *[[:space:]])
      # Cursor immediately follows whitespace, so the current token is empty.
      cur=""
      ;;
    *)
      # `${line##*[[:space:]]}` strips everything up through the last whitespace,
      # leaving the full whitespace-delimited token currently being typed.
      cur="${line##*[[:space:]]}"
      ;;
  esac

  local settings_file=""
  if ! settings_file="$(_androidx_gradlew_find_settings)"; then
    # Not in an AndroidX frameworks/support/ checkout: restore Bash's default
    # filename/path completion so other Gradle repos (and playground-projects)
    # still get normal tab completion.
    if type compopt >/dev/null 2>&1; then
      # Bash 4+: `compopt` overrides the `complete` spec for this Tab press only,
      # re-enabling default completion (`-o default`) and normal trailing spaces
      # (`+o nospace`).
      compopt -o default +o nospace 2>/dev/null || true
    else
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
        *=)
          # Keep cursor adjacent to `=` so the user can type the option value.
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
  local line="${full_line:0:${CURSOR:-${#full_line}}}"
  local cur=""
  case "$line" in
    *[[:space:]])
      cur=""
      ;;
    *)
      cur="${line##*[[:space:]]}"
      ;;
  esac

  local settings_file=""
  if ! settings_file="$(_androidx_gradlew_find_settings)"; then
    # Not in an AndroidX frameworks/support/ checkout: restore Zsh's default
    # filename/path completion.
    if type _default >/dev/null 2>&1; then
      _default
      return $?
    fi
    return 1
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
      *=)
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
