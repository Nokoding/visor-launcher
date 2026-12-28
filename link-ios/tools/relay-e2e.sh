#!/usr/bin/env bash
# The browser's relay end to end on a computer: a local web server that wants a cookie and a Referer, the relay as the app
# runs it, and ffprobe and ffmpeg as the TV's player. Needs Swift, python3, ffmpeg and openssl. Usage: link-ios/tools/relay-e2e.sh
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
W="$(mktemp -d)"; PIDS=()
trap 'kill "${PIDS[@]}" 2>/dev/null || true; rm -rf "$W"' EXIT
unset http_proxy https_proxy HTTP_PROXY HTTPS_PROXY ALL_PROXY all_proxy
BUILD="${BUILD:-$HERE/VisorCore/.build}"
swift build --build-tests --package-path "$HERE/VisorCore" --scratch-path "$BUILD" >"$W/build.log" 2>&1 || { tail -20 "$W/build.log"; exit 1; }
mkdir -p "$W/site/vod/lo" "$W/site/vod/hi" "$W/site/fmp4" "$W/site/live"
S="$W/site"; FF=(ffmpeg -hide_banner -loglevel error -y)
"${FF[@]}" -f lavfi -i testsrc2=size=640x360:rate=25 -f lavfi -i sine=frequency=440 -t 30 -c:v libx264 -g 50 -pix_fmt yuv420p -c:a aac -movflags +faststart "$S/film.mp4"
# AES-128 pieces behind a main playlist with two sizes
head -c 16 /dev/urandom > "$S/vod/enc.key"; printf '../enc.key\n%s\n' "$S/vod/enc.key" > "$W/keyinfo"
"${FF[@]}" -i "$S/film.mp4" -c copy -f hls -hls_time 4 -hls_playlist_type vod -hls_key_info_file "$W/keyinfo" -hls_segment_filename "$S/vod/hi/s%d.ts" "$S/vod/hi/index.m3u8"
"${FF[@]}" -i "$S/film.mp4" -vf scale=320:180 -c:v libx264 -g 50 -c:a aac -f hls -hls_time 4 -hls_playlist_type vod -hls_segment_filename "$S/vod/lo/s%d.ts" "$S/vod/lo/index.m3u8"
printf '#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=300000,RESOLUTION=320x180\nlo/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360\nhi/index.m3u8?token=a,b\n' > "$S/vod/master.m3u8"
# fragmented MP4 in one file, addressed by byte ranges
"${FF[@]}" -i "$S/film.mp4" -c copy -f hls -hls_time 4 -hls_playlist_type vod -hls_segment_type fmp4 -hls_flags single_file "$S/fmp4/index.m3u8"
"${FF[@]}" -i "$S/film.mp4" -c copy -f hls -hls_time 2 -hls_list_size 0 -hls_segment_filename "$S/live/s%d.ts" "$W/unused.m3u8"

serve() { python3 -I "$HERE/tools/e2e/origin.py" "$S" "$W/port$1" ${2:-} & PIDS+=($!); for _ in $(seq 50); do [ -s "$W/port$1" ] && return; sleep 0.1; done; exit 1; }
serve 1
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=localhost -addext subjectAltName=DNS:localhost -keyout "$W/key.pem" -out "$W/crt.pem" 2>/dev/null
cat "$W/key.pem" "$W/crt.pem" > "$W/both.pem"
serve 2 "$W/both.pem"
HTTP="http://localhost:$(cat "$W/port1")"; HTTPS="https://localhost:$(cat "$W/port2")"

FAILED=0
ok() { echo "  ok   $1"; }
no() { echo "  FAIL $1"; FAILED=1; }
# trusting the test certificate: it is laid over the system's list for the one test process only (Linux, root)
BUNDLE=/etc/ssl/certs/ca-certificates.crt
start() { # url, "trust" to have the relay trust the test certificate
    rm -f "$W/out" "$W/out.stop"
    local run=(swift test --skip-build --package-path "$HERE/VisorCore" --scratch-path "$BUILD" --filter RelayE2E)
    if [ "${2:-}" = trust ]; then run=(unshare -m sh -c 'mount --bind "$0" "$1" && shift && exec "$@"' "$W/crt.pem" "$BUNDLE" "${run[@]}"); fi
    VISOR_E2E_URL="$1" VISOR_E2E_OUT="$W/out" "${run[@]}" >"$W/test.log" 2>&1 & TP=$!; PIDS+=($TP)
    for _ in $(seq 300); do grep -qs '^url: ' "$W/out" && break; sleep 0.1; done
    URL="$(sed -n 's/^url: //p' "$W/out")"; [ -n "$URL" ] || { tail -20 "$W/test.log"; exit 1; }
    grep -E '^(found|plain):' "$W/out" | sed 's/^/  /'
}
stop() { touch "$W/out.stop"; wait $TP || { no "the relay test tool failed"; tail -20 "$W/test.log"; }; sed -n 's/^sent: /  bytes passed on: /p' "$W/out"; }
seconds() { ffprobe -v error -show_entries format=duration -of csv=p=0 "$1" | cut -d. -f1; }
decodes() { local e; e="$(timeout 90 ffmpeg -hide_banner -loglevel error "${@:2}" -i "$1" -f null - 2>&1)" || return 1; [ -z "$e" ] || { echo "$e" | head -5; return 1; }; }
frames() { timeout 90 ffmpeg -hide_banner -loglevel error "${@:2}" -i "$1" -map 0:v:0 -f framemd5 - 2>/dev/null | grep -vc '^#'; }

echo "without the relay the site refuses a player:"
if ffprobe -v error "$HTTP/film.mp4" >/dev/null 2>&1; then no "the site let a player in"; else ok "403 without cookie and Referer"; fi

echo "MP4 file:"; start "$HTTP/film.mp4"
[ "$(seconds "$URL")" = 30 ] && ok "ffprobe reads it, 30 seconds" || no "duration"
decodes "$URL" && ok "plays to the end without an error" || no "decode"
n=$(frames "$URL" -ss 20); [ "$n" -ge 248 ] && [ "$n" -le 252 ] && ok "seek to 20 s gives the last 10 s ($n frames)" || no "seek ($n)"
curl -s -r 100-199 "$URL" | cmp - <(dd if="$S/film.mp4" bs=1 skip=100 count=100 2>/dev/null) && ok "a byte range is the same bytes" || no "range"
curl -s "$URL" | cmp - "$S/film.mp4" && ok "the whole file is the same bytes" || no "whole file"
stop

echo "HLS, main playlist, two sizes, AES-128:"; start "$HTTP/vod/master.m3u8"
[ "$(seconds "$URL")" = 30 ] && ok "ffprobe reads it, 30 seconds" || no "duration"
n=$(frames "$URL"); [ "$n" = 750 ] && ok "all 750 frames of a variant decode" || no "frames ($n)"
timeout 90 ffmpeg -hide_banner -loglevel error -i "$URL" -map 0 -f null - && ok "every variant plays through" || no "variants"
# the same seek on the files themselves says what a right answer is
want=$(frames "$S/vod/master.m3u8" -allowed_extensions ALL -ss 20); n=$(frames "$URL" -ss 20)
[ "$want" -gt 0 ] && [ "$n" = "$want" ] && ok "seek to 20 s, $n frames left as from the files themselves" || no "seek ($n, files give $want)"
if curl -s "$URL" | grep -qE 'localhost|token='; then no "the site's addresses reach the TV"; else ok "the TV sees only the relay's names"; fi
stop

echo "HLS, fragmented MP4 by byte ranges:"; start "$HTTP/fmp4/index.m3u8"
n=$(frames "$URL"); [ "$n" = 750 ] && ok "all 750 frames" || no "frames ($n)"
stop

echo "live HLS, four pieces listed, new ones every 2 s:"; start "$HTTP/live/index.m3u8"
t0=$(date +%s); n=$(frames "$URL"); t1=$(date +%s)
[ "$n" -ge 650 ] && [ $((t1 - t0)) -ge 15 ] && ok "followed the list for $((t1 - t0)) s, $n frames" || no "live ($n frames in $((t1 - t0)) s)"
stop

echo "HTTPS site (certificate checked):"
if [ -f "$BUNDLE" ] && unshare -m true 2>/dev/null; then
    start "$HTTPS/vod/master.m3u8" trust
    n=$(frames "$URL"); [ "$n" = 750 ] && ok "all 750 frames over TLS" || no "frames ($n)"
    stop
else
    echo "  skip this computer cannot trust a test certificate for one process"
fi
echo "HTTPS site with a certificate nobody trusts:"; start "$HTTPS/film.mp4"
[ "$(curl -s -o /dev/null -w '%{http_code}' "$URL")" = 502 ] && ok "refused, nothing passed on" || no "bad certificate"
stop
[ $FAILED = 0 ] && echo "relay end to end: all passed" || { echo "relay end to end: FAILED"; exit 1; }
