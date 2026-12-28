package com.nokoding.visorlink;

import com.nokoding.visorlink.adb.AdbKeys;

import java.util.ArrayList;
import java.util.List;

/** 2.53 test bridge: runs the phone's own OneTap and key code from Deck's tests. Test code only. */
public final class Tap253 {
    public final AdbKeys keys;
    public final List<String> said = new ArrayList<>(), connects = new ArrayList<>();
    public String pairedWith;
    public int pairedPort;
    /** Connecting works from this many tries on. */
    public boolean connectWorks = true, pairWorks = true;

    public Tap253() throws Exception { keys = AdbKeys.generate("test"); }

    /** {result, words} */
    public String[] run(int port, String token, boolean mayAsk) {
        OneTap.Phone p = new OneTap.Phone() {
            @Override public String publicKey() { return keys.publicKeyBase64(); }
            @Override public String checkCode() throws Exception { return keys.checkCode(); }
            @Override public String name() { return "Galaxy\nA15"; }
            @Override public byte[] decrypt(byte[] d) throws Exception { return keys.decrypt(d); }
            @Override public boolean canPair() { return true; }
            @Override public boolean pair(String h, int pp, String password) { pairedWith = password; pairedPort = pp; return pairWorks; }
            @Override public boolean connect(String h, int cp) { connects.add(h + ":" + cp); return connectWorks; }
            @Override public int findPairPort(String service) { return 40001; }
            @Override public int findConnectPort(String h) { return 0; }
            @Override public void say(String line) { said.add(line); }
            @Override public boolean cancelled() { return false; }
            @Override public void sleep(long ms) {
                try { Thread.sleep(5); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        };
        OneTap.Outcome o = new OneTap("127.0.0.1", port, token, p).run(mayAsk);
        return new String[] {String.valueOf(o.result), o.words};
    }
}
