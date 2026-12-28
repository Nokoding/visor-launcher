#!/usr/bin/env bash
# Compiles the pure logic classes and runs the JVM tests. Usage: link/tools/test.sh <org.json jar>
# Pure classes only (no Android imports). New pure classes must be added to the list below.
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
JSON="$1"
OUT="${LINK_TEST_OUT:-$HERE/build/test}"
rm -rf "$OUT"; mkdir -p "$OUT"
P="$HERE/src/com/nokoding/visorlink"
javac -encoding UTF-8 -Xlint:all -Werror -cp "$JSON" -d "$OUT" \
  "$P/Token.java" "$P/Code.java" "$P/Address.java" "$P/DeepLink.java" "$P/LinkResult.java" "$P/NoteInput.java" "$P/DiscordGuess.java" \
  "$P/NoteRules.java" "$P/Payload.java" "$P/Dedupe.java" "$P/Http.java" "$P/TvClient.java" \
  "$P/adb/Spake2.java" "$P/adb/AndroidPubkey.java" "$P/adb/AdbKeys.java" "$P/adb/PairingClient.java" \
  "$P/adb/AdbMessage.java" "$P/adb/AdbSession.java" "$P/adb/AdbTlsContext.java" \
  "$P/TerminalBuffer.java" "$P/CommandHistory.java" "$P/AdbInput.java" "$P/OverlayMerge.java" "$P/SetupLists.java" "$P/SetupRunner.java" \
  "$P/PackLimits.java" "$P/AudioPlan.java" "$P/PcmConvert.java" "$P/ImagePlan.java" "$P/TvState.java" "$P/PackReply.java" "$P/SendPlan.java" "$P/PackLibrary.java" "$P/PackClient.java" "$P/PackSender.java" \
  "$P/OneTap.java" "$P/AdbTrouble.java" "$P/AdbRun.java" "$P/AdbLink.java" "$HERE/tests/AdbStopTests.java" "$P/ZipPeek.java" "$P/ZipShare.java" "$P/ZipBox.java" \
  "$P/SpotPkce.java" "$P/SpotApp.java" "$P/SpotSeal.java" "$P/AlexaSpeech.java" "$P/AlexaQueue.java" "$P/AlexaPeople.java" "$P/AlexaRules.java" "$P/AlexaClient.java" "$HERE/tests/AlexaTests.java" "$P/SpotLogin.java" \
  "$P/MusicApps.java" "$P/MusicSnap.java" "$P/MusicPlan.java" "$P/MusicFeed.java" \
  "$P/NavState.java" "$P/Motion.java" "$P/RateWindow.java" "$P/LatencyStats.java" "$P/AddressCache.java" "$P/WarmHttp.java" "$P/SendFlow.java" \
  "$P/KeyBox.java" "$P/AesGcmBox.java" \
  "$P/Knocks.java" "$P/SpotAsk.java" "$P/ReplyModel.java" "$P/ReplyBook.java" "$P/ReplyRelay.java" "$P/PollPlan.java" "$P/AppRules.java" \
  "$P/CtlWire.java" "$P/CtlMsg.java" "$P/CtlKeys.java" "$P/TypedText.java" "$P/Pointer.java" "$P/ScreenAxes.java" "$P/AutoKeyboard.java" "$P/TrackGestures.java" "$P/CtlOutbox.java" "$P/CtlAsk.java" "$P/CtlClient.java" "$P/IconSet.java" "$HERE/tests/CtlTests.java" \
  "$P/NetGuard.java" "$P/Upstream.java" "$P/Hls.java" "$P/WebRelay.java" "$P/WebFind.java" "$P/WebProbe.java" "$P/AdBlock.java" "$P/WebAddress.java" "$HERE/tests/WebTests.java" \
  "$P/PlayFile.java" "$P/PlayLink.java" "$P/PlayServer.java" "$P/PlayHttp.java" "$P/PlayAsk.java" "$HERE/tests/PlayTests.java" \
  "$P/ReleasePick.java" "$P/UpdateLines.java" "$P/UpdateNet.java" "$P/KeepApks.java" "$P/LogRing.java" \
  "$P/Menus.java" "$P/Steps.java" "$P/StepClient.java" "$P/StepRunner.java" "$P/MsIcon.java" "$HERE/tests/StepTests.java" \
  "$HERE/tests/ReplyTests.java" "$HERE/tests/UpdateTests.java" \
  "$HERE/tests/LatencyTests.java" "$HERE/tests/VaultTests.java" \
  "$HERE/tests/LinkTests.java" "$HERE/tests/AdbTests.java" "$HERE/tests/AdbUiTests.java" "$HERE/tests/PackTests.java" "$HERE/tests/ZipTests.java" "$HERE/tests/MusicTests.java" "$HERE/tests/SpotTests.java" "$HERE/tests/MenuTests.java"
java -cp "$OUT:$JSON" com.nokoding.visorlink.LinkTests
java -cp "$OUT:$JSON" com.nokoding.visorlink.LatencyTests
java -cp "$OUT:$JSON" com.nokoding.visorlink.ReplyTests
java -Dlink.root="$HERE" -cp "$OUT:$JSON" com.nokoding.visorlink.UpdateTests
(cd "$HERE/.." && java -Dlink.root="$HERE" -cp "$OUT:$JSON" com.nokoding.visorlink.VaultTests)
java -cp "$OUT:$JSON" com.nokoding.visorlink.adb.AdbTests
java -cp "$OUT:$JSON" com.nokoding.visorlink.AdbUiTests
java -cp "$OUT:$JSON" com.nokoding.visorlink.AdbStopTests
(cd "$HERE/.." && java -Dlink.root="$HERE" -cp "$OUT:$JSON" com.nokoding.visorlink.PackTests)
java -cp "$OUT:$JSON" com.nokoding.visorlink.ZipTests
java -cp "$OUT:$JSON" com.nokoding.visorlink.MusicTests
java -Dlink.root="$HERE" -cp "$OUT:$JSON" com.nokoding.visorlink.SpotTests
java -Dlink.root="$HERE" -cp "$OUT:$JSON" com.nokoding.visorlink.AlexaTests
java -Dlink.root="$HERE" -cp "$OUT:$JSON" com.nokoding.visorlink.CtlTests
java -cp "$OUT:$JSON" com.nokoding.visorlink.PlayTests
java -Dlink.root="$HERE" -cp "$OUT:$JSON" com.nokoding.visorlink.WebTests
java -cp "$OUT:$JSON" com.nokoding.visorlink.StepTests
java -cp "$OUT:$JSON" com.nokoding.visorlink.MenuTests
