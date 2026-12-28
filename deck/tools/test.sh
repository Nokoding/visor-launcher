#!/usr/bin/env bash
# Compiles the pure logic classes and runs the JVM tests. Usage: tools/test.sh <org.json jar>
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
JSON="$1"
OUT="${DECK_TEST_OUT:-$HERE/build/test}"
rm -rf "$OUT"; mkdir -p "$OUT"
P="$HERE/src/com/nokoding/deck"
# The phone's own code, so both ends are tested against each other: LINK_SRC (the folder holding com/nokoding/visorlink),
# else ../link/src
L="${LINK_SRC:-$HERE/../link/src}"
L="$L/com/nokoding/visorlink"
LINKTESTS=()
if [ -f "$L/OneTap.java" ]; then
  LINKTESTS=("$HERE/tests/Tests253Link.java" "$HERE/tests/Tap253.java" "$L/OneTap.java" "$L/Http.java" "$L/Address.java" "$L/Token.java"
    "$L/adb/AdbKeys.java" "$L/adb/AndroidPubkey.java" "$L/adb/Spake2.java")
  if [ -f "$L/MusicFeed.java" ]; then
    LINKTESTS+=("$HERE/tests/Tests254Link.java" "$HERE/tests/Tap254.java" "$L/MusicFeed.java" "$L/MusicPlan.java" "$L/MusicSnap.java"
      "$L/WarmHttp.java" "$L/AddressCache.java")
  fi
  if [ -f "$L/SpotLogin.java" ]; then
    LINKTESTS+=("$HERE/tests/Tests255Link.java" "$HERE/tests/Tap255.java" "$L/SpotLogin.java" "$L/SpotSeal.java" "$L/SpotPkce.java")
  fi
  if [ -f "$L/Knocks.java" ]; then
    LINKTESTS+=("$HERE/tests/Tests257Link.java" "$HERE/tests/Tap257.java" "$L/Knocks.java" "$L/SpotAsk.java"
      "$L/ReplyRelay.java" "$L/ReplyModel.java" "$L/ReplyBook.java" "$L/Payload.java" "$L/NoteRules.java" "$L/NoteInput.java" "$L/DiscordGuess.java" "$L/AppRules.java")
  fi
else
  echo "NOTE: Visor Link sources not found, the phone to TV round trip tests are skipped"
fi
# 2.8 pure classes and their tests
X28=("$P/TaskList.java" "$P/KillCmd.java" "$P/ForceStopMatcher.java" "$P/DisplayRules.java" "$P/DisplayState.java" "$P/ProfileCmd.java"
  "$P/GameProfiles.java" "$P/GameBundle.java" "$P/ThemeSpec.java" "$P/ThemeStore.java" "$P/ProfileMachine.java" "$P/TouchVol.java" "$P/CcModel.java" "$P/CcLayout.java" "$P/CcPrefs.java"
  "$HERE/tests/Tests28A.java" "$HERE/tests/Tests28B.java" "$HERE/tests/Tests28C.java" "$HERE/tests/Guards28.java")
# 2.9 pure classes and their tests
X29=("$P/ComboTable.java" "$P/ComboGate.java" "$P/ComboLearn.java" "$P/TutorialModel.java" "$P/TutorialProgress.java" "$P/StickVol.java" "$P/HoldKey.java" "$P/PadOutline.java" "$P/PerfMode.java" "$P/GyroIntro.java"
  "$HERE/tests/Tests210.java" "$HERE/tests/Tests217.java" "$HERE/tests/Tests29A.java" "$HERE/tests/Tests29B.java" "$HERE/tests/Guards29.java")
# 2.27 ADB on the TV itself: pure classes and their tests
X227=("$P/SelfGrant.java" "$P/AdbDialogParse.java" "$P/AdbKeypad.java" "$P/AdbResult.java" "$P/AdbBridge.java" "$P/AdbBridgeStub.java" "$P/AdbBridges.java" "$P/AdbArgs.java"
  "$P/AdbLabLog.java" "$P/AdbIntents.java" "$P/AdbGuide.java" "$P/AdbLabState.java"
  "$HERE/tests/Tests227.java" "$HERE/tests/Tests227A.java" "$HERE/tests/Tests227B.java" "$HERE/tests/Tests227C.java"
  "$P/AdbKeypadLook.java" "$P/AdbMenuKey.java" "$P/AdbPairFlow.java" "$HERE/tests/Tests228Adb.java")
# 2.30 the adb client ported from the phone app, the setup list, the shell guard and the START PAIRING tail
X230=("$P/AdbCSpake.java" "$P/AdbCPubkey.java" "$P/AdbCKeys.java" "$P/AdbCMsg.java" "$P/AdbCTls.java" "$P/AdbCPair.java" "$P/AdbCConn.java" "$P/AdbCShell.java" "$P/AdbCClient.java"
  "$P/AdbSelf.java" "$P/AdbShellGuard.java" "$P/AdbSetupList.java" "$P/AdbSetupRun.java" "$P/AdbPairTail.java" "$P/AdbShellPresets.java"
  "$HERE/tests/Tests230.java" "$HERE/tests/Tests230A.java" "$HERE/tests/Tests230B.java" "$HERE/tests/Tests230C.java" "$HERE/tests/Tests230D.java")
# 2.31 software dim, idle dim and night light: pure classes and their tests
X231D=("$P/DimMath.java" "$P/DimSteps.java" "$P/DimFade.java" "$P/DimIdle.java" "$P/DimBusy.java" "$P/DimSchedule.java" "$P/DimConfig.java" "$P/DimHoldGate.java" "$P/DimStick.java" "$P/DimDedupe.java" "$P/NightColor.java" "$P/NightPlan.java" "$P/NightLadder.java" "$P/NightTest.java" "$HERE/tests/Tests259.java" "$P/AncsWire.java" "$P/AncsTest.java" "$HERE/tests/Tests261.java" "$P/AncsPlan.java" "$P/AncsSteps.java" "$P/NoteTwin.java" "$P/PanelMore.java" "$HERE/tests/Tests264.java" "$P/NoteClear.java" "$P/VmkWire.java" "$P/VmkHid.java" "$P/VmkInput.java" "$P/VmkLink.java" "$P/VmkDesk.java" "$P/VmkCheck.java" "$HERE/tests/Tests262.java" "$P/PtvWire.java" "$P/PtvList.java" "$P/PtvDesk.java" "$P/PtvMp4.java" "$P/PtvClipServer.java" "$HERE/tests/Tests263.java" "$P/PtvStop.java" "$P/VmkFocus.java" "$HERE/tests/Tests267.java"
  "$HERE/tests/Tests231Dim.java" "$HERE/tests/Tests231DimB.java" "$HERE/tests/Tests231CClear.java" "$HERE/tests/Tests231CClearB.java")
javac -encoding UTF-8 -Xlint:all -Werror -cp "$JSON" -d "$OUT" \
  "$P/Spring.java" "$P/FrameStats.java" "$P/PanModel.java" "$P/WheelMath.java" "$P/StickDial.java" \
  "$P/OrderList.java" "$P/InputMode.java" "$P/GyroFilter.java" "$P/Fmt.java" "$P/SoundMap.java" "$P/Synth.java" "$P/HapticPatterns.java" "$P/HumModel.java" "$P/PointerMath.java" \
  "$P/PackZip.java" "$P/Recents.java" "$P/VolumeMath.java" "$P/DeckCmd.java" "$P/IconPick.java" "$P/PlayerLeds.java" \
  "$P/PadTest.java" "$P/Confetti.java" "$P/Mat3D.java" "$P/Attitude.java" "$P/ControllerModel.java" "$P/ModelObj.java" "$P/VideoLimits.java" "$P/VideoMath.java" "$P/IconPacks.java" "$P/StickRoute.java" \
  "$P/TickScheduler.java" "$P/TextReveal.java" "$P/FlyoutAnim.java" "$P/AnimOption.java" "$P/AnimSpec.java" "$P/AnimConfig.java" \
  "$P/SensorClock.java" "$P/Stillness.java" "$P/GyroCal.java" "$P/GyroBias.java" "$P/AxisMap.java" "$P/CalCheck.java" \
  "$P/FrameGate.java" "$P/ChipFocus.java" "$P/PsGate.java" "$P/PsKill.java" "$P/PsRules.java" "$P/PsSetup.java" "$P/PsStick.java" \
  "$P/RevealPlan.java" "$P/RowFit.java" "$P/Marquee.java" "$P/RowHelp.java" \
  "$P/RemapKey.java" "$P/RemapAction.java" "$P/RemapTable.java" "$P/RemapGate.java" "$P/RemapLearn.java" "$P/RemapHold.java" \
  "$P/ClockFmt.java" "$P/WallpaperSpec.java" "$P/Wallpapers.java" "$P/WallpaperOptions.java" "$P/ParallaxMath.java" "$P/WallpaperMem.java" \
  "$P/AnimPlay.java" "$P/BurnIn.java" "$P/DreamRules.java" "$P/ScreensaverCmd.java" \
  "${X28[@]}" "${X29[@]}" "${X227[@]}" "${X230[@]}" "${X231D[@]}" \
  "$HERE/tests/Tests223.java" "$HERE/tests/Tests223A.java" "$HERE/tests/Tests223B.java" "$HERE/tests/Tests223C.java" "$HERE/tests/Tests223D.java" "$HERE/tests/Tests231A.java" "$HERE/tests/Tests231B.java" "$HERE/tests/Tests231C.java" "$HERE/tests/Tests231D.java" "$HERE/tests/Tests231E.java" \
  "$P/RemoteUi.java" "$P/RemoteCcKey.java" "$HERE/tests/Tests224.java" \
  "$P/InputEvidence.java" "$P/InputTrack.java" "$P/NoteModel.java" "$P/NoteRules.java" "$P/DiscordGuess.java" "$P/NoteGate.java" "$P/NoteLink.java" "$P/PairBook.java" "$P/NoteJson.java" "$P/NoteHttp.java" "$P/QrCode.java" "$P/NoteScene.java" "$P/SceneFade.java" "$P/NoteFlyout.java" "$P/ClockFont.java" "$P/NoteSoundFile.java" \
  "$P/UpdateModel.java" "$P/UpdateText.java" "$P/UpdateNet.java" "$P/UpdateNote.java" "$HERE/tests/Tests225.java" "$HERE/tests/Tests225B.java" \
  "$P/PackSlots.java" "$P/PackSniff.java" "$P/PackStore.java" "$P/PackRoutes.java" "$P/PackApply.java" "$HERE/tests/Tests226.java" \
  "$P/TransitionStyle.java" "$P/TransitionMath.java" "$P/TransitionTiles.java" "$P/TransitionGlitch.java" "$P/TransitionRain.java" "$P/TransitionRun.java" "$P/ExpandKey.java" "$P/KeyTrace.java" "$P/RemoteMenuFlow.java" \
  "$P/TransitionTiming.java" "$P/TransitionTimingGate.java" "$HERE/tests/Tests231T.java" "$HERE/tests/Tests231TA.java" \
  "$HERE/tests/Tests228.java" "$HERE/tests/Tests228A.java" "$HERE/tests/Tests228B.java" "$HERE/tests/Tests228C.java" "$HERE/tests/Tests228D.java" "$HERE/tests/Tests228E.java" "$P/RemoteSideNav.java" \
  "$P/LinkLogRing.java" "$P/LinkLogFmt.java" "$P/LinkLogStore.java" "$P/LinkLatency.java" "$P/LinkLogGate.java" "$P/WakeVerify.java" "$P/LinkKeepPlan.java" "$HERE/tests/Tests229.java" "$HERE/tests/Tests229A.java" \
  "$P/DreamExitPlan.java" "$P/DreamExitRun.java" "$P/DreamHandoff.java" "$P/HomeFadeRun.java" "$P/NoteDecision.java" "$P/SceneSource.java" "$P/SceneHandoffPlan.java" "$HERE/tests/Tests232A.java" "$HERE/tests/Tests232B.java" "$HERE/tests/Tests232C.java" \
  "$P/TabWrap.java" "$HERE/tests/Tests233A.java" \
  "$P/FlyoutArrowPlan.java" "$P/FlyoutArrowTiming.java" "$HERE/tests/Tests234A.java" "$HERE/tests/Tests234B.java" \
  "$P/KnobMath.java" "$P/MeterMath.java" "$P/FlyoutMap.java" "$P/CrossText.java" \
  "$P/CloseAll.java" "$P/RadioPlan.java" "$P/BatteryAlert.java" "$HERE/tests/Tests235A.java" "$HERE/tests/Tests235B.java" \
  "$P/SetupMap.java" "$P/UpdatePing.java" "$P/AdbReconnect.java" "$HERE/tests/Tests236A.java" "$HERE/tests/Tests237A.java" \
  "$P/DreamExitMode.java" "$P/HandoffSlot.java" "$P/DreamShotPlan.java" "$P/ShotRun.java" "$HERE/tests/Tests233B.java" "$HERE/tests/Tests233C.java" \
  "$P/VoiceReply.java" "$P/VoiceHint.java" "$P/DiscordLayout.java" "$P/ReplyOutbox.java" "$HERE/tests/Tests238A.java" "$HERE/tests/Tests238B.java" "$HERE/tests/Tests239A.java" "$HERE/tests/Tests240A.java" "$HERE/tests/Tests240B.java" \
  "$P/TutorialRecs.java" "$P/TutorialMap.java" "$HERE/tests/Tests241A.java" \
  "$P/AirConfig.java" "$P/AirSession.java" "$P/AirMeta.java" "$P/AirMath.java" "$HERE/tests/Tests244.java" \
  "$P/MiceMessage.java" "$P/MiceIe.java" "$P/MiceDns.java" "$P/MiceRtsp.java" "$P/MiceWfd.java" "$P/MiceTs.java" "$P/MiceRing.java" "$P/CastTurn.java" "$HERE/tests/Tests245.java" \
  "$P/AirCode.java" "$P/CodeDigits.java" "$P/CodeKeys.java" "$P/CastState.java" "$HERE/tests/Tests246.java" \
  "$P/DimSwap.java" "$P/DimRoute.java" "$HERE/tests/Tests247Dim.java" "$P/CcOwner.java" "$HERE/tests/Tests247Cc.java" "$P/NoteListPlan.java" "$HERE/tests/Tests247Notes.java" "$P/WifiPlan.java" "$HERE/tests/Tests247Wifi.java" "$P/BtPlan.java" "$HERE/tests/Tests247Bt.java" "$P/AdbLabPlan.java" "$HERE/tests/Tests247Lab.java" \
  "$P/MotionWatch.java" "$P/LookPlan.java" "$HERE/tests/Tests248.java" \
  "$P/MusicPick.java" "$P/MusicGate.java" "$P/MusicWave.java" "$P/MusicBlur.java" "$P/MusicLook.java" "$HERE/tests/Tests249.java" \
  "$P/NoteDrain.java" "$P/OkHold.java" "$P/OpenPlan.java" "$P/ReplyInfo.java" "$HERE/tests/Tests243.java" "$P/TugChoice.java" "$HERE/tests/Tests2432.java" \
  "$P/SmartMatch.java" "$P/SmartReview.java" "$P/SmartPacks.java" "$HERE/tests/Tests242A.java" \
  "$P/ZipKind.java" "$P/ZipRoute.java" "$P/ZipShelf.java" "$P/MiceBeaconPlan.java" "$P/MiceDirect.java" "$P/MiceReport.java" "$P/H264Sps.java" "$HERE/tests/Tests250.java" "$HERE/tests/Tests266.java" \
  "$P/CastPacer.java" "$P/CastLast.java" "$P/CastCheckVerdict.java" "$P/CastCheckClip.java" "$HERE/tests/Tests252.java" \
  "$P/TvAdbKey.java" "$P/TvAdbDesk.java" "$P/TvAdbBook.java" "$P/TvAdbText.java" "$P/TvAdbKeyRule.java" "$P/TvAdbWire.java" "$P/TvAdbRoutes.java" "$HERE/tests/Tests253.java" \
  "$P/StepAnswer.java" "$P/TvStep.java" "$P/TvStepDesk.java" "$P/TvStepRoutes.java" "$P/TvStepScrub.java" "$P/TvStepGuide.java" "$HERE/tests/Tests265.java" \
  "$P/PhoneMusicWire.java" "$P/PhoneMusicBook.java" "$P/PhoneMusicCore.java" "$HERE/tests/Tests254.java" "$P/SpotWire.java" "$P/SpotModel.java" "$P/SpotStore.java" "$P/SpotCore.java" "$P/SpotOpen.java" "$P/SpotNav.java" "$P/SpotHand.java" "$P/SpotFace.java" "$HERE/tests/Tests255.java" "$HERE/tests/Tests256.java" "$P/MsIcon.java" "$P/SpotGet.java" "$P/SpotSource.java" "$P/SpotSourceAptoide.java" "$P/SpotSourcePure.java" "$P/SpotSourceDirect.java" "$P/StoreList.java" "$P/SpotTv.java" "$HERE/tests/Tests258.java" "$P/Knock.java" "$P/KnockServe.java" "$P/PhoneKnockDoor.java" "$HERE/tests/Tests257.java" ${LINKTESTS[@]+"${LINKTESTS[@]}"} \
  "$P/SteamSounds.java" "$P/KeepApks.java" "$P/RollbackPlan.java" "$P/SettingsBackup.java" "$P/SafeChord.java" "$P/CrashGuard.java" "$P/MeterPlan.java" \
  "$HERE/tests/Tests268.java" \
  "$HERE/tests/LogicTests.java" "$HERE/tests/Tests27.java" "$HERE/tests/Guards27.java" "$HERE/tests/Tests28.java" "$HERE/tests/Tests29.java"
# deck.src lets the row help guard test read the app sources (every Panel.Row label needs a help sentence)
java -Ddeck.src="$P" -cp "$OUT:$JSON" com.nokoding.deck.LogicTests
