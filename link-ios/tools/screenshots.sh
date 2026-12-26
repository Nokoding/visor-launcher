#!/bin/bash
# Runs the app in the simulator and takes pictures, with made up data. Usage: screenshots.sh <app> <folder> <iphone|ipad|both>
# SHOTS says which: a list of tab:screen. Empty takes the ones below.
set -eu
app=$1 out=$2
mkdir -p "$out"
if [ -z "${SHOTS:-}" ]; then bash tools/render-icons.sh "$out/icons"; fi
all="new tv packs settings packs:pack packs:sounds tv:mouse tv:mousearrows tv:play tv:playing tv:playbrowser tv:playbrowserfound tv:playbrowserplaying tv:playbrowserlocked tv:playbrowsersettings tv:playbrowserproxy tv:playbrowseraddons tv:spotify tv:alerts tv:alerts2 tv:alerts3 tv:alerts4 settings:diagnostics settings:check settings:deckSetup settings:stepsfix settings:picture settings:report settings:tvpage settings:notifications settings:about settings:connection settings:icon settings:adb settings:setup settings:updates"
# no runtime given: simctl takes the newest one that fits the device
shoot() { # name, device type pattern
  local type id
  type=$(xcrun simctl list devicetypes -j | python3 -c 'import json,re,sys; t=[x for x in json.load(sys.stdin)["devicetypes"] if re.search(sys.argv[1],x["name"])]; print(t[-1]["identifier"])' "$2")
  id=$(xcrun simctl create "shot-$1" "$type")
  xcrun simctl bootstatus "$id" -b >/dev/null
  # the same clock and a full battery in every picture
  xcrun simctl status_bar "$id" override --time 9:41 --batteryState charged --batteryLevel 100 --dataNetwork wifi --wifiMode active --wifiBars 3 || true
  xcrun simctl install "$id" "$app"
  for mode in ${SHOTS:-$all}; do
    xcrun simctl terminate "$id" com.nokoding.visorlink 2>/dev/null || true
    if [ "$mode" = new ]; then xcrun simctl launch "$id" com.nokoding.visorlink; else xcrun simctl launch "$id" com.nokoding.visorlink --demo --tab "${mode%%:*}" --open "${mode#*:}"; fi
    sleep 8
    xcrun simctl io "$id" screenshot "$out/$1-${mode#*:}.png"
  done
  xcrun simctl shutdown "$id"
}
[ "$3" = ipad ] || shoot iphone '^iPhone 1[5-9]$'
[ "$3" = iphone ] || shoot ipad '^iPad Air 11-inch'
