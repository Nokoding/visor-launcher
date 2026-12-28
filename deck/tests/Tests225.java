package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.util.List;

/** 2.25 self update: the pure parts (UpdateModel, UpdateText, UpdateNote). */
final class Tests225 {
    private Tests225() {}

    static final String SHA_A = "94eee30f0f91daf53de5d051ab1a1afa9f0d935dbd8e57cc5d23d7d32e22dfa6";
    static final String SHA_B = "bb73bf558342c5ab22a42b2beb43811ffdd82acdc1aa551c632379b1629d72ed";

    static String rel(String tag, boolean draft, boolean pre, String notes, String... assets) {
        StringBuilder b = new StringBuilder("{\"tag_name\":\"" + tag + "\",\"name\":\"Visor " + tag + "\",\"draft\":" + draft + ",\"prerelease\":" + pre + ",\"body\":\"" + notes + "\",\"assets\":[");
        for (int i = 0; i < assets.length; i++) {
            if (i > 0) b.append(',');
            b.append("{\"name\":\"").append(assets[i]).append("\",\"size\":1856829,\"state\":\"uploaded\",\"url\":\"https://api.github.com/repos/o/r/releases/assets/").append(i + 1)
                    .append("\",\"browser_download_url\":\"https://github.com/o/r/releases/download/").append(tag).append('/').append(assets[i]).append("\"}");
        }
        return b.append("]}").toString();
    }

    static void run() {
        String[] priv = {"deck-v"};
        section("2.25 UpdateModel: parse the releases JSON, bad input never throws");
        String arr = "[" + rel("v2.23", false, true, "SHA-256: " + SHA_A + "\\nversion code 28.", "deck-v2.23.apk") + "," + rel("visor-link-v1", false, true, "SHA-256: " + SHA_B, "visor-link-v1.apk") + "]";
        List<UpdateModel.Release> l = UpdateModel.parse(arr);
        check(l.size() == 2 && l.get(0).tag.equals("v2.23") && l.get(0).prerelease && !l.get(0).draft && l.get(0).assets.size() == 1, "an array of two releases");
        check(l.get(0).assets.get(0).name.equals("deck-v2.23.apk") && l.get(0).assets.get(0).size == 1856829 && l.get(0).assets.get(0).apiUrl.startsWith("https://api.github.com/") && l.get(0).assets.get(0).downloadUrl.startsWith("https://github.com/"), "asset fields");
        check(UpdateModel.parse(rel("v1", false, false, "x", "deck-v1.apk")).size() == 1, "one object (releases/latest) works too");
        String[] bad = {null, "", "   ", "nonsense", "{", "[", "[1,2,null,\"x\"]", "{\"assets\":5}", "[{\"assets\":[1,null,{\"name\":5}]}]", "﻿", "{\"draft\":\"true\"}", "[[[[]]]]", "null", "42"};
        boolean noThrow = true;
        for (String b : bad) {
            try { check(UpdateModel.parse(b) != null, "never null"); } catch (Throwable t) { noThrow = false; }
        }
        check(noThrow, "bad JSON never throws");
        check(UpdateModel.parse("[1,2,null]").isEmpty() && UpdateModel.parse("nonsense").isEmpty(), "junk gives an empty list");
        check(UpdateModel.parse("﻿" + arr).size() == 2, "a byte order mark is skipped");
        check(UpdateModel.parse("{\"draft\":\"true\",\"prerelease\":1,\"assets\":[{\"name\":\"deck-v9.apk\",\"url\":\"http://x/y\"}]}").get(0).draft == false, "a wrong type counts as missing");
        UpdateModel.Release odd = UpdateModel.parse("{\"assets\":[{\"name\":\"deck-v9.apk\",\"url\":\"http://plain\",\"browser_download_url\":\"https://github.com/x\",\"state\":\"starter\"},{\"name\":\"deck-v8.apk\",\"url\":\"http://plain\"}]}").get(0);
        check(odd.assets.size() == 1 && odd.assets.get(0).apiUrl.isEmpty(), "an asset that is not uploaded is dropped and a non https address is dropped");
        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i < 100; i++) many.append(i > 0 ? "," : "").append("{}");
        check(UpdateModel.parse(many.append("]").toString()).size() == UpdateModel.MAX_RELEASES, "the list is capped");

        section("2.25 UpdateModel: asset names and versions");
        check(UpdateModel.versionOfAsset("deck-v2.25.apk", priv).equals("2.25") && UpdateModel.versionOfAsset("deck-v2.4.1.apk", priv).equals("2.4.1") && UpdateModel.versionOfAsset("deck-v2.20-beta.apk", priv).equals("2.20-beta"), "version out of the name");
        check(UpdateModel.versionOfAsset("visor-link-v1.apk", priv).isEmpty() && UpdateModel.versionOfAsset("deck-v2.25.apk.unsigned-key", priv).isEmpty() && UpdateModel.versionOfAsset("deck-v2.25.apk.idsig", priv).isEmpty()
                && UpdateModel.versionOfAsset("deck-v.apk", priv).isEmpty() && UpdateModel.versionOfAsset("deck-vX.apk", priv).isEmpty() && UpdateModel.versionOfAsset("deck-v2..3.apk", priv).isEmpty()
                && UpdateModel.versionOfAsset("SHA256SUMS.txt", priv).isEmpty() && UpdateModel.versionOfAsset(null, priv).isEmpty() && UpdateModel.versionOfAsset("deck-v2.25.apk", null).isEmpty(), "names that are not a Visor APK");
        check(UpdateModel.versionOfAsset("visor-launcher-v1.2.apk", UpdateModel.PREFIX).equals("1.2") && UpdateModel.versionOfAsset("deck-v1.2.apk", UpdateModel.PREFIX).equals("1.2"), "both names are taken");
        check(UpdateModel.prefixes("my-app-v")[0].equals("my-app-v") && UpdateModel.prefixes("bad prefix!") == UpdateModel.PREFIX && UpdateModel.prefixes("") == UpdateModel.PREFIX && UpdateModel.prefixes(null) == UpdateModel.PREFIX, "the name pattern is a setting, a bad one falls back");
        check(UpdateModel.compareVersions("2.25", "2.23") > 0 && UpdateModel.compareVersions("2.9", "2.10") < 0 && UpdateModel.compareVersions("2.23", "2.23") == 0 && UpdateModel.compareVersions("2.23.1", "2.23") > 0 && UpdateModel.compareVersions("2.23", "2.23.0") == 0, "numbers compare part by part");
        check(UpdateModel.compareVersions("v2.25", "2.25") == 0 && UpdateModel.compareVersions("2.20-beta", "2.20") < 0 && UpdateModel.compareVersions("2.20", "2.20-beta") > 0 && UpdateModel.compareVersions("2.20-beta", "2.19") > 0 && UpdateModel.compareVersions("2.20-beta", "2.20-beta") == 0 && UpdateModel.compareVersions("2.20-beta", "2.20-rc") < 0, "a v prefix and a beta word");
        check(UpdateModel.compareVersions(null, "1") < 0 && UpdateModel.compareVersions("junk", "junk") == 0 && UpdateModel.compareVersions("", "0") == 0, "junk counts as 0");
        check(UpdateModel.validRepo("Nokoding/visor-launcher") && UpdateModel.validRepo("a/b.c_d") && !UpdateModel.validRepo("a/b/c") && !UpdateModel.validRepo("a b/c") && !UpdateModel.validRepo("../x") && !UpdateModel.validRepo(null) && !UpdateModel.validRepo("a/b?x=1"), "repo names");
        check(UpdateModel.releasesUrl(UpdateModel.REPO).equals("https://api.github.com/repos/Nokoding/visor-launcher/releases?per_page=30"), "the one API address");

        section("2.25 UpdateModel: the SHA-256 line and the version code");
        check(UpdateModel.sha256("Notes.\n\nSHA-256: " + SHA_A + "\n\nUpgrade:\nadb install -r deck-v2.23.apk", "deck-v2.23.apk", true).equals(SHA_A), "the SHA-256 line of a release note");
        check(UpdateModel.sha256("sha256: " + SHA_A.toUpperCase() + "\r\nmore", "x.apk", true).equals(SHA_A) && UpdateModel.sha256("SHA256 " + SHA_A, "x.apk", true).equals(SHA_A) && UpdateModel.sha256("- SHA-256: `" + SHA_A + "`", "x.apk", true).equals(SHA_A), "case, CRLF, a bullet and back ticks");
        check(UpdateModel.sha256(SHA_B + "  other.apk\n" + SHA_A + "  deck-v2.23.apk\n", "deck-v2.23.apk", true).equals(SHA_A), "a checksum file line that names the asset wins");
        check(UpdateModel.sha256("SHA-256: " + SHA_A + "\nSHA-256: " + SHA_A, "d.apk", true).equals(SHA_A), "the same hash twice is fine");
        check(UpdateModel.sha256("SHA-256: " + SHA_A + "\nSHA-256: " + SHA_B, "d.apk", true).isEmpty(), "two different lines with none naming the asset are ambiguous");
        check(UpdateModel.sha256("no hash here", "d.apk", true).isEmpty() && UpdateModel.sha256(null, "d", true) .isEmpty() && UpdateModel.sha256("SHA-256: abc123", "d", true).isEmpty() && UpdateModel.sha256("SHA-256: " + SHA_A + "00", "d", true).isEmpty() && UpdateModel.sha256("SHA-256: " + SHA_A.substring(1), "d", true).isEmpty() && UpdateModel.sha256("SHA-256: " + SHA_A.replace('9', 'z'), "d", true).isEmpty(), "a missing, short, long or non hex hash gives nothing");
        check(UpdateModel.sha256("the sum SHA-256: " + SHA_A + " is here", "d", true).isEmpty(), "a hash in the middle of a sentence does not count");
        check(UpdateModel.versionCode("package com.nokoding.deck, version code 28. Same key") == 28 && UpdateModel.versionCode("Version Code 9") == 9 && UpdateModel.versionCode("none") == 0 && UpdateModel.versionCode(null) == 0 && UpdateModel.versionCode("version code 99999999999") == 0, "version code in the notes");

        section("2.25 UpdateModel: the newest release, drafts, betas, order");
        String list = "[" + rel("v2.21", false, false, "SHA-256: " + SHA_A, "deck-v2.21.apk") + ","
                + rel("v2.25", false, true, "SHA-256: " + SHA_B + "\\nversion code 29", "deck-v2.25.apk") + ","
                + rel("v2.30", true, false, "SHA-256: " + SHA_A, "deck-v2.30.apk") + ","
                + rel("visor-link-v9", false, false, "SHA-256: " + SHA_A, "visor-link-v9.apk") + ","
                + rel("v2.24", false, false, "SHA-256: " + SHA_A, "deck-v2.24.apk", "deck-v2.24.apk.unsigned-key") + "]";
        List<UpdateModel.Release> rs = UpdateModel.parse(list);
        UpdateModel.Pick p = UpdateModel.newest(rs, false, priv);
        check(p != null && p.version.equals("2.24") && p.release.tag.equals("v2.24") && p.sha256.equals(SHA_A), "BETAS off: the newest plain release, not the draft, not the prerelease, not Visor Link");
        p = UpdateModel.newest(rs, true, priv);
        check(p != null && p.version.equals("2.25") && p.sha256.equals(SHA_B) && p.versionCode == 29 && p.asset.name.equals("deck-v2.25.apk"), "BETAS on: the prerelease 2.25 wins, even though it is listed second");
        check(UpdateModel.onlyBetasHidden(UpdateModel.parse("[" + rel("v2.1", false, true, "x", "deck-v2.1.apk") + "]"), priv) && !UpdateModel.onlyBetasHidden(rs, new String[]{"zzz-v"}) && UpdateModel.newest(UpdateModel.parse("[" + rel("v2.1", false, true, "x", "deck-v2.1.apk") + "]"), false, priv) == null, "only test builds exist and BETAS is off: no pick, and the model says why");
        check(UpdateModel.newest(null, true, priv) == null && UpdateModel.newest(UpdateModel.parse("[]"), true, priv) == null && UpdateModel.newest(UpdateModel.parse("[" + rel("v3", true, false, "x", "deck-v3.apk") + "]"), true, priv) == null, "no list, an empty list, only a draft: nothing");
        check(UpdateModel.newest(UpdateModel.parse("[{\"tag_name\":\"v5\",\"assets\":[{\"name\":\"deck-v5.apk\"}]}]"), true, priv) == null, "an APK asset with no address is not a candidate");
        UpdateModel.Pick nosha = UpdateModel.newest(UpdateModel.parse("[" + rel("v2.9", false, false, "no checksum", "deck-v2.9.apk") + "]"), false, priv);
        check(nosha != null && nosha.sha256.isEmpty(), "a release without a checksum is still picked, with an empty hash (the service refuses it)");

        section("2.25 UpdateModel: newer than what is installed, and when a check is due");
        UpdateModel.Pick a = new UpdateModel.Pick();
        a.version = "2.25";
        check(UpdateModel.isNewer(a, "2.23", 28) && !UpdateModel.isNewer(a, "2.25", 29) && !UpdateModel.isNewer(a, "2.26", 30) && !UpdateModel.isNewer(null, "1", 1), "compare by name");
        a.versionCode = 29;
        check(UpdateModel.isNewer(a, "2.23", 28) && !UpdateModel.isNewer(a, "2.99", 29), "with both codes known, the code decides");
        a.versionCode = 28;
        check(!UpdateModel.isNewer(a, "2.23", 28) && !UpdateModel.isNewer(a, "2.10", 28), "the same code is not newer, whatever the name says");
        a.versionCode = 40;
        check(UpdateModel.isNewer(a, "2.23", 0), "an unknown installed code falls back to the name");
        long day = UpdateModel.DAY_MS, now = 10 * day;
        check(!UpdateModel.due(UpdateModel.CHECK_OFF, 0, 0, now) && UpdateModel.due(UpdateModel.CHECK_DAILY, 0, 0, now) && UpdateModel.due(UpdateModel.CHECK_DAILY, now - day - 1, now - day - 1, now) && !UpdateModel.due(UpdateModel.CHECK_DAILY, now - day + 1000, now - day + 1000, now), "daily");
        check(!UpdateModel.due(UpdateModel.CHECK_WEEKLY, now - 6 * day, 0, now) && UpdateModel.due(UpdateModel.CHECK_WEEKLY, now - 7 * day, 0, now), "weekly");
        long hour = UpdateModel.HOUR_MS;
        check(UpdateModel.due(UpdateModel.CHECK_HOURLY, 0, 0, now) && UpdateModel.due(UpdateModel.CHECK_HOURLY, now - hour, now - hour, now) && !UpdateModel.due(UpdateModel.CHECK_HOURLY, now - hour + 1000, now - hour + 1000, now) && !UpdateModel.due(UpdateModel.CHECK_HOURLY, now - 2 * hour, now - 60_000, now), "hourly");
        boolean trip = UpdateModel.CHECK_NAMES.length == 4;
        for (int i = 0; i < UpdateModel.CHECK_NAMES.length; i++) trip &= UpdateModel.checkIndex(UpdateModel.checkMode(i)) == i;
        check(trip && UpdateModel.CHECK_NAMES[UpdateModel.checkIndex(1)].equals("DAILY") && UpdateModel.CHECK_NAMES[UpdateModel.checkIndex(2)].equals("WEEKLY") && UpdateModel.CHECK_NAMES[UpdateModel.checkIndex(3)].equals("HOURLY"), "the row's order, and choices saved by older versions keep their meaning");
        check(UpdateModel.checkMode(9) == UpdateModel.CHECK_DAILY && UpdateModel.checkMode(UpdateModel.checkIndex(77)) == UpdateModel.CHECK_DAILY, "an unknown choice is daily");
        check(!UpdateModel.due(UpdateModel.CHECK_DAILY, now - 3 * day, now - 60_000, now) && UpdateModel.due(UpdateModel.CHECK_DAILY, now - 3 * day, now - 61 * 60_000, now), "a failed try waits an hour");
        check(UpdateModel.due(UpdateModel.CHECK_DAILY, now + day, 0, now) && !UpdateModel.due(7, 0, 0, now) && !UpdateModel.due(-1, 0, 0, now), "a clock that jumped back is due, a bad mode is off");

        section("2.25 UpdateText and UpdateNote: plain sentences, no token, no dash");
        check(UpdateText.httpError(403, true).contains("60 AN HOUR") && UpdateText.httpError(401, true).contains("60 AN HOUR"), "the rate limit message names the 60 an hour limit");
        check(UpdateText.httpError(401, false).contains("REFUSED") && UpdateText.httpError(403, false).contains("REFUSED") && UpdateText.httpError(404, false).contains("NOT FOUND") && UpdateText.httpError(503, false).contains("503") && UpdateText.httpError(418, false).contains("418") && !UpdateText.httpError(404, false).contains("TOKEN"), "http errors, none of them asks for a token");
        check(UpdateText.netError(new java.net.SocketTimeoutException("secret")).contains("8 SECONDS") && UpdateText.netError(new java.net.UnknownHostException("secret")).contains("NO INTERNET") && UpdateText.netError(new javax.net.ssl.SSLException("secret")).contains("SECURE") && UpdateText.netError(new java.io.IOException("secret")).contains("BROKE") && UpdateText.netError(new RuntimeException("secret")).contains("FAILED")
                && !UpdateText.netError(new java.io.IOException("secret")).contains("secret"), "network errors never repeat the exception text");
        check(UpdateText.installStatus(UpdateText.ST_INCOMPATIBLE, null).contains("SAME KEY") && UpdateText.installStatus(UpdateText.ST_FAILURE, "INSTALL_FAILED_UPDATE_INCOMPATIBLE: x").contains("SAME KEY") && UpdateText.installStatus(UpdateText.ST_STORAGE, null).contains("SPACE") && UpdateText.installStatus(UpdateText.ST_BLOCKED, null).contains(UpdateText.ADB_INSTALL_ALLOW)
                && UpdateText.installStatus(UpdateText.ST_FAILURE, "INSTALL_FAILED_VERSION_DOWNGRADE").contains("NOT NEWER") && UpdateText.installStatus(UpdateText.ST_FAILURE, "INSTALL_FAILED_INSUFFICIENT_STORAGE").contains("SPACE") && UpdateText.installStatus(UpdateText.ST_INVALID, null).contains("VALID") && UpdateText.installStatus(UpdateText.ST_PENDING, null).contains("CONFIRM")
                && UpdateText.installStatus(UpdateText.ST_ABORTED, null).contains("CANCELLED") && UpdateText.installStatus(99, null).contains("99") && UpdateText.installStatus(UpdateText.ST_SUCCESS, null).startsWith("INSTALLED"), "installer statuses");
        check(UpdateText.NEED_INSTALL_APPOP.contains("REQUEST_INSTALL_PACKAGES allow") && UpdateText.ADB_INSTALL_ALLOW.equals("adb shell appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES allow"), "the adb line");
        boolean clean = true;
        for (String s : new String[]{UpdateText.NEED_INSTALL_APPOP, UpdateText.NO_SHA, UpdateText.SHA_BAD, UpdateText.TOO_BIG, UpdateText.NO_SPACE, UpdateText.NOT_DECK, UpdateText.WRONG_KEY, UpdateText.NOT_NEWER, UpdateText.NOT_IN_BUILD, UpdateText.UP_TO_DATE, UpdateText.NO_APK, UpdateText.ONLY_BETAS, UpdateText.BAD_ANSWER, UpdateText.NO_ANSWER,
                UpdateText.installStatus(5, null), UpdateText.httpError(404, false), UpdateText.status(true, UpdateText.READY, 0, "2.23", "2.25", "", 0, 0)})
            clean &= s.indexOf((char) 8212) < 0 && s.indexOf((char) 8211) < 0 && s.indexOf(';') < 0 && !s.contains("ghp_") && !s.contains("github_pat");
        check(clean, "no dash character, no semicolon, no token text in any sentence");
        check(UpdateText.status(false, 0, 0, "2.23", "", "", 0, 0).equals(UpdateText.NOT_IN_BUILD) && UpdateText.summary(false, 0, "", false).equals("NOT IN THIS BUILD"), "the public build says it is not in this build");
        String stx = UpdateText.status(true, UpdateText.DOWNLOADING, 42, "2.23", "2.25", "", 0, 0);
        check(stx.contains("INSTALLED: VISOR 2.23") && stx.contains("NEW: VISOR 2.25") && stx.contains("42%") && UpdateText.status(true, UpdateText.DOWNLOADING, 420, "2.23", "2.25", "", 0, 0).contains("100%") && UpdateText.status(true, UpdateText.IDLE, 0, "", "", "", 0, 0).contains("NOT CHECKED YET"), "status line: versions, progress clamped");
        check(UpdateText.status(true, UpdateText.IDLE, 0, "2.23", "2.23", UpdateText.UP_TO_DATE, 1000, 1000 + 3 * 3600_000L).contains("3 H AGO") && UpdateText.status(true, UpdateText.READY, 0, "2.23", "2.25", "", 0, 0).contains("READY TO INSTALL"), "status line: last check and ready");
        check(UpdateText.summary(true, UpdateText.READY, "2.25", false).equals("2.25 READY") && UpdateText.summary(true, UpdateText.IDLE, "", true).equals("NEEDS A LOOK") && UpdateText.summary(true, UpdateText.IDLE, "", false).equals("OK") && UpdateText.summary(true, UpdateText.CHECKING, "", false).equals("CHECKING"), "the summary text");
        check(UpdateText.busy(UpdateText.CHECKING) && UpdateText.busy(UpdateText.DOWNLOADING) && UpdateText.busy(UpdateText.INSTALLING) && !UpdateText.busy(UpdateText.READY) && !UpdateText.busy(UpdateText.IDLE), "which phases are busy");
        NoteModel.Note card = UpdateNote.card("com.nokoding.deck", "2.25", "2.24", 5);
        check(UpdateNote.isUpdate(card) && !UpdateNote.isUpdate(new NoteModel.Note(NoteModel.SRC_TV, "x")) && !UpdateNote.isUpdate(null) && card.persistent && !card.dm && !card.mention && card.sender.equals("UPDATE READY") && card.text.contains("2.25") && card.pkg.equals("com.nokoding.deck"), "the UPDATE READY card: persistent, never a DM, never wakes");
        check(!UpdateNote.lab("2.25").contains("http") && UpdateNote.card("p", "x".repeat(200), "2.24", 0).text.length() < 100, "the lab text and the card text hold only a version");
    }
}
