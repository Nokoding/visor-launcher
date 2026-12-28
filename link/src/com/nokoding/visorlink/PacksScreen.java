package com.nokoding.visorlink;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * PACKS (1.2): the phone side of docs/packs-protocol.md. The root screen has the main action (NEW PRESET), the presets kept on
 * this phone, and a card that opens ON THE TV. EDIT opens the preset editor as a detail screen. All the logic is the 1.1 logic
 * of PacksActivity (library, file picker, sound preview, SEND TO TV with progress, favorites, what the TV holds), moved here
 * unchanged. The rules live in PackLimits, AudioPlan, ImagePlan, SendPlan and PackSender (JVM tests). This class is the screen
 * and the threads, and it has NOT been run on a phone.
 */
final class PacksScreen extends Screen {
    private static final int REQ_PICK = 51;

    private final SharedPreferences sp;
    private final PackLibrary lib;
    private final File workDir;
    private final Handler ui = new Handler(Looper.getMainLooper());
    /** The three columns. Home always exists once built. Edit and TV exist while their detail screen is open. */
    private LinearLayout homeCol, editCol, tvCol;
    private String editId;
    private String status = "";
    private int statusColor = Ui.DIM;
    private TvState tv;
    private String tvNote = "NOT READ YET";
    private boolean busy;
    private boolean alive = true;
    private volatile boolean cancel;
    private MediaPlayer player;
    private String playingSlot = "";
    private String pendingPreset, pendingSlot;
    private AlertDialog sendDialog;
    private ProgressBar bar;
    private TextView barText;
    /** Which fold cards of the editor are open, kept across a redraw. */
    private final Map<String, Boolean> foldOpen = new HashMap<String, Boolean>();
    private final Map<String, CutCard> folds = new HashMap<String, CutCard>();

    PacksScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
        lib = new PackLibrary(new File(host.getFilesDir(), "packs"));
        workDir = new File(host.getCacheDir(), "packwork");
    }

    @Override
    String title() {
        return "PACKS";
    }

    @Override
    protected View build() {
        homeCol = newColumn();
        renderHome();
        return page(homeCol);
    }

    /** The detail screens of this section: "edit" (a preset) and "tv" (what the TV holds). */
    Screen detail(String id) {
        if ("edit".equals(id) && editId != null) return new Sub(host, true);
        if ("tv".equals(id)) return new Sub(host, false);
        return null;
    }

    /** A detail screen that shows one of the columns of the PACKS screen. */
    private final class Sub extends Screen {
        private final boolean isEdit;

        Sub(MainActivity h, boolean isEdit) {
            super(h);
            this.isEdit = isEdit;
        }

        @Override
        String title() {
            return isEdit ? "EDIT PRESET" : "ON THE TV";
        }

        @Override
        protected View build() {
            LinearLayout col = newColumn();
            if (isEdit) editCol = col; else tvCol = col;
            if (isEdit) renderEdit(); else renderTv();
            return page(col);
        }

        @Override
        void onResume() {
            if (!isEdit) readTv();
        }

        @Override
        void onPause() {
            if (isEdit) stopPlayer();
        }

        @Override
        boolean onBack() {
            return isEdit && busy; // a sound is being prepared or sent: stay until it is done
        }

        @Override
        void onDestroy() {
            if (isEdit) {
                stopPlayer();
                editCol = null;
                editId = null;
                folds.clear();
                renderHome();
                if (!host.isFinishing()) readTv();
            } else {
                tvCol = null;
            }
        }
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    void onResume() {
        readTv();
    }

    @Override
    void onPause() {
        stopPlayer();
    }

    @Override
    void onDestroy() {
        alive = false;
        stopPlayer();
        if (sendDialog != null) {
            try { sendDialog.dismiss(); } catch (RuntimeException ignored) { /* gone */ }
        }
    }

    // ------------------------------------------------------------------ the TV

    /** A client for the paired TV, or null with the reason in tvNote. */
    private PackClient client() {
        String token = Prefs.token(sp);
        String h = Prefs.tvHost(sp);
        if (token == null || h.isEmpty()) { tvNote = "NOT PAIRED. PAIR WITH A TV ON THE HOME SCREEN FIRST."; return null; }
        if (!Address.isPrivateHost(h)) { tvNote = "THE TV ADDRESS IS NOT A HOME NETWORK ADDRESS"; return null; }
        return new PackClient(h, Prefs.tvPort(sp), token);
    }

    private void readTv() {
        final PackClient c = client();
        if (c == null) { render(); return; }
        tvNote = "READING THE TV";
        new Thread(new Runnable() {
            @Override public void run() {
                final PackClient.StateResult r = c.state();
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (!alive) return;
                        if (r.tv != null) { tv = r.tv; tvNote = "OK"; }
                        else { tv = null; tvNote = r.reply.ok() ? "BAD ANSWER FROM THE TV" : r.reply.say(); }
                        render();
                    }
                });
            }
        }, "visorlink-packs-read").start();
    }

    // ------------------------------------------------------------------ drawing

    /** Redraws every column that exists. */
    private void render() {
        if (!alive) return;
        if (editId != null && lib.get(editId) == null) {
            editId = null;
            if (editCol != null) host.popDetail();
        }
        renderHome();
        if (editCol != null && editId != null) renderEdit();
        if (tvCol != null) renderTv();
    }

    private void say(String s, int color) {
        status = s;
        statusColor = color;
    }

    private void renderHome() {
        if (homeCol == null) return;
        homeCol.removeAllViews();
        Chip stateChip = new Chip(host);
        if (busy) stateChip.set("WORKING", Ui.CYAN);
        else if (Prefs.token(sp) == null) stateChip.set("NO TV PAIRED", Ui.BAD);
        else if (tv == null) stateChip.set(tvNote.equals("READING THE TV") ? "READING TV" : "TV NOT READ", Ui.DIM);
        else stateChip.set("TV READ", Ui.GOOD);

        CutCard hero = new CutCard(host, Ui.PINK);
        LinearLayout chips = Ui.row(host);
        chips.addView(stateChip);
        hero.addView(chips);
        hero.addView(Ui.help(host, "SOUNDS, ICONS, A THEME, A WALLPAPER AND 3D MODELS FOR YOUR VISOR TV."), Ui.matchWrap(host, 8));
        if (!status.isEmpty()) {
            TextView st = Ui.text(host, status, 13, statusColor, true);
            st.setPadding(0, Ui.dp(host, 8), 0, 0);
            hero.addView(st);
        }
        hero.addView(Ui.button(host, "IMPORT ZIP", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { host.pickZip(); }
        }));
        hero.addView(Ui.button(host, "NEW PRESET", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { newPresetDialog(); }
        }));
        homeCol.addView(hero);

        List<PackLibrary.Preset> all = lib.list();
        homeCol.addView(Ui.section(host, "ON THIS PHONE"));
        if (all.isEmpty()) homeCol.addView(Ui.help(host, "NO PRESETS YET. TAP NEW PRESET."));
        for (final PackLibrary.Preset p : all) {
            TvState.Preset there = tv == null ? null : tv.find(p.id);
            CutCard card = new CutCard(host, p.favorite ? Ui.CYAN : Ui.PURPLE);
            card.addView(Ui.oneLine(Ui.label(host, (p.favorite ? "FAVORITE  " : "") + p.name.toUpperCase(Locale.ROOT), 16, Ui.TEXT)));
            TextView info = Ui.text(host, p.slots.size() + " FILES, " + PackLimits.size(p.bytes()) + ", "
                    + (tv == null ? "TV NOT READ" : there == null ? "NOT ON THE TV" : "ON THE TV" + (there.active ? ", IN USE" : "")), 12, Ui.DIM, false);
            info.setPadding(0, Ui.dp(host, 3), 0, 0);
            card.addView(info);
            LinearLayout r1 = Ui.row(host);
            r1.addView(Ui.cell(host, "EDIT", GlowButton.QUIET, new View.OnClickListener() {
                @Override public void onClick(View v) { openEdit(p.id); }
            }));
            r1.addView(Ui.cell(host, "SEND TO TV", GlowButton.PRIMARY, new View.OnClickListener() {
                @Override public void onClick(View v) { startSend(p.id); }
            }));
            card.addView(r1);
            LinearLayout r2 = Ui.row(host);
            r2.addView(Ui.cell(host, p.favorite ? "UNFAVORITE" : "FAVORITE", GlowButton.QUIET, new View.OnClickListener() {
                @Override public void onClick(View v) { toggleFavoriteHere(p); }
            }));
            r2.addView(Ui.cell(host, "DELETE", GlowButton.DANGER, new View.OnClickListener() {
                @Override public void onClick(View v) { confirmDeleteHere(p); }
            }));
            card.addView(r2);
            homeCol.addView(card);
        }

        homeCol.addView(Ui.section(host, "ON THE TV"));
        // 1.15: packs that went over as zips are named here too, so nothing on the TV looks missing
        if (tv != null) {
            for (TvState.Zip z : tv.zipPacks) {
                homeCol.addView(CutCard.row(host, MsIcon.INVENTORY_2, z.name.toUpperCase(Locale.ROOT), z.line(), new Runnable() {
                    @Override public void run() { host.openDetail("tv"); }
                }));
            }
        }
        String sub = tv == null ? tvNote : "USED " + PackLimits.size(tv.used) + " OF " + PackLimits.size(tv.budget) + ". " + tv.presets.size() + " OF " + tv.maxPresets + " PRESETS.";
        homeCol.addView(CutCard.row(host, MsIcon.TV, "WHAT THE TV HOLDS", sub, new Runnable() {
            @Override public void run() { host.openDetail("tv"); }
        }));
    }

    private void renderTv() {
        if (tvCol == null) return;
        tvCol.removeAllViews();
        tvCol.addView(Ui.button(host, "READ THE TV", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { readTv(); }
        }));
        if (!status.isEmpty()) {
            TextView st = Ui.text(host, status, 13, statusColor, true);
            st.setPadding(0, Ui.dp(host, 8), 0, 0);
            tvCol.addView(st);
        }
        if (tv == null) {
            tvCol.addView(Ui.text(host, tvNote, 14, tvNote.equals("READING THE TV") ? Ui.DIM : Ui.BAD, false), Ui.matchWrap(host, 12));
            return;
        }
        CutCard space = new CutCard(host, Ui.CYAN);
        space.addView(Ui.label(host, "SPACE", 14, Ui.TEXT));
        space.addView(Ui.text(host, "USED " + PackLimits.size(tv.used) + " OF " + PackLimits.size(tv.budget) + ", FREE " + PackLimits.size(tv.free) + ". " + tv.presets.size() + " OF " + tv.maxPresets + " PRESETS.", 13, Ui.TEXT, false));
        tvCol.addView(space);
        if (tv.presets.isEmpty() && tv.zipPacks.isEmpty()) tvCol.addView(Ui.help(host, "THE TV HOLDS NO PACKS."), Ui.matchWrap(host, 10));
        for (final TvState.Preset t : tv.presets) {
            CutCard card = new CutCard(host, t.active ? Ui.PINK : Ui.PURPLE);
            card.addView(Ui.oneLine(Ui.label(host, (t.favorite ? "FAVORITE  " : "") + t.name.toUpperCase(Locale.ROOT) + (t.active ? "  (IN USE)" : ""), 15, Ui.TEXT)));
            TextView info = Ui.text(host, PackLimits.size(t.bytes) + ", " + t.slots.size() + " FILES" + (lib.get(t.id) == null ? ", NOT IN THIS PHONE'S LIBRARY" : ""), 12, Ui.DIM, false);
            info.setPadding(0, Ui.dp(host, 3), 0, 0);
            card.addView(info);
            LinearLayout r = Ui.row(host);
            r.addView(Ui.cell(host, t.active ? "IN USE" : "USE", GlowButton.PRIMARY, new View.OnClickListener() {
                @Override public void onClick(View v) { tvAction("USE", t); }
            }));
            r.addView(Ui.cell(host, t.favorite ? "UNFAV" : "FAVORITE", GlowButton.QUIET, new View.OnClickListener() {
                @Override public void onClick(View v) { tvAction("FAV", t); }
            }));
            r.addView(Ui.cell(host, "REMOVE", GlowButton.DANGER, new View.OnClickListener() {
                @Override public void onClick(View v) { confirmRemoveFromTv(t); }
            }));
            card.addView(r);
            tvCol.addView(card);
        }
        for (final TvState.Zip z : tv.zipPacks) {
            CutCard card = new CutCard(host, z.active ? Ui.PINK : Ui.PURPLE);
            card.addView(Ui.oneLine(Ui.label(host, z.name.toUpperCase(Locale.ROOT), 15, Ui.TEXT)));
            String by = (z.author.isEmpty() ? "" : " BY " + z.author.toUpperCase(Locale.ROOT)) + (z.version.isEmpty() ? "" : " V" + z.version);
            TextView info = Ui.text(host, z.line() + "\n" + PackLimits.size(z.bytes) + by, 12, Ui.DIM, false);
            info.setPadding(0, Ui.dp(host, 3), 0, 0);
            card.addView(info);
            LinearLayout r = Ui.row(host);
            r.addView(Ui.cell(host, z.active ? "STOP USING" : "USE", GlowButton.PRIMARY, new View.OnClickListener() {
                @Override public void onClick(View v) { zipAction(z.active ? "deactivate" : "activate", z.id); }
            }));
            r.addView(Ui.cell(host, "DELETE", GlowButton.DANGER, new View.OnClickListener() {
                @Override public void onClick(View v) { confirmDeleteZip(z); }
            }));
            card.addView(r);
            tvCol.addView(card);
        }
        tvCol.addView(Ui.button(host, "USE NONE (BUILT-IN)", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { tvAction("NONE", null); }
        }));
        tvCol.addView(Ui.help(host, "THE TV KEEPS A FEW PRESETS AND FAVORITES STAY FIRST. ON THE TV, SETUP → SYSTEM → PACKS SETS THE SPACE."), Ui.matchWrap(host, 12));
    }

    private void openEdit(String id) {
        if (busy) return;
        editId = id;
        folds.clear();
        foldOpen.clear();
        host.openDetail("edit");
    }

    private CutCard fold(String title, boolean openByDefault) {
        Boolean was = foldOpen.get(title);
        CutCard c = Fold.make(host, title, Ui.PURPLE, was == null ? openByDefault : was);
        folds.put(title, c);
        return c;
    }

    private void renderEdit() {
        if (editCol == null) return;
        PackLibrary.Preset p = lib.get(editId);
        if (p == null) return;
        for (Map.Entry<String, CutCard> e : folds.entrySet()) foldOpen.put(e.getKey(), Fold.isOpen(e.getValue()));
        folds.clear();
        editCol.removeAllViews();

        final PackLibrary.Preset fp = p;
        CutCard head = new CutCard(host, Ui.PINK);
        head.addView(Ui.label(host, "NAME", 13, Ui.PURPLE));
        final EditText name = Ui.field(host, "NIGHT DRIVE", InputType.TYPE_CLASS_TEXT);
        name.setText(p.name);
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(PackLimits.MAX_NAME)});
        head.addView(name, Ui.matchWrap(host, 6));
        LinearLayout r = Ui.row(host);
        r.addView(Ui.cell(host, "SAVE NAME", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) {
                String n = name.getText().toString().trim();
                if (lib.rename(fp.id, n)) say("NAME SAVED", Ui.GOOD); else say("A NAME USES LETTERS, DIGITS, SPACE, DOT, DASH AND UNDERSCORE, UP TO 24", Ui.BAD);
                render();
            }
        }));
        r.addView(Ui.cell(host, "DONE", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { if (!busy) host.popDetail(); }
        }));
        head.addView(r);
        if (!status.isEmpty()) {
            TextView st = Ui.text(host, status, 13, statusColor, true);
            st.setPadding(0, Ui.dp(host, 8), 0, 0);
            head.addView(st);
        }
        TextView tot = Ui.text(host, p.slots.size() + " FILES, " + PackLimits.size(p.bytes()) + " IN TOTAL", 12, Ui.DIM, false);
        tot.setPadding(0, Ui.dp(host, 6), 0, 0);
        head.addView(tot);
        editCol.addView(head);

        CutCard sounds = fold("SOUNDS", true);
        for (String s : PackLimits.soundSlots()) slotRow(Fold.body(sounds), p, s);
        editCol.addView(sounds);

        CutCard icons = fold("ICONS (BY APP PACKAGE NAME)", false);
        LinearLayout ib = Fold.body(icons);
        ib.addView(Ui.button(host, "ADD AN ICON", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { addIconDialog(fp); }
        }));
        for (String s : p.slotNames()) if (PackLimits.kind(s) == PackLimits.K_ICON) slotRow(ib, p, s);
        editCol.addView(icons);

        CutCard theme = fold("THEME", false);
        slotRow(Fold.body(theme), p, "theme");
        editCol.addView(theme);

        CutCard wall = fold("WALLPAPER", false);
        slotRow(Fold.body(wall), p, "wallpaper.image");
        editCol.addView(wall);

        CutCard models = fold("3D MODELS (GYRO TEST)", false);
        slotRow(Fold.body(models), p, "model.dualsense");
        slotRow(Fold.body(models), p, "model.xbox");
        editCol.addView(models);
    }

    private void slotRow(LinearLayout into, final PackLibrary.Preset p, final String slot) {
        PackLibrary.Entry e = p.slots.get(slot);
        TextView t = Ui.label(host, PackLimits.label(slot), 14, Ui.TEXT);
        t.setPadding(0, Ui.dp(host, 10), 0, 0);
        into.addView(t);
        into.addView(Ui.text(host, e == null ? "EMPTY" : e.label.isEmpty() ? PackLimits.size(e.bytes) : e.label + "  " + PackLimits.size(e.bytes), 12, e == null ? Ui.DIM : Ui.GOOD, false));
        LinearLayout r = Ui.row(host);
        r.addView(Ui.cell(host, "PICK", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { pick(p.id, slot); }
        }));
        if (e != null && PackLimits.kind(slot) == PackLimits.K_SOUND) {
            r.addView(Ui.cell(host, slot.equals(playingSlot) ? "STOP" : "PLAY", GlowButton.CYAN, new View.OnClickListener() {
                @Override public void onClick(View v) { togglePlay(p.id, slot); }
            }));
        }
        if (e != null) {
            r.addView(Ui.cell(host, "CLEAR", GlowButton.DANGER, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (slot.equals(playingSlot)) stopPlayer();
                    lib.clearSlot(p.id, slot);
                    say("CLEARED " + PackLimits.label(slot), Ui.DIM);
                    render();
                }
            }));
        }
        into.addView(r);
    }

    // ------------------------------------------------------------------ picking and preparing

    private void pick(String presetId, String slot) {
        if (busy) return;
        pendingPreset = presetId;
        pendingSlot = slot;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        int k = PackLimits.kind(slot);
        i.setType(k == PackLimits.K_SOUND ? "audio/*" : (k == PackLimits.K_ICON || k == PackLimits.K_WALL) ? "image/*" : "*/*");
        try {
            host.startActivityForResult(i, REQ_PICK);
        } catch (RuntimeException e) {
            say("THIS PHONE HAS NO FILE PICKER", Ui.BAD);
            render();
        }
    }

    @Override
    void onActivityResult(int req, int result, Intent data) {
        if (req != REQ_PICK || result != android.app.Activity.RESULT_OK || data == null || data.getData() == null || pendingPreset == null || pendingSlot == null) return;
        final Uri uri = data.getData();
        final String id = pendingPreset, slot = pendingSlot;
        busy = true;
        say("PREPARING " + PackLimits.label(slot) + ". A LONG SOUND TAKES A MOMENT TO CONVERT.", Ui.DIM);
        render();
        new Thread(new Runnable() {
            @Override public void run() {
                final PackPrep.Prepared pr = PackPrep.prepare(host, uri, slot, workDir);
                String err = pr.error;
                String how = pr.how;
                if (err == null) {
                    err = lib.putSlot(id, slot, pr.file, pr.ext, pr.label);
                    pr.file.delete();
                }
                final String fe = err, fh = how;
                ui.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        if (!alive) return;
                        if (fe != null) say(PackLimits.label(slot) + ": " + fe, Ui.BAD);
                        else say(PackLimits.label(slot) + ": " + fh, Ui.GOOD);
                        render();
                    }
                });
            }
        }, "visorlink-packs-prep").start();
    }

    private void togglePlay(String id, String slot) {
        boolean same = slot.equals(playingSlot);
        stopPlayer();
        if (same) { render(); return; }
        File f = lib.file(id, slot);
        if (f == null) return;
        try {
            MediaPlayer m = new MediaPlayer();
            m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            m.setDataSource(f.getPath());
            m.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer mp) { stopPlayer(); if (editId != null) render(); }
            });
            m.prepare();
            m.start();
            player = m;
            playingSlot = slot;
        } catch (java.io.IOException e) {
            say("THE PHONE COULD NOT PLAY THIS FILE", Ui.BAD);
        } catch (RuntimeException e) {
            say("THE PHONE COULD NOT PLAY THIS FILE", Ui.BAD);
        }
        render();
    }

    private void stopPlayer() {
        MediaPlayer m = player;
        player = null;
        playingSlot = "";
        if (m != null) {
            try { m.release(); } catch (RuntimeException ignored) { /* already gone */ }
        }
    }

    // ------------------------------------------------------------------ dialogs

    private void newPresetDialog() {
        final EditText et = Ui.field(host, "NIGHT DRIVE", InputType.TYPE_CLASS_TEXT);
        et.setFilters(new InputFilter[] {new InputFilter.LengthFilter(PackLimits.MAX_NAME)});
        new AlertDialog.Builder(host).setTitle("NAME THE PRESET").setView(et)
                .setPositiveButton("CREATE", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        PackLibrary.Preset p = lib.create(et.getText().toString().trim());
                        if (p == null) { say("A NAME USES LETTERS, DIGITS, SPACE, DOT, DASH AND UNDERSCORE, UP TO 24", Ui.BAD); render(); return; }
                        say("", Ui.DIM);
                        openEdit(p.id);
                    }
                }).setNegativeButton("CANCEL", null).show();
    }

    private void addIconDialog(final PackLibrary.Preset p) {
        final EditText et = Ui.field(host, "com.netflix.ninja", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        new AlertDialog.Builder(host).setTitle("APP PACKAGE NAME").setView(et)
                .setPositiveButton("PICK THE IMAGE", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String pkg = et.getText().toString().trim();
                        if (!PackLimits.validPackage(pkg)) { say("THAT IS NOT A PACKAGE NAME (LETTERS, DIGITS, DOTS, UNDERSCORES)", Ui.BAD); render(); return; }
                        pick(p.id, "icon." + pkg);
                    }
                }).setNegativeButton("CANCEL", null).show();
    }

    private void confirmDeleteHere(final PackLibrary.Preset p) {
        new AlertDialog.Builder(host).setTitle("DELETE " + p.name.toUpperCase(Locale.ROOT) + "?").setMessage("THIS REMOVES IT FROM THIS PHONE. THE COPY ON THE TV STAYS UNTIL YOU REMOVE IT THERE.")
                .setPositiveButton("DELETE", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { lib.delete(p.id); say("DELETED", Ui.DIM); render(); }
                }).setNegativeButton("CANCEL", null).show();
    }

    private void confirmRemoveFromTv(final TvState.Preset t) {
        new AlertDialog.Builder(host).setTitle("REMOVE " + t.name.toUpperCase(Locale.ROOT) + " FROM THE TV?").setMessage(t.favorite ? "IT IS A FAVORITE ON THE TV. YOUR COPY STAYS ON THIS PHONE." : "YOUR COPY STAYS ON THIS PHONE.")
                .setPositiveButton("REMOVE", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { tvAction("REMOVE", t); }
                }).setNegativeButton("CANCEL", null).show();
    }

    // ------------------------------------------------------------------ actions on the TV

    private void toggleFavoriteHere(final PackLibrary.Preset p) {
        final boolean fav = !p.favorite;
        lib.setFavorite(p.id, fav);
        final PackClient c = client();
        if (c != null && tv != null && tv.find(p.id) != null) {
            new Thread(new Runnable() {
                @Override public void run() {
                    c.favorite(p.id, fav);
                    ui.post(new Runnable() { @Override public void run() { if (alive) readTv(); } });
                }
            }, "visorlink-packs-fav").start();
        }
        render();
    }

    private void tvAction(final String what, final TvState.Preset t) {
        final PackClient c = client();
        if (c == null || busy) { render(); return; }
        busy = true;
        say("WORKING", Ui.DIM);
        render();
        new Thread(new Runnable() {
            @Override public void run() {
                PackReply r;
                if (what.equals("USE")) r = c.activate(t.id);
                else if (what.equals("NONE")) r = c.deactivate();
                else if (what.equals("FAV")) r = c.favorite(t.id, !t.favorite);
                else r = c.deletePreset(t.id, t.favorite);
                final PackReply fr = r;
                ui.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        if (!alive) return;
                        say(fr.ok() ? "DONE" : fr.say(), fr.ok() ? Ui.GOOD : Ui.BAD);
                        render();
                        readTv();
                    }
                });
            }
        }, "visorlink-packs-act").start();
    }

    private void confirmDeleteZip(final TvState.Zip z) {
        new AlertDialog.Builder(host).setTitle("DELETE " + z.name.toUpperCase(Locale.ROOT) + " FROM THE TV?")
                .setMessage("TO GET IT BACK, SEND THE ZIP AGAIN." + (z.active ? " THE TV GOES BACK TO THE BUILT-IN ONE." : ""))
                .setPositiveButton("DELETE", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { zipAction("delete", z.id); }
                }).setNegativeButton("CANCEL", null).show();
    }

    private void zipAction(final String what, final String id) {
        final PackClient c = client();
        if (c == null || busy) { render(); return; }
        busy = true;
        say("WORKING", Ui.DIM);
        render();
        new Thread(new Runnable() {
            @Override public void run() {
                final PackReply r = "delete".equals(what) ? c.deleteZip(id) : c.zipAction(id, what);
                ui.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        if (!alive) return;
                        say(r.ok() ? "DONE" : r.say(), r.ok() ? Ui.GOOD : Ui.BAD);
                        render();
                        readTv();
                    }
                });
            }
        }, "visorlink-packs-zip").start();
    }

    // ------------------------------------------------------------------ SEND TO TV

    private void startSend(final String id) {
        final PackClient c = client();
        if (c == null) { say(tvNote, Ui.BAD); render(); return; }
        if (busy) return;
        busy = true;
        cancel = false;
        stopPlayer();
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(host, 20), Ui.dp(host, 16), Ui.dp(host, 20), Ui.dp(host, 8));
        bar = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        barText = Ui.text(host, "READING THE TV", 14, Ui.TEXT, false);
        box.addView(barText);
        box.addView(bar);
        sendDialog = new AlertDialog.Builder(host).setTitle("SENDING").setView(box).setCancelable(false)
                .setNegativeButton("CANCEL", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { cancel = true; }
                }).create();
        sendDialog.show();
        new Thread(new Runnable() {
            @Override public void run() {
                final int[] last = {-1};
                final PackSender.Result r = PackSender.send(c, lib, id, new PackSender.Listener() {
                    @Override public boolean onProgress(final String slot, final int i, final int n, final long done, final long total) {
                        final int per = total <= 0 ? 0 : (int) (done * 1000 / total);
                        if (per != last[0]) {
                            last[0] = per;
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    if (bar == null) return;
                                    bar.setProgress(per);
                                    barText.setText(PackLimits.label(slot) + "  (" + i + " OF " + n + ")  " + PackLimits.size(done) + " OF " + PackLimits.size(total));
                                }
                            });
                        }
                        return !cancel;
                    }
                });
                ui.post(new Runnable() {
                    @Override public void run() { sendDone(id, r); }
                });
            }
        }, "visorlink-packs-send").start();
    }

    private void sendDone(String id, PackSender.Result r) {
        busy = false;
        if (sendDialog != null) { try { sendDialog.dismiss(); } catch (RuntimeException ignored) { /* the screen is gone */ } }
        sendDialog = null;
        bar = null;
        if (!alive) return;
        if (r.needRoom) {
            say(r.message, Ui.BAD);
            render();
            roomDialog(id, r);
            return;
        }
        say(r.message, r.ok ? Ui.GOOD : (r.cancelled ? Ui.DIM : Ui.BAD));
        render();
        readTv();
    }

    /** The TV is full: offer the suggested presets to remove, or a choice of any other preset on the TV. */
    private void roomDialog(final String id, final PackSender.Result r) {
        final PackClient c = client();
        if (c == null || r.tv == null) return;
        final TvState tvs = r.tv;
        final List<String> sugg = r.plan.evict;
        StringBuilder names = new StringBuilder();
        for (String sid : sugg) {
            TvState.Preset t = tvs.find(sid);
            if (t == null) continue;
            if (names.length() > 0) names.append(", ");
            names.append(t.name.toUpperCase(Locale.ROOT)).append(" (").append(PackLimits.size(t.bytes)).append(")");
        }
        AlertDialog.Builder b = new AlertDialog.Builder(host).setTitle("THE TV IS FULL");
        if (!sugg.isEmpty()) {
            b.setMessage(r.message + ".\n\nREMOVE " + names + " TO MAKE ROOM? THESE ARE NOT FAVORITES. THEY STAY IN THIS PHONE'S LIBRARY IF YOU SENT THEM FROM HERE.");
            b.setPositiveButton("REMOVE AND SEND", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { freeThenSend(id, c, tvs, new ArrayList<String>(sugg)); }
            });
        } else {
            b.setMessage(r.message + ".\n\nONLY FAVORITES ARE LEFT TO GIVE UP. PICK THE ONE TO SWAP OUT.");
        }
        final List<String> choice = new ArrayList<String>();
        List<String> labels = new ArrayList<String>();
        for (String sid : r.plan.swap) {
            TvState.Preset t = tvs.find(sid);
            if (t == null) continue;
            choice.add(sid);
            labels.add("SWAP OUT FAVORITE  " + t.name.toUpperCase(Locale.ROOT) + "  " + PackLimits.size(t.bytes));
        }
        for (TvState.Preset t : tvs.presets) {
            if (t.id.equals(id) || t.favorite || sugg.contains(t.id)) continue;
            choice.add(t.id);
            labels.add("REMOVE  " + t.name.toUpperCase(Locale.ROOT) + "  " + PackLimits.size(t.bytes));
        }
        if (!choice.isEmpty()) {
            final String[] items = labels.toArray(new String[0]);
            b.setNeutralButton("PICK ONE", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    new AlertDialog.Builder(host).setTitle("REMOVE FROM THE TV").setItems(items, new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d2, int which) {
                            List<String> one = new ArrayList<String>();
                            one.add(choice.get(which));
                            freeThenSend(id, c, tvs, one);
                        }
                    }).setNegativeButton("CANCEL", null).show();
                }
            });
        }
        b.setNegativeButton("CANCEL", null).show();
    }

    private void freeThenSend(final String id, final PackClient c, final TvState tvs, final List<String> ids) {
        if (busy) return;
        busy = true;
        say("MAKING ROOM", Ui.DIM);
        render();
        new Thread(new Runnable() {
            @Override public void run() {
                final String err = PackSender.freeUp(c, tvs, ids);
                ui.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        if (!alive) return;
                        if (err != null) { say(err, Ui.BAD); render(); return; }
                        startSend(id);
                    }
                });
            }
        }, "visorlink-packs-free").start();
    }
}
