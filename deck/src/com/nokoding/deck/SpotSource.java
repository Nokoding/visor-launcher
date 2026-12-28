package com.nokoding.deck;

import java.io.IOException;
import java.net.URL;
import java.util.List;
import java.util.Locale;

/** 2.58: one place INSTALL IT FOR ME can get Spotify's TV app from. SpotGet tries them in order and checks what arrives. */
interface SpotSource {
    /** For the log line. */
    String name();

    /** Which addresses this source may use, the first one and every redirect. */
    boolean allows(URL u);

    /** What to download, the best first. Empty when it has nothing for this box. */
    List<SpotGet.Plan> plans(SpotGet.Web web, SpotGet.Box box) throws IOException;

    /** HTTPS, the normal port, no name in the address, and a host under one of the domains, whole labels only. */
    static boolean under(URL u, String... domains) {
        if (u == null || !"https".equals(u.getProtocol()) || (u.getPort() != -1 && u.getPort() != 443) || u.getUserInfo() != null) return false;
        String h = u.getHost().toLowerCase(Locale.ROOT);
        for (String d : domains) if (h.endsWith("." + d) && h.length() > d.length() + 1) return true;
        return false;
    }
}
