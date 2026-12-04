#!/usr/bin/env bash
set -euo pipefail

BUNDLE_ID=com.shazlka.qiraat

usage() {
  echo "Usage: capture_parity_ios.sh [-u UDID] <task-dir> <screen-name> <light|dark> [-- extra launch args]" >&2
  exit 2
}

udid=""
if [[ ${1:-} == "-u" ]]; then
  [[ $# -ge 2 ]] || usage
  udid=$2
  shift 2
fi
[[ $# -ge 3 ]] || usage

task_dir=$1
screen_name=$2
appearance=$3
shift 3
[[ $task_dir =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || usage
[[ $screen_name =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || usage
[[ $appearance == "light" || $appearance == "dark" ]] || usage

# Arabic by default so both platforms are compared in the same language.
launch_args=(-app:language:v1 ar -AppleLanguages "(ar)")
if [[ $# -gt 0 ]]; then
  [[ $1 == "--" ]] || usage
  shift
  launch_args+=("$@")
fi

if [[ -z $udid ]]; then
  booted=()
  while IFS= read -r simulator; do
    booted+=("$simulator")
  done < <(xcrun simctl list devices booted | sed -nE 's/.*\(([0-9A-Fa-f-]{36})\) \(Booted\).*/\1/p')
  [[ ${#booted[@]} -eq 1 ]] || {
    echo "Expected exactly one booted iOS simulator; pass -u UDID." >&2
    exit 1
  }
  udid=${booted[0]}
fi

xcrun simctl list devices booted | grep -Fq "($udid) (Booted)" || {
  echo "'$udid' is not a booted iOS simulator." >&2
  exit 1
}
xcrun simctl get_app_container "$udid" "$BUNDLE_ID" app >/dev/null 2>&1 || {
  echo "Qiraat ($BUNDLE_ID) is not installed on simulator '$udid'." >&2
  exit 1
}

xcrun simctl ui "$udid" appearance "$appearance"
xcrun simctl status_bar "$udid" override \
  --time "2026-01-01T10:00:00.000+04:00" --batteryState charged --batteryLevel 100 \
  --wifiBars 3 --cellularBars 4
xcrun simctl terminate "$udid" "$BUNDLE_ID" >/dev/null 2>&1 || true
xcrun simctl launch "$udid" "$BUNDLE_ID" "${launch_args[@]}" >/dev/null
sleep 8

output_dir="$(cd "$(dirname "$0")/.." && pwd)/verification/parity/$task_dir"
mkdir -p "$output_dir"
output="$output_dir/$screen_name-$appearance-ios.png"
xcrun simctl io "$udid" screenshot "$output" >/dev/null
echo "$output"
