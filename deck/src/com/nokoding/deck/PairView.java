package com.nokoding.deck;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * 2.23 Setup, NOTIFICATIONS, PAIRED DEVICES, PAIR NEW DEVICE. Opens the 2 minute pairing window, shows the QR code
 * (dark modules on a white tile with a quiet zone, so a phone camera reads it), the address, the 6 digit code and
 * the time left. The window closes on success, on timeout or when the screen is left. The QR is built once into a
 * small bitmap, one pixel per module, and drawn scaled without smoothing, so a frame costs one drawBitmap.
 * The code is plain HTTP on the home network: the screen says so.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class PairView extends TestScreen {
    private static final String TV_NAME = "Visor TV";
    private static final int QUIET = 4;

    private final NoteHub hub;
    private final String addr;
    private final int port;
    private String code = "";
    private Bitmap qr;
    private final Paint qp = new Paint(), white = Ui.fill();
    private final RectF box = new RectF();
    private long doneAt;
    private String doneName = "";
    private boolean closed;
    private final Runnable tick = this::invalidate;

    PairView(Context c, Host host, boolean reduce, NoteHub hub, String addr, int port) {
        super(c, host, reduce, true);
        this.hub = hub;
        this.addr = addr == null ? "" : addr;
        this.port = port;
        qp.setFilterBitmap(false);
        qp.setAntiAlias(false);
        setChips(new String[]{"NEW CODE", "EXIT"}, new float[]{190, 120});
        fresh();
    }

    /** A new window, a new code, a new QR. */
    private void fresh() {
        code = hub.openPairing();
        doneAt = 0;
        doneName = "";
        if (qr != null) { qr.recycle(); qr = null; }
        if (addr.isEmpty()) return;
        QrCode q = QrCode.encode(NoteLink.qrPayload(addr, port, code, TV_NAME));
        if (q == null) return;
        int n = q.size + QUIET * 2;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) px[y * n + x] = q.dark(x - QUIET, y - QUIET) ? 0xFF000000 : 0xFFFFFFFF;
        qr = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
    }

    @Override void stop() {
        closed = true;
        removeCallbacks(tick);
        hub.closePairing();
        if (qr != null) { qr.recycle(); qr = null; }
    }

    @Override void bind(InputDevice d) {}

    @Override void padKey(KeyEvent e, int code, boolean down, boolean first) {}

    @Override void otherKey(int code, boolean down, boolean first) {}

    @Override void motion(MotionEvent e) {}

    @Override void chipClicked(int idx) {
        if (idx == 0) { fresh(); invalidate(); } else exit(null);
    }

    @Override boolean animating(long now) { return false; }

    @Override
    void content(Canvas c, long now, float dt) {
        Ui.Theme t = Ui.T;
        head.setColor(t.text);
        c.drawText("PAIR A PHONE", 96, 112, head);
        small.setColor(t.dim);
        c.drawText("OPEN THE VISOR LINK APP ON YOUR PHONE AND SCAN THIS, OR TYPE THE ADDRESS AND THE CODE. BACK EXITS.", 96, 160, small);
        String got = hub.pairedJust;
        if (doneAt == 0 && got.length() > 0) { doneAt = now; doneName = got; }
        if (doneAt != 0) {
            big.setColor(t.a);
            c.drawText("PAIRED", 96, 400, big);
            mono.setColor(t.text);
            c.drawText(doneName.toUpperCase(java.util.Locale.ROOT) + " CAN SEND NOTES NOW.", 96, 460, mono);
            if (now - doneAt > 1800 && !closed) post(() -> exit("Paired " + doneName));
            else postTick(300);
            return;
        }
        long left = hub.pairingLeftMs();
        if (left <= 0) {
            big.setColor(t.a);
            c.drawText("TIME IS UP", 96, 400, big);
            mono.setColor(t.text);
            c.drawText("THE WINDOW IS CLOSED. PICK NEW CODE FOR A NEW ONE.", 96, 460, mono);
            return;
        }
        if (qr != null) {
            float sz = 560, x = 1160, y = 230;
            box.set(x, y, x + sz, y + sz);
            c.drawBitmap(qr, null, box, qp);
        } else {
            small.setColor(t.dim);
            c.drawText(addr.isEmpty() ? "NO NETWORK ADDRESS, SO NO QR CODE" : "THE QR CODE DID NOT FIT", 1160, 400, small);
        }
        small.setColor(t.dim);
        c.drawText("ADDRESS", 96, 290, small);
        big.setColor(t.a);
        c.drawText(addr.isEmpty() ? "NONE" : addr, 96, 350, big);
        c.drawText("PORT", 96, 440, small);
        mono.setColor(t.text);
        c.drawText(String.valueOf(port), 96, 480, mono);
        c.drawText("CODE", 96, 560, small);
        big.setColor(t.text);
        c.drawText(code.length() == 6 ? code.substring(0, 3) + " " + code.substring(3) : code, 96, 640, big);
        long s = left / 1000;
        mono.setColor(t.a);
        c.drawText("WINDOW CLOSES IN " + (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60), 96, 720, mono);
        small.setColor(t.dim);
        c.drawText("PLAIN HTTP ON YOUR HOME NETWORK, NOT ENCRYPTED. PAIR ONLY AT HOME.", 96, 860, small);
        c.drawText("THE PHONE GETS A TOKEN. THE TV KEEPS ONLY ITS HASH.", 96, 900, small);
        postTick(1000);
    }

    private void postTick(long ms) {
        removeCallbacks(tick);
        if (!closed) postDelayed(tick, ms);
    }
}
