package com.nokoding.deck;

import java.util.List;

/**
 * 2.55 SPOTIFY: the words on the tile, made from what SpotCore knows. Pure Java, so every "nothing to show" case is
 * tested. Song, artist and device names are only ever drawn.
 */
final class SpotFace {
    boolean signedIn, playing, controls, hasTimes;
    /** 2.56: why a control is grey, "" when it works. */
    String whyPlay = "", whyPrev = "", whyNext = "", whyVolume = "";
    /** 0 to 100, -1 when not known. */
    int volume = -1;
    /** The one line of the closed tile. */
    String line = "";
    String title = "", artist = "", device = "", message = "";
    /** Words on the empty cover square, "" when a picture belongs there. */
    String noCover = "";
    Object cover;
    long posMs, durMs;
    /** Null while the list is fetched. */
    List<SpotModel.Device> devices;
    /** What the list says when it has no rows. */
    String listNote = "";

    /** 2.58: PLAY ON THIS TV. mine is this box in Spotify's list (the first row stands for it), others the rest. */
    SpotModel.Device mine;
    List<SpotModel.Device> others = new java.util.ArrayList<>();
    String tvTag = "", tvHead = "", tvUnder = "", tvThen = "", tvNotice = "";
    int tvState;
    /** INSTALL SPOTIFY's rows. */
    List<StoreList.Store> stores = new java.util.ArrayList<>();

    /** How many rows the device page has. */
    int rows() {
        if (tvState == SpotTv.INSTALL) return stores.size();
        return tvState != SpotTv.IDLE ? 0 : 1 + others.size();
    }

    /** appOn: Spotify's TV app is installed and on, else no listed device can be this box. */
    SpotFace tv(SpotTv tv, String[] boxNames, boolean appOn) {
        if (!controls) return this;
        mine = appOn ? SpotTv.mine(devices, boxNames) : null;
        others = SpotTv.others(devices, mine);
        tvTag = mine == null ? "" : mine.active ? "PLAYING HERE" : mine.restricted ? "CANNOT BE CONTROLLED" : "";
        tvState = tv.state();
        tvHead = tv.head();
        tvUnder = tv.under();
        tvThen = tv.then();
        stores = tv.stores();
        tvNotice = tv.notice();
        if (devices != null) listNote = others.isEmpty() && mine == null ? (message.isEmpty() ? "NO OTHER DEVICE. OPEN SPOTIFY ON ONE OF THEM" : message) : "";
        if (tvState != SpotTv.IDLE) message = line = tvHead;
        return this;
    }

    static final String NAME = "SPOTIFY";

    static SpotFace of(SpotCore.View v, long now) { return of(v, now, Knock.IDLE, ""); }

    /** ask is Knock's state after OK on the signed out tile, phone the name of the phone that was knocked. */
    static SpotFace of(SpotCore.View v, long now, int ask, String phone) { return of(v, now, ask, phone, ""); }

    /** has is the phone's Visor Link version, for OLD_LINK. */
    static SpotFace of(SpotCore.View v, long now, int ask, String phone, String has) {
        SpotFace f = new SpotFace();
        f.signedIn = v.signedIn;
        f.devices = v.devices;
        f.message = message(v, now);
        if (!v.signedIn) {
            signedOut(f, v.revoked, ask, phone, has);
            f.noCover = "";
            f.message = "";
            return f;
        }
        f.controls = true;
        SpotModel.Now n = v.now;
        controls(f, v);
        if (n == null) {
            f.title = v.asked ? "NOTHING PLAYING" : (f.message.isEmpty() ? "ASKING SPOTIFY" : "NO ANSWER YET");
            f.line = !f.message.isEmpty() ? f.message : f.title;
        } else {
            f.playing = n.playing;
            f.device = n.device.isEmpty() ? "" : "ON " + n.device;
            f.cover = v.cover;
            if (n.kind == SpotModel.AD) f.title = "ADVERT";
            else if (n.kind == SpotModel.OTHER || n.title.isEmpty()) f.title = "SOMETHING PRIVATE OR HIDDEN";
            else {
                f.title = n.title;
                f.artist = n.artist;
                if (n.local) f.noCover = "LOCAL FILE";
                else if (n.cover.isEmpty()) f.noCover = "NO COVER";
            }
            f.durMs = n.durMs;
            f.posMs = SpotCore.position(v, now);
            f.hasTimes = n.durMs > 0;
            f.line = f.artist.isEmpty() ? f.title : f.title + "  //  " + f.artist;
        }
        f.listNote = v.devices == null ? "LOOKING FOR DEVICES" : (v.devices.isEmpty()
                ? (f.message.isEmpty() ? "NO DEVICES. OPEN SPOTIFY ON ONE OF THEM" : f.message) : "");
        return f;
    }

    static final String PRESS = "PRESS OK TO SIGN IN ON YOUR PHONE";

    private static void signedOut(SpotFace f, boolean revoked, int ask, String phone, String has) {
        switch (ask) {
            case Knock.OLD_LINK:
                f.title = "UPDATE VISOR LINK ON YOUR PHONE";
                f.artist = "IT HAS " + (has == null || has.isEmpty() ? "AN OLDER ONE" : has) + ", IT NEEDS " + Knock.NEEDS_LINK;
                f.line = f.title + ". " + f.artist;
                break;
            case Knock.CHECK: f.title = f.line = "CHECK YOUR PHONE"; f.artist = phone; break;
            case Knock.FINISH: f.title = f.line = "FINISH ON YOUR PHONE"; f.artist = phone; break;
            case Knock.NO_ANSWER:
                f.title = "NO ANSWER YET";
                f.artist = f.line = "OPEN VISOR LINK ON YOUR PHONE AND TAP SPOTIFY";
                break;
            case Knock.PAIR_FIRST:
                f.title = "PAIR YOUR PHONE FIRST";
                f.artist = "SETUP → SYSTEM → PHONE LINK";
                f.line = f.title + ". " + f.artist;
                break;
            case Knock.LINK_OFF:
                f.title = "PHONE LINK IS OFF";
                f.artist = "TURN IT ON IN SETUP → SYSTEM → PHONE LINK";
                f.line = f.title + ". " + f.artist;
                break;
            default:
                f.title = revoked ? "SPOTIFY SIGNED THIS TV OUT" : "NOT SIGNED IN";
                f.artist = PRESS;
                f.line = (revoked ? "SIGNED OUT BY SPOTIFY" : "NOT SIGNED IN") + ". " + PRESS;
        }
    }

    static final String RESTRICTED = "SPOTIFY DOES NOT LET VISOR CONTROL THIS DEVICE";

    private static void controls(SpotFace f, SpotCore.View v) {
        SpotModel.Now n = v.now;
        String none = v.problem == SpotCore.NO_DEVICE || (n != null && !n.hasDevice) ? "NO ACTIVE DEVICE"
                : n == null ? (v.asked ? "NOTHING PLAYING" : "NO ANSWER FROM SPOTIFY YET") : "";
        if (n != null) f.volume = n.volume;
        if (n != null && n.restricted) {
            f.whyPlay = f.whyPrev = f.whyNext = f.whyVolume = RESTRICTED;
            return;
        }
        if (n != null && (n.playing ? n.noPause : n.noResume))
            f.whyPlay = "SPOTIFY WILL NOT " + (n.playing ? "PAUSE" : "RESUME") + " THIS NOW";
        if (!none.isEmpty()) {
            f.whyPrev = f.whyNext = f.whyVolume = none;
            return;
        }
        if (n.noPrev) f.whyPrev = "SPOTIFY WILL NOT GO BACK NOW";
        if (n.noNext) f.whyNext = "SPOTIFY WILL NOT SKIP NOW";
        if (n.volumeFixed) f.whyVolume = "THIS DEVICE HAS NO VOLUME CONTROL";
        else if (n.volume < 0) f.whyVolume = "THIS DEVICE DOES NOT REPORT ITS VOLUME";
    }

    /** The reason for the control the highlight is on (SpotNav's numbers), "" when it works. */
    String why(int at) {
        switch (at) {
            case SpotNav.TILE:
            case SpotNav.PLAY: return whyPlay;
            case SpotNav.PREV: return whyPrev;
            case SpotNav.NEXT: return whyNext;
            case SpotNav.VOLUME: return whyVolume;
            default: return "";
        }
    }

    static String message(SpotCore.View v, long now) {
        switch (v.problem) {
            case SpotCore.FORBIDDEN: return "SPOTIFY SAID NO. IT NEEDS PREMIUM AND YOUR ACCOUNT ON THE APP'S USER LIST";
            case SpotCore.WAIT: return "SPOTIFY ASKED TO WAIT " + Math.max(1, (v.retryUntil - now + 999) / 1000) + " SECONDS";
            case SpotCore.OFFLINE: return "NO INTERNET";
            case SpotCore.DOWN: return "SPOTIFY HAS A PROBLEM. TRYING AGAIN";
            case SpotCore.NO_DEVICE: return "NO ACTIVE DEVICE. PICK ONE WITH SWITCH DEVICE";
            case SpotCore.NOT_NOW: return "SPOTIFY WOULD NOT DO THAT JUST NOW";
            case SpotCore.REFUSED: return "SPOTIFY REFUSED THE SIGN IN. SIGN IN AGAIN WITH VISOR LINK";
            case SpotCore.BAD_CLIENT: return "SPOTIFY DOES NOT KNOW THAT CLIENT ID. SIGN IN AGAIN WITH VISOR LINK";
            case SpotCore.BAD_ANSWER: return "SPOTIFY SENT AN ANSWER VISOR COULD NOT READ";
            default: return "";
        }
    }

    /** "3:07" or "1:02:45". */
    static String time(long ms) {
        long s = Math.max(0, ms) / 1000, h = s / 3600, m = s / 60 % 60, x = s % 60;
        return (h > 0 ? h + ":" + (m < 10 ? "0" : "") : "") + m + ":" + (x < 10 ? "0" : "") + x;
    }
}
