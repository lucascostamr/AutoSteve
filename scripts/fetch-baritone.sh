#!/bin/sh
# Downloads the official Baritone API jar and refuses it if the checksum differs.
set -eu
cd "$(dirname "$0")/.."
jar=libs/baritone-api-fabric-1.20.0.jar
sum=49adfc063cfbfd0b6f08e9d814359807baa2d1768c0d39d6c5968268547cbca6
mkdir -p libs
[ -f "$jar" ] || curl -sfL -o "$jar" "https://github.com/cabaletta/baritone/releases/download/v1.20.0/$(basename "$jar")"
echo "$sum  $jar" | sha256sum -c --quiet - || { rm -f "$jar"; exit 1; }
