#!/usr/bin/env bash
# Make one debug signing key and store it as the repository secret
# DEBUG_KEYSTORE_BASE64, so every CI build is signed the same way and
# installs over the previous one on your phone.
#
# Needs: keytool (comes with any JDK) and the GitHub CLI (gh), signed in.
# Run once, from the repository root.
set -euo pipefail

repo="${1:-dfornika/ashby-homeostat-app}"
out="debug.keystore"

if [ -e "$out" ]; then
  echo "$out already exists; using it."
else
  keytool -genkeypair -v \
    -keystore "$out" \
    -storepass android -keypass android \
    -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US"
fi

base64 < "$out" | tr -d '\n' | gh secret set DEBUG_KEYSTORE_BASE64 --repo "$repo"
echo "Secret DEBUG_KEYSTORE_BASE64 set on $repo."
echo "Keep $out somewhere safe (it is gitignored) if you want local builds to match."
