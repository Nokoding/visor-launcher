package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The sink's side of a Wi-Fi Display session, M1 to M16, as a state machine: feed it what the source says, send what
 * it returns. The sink offers H.264 Constrained Baseline and Constrained High up to 720p60, 1080p30 or 1080p60, LPCM and AAC,
 * and no HDCP and no input back channel. No Android imports.
 */
final class MiceWfd {
    static final int NEW = 0, NEGOTIATING = 1, SETUP_SENT = 2, PLAY_SENT = 3, PLAYING = 4, PAUSED = 5,
            TEARDOWN_SENT = 6, DONE = 7;
    static final int AUDIO_NONE = 0, AUDIO_LPCM = 1, AUDIO_AAC = 2;

    /** CEA modes the sink takes: 640x480p60 (mandatory), 1280x720 at 60, 30, 25 and 24. 60 halves the wait for each picture. */
    static final int CEA_720 = 0x00008461;
    /** The same plus 1920x1080 at 30, 25 and 24. */
    static final int CEA_1080 = CEA_720 | 0x00011080;
    /** 2.52: the same as 1080p30 plus 1920x1080 at 60, CEA bit 8. */
    static final int CEA_1080P60 = CEA_1080 | 0x00000100;

    /** Width, height and frames per second for each CEA bit. */
    private static final int[][] CEA = {
        { 640, 480, 60 }, { 720, 480, 60 }, { 720, 480, 60 }, { 720, 576, 50 }, { 720, 576, 50 },
        { 1280, 720, 30 }, { 1280, 720, 60 }, { 1920, 1080, 30 }, { 1920, 1080, 60 }, { 1920, 1080, 60 },
        { 1280, 720, 25 }, { 1280, 720, 50 }, { 1920, 1080, 25 }, { 1920, 1080, 50 }, { 1920, 1080, 50 },
        { 1280, 720, 24 }, { 1920, 1080, 24 },
    };

    /** AirConfig.RES_720P60, RES_1080P30 or RES_1080P60. */
    private final int res;
    private final int rtpPort;
    private final String sinkName;
    private int cseq = 100, pending = -1;
    private String url = "rtsp://localhost/wfd1.0/streamid=0", session = "";

    int state = NEW;
    int width, height, fps, audio = AUDIO_NONE, audioRate = 48000, timeoutSeconds = 60;
    /** Why the session ended, for the log. */
    String why = "";

    MiceWfd(int res, int rtpPort, String sinkName) {
        this.res = res;
        this.rtpPort = rtpPort;
        this.sinkName = sinkName;
    }

    static String videoFormats(int res) {
        boolean hd = AirConfig.resHd(res), sixty = AirConfig.resSixty(res);
        String level = sixty ? "10" : hd ? "04" : "02"; // H.264 level 4.2, 4.0 or 3.2
        int cea = sixty ? CEA_1080P60 : hd ? CEA_1080 : CEA_720;
        String rest = String.format(Locale.ROOT, "%s %08X 00000000 00000000 00 0000 0000 00 none none", level, cea);
        // native mode: CEA table (0) and the index of 1080p60, 1080p30 or 720p60. Profile 02 is CHP, 01 is CBP.
        return (sixty ? "40" : hd ? "38" : "30") + " 00 02 " + rest + ", 01 " + rest;
    }

    private String value(String key) {
        switch (key) {
            case "wfd_video_formats": return videoFormats(res);
            case "wfd_audio_codecs": return "LPCM 00000003 00, AAC 00000001 00";
            case "wfd_client_rtp_ports": return "RTP/AVP/UDP;unicast " + rtpPort + " 0 mode=play";
            case "wfd_content_protection":
            case "wfd_display_edid":
            case "wfd_coupled_sink":
            case "wfd_uibc_capability":
            case "wfd_standby_resume_capability":
            case "wfd_3d_video_formats": return "none";
            case "wfd_connector_type": return "05";
            case "wfd_idr_request_capability": return "1";
            case "intel_friendly_name": return sinkName;
            default: return null; // a parameter the sink does not know is left out of the answer
        }
    }

    /** What to send back, in order. */
    List<String> on(MiceRtsp.Message m) {
        ArrayList<String> out = new ArrayList<>();
        if (state == DONE) return out;
        if (m.response) {
            answered(m, out);
            return out;
        }
        int c = m.cseq();
        switch (m.method) {
            case "OPTIONS": // M1, followed by our own M2
                out.add(MiceRtsp.response(c, "Public: org.wfa.wfd1.0, GET_PARAMETER, SET_PARAMETER\r\n", ""));
                out.add(MiceRtsp.request("OPTIONS", "*", next(), "Require: org.wfa.wfd1.0\r\n", ""));
                state = NEGOTIATING;
                break;
            case "GET_PARAMETER": // M3, or M16 (empty: keep alive)
                StringBuilder body = new StringBuilder();
                for (String line : m.body.split("\r\n")) {
                    String key = line.trim();
                    String v = value(key);
                    if (v != null) body.append(key).append(": ").append(v).append("\r\n");
                }
                out.add(MiceRtsp.response(c, "", body.toString()));
                break;
            case "SET_PARAMETER": // M4 (the chosen format) and M5 (the trigger)
                out.add(MiceRtsp.response(c, "", ""));
                set(m.body, out);
                break;
            default:
                out.add(MiceRtsp.response(c, "", ""));
        }
        return out;
    }

    private void set(String body, List<String> out) {
        String trigger = "";
        for (String line : body.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String key = line.substring(0, colon).trim(), v = line.substring(colon + 1).trim();
            if (key.equals("wfd_video_formats")) video(v);
            else if (key.equals("wfd_audio_codecs")) audio(v);
            else if (key.equals("wfd_presentation_URL")) {
                String first = v.split(" ")[0];
                if (first.startsWith("rtsp://")) url = first;
            } else if (key.equals("wfd_trigger_method")) trigger = v;
        }
        String session = this.session.isEmpty() ? "" : "Session: " + this.session + "\r\n";
        switch (trigger) {
            case "SETUP":
                out.add(sent(MiceRtsp.request("SETUP", url, next(),
                        "Transport: RTP/AVP/UDP;unicast;client_port=" + rtpPort + "\r\n", "")));
                state = SETUP_SENT;
                break;
            case "PLAY":
                out.add(sent(MiceRtsp.request("PLAY", url, next(), session, "")));
                state = PLAY_SENT;
                break;
            case "PAUSE":
                out.add(sent(MiceRtsp.request("PAUSE", url, next(), session, "")));
                state = PAUSED;
                break;
            case "TEARDOWN":
                why = "the computer stopped";
                out.add(sent(MiceRtsp.request("TEARDOWN", url, next(), session, "")));
                state = TEARDOWN_SENT;
                break;
            default:
                break;
        }
    }

    private void answered(MiceRtsp.Message m, List<String> out) {
        if (m.cseq() != pending) return; // the answer to M2 or to a request for a key picture
        pending = -1;
        if (m.status != 200) {
            why = "the computer refused with " + m.status;
            state = DONE;
            return;
        }
        if (state == SETUP_SENT) {
            String[] parts = m.header("session").split(";");
            session = parts[0].trim();
            for (String p : parts) {
                if (p.trim().startsWith("timeout=")) timeoutSeconds = Math.max(10, MiceRtsp.number(p.trim().substring(8), 60));
            }
            out.add(sent(MiceRtsp.request("PLAY", url, next(), "Session: " + session + "\r\n", "")));
            state = PLAY_SENT;
        } else if (state == PLAY_SENT) {
            state = PLAYING;
        } else if (state == TEARDOWN_SENT) {
            state = DONE;
        }
    }

    /** M8 from our side (Back on the remote), or null when there is nothing to tear down. */
    String teardown() {
        if (session.isEmpty() || state == TEARDOWN_SENT || state == DONE) return null;
        why = "ended on the TV";
        state = TEARDOWN_SENT;
        return sent(MiceRtsp.request("TEARDOWN", url, next(), "Session: " + session + "\r\n", ""));
    }

    /** M13: ask for a fresh key picture after lost packets. Null unless playing. */
    String keyPictureRequest() {
        if (state != PLAYING) return null;
        return MiceRtsp.request("SET_PARAMETER", "rtsp://localhost/wfd1.0", next(), "Session: " + session + "\r\n",
                "wfd_idr_request\r\n");
    }

    private String sent(String request) {
        pending = cseq;
        return request;
    }

    private int next() {
        return ++cseq;
    }

    private void video(String v) {
        String[] f = v.split(",")[0].trim().split("\\s+");
        if (f.length < 7) return;
        long cea = hex(f[4]), vesa = hex(f[5]), hh = hex(f[6]);
        if (cea != 0) {
            int bit = Long.numberOfTrailingZeros(cea);
            if (bit < CEA.length) {
                width = CEA[bit][0];
                height = CEA[bit][1];
                fps = CEA[bit][2];
            }
        } else if (vesa != 0 || hh != 0) {
            width = AirConfig.width(AirConfig.resHd(res)); // not offered; the decoder learns the true size from the stream
            height = AirConfig.height(AirConfig.resHd(res));
            fps = 30;
        }
    }

    private void audio(String v) {
        String[] f = v.split(",")[0].trim().split("\\s+");
        if (f.length < 2) return;
        audio = f[0].equals("AAC") ? AUDIO_AAC : f[0].equals("LPCM") ? AUDIO_LPCM : AUDIO_NONE;
        audioRate = audio == AUDIO_LPCM && hex(f[1]) == 1 ? 44100 : 48000;
    }

    private static long hex(String s) {
        try {
            return Long.parseLong(s, 16);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
