#!/usr/bin/env bash
# PostToolUse hook (Edit|Write): formats the touched Kotlin file with ktlint, then reports
# whatever it could not fix. Exit code 2 hands the report back to Claude.
set -uo pipefail

payload="$(cat)"
if command -v jq >/dev/null 2>&1; then
    file="$(printf '%s' "$payload" | jq -r '.tool_input.file_path // empty')"
else
    file="$(printf '%s' "$payload" | python3 -c 'import json,sys; print(json.load(sys.stdin).get("tool_input",{}).get("file_path",""))')"
fi

case "$file" in
    *.kt | *.kts) ;;
    *) exit 0 ;;
esac
[ -f "$file" ] || exit 0

root="${CLAUDE_PROJECT_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
cd "$root" || exit 0

if ! report="$("$root/scripts/ktlint" --format --relative "$file" 2>&1)"; then
    printf 'ktlint: %s\n%s\n' "$file" "$report" >&2
    exit 2
fi
exit 0
