#!/bin/sh
# Runs the client game tests on a virtual display, inside the dev container.
# The log decides the result, not the exit code: Baritone 1.20.0 keeps threads alive after quitting,
# so Minecraft's shutdown watchdog always ends the process with an error.
# The time limit matters: a graphics failure opens an error box that nobody can click.
set -u
log=build/client-test.log
mkdir -p build
timeout "${TEST_TIMEOUT:-240}" xvfb-run -a ./gradlew --no-daemon runClientGameTest > "$log" 2>&1 &
run=$!
while kill -0 $run 2>/dev/null && ! grep -qE 'ALL GAME TESTS PASSED|Failed to create backend OpenGL' "$log"; do sleep 1; done
sleep 3 # let the game finish stopping
kill $run 2>/dev/null
grep -E 'PASSED|error:|Unexpected:|Failed to create|Timed out|went wrong|gametest.*(Exception|Error)|^Caused by' "$log" | sort -u | cut -c1-600 | head -80
grep -q 'ALL GAME TESTS PASSED' "$log" || exit 1
[ ! -e "$XDG_RUNTIME_DIR/minecraft-mcp.sock" ] || { echo 'FAILED: the socket outlived the game'; exit 1; }
