package com.nokoding.deck;

import java.util.HashMap;

/**
 * 2.62 mouse and keyboard: who may, and who is, in control. Pure Java, the clock comes in with every call. One phone at a
 * time. A phone without permission gets the card (202 while it keeps asking), a no is quiet for 30 seconds. A phone with
 * permission waits while the helper starts (202), then gets its session (200). Only permit() gives permission, and only the
 * card on the TV calls it.
 */
final class VmkDesk {
    static final long QUIET_MS = 30_000, CARD_MS = 70_000, LEFT_MS = 6_000, START_MS = 30_000, READY_MS = 10_000;
    private static final int IDLE = 0, CARD = 1, STARTING = 2, READY = 3, LIVE = 4;

    interface Host {
        boolean allowed(String deviceId);
        /** Remembers the yes. */
        void grant(String deviceId);
        /** Show the card for this request. */
        void card(int id, String name);
        /** Start the helper and the listener, then call ready() or failed() with this id. */
        void start(int id);
        /** A live or ready session must end, with this BYE reason. */
        void end(int id, int reason);
    }

    private final Host host;
    private final HashMap<String, Long> quiet = new HashMap<>();
    private int state = IDLE, id;
    private String device = "", name = "";
    private long since, asked;
    private String answer = "";
    private String failedDevice = "", failedCode = "";
    private long failedAt;

    VmkDesk(Host host) { this.host = host; }

    private static PackRoutes.Reply error(int status, String code, String words) {
        return new PackRoutes.Reply(status, "{\"code\":\"" + code + "\",\"error\":\"" + words + "\"}");
    }

    private static PackRoutes.Reply asking() { return new PackRoutes.Reply(202, "{\"state\":\"asking\"}"); }

    /** POST /control/open. */
    synchronized PackRoutes.Reply open(String deviceId, String deviceName, long now) {
        tick(now);
        if (state != IDLE && !device.equals(deviceId)) return error(409, "busy", "another phone is in control");
        if (!host.allowed(deviceId)) {
            if (state == CARD) {
                asked = now;
                return asking();
            }
            Long until = quiet.get(deviceId);
            if (until != null && now < until) return error(403, "refused", "the TV said no");
            begin(CARD, deviceId, deviceName, now);
            host.card(id, name);
            return asking();
        }
        if (failedDevice.equals(deviceId) && now - failedAt < READY_MS) {
            failedDevice = "";
            if ("refused".equals(failedCode)) return error(403, "refused", "the TV could not show its card, open Visor on the TV");
            return error(503, failedCode, "noadb".equals(failedCode) ? "ADB LAB on the TV is not connected" : "this TV does not allow virtual devices");
        }
        if (state == STARTING) return asking();
        if (state == READY) {
            state = LIVE;
            since = now;
            return new PackRoutes.Reply(200, answer);
        }
        if (state == LIVE) host.end(id, VmkLink.BYE_TAKEN);   // the same phone again: it lost the first one
        begin(STARTING, deviceId, deviceName, now);
        host.start(id);
        return asking();
    }

    private void begin(int to, String deviceId, String deviceName, long now) {
        state = to;
        id++;
        device = deviceId;
        name = deviceName;
        since = asked = now;
        answer = "";
    }

    private void idle() {
        state = IDLE;
        device = name = answer = "";
    }

    private void fail(String code, long now) {
        failedDevice = device;
        failedCode = code;
        failedAt = now;
        idle();
    }

    /** True while this card should still be up. */
    synchronized boolean cardUp(int request, long now) {
        tick(now);
        return state == CARD && id == request;
    }

    synchronized long cardLeft(long now) { return state == CARD ? Math.max(0, since + CARD_MS - now) : 0; }

    /** OK on the card. */
    synchronized boolean permit(int request, long now) {
        tick(now);
        if (state != CARD || id != request) return false;
        host.grant(device);
        idle();   // the phone's next ask starts the helper
        return true;
    }

    /** Back on the card, or the card left without an answer. */
    synchronized boolean refuse(int request, long now) {
        tick(now);
        if (state != CARD || id != request) return false;
        quiet.put(device, now + QUIET_MS);
        idle();
        return true;
    }

    /** The card could not be shown. */
    synchronized void noCard(int request, long now) {
        if (state != CARD || id != request) return;
        quiet.put(device, now + QUIET_MS);
        failedDevice = device;
        failedCode = "refused";
        failedAt = now;
        idle();
    }

    /** The helper and the listener stand: json is the 200 answer. False when nobody wants it any more. */
    synchronized boolean ready(int request, String json, long now) {
        tick(now);
        if (state != STARTING || id != request) return false;
        state = READY;
        since = now;
        answer = json;
        return true;
    }

    /** code is noadb or nohid. */
    synchronized void failed(int request, String code, long now) {
        if (state == STARTING && id == request) fail(code, now);
    }

    /** The session of this request is over. */
    synchronized void ended(int request) {
        if (id == request && (state == LIVE || state == READY)) idle();
    }

    /** The name of the phone in control, or null. */
    synchronized String controller(long now) {
        tick(now);
        return state == LIVE ? name : null;
    }

    synchronized boolean busy(long now) {
        tick(now);
        return state != IDLE;
    }

    /** The permission is gone (deviceId null: everyone's), or the link is off. */
    synchronized void stop(String deviceId) {
        if (state == IDLE || (deviceId != null && !device.equals(deviceId))) return;
        if (state == LIVE || state == READY) host.end(id, VmkLink.BYE_STOPPED);
        idle();
    }

    private void tick(long now) {
        if (state == CARD && (now - since >= CARD_MS || now - asked >= LEFT_MS)) idle();
        else if (state == STARTING && now - since >= START_MS) fail("nohid", now);
        else if (state == READY && now - since >= READY_MS) {
            host.end(id, VmkLink.BYE_DONE);
            idle();
        }
    }
}
