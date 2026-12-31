#!/bin/sh
# Runs the client game tests and shows only what matters. For use while developing: scripts/check.sh
cd "$(dirname "$0")/.."
timeout 290 docker compose run --rm dev scripts/client-test.sh 2>&1 | grep -E 'ALL GAME|PASSED|FAILED|went wrong'
grep -E -A3 '\.java:[0-9]+: error' build/client-test.log | head -20
grep -E -m1 -A8 '^java.lang.AssertionError' build/client-test.log | grep -v ALSA | cut -c1-900
