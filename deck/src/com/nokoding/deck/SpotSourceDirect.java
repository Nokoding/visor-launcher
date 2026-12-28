package com.nokoding.deck;

import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 2.58: APKPure's direct links, the last try. */
final class SpotSourceDirect implements SpotSource {
    static final String APK = "https://d.apkpure.com/b/APK/com.spotify.tv.android?version=latest",
            XAPK = "https://d.apkpure.com/b/XAPK/com.spotify.tv.android?version=latest";

    @Override public String name() { return "APKPURE DIRECT"; }

    @Override public boolean allows(URL u) { return SpotSource.under(u, "apkpure.com", "apkpure.net", "pureapk.com", "winudf.com"); }

    @Override public List<SpotGet.Plan> plans(SpotGet.Web web, SpotGet.Box box) {
        List<SpotGet.Plan> out = new ArrayList<>();
        for (String u : new String[]{APK, XAPK}) out.add(new SpotGet.Plan(Collections.singletonList(new SpotGet.Part(u, -1, "")), ""));
        return out;
    }
}
