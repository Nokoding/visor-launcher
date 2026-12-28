package com.nokoding.visorlink;

import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.15: one Deck step on a page of its own (a check, a setup line, the TV picture or report): what it does, its button,
 * the result and what to do when it failed. IPHONE AND IPAD ALERTS also carries the set up step.
 */
final class StepScreen extends Screen {
    private final class Row {
        String id;
        CutCard card;
        StepIcon mark;
        TextView title, state, lines, why, fix;
        ImageView picture;
        GlowButton button, share;
        String shown = "";
    }

    private final String id;
    private final List<Row> rows = new ArrayList<>();
    private TextView status;
    private GlowButton retry;
    private LinearLayout list;
    private boolean front;

    private final Runnable listener = new Runnable() {
        @Override public void run() { draw(); }
    };

    StepScreen(MainActivity host, String id) {
        super(host);
        this.id = id;
    }

    private Steps.Step listed() {
        return StepHub.board == null ? null : StepHub.board.find(id);
    }

    @Override
    String title() {
        if ("test.mouse".equals(id)) return "MOUSE AND KEYBOARD";
        if ("test.play".equals(id)) return "PLAY ON TV";
        if ("test.iphone".equals(id)) return "IPHONE AND IPAD ALERTS";
        if ("tv.picture".equals(id)) return "TV PICTURE";
        if ("tv.report".equals(id)) return "TV REPORT";
        if ("setup.all".equals(id)) return "SET UP EVERYTHING";
        Steps.Step s = listed();
        return s == null ? "VISOR SETUP" : s.title;
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        // what this page is about shows before Deck answers, and with no TV paired
        if (!Menus.about(id).isEmpty()) col.addView(Ui.help(host, Menus.about(id)), Ui.matchWrap(host, 4));
        CutCard top = new CutCard(host, Ui.CYAN);
        status = Ui.text(host, "", 13, Ui.TEXT, true);
        top.addView(status);
        retry = Ui.button(host, "TRY AGAIN", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (StepClient.UNPAIRED.equals(StepHub.problemKind)) host.openDetail("pair");
                else StepHub.refresh(host);
            }
        });
        Anim.visible(retry, false);
        top.addView(retry);
        col.addView(top);
        list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list, Ui.matchWrap(host, 10));
        draw();
        return page(col);
    }

    @Override
    void onResume() {
        front = true;
        StepHub.listen(listener);
        StepHub.pending = "";
        draw();
        StepHub.refresh(host);
    }

    @Override
    void onPause() {
        front = false;
        StepHub.forget(listener);
    }

    private void draw() {
        if (list == null) return;
        Steps.Board b = StepHub.board;
        boolean trouble = !StepHub.problem.isEmpty();
        Anim.visible(retry, trouble);
        retry.setText(StepClient.UNPAIRED.equals(StepHub.problemKind) ? "PAIR WITH YOUR TV" : "TRY AGAIN");
        Anim.visible((View) status.getParent(), trouble || b == null);
        Anim.swap(status, trouble ? StepHub.problem : "ASKING THE TV");
        status.setTextColor(trouble ? Ui.BAD : Ui.TEXT);
        if (b == null || StepClient.OLD_DECK.equals(StepHub.problemKind)) {
            list.removeAllViews();
            rows.clear();
            return;
        }
        if (rows.isEmpty()) {
            add(id);
            if ("test.iphone".equals(id)) add("test.iphone.broadcast");
        }
        for (Row r : rows) {
            Steps.Step s = b.find(r.id);
            if (s != null) update(r, s);
        }
    }

    private void add(String step) {
        Steps.Step s = StepHub.board.find(step);
        if (s == null) return;
        Row r = row(s);
        list.addView(r.card);
        rows.add(r);
    }

    private Row row(final Steps.Step s) {
        final Row r = new Row();
        r.id = s.id;
        r.card = new CutCard(host, Ui.PURPLE);
        boolean extra = !s.id.equals(id);
        r.title = Ui.text(host, s.title, 16, Ui.TEXT, true);
        if (extra) r.card.addView(r.title);
        String about = Menus.about(s.id);
        if (extra || about.isEmpty()) r.card.addView(Ui.help(host, about.isEmpty() ? s.about.toUpperCase(java.util.Locale.US) : about), Ui.matchWrap(host, 4));
        r.why = Ui.text(host, "", 12, Ui.CYAN, false);
        r.card.addView(r.why, Ui.matchWrap(host, 6));
        LinearLayout res = Ui.row(host);
        res.setGravity(Gravity.CENTER_VERTICAL);
        r.mark = new StepIcon(host, MsIcon.CHECK_CIRCLE, Ui.GOOD);
        res.addView(r.mark, new LinearLayout.LayoutParams(Ui.dp(host, 20), Ui.dp(host, 20)));
        r.state = Ui.text(host, "", 13, Ui.TEXT, true);
        r.state.setPadding(Ui.dp(host, 8), 0, 0, 0);
        res.addView(r.state, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.card.addView(res, Ui.matchWrap(host, 8));
        r.fix = Ui.text(host, "", 13, Ui.CYAN, false);
        r.card.addView(r.fix, Ui.matchWrap(host, 6));
        r.lines = Ui.text(host, "", 12, Ui.DIM, false);
        r.lines.setTextIsSelectable(true);
        r.card.addView(r.lines, Ui.matchWrap(host, 4));
        r.picture = new ImageView(host);
        r.picture.setAdjustViewBounds(true);
        r.picture.setContentDescription("Picture of the TV");
        r.card.addView(r.picture, Ui.matchWrap(host, 8));
        r.share = Ui.button(host, "SHARE", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { share(r.id); }
        });
        r.card.addView(r.share);
        r.button = Ui.button(host, word(s), GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { tap(r.id); }
        });
        r.card.addView(r.button);
        return r;
    }

    private static String word(Steps.Step s) {
        if ("image".equals(s.gives)) return "TAKE PICTURE";
        if ("zip".equals(s.gives)) return "MAKE REPORT";
        if ("test.iphone.broadcast".equals(s.id)) return "SET UP ON THE TV";
        return "RUN";
    }

    private void update(Row r, Steps.Step s) {
        StepHub.Kept k = StepHub.kept(host, s.id);
        boolean running = k != null && k.running;
        boolean other = !running && (!StepHub.running.isEmpty() || "busy".equals(s.why));
        r.button.setEnabled(!running && !other && !"android".equals(s.why));
        Anim.visible(r.why, !s.why.isEmpty() && !"busy".equals(s.why));
        r.why.setText(s.whyText.toUpperCase(java.util.Locale.US));

        String text = k != null ? k.text : s.tv;
        StringBuilder detail = new StringBuilder();
        if (k != null) for (String l : k.lines) if (!l.equals(k.text) && !(k.lines.size() == 1 && l.endsWith(k.text))) detail.append(l).append('\n');
        String key = (k == null ? "tv" : running ? "run" : k.ok ? "ok" : "no") + text + detail + (k != null && k.file != null ? k.file.getPath() : "");
        boolean hasFile = k != null && k.file != null && k.file.isFile();
        Anim.visible(r.share, hasFile);
        boolean failed = k != null && !running && !k.ok;
        String what = failed ? Menus.fix(s.id, k.code) : !s.why.isEmpty() && !"busy".equals(s.why) ? Menus.fix(s.id, s.why) : "";
        r.fix.setText(what);
        Anim.visible(r.fix, !what.isEmpty());
        if (key.equals(r.shown)) return;
        r.shown = key;
        boolean any = !text.isEmpty();
        Anim.visible(((View) r.state.getParent()), any);
        boolean done = k != null && !running;
        Anim.visible(r.mark, done);
        if (done) r.mark.set(k.ok ? MsIcon.CHECK_CIRCLE : MsIcon.ERROR, k.ok ? Ui.GOOD : Ui.BAD);
        String shown = done && !k.ok && !k.code.isEmpty() ? text + " (" + k.code + ")" : text;
        Anim.swap(r.state, shown);
        r.state.setTextColor(running ? Ui.CYAN : done && !k.ok ? Ui.BAD : Ui.TEXT);
        if (running) pulse(r);
        r.lines.setText(detail.toString().trim());
        Anim.visible(r.lines, detail.length() > 0);
        Bitmap picture = hasFile && "image/png".equals(k.type) ? small(k.file.getPath()) : null;
        r.picture.setImageBitmap(picture);
        Anim.visible(r.picture, picture != null);
    }

    /** A slow breathing of the state line while the TV works. Nothing with effects off. */
    private void pulse(final Row r) {
        final long ms = Anim.dur(host, 450);
        if (ms <= 0) return;
        r.state.animate().alpha(0.45f).setStartDelay(Anim.dur(host, 300)).setDuration(ms).withEndAction(new Runnable() {
            @Override public void run() {
                r.state.animate().alpha(1f).setStartDelay(0).setDuration(ms).withEndAction(new Runnable() {
                    @Override public void run() {
                        StepHub.Kept k = StepHub.kept(host, r.id);
                        if (front && k != null && k.running) pulse(r);
                    }
                }).start();
            }
        }).start();
    }

    private static Bitmap small(String path) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        o.inSampleSize = o.outWidth > 1280 ? 2 : 1;
        o.inJustDecodeBounds = false;
        return o.outWidth > 0 && o.outWidth <= 8192 ? BitmapFactory.decodeFile(path, o) : null;
    }

    /** A row's button: the guided setup first when something is missing, else run. */
    private void tap(String id) {
        Steps.Board b = StepHub.board;
        Steps.Step s = b == null ? null : b.find(id);
        if (s == null) return;
        if (Steps.needsGuide(s.why)) {
            guide(id);
            return;
        }
        StepHub.start(host, id, new StepHub.Ended() {
            @Override public void ended(String done, StepHub.Kept k) {
                if (front && !k.ok && Steps.needsGuide(k.code)) guide(done);
            }
        });
    }

    private void guide(String id) {
        StepHub.pending = id;
        // onPause of this screen keeps pending, onResume clears it
        host.openDetail("stepguide");
    }

    private void share(String id) {
        StepHub.Kept k = StepHub.kept(host, id);
        if (k == null || k.file == null || !k.file.isFile()) return;
        Uri uri = StepFiles.uri(host, k.file);
        Intent send = new Intent(Intent.ACTION_SEND).setType(k.type).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("", uri));
        try {
            host.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException e) {
            Toast.makeText(host, "NO APP CAN SHARE THIS", Toast.LENGTH_LONG).show();
        }
    }
}
