#!/usr/bin/env bash
# Exercise signing on disposable copies. Never upload the test key or signed copies.
set -euo pipefail
tools="$ANDROID_HOME/build-tools/34.0.0"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
export TEST_PASSWORD
TEST_PASSWORD=$(openssl rand -hex 24)
keytool -genkeypair -keystore "$tmp/test.p12" -storepass:env TEST_PASSWORD \
  -alias test -keyalg RSA -keysize 2048 -validity 1 -dname CN=Test
for app in TV Remote; do
  apk="$1/CamOverlay-$app-unsigned.apk"
  unzip -tq "$apk"
  "$tools/zipalign" -c 4 "$apk"
  "$tools/aapt" dump badging "$apk" > "$tmp/meta"
  grep -q '^launchable-activity:' "$tmp/meta"
  if grep -q '^application-debuggable' "$tmp/meta"; then
    echo "$app is debuggable" >&2
    exit 1
  fi
  "$tools/aapt" dump permissions "$apk" | LC_ALL=C sort > "$tmp/permissions"
  diff -u "release/tests/$app.permissions" "$tmp/permissions"
  "$tools/apksigner" sign --ks "$tmp/test.p12" --ks-pass env:TEST_PASSWORD \
    --out "$tmp/$app.apk" "$apk"
  "$tools/apksigner" verify "$tmp/$app.apk"
done
