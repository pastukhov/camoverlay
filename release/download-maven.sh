#!/usr/bin/env bash
# The caller verifies the pinned SHA-256 before using the downloaded jar.
set -euo pipefail
artifact=$1
output=$2
for base in https://repo.maven.apache.org/maven2 https://maven-central.storage-download.googleapis.com/maven2; do
  if curl --proto '=https' --connect-timeout 10 --max-time 60 -fsSL -o "$output" "$base/$artifact"; then
    exit 0
  fi
done
exit 1
