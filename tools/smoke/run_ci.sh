#!/usr/bin/env bash
# Called by the emulator action (which runs each line of an inline script separately).
set -euo pipefail
args=()
# Below Android 11 the photo picker falls back to the file browser, which looks different on every image.
if [ "$API_LEVEL" -ge 33 ]; then args+=(--upload); fi
python3 tools/smoke/smoke_test.py --apk "$APK" --out "screenshots/api-$API_LEVEL" "${args[@]}"
