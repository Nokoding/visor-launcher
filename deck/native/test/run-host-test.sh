#!/usr/bin/env bash
# Builds the native AirPlay code for this PC and talks to it like a sender would.
# Needs a JDK, gcc, g++ and python3 with the 'cryptography' package. Usage: run-host-test.sh
set -euo pipefail
T=$(cd "$(dirname "$0")" && pwd)
D=$(cd "$T/../.." && pwd)
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT
"$D/native/build-native.sh" host "$W/lib/libdeckair.so"
javac -nowarn -d "$W/classes" "$D/src/com/nokoding/deck/AirNative.java" "$T/AirHostBridge.java" "$T/AirHostServer.java"
python3 -I -u "$T/client.py" "$W/classes" "$W/lib" "$W"
