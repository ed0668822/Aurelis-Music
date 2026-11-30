#!/usr/bin/env bash
# Run once per Canvas setting, using the same tracks and player gestures.
set -euo pipefail

mode=${1:-}
package=${2:-com.music.aurelis}
samples=${3:-30}
if [[ ! "$mode" =~ ^(on|off)$ || ! "$samples" =~ ^[1-9][0-9]*$ ]]; then
  echo "Usage: $0 on|off [package] [sample count]" >&2
  exit 2
fi

echo "elapsed_seconds,canvas,total_pss_kib,native_heap_pss_kib,graphics_pss_kib"
start=$SECONDS
for (( sample=0; sample<samples; sample++ )); do
  if ! adb shell pidof "$package" >/dev/null; then
    echo "Aurelis process disappeared during sample $sample" >&2
    exit 1
  fi
  adb shell dumpsys meminfo "$package" | awk -v t="$((SECONDS-start))" -v mode="$mode" '
    /TOTAL PSS:/ { total=$3 }
    /^[[:space:]]*Native Heap:/ { native=$3 }
    /^[[:space:]]*Graphics:/ { graphics=$2 }
    END {
      if (total !~ /^[0-9]+$/) exit 1
      printf "%d,%s,%s,%s,%s\n", t, mode, total, native, graphics
    }
  '
  if (( sample + 1 < samples )); then sleep 2; fi
done
