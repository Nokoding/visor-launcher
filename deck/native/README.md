# The native half of the AirPlay receiver

Everything here becomes one library, `libdeckair.so` (32 bit ARM, about 340 KB), built by
`build-native.sh` with the Android NDK (r27d). `../tools/build.sh` calls it. The public build
(`VISOR_NET=0`) leaves it out.

## What is vendored

| Folder | From | Version | Licence |
|---|---|---|---|
| `uxplay/` | github.com/FDH2/UxPlay, `lib/` | master 026f9ba (Dec 2026, 1.74 in progress) | GPLv3 (`uxplay/LICENSE`); most of `lib/` is LGPL 2.1+, playfair is GPL (`playfair/LICENSE.md`), llhttp is MIT |
| `libplist/` | github.com/libimobiledevice/libplist | 2.7.0 | LGPL 2.1+ |
| `mbedtls/` | github.com/Mbed-TLS/mbedtls (only the files used) | 3.6.4 | Apache 2.0 or GPL 2+ |
| `monocypher/` | github.com/LoupVaillant/Monocypher | 4.0.2 | BSD 2 clause or CC0 |
| `alac/` | github.com/macosforge/alac (decoder only) | c38887c | Apache 2.0 |

UxPlay master was taken over the v1.73.7 release because master has later security hardening for
requests coming from the local network.

Changes to vendored code: `uxplay/lib/crypto.c` is removed (it needs OpenSSL), UxPlay's `dns_sd/`
and `mdnsd/` are not copied, `alac/ALACDecoder.cpp` has two bounds checks marked `Deck:`
(one is CVE-2021-0674), and `uxplay/lib/raop_rtp_mirror.c` reports a changed picture size again when a
rotated sender sends new parameter sets (marked `Deck:`).

## Deck's own code (`glue/`, GPLv3)

- `air_jni.c`: the bridge to `com.nokoding.deck.AirNative`.
- `air_crypto.c`: UxPlay's `crypto.h` on mbedTLS and Monocypher.
- `ossl_compat.*`: the handful of OpenSSL names that UxPlay's SRP and FairPlay files call.
- `air_dnssd.c`: builds the mDNS TXT records; Java registers them with `NsdManager`.
- `air_alac.cpp`: a C face for the ALAC decoder, used only when the box has none.

The idea of running UxPlay's library behind JNI on Android was checked against
github.com/jqssun/android-airplay-server (GPLv3). No code was copied from it.

## Test

`test/run-host-test.sh` builds this for the PC and drives it with a pretend sender: pairing with and
without the on screen code, FairPlay setup, stream setup, metadata, volume and the video controls.
It does not send encrypted audio or video, only the unencrypted parameter sets of a mirror. No Apple
device has been tried against the host build.
