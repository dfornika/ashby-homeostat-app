#!/usr/bin/env bash
# Serves the release build of the web page, opens it in headless Chrome, and
# checks that the app drew it: the text, the typeset math and four dials.
set -euo pipefail

cd "$(dirname "$0")/../site"
python3 -m http.server 8765 >/dev/null 2>&1 &
server=$!
trap 'kill $server' EXIT
sleep 1

chrome=$(command -v google-chrome || command -v chromium || command -v chromium-browser)
log=$(mktemp)
dom=$("$chrome" --headless=new --disable-gpu --no-sandbox \
        --enable-logging=stderr --v=0 \
        --virtual-time-budget=5000 --dump-dom "http://localhost:8765/" 2>"$log")

fail() {
  echo "$1. Page started with:"
  head -c 3000 <<<"$dom"
  echo
  echo "Browser console:"
  grep -i 'console' "$log" | head -20 || true
  exit 1
}

for text in "The pocket homeostat" "Springs and coupling" "Ultrastability" \
            'class="katex"' 'class="sidenote"' "New wiring" "Full screen" "Principia Cybernetica"; do
  grep -qF -- "$text" <<<"$dom" || fail "Missing \"$text\""
done

dials=$(grep -oE 'class="dial[ "]' <<<"$dom" | wc -l)
[ "$dials" -eq 4 ] || fail "Expected 4 dials, found $dials"

echo "ok: the page drew its text, math and four dials"
