#!/usr/bin/env bash
set -euo pipefail

ADB=/opt/homebrew/bin/adb
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools

usage() {
  echo "Usage: capture_parity.sh [-s SERIAL] <task-dir> <screen-name> <light|dark>" >&2
  exit 2
}

serial=""
if [[ ${1:-} == "-s" ]]; then
  [[ $# -ge 2 ]] || usage
  serial=$2
  shift 2
fi
[[ $# -eq 3 ]] || usage

task_dir=$1
screen_name=$2
appearance=$3
[[ $task_dir =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || usage
[[ $screen_name =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || usage
[[ $appearance == "light" || $appearance == "dark" ]] || usage

if [[ -z $serial ]]; then
  emulators=()
  while IFS= read -r emulator; do
    emulators+=("$emulator")
  done < <("$ADB" devices | awk '$1 ~ /^emulator-/ && $2 == "device" { print $1 }')
  [[ ${#emulators[@]} -eq 1 ]] || {
    echo "Expected exactly one running emulator; pass -s SERIAL." >&2
    exit 1
  }
  serial=${emulators[0]}
fi

[[ $serial == emulator-* ]] || {
  echo "Refusing serial '$serial': capture changes system settings and is emulator-only." >&2
  exit 1
}
[[ $("$ADB" -s "$serial" get-state 2>/dev/null) == "device" ]] || {
  echo "Emulator '$serial' is not ready." >&2
  exit 1
}

night=no
[[ $appearance == "dark" ]] && night=yes
"$ADB" -s "$serial" shell cmd uimode night "$night" >/dev/null
"$ADB" -s "$serial" shell settings put global sysui_demo_allowed 1
"$ADB" -s "$serial" shell am broadcast -a com.android.systemui.demo -e command enter >/dev/null
"$ADB" -s "$serial" shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1000 >/dev/null
"$ADB" -s "$serial" shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false >/dev/null
"$ADB" -s "$serial" shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 -e mobile hide >/dev/null
"$ADB" -s "$serial" shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false >/dev/null

output_dir="$(cd "$(dirname "$0")/.." && pwd)/verification/parity/$task_dir"
mkdir -p "$output_dir"
output="$output_dir/$screen_name-$appearance-android.png"
"$ADB" -s "$serial" exec-out screencap -p > "$output"
echo "$output"
