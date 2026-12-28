package com.nokoding.deck;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 2.58: APKPure's version list, asked the way EFF's apkeep asks it (the header values are apkeep's). The answer is binary;
 * the first "APKJ" or "XAPKJ" followed by a web address is the newest file.
 */
final class SpotSourcePure implements SpotSource {
    static final String LIST = "https://api.pureapk.com/m/v3/cms/app_version?hl=en-US&package_name=com.spotify.tv.android";

    @Override public String name() { return "APKPURE"; }

    @Override public boolean allows(URL u) { return SpotSource.under(u, "apkpure.com", "apkpure.net", "pureapk.com", "winudf.com"); }

    @Override public List<SpotGet.Plan> plans(SpotGet.Web web, SpotGet.Box box) throws IOException {
        StringBuilder abis = new StringBuilder();
        for (String a : box.abis) abis.append(abis.length() > 0 ? "," : "").append(a);
        byte[] b = web.bytes(LIST, new String[][]{{"x-cv", "3172501"}, {"x-sv", "29"}, {"x-gp", "1"}, {"x-abis", abis.toString()}});
        String url = first(b);
        List<SpotGet.Plan> out = new ArrayList<>();
        if (url != null) out.add(new SpotGet.Plan(Collections.singletonList(new SpotGet.Part(url, -1, "")), ""));
        return out;
    }

    private static boolean urlByte(byte c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || "-@:%._+~#=()?&/".indexOf((char) c) >= 0;
    }

    private static boolean at(byte[] b, int i, String s) {
        if (i < 0 || i + s.length() > b.length) return false;
        for (int k = 0; k < s.length(); k++) if (b[i + k] != s.charAt(k)) return false;
        return true;
    }

    /** One pass, no pattern matching on the whole answer. */
    static String first(byte[] b) {
        for (int i = 0; i < b.length; i++) {
            if (!at(b, i, "APKJ")) continue;
            // a tag and a length stand between the mark and the address
            for (int s = i + 6; s <= i + 8; s++) {
                if (!at(b, s, "https://")) continue;
                int end = s;
                while (end < b.length && end - s < 2000 && urlByte(b[end])) end++;
                // the length byte or bytes before it say where it stops, when they make sense
                int len = b[s - 1] & 255;
                if (s - i >= 7 && (b[s - 2] & 0x80) != 0) len = (b[s - 2] & 127) | (b[s - 1] & 127) << 7;
                if (len >= 12 && s + len <= end) end = s + len;
                return new String(b, s, end - s, StandardCharsets.US_ASCII);
            }
        }
        return null;
    }
}
