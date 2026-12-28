package com.nokoding.visorlink;

import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.TimePicker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** 1.11 ALEXA: the Echo says who wrote on Discord and asks if it should read the message. NOT tried on a phone. */
final class AlexaScreen extends Screen {
    private final SharedPreferences sp;
    private TextView line, usage;
    private CutCard how;
    private LinearLayout people;
    private GlowButton mode, from, to, test, bulk;
    private EditText add;
    private int bulkSound = 1;
    private boolean alive = true, busy;

    AlexaScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    String title() {
        return "ALEXA";
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        CutCard top = new CutCard(host, Ui.CYAN);
        line = Ui.text(host, "", 15, Ui.TEXT, true);
        top.addView(line);
        usage = Ui.help(host, "");
        top.addView(usage);
        top.addView(toggle("DISCORD ON ALEXA", "THE ECHO SAYS WHO WROTE AND ASKS IF IT SHOULD READ THE MESSAGE", AlexaHub.K_ON, false));
        test = tall(Ui.button(host, "TEST ON THE ECHO", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { check(true, "Visor Link", 0); }
        }));
        top.addView(test);
        col.addView(top);

        how = Fold.make(host, "SETUP, ONCE", Ui.PURPLE, !AlexaHub.hasToken(sp) || sp.getString(AlexaHub.K_FLOW, "").isEmpty());
        steps(Fold.body(how));
        col.addView(how, Ui.matchWrap(host, 10));

        CutCard when = new CutCard(host, Ui.PINK);
        when.addView(toggle("DMS AND MENTIONS ONLY", "OFF ALSO TAKES SERVER CHANNELS", AlexaHub.K_ONLY_DM, true));
        when.addView(toggle("ONLY WHEN THE SCREEN IS OFF", "QUIET WHILE YOU LOOK AT THE PHONE", AlexaHub.K_SCREEN, true));
        when.addView(toggle("ONLY ON WIFI", "SO IT DOES NOT TALK TO AN EMPTY ROOM WHILE YOU ARE OUT", AlexaHub.K_WIFI, true));
        when.addView(toggle("QUIET HOURS", "NO QUESTIONS BETWEEN THESE TIMES", AlexaHub.K_QUIET, false));
        LinearLayout hours = Ui.row(host);
        from = time(AlexaHub.K_FROM, true);
        to = time(AlexaHub.K_TO, false);
        hours.addView(from);
        hours.addView(to);
        when.addView(hours);
        col.addView(when, Ui.matchWrap(host, 10));

        CutCard who = new CutCard(host, Ui.CYAN);
        who.addView(Ui.label(host, "WHO", 15, Ui.TEXT));
        mode = tall(Ui.button(host, "", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) {
                AlexaPeople p = load();
                p.mode = (p.mode + 1) % AlexaPeople.MODES.length;
                save(p);
                show();
            }
        }));
        who.addView(mode);
        who.addView(Ui.help(host, "PEOPLE SHOW UP HERE AFTER THEY WRITE TO YOU. TAP A SOUND TO CHANGE IT, HOLD IT TO HEAR IT ON THE ECHO."), Ui.matchWrap(host, 8));
        people = new LinearLayout(host);
        people.setOrientation(LinearLayout.VERTICAL);
        who.addView(people);
        add = Ui.field(host, "ADD A NAME", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        who.addView(add, Ui.matchWrap(host, 8));
        LinearLayout row = Ui.row(host);
        row.addView(Ui.cell(host, "ADD", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { addName(); }
        }));
        row.addView(Ui.cell(host, "TICK ALL", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { all(true); }
        }));
        row.addView(Ui.cell(host, "TICK NONE", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { all(false); }
        }));
        who.addView(row);
        who.addView(Ui.help(host, "ONE SOUND FOR EVERYONE WHO IS TICKED:"), Ui.matchWrap(host, 10));
        LinearLayout b = Ui.row(host);
        bulk = Ui.cell(host, "", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) {
                bulkSound = (bulkSound + 1) % AlexaSpeech.SOUND_NAMES.length;
                bulk.setText(AlexaSpeech.SOUND_NAMES[bulkSound]);
            }
        });
        bulk.setText(AlexaSpeech.SOUND_NAMES[bulkSound]);
        b.addView(bulk);
        b.addView(Ui.cell(host, "APPLY", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) {
                AlexaPeople p = load();
                int n = p.soundForTicked(bulkSound);
                save(p);
                say(n == 0 ? "NOBODY IS TICKED" : "SOUND SET FOR " + n);
                show();
            }
        }));
        who.addView(b);
        col.addView(who, Ui.matchWrap(host, 10));

        col.addView(Ui.help(host, "THE NAME AND THE MESSAGE GO TO VOICE MONKEY AND AMAZON, AND EVERYONE IN THE ROOM HEARS THEM. A QUESTION USES ONE OF YOUR MONTHLY REQUESTS AND READING THE MESSAGE ONE MORE. MESSAGES WITHIN A MINUTE ARE ASKED ABOUT TOGETHER."), Ui.matchWrap(host, 12));
        col.addView(tall(Ui.button(host, "FORGET ALEXA", GlowButton.DANGER, new View.OnClickListener() {
            @Override public void onClick(View v) {
                AlexaHub.forget(sp);
                host.popDetail();
            }
        })));
        say(sp.getString(AlexaHub.K_STATUS, "NOT SET UP YET"));
        show();
        return page(col);
    }

    private void steps(LinearLayout b) {
        step(b, "1. MAKE A FREE ACCOUNT AT VOICE MONKEY WITH THE AMAZON ACCOUNT YOUR ECHO USES, AND SWITCH ON ITS SKILL IN THE ALEXA APP.");
        b.addView(tall(open("OPEN VOICE MONKEY", "https://app.voicemonkey.io/speakers")));
        step(b, "2. IN VOICE MONKEY, UNDER SPEAKERS, TAP ADD NEW SPEAKER. NAME IT AFTER YOUR ECHO.");
        step(b, "3. IN THE ALEXA APP: MORE, ROUTINES, PLUS. WHEN THIS HAPPENS: SMART HOME, ALEXA VOICE MONKEY V3, VM SPEAKERS, YOUR SPEAKER. ADD ACTION: SKILLS, VOICE MONKEY. FROM: YOUR ECHO. SAVE. THEN TAP TEST IN VOICE MONKEY, THE ECHO SHOULD TALK.");
        step(b, "4. IN VOICE MONKEY, UNDER FLOWS, TAP CREATE FLOW AND NAME IT VISOR DISCORD.");
        b.addView(tall(open("OPEN FLOWS", "https://app.voicemonkey.io/flows")));
        step(b, "5. DRAG IN A QUESTION AND CONNECT IT TO START. PICK YOUR SPEAKER, ANSWER TYPE YES / NO, AND PASTE THIS AS THE QUESTION:");
        b.addView(tall(copy("COPY THE QUESTION", "{" + AlexaClient.V_ASK + "}")));
        step(b, "6. DRAG IN A SPEECH AND CONNECT IT TO THE YES ANSWER. SAME SPEAKER, AND PASTE THIS AS THE TEXT. LEAVE NO AND NO ANSWER EMPTY. SAVE.");
        b.addView(tall(copy("COPY THE TEXT", "{" + AlexaClient.V_TEXT + "}")));
        step(b, "7. UNDER API TOKENS CREATE A TOKEN, COPY IT AND PASTE IT HERE. IT IS KEPT ENCRYPTED ON THIS PHONE. NEVER SHARE IT.");
        b.addView(tall(open("OPEN API TOKENS", "https://app.voicemonkey.io/tokens")));
        b.addView(tall(Ui.button(host, "PASTE TOKEN", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { paste(); }
        })));
        b.addView(tall(Ui.button(host, "CHECK", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { check(false, "", 0); }
        })));
    }

    private void step(LinearLayout b, String words) {
        TextView t = Ui.text(host, words, 13, Ui.TEXT, false);
        t.setPadding(0, Ui.dp(host, 12), 0, 0);
        b.addView(t);
    }

    private GlowButton open(String label, final String url) {
        return Ui.button(host, label, GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
                } catch (RuntimeException noBrowser) {
                    say("NO BROWSER COULD BE OPENED");
                }
            }
        });
    }

    private GlowButton copy(String label, final String text) {
        return Ui.button(host, label, GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("flow", text));
                say("COPIED");
            }
        });
    }

    /** A button that grows with its words. */
    private GlowButton tall(GlowButton b) {
        b.getLayoutParams().height = LinearLayout.LayoutParams.WRAP_CONTENT;
        b.setMinHeight(Ui.dp(host, 52));
        return b;
    }

    private ToggleRow toggle(String label, String help, final String key, boolean dflt) {
        return new ToggleRow(host, label, help, sp.getBoolean(key, dflt), new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) {
                sp.edit().putBoolean(key, on).apply();
                if (key.equals(AlexaHub.K_ON) && on && !AlexaHub.config(sp).ready) {
                    say("DO THE SETUP BELOW FIRST");
                    Fold.set(how, true);
                }
            }
        });
    }

    private int minutes(String key) {
        AlexaRules.Config c = AlexaHub.config(sp);
        return key.equals(AlexaHub.K_FROM) ? c.quietFrom : c.quietTo;
    }

    private GlowButton time(final String key, final boolean first) {
        return Ui.cell(host, "", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) {
                int m = minutes(key);
                new TimePickerDialog(host, new TimePickerDialog.OnTimeSetListener() {
                    @Override public void onTimeSet(TimePicker p, int h, int min) {
                        sp.edit().putInt(key, h * 60 + min).apply();
                        show();
                    }
                }, m / 60, m % 60, android.text.format.DateFormat.is24HourFormat(host)).show();
            }
        });
    }

    private static String clock(int m) { return String.format(Locale.ROOT, "%d:%02d %s", (m / 60 + 11) % 12 + 1, m % 60, m < 720 ? "AM" : "PM"); }

    private AlexaPeople load() { return AlexaPeople.load(sp.getString(AlexaHub.K_PEOPLE, "")); }

    private void save(AlexaPeople p) { sp.edit().putString(AlexaHub.K_PEOPLE, p.save()).apply(); }

    private void all(boolean on) {
        AlexaPeople p = load();
        p.tickAll(on);
        save(p);
        show();
    }

    private void addName() {
        String name = AlexaSpeech.clean(add.getText().toString(), AlexaSpeech.NAME_MAX);
        if (name.isEmpty()) return;
        AlexaPeople p = load();
        if (!p.saw(name, System.currentTimeMillis())) {
            say("THE LIST IS FULL");
            return;
        }
        p.find(name).ticked = true;
        save(p);
        add.setText("");
        show();
    }

    @Override
    void onResume() {
        show();
    }

    @Override
    void onDestroy() {
        alive = false;
    }

    private void say(String s) {
        if (line != null) line.setText(s);
    }

    private void show() {
        if (people == null) return;
        from.setText("FROM " + clock(minutes(AlexaHub.K_FROM)));
        to.setText("TO " + clock(minutes(AlexaHub.K_TO)));
        AlexaPeople p = load();
        mode.setText(AlexaPeople.MODES[p.mode]);
        people.removeAllViews();
        List<AlexaPeople.Person> list = new ArrayList<>(p.list);
        Collections.sort(list, new Comparator<AlexaPeople.Person>() {
            @Override public int compare(AlexaPeople.Person x, AlexaPeople.Person y) { return Long.compare(y.seen, x.seen); }
        });
        for (AlexaPeople.Person q : list) people.addView(personRow(q));
    }

    private View personRow(final AlexaPeople.Person q) {
        CheckBox cb = new CheckBox(host);
        cb.setText(q.name);
        cb.setTextSize(16);
        cb.setTextColor(Ui.TEXT);
        cb.setTypeface(Ui.COND);
        cb.setButtonTintList(ColorStateList.valueOf(Ui.CYAN));
        cb.setPadding(Ui.dp(host, 8), Ui.dp(host, 10), 0, Ui.dp(host, 10));
        cb.setChecked(q.ticked);
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton v, boolean on) {
                AlexaPeople p = load();
                AlexaPeople.Person x = p.find(q.name);
                if (x == null) return;
                x.ticked = on;
                save(p);
            }
        });
        LinearLayout row = Ui.row(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(cb, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        GlowButton s = Ui.cell(host, AlexaSpeech.SOUND_NAMES[q.sound], GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) {
                AlexaPeople p = load();
                AlexaPeople.Person x = p.find(q.name);
                if (x == null) return;
                x.sound = (x.sound + 1) % AlexaSpeech.SOUND_NAMES.length;
                save(p);
                ((TextView) v).setText(AlexaSpeech.SOUND_NAMES[x.sound]);
            }
        });
        s.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                AlexaPeople.Person x = load().find(q.name);
                if (x != null) check(true, x.name, x.sound);
                return true;
            }
        });
        s.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(host, 112), Ui.dp(host, 44)));
        row.addView(s);
        return row;
    }

    private void paste() {
        ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
        CharSequence text = null;
        if (cm != null && cm.hasPrimaryClip()) {
            ClipData d = cm.getPrimaryClip();
            if (d != null && d.getItemCount() > 0) text = d.getItemAt(0).coerceToText(host);
        }
        String t = AlexaClient.token(text == null ? "" : text.toString());
        if (t.isEmpty()) say("THAT IS NOT A TOKEN. COPY IT UNDER API TOKENS IN VOICE MONKEY");
        else if (!AlexaHub.saveToken(sp, t)) say("THE TOKEN COULD NOT BE SAVED ON THIS PHONE");
        else check(false, "", 0);
    }

    private void check(final boolean testing, String person, int sound) {
        if (busy) return;
        if (!AlexaHub.hasToken(sp)) {
            say("PASTE THE TOKEN FIRST, IN THE SETUP BELOW");
            Fold.set(how, true);
            return;
        }
        busy = true;
        say(testing ? "ASKING THE ECHO..." : "CHECKING...");
        AlexaHub.check(host, testing, person, sound, new AlexaHub.Said() {
            @Override public void said(AlexaClient.Answer a, String left) {
                busy = false;
                if (!alive) return;
                boolean ok = a.result == AlexaClient.OK;
                say(ok ? (testing ? "SENT. THE ECHO SHOULD ASK YOU NOW" : "READY. TAP TEST ON THE ECHO") : a.words);
                usage.setText(left);
                Fold.set(how, !ok && a.result == AlexaClient.SETUP);
            }
        });
    }
}
