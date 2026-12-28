package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.58: Aptoide's open API. The app is a split app there, so the splits are matched to the box here and every split type
 * it says it needs must be found, else nothing is taken. Field names are read defensively.
 */
final class SpotSourceAptoide implements SpotSource {
    static final String META = "https://ws75.aptoide.com/api/7/app/getMeta?package_name=com.spotify.tv.android&aab=1";

    @Override public String name() { return "APTOIDE"; }

    @Override public boolean allows(URL u) { return SpotSource.under(u, "aptoide.com"); }

    @Override public List<SpotGet.Plan> plans(SpotGet.Web web, SpotGet.Box box) throws IOException {
        return read(new String(web.bytes(META, new String[0][]), StandardCharsets.UTF_8), box);
    }

    private static String text(JSONObject o, String a, String b) {
        String s = o.optString(a, "");
        return s.isEmpty() ? o.optString(b, "") : s;
    }

    private static SpotGet.Part part(JSONObject o) {
        String url = text(o, "path", "download_url");
        if (url.isEmpty()) return null;
        return new SpotGet.Part(url, o.optLong("filesize", o.optLong("size_bytes", -1)), text(o, "md5sum", "md5"));
    }

    static List<SpotGet.Plan> read(String json, SpotGet.Box box) {
        List<SpotGet.Plan> none = new ArrayList<>();
        try {
            JSONObject data = new JSONObject(json).getJSONObject("data");
            JSONObject file = data.getJSONObject("file");
            SpotGet.Part base = part(file);
            if (base == null) return none;
            List<SpotGet.Part> parts = new ArrayList<>();
            parts.add(base);
            JSONObject aab = data.optJSONObject("aab");
            JSONArray splits = aab == null ? data.optJSONArray("aab") : aab.optJSONArray("splits");
            JSONArray required = aab == null ? data.optJSONArray("required_split_types") : aab.optJSONArray("required_split_types");
            List<String> names = new ArrayList<>(), types = new ArrayList<>();
            List<SpotGet.Part> all = new ArrayList<>();
            for (int i = 0; splits != null && i < splits.length() && i < SpotGet.APKS; i++) {
                JSONObject s = splits.getJSONObject(i);
                SpotGet.Part p = part(s);
                if (p == null) return none;
                names.add(s.optString("name", ""));
                types.add(s.optString("type", ""));
                all.add(p);
            }
            List<Integer> take = SpotGet.choose(names, box);
            if (take == null) return none;
            for (int i : take) parts.add(all.get(i));
            for (int i = 0; required != null && i < required.length(); i++) {
                String need = required.optString(i, "");
                boolean there = false;
                for (int at : take) {
                    String kind = SpotGet.kind(names.get(at));
                    there |= need.equalsIgnoreCase(types.get(at)) || (need.equalsIgnoreCase("ABI") && kind.equals("abi"))
                            || (need.equalsIgnoreCase("DENSITY") && kind.equals("dpi"));
                }
                if (!there) return none;
            }
            none.add(new SpotGet.Plan(parts, text(file, "vername", "version_name")));
            return none;
        } catch (JSONException e) {
            return new ArrayList<>();
        }
    }
}
