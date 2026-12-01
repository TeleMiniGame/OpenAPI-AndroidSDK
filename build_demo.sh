#!/usr/bin/env bash
# Build the customer demo with the Gradle wrapper shipped in this checkout.
set -euo pipefail
cd "$(dirname "$0")"
usage() {
  echo "Usage: bash build_demo.sh [-c] [-i] [-r] [-o]"
  echo "  -c clean demo outputs first  -i install on device (ANDROID_SERIAL supported)"
  echo "  -r release build             -o offline (requires cached dependencies)"
}
clean=0
install=0
variant=debug
options=()
while getopts ":ciroh" flag; do
  case "$flag" in
    c) clean=1 ;;
    i) install=1 ;;
    r) variant=release ;;
    o) options+=(--offline) ;;
    h) usage; exit 0 ;;
    *) usage >&2; exit 2 ;;
  esac
done
shift "$((OPTIND - 1))"
if (( $# )); then usage >&2; exit 2; fi

# Use the customer's JAVA_HOME or the java executable selected on PATH.
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) wrapper=(./gradlew.bat) ;;
  *) wrapper=(sh ./gradlew) ;;
esac
tasks=()
if (( clean )); then tasks+=(:demo:clean); fi
if [[ "$variant" = release ]]; then
  tasks+=(:demo:assembleRelease)
else
  tasks+=(:demo:assembleDebug)
fi
"${wrapper[@]}" "${options[@]}" "${tasks[@]}"

output="demo/build/outputs/apk/$variant"
apk="$output/demo-$variant.apk"
if [[ "$variant" = release && -f "$output/output-metadata.json" ]] &&
   grep -Fq '"demo-release-unsigned.apk"' "$output/output-metadata.json"; then
  apk="$output/demo-release-unsigned.apk"
fi
[[ -f "$apk" ]] || { echo "APK missing from $output" >&2; exit 1; }
echo "APK: $PWD/$apk"
if (( install )); then
  [[ "$apk" != *-unsigned.apk ]] || { echo "Configure release signing before installing." >&2; exit 1; }
  adb_bin=adb
  sdk_dir="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if ! command -v adb >/dev/null 2>&1 && [[ -n "$sdk_dir" ]]; then
    adb_bin="$sdk_dir/platform-tools/adb"
    [[ -x "$adb_bin" ]] || adb_bin="$adb_bin.exe"
  fi
  "$adb_bin" install -r "$apk"
fi
