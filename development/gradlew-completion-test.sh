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
# Automated Bash and Zsh tests for development/gradlew-completion.sh.
#
# Usage:
#   ./development/gradlew-completion-test.sh
#   bash development/gradlew-completion-test.sh --bash-only
#   zsh development/gradlew-completion-test.sh --zsh-only

set -u

if [[ -n "${ZSH_VERSION:-}" ]]; then
  emulate -L ksh
  setopt BASH_REMATCH
fi

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
readonly SCRIPT_DIR
readonly COMPLETION_SCRIPT="${SCRIPT_DIR}/gradlew-completion.sh"

PASS_COUNT=0
FAIL_COUNT=0
TMP_ROOT=""

cleanup() {
  if [[ -n "$TMP_ROOT" ]]; then
    rm -rf "$TMP_ROOT"
  fi
}

pass() {
  PASS_COUNT=$((PASS_COUNT + 1))
  printf '  PASS: %s\n' "$1"
}

fail() {
  FAIL_COUNT=$((FAIL_COUNT + 1))
  printf '  FAIL: %s\n' "$1" >&2
}

assert_eq() {
  local label="$1"
  local expected="$2"
  local actual="$3"
  if [[ "$expected" == "$actual" ]]; then
    pass "$label"
  else
    fail "$label (expected=[$expected], actual=[$actual])"
  fi
}

setup_fixture() {
  local root="$1"
  local support_dir="${root}/checkout/frameworks/support"

  mkdir -p \
    "${root}/home" \
    "${support_dir}/benchmark/macrobenchmark-test" \
    "${support_dir}/core/core/integration-tests/testapp" \
    "${support_dir}/docs-tip-of-tree" \
    "${support_dir}/gradle-plugin/plugin" \
    "${support_dir}/jvm/jvm-lib" \
    "${support_dir}/kmp/kmp-jvm-only" \
    "${support_dir}/kmp/kmp-lib" \
    "${support_dir}/samples/MySamples" \
    "${support_dir}/xr/scenecore/scenecore/src/test/kotlin/androidx/xr/scenecore/sub" \
    "${support_dir}/xr/scenecore/scenecore/src/androidTest/kotlin/androidx/xr/scenecore" \
    "${support_dir}/xr/scenecore/scenecore/src/androidTest/java/androidx/xr/scenecore" \
    "${support_dir}/xr/compose/compose/samples/src/androidTest/kotlin/androidx/xr/compose/samples" \
    "${support_dir}/playground-projects/activity-playground/app/subdir" \
    "${support_dir}/playground-projects/kts-only/app" \
    "${support_dir}/buildSrc/private" \
    "${root}/checkout/frameworks/support-goldens" \
    "${root}/other-gradle-repo/mydir"

  cat > "${support_dir}/settings.gradle" <<'EOF'
rootProject.name = "androidx"
File samplesRoot = new File(rootDir, "samples")
includeProject(":benchmark:macrobenchmark-test", [BuildType.MAIN])
includeProject(":compose:ui", [BuildType.COMPOSE])
includeProject(":compose:ui:ui", [BuildType.COMPOSE])
includeProject(":core:core", [BuildType.MAIN])
includeProject(":core:core-ktx", [BuildType.MAIN])
includeProject(":core:core:integration-tests:testapp", [BuildType.MAIN])
includeProject(":docs-tip-of-tree", [BuildType.DOCS])
includeProject(":gradle-plugin:plugin", [BuildType.MAIN])
includeProject(":jvm:jvm-lib", [BuildType.MAIN])
includeProject(":kmp:kmp-jvm-only", [BuildType.MAIN])
includeProject(":kmp:kmp-lib", [BuildType.MAIN])
includeProject(":samples:my-samples", new File(samplesRoot, "MySamples"), [BuildType.MAIN])
includeProject(":xr:compose:compose:compose-samples", "xr/compose/compose/samples", [BuildType.XR])
includeProject(":xr:scenecore:scenecore", [BuildType.MAIN])
includeProject(":xr:scenecore:scenecore-testing", [BuildType.MAIN])
EOF

  cat > "${support_dir}/docs-tip-of-tree/build.gradle" <<'EOF'
plugins {
    id("AndroidXDocsPlugin")
    id("com.android.kotlin.multiplatform.library")
}
androidXMultiplatform {
    androidLibrary {}
}
EOF

  cat > "${support_dir}/core/core/build.gradle" <<'EOF'
plugins {
    id("AndroidXPlugin")
    id("com.android.library")
}
androidx {
    type = SoftwareType.PUBLISHED_LIBRARY
}
EOF

  cat > "${support_dir}/core/core/integration-tests/testapp/build.gradle" <<'EOF'
plugins {
    id("AndroidXPlugin")
    id("com.android.application")
}
EOF

  cat > "${support_dir}/benchmark/macrobenchmark-test/build.gradle" <<'EOF'
plugins {
    id("AndroidXPlugin")
    id("com.android.test")
}
EOF

  cat > "${support_dir}/jvm/jvm-lib/build.gradle.kts" <<'EOF'
plugins {
    id("AndroidXPlugin")
    id("kotlin")
}
androidx {
    type.set(SoftwareType.PUBLISHED_LIBRARY)
}
EOF

  cat > "${support_dir}/gradle-plugin/plugin/build.gradle" <<'EOF'
plugins {
    id("AndroidXPlugin")
    id("java-gradle-plugin")
}
androidx {
    type = SoftwareType.GRADLE_PLUGIN
}
EOF

  cat > "${support_dir}/kmp/kmp-lib/build.gradle" <<'EOF'
plugins {
    id("AndroidXPlugin")
    // id("com.android.application")
    /* id("AndroidXDocsPlugin") */
}
androidXMultiplatform {
    androidLibrary {}
    jvm()
    desktop()
    linux()
    linuxX64Stubs()
    mingwX64()
    iosArm64()
    macosArm64()

    sourceSets {
        commonMain {
            dependencies {
                // Keep nested blocks isolated from target detection.
            }
        }
    }
}
androidx {
    type = SoftwareType.PUBLISHED_LIBRARY
}
EOF

  cat > "${support_dir}/kmp/kmp-jvm-only/build.gradle" <<'EOF'
plugins {
    id("AndroidXPlugin")
}
androidXMultiplatform {
    jvm()
    linuxX64()
    enableBinaryCompatibilityValidator = false
}
androidx {
    type = SoftwareType.PUBLISHED_LIBRARY
}
EOF

  cat > "${support_dir}/samples/MySamples/build.gradle" <<'EOF'
plugins {
    id("AndroidXPlugin")
    id("com.android.library")
}
androidx {
    type = SoftwareType.SAMPLES
}
EOF

  touch \
    "${support_dir}/xr/scenecore/scenecore/build.gradle" \
    "${support_dir}/xr/compose/compose/samples/build.gradle"

  cat > "${support_dir}/xr/scenecore/scenecore/src/test/kotlin/androidx/xr/scenecore/AlphaTest.kt" <<'EOF'
package androidx.xr.scenecore

class AlphaTest {
  @Test
  // fun commentedOut() {}
  fun alphaOne() {}

  @Test fun alphaTwo() {}

  private fun helper() {}

  fun testLegacyCase() {}
}
EOF

  cat > "${support_dir}/xr/scenecore/scenecore/src/test/kotlin/androidx/xr/scenecore/BetaTest.kt" <<'EOF'
package androidx.xr.scenecore

class BetaTest {
  @kotlin.test.Test
  fun betaRun() {}
}
EOF

  cat > "${support_dir}/xr/scenecore/scenecore/src/test/kotlin/androidx/xr/scenecore/sub/GammaTest.kt" <<'EOF'
package androidx.xr.scenecore.sub

class GammaTest {
  @Test
  fun gammaWorks() {}
}
EOF

  cat > "${support_dir}/xr/scenecore/scenecore/src/test/kotlin/androidx/xr/scenecore/TestHelper.kt" <<'EOF'
package androidx.xr.scenecore

object TestHelper
EOF

  cat > "${support_dir}/xr/scenecore/scenecore/src/androidTest/kotlin/androidx/xr/scenecore/DevicePanelTest.kt" <<'EOF'
package androidx.xr.scenecore

class DevicePanelTest {
  @org.junit.Test
  fun rendersPanel() {}

  @Test
  fun resizesPanel() {}
}
EOF

  cat > "${support_dir}/xr/scenecore/scenecore/src/androidTest/kotlin/androidx/xr/scenecore/DevicePoseTest.kt" <<'EOF'
package androidx.xr.scenecore

class DevicePoseTest {
  @Test
  fun tracksPose() {}
}
EOF

  cat > "${support_dir}/xr/scenecore/scenecore/src/androidTest/java/androidx/xr/scenecore/JavaSmokeTest.java" <<'EOF'
package androidx.xr.scenecore;

public class JavaSmokeTest {
  @Test
  public void checksJava() {}

  public void testJunit3() {}
}
EOF

  cat > "${support_dir}/xr/compose/compose/samples/src/androidTest/kotlin/androidx/xr/compose/samples/SampleUiTest.kt" <<'EOF'
package androidx.xr.compose.samples

class SampleUiTest {
  @Test
  fun showsSample() {}
}
EOF

  cat > "${support_dir}/playground-projects/activity-playground/settings.gradle" <<'EOF'
rootProject.name = "activity-playground"
EOF
  touch "${support_dir}/playground-projects/activity-playground/app/alpha.txt"

  cat > "${support_dir}/playground-projects/kts-only/settings.gradle.kts" <<'EOF'
rootProject.name = "kts-only"
EOF

  cat > "${support_dir}/buildSrc/settings.gradle" <<'EOF'
include ":private"
EOF

  cat > "${root}/checkout/frameworks/support-goldens/settings.gradle" <<'EOF'
includeProject(":fake:project", [BuildType.MAIN])
EOF

  cat > "${root}/other-gradle-repo/settings.gradle" <<'EOF'
rootProject.name = "other-repo"
EOF
  touch "${root}/other-gradle-repo/foo.txt"
}

join_lines() {
  local joined=""
  local entry
  for entry in "$@"; do
    if [[ -n "$joined" ]]; then
      joined="${joined}|${entry}"
    else
      joined="$entry"
    fi
  done
  printf '%s' "$joined"
}

run_bash_suite() {
  local tmp_root="$1"
  local support_dir="${tmp_root}/checkout/frameworks/support"
  local saved_home="${HOME:-}"
  export HOME="${tmp_root}/home"

  printf 'Running Bash test suite (%s)...\n' "${BASH_VERSION:-unknown}"

  local before_funcs
  before_funcs="$(declare -F | awk '{print $3}' | LC_ALL=C sort)"

  COMP_WORDBREAKS=$' \t\n"\'><=;|&(:'
  local original_wordbreaks="$COMP_WORDBREAKS"

  # Define hostile aliases before sourcing to verify `command` prefixes bypass them.
  shopt -s expand_aliases
  # shellcheck disable=SC2139
  alias grep='grep -E'
  alias awk='false'
  alias sort='false'
  alias find='false'
  alias head='false'

  # shellcheck source=/dev/null
  source "$COMPLETION_SCRIPT"

  unalias grep awk sort find head
  shopt -u expand_aliases

  assert_eq "COMP_WORDBREAKS unchanged after source" "$original_wordbreaks" "$COMP_WORDBREAKS"

  local after_funcs
  after_funcs="$(declare -F | awk '{print $3}' | LC_ALL=C sort)"
  local leaked_funcs
  leaked_funcs="$(comm -13 <(printf '%s\n' "$before_funcs") <(printf '%s\n' "$after_funcs") | grep -v '^_androidx_gradlew_' || true)"
  assert_eq "all bash helper functions namespaced _androidx_gradlew_*" "" "$leaked_funcs"

  # Mock compopt to record dynamic nospace/default calls cleanly.
  local last_compopt=""
  compopt() {
    last_compopt="$*"
    return 0
  }

  run_bash_complete() {
    local target_dir="$1"
    local line="$2"
    local point="${3:-${#line}}"
    local cword="${4:-1}"
    last_compopt=""
    COMPREPLY=()
    (
      cd "$target_dir" || exit 1
      COMP_LINE="$line"
      COMP_POINT="$point"
      COMP_CWORD="$cword"
      _androidx_gradlew_complete
      printf 'COMPOPT=%s\n' "$last_compopt"
      if [[ "${#COMPREPLY[@]}" -gt 0 ]]; then
        printf 'REPLY=%s\n' "$(join_lines "${COMPREPLY[@]}")"
      else
        printf 'REPLY=\n'
      fi
    )
  }

  local output reply compopt_val

  # 1. Root checkout project completion (with colon trimming)
  output="$(run_bash_complete "$support_dir" "./gradlew :core:co")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash root :core:co completions" "core|core-ktx" "$reply"
  assert_eq "bash root :core:co keeps nospace" "-o nospace" "$compopt_val"

  # 2. Project completion without leading colon
  output="$(run_bash_complete "$support_dir" "./gradlew core:co")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash root core:co (no leading colon)" "core|core-ktx" "$reply"

  # 3. Single project match still keeps nospace (for :subproject or :task)
  output="$(run_bash_complete "$support_dir" "./gradlew :core:core-k")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash single project match" "core-ktx" "$reply"
  assert_eq "bash single project keeps nospace" "-o nospace" "$compopt_val"

  # 4. Upward settings.gradle discovery from deeply nested subdirectory
  output="$(run_bash_complete "${support_dir}/xr/scenecore/scenecore/src" "../../../../gradlew :xr:sc")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash nested subdir upward discovery" "scenecore:" "$reply"

  # 5. Mid-line cursor completion
  output="$(run_bash_complete "${support_dir}/xr/scenecore/scenecore" "./gradlew :xr:sc --strict" 16 1)"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash mid-line cursor completion" "scenecore:" "$reply"

  # 6. Word 0 guard
  output="$(run_bash_complete "$support_dir" "./gradlew" 9 0)"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash word 0 returns no completions" "" "$reply"

  # 7. Flags: single complete flag re-enables space; flag ending in '=' keeps nospace
  output="$(run_bash_complete "$support_dir" "./gradlew --str")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash single complete flag" "--strict" "$reply"
  assert_eq "bash single complete flag restores space" "+o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew --max-w")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash flag ending in =" "--max-workers=" "$reply"
  assert_eq "bash flag ending in = keeps nospace" "-o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew --max-workers=")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash flag already containing = returns empty" "" "$reply"

  # 8. Invalid characters rejected safely
  output="$(run_bash_complete "$support_dir" "./gradlew :core;echo")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash rejects invalid project characters" "" "$reply"

  # 9. Nested standalone Gradle builds (playground-projects, buildSrc) do not match parent root
  output="$(run_bash_complete "${support_dir}/playground-projects/activity-playground/app" "./gradlew :core:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash playground-projects restores default completion" "-o default +o nospace" "$compopt_val"
  assert_eq "bash playground-projects returns empty COMPREPLY" "" "$reply"

  output="$(run_bash_complete "${support_dir}/playground-projects/kts-only/app" "./gradlew :core:")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash nested settings.gradle.kts restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "${support_dir}/buildSrc/private" "./gradlew :core:")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash buildSrc restores default completion" "-o default +o nospace" "$compopt_val"

  # 10. Sibling checkout (frameworks/support-goldens) and non-AndroidX repo restore default
  output="$(run_bash_complete "${tmp_root}/checkout/frameworks/support-goldens" "./gradlew :fake:")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash support-goldens restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "${tmp_root}/other-gradle-repo" "./gradlew f")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash non-AndroidX repo restores default completion" "-o default +o nospace" "$compopt_val"

  # 11. Bash 3.2 fallback (no compopt builtin): filename completion outside AndroidX
  reply="$(
    unset -f compopt
    enable -n compopt
    cd "${tmp_root}/other-gradle-repo" || exit 1
    COMP_LINE="./gradlew "
    COMP_POINT=10
    COMP_CWORD=1
    COMPREPLY=()
    _androidx_gradlew_complete
    LC_ALL=C printf '%s\n' "${COMPREPLY[@]}" | LC_ALL=C sort | tr '\n' '|' | sed 's/|$//'
  )"
  assert_eq "bash 3.2 fallback completes files and dirs outside AndroidX" "foo.txt|mydir/|settings.gradle" "$reply"

  # 12. --tests unit test class, package auto-collapse, method, and fallback completion
  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests ")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash --tests collapses shared package prefix" "androidx.xr.scenecore." "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests androidx.xr.scenecore.")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash --tests lists classes and subpackages (excluding helper)" "androidx.xr.scenecore.AlphaTest|androidx.xr.scenecore.BetaTest|androidx.xr.scenecore.sub." "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests=androidx.xr.scenecore.Al")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash --tests= trims up to = for single class" "androidx.xr.scenecore.AlphaTest" "$reply"
  assert_eq "bash --tests= single class keeps nospace" "-o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests androidx.xr.scenecore.AlphaTest.")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash --tests dot method completion excludes commented and private helpers" "androidx.xr.scenecore.AlphaTest.alphaOne|androidx.xr.scenecore.AlphaTest.alphaTwo|androidx.xr.scenecore.AlphaTest.testLegacyCase" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests androidx.xr.scenecore.AlphaTest.alphaO")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash --tests single method match" "androidx.xr.scenecore.AlphaTest.alphaOne" "$reply"
  assert_eq "bash --tests single method restores space" "+o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests AlphaTest#alphaO")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash --tests simple class #method completion (BSD head -n 1 path)" "AlphaTest#alphaOne" "$reply"
  assert_eq "bash --tests #method single match restores space" "+o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests Gamma")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash --tests short class name fallback" "androidx.xr.scenecore.sub.GammaTest" "$reply"

  output="$(run_bash_complete "${support_dir}/xr/scenecore/scenecore/src" "../../../gradlew test --tests androidx.xr.scenecore.Be")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash --tests resolves project from nested PWD" "androidx.xr.scenecore.BetaTest" "$reply"

  output="$(run_bash_complete "$support_dir" "PROJECT_PREFIX=:xr: ./gradlew :xr:compose:compose:compose-samples:test --tests ")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash --tests honors custom settings.gradle path and androidTest fallback" "androidx.xr.compose.samples.SampleUiTest" "$reply"

  # 13. Task completion: unqualified base & root tasks, and `:task` root tasks
  output="$(run_bash_complete "$support_dir" "./gradlew doc")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash unqualified base task doc" "docs|docs-tip-of-tree" "$reply"
  assert_eq "bash single unqualified task restores space" "-o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :bO")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash root :bO tasks" "bOS" "$reply"
  assert_eq "bash multiple root tasks keep nospace" "+o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :buildO")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash single root task restores space" "buildOnServer" "$reply"
  assert_eq "bash single root task compopt" "+o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :doc")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash :doc matches project :docs-tip-of-tree and not base task :docs" "docs-tip-of-tree" "$reply"

  # 14. Task completion across project skeleton types
  output="$(run_bash_complete "$support_dir" "./gradlew :docs-tip-of-tree:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash docs project tasks exclude KMP/Android tasks" "bOS|buildOnServer|clean|dependencies|docs|help|projects|tasks" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:integration-tests:testapp:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash android_app project tasks" "assemble|assembleAndroidTest|assembleDebug|assembleRelease|bOS|build|buildOnServer|check|clean|compileDebugAndroidTestSources|compileReleaseSources|connectedAndroidTest|connectedCheck|connectedDebugAndroidTest|dependencies|ftlmediumphoneapi37debugAndroidTest|help|installDebug|installDebugAndroidTest|javaFormat|ktCheck|ktFormat|lint|lintDebug|lintRelease|projects|runErrorProneRelease|tasks|test|testDebugUnitTest" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash android_library published project mixes subprojects and tasks" "assemble|assembleAndroidTest|assembleRelease|bOS|build|buildOnServer|bundleReleaseAar|check|checkApi|checkResourceApi|clean|compileReleaseAndroidTestSources|compileReleaseSources|connectedAndroidTest|connectedCheck|connectedReleaseAndroidTest|dependencies|ftlmediumphoneapi35releaseAndroidTest|ftlmediumphoneapi37releaseAndroidTest|generateApi|generatePomFileForMavenPublication|help|integration-tests:|javaFormat|ktCheck|ktFormat|lint|lintRelease|projects|publish|publishToMavenLocal|runErrorProneRelease|tasks|test|testReleaseUnitTest|updateApi|updateApiLintBaseline|verifyDependencyVersions" "$reply"
  assert_eq "bash mixed subprojects and tasks keep nospace" "-o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew core:core:bundleR")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash single project task without leading colon" "bundleReleaseAar" "$reply"
  assert_eq "bash single project task restores space" "+o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :benchmark:macrobenchmark-test:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash android_test project tasks" "assemble|assembleDebug|assembleRelease|bOS|build|buildOnServer|check|clean|compileReleaseSources|connectedAndroidTest|connectedCheck|connectedDebugAndroidTest|connectedReleaseAndroidTest|dependencies|help|installDebug|javaFormat|ktCheck|ktFormat|lint|lintDebug|lintRelease|projects|runErrorProneRelease|tasks" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :jvm:jvm-lib:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash kotlin_jvm build.gradle.kts project tasks" "assemble|bOS|build|buildOnServer|check|checkApi|clean|compileKotlin|dependencies|generateApi|generatePomFileForMavenPublication|help|jar|javaFormat|ktCheck|ktFormat|lint|lintJvm|projects|publish|publishToMavenLocal|runErrorProne|tasks|test|testClasses|updateApi|updateApiLintBaseline|verifyDependencyVersions" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :gradle-plugin:plugin:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash java_gradle_plugin project tasks omit maven_pom and api_tasks" "assemble|bOS|build|buildOnServer|check|clean|dependencies|help|jar|javaFormat|ktCheck|ktFormat|lint|lintJvm|projects|publish|publishToMavenLocal|runErrorProne|tasks|test|testClasses|verifyDependencyVersions" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :kmp:kmp-lib:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash kmp multi-target project tasks" "assemble|bOS|build|buildOnServer|check|checkAbiNative|checkAbiRelease|checkApi|checkResourceApi|clean|compileAndroidDeviceTestSources|compileAndroidHostTestSources|compileCommonMainKotlinMetadata|compileKotlinIosArm64|compileKotlinLinuxArm64|compileKotlinLinuxX64|compileKotlinLinuxx64Stubs|compileKotlinMacosArm64|compileKotlinMingwX64|compileTestKotlinLinuxX64|compileTestKotlinLinuxx64Stubs|connectedAndroidDeviceTest|connectedCheck|dependencies|desktopTest|ftlmediumphoneapi35androidDeviceTest|generateApi|help|installAndroidDeviceTest|javaFormat|jvmTest|ktCheck|ktFormat|lint|lintAndroidMain|lintJvm|projects|publish|publishToMavenLocal|tasks|testAndroidHostTest|updateAbiNative|updateApi|updateApiLintBaseline|verifyDependencyVersions" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :kmp:kmp-jvm-only:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash kmp jvm-only with disabled BCV includes runErrorProne and omits ABI tasks" "assemble|bOS|build|buildOnServer|check|checkApi|clean|compileCommonMainKotlinMetadata|compileKotlinLinuxX64|compileTestKotlinLinuxX64|dependencies|generateApi|help|javaFormat|jvmTest|ktCheck|ktFormat|lint|lintJvm|projects|publish|publishToMavenLocal|runErrorProne|tasks|updateApi|updateApiLintBaseline|verifyDependencyVersions" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :samples:my-samples:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash samples project resolves new File path and excludes API/verifyDependencyVersions" "assemble|assembleAndroidTest|assembleRelease|bOS|build|buildOnServer|bundleReleaseAar|check|clean|compileReleaseAndroidTestSources|compileReleaseSources|connectedAndroidTest|connectedCheck|connectedReleaseAndroidTest|dependencies|ftlmediumphoneapi35releaseAndroidTest|ftlmediumphoneapi37releaseAndroidTest|generatePomFileForMavenPublication|help|javaFormat|ktCheck|ktFormat|lint|lintRelease|projects|publish|publishToMavenLocal|runErrorProneRelease|tasks|test|testReleaseUnitTest" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :compose:ui:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash container project without build.gradle emits gradle_project tasks and subprojects" "help|projects|tasks|ui" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:integration-tests:")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash unregistered intermediate group emits subproject only, no tasks" "testapp" "$reply"

  # 15. -Pandroid.testInstrumentationRunnerArguments.* keys, values, methods, packages, lists
  output="$(run_bash_complete "$support_dir" "./gradlew -Pandroid.")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash -Pandroid. completes runner base prefix" "-Pandroid.testInstrumentationRunnerArguments." "$reply"
  assert_eq "bash -Pandroid. keeps nospace" "-o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew -Pandroidx.val")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash -Pandroidx flags remain intact" "-Pandroidx.validateNoUnrecognizedMessages" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew -Pandroid.testInstrumentationRunnerArguments.cl")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash runner arg key completion" "-Pandroid.testInstrumentationRunnerArguments.class=" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew -P android.testInstrumentationRunnerArguments.si")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash space-separated -P runner key completion" "android.testInstrumentationRunnerArguments.size=" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew -Pandroid.testInstrumentationRunnerArguments.size=s")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash runner size value completion" "small" "$reply"
  assert_eq "bash runner size single match restores space" "+o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew -Pandroid.testInstrumentationRunnerArguments.updateGoldens=t")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash runner boolean value completion" "true" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.package=")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash runner package completion" "androidx.xr.scenecore" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=androidx.xr.scenecore.Device")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash runner instrumented class completion" "androidx.xr.scenecore.DevicePanelTest|androidx.xr.scenecore.DevicePoseTest" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=DevicePanelTest#ren")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash runner simple class #method completion (BSD head -n 1 path)" "DevicePanelTest#rendersPanel" "$reply"
  assert_eq "bash runner #method single match restores space" "+o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=androidx.xr.scenecore.DevicePanelTest,Java")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash runner comma-separated list short-name fallback" "androidx.xr.scenecore.DevicePanelTest,androidx.xr.scenecore.JavaSmokeTest" "$reply"

  # 16. Shell operators (`>`, `&&`, `;`, `|`): redirection and command chaining
  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test > ")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash redirect > restores default completion" "-o default +o nospace" "$compopt_val"
  assert_eq "bash redirect > returns empty COMPREPLY" "" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test > set")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash redirect > file prefix restores default completion" "-o default +o nospace" "$compopt_val"
  assert_eq "bash redirect > file prefix returns empty COMPREPLY" "" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test >set")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash redirect >file (no space) restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test>set")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash redirect attached task>file restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test >> set")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash append redirect >> restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test 2> set")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash stderr redirect 2> restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test >")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash cursor directly after > restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test > out.txt --str")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash resumes gradlew completion after finished redirect" "--strict" "$reply"
  assert_eq "bash resumed flag after redirect restores space" "+o nospace" "$compopt_val"

  # Bash 3.2 fallback (no compopt) for output redirection
  reply="$(
    unset -f compopt
    enable -n compopt
    cd "$support_dir" || exit 1
    COMP_LINE="./gradlew :core:core:test > set"
    COMP_POINT=${#COMP_LINE}
    COMP_CWORD=1
    COMPREPLY=()
    _androidx_gradlew_complete
    join_lines "${COMPREPLY[@]}"
  )"
  assert_eq "bash 3.2 fallback completes filename after > " "settings.gradle" "$reply"

  reply="$(
    unset -f compopt
    enable -n compopt
    cd "$support_dir" || exit 1
    COMP_LINE="./gradlew :core:core:test >set"
    COMP_POINT=${#COMP_LINE}
    COMP_CWORD=1
    COMPREPLY=()
    _androidx_gradlew_complete
    join_lines "${COMPREPLY[@]}"
  )"
  assert_eq "bash 3.2 fallback completes filename after >file (no space)" "settings.gradle" "$reply"

  reply="$(
    unset -f compopt
    enable -n compopt
    cd "$support_dir" || exit 1
    COMP_LINE="./gradlew :core:core:test >"
    COMP_POINT=${#COMP_LINE}
    COMP_CWORD=1
    COMPREPLY=()
    _androidx_gradlew_complete
    join_lines "${COMPREPLY[@]}"
  )"
  assert_eq "bash 3.2 fallback leaves COMPREPLY empty directly on >" "" "$reply"

  # Non-gradlew commands after &&, ;, | restore default completion
  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test && ")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash && restores default completion" "-o default +o nospace" "$compopt_val"
  assert_eq "bash && returns empty COMPREPLY" "" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test && ls set")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash && non-gradlew command restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test ; ls set")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash ; non-gradlew command restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test | tee set")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash | non-gradlew command restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test && ./gradlew")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash && still typing ./gradlew command word restores default completion" "-o default +o nospace" "$compopt_val"

  # Chained gradlew commands after &&, ;, | complete only within the active command
  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test && ./gradlew :core:co")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash && chained ./gradlew completes project" "core|core-ktx" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test ; ./gradlew :core:co")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash ; chained ./gradlew completes project" "core|core-ktx" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test | ./gradlew :core:co")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash | chained ./gradlew completes project" "core|core-ktx" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test && PROJECT_PREFIX=:xr: ./gradlew :xr:sc")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash && chained env-prefixed ./gradlew completes project" "scenecore:" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test > out.txt && ./gradlew :core:co")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash redirect followed by && ./gradlew completes project" "core|core-ktx" "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :core:core:test && ./gradlew :core:core:test > set")"
  compopt_val="$(printf '%s\n' "$output" | sed -n 's/^COMPOPT=//p')"
  assert_eq "bash chained ./gradlew with > redirect restores default completion" "-o default +o nospace" "$compopt_val"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:compose:compose:compose-samples:test && ./gradlew :xr:scenecore:scenecore:test --tests ")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash && scopes --tests project resolution to active command" "androidx.xr.scenecore." "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:compose:compose:compose-samples:test ; ./gradlew :xr:scenecore:scenecore:test --tests ")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash ; scopes --tests project resolution to active command" "androidx.xr.scenecore." "$reply"

  output="$(run_bash_complete "$support_dir" "./gradlew :xr:compose:compose:compose-samples:test | ./gradlew :xr:scenecore:scenecore:test --tests ")"
  reply="$(printf '%s\n' "$output" | sed -n 's/^REPLY=//p')"
  assert_eq "bash | scopes --tests project resolution to active command" "androidx.xr.scenecore." "$reply"

  # 17. COMP_WORDBREAKS still untouched after all completion runs
  assert_eq "COMP_WORDBREAKS unchanged after completions" "$original_wordbreaks" "$COMP_WORDBREAKS"

  unset -f compopt
  export HOME="$saved_home"
}

run_zsh_suite() {
  local tmp_root="$1"
  local support_dir="${tmp_root}/checkout/frameworks/support"
  local saved_home="${HOME:-}"
  export HOME="${tmp_root}/home"

  printf 'Running Zsh test suite (%s)...\n' "${ZSH_VERSION:-unknown}"

  # Guarded compinit Test A: compdef already exists -> compinit must NOT be called.
  local compinit_called=0
  local compdef_args=""
  compdef() {
    compdef_args="$*"
  }
  compinit() {
    compinit_called=1
  }

  # Define hostile aliases before sourcing to verify `command` prefixes bypass them.
  # shellcheck disable=SC2139
  alias grep='grep -E'
  alias awk='false'
  alias sort='false'
  alias find='false'
  alias head='false'

  # shellcheck source=/dev/null
  source "$COMPLETION_SCRIPT"

  unalias grep awk sort find head

  assert_eq "zsh skips compinit when compdef already exists" "0" "$compinit_called"
  assert_eq "zsh registers compdef for gradlew and ./gradlew" "_androidx_gradlew_zsh_complete gradlew ./gradlew" "$compdef_args"

  # Guarded compinit Test B: compdef absent -> compinit -i MUST be called.
  local guarded_result
  guarded_result="$(
    unset -f compdef compinit autoload 2>/dev/null || true
    local init_args=""
    local def_args=""
    autoload() { return 0; }
    compinit() {
      init_args="$*"
      compdef() { def_args="$*"; }
    }
    # shellcheck source=/dev/null
    source "$COMPLETION_SCRIPT"
    printf '%s|%s' "$init_args" "$def_args"
  )"
  assert_eq "zsh runs compinit -i when compdef is missing" "-i|_androidx_gradlew_zsh_complete gradlew ./gradlew" "$guarded_result"

  # Namespace hygiene check in Zsh (run in clean subshell without test helpers)
  local leaked_zsh_funcs
  leaked_zsh_funcs="$(
    zsh -f -c '
      compdef() { :; }
      before="$(typeset +f | LC_ALL=C sort)"
      source "$1"
      after="$(typeset +f | LC_ALL=C sort)"
      comm -13 <(printf "%s\n" "$before") <(printf "%s\n" "$after") | grep -v "^_androidx_gradlew_" || true
    ' _ "$COMPLETION_SCRIPT"
  )"
  assert_eq "all zsh helper functions namespaced _androidx_gradlew_*" "" "$leaked_zsh_funcs"

  run_zsh_complete() {
    local target_dir="$1"
    local buffer_val="$2"
    local cursor_val="${3:-${#buffer_val}}"
    local current_val="${4:-2}"
    (
      cd "$target_dir" || exit 1
      # Mirror Zsh's _main_complete option environment (_comp_options), which
      # enables extendedglob/nullglob and disables ksharrays/shwordsplit.
      setopt localoptions bareglobqual extendedglob glob multibyte multifuncdef \
        nullglob rcexpandparam unset NO_allexport NO_aliases NO_cshnullglob \
        NO_cshjunkiequotes NO_errexit NO_globassign NO_globsubst \
        NO_histsubstpattern NO_ignorebraces NO_ignoreclosebraces \
        NO_kshglob NO_ksharrays NO_kshtypeset NO_markdirs \
        NO_octalzeroes NO_posixbuiltins NO_shwordsplit NO_warncreateglobal
      local default_called=0
      local recorded=""
      _default() {
        default_called=1
        return 0
      }
      compadd() {
        local suffix=""
        local raw_flag=""
        while [[ $# -gt 0 ]]; do
          case "$1" in
            -S)
              suffix="$2"
              shift 2
              ;;
            -U)
              raw_flag="U"
              shift
              ;;
            --)
              shift
              break
              ;;
            -*)
              shift
              ;;
            *)
              break
              ;;
          esac
        done
        local entry
        for entry in "$@"; do
          if [[ -n "$recorded" ]]; then
            recorded="${recorded}|${raw_flag}${suffix}:${entry}"
          else
            recorded="${raw_flag}${suffix}:${entry}"
          fi
        done
        return 0
      }

      BUFFER="$buffer_val"
      CURSOR="$cursor_val"
      CURRENT="$current_val"
      _androidx_gradlew_zsh_complete
      local status_code=$?
      printf 'RC=%s\nDEFAULT=%s\nCOMPADD=%s\n' "$status_code" "$default_called" "$recorded"
    )
  }

  local output compadd_val default_val

  # 1. Root project completion preserves full path (Zsh does not split on ':')
  output="$(run_zsh_complete "$support_dir" "./gradlew :core:co")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh root :core:co emits full paths with empty suffix" ":core:core|:core:core-ktx" "$(printf '%s' "$compadd_val" | sed 's/^://; s/|:/|/g')"

  # 2. Verify empty suffix explicitly on single project match
  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core-k")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh single project match uses empty suffix" "::core:core-ktx" "$compadd_val"

  # 3. Upward settings.gradle discovery from deeply nested subdirectory
  output="$(run_zsh_complete "${support_dir}/xr/scenecore/scenecore/src" "../../../../gradlew :xr:sc")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh nested subdir upward discovery" "::xr:scenecore:" "$compadd_val"

  # 4. Flags: complete flag gets space suffix, '=' flag gets empty suffix
  output="$(run_zsh_complete "$support_dir" "./gradlew --str")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh complete flag gets space suffix" " :--strict" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew --max-w")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh flag ending in = gets empty suffix" ":--max-workers=" "$compadd_val"

  # 5. Mixed flags partition cleanly between empty suffix and space suffix
  output="$(run_zsh_complete "$support_dir" "./gradlew -Pandroidx.")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh mixed flags partition space and nospace" ":-Pandroidx.displayTestOutput=| :-Pandroidx.enableAffectedModuleDetection| :-Pandroidx.summarizeStderr| :-Pandroidx.validateNoUnrecognizedMessages| :-Pandroidx.verifyUpToDate| :-Pandroidx.useMaxDepVersions" "$compadd_val"

  # 6. Word 1 guard in Zsh
  output="$(run_zsh_complete "$support_dir" "./gradlew" 9 1)"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh word 1 returns no completions" "" "$compadd_val"

  # 7. Nested playground-projects and non-AndroidX repo call _default
  output="$(run_zsh_complete "${support_dir}/playground-projects/activity-playground/app" "./gradlew :core:")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh playground-projects calls _default" "1" "$default_val"

  output="$(run_zsh_complete "${support_dir}/playground-projects/kts-only/app" "./gradlew :core:")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh nested settings.gradle.kts calls _default" "1" "$default_val"

  output="$(run_zsh_complete "${tmp_root}/other-gradle-repo" "./gradlew f")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh non-AndroidX repo calls _default" "1" "$default_val"

  # 8. Zsh --tests class, method, and -U short-name fallback
  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests ")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh --tests collapses shared package prefix with empty suffix" ":androidx.xr.scenecore." "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests=androidx.xr.scenecore.AlphaTest.alphaO")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh --tests= method completion uses space suffix" " :--tests=androidx.xr.scenecore.AlphaTest.alphaOne" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests Gamma")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh --tests short class name passes -U to compadd" "U:androidx.xr.scenecore.sub.GammaTest" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:test --tests AlphaTest#alphaO")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh --tests simple class #method completion uses space suffix" " :AlphaTest#alphaOne" "$compadd_val"

  # 9. Zsh task completion across project skeleton types and suffixes
  output="$(run_zsh_complete "$support_dir" "./gradlew doc")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh unqualified base task doc uses space suffix" ":docs|:docs-tip-of-tree" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :bO")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh root :bO tasks use space suffix" " ::bOS" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :docs-tip-of-tree:")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh docs project tasks" " ::docs-tip-of-tree:bOS| ::docs-tip-of-tree:buildOnServer| ::docs-tip-of-tree:clean| ::docs-tip-of-tree:dependencies| ::docs-tip-of-tree:docs| ::docs-tip-of-tree:help| ::docs-tip-of-tree:projects| ::docs-tip-of-tree:tasks" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:integration-tests:testapp:installD")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh android_app installD tasks" " ::core:core:integration-tests:testapp:installDebug| ::core:core:integration-tests:testapp:installDebugAndroidTest" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh mixed subprojects and tasks use empty suffix" "::core:core:assemble|::core:core:assembleAndroidTest|::core:core:assembleRelease|::core:core:bOS|::core:core:build|::core:core:buildOnServer|::core:core:bundleReleaseAar|::core:core:check|::core:core:checkApi|::core:core:checkResourceApi|::core:core:clean|::core:core:compileReleaseAndroidTestSources|::core:core:compileReleaseSources|::core:core:connectedAndroidTest|::core:core:connectedCheck|::core:core:connectedReleaseAndroidTest|::core:core:dependencies|::core:core:ftlmediumphoneapi35releaseAndroidTest|::core:core:ftlmediumphoneapi37releaseAndroidTest|::core:core:generateApi|::core:core:generatePomFileForMavenPublication|::core:core:help|::core:core:integration-tests:|::core:core:javaFormat|::core:core:ktCheck|::core:core:ktFormat|::core:core:lint|::core:core:lintRelease|::core:core:projects|::core:core:publish|::core:core:publishToMavenLocal|::core:core:runErrorProneRelease|::core:core:tasks|::core:core:test|::core:core:testReleaseUnitTest|::core:core:updateApi|::core:core:updateApiLintBaseline|::core:core:verifyDependencyVersions" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :kmp:kmp-lib:checkA")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh kmp checkA tasks" " ::kmp:kmp-lib:checkAbiNative| ::kmp:kmp-lib:checkAbiRelease| ::kmp:kmp-lib:checkApi" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :compose:ui:")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh container project without build.gradle mixes tasks and subproject with empty suffix" "::compose:ui:help|::compose:ui:projects|::compose:ui:tasks|::compose:ui:ui" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :compose:ui:h")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh container project single task uses space suffix" " ::compose:ui:help" "$compadd_val"

  # 10. Zsh -Pandroid.testInstrumentationRunnerArguments.* completion
  output="$(run_zsh_complete "$support_dir" "./gradlew -Pandroid.")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh -Pandroid. completes runner base prefix with empty suffix" ":-Pandroid.testInstrumentationRunnerArguments." "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.package=")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh runner package completion" ":-Pandroid.testInstrumentationRunnerArguments.package=androidx.xr.scenecore" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=DevicePanelTest#ren")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh runner #method completion uses space suffix" " :-Pandroid.testInstrumentationRunnerArguments.class=DevicePanelTest#rendersPanel" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.size=m")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh runner size completion uses space suffix" " :-Pandroid.testInstrumentationRunnerArguments.size=medium" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:scenecore:scenecore:connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=androidx.xr.scenecore.DevicePanelTest,Java")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh runner comma list short-name passes -U to compadd" "U:-Pandroid.testInstrumentationRunnerArguments.class=androidx.xr.scenecore.DevicePanelTest,androidx.xr.scenecore.JavaSmokeTest" "$compadd_val"

  # 11. Zsh shell operators (`>`, `&&`, `;`, `|`): redirection and command chaining
  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test > ")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh redirect > calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test > set")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh redirect > file prefix calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test >set")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh redirect >file (no space) calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test >> set")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh append redirect >> calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test 2> set")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh stderr redirect 2> calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test > out.txt --str")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh resumes gradlew completion after finished redirect" " :--strict" "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test && ")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh && calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test && ls set")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh && non-gradlew command calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test ; ls set")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh ; non-gradlew command calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test | tee set")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh | non-gradlew command calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test && ./gradlew :core:co")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh && chained ./gradlew completes project" ":core:core|:core:core-ktx" "$(printf '%s' "$compadd_val" | sed 's/^://; s/|:/|/g')"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test ; ./gradlew :core:co")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh ; chained ./gradlew completes project" ":core:core|:core:core-ktx" "$(printf '%s' "$compadd_val" | sed 's/^://; s/|:/|/g')"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test | ./gradlew :core:co")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh | chained ./gradlew completes project" ":core:core|:core:core-ktx" "$(printf '%s' "$compadd_val" | sed 's/^://; s/|:/|/g')"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test > out.txt && ./gradlew :core:co")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh redirect followed by && ./gradlew completes project" ":core:core|:core:core-ktx" "$(printf '%s' "$compadd_val" | sed 's/^://; s/|:/|/g')"

  output="$(run_zsh_complete "$support_dir" "./gradlew :core:core:test && ./gradlew :core:core:test > set")"
  default_val="$(printf '%s\n' "$output" | sed -n 's/^DEFAULT=//p')"
  assert_eq "zsh chained ./gradlew with > redirect calls _default" "1" "$default_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:compose:compose:compose-samples:test && ./gradlew :xr:scenecore:scenecore:test --tests ")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh && scopes --tests project resolution to active command" ":androidx.xr.scenecore." "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:compose:compose:compose-samples:test ; ./gradlew :xr:scenecore:scenecore:test --tests ")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh ; scopes --tests project resolution to active command" ":androidx.xr.scenecore." "$compadd_val"

  output="$(run_zsh_complete "$support_dir" "./gradlew :xr:compose:compose:compose-samples:test | ./gradlew :xr:scenecore:scenecore:test --tests ")"
  compadd_val="$(printf '%s\n' "$output" | sed -n 's/^COMPADD=//p')"
  assert_eq "zsh | scopes --tests project resolution to active command" ":androidx.xr.scenecore." "$compadd_val"

  export HOME="$saved_home"
}

main() {
  local mode="${1:-all}"

  if [[ "$mode" == "--bash-only" ]]; then
    TMP_ROOT="$(mktemp -d)"
    trap cleanup EXIT
    setup_fixture "$TMP_ROOT"
    run_bash_suite "$TMP_ROOT"
    printf 'Bash results: %d passed, %d failed\n' "$PASS_COUNT" "$FAIL_COUNT"
    [[ "$FAIL_COUNT" -eq 0 ]]
    return $?
  fi

  if [[ "$mode" == "--zsh-only" ]]; then
    TMP_ROOT="$(mktemp -d)"
    trap cleanup EXIT
    setup_fixture "$TMP_ROOT"
    run_zsh_suite "$TMP_ROOT"
    printf 'Zsh results: %d passed, %d failed\n' "$PASS_COUNT" "$FAIL_COUNT"
    [[ "$FAIL_COUNT" -eq 0 ]]
    return $?
  fi

  local overall_status=0

  printf 'Checking syntax...\n'
  if bash -n "$COMPLETION_SCRIPT"; then
    printf '  PASS: bash -n gradlew-completion.sh\n'
  else
    printf '  FAIL: bash -n gradlew-completion.sh\n' >&2
    overall_status=1
  fi

  if command -v zsh >/dev/null 2>&1; then
    if zsh -n "$COMPLETION_SCRIPT"; then
      printf '  PASS: zsh -n gradlew-completion.sh\n'
    else
      printf '  FAIL: zsh -n gradlew-completion.sh\n' >&2
      overall_status=1
    fi
  fi

  if command -v shellcheck >/dev/null 2>&1; then
    if shellcheck "$COMPLETION_SCRIPT" "$0"; then
      printf '  PASS: shellcheck\n'
    else
      printf '  FAIL: shellcheck\n' >&2
      overall_status=1
    fi
  fi

  if ! bash "$0" --bash-only; then
    overall_status=1
  fi

  if command -v zsh >/dev/null 2>&1; then
    if ! zsh -f "$0" --zsh-only; then
      overall_status=1
    fi
  else
    printf 'SKIP: zsh not installed on PATH\n'
  fi

  return "$overall_status"
}

main "$@"
