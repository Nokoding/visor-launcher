#!/usr/bin/env bash
# One script for a new TV, from a phone in Termux: pair, connect, install Visor, run every one-time adb step.
# It asks for things one after the other, in the order the TV shows them.
#
# Usage: bash install-all.sh [--apk FILE] [--tag vX.Y] [--saver-minutes N]
#
#   --apk FILE        install this APK file. Without it the script downloads the newest release of the public repository.
#   --tag vX.Y        which release to install. Default: the newest.
#   --saver-minutes N idle time before the screensaver starts, 1 to 120 (passed to setup-all.sh)
#
# Steps: 1 pair, 2 connect, 3 install, 4 the one-time grants (setup-all.sh), 4B optional: the power commands for the phone link
# (each one asked first), 5 optional: turn off Google TV's launcher.
# Step 5 only happens if you type YES, and only after Visor holds the Home role. No account or token is needed.
set -uo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
PUBLIC_REPO="${DECK_PUBLIC_REPO:-Nokoding/visor-launcher}"
API="${DECK_API:-https://api.github.com}"
PKG=com.nokoding.deck
GTV=com.google.android.apps.tv.launcherx

APK=""; TAG=""; MINUTES=""
die() { echo; echo "error: $*" >&2; exit 1; }
say() { echo "$*"; }
rule() { echo; echo "=================================================="; }

while [ $# -gt 0 ]; do
  case "$1" in
    --apk) [ $# -ge 2 ] || die "--apk needs a file"; APK="$2"; shift 2 ;;
    --tag) [ $# -ge 2 ] || die "--tag needs a release tag like v2.22"; TAG="$2"; shift 2 ;;
    --saver-minutes) [ $# -ge 2 ] || die "--saver-minutes needs a number"; MINUTES="$2"; shift 2 ;;
    -h|--help) sed -n 2,17p "$0"; exit 0 ;;
    *) die "unknown option: $1" ;;
  esac
done
[ -z "$APK" ] || [ -f "$APK" ] || die "APK not found: $APK"
[ -z "$TAG" ] || [[ "$TAG" =~ ^v[0-9][A-Za-z0-9._-]*$ ]] || die "--tag looks wrong: $TAG (example v2.22)"
[ -z "$MINUTES" ] || [[ "$MINUTES" =~ ^[0-9]{1,3}$ ]] || die "--saver-minutes must be a whole number from 1 to 120"
command -v adb >/dev/null 2>&1 || die "adb not found. In Termux run: pkg install -y android-tools curl jq"
[ -f "$HERE/setup-all.sh" ] || die "setup-all.sh is not next to this script"

# host:port, so nothing can sneak extra options into adb
valid_addr() { [[ "$1" =~ ^[A-Za-z0-9.-]+:[0-9]{1,5}$ ]]; }
valid_code() { [[ "$1" =~ ^[0-9]{6}$ ]]; }

# ask VAR "question" validator "what is wrong" -> keeps asking until the answer is valid
ask() {
  local __v="$1" q="$2" ok="$3" bad="$4" a
  while true; do
    read -r -p "$q " a || die "no input"
    a="${a//[$'\r\t ']/}"
    if "$ok" "$a"; then printf -v "$__v" '%s' "$a"; return 0; fi
    say "  That does not look right: $bad"
  done
}

say "Visor: one script for a new TV."
say "It asks for two addresses and a six digit code, one after the other."
say "Keep this phone and the TV on the same Wi-Fi."

# ---------------------------------------------------------------- 1 pair
rule
say "STEP 1 OF 5: PAIR WITH THE TV"
say
say "On the TV:"
say "  1. Settings, System, About. Press OK on the build entry seven times (developer mode)."
say "  2. Settings, System, Developer options. Turn on USB debugging and Wireless debugging."
say "  3. Open Wireless debugging, then choose 'Pair device with pairing code'."
say "  4. Leave that pop-up open. It shows a six digit code and an IP address with a port."
say
say "The pairing code runs out after about a minute, so type quickly."
say "If this phone is already paired with this TV, just press Enter on the first question."
say
read -r -p "Pairing IP address and port (like 192.168.1.50:41234), or Enter to skip: " PAIR || die "no input"
PAIR="${PAIR//[$'\r\t ']/}"
if [ -n "$PAIR" ]; then
  while ! valid_addr "$PAIR"; do
    say "  That does not look right: use the address from the pop-up, like 192.168.1.50:41234"
    read -r -p "Pairing IP address and port: " PAIR || die "no input"
    PAIR="${PAIR//[$'\r\t ']/}"
  done
  tries=0
  while true; do
    ask CODE "Six digit pairing code:" valid_code "it is exactly six digits."
    if adb pair "$PAIR" "$CODE"; then break; fi
    tries=$((tries + 1))
    if [ "$tries" -ge 3 ]; then die "pairing failed three times. Open 'Pair device with pairing code' on the TV again (the code changes), then run this script again."; fi
    say "Pairing did not work. The code or port may have changed. Look at the pop-up and try again."
    ask PAIR "Pairing IP address and port:" valid_addr "use the address from the pop-up, like 192.168.1.50:41234."
  done
else
  say "Skipping the pairing step."
fi

# ---------------------------------------------------------------- 2 connect
rule
say "STEP 2 OF 5: CONNECT"
say
say "On the TV, close the pairing pop-up. On the Wireless debugging screen, read the line"
say "'IP address & Port' near the top. It is NOT the pairing address. The port is different."
say
tries=0
while true; do
  ask TV "IP address and port from the Wireless debugging screen:" valid_addr "use the address at the top of the screen, like 192.168.1.50:37425."
  adb connect "$TV" >/dev/null 2>&1
  state="$(adb -s "$TV" get-state 2>/dev/null | tr -d '\r')"
  if [ "$state" = device ]; then say "Connected to $TV."; break; fi
  tries=$((tries + 1))
  say "Could not reach the TV at $TV."
  say "  - Is Wireless debugging on, and is the port the current one? (it changes after a TV reboot)"
  say "  - If the TV asks 'Allow debugging?', choose Always allow and OK."
  [ "$tries" -lt 3 ] || die "could not connect after three tries."
done
say
say "From here the script uses these two values for everything: the TV is $TV."

# ---------------------------------------------------------------- 3 install
rule
say "STEP 3 OF 5: INSTALL VISOR"
say
if [ -n "$APK" ]; then
  say "Installing $APK"
  adb -s "$TV" install -r "$APK" || die "the install failed (see the line above)."
else
  say "Using the newest release of $PUBLIC_REPO."
  command -v curl >/dev/null 2>&1 && command -v jq >/dev/null 2>&1 || die "curl and jq are needed. In Termux run: pkg install -y curl jq"
  tmp="$(mktemp -d)"
  rel="$(curl -fsSL "$API/repos/$PUBLIC_REPO/releases?per_page=20")" || die "could not read the release list from GitHub."
  # one release holds the TV app and Visor Link, so only the file named visor-launcher-v*.apk is taken
  if [ -n "$TAG" ]; then pick='select(.tag_name==$t)'; else pick='select(.draft==false and .prerelease==false)'; fi
  one="$(echo "$rel" | jq -c --arg t "$TAG" "[.[] | $pick | select(any(.assets[]?; .name|test(\"^visor-launcher-v.*[.]apk$\")))][0]")"
  [ -n "$one" ] && [ "$one" != null ] || die "no Visor Launcher APK found in the release list."
  name="$(echo "$one" | jq -r '[.assets[] | select(.name|test("^visor-launcher-v.*[.]apk$"))][0].name')"
  url="$(echo "$one" | jq -r --arg n "$name" '.assets[] | select(.name==$n) | .browser_download_url')"
  body="$(echo "$one" | jq -r '.body // ""' | tr -d '\r')"
  want="$(echo "$body" | awk -v f="$name" 'length($1)==64 && ($2==f || $2=="*"f) {print tolower($1); exit}')"
  curl -fsSL -o "$tmp/deck.apk" "$url" || die "the download failed."
  have="$(sha256sum "$tmp/deck.apk" | cut -d' ' -f1)"
  say "SHA-256 of the download: $have"
  if [ -n "$want" ] && [ "$want" != "$have" ]; then die "the SHA-256 does not match the release notes ($want). Not installing."; fi
  [ -n "$want" ] && say "It matches the release notes." || die "the release notes have no SHA-256 line for $name. Not installing."
  adb -s "$TV" install -r "$tmp/deck.apk" || die "the install failed."
  rm -rf "$tmp"
fi
pkgs="$(adb -s "$TV" shell pm list packages 2>/dev/null | tr -d '\r')"
grep -q "^package:$PKG\$" <<<"$pkgs" || die "Visor is not installed on the TV after the install step."
say "Visor is installed."
adb -s "$TV" shell am start -n "$PKG/.HomeActivity" >/dev/null 2>&1 || true

# ---------------------------------------------------------------- 4 grants
rule
say "STEP 4 OF 5: THE ONE-TIME GRANTS"
say
say "This runs setup-all.sh: usage access, the PS menu service (with Restricted settings allowed),"
say "display, the screensaver, making Visor the home app, and notification access"
say "and the TURN_SCREEN_ON appop for notes, and the REQUEST_INSTALL_PACKAGES appop"
say "for self updates. Every command is printed first. The power group is left for step 4B, which asks before each command."
say
bash "$HERE/setup-all.sh" "$TV" run --yes --skip power ${MINUTES:+--saver-minutes "$MINUTES"}
rc=$?
[ "$rc" = 0 ] || say "setup-all.sh reported a problem (see above). The rest of the steps below are still safe to run."

# ---------------------------------------------------------------- 4b power
rule
say "STEP 4B OF 5: OPTIONAL, KEEP THE PHONE LINK ANSWERING AFTER HOURS OF IDLE"
say
say "If you use Visor Link, a note can fail to wake the TV after the box has been off for hours. These three commands change how"
say "Android treats Visor's power use (Doze allowlist, background run, standby bucket). Read docs/link-keepalive.md first."
say "It asks before each one, and you can say no to any of them."
say
read -r -p "Look at them now? Type YES to see the first one, anything else to skip: " pw || pw=""
if [ "$pw" = YES ]; then
  bash "$HERE/setup-all.sh" "$TV" run --only power
else
  say "Skipped. You can do it later: bash setup-all.sh $TV run --only power"
fi

# ---------------------------------------------------------------- 5 launcher
rule
say "STEP 5 OF 5: OPTIONAL, TURN OFF GOOGLE TV'S LAUNCHER"
say
holder="$(adb -s "$TV" shell cmd role get-role-holders android.app.role.HOME 2>/dev/null | tr -d '\r')"
pkgs="$(adb -s "$TV" shell pm list packages 2>/dev/null | tr -d '\r')"
has_gtv=0; grep -q "^package:$GTV\$" <<<"$pkgs" && has_gtv=1
others="$(grep -i -E 'launcher|home' <<<"$pkgs" | grep -v "$GTV" | grep -v "$PKG" || true)"
say "Who holds Home now: ${holder:-unknown}"
if [ "$holder" != "$PKG" ]; then
  say "Visor does not hold Home, so this step is skipped."
elif [ "$has_gtv" = 0 ]; then
  say "This TV has no $GTV, so there is nothing for this script to turn off."
  [ -z "$others" ] || { say "Other launcher packages on it:"; echo "$others" | sed 's/^/  /'; }
else
  say "With Google TV's launcher on, the Home button can still open it. Turning it off makes Home always open Visor."
  say "Do this only if you are happy with Visor. Some boxes can need a factory reset if no launcher is left."
  [ -z "$others" ] || { say "Other launcher packages on this TV (left alone):"; echo "$others" | sed 's/^/  /'; }
  say
  read -r -p "Type YES to turn it off, anything else to skip: " yn || yn=""
  if [ "$yn" = YES ]; then
    bash "$HERE/setup-all.sh" "$TV" run --only home --disable-google-launcher --yes
  else
    say "Skipped. You can do it later: bash setup-all.sh $TV run --only home --disable-google-launcher"
  fi
fi

rule
say "DONE"
say
say "Press Home on the TV: Visor should open. Then unplug the TV for a few seconds and plug it back in, to check it starts into Visor."
say "Undo for the launcher step:  bash $HERE/setup-all.sh $TV undo --only home --restore-google-launcher --yes"
say "Everything the grants did:   bash $HERE/setup-all.sh $TV status"
exit 0
