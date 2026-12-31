#!/bin/sh
# Downloads the official Baritone API jar and refuses it if the checksum differs.
set -eu
cd "$(dirname "$0")/.."
jar=libs/baritone-api-fabric-1.11.2.jar
sum=4e9280be5ad5d1901026c4cca7cbdb76ccfedaea093f4d81625dbc36612cbc5c
mkdir -p libs
[ -f "$jar" ] || curl -sfL -o "$jar" "https://github.com/cabaletta/baritone/releases/download/v1.11.2/$(basename "$jar")"
echo "$sum  $jar" | sha256sum -c --quiet - || { rm -f "$jar"; exit 1; }
[ -f libs/nether-pathfinder-1.4.1.jar ] || unzip -q -j "$jar" META-INF/jars/nether-pathfinder-1.4.1.jar -d libs
