package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.util.List;

/** 2.67 public: one release holds the TV app, the Android app and the iPhone app. The TV must take only its own file and hash. */
final class Tests268 {
    private Tests268() {}

    private static final String TV = "1111111111111111111111111111111111111111111111111111111111111111";
    private static final String APK = "2222222222222222222222222222222222222222222222222222222222222222";
    private static final String IPA = "3333333333333333333333333333333333333333333333333333333333333333";

    static void run() {
        section("2.67 one release with three apps: the TV picks its own file and its own SHA-256");
        // the checksum block the release workflow writes (docs/updates.md): sha256sum lines in one code block
        String notes = "What is new.\\n\\n- Things.\\n\\nChecksums (SHA-256, also in SHA256SUMS.txt):\\n\\n```\\n"
                + APK + "  visor-link-v1.17.apk\\n" + IPA + "  visor-link-v1.17.ipa\\n" + TV + "  visor-launcher-v2.67.apk\\n```";
        String json = "[" + Tests225.rel("v2.67", false, false, notes, "SHA256SUMS.txt", "visor-link-v1.17.apk", "visor-link-v1.17.ipa", "visor-launcher-v2.67.apk") + "]";
        List<UpdateModel.Release> rels = UpdateModel.parse(json);
        UpdateModel.Pick p = UpdateModel.newest(rels, false, UpdateModel.PREFIX);
        notes = rels.get(0).notes;
        check(p != null && p.asset.name.equals("visor-launcher-v2.67.apk") && p.version.equals("2.67"), "only the TV file is picked");
        check(p != null && p.sha256.equals(TV), "with the hash on its own line, not the first one in the notes");
        check(p != null && p.versionCode == 0 && UpdateModel.isNewer(p, "2.20-beta", 24) && !UpdateModel.isNewer(p, "2.67", 81), "the version name decides, the notes give no version code");
        check(UpdateModel.versionOfAsset("visor-link-v1.17.apk", UpdateModel.PREFIX).isEmpty() && UpdateModel.versionOfAsset("visor-link-v1.17.ipa", UpdateModel.PREFIX).isEmpty()
                && UpdateModel.versionOfAsset("SHA256SUMS.txt", UpdateModel.PREFIX).isEmpty(), "the other files are never a TV update");
        check(UpdateModel.sha256(notes, "visor-launcher-v2.68.apk", false).isEmpty(), "a file that has no line gets no hash, so nothing installs");
        check(UpdateModel.sumsUrl(rels.get(0)).startsWith("https://") && UpdateModel.sumsUrl(rels.get(0)).endsWith("SHA256SUMS.txt"), "SHA256SUMS.txt is there to read when the notes have no line");
        check(UpdateModel.sha256(APK + "  visor-link-v1.17.apk\n" + TV + "  visor-launcher-v2.67.apk\n", "visor-launcher-v2.67.apk", false).equals(TV), "the file's own lines read the same way");
        String old = "Notes.\\n\\nSHA-256: " + APK;
        UpdateModel.Pick one = UpdateModel.newest(UpdateModel.parse("[" + Tests225.rel("v2.20", false, false, old, "visor-launcher-v2.20.apk", "SHA256SUMS.txt") + "]"), false, UpdateModel.PREFIX);
        check(one != null && one.sha256.equals(APK), "an older release with one APK: the SHA-256 line still counts");
        UpdateModel.Pick two = UpdateModel.newest(UpdateModel.parse("[" + Tests225.rel("v2.68", false, false, old, "visor-launcher-v2.68.apk", "visor-link-v1.18.apk") + "]"), false, UpdateModel.PREFIX);
        check(two != null && two.sha256.isEmpty(), "with two APKs a bare SHA-256 line is not trusted");
        check(UpdateText.news(notes).contains("THINGS") && !UpdateText.news(notes).toLowerCase(java.util.Locale.ROOT).contains(APK) && !UpdateText.news(notes).contains("CHECKSUM"), "the what is new line stops before the checksums");
    }
}
