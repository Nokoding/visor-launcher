#!/bin/bash
# Lets Apple's Icon Composer draw every .icon the way iOS does. Usage: render-icons.sh <folder>. Never fails the build.
mkdir -p "$1"
tool=$(find "$(xcode-select -p)/.." /Applications -path "*Icon Composer.app*" -name ictool 2>/dev/null | head -1)
[ -n "$tool" ] || find "$(xcode-select -p)/.." -iname "*icon*composer*" -maxdepth 6 2>/dev/null | head
echo "ictool: ${tool:-none}"
[ -n "$tool" ] || exit 0
"$tool" --help > "$1/ictool-help.txt" 2>&1
for icon in VisorLink/*.icon; do
  n=$(basename "$icon" .icon)
  for look in Default Dark ClearLight ClearDark TintedLight TintedDark; do
    "$tool" "$icon" --export-image --output-file "$1/$n-$look.png" --platform iOS --rendition $look --width 512 --height 512 --scale 1 >> "$1/log.txt" 2>&1 \
      || "$tool" "$icon" --export-preview iOS $look 512 512 1 "$1/$n-$look.png" >> "$1/log.txt" 2>&1 || true
  done
done
ls "$1"
