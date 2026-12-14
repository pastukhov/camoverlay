#!/usr/bin/env bash
# Called with a full checkout of main. Print only a tag ready for dispatch.
set -euo pipefail

latest=${1:?Expected latest published tag}
version="$(dirname -- "$0")/version.sh"
"$version" "$latest" >/dev/null
base=$(git rev-parse "refs/tags/$latest^{commit}")
git merge-base --is-ancestor "$base" HEAD
changes=$(git rev-list --first-parent --reverse "$base..HEAD" -- \
  {android,remote}/{src,res,assets,AndroidManifest.xml,build.sh} remote/dependencies.sh release/version.sh)
commit=${changes%%$'\n'*}
[[ -n $commit ]] || exit 0

IFS=. read -r major minor patch <<<"${latest#v}"
# Advance to the next representable Android version at a component boundary.
if (( ++patch > 999 )); then
  patch=0
  if (( ++minor > 999 )); then
    minor=0
    (( ++major ))
  fi
fi
tag="v$major.$minor.$patch"
"$version" "$tag" >/dev/null
ref="refs/tags/$tag"
if git show-ref --verify --quiet "$ref"; then
  if [[ $(git rev-parse "$ref^{commit}") != "$commit" ]]; then
    echo "Conflicting release tag $tag" >&2
    exit 1
  fi
  # A failed build waits for a manual retry instead of signing every 20 minutes.
  [[ ${GITHUB_EVENT_NAME:-} == workflow_dispatch ]] || exit 0
else
  git push origin "$commit:$ref" >&2
fi
printf '%s\n' "$tag"
