#!/usr/bin/env bash
set -euo pipefail
prepare=$(realpath "$(dirname -- "$0")/../prepare-release.sh")
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
cd "$tmp"
git init -q --bare origin.git
git init -q -b main project
cd project
git config user.email test@example.org
git config user.name test
git remote add origin ../origin.git
mkdir -p android/src remote/src
change() {
  echo change >> "$1"
  git add "$1"
  git commit -qm "$1"
}
change README.md
git tag v1.3.2
change android/README.md
[[ -z $(bash "$prepare" v1.3.2) ]]
change android/src/Main.java
first=$(git rev-parse HEAD)
change remote/src/Main.java
export GITHUB_EVENT_NAME=push
[[ $(bash "$prepare" v1.3.2) == v1.3.3 ]]
git fetch -q --tags origin
[[ $(git rev-parse v1.3.3) == "$first" ]]
export GITHUB_EVENT_NAME=schedule
[[ -z $(bash "$prepare" v1.3.2) ]]
export GITHUB_EVENT_NAME=workflow_dispatch
[[ $(bash "$prepare" v1.3.2) == v1.3.3 ]]
[[ $(bash "$prepare" v1.3.3) == v1.3.4 ]]
git fetch -q --tags origin
[[ $(git rev-parse v1.3.4) == "$(git rev-parse HEAD)" ]]
[[ -z $(bash "$prepare" v1.3.4) ]]
git tag v1.9.999 "$first"
[[ $(bash "$prepare" v1.9.999) == v1.10.0 ]]
git tag v2.0.0 "$first"
git tag v2.0.1 "$first"
if bash "$prepare" v2.0.0; then echo 'Accepted conflicting tag' >&2; exit 1; fi
echo 'Release queue checks passed'
