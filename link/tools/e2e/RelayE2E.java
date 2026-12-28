package com.nokoding.visorlink;

import java.net.InetAddress;

/**
 * The relay as the phone runs it (WebProbe, WebRelay, PlayServer), for relay-e2e.sh. The one difference: the test's web server
 * is on this computer, so this machine's own address is let through. Prints the choice and the address for "the TV".
 */
public final class RelayE2E {
    public static void main(String[] args) throws Exception {
        final String url = args[0];
        final StringBuilder cookie = new StringBuilder("sid=letmein");
        Upstream up = new Upstream(new Upstream.Jar() {
            @Override public String get(String u) { return u.contains("//localhost:") ? cookie.toString() : ""; }

            @Override public void set(String u, String c) { cookie.append("; ").append(c.split(";")[0]); }
        }, new NetGuard.Rule() {
            @Override public boolean name(String host) { return host.equals("localhost"); }

            @Override public boolean address(InetAddress a) { return a.isLoopbackAddress(); }
        }, null);
        WebFind finds = new WebFind();
        finds.add(url, "", "https://videosite.example/", "", "Mozilla/5.0 (test page)");
        WebFind.Video v = finds.get(url);
        WebProbe.look(v, up);
        System.out.println("found: " + WebFind.label(v) + " master=" + v.master + " dead=" + v.dead + " locked=" + v.locked);
        System.out.println("plain: " + WebProbe.plain(v, up));
        WebRelay relay = new WebRelay(up, new Upstream.As(v.userAgent, v.referer, v.origin), url, v.kind == WebFind.HLS);
        try (PlayServer s = new PlayServer(relay, InetAddress.getByName("127.0.0.1"), 120_000, null)) {
            System.out.println("url: " + s.url(InetAddress.getByName("127.0.0.1")));
            System.out.flush();
            while (System.in.read() >= 0) { /* until the script lets go */ }
            System.out.println("sent: " + s.sent());
        }
    }
}
