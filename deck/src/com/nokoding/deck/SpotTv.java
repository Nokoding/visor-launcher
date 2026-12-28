package com.nokoding.deck;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 2.58 PLAY ON THIS TV: what OK on that row does, and the words for it. It is Spotify's own TV app that plays; Deck turns
 * it on or installs it when needed, opens it, waits for it in Spotify's device list and moves playback there, as SWITCH
 * DEVICE does. Pure Java, the TV is behind Host. Every method runs on one thread. Device names are only drawn and
 * compared, never logged.
 */
final class SpotTv {
    static final String PKG = SpotGet.PKG, ENABLE = "pm enable " + PKG;
    /** The row that is no other app: Deck downloads and installs. Not a package name. */
    static final String GET = "get";

    static final int MISSING = 0, OFF = 1, ON = 2;
    /** Host.turnOn's answers. */
    static final int TURNED = 0, NO_LINK = 1, REFUSED = 2;
    static final int IDLE = 0, ASK_ON = 1, TURNING_ON = 2, NO_ADB = 3, OPENING = 4, WAITING = 5, MOVING = 6, PLAYING = 7, NOT_SEEN = 8,
            INSTALL = 9, ARRIVED = 10, FAILED = 11, NEED_ALLOW = 12, DOWNLOADING = 13, CHECKING = 14, INSTALLING = 15, WRONG = 16;
    static final long ASK_MS = 2000, GIVE_UP_MS = 30_000, HARD_MS = 45_000, SETTLE_MS = 2500, DONE_MS = 4000, INSTALL_MS = 3 * 60_000;

    static final String W_ROW = "PLAY ON THIS TV", W_OFF = "SPOTIFY IS TURNED OFF ON THIS TV", W_TURN = "OK TURNS IT ON",
            W_TURNING = "TURNING SPOTIFY ON", W_NO_ADB = "VISOR HAS NO ADB LINK. IN THE PHONE'S ADB TERMINAL RUN:", W_THEN = "THEN PRESS OK",
            W_REFUSED = "THE TV DID NOT TURN SPOTIFY ON. IN THE PHONE'S ADB TERMINAL RUN:",
            W_OPENING = "OPENING SPOTIFY", W_WAITING = "WAITING FOR SPOTIFY", W_PLAYING = "PLAYING ON THIS TV", W_MOVED = "MOVED TO THIS TV. PRESS PLAY",
            W_SIGN_IN = "OPEN SPOTIFY ON THE TV AND SIGN IN ONCE, THEN TRY AGAIN", W_AGAIN = "OK TRIES AGAIN",
            W_INSTALL = "INSTALL SPOTIFY", W_GET = "INSTALL IT FOR ME", W_UPDATES = "KEEPS SPOTIFY UPDATED BY ITSELF",
            W_FROM_PHONE = "NO STORE HERE. ON A PHONE: SPOTIFY IN THE PLAY STORE, INSTALL ON MORE DEVICES",
            W_HERE = "SPOTIFY IS HERE", W_HERE_OK = "OK PLAYS ON THIS TV", W_NOT_OPEN = "ANDROID DID NOT OPEN SPOTIFY", W_YOURSELF = "LOOK FOR IT THERE YOURSELF",
            W_ALLOW = "VISOR MAY NOT INSTALL APPS YET", W_ALLOW_OK = "OK OPENS THE SETTING FOR VISOR. ALLOW IT, COME BACK AND PRESS OK",
            W_ALLOW_ADB = "IN THE PHONE'S ADB TERMINAL RUN: appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES allow",
            W_DOWNLOADING = "DOWNLOADING SPOTIFY", W_ANOTHER = "TRYING ANOTHER SOURCE", W_CANCEL = "BACK CANCELS",
            W_CHECKING = "CHECKING SPOTIFY'S SIGNATURE", W_INSTALLING = "INSTALLING SPOTIFY", W_ANSWER = "ANSWER ANDROID IF IT ASKS",
            W_REMOVE = "OK REMOVES IT";

    /** The small words at the right of a store's row. */
    static String tag(StoreList.Store s) {
        return StoreList.DOWNLOADER.equals(s.pkg) ? W_YOURSELF : StoreList.VENDING.equals(s.pkg) ? W_UPDATES : "";
    }

    interface Listed { void got(List<SpotModel.Device> list, int problem, long retryUntil); }

    interface Moved { void done(int problem, long retryUntil); }

    interface Answer { void said(int result); }

    interface Found { void stores(List<StoreList.Store> found); }

    /** How INSTALL IT FOR ME goes, told on the one thread. */
    interface Install {
        /** percent, or -1 and the megabytes so far. */
        void downloading(int percent, int megabytes);
        void another();
        void checking();
        void installing();
        /** A SpotGet result. */
        void done(int why);
    }

    interface Host {
        long now();
        void later(Runnable r, long ms);
        /** MISSING, OFF or ON. */
        int app();
        /** pm enable over Deck's own adb, off the main thread; answers TURNED, NO_LINK or REFUSED on this thread. */
        void turnOn(Answer a);
        /** Starts Spotify and remembers what was in front. False when Android refused. */
        boolean open();
        void devices(Listed l);
        void move(String id, Moved m);
        /** Something is playing right now (not paused). */
        boolean playing();
        /** The names this box may have in Spotify's list. */
        String[] boxNames();
        /** Back to what was in front, if that leaves the music alone. */
        void goBack();
        /** This TV's stores, read off the main thread and told on this one. */
        void stores(Found f);
        boolean openStore(StoreList.Store s);
        /** Android lets Deck install apps. */
        boolean mayInstall();
        boolean openAllow();
        /** Download, check and install, off the main thread. */
        void install(Install w);
        void cancelInstall();
        /** Android's own uninstall question for Spotify. */
        void remove();
        /** Listen for the app being installed, or stop. */
        void watchInstall(boolean on);
        /** A short note over whatever is on screen. */
        void say(String words);
        void changed();
    }

    private final Host host;
    private int state = IDLE;
    /** Goes up with every new start and cancel, so a late answer is dropped. */
    private int run;
    private long deadline;
    private boolean opened, refused, noSetting;
    private Set<String> before;
    private int lastProblem;
    private long retryUntil;
    private String failed = "", playingWords = W_PLAYING, progress = "";
    private List<StoreList.Store> stores = new ArrayList<>();
    /** What stands over the install list after a download that did not work. */
    private String notice = "";

    SpotTv(Host host) { this.host = host; }

    int state() { return state; }

    /** Something runs that another OK must not start a second time. */
    boolean busy() {
        return state == TURNING_ON || state == OPENING || state == WAITING || state == MOVING || getting();
    }

    private boolean getting() { return state == DOWNLOADING || state == CHECKING || state == INSTALLING; }

    List<StoreList.Store> stores() { return stores; }

    String notice() { return notice; }

    // ------------------------------------------------------------------ keys

    /** OK on PLAY ON THIS TV. */
    void press() {
        if (busy() || state == WRONG) return;
        int app = host.app();
        if (app == MISSING) {
            notice = "";
            list();
        } else if (app == OFF) {
            run++;
            to(ASK_ON);
        } else {
            start();
        }
    }

    /** OK while the tile shows something of this. row is the highlighted store. */
    void ok(int row) {
        switch (state) {
            case ASK_ON:
                turn();
                break;
            case NO_ADB:
                // the phone may have turned it on by now
                if (host.app() == OFF) turn(); else press();
                break;
            case INSTALL:
                if (host.app() != MISSING) {
                    arrived();
                } else if (row >= 0 && row < stores.size()) {
                    StoreList.Store s = stores.get(row);
                    if (GET.equals(s.pkg)) get();
                    else if (!host.openStore(s)) host.say("ANDROID DID NOT OPEN " + s.label);
                }
                break;
            case NEED_ALLOW:
                if (host.mayInstall()) get();
                else if (!host.openAllow()) {
                    noSetting = true;
                    host.changed();
                }
                break;
            case WRONG:
                if (host.app() == MISSING) reset(); else host.remove();
                break;
            case NOT_SEEN:
            case FAILED:
            case ARRIVED:
            case PLAYING:
                press();
                break;
            default:
                break;
        }
    }

    /** Back. True when it put something away or cancelled a download; a wait for Spotify carries on by itself. */
    boolean cancel() {
        if (state == DOWNLOADING || state == CHECKING) {
            reset();
            return true;
        }
        if (state == IDLE || busy() || state == WRONG) return false;
        reset();
        return true;
    }

    void reset() {
        if (state == IDLE) return;
        if (state == DOWNLOADING || state == CHECKING) host.cancelInstall();
        run++;
        host.watchInstall(false);
        to(IDLE);
    }

    /** A package was added, or the tile came back on screen. */
    void arrived() {
        if (state == WRONG && host.app() == MISSING) reset();
        if (state != INSTALL || host.app() == MISSING) return;
        run++;
        host.watchInstall(false);
        to(ARRIVED);
        host.say(W_HERE + ". OPEN THE CONTROL CENTER TO PLAY ON THIS TV");
    }

    // ------------------------------------------------------------------ INSTALL SPOTIFY

    private static StoreList.Store forMe() { return new StoreList.Store(GET, "", W_GET); }

    /** The list: the row for Deck's own way first, the stores as soon as they are read. */
    private void list() {
        final int r = ++run;
        stores = new ArrayList<>();
        stores.add(forMe());
        host.watchInstall(true);
        to(INSTALL);
        host.stores(found -> {
            if (r != run || state != INSTALL) return;
            List<StoreList.Store> all = new ArrayList<>();
            all.add(forMe());
            all.addAll(found);
            stores = all;
            host.changed();
        });
    }

    private void get() {
        final int r = ++run;
        host.watchInstall(false);
        if (!host.mayInstall()) {
            noSetting = false;
            to(NEED_ALLOW);
            return;
        }
        progress = "";
        to(DOWNLOADING);
        host.install(new Install() {
            @Override public void downloading(int percent, int megabytes) {
                if (r != run || state != DOWNLOADING) return;
                String p = percent >= 0 ? percent + "%" : megabytes + " MB";
                if (p.equals(progress)) return;
                progress = p;
                host.changed();
            }

            @Override public void another() {
                if (r != run || (state != DOWNLOADING && state != CHECKING)) return;
                progress = W_ANOTHER;
                to(DOWNLOADING);
            }

            @Override public void checking() {
                if (r == run && state == DOWNLOADING) to(CHECKING);
            }

            @Override public void installing() {
                if (r != run || !getting()) return;
                to(INSTALLING);
                host.later(() -> { if (r == run && state == INSTALLING) got(SpotGet.INSTALL_FAILED); }, INSTALL_MS);
            }

            @Override public void done(int why) {
                if (r == run && getting()) got(why);
            }
        });
    }

    private void got(int why) {
        run++;
        if (why == SpotGet.OK) {
            to(ARRIVED);
            host.say(W_HERE + ". OPEN THE CONTROL CENTER TO PLAY ON THIS TV");
        } else if (why == SpotGet.CANCELLED) {
            to(IDLE);
        } else if (why == SpotGet.NONE) {
            // "try a store below": the list is right there
            notice = SpotGet.words(why);
            host.say(notice);
            list();
        } else {
            failed = SpotGet.words(why);
            to(why == SpotGet.WRONG_INSTALLED ? WRONG : FAILED);
            host.say(failed);
        }
    }

    // ------------------------------------------------------------------ the way to playing

    private void turn() {
        final int r = ++run;
        to(TURNING_ON);
        host.turnOn(result -> {
            if (r != run || state != TURNING_ON) return;
            if (result == TURNED && host.app() == ON) start();
            else {
                refused = result != NO_LINK;
                to(NO_ADB);
            }
        });
    }

    private void start() {
        final int r = ++run;
        opened = false;
        before = null;
        lastProblem = SpotCore.OK;
        retryUntil = 0;
        deadline = host.now() + GIVE_UP_MS;
        to(OPENING);
        host.later(() -> { if (r == run && (state == OPENING || state == WAITING)) giveUp(); }, GIVE_UP_MS);
        // a transfer that never answers must not leave the row waiting for good
        host.later(() -> { if (r == run && state == MOVING) giveUp(); }, HARD_MS);
        ask(r);
    }

    private void ask(final int r) {
        if (r != run || (state != OPENING && state != WAITING)) return;
        host.devices((list, problem, until) -> {
            if (r != run || (state != OPENING && state != WAITING)) return;
            lastProblem = problem;
            retryUntil = until;
            if (fatal(problem)) {
                fail(problem);
                return;
            }
            if (list == null) {
                again(r);
                return;
            }
            SpotModel.Device d = pick(list, host.boxNames(), opened ? before : null);
            if (d != null) {
                move(r, d);
            } else if (!opened) {
                before = new HashSet<>();
                for (SpotModel.Device x : list) before.add(x.id);
                openNow(r);
            } else {
                again(r);
            }
        });
    }

    private void openNow(int r) {
        if (!host.open()) {
            failed = W_NOT_OPEN;
            to(FAILED);
            return;
        }
        opened = true;
        to(WAITING);
        host.say(W_WAITING);
        again(r);
    }

    private void again(final int r) {
        long now = host.now(), next = Math.max(now + ASK_MS, retryUntil);
        if (next >= deadline) {
            // nothing more can be asked inside the 30 seconds
            if (lastProblem == SpotCore.WAIT) giveUp();
            return;
        }
        host.later(() -> ask(r), next - now);
    }

    private void giveUp() {
        run++;
        if (lastProblem != SpotCore.OK) {
            fail(lastProblem);
        } else if (opened) {
            to(NOT_SEEN);
        } else {
            fail(SpotCore.OFFLINE);
        }
        host.say(state == NOT_SEEN ? W_SIGN_IN : failed);
    }

    private void move(final int r, final SpotModel.Device d) {
        to(MOVING);
        host.move(d.id, (problem, until) -> {
            if (r != run || state != MOVING) return;
            if (problem == SpotCore.OK) {
                moved(r);
                return;
            }
            retryUntil = until;
            lastProblem = problem == SpotCore.NO_DEVICE ? SpotCore.OK : problem;
            if (!retry(problem)) {
                fail(problem);
            } else if (!opened && problem == SpotCore.NO_DEVICE) {
                // listed, but asleep: open it and look again
                before = new HashSet<>();
                openNow(r);
            } else {
                to(opened ? WAITING : OPENING);
                again(r);
            }
        });
    }

    private void moved(final int r) {
        playingWords = host.playing() ? W_PLAYING : W_MOVED;
        to(PLAYING);
        host.say(playingWords);
        if (opened) host.later(() -> { if (r == run) host.goBack(); }, SETTLE_MS);
        host.later(() -> { if (r == run && state == PLAYING) to(IDLE); }, DONE_MS);
    }

    private static boolean retry(int problem) {
        return problem == SpotCore.NO_DEVICE || problem == SpotCore.WAIT || problem == SpotCore.OFFLINE || problem == SpotCore.DOWN;
    }

    private static boolean fatal(int problem) {
        return problem == SpotCore.SIGNED_OUT || problem == SpotCore.FORBIDDEN || problem == SpotCore.BAD_CLIENT || problem == SpotCore.REFUSED;
    }

    private void fail(int problem) {
        SpotCore.View v = new SpotCore.View();
        v.problem = problem;
        v.retryUntil = retryUntil;
        String s = SpotFace.message(v, host.now());
        failed = problem == SpotCore.SIGNED_OUT ? "SPOTIFY IS SIGNED OUT" : s.isEmpty() ? "SPOTIFY WOULD NOT DO THAT JUST NOW" : s;
        to(FAILED);
    }

    private void to(int s) {
        state = s;
        host.changed();
    }

    // ------------------------------------------------------------------ words

    /** The headline, "" when there is nothing of this to show. */
    String head() {
        switch (state) {
            case ASK_ON: return W_OFF;
            case TURNING_ON: return W_TURNING;
            case NO_ADB: return refused ? W_REFUSED : W_NO_ADB;
            case OPENING: return W_OPENING;
            case WAITING:
            case MOVING: return opened ? W_WAITING : W_OPENING;
            case PLAYING: return playingWords;
            case NOT_SEEN: return W_SIGN_IN;
            case INSTALL: return notice.isEmpty() ? W_INSTALL : notice;
            case NEED_ALLOW: return W_ALLOW;
            case DOWNLOADING: return progress.isEmpty() ? W_DOWNLOADING : W_DOWNLOADING + "  " + progress;
            case CHECKING: return W_CHECKING;
            case INSTALLING: return W_INSTALLING;
            case ARRIVED: return W_HERE;
            case WRONG:
            case FAILED: return failed;
            default: return "";
        }
    }

    /** What stands under the headline. */
    String under() {
        switch (state) {
            case ASK_ON: return W_TURN;
            case NO_ADB: return ENABLE;
            case NOT_SEEN:
            case FAILED: return W_AGAIN;
            case NEED_ALLOW: return noSetting ? W_ALLOW_ADB : W_ALLOW_OK;
            case DOWNLOADING:
            case CHECKING: return W_CANCEL;
            case INSTALLING: return W_ANSWER;
            case ARRIVED: return W_HERE_OK;
            case WRONG: return W_REMOVE;
            default: return "";
        }
    }

    /** A last line. In the install list: what to do when this TV has no store. */
    String then() {
        if (state == NO_ADB || (state == NEED_ALLOW && noSetting)) return W_THEN;
        // only Deck's own row
        return state == INSTALL && stores.size() == 1 ? W_FROM_PHONE : "";
    }

    // ------------------------------------------------------------------ which device is this box

    private static String plain(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; s != null && i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(c);
        }
        return b.toString().toLowerCase(Locale.ROOT);
    }

    static boolean tvType(SpotModel.Device d) { return "tv".equalsIgnoreCase(d.type); }

    /** The one device that is surely this box: type TV and the box's own name. Null when none or more than one. */
    static SpotModel.Device mine(List<SpotModel.Device> list, String[] names) {
        SpotModel.Device found = null;
        for (int i = 0; list != null && i < list.size(); i++) {
            SpotModel.Device d = list.get(i);
            String n = plain(d.name);
            if (!tvType(d) || d.id.isEmpty() || n.isEmpty()) continue;
            for (String own : names) {
                if (!n.equals(plain(own))) continue;
                if (found != null) return null;
                found = d;
                break;
            }
        }
        return found;
    }

    /** What to move to: this box by name, else the only TV that was not there before Spotify was opened. */
    static SpotModel.Device pick(List<SpotModel.Device> list, String[] names, Set<String> before) {
        SpotModel.Device m = mine(list, names);
        if (m != null) return m.restricted ? null : m;
        if (before == null) return null;
        SpotModel.Device found = null;
        for (SpotModel.Device d : list) {
            if (!tvType(d) || d.restricted || before.contains(d.id)) continue;
            if (found != null) return null;
            found = d;
        }
        return found;
    }

    /** The list without the device the PLAY ON THIS TV row already stands for. */
    static List<SpotModel.Device> others(List<SpotModel.Device> list, SpotModel.Device mine) {
        ArrayList<SpotModel.Device> out = new ArrayList<>();
        for (int i = 0; list != null && i < list.size(); i++) if (list.get(i) != mine) out.add(list.get(i));
        return out;
    }

    // ------------------------------------------------------------------ the way back

    /**
     * Where to go after playback has moved: "" stays, self is Deck's home, else the app that was in front. An app that was
     * playing sound would likely start again and take the sound from Spotify, so Deck's home is taken instead.
     */
    static String backTo(String front, boolean deckHome, boolean sound, String self) {
        if (PKG.equals(front)) return "";
        if (deckHome || front == null || front.equals(self) || sound) return self;
        return front;
    }
}
