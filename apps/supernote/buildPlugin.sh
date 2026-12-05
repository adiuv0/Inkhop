#!/usr/bin/env sh
set -eu
script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
if ! command -v pwsh >/dev/null 2>&1; then
    printf 'Install PowerShell 7 (pwsh) to use the shared, validated plugin packager.\n' >&2
    exit 1
fi
exec pwsh -NoProfile -File "$script_dir/buildPlugin.ps1" "$@"
