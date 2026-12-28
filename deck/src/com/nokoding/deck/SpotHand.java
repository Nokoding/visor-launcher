package com.nokoding.deck;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;

/**
 * 2.55 SPOTIFY: how the sign in gets from the phone to the TV, after NoteServer has checked the address, the rate and
 * the pairing token. Pure Java. The link is plain HTTP, so Deck makes a key pair for each request, the TV and the phone
 * show the same short code for the public key, and the phone sends the sign in encrypted to it. Nothing is taken before
 * someone presses OK on the TV.
 *
 * POST /spotify/begin asks (202, an id and the key), GET /spotify/begin/id says how it stands, POST /spotify/token hands the
 * sign in over, GET /spotify/state says whether the TV is signed in. No answer and no log line ever holds a token or the
 * client id.
 */
final class SpotHand {
    static final int BODY_MAX = 4096;
    static final long ASK_MS = 120_000, SEND_MS = 60_000, QUIET_MS = 30_000;
    static final int ASK = 0, ACCEPTED = 1, REFUSED = 2, DONE = 3;

    interface Host {
        long now();
        /** Puts the card with the code on the TV. False when it could not. */
        boolean showCard(String id);
        boolean signedIn();
        boolean save(String clientId, String refresh);
        void log(String line);
    }

    private final Host host;
    private final SecureRandom random = new SecureRandom();

    private String id, deviceId, name, code;
    private KeyPair pair;
    private int state;
    private long until, quietUntil;

    SpotHand(Host host) { this.host = host; }

    static boolean takes(String path) { return path != null && (path.equals("/spotify/token") || path.equals("/spotify/state") || path.equals("/spotify/begin") || path.startsWith("/spotify/begin/")); }

    /** The first 12 hex of SHA-256 of the public key, in three groups. The phone computes the same. */
    static String codeOf(byte[] publicKey) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(publicKey);
            String digits = "0123456789ABCDEF";
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                if (i > 0 && i % 2 == 0) s.append(' ');
                s.append(digits.charAt((d[i] >> 4) & 15)).append(digits.charAt(d[i] & 15));
            }
            return s.toString();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    PackRoutes.Reply handle(String method, String path, String body, String device, String deviceName) {
        if ("/spotify/state".equals(path)) return "GET".equals(method) ? reply(200, "signedIn", host.signedIn()) : err(405, "method");
        if ("/spotify/begin".equals(path)) return "POST".equals(method) ? begin(device, deviceName) : err(405, "method");
        if (path.startsWith("/spotify/begin/")) return "GET".equals(method) ? status(path.substring("/spotify/begin/".length()), device) : err(405, "method");
        if ("/spotify/token".equals(path)) return "POST".equals(method) ? token(body, device) : err(405, "method");
        return err(404, "route");
    }

    private PackRoutes.Reply begin(String device, String deviceName) {
        synchronized (this) {
            long now = host.now();
            if (now < quietUntil) return reply(429, "code", "wait", "wait", (quietUntil - now + 999) / 1000);
            if (live(now) && !device.equals(deviceId)) return err(409, "busy");
        }
        final KeyPair fresh;
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            fresh = g.generateKeyPair();
        } catch (GeneralSecurityException e) {
            return err(503, "nokey");
        }
        byte[] pub = fresh.getPublic().getEncoded();
        String mine;
        synchronized (this) {
            byte[] b = new byte[16];
            random.nextBytes(b);
            StringBuilder s = new StringBuilder();
            for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
            id = mine = s.toString();
            deviceId = device;
            name = SpotModel.clean(deviceName, 40);
            pair = fresh;
            code = codeOf(pub);
            state = ASK;
            until = host.now() + ASK_MS;
        }
        if (!host.showCard(mine)) {
            synchronized (this) { if (mine.equals(id)) clear(); }
            return err(503, "nocard");
        }
        host.log("SPOTIFY SIGN IN ASKED");
        return reply(202, "id", mine, "key", Base64.getEncoder().encodeToString(pub));
    }

    private boolean live(long now) { return id != null && (state == ASK || state == ACCEPTED) && now < until; }

    private void clear() {
        id = null;
        pair = null;
    }

    private synchronized PackRoutes.Reply status(String want, String device) {
        long now = host.now();
        if (id == null || !id.equals(want) || !deviceId.equals(device) || (state != REFUSED && state != DONE && now >= until)) return reply(200, "state", "gone");
        return reply(200, "state", state == ASK ? "waiting" : state == ACCEPTED ? "ready" : state == REFUSED ? "refused" : "done");
    }

    // ------------------------------------------------------------------ the card

    /** {check code, phone's name}, or null when this request no longer asks. */
    synchronized String[] card(String want) {
        return id != null && id.equals(want) && state == ASK && host.now() < until ? new String[]{code, name} : null;
    }

    /** OK on the card. Nothing but SpotAskActivity calls this. */
    synchronized boolean accept(String want) {
        if (card(want) == null) return false;
        state = ACCEPTED;
        until = host.now() + SEND_MS;
        host.log("SPOTIFY SIGN IN ALLOWED ON THE TV");
        return true;
    }

    /** Back on the card, or the card closed with no answer. */
    synchronized void refuse(String want) {
        if (card(want) == null) return;
        state = REFUSED;
        pair = null;
        quietUntil = host.now() + QUIET_MS;
        host.log("SPOTIFY SIGN IN REFUSED ON THE TV");
    }

    // ------------------------------------------------------------------ the hand over

    private PackRoutes.Reply token(String body, String device) {
        final String clientId, refresh;
        synchronized (this) {
            JSONObject o;
            try {
                o = new JSONObject(body == null ? "" : body);
            } catch (JSONException e) {
                return err(400, "body");
            }
            if (id == null || !id.equals(o.optString("id", "")) || !deviceId.equals(device) || host.now() >= until) return err(404, "gone");
            if (state != ACCEPTED) return err(409, "state");
            try {
                byte[] key = rsa(Base64.getDecoder().decode(o.optString("k", "")));
                JSONObject in = new JSONObject(new String(open(key, Base64.getDecoder().decode(o.optString("iv", "")),
                        Base64.getDecoder().decode(o.optString("data", "")), id), StandardCharsets.UTF_8));
                java.util.Arrays.fill(key, (byte) 0);
                clientId = in.getString("c");
                refresh = in.getString("r");
            } catch (GeneralSecurityException | JSONException | IllegalArgumentException e) {
                clear();
                return err(400, "sealed");
            }
            // one try: the key is gone whatever happens next
            state = DONE;
            pair = null;
        }
        if (!host.save(clientId, refresh)) {
            synchronized (this) { clear(); }
            return err(400, "save");
        }
        host.log("SPOTIFY SIGNED IN");
        return reply(200, "ok", true);
    }

    private byte[] rsa(byte[] data) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        c.init(Cipher.DECRYPT_MODE, pair.getPrivate(), new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        return c.doFinal(data);
    }

    private static byte[] open(byte[] key, byte[] iv, byte[] data, String id) throws GeneralSecurityException {
        if (key.length != 32 || iv.length != 12) throw new GeneralSecurityException("shape");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(id.getBytes(StandardCharsets.US_ASCII));
        return c.doFinal(data);
    }

    private static PackRoutes.Reply reply(int status, Object... pairs) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i + 1 < pairs.length; i += 2) o.put((String) pairs[i], pairs[i + 1]);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return new PackRoutes.Reply(status, o.toString());
    }

    private static PackRoutes.Reply err(int status, String code) { return reply(status, "code", code); }
}
