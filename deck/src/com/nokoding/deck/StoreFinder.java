package com.nokoding.deck;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 2.58: package name in, this TV's stores out (StoreList has the order). Call it off the main thread. Deck holds
 * QUERY_ALL_PACKAGES, so the manifest needs no queries entry for it. Not run on a TV.
 */
final class StoreFinder {
    private StoreFinder() {}

    private static final int ICON = 48;

    static Intent market(String pkg) { return new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)); }

    static List<StoreList.Store> find(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        List<StoreList.Found> answering = new ArrayList<>();
        Set<String> browsers = new HashSet<>();
        Map<String, String> installed = new HashMap<>();
        try {
            for (ResolveInfo r : pm.queryIntentActivities(market(pkg), 0)) {
                if (r.activityInfo == null) continue;
                answering.add(new StoreList.Found(r.activityInfo.packageName, r.activityInfo.name,
                        String.valueOf(r.activityInfo.applicationInfo.loadLabel(pm)),
                        r.activityInfo.exported && r.activityInfo.enabled && r.activityInfo.applicationInfo.enabled));
            }
            Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.example.com/")).addCategory(Intent.CATEGORY_BROWSABLE);
            for (ResolveInfo r : pm.queryIntentActivities(web, PackageManager.MATCH_ALL)) {
                if (r.activityInfo != null) browsers.add(r.activityInfo.packageName);
            }
        } catch (RuntimeException ignored) {
            // what was read stays
        }
        List<String> look = new ArrayList<>(java.util.Arrays.asList(StoreList.KNOWN));
        look.add(StoreList.DOWNLOADER);
        for (String k : look) {
            try {
                if (launch(c, k) != null) installed.put(k, String.valueOf(pm.getApplicationInfo(k, 0).loadLabel(pm)));
            } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
                // not there
            }
        }
        List<StoreList.Store> out = StoreList.order(answering, installed, browsers,
                new HashSet<>(java.util.Arrays.asList(c.getPackageName(), pkg)));
        for (StoreList.Store s : out) {
            try {
                Drawable d = pm.getApplicationIcon(s.pkg);
                Bitmap b = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888);
                d.setBounds(0, 0, ICON, ICON);
                d.draw(new Canvas(b));
                s.icon = b;
            } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
                // a row without one
            }
        }
        return out;
    }

    static Intent launch(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        return i != null ? i : pm.getLaunchIntentForPackage(pkg);
    }
}
