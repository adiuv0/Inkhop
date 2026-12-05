#!/usr/bin/env sh
set -eu
script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
scratch=$(mktemp -d)
plugin=$scratch/.obsidian/plugins/supernote
backup=$scratch/.obsidian/linkbridge-backups/supernote-test
mkdir -p "$plugin" "$backup"
for name in main.js manifest.json styles.css; do
    printf 'new-%s' "$name" > "$plugin/$name"
    printf 'old-%s' "$name" > "$backup/$name"
done
printf '{"current":true}' > "$plugin/data.json"
printf '{"old":true}' > "$backup/data.json"
sh "$script_dir/obsidian-compatibility/restore-previous-obsidian-plugin.sh" "$scratch"
for name in main.js manifest.json styles.css; do
    [ "$(cat "$plugin/$name")" = "old-$name" ]
done
[ "$(cat "$plugin/data.json")" = '{"current":true}' ]
mv "$backup/styles.css" "$backup/styles.missing"
printf 'must-stay' > "$plugin/main.js"
if sh "$script_dir/obsidian-compatibility/restore-previous-obsidian-plugin.sh" "$scratch"; then exit 1; fi
[ "$(cat "$plugin/main.js")" = 'must-stay' ]
printf 'PASS: restore preserves settings and rejects incomplete backups.\n'
