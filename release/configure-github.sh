#!/usr/bin/env bash
# Run with repository Administration: write from a reviewed checkout.
set -euo pipefail

repo=pastukhov/camoverlay
file="$(dirname -- "$0")/../.github/main-rules.json"
name=$(jq -er .name "$file")
rulesets=$(gh api --paginate "repos/$repo/rulesets?includes_parents=false")
id=$(jq -sr --arg name "$name" '
  [ .[][] | select(.name == $name) | .id ] |
  if length > 1 then error("Ambiguous ruleset name") else .[0] // empty end
' <<<"$rulesets")
if [[ -z $id ]]; then
  gh api -X POST "repos/$repo/rulesets" --input "$file" --jq .id
else
  gh api -X PUT "repos/$repo/rulesets/$id" --input "$file" --jq .id
fi
gh api -X PATCH "repos/$repo" -F allow_auto_merge=true --jq .allow_auto_merge | grep -Fx true
gh api "repos/$repo/rules/branches/main" --jq '.[].type'
