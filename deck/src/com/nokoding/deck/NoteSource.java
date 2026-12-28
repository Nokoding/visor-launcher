package com.nokoding.deck;

import android.app.Notification;
import android.app.Person;
import android.app.RemoteInput;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;

/**
 * 2.23: turns an Android notification from the TV (read by DeckNoteService) into a NoteModel.Note, and writes the raw
 * fields NOTIFICATION LAB shows. The rules themselves are pure and live in NoteModel and DiscordGuess.
 * Text is copied into the note and the list that lives in memory only. Nothing is written to disk or sent anywhere.
 */
final class NoteSource {
    private NoteSource() {}

    private static String s(CharSequence c) { return c == null ? "" : c.toString(); }

    /** 2.38: the first action that takes typed text through a RemoteInput, preferring the one marked as the reply. Null when none. */
    private static VoiceRunner.Handle replyHandle(Notification n, String[] source) {
        try {
            ArrayList<Notification.Action> all = new ArrayList<>();
            if (n.actions != null) for (Notification.Action a : n.actions) all.add(a);
            int own = all.size();
            all.addAll(new Notification.WearableExtender(n).getActions());
            VoiceRunner.Handle found = null;
            for (int i = 0; i < all.size(); i++) {
                Notification.Action a = all.get(i);
                if (a == null || a.actionIntent == null) continue;
                RemoteInput[] in = a.getRemoteInputs();
                if (in == null) continue;
                boolean text = false;
                for (RemoteInput ri : in) text |= ri.getAllowFreeFormInput();
                if (!text) continue;
                boolean reply = a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_REPLY;
                if (reply || found == null) {
                    found = new VoiceRunner.Handle(a.actionIntent, in);
                    source[0] = i < own ? ReplyInfo.TV_ACTION : ReplyInfo.TV_WEARABLE;
                }
                if (reply) break;
            }
            if (found != null) return found;
        } catch (Throwable ignored) {}
        return carReply(n, source);
    }

    /** 2.43: some chat apps only offer their reply to Android Auto. */
    @SuppressWarnings("deprecation")
    private static VoiceRunner.Handle carReply(Notification n, String[] source) {
        try {
            Notification.CarExtender.UnreadConversation u = new Notification.CarExtender(n).getUnreadConversation();
            if (u == null || u.getReplyPendingIntent() == null || u.getRemoteInput() == null || !u.getRemoteInput().getAllowFreeFormInput()) return null;
            source[0] = ReplyInfo.TV_CAR;
            return new VoiceRunner.Handle(u.getReplyPendingIntent(), new RemoteInput[]{u.getRemoteInput()});
        } catch (Throwable t) {
            return null;
        }
    }

    /** 2.38: the sender's picture (the newest message's person, else the large icon), small. Null when there is none. */
    @SuppressWarnings("deprecation")
    private static Bitmap avatar(Context ctx, Notification n, Bundle ex) {
        try {
            Icon icon = null;
            Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (msgs != null && msgs.length > 0 && msgs[msgs.length - 1] instanceof Bundle) {
                Parcelable p = ((Bundle) msgs[msgs.length - 1]).getParcelable("sender_person");
                if (p instanceof Person) icon = ((Person) p).getIcon();
            }
            if (icon == null) icon = n.getLargeIcon();
            if (icon == null) return null;
            Drawable d = icon.loadDrawable(ctx);
            if (d == null) return null;
            Bitmap out = Bitmap.createBitmap(AVATAR_PX, AVATAR_PX, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, AVATAR_PX, AVATAR_PX);
            d.draw(new Canvas(out));
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static final int AVATAR_PX = 96;

    @SuppressWarnings("deprecation")
    static void handle(Context ctx, StatusBarNotification sbn) {
        NoteHub hub = NoteHub.get(ctx);
        Notification n = sbn.getNotification();
        if (n == null) return;
        Bundle ex = n.extras == null ? new Bundle() : n.extras;
        String pkg = sbn.getPackageName() == null ? "" : sbn.getPackageName();
        String category = n.category == null ? "" : n.category;
        boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
        boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        String title = s(ex.getCharSequence(Notification.EXTRA_TITLE));
        String text = s(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (text.isEmpty()) text = s(ex.getCharSequence(Notification.EXTRA_TEXT));
        String convTitle = s(ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        boolean group = ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false);
        String sender = title;
        // chat style notifications carry the messages: show the newest one
        try {
            Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (msgs != null && msgs.length > 0 && msgs[msgs.length - 1] instanceof Bundle) {
                Bundle last = (Bundle) msgs[msgs.length - 1];
                String t = s(last.getCharSequence("text"));
                if (!t.isEmpty()) text = t;
                String who = s(last.getCharSequence("sender"));
                if (!who.isEmpty() && convTitle.isEmpty()) sender = who;
            }
        } catch (Throwable ignored) {}
        String channel = "";
        try { channel = n.getChannelId() == null ? "" : n.getChannelId(); } catch (Throwable ignored) {}
        String label = pkg;
        try {
            PackageManager pm = ctx.getPackageManager();
            label = s(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Throwable ignored) {}
        boolean discord = DiscordGuess.isDiscord(pkg);
        boolean dm = discord ? DiscordGuess.dm(category, title, convTitle, group) : DiscordGuess.dmGeneric(category, group);
        boolean mention = DiscordGuess.mention(title, convTitle, text);
        boolean keep = hub.rules().keep(pkg);
        boolean empty = title.isEmpty() && text.isEmpty();
        StringBuilder lab = new StringBuilder();
        lab.append("SOURCE  TV\nPACKAGE  ").append(pkg).append("\nCHANNEL ID  ").append(channel).append("\nCATEGORY  ").append(category.isEmpty() ? "(NONE)" : category)
                .append("\nTITLE  ").append(NoteModel.clean(title, 120)).append("\nTEXT  ").append(NoteModel.clean(text, 200))
                .append("\nCONVERSATION TITLE  ").append(NoteModel.clean(convTitle, 120)).append("\nIS GROUP  ").append(group)
                .append("\nFLAGS  ongoing=").append(ongoing).append(" groupSummary=").append(summary).append(" clearable=").append(sbn.isClearable())
                .append("\nGUESS  dm=").append(dm).append(" mention=").append(mention).append(discord ? "  (DISCORD HEURISTIC, UNVERIFIED)" : "");
        if (NoteModel.ignore(pkg, ctx.getPackageName(), category, ongoing, summary, empty, keep)) {
            hub.addLab(lab + "\nRESULT  IGNORED");
            return;
        }
        NoteModel.Note note = new NoteModel.Note(NoteModel.SRC_TV, sbn.getKey());
        note.pkg = pkg;
        note.app = NoteModel.clean(label, NoteJson.MAX_APP);
        note.sender = NoteModel.clean(sender.isEmpty() ? label : sender, NoteJson.MAX_TITLE);
        note.conv = NoteModel.clean(convTitle.isEmpty() ? title : convTitle, NoteJson.MAX_CONV);
        note.text = NoteModel.clean(text.isEmpty() ? title : text, NoteModel.MAX_TEXT);
        note.whenMs = n.when > 0 ? n.when : System.currentTimeMillis();
        note.dm = dm;
        note.mention = mention;
        note.group = group;
        note.call = NoteModel.isCall(category);
        note.persistent = NoteModel.persistent(ongoing, category, keep);
        note.sub = NoteModel.clean(s(ex.getCharSequence(Notification.EXTRA_SUB_TEXT)), NoteJson.MAX_SUB);
        String[] replyFrom = {""};
        note.replyHandle = replyHandle(n, replyFrom);
        note.replySource = replyFrom[0];
        note.canReply = note.replyHandle != null;
        note.avatar = avatar(ctx, n, ex);
        hub.submit(note, lab.toString());   // 2.43: the REPLY line is added for every note in NoteHub
    }
}
