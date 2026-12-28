package com.nokoding.deck;

import android.content.Intent;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.Surface;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;

/**
 * The Miracast over Infrastructure receiver (Windows' Win+K over the home Wi-Fi), in the ":cast" process next to
 * AirPlay. It announces the TV, listens on TCP 7250, connects back to the computer for the Wi-Fi Display session and
 * plays the stream. Nothing has run against a real computer yet. Docs: docs/miracast.md.
 *
 * Threads: the fields of MirrorSource and "link" belong to the main thread. One thread accepts, and each session has
 * a MICE thread, an RTSP thread, an RTP thread, a decoder thread and MiceAudio's. "mice-ctl" writes files and sends
 * the messages the main thread asks for.
 */
public final class MiceService extends MirrorSource {
    private static final int NOTE_ID = 2450, RTP_PORT = 19000;
    private static final String CHANNEL = "deck_miracast";
    /** No picture or sound for this long while playing: the computer is gone. */
    private static final long LOST_MS = 30_000;

    private HandlerThread ctlThread;
    private Handler ctl;
    private String settingsKey = "", name = AirConfig.NAMES[0];
    private boolean hd, sixty, smooth;
    /** The one that runs, for hush(). */
    private static volatile MiceService running;
    private AirPlayVideo video;
    private MiceAudio audio;
    private final ByteBuffer frame = ByteBuffer.allocateDirect(MiceTs.VIDEO_MAX);
    private Link link;

    // the receiver while it is on, written by the main thread
    private volatile ServerSocket server, control;
    private volatile MulticastSocket dns;
    private volatile OutputStream beacon;
    private AirPlayNsd nsd;
    private WifiManager.MulticastLock multicast;

    @Override
    public void onCreate() {
        super.onCreate();
        running = this;
        ctlThread = new HandlerThread("mice-ctl");
        ctlThread.start();
        ctl = new Handler(ctlThread.getLooper());
        audio = new MiceAudio((AudioManager) getSystemService(AUDIO_SERVICE), this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        foreground(NOTE_ID, CHANNEL, "Visor Miracast");
        if (intent == null || !AirConfig.validGuid(intent.getStringExtra(AirControl.X_ID))) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String newName = AirConfig.cleanName(intent.getStringExtra(AirControl.X_NAME));
        boolean newHd = intent.getBooleanExtra(AirControl.X_HD, false);
        String guid = intent.getStringExtra(AirControl.X_ID);
        boolean newSixty = intent.getBooleanExtra(AirControl.X_SIXTY, false);
        smooth = intent.getBooleanExtra(AirControl.X_SMOOTH, false);
        reduce = intent.getBooleanExtra(AirControl.X_REDUCE, false);
        picture(intent);
        theme(intent.getIntArrayExtra(AirControl.X_COLORS));
        String ip = NoteNet.address(this);
        String key = newName + "|" + AirConfig.res(newHd, newSixty) + "|" + guid + "|" + ip;
        if (key.equals(settingsKey)) {
            timing(); // 2.52: PICTURE TIMING changes without starting the receiver again
            return START_REDELIVER_INTENT;
        }
        settingsKey = key;
        name = newName;
        hd = newHd;
        sixty = newSixty;
        endSession();
        stopReceiver();
        if (video != null) video.destroy();
        // 2.46: the decoder's own shape counts, in case the computer's picture changes during the session
        video = new AirPlayVideo(AirConfig.width(hd), AirConfig.height(hd), this,
                (vw, vh) -> main.post(() -> shapeKnown(vw, vh)));
        video.buffer(frame);
        video.quick();
        timing();
        startReceiver(guid, ip);
        return START_REDELIVER_INTENT;
    }

    /** 2.52: SMOOTH holds the picture and the sound back by the same little bit. */
    private void timing() {
        if (video != null) video.smooth(smooth);
        audio.hold(smooth ? CastPacer.HOLD_MS : 0);
    }

    // ------------------------------------------------------------------ the receiver

    private void startReceiver(String guid, String ip) {
        try {
            ServerSocket s = new ServerSocket();
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(MiceMessage.PORT));
            server = s;
            thread("mice-accept", () -> accept(s));
        } catch (IOException e) {
            line("could not listen on port " + MiceMessage.PORT + ": " + e.getMessage());
            status("COULD NOT START (PORT " + MiceMessage.PORT + ")");
            return;
        }
        nsd = new AirPlayNsd(this, this);
        nsd.register(name, "_display._tcp", MiceMessage.PORT, Collections.singletonMap("container_id", guid));
        WifiManager w = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (w != null) {
            multicast = w.createMulticastLock("deck:miracast");
            multicast.acquire();
        }
        startDns(ip);
        startBeacon(ip);
        status("READY AS " + name);
        line("listening as " + name + " at " + ip);
    }

    private void stopReceiver() {
        close(server);
        close(control);
        MulticastSocket d = dns;
        if (d != null) d.close();
        OutputStream b = beacon;
        if (b != null) ctl.post(() -> close(b)); // the helper sees the end and takes the beacon down
        server = control = null;
        dns = null;
        beacon = null;
        if (nsd != null) nsd.unregisterAll();
        nsd = null;
        if (multicast != null && multicast.isHeld()) multicast.release();
        multicast = null;
    }

    /** Answers mDNS for the host name the beacon gives, in case Windows looks it up instead of using the address. */
    private void startDns(String ip) {
        String host = MiceIe.hostName(name);
        ServerSocket mine = server;
        thread("mice-dns", () -> {
            try (MulticastSocket s = new MulticastSocket((java.net.SocketAddress) null)) {
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(5353));
                joinGroup(s, ip);
                dns = s;
                if (server != mine) return; // switched off while this was starting
                String asked = "";
                byte[] in = new byte[1500];
                byte[] address = InetAddress.getByName(ip).getAddress();
                while (dns == s) {
                    DatagramPacket p = new DatagramPacket(in, in.length);
                    s.receive(p);
                    boolean legacy = p.getPort() != 5353;
                    byte[] a = MiceDns.answer(in, p.getLength(), host, address, legacy);
                    if (a == null) continue;
                    if (!p.getAddress().getHostAddress().equals(asked)) {
                        asked = p.getAddress().getHostAddress();
                        line("host name asked for by " + asked);
                    }
                    s.send(new DatagramPacket(a, a.length,
                            legacy ? p.getAddress() : InetAddress.getByName("224.0.0.251"), legacy ? p.getPort() : 5353));
                }
            } catch (IOException e) {
                if (server != null) line("no answers for the host name: " + e.getMessage());
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static void joinGroup(MulticastSocket s, String ip) throws IOException {
        s.setInterface(InetAddress.getByName(ip));
        s.joinGroup(InetAddress.getByName("224.0.0.251"));
    }

    /** Asks Deck's own process to start MiceBeacon through adb, and waits on loopback for it to report. */
    private void startBeacon(String ip) {
        try {
            ServerSocket s = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"));
            control = s;
            byte[] r = new byte[16];
            new SecureRandom().nextBytes(r);
            StringBuilder token = new StringBuilder();
            for (byte b : r) token.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            writeStatus(AirControl.BEACON_FILE, "STARTING");
            thread("mice-beacon", () -> beaconLink(s, token.toString()));
            sendBroadcast(new Intent().setClassName(this, AirControl.BEACON_STARTER)
                    .putExtra("port", s.getLocalPort()).putExtra("token", token.toString())
                    .putExtra("name", name).putExtra("ip", ip));
        } catch (IOException e) {
            line("could not prepare the Win+K beacon: " + e.getMessage());
        }
    }

    private void beaconLink(ServerSocket s, String token) {
        while (control == s) {
            try (Socket c = s.accept()) {
                c.setSoTimeout(5000);
                BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                if (!token.equals(in.readLine())) continue;
                c.setSoTimeout(0);
                beacon = c.getOutputStream();
                if (TURN.holder() != null) tellBeacon("PAUSE");
                String l;
                boolean refused = false;
                while ((l = in.readLine()) != null) {
                    MiceDirect d = MiceDirect.parse(l);
                    if (d != null) {
                        line("a computer joined over Wi-Fi Direct at " + d.ip + ", port " + d.port);
                        main.post(() -> joined(d));
                        continue;
                    }
                    line("beacon: " + l);
                    refused = l.startsWith("NO ") || (refused && !l.startsWith("ON "));
                    if (l.startsWith("ON ") || l.startsWith("NO ")) {
                        writeStatus(AirControl.BEACON_FILE, l.startsWith("ON ") ? "ON" : l.substring(3));
                    }
                }
                if (control == s && !refused) writeStatus(AirControl.BEACON_FILE, "THE HELPER STOPPED");
                beacon = null;
            } catch (IOException e) {
                beacon = null;
            }
        }
    }

    /**
     * A cast took the screen (AirPlay too, since 2.52.1) or gave it back. The search for computers stops meanwhile: it
     * takes the radio away from the picture.
     */
    static void hush(boolean on) {
        MiceService m = running;
        if (m != null) m.tellBeacon(on ? "PAUSE" : "RESUME");
    }

    /** PAUSE or RESUME, for the helper. */
    private void tellBeacon(String word) {
        OutputStream b = beacon;
        if (b == null) return;
        ctl.post(() -> {
            try {
                b.write((word + "\n").getBytes(StandardCharsets.UTF_8));
                b.flush();
            } catch (IOException ignored) {
                // it has gone
            }
        });
    }

    private void accept(ServerSocket s) {
        while (server == s) {
            try {
                Socket c = s.accept();
                main.post(() -> connected(c));
            } catch (IOException e) {
                if (server == s) line("accept failed: " + e.getMessage());
                return;
            }
        }
    }

    private void connected(Socket c) {
        line("a computer connected from " + c.getInetAddress().getHostAddress());
        // the same computer coming back replaces its old session; anyone else is turned away
        if (link != null && link.peer.equals(c.getInetAddress())) finish(link, "the computer connected again", false);
        if (server == null || link != null || !claim()) {
            line("turned a computer away: the screen is in use");
            close(c);
            return;
        }
        Link l = new Link(c, c.getInetAddress());
        link = l;
        status("CONNECTING");
        thread("mice-tcp", l::mice);
    }

    /** 2.51: plain Miracast. The computer waits for the TV to connect to it, so there is no MICE connection. */
    private void joined(MiceDirect d) {
        InetAddress at;
        try {
            at = InetAddress.getByName(d.ip); // digits only, so nothing is looked up
        } catch (IOException e) {
            return;
        }
        if (server == null) return;
        if (link != null || !claim()) {
            line("turned a computer away: the screen is in use");
            return;
        }
        Link l = new Link(null, at);
        link = l;
        sender = d.name;
        status("CONNECTING");
        thread("mice-rtsp", () -> l.session(d.port));
    }

    // ------------------------------------------------------------------ one session

    private final class Link implements MiceTs.Sink {
        /** Null for a computer that joined over Wi-Fi Direct. */
        final Socket mice;
        final InetAddress peer;
        private volatile Socket rtsp;
        private volatile DatagramSocket udp;
        private final MiceRing ring = new MiceRing(4 << 20, 30); // 2.51.1: it could hold three seconds
        private final MiceWfd wfd;
        /** 2.52: the RESOLUTION this session started with, and what it says about itself for CAST CHECK. */
        private final int res;
        private final CastLast last = new CastLast();
        private volatile boolean closed, playing;
        private volatile long heard;
        private long askedKey;
        /** For the log: since the last report. Written by the network thread only, except worst. */
        private volatile int pictures, bytesIn, gaps, worst;
        private volatile boolean patched;
        private long reported;
        private int reports;
        private byte[] sourceId = new byte[0];

        Link(Socket mice, InetAddress peer) {
            this.mice = mice;
            this.peer = peer;
            res = AirConfig.res(hd, sixty);
            wfd = new MiceWfd(res, RTP_PORT, name);
        }

        /** The MICE connection: SOURCE_READY starts the session and STOP_PROJECTION or the end of it stops it. */
        void mice() {
            String why = "the computer closed the connection";
            try {
                mice.setSoTimeout(30_000); // the spec's session establishment timer
                InputStream in = mice.getInputStream();
                byte[] b = new byte[MiceMessage.MAX_BYTES];
                int have = 0, n;
                boolean started = false;
                while (!closed && (n = in.read(b, have, b.length - have)) > 0) {
                    have += n;
                    int size;
                    while ((size = MiceMessage.length(b, have)) > 0) {
                        MiceMessage m = MiceMessage.parse(b, size);
                        System.arraycopy(b, size, b, 0, have - size);
                        have -= size;
                        if (m == null) throw new IOException("a broken message");
                        line("message " + m.command + " from " + m.name);
                        if (m.command == MiceMessage.STOP_PROJECTION) {
                            why = "the computer stopped projecting";
                            main.post(() -> finish(this, "the computer stopped projecting", false));
                            return;
                        }
                        if (m.command == MiceMessage.SOURCE_READY && !started && m.rtspPort > 0) {
                            started = true;
                            sourceId = m.sourceId;
                            mice.setSoTimeout(0);
                            String who = m.name;
                            main.post(() -> sender = who);
                            int port = m.rtspPort;
                            thread("mice-rtsp", () -> session(port));
                        } else if (m.command == MiceMessage.SESSION_REQUEST || m.command == MiceMessage.SECURITY_HANDSHAKE) {
                            throw new IOException("it asked for encryption or a PIN, which this receiver does not offer");
                        }
                    }
                    if (size < 0) throw new IOException("not a Miracast message");
                }
            } catch (IOException e) {
                why = e.getMessage();
            }
            String last = why;
            main.post(() -> finish(this, last, false));
        }

        private void session(int port) {
            String why = "the session ended";
            try {
                Socket s = reach(port);
                if (s == null) return;
                DatagramSocket u = udpSocket();
                udp = u;
                if (closed) {
                    u.close();
                    return;
                }
                thread("mice-rtp", () -> receive(u));
                thread("mice-video", this::decode);
                s.setSoTimeout(wfd.timeoutSeconds * 1000 + 10_000);
                InputStream in = s.getInputStream();
                MiceRtsp parser = new MiceRtsp();
                byte[] b = new byte[4096];
                int n;
                while (!closed && (n = in.read(b)) > 0) {
                    if (!parser.feed(b, n)) throw new IOException("an RTSP message that is too long");
                    MiceRtsp.Message m;
                    while ((m = parser.next()) != null) {
                        synchronized (wfd) {
                            for (String out : wfd.on(m)) send(out);
                            if (wfd.state == MiceWfd.PLAYING && !playing) {
                                playing = true;
                                heard = SystemClock.elapsedRealtime();
                                last.format(wfd.width, wfd.height, wfd.fps);
                                main.post(this::show);
                                line("playing " + wfd.width + "x" + wfd.height + " at " + wfd.fps + ", "
                                        + (wfd.audio == MiceWfd.AUDIO_LPCM ? "LPCM" : wfd.audio == MiceWfd.AUDIO_AAC ? "AAC" : "no") + " sound");
                            }
                            if (wfd.state == MiceWfd.DONE) throw new IOException(wfd.why);
                        }
                    }
                }
            } catch (SocketTimeoutException e) {
                why = "the computer went quiet";
            } catch (IOException e) {
                why = e.getMessage();
            }
            String last = why;
            main.post(() -> finish(this, last, false));
        }

        /** Connects to the computer's RTSP port. Null when the session was closed meanwhile. */
        private Socket reach(int port) throws IOException {
            long end = SystemClock.elapsedRealtime() + MiceDirect.TRY_MS;
            while (true) {
                Socket s = new Socket();
                rtsp = s;
                if (closed) return null;
                try {
                    s.connect(new InetSocketAddress(peer, port), 10_000);
                    line("reached the computer");
                    return s;
                } catch (IOException e) {
                    MiceService.close(s);
                    if (closed) return null;
                    // over the network the computer said it was ready, so one try is enough
                    if (mice != null || SystemClock.elapsedRealtime() > end) {
                        throw new IOException("could not reach the computer on port " + port + ": " + e.getMessage());
                    }
                    SystemClock.sleep(MiceDirect.WAIT_MS);
                }
            }
        }

        private DatagramSocket udpSocket() throws IOException {
            DatagramSocket u = new DatagramSocket(null);
            u.setReuseAddress(true);
            u.setReceiveBufferSize(2 << 20);
            u.bind(new InetSocketAddress(RTP_PORT));
            u.setSoTimeout(1000);
            return u;
        }

        private void receive(DatagramSocket u) {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
            MiceTs ts = new MiceTs(this);
            byte[] b = new byte[2048];
            DatagramPacket p = new DatagramPacket(b, b.length);
            while (!closed) {
                try {
                    p.setLength(b.length);
                    u.receive(p);
                    if (!peer.equals(p.getAddress())) continue;
                    heard = SystemClock.elapsedRealtime();
                    ts.rtp(b, p.getLength());
                    bytesIn += p.getLength();
                    if (playing) report();
                } catch (SocketTimeoutException e) {
                    if (playing && SystemClock.elapsedRealtime() - heard > LOST_MS) {
                        main.post(() -> finish(this, "no picture or sound for a while", false));
                        return;
                    }
                } catch (IOException e) {
                    return;
                }
            }
        }

        /** 2.51.1: how the cast runs, every ten seconds for the first minute and then once a minute. */
        private void report() {
            long now = SystemClock.elapsedRealtime();
            if (reported == 0) reported = now;
            long ms = now - reported;
            if (ms < (reports < 6 ? 10_000 : 60_000)) return;
            reported = now;
            reports++;
            AirPlayVideo v = video;
            int[] d = v == null ? new int[3] : v.delay();
            int[] paced = v == null ? null : v.paced();
            line(MiceReport.text(ms, pictures, d[2], bytesIn, gaps, worst, d[0], d[1]) + MiceReport.paced(paced));
            last.window(d[0], d[2]);
            keep();
            pictures = bytesIn = gaps = worst = 0;
        }

        /** 2.52: written with each LOG line and once at the end, so a session of any length is there to read. */
        private void keep() {
            if (!last.worthKeeping()) return;
            String text = last.file(res);
            ctl.post(() -> writeStatus(AirControl.LAST_FILE, text));
        }

        private void decode() {
            long[] pts = new long[1];
            try {
                int n;
                while (!closed && (n = ring.take(frame, pts, 200)) >= 0) {
                    AirPlayVideo v = video;
                    if (n > 0 && v != null && !closed) v.frame(n, false, pts[0]);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void video(byte[] data, int length, long ptsUs) {
            byte[] better = H264Sps.patch(data, length);
            if (better != null && !patched) {
                patched = true;
                line("told the decoder not to hold pictures back");
            }
            if (!ring.put(better == null ? data : better, better == null ? length : better.length, ptsUs)) {
                last.full();
                askKeyPicture();
            }
            pictures++;
            last.picture(SystemClock.elapsedRealtime());
            worst = Math.max(worst, ring.size());
        }

        @Override
        public void audio(boolean pcm, byte[] data, int offset, int length) {
            if (!closed) audio.packet(pcm, pcm ? wfd.audioRate : 48000, data, offset, length);
        }

        @Override
        public void lost() {
            last.gap();
            askKeyPicture();
        }

        /** After anything was lost. The LOG counts both kinds as gaps, as it did before 2.52. */
        private void askKeyPicture() {
            gaps++;
            long now = SystemClock.elapsedRealtime();
            if (now - askedKey < 1000) return;
            askedKey = now;
            ctl.post(() -> {
                synchronized (wfd) {
                    String r = wfd.keyPictureRequest();
                    if (r != null) send(r);
                }
            });
        }

        /** Not on the main thread. */
        private void send(String text) {
            Socket s = rtsp;
            if (s == null) return;
            try {
                s.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                line("could not send to the computer: " + e.getMessage());
            }
        }

        private void show() {
            if (closed || link != this) return;
            videoW = wfd.width;
            videoH = wfd.height;
            if (video != null) video.size(wfd.width, wfd.height);
            session.connected();
            session.mirrorStarted();
            hold(true);
            status("MIRRORING FROM " + (sender.isEmpty() ? "A COMPUTER" : sender));
            openScreen();
        }

        /** Closes everything. With bye, tells the computer first. */
        void close(boolean bye) {
            closed = true;
            ring.close();
            ctl.post(() -> {
                if (bye) {
                    synchronized (wfd) {
                        String t = wfd.teardown();
                        if (t != null) send(t);
                    }
                    if (mice != null) try {
                        mice.getOutputStream().write(MiceMessage.stop(name, sourceId));
                    } catch (IOException ignored) {
                        // it has already gone
                    }
                }
                // waited here and not posted later: switching Miracast off quits this thread after what is queued
                if (bye) SystemClock.sleep(200);
                MiceService.close(rtsp);
                MiceService.close(mice);
                DatagramSocket u = udp;
                if (u != null) u.close();
            });
        }
    }

    /** Main thread. Safe to call twice for the same session. */
    private void finish(Link l, String why, boolean bye) {
        if (link != l) return;
        link = null;
        line("session over: " + why);
        AirPlayVideo v = video;
        if (l.playing && v != null) {
            int[] d = v.delay();
            l.last.window(d[0], d[2]);
            l.keep();
        }
        l.close(bye);
        session.reset();
        closeScreen();
        audio.stop();
        if (video != null) video.stop();
        videoW = videoH = 0;
        sender = "";
        hold(false);
        release();
        if (server != null) status("READY AS " + name);
    }

    @Override
    void endSession() {
        if (link != null) finish(link, "ended on the TV", true);
    }

    @Override
    int frames() {
        AirPlayVideo v = video;
        return v == null ? -1 : v.shown();
    }

    @Override
    void surface(Surface s) {
        if (video != null) video.surface(s);
    }

    // ------------------------------------------------------------------ small things

    private void status(String text) {
        ctl.post(() -> writeStatus(AirControl.MIRA_STATUS_FILE, text));
    }

    @Override
    public void line(String text) {
        android.util.Log.i("DeckMiracast", text);
        append(ctl, "MIRACAST " + text);
    }

    private static void thread(String threadName, Runnable r) {
        Thread t = new Thread(r, threadName);
        t.setDaemon(true);
        t.start();
    }

    private static void close(java.io.Closeable c) {
        try {
            if (c != null) c.close();
        } catch (IOException ignored) {
            // closing is all that was wanted
        }
    }

    @Override
    public void onDestroy() {
        running = null;
        endSession();
        stopReceiver();
        main.removeCallbacksAndMessages(null);
        AirPlayVideo v = video;
        video = null;
        if (v != null) v.destroy();
        new File(getFilesDir(), AirControl.BEACON_FILE).delete();
        status("OFF");
        ctlThread.quitSafely();
        gone(main);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
