package com.nokoding.visorlink;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MalformedURLException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * 1.16 one GET from the web for the browser's relay, with the cookies, Referer, Origin and user agent the page had. Its own
 * few lines of HTTP and not HttpURLConnection, so that the address NetGuard checked is the very address connected to, on every
 * redirect too. The phone's Wi-Fi proxy is used when there is one. Certificates are always checked. Pure Java, logs nothing.
 */
final class Upstream {
    /** The browser's cookie store. get answers only what belongs to that very address. */
    interface Jar {
        String get(String url);
        void set(String url, String setCookie);
    }

    /** What the page had. "" leaves a header out. */
    static final class As {
        final String userAgent, referer, origin;

        As(String userAgent, String referer, String origin) {
            this.userAgent = userAgent == null ? "" : userAgent;
            this.referer = referer == null ? "" : referer;
            this.origin = origin == null ? "" : origin;
        }
    }

    /** The address is inside a home network, or not a web address. */
    static final class Blocked extends IOException {
        private static final long serialVersionUID = 1;

        Blocked() { super("blocked"); }
    }

    static final int CONNECT_MS = 8000, READ_MS = 30_000, HOPS = 8, HEAD_MAX = 64 * 1024, URL_MAX = 8000;

    static final class Reply implements Closeable {
        int status;
        /** Where the answer came from, after redirects: relative addresses in a playlist start here. */
        String url;
        /** Bytes of the body, -1 when the server did not say. */
        long length = -1;
        final Map<String, String> headers = new HashMap<String, String>();
        final List<String> cookies = new ArrayList<String>();
        InputStream body;
        private Socket socket;

        String header(String name) {
            String v = headers.get(name);
            return v == null ? "" : v;
        }

        @Override public void close() {
            try {
                if (socket != null) socket.close();
            } catch (IOException ignored) {
                // closed
            }
        }
    }

    private final Jar jar;
    private final NetGuard.Rule rule;
    private final ProxySelector proxies;
    /** "Basic ..." when the phone's proxy asked for a login, kept in memory only. */
    volatile String proxyLogin = "";
    /** Null: the system's trusted certificates. The tests give their own. */
    SSLSocketFactory tls;

    /** jar null sends no cookies. proxies null goes direct. */
    Upstream(Jar jar, NetGuard.Rule rule, ProxySelector proxies) {
        this.jar = jar;
        this.rule = rule;
        this.proxies = proxies;
    }

    Upstream withoutCookies() {
        Upstream u = new Upstream(null, rule, proxies);
        u.tls = tls;
        u.proxyLogin = proxyLogin;
        return u;
    }

    /** The phone reaches this address through a proxy. */
    boolean proxied(String url) {
        try {
            return proxyFor(parse(url)) != null;
        } catch (IOException e) {
            return false;
        }
    }

    /** Spaces and the like written as %20, so that the address can go into a request line. */
    static String clean(String url) {
        StringBuilder b = new StringBuilder(url.length());
        byte[] raw = url.getBytes(StandardCharsets.UTF_8);
        for (byte x : raw) {
            int c = x & 255;
            if (c <= 0x20 || c >= 0x7f || "<>\"{}|\\^`".indexOf(c) >= 0) {
                b.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16))).append(Character.toUpperCase(Character.forDigit(c & 15, 16)));
            } else b.append((char) c);
        }
        return b.toString();
    }

    /** ref against base, or null when it is not an http or https address. */
    @SuppressWarnings("deprecation") // URI.resolve refuses the loose addresses real playlists have
    static String resolve(String base, String ref) {
        try {
            URL u = new URL(new URL(base), ref.trim());
            String p = u.getProtocol().toLowerCase(Locale.ROOT);
            if (!p.equals("http") && !p.equals("https")) return null;
            if (u.getHost().isEmpty() || u.getUserInfo() != null) return null;
            String all = u.toString();
            int hash = all.indexOf('#');
            if (hash >= 0) all = all.substring(0, hash);
            return all.length() > URL_MAX ? null : all;
        } catch (MalformedURLException e) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static URL parse(String url) throws IOException {
        URL u = new URL(clean(url));
        String p = u.getProtocol().toLowerCase(Locale.ROOT);
        if ((!p.equals("http") && !p.equals("https")) || u.getUserInfo() != null || u.getHost().isEmpty()) throw new Blocked();
        return u;
    }

    private InetSocketAddress proxyFor(URL u) {
        if (proxies == null) return null;
        try {
            for (Proxy p : proxies.select(URI.create(u.getProtocol() + "://" + u.getHost() + (u.getPort() < 0 ? "" : ":" + u.getPort()) + "/"))) {
                if (p.type() == Proxy.Type.HTTP && p.address() instanceof InetSocketAddress) return (InetSocketAddress) p.address();
                if (p.type() == Proxy.Type.DIRECT) return null;
            }
        } catch (RuntimeException ignored) {
            // an odd host name: go direct, the rule has looked at it
        }
        return null;
    }

    /** A GET. range is a Range header or null. The caller closes the answer. */
    Reply get(String url, String range, As as) throws IOException {
        String at = url;
        for (int hop = 0; hop < HOPS; hop++) {
            URL u = parse(at);
            Reply r = one(u, at, range, as);
            if (jar != null) for (String c : r.cookies) jar.set(u.toString(), c);
            String to = r.header("location");
            if ((r.status == 301 || r.status == 302 || r.status == 303 || r.status == 307 || r.status == 308) && !to.isEmpty()) {
                r.close();
                at = resolve(u.toString(), to);
                if (at == null) throw new Blocked();
                continue;
            }
            r.url = u.toString();
            return r;
        }
        throw new IOException("too many redirects");
    }

    private Reply one(URL u, String raw, String range, As as) throws IOException {
        String host = u.getHost();
        String bare = host.startsWith("[") ? host.substring(1, host.length() - 1) : host;
        boolean https = u.getProtocol().equalsIgnoreCase("https");
        int port = u.getPort() < 0 ? (https ? 443 : 80) : u.getPort();
        if (!rule.name(bare)) throw new Blocked();
        InetSocketAddress proxy = proxyFor(u);
        Socket socket = null;
        boolean ok = false;
        try {
            if (proxy == null) {
                InetAddress[] all = InetAddress.getAllByName(bare);
                for (InetAddress a : all) if (!rule.address(a)) throw new Blocked();
                IOException last = new UnknownHostException();
                for (int i = 0; i < all.length && i < 4 && socket == null; i++) {
                    Socket s = new Socket(Proxy.NO_PROXY);
                    try {
                        s.connect(new InetSocketAddress(all[i], port), CONNECT_MS);
                        socket = s;
                    } catch (IOException e) {
                        s.close();
                        last = e;
                    }
                }
                if (socket == null) throw last;
            } else {
                // the proxy looks the name up: what this phone can see of it has to be public all the same
                try {
                    for (InetAddress a : InetAddress.getAllByName(bare)) if (!rule.address(a)) throw new Blocked();
                } catch (UnknownHostException onlyTheProxyKnows) {
                    // fine
                }
                socket = new Socket(Proxy.NO_PROXY);
                socket.connect(new InetSocketAddress(proxy.getHostString(), proxy.getPort()), CONNECT_MS);
            }
            socket.setSoTimeout(READ_MS);
            String authority = u.getPort() < 0 ? host : host + ":" + u.getPort();
            if (proxy != null && https) tunnel(socket, host + ":" + port);
            if (https) {
                SSLSocketFactory f = tls != null ? tls : (SSLSocketFactory) SSLSocketFactory.getDefault();
                SSLSocket s = (SSLSocket) f.createSocket(socket, bare, port, true);
                SSLParameters p = s.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS"); // the certificate has to be for this name
                s.setSSLParameters(p);
                socket = s;
                s.startHandshake();
            }
            String path = u.getFile().isEmpty() ? "/" : u.getFile();
            if (path.charAt(0) != '/') path = "/" + path;
            StringBuilder h = new StringBuilder("GET ");
            h.append(proxy != null && !https ? "http://" + authority + path : path).append(" HTTP/1.1\r\n");
            head(h, "Host", authority);
            head(h, "User-Agent", as.userAgent);
            head(h, "Accept", "*/*");
            head(h, "Accept-Encoding", "identity");
            head(h, "Referer", as.referer);
            head(h, "Origin", as.origin);
            head(h, "Cookie", jar == null ? "" : jar.get(u.toString()));
            head(h, "Range", range);
            if (proxy != null && !https) head(h, "Proxy-Authorization", proxyLogin);
            head(h, "Connection", "close");
            h.append("\r\n");
            socket.getOutputStream().write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
            socket.getOutputStream().flush();
            Reply r = read(new BufferedInputStream(socket.getInputStream(), 16 * 1024));
            r.socket = socket;
            ok = true;
            return r;
        } finally {
            if (!ok && socket != null) socket.close();
        }
    }

    private static void head(StringBuilder h, String name, String value) {
        if (value == null || value.isEmpty() || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) return;
        h.append(name).append(": ").append(value).append("\r\n");
    }

    private void tunnel(Socket s, String target) throws IOException {
        StringBuilder h = new StringBuilder("CONNECT ").append(target).append(" HTTP/1.1\r\nHost: ").append(target).append("\r\n");
        head(h, "Proxy-Authorization", proxyLogin);
        h.append("\r\n");
        s.getOutputStream().write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
        s.getOutputStream().flush();
        InputStream in = s.getInputStream(); // unbuffered: nothing after the blank line may be swallowed
        String first = line(in);
        if (first == null || !first.matches("HTTP/1\\.[01] 200.*")) throw new IOException("proxy said no");
        int total = 0;
        for (String l = line(in); l != null && !l.isEmpty() && total < HEAD_MAX; l = line(in)) total += l.length();
    }

    private static Reply read(InputStream in) throws IOException {
        Reply r = new Reply();
        int total = 0;
        do {
            String first = line(in);
            if (first == null || !(first.startsWith("HTTP/1.") || first.startsWith("ICY ")) || first.length() < 12 && !first.startsWith("ICY ")) {
                throw new IOException("not an answer");
            }
            String[] words = first.split(" ");
            try {
                r.status = Integer.parseInt(words[1]);
            } catch (RuntimeException e) {
                throw new IOException("not an answer");
            }
            r.headers.clear();
            for (String l = line(in); l != null && !l.isEmpty(); l = line(in)) {
                total += l.length();
                if (total > HEAD_MAX) throw new IOException("too many headers");
                int colon = l.indexOf(':');
                if (colon <= 0) continue;
                String k = l.substring(0, colon).trim().toLowerCase(Locale.ROOT), v = l.substring(colon + 1).trim();
                if (k.equals("set-cookie")) r.cookies.add(v);
                else r.headers.put(k, v);
            }
        } while (r.status >= 100 && r.status < 200);
        if (r.header("transfer-encoding").toLowerCase(Locale.ROOT).contains("chunked")) {
            r.body = new Chunks(in);
        } else {
            try {
                String n = r.header("content-length");
                if (!n.isEmpty()) r.length = Long.parseLong(n);
            } catch (NumberFormatException e) {
                r.length = -1;
            }
            r.body = r.length < 0 ? in : new Exact(in, r.length);
        }
        return r;
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(64);
        int c;
        while ((c = in.read()) >= 0 && c != '\n') {
            if (b.size() > 16 * 1024) throw new IOException("line too long");
            if (c != '\r') b.write(c);
        }
        return c < 0 && b.size() == 0 ? null : new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    /** Exactly the promised bytes: a connection cut short is an error, not the end. */
    private static final class Exact extends FilterInputStream {
        private long left;

        Exact(InputStream in, long length) {
            super(in);
            left = length;
        }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int n = in.read(b, off, (int) Math.min(len, left));
            if (n < 0) throw new IOException("cut short");
            left -= n;
            return n;
        }
    }

    private static final class Chunks extends FilterInputStream {
        private long left;
        private boolean done;

        Chunks(InputStream in) { super(in); }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (done) return -1;
            if (left == 0) {
                String l = line(in);
                if (l != null && l.isEmpty()) l = line(in); // the line end after the chunk before
                if (l == null) throw new IOException("cut short");
                int semi = l.indexOf(';');
                try {
                    left = Long.parseLong((semi < 0 ? l : l.substring(0, semi)).trim(), 16);
                } catch (NumberFormatException e) {
                    throw new IOException("bad chunk");
                }
                if (left <= 0) {
                    done = true;
                    return -1;
                }
            }
            int n = in.read(b, off, (int) Math.min(len, left));
            if (n < 0) throw new IOException("cut short");
            left -= n;
            return n;
        }
    }
}
