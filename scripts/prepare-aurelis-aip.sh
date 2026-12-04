#!/usr/bin/env bash
set -euo pipefail
tag=aurelis-intelligence-aip-26f4b2b8c93e
source=app/build/generated/aurelisIntelligence/assets/aurelis_models
hash=fca17685fb255607a516ba01dffcbcee278f768874ff923e13793cb73eac4979
target="$source/AurelisIntelligence.aip"
mkdir -p "$source"
if [[ -f "$target" ]] && printf '%s  %s\n' "$hash" "$target" | sha256sum --check --status; then exit 0; fi
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
gh release download "$tag" --repo ed0668822/Aurelis-Music --pattern AurelisIntelligence.aip --dir "$temp"
printf '%s  %s\n' "$hash" "$temp/AurelisIntelligence.aip" | sha256sum --check
test "$(wc -c < "$temp/AurelisIntelligence.aip")" -eq 152151410
mv -f "$temp/AurelisIntelligence.aip" "$target"
