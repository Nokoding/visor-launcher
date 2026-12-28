package com.nokoding.visorlink;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/** 1.3: finds the reply action of a notification and fires it with a text. The Android half of voice reply. NOT tried on a phone. */
final class ReplyActions {
    private ReplyActions() {}

    static final class Handle {
        final PendingIntent intent;
        final RemoteInput[] inputs;
        final String resultKey;
        final String replyKey;

        Handle(PendingIntent intent, RemoteInput[] inputs, String resultKey, String replyKey) {
            this.intent = intent;
            this.inputs = inputs;
            this.resultKey = resultKey;
            this.replyKey = replyKey;
        }
    }

    /** The action marked as reply when there is one, else the first with a free text input (wearable actions count too). */
    static Handle find(Notification n) {
        List<Notification.Action> all = new ArrayList<Notification.Action>();
        if (n.actions != null) for (Notification.Action a : n.actions) all.add(a);
        all.addAll(new Notification.WearableExtender(n).getActions());
        Handle first = null;
        for (int i = 0; i < all.size(); i++) {
            Notification.Action a = all.get(i);
            if (a == null || a.actionIntent == null || a.getRemoteInputs() == null) continue;
            for (RemoteInput in : a.getRemoteInputs()) {
                if (!in.getAllowFreeFormInput()) continue;
                Handle h = new Handle(a.actionIntent, a.getRemoteInputs(), in.getResultKey(),
                        Payload.cap("a" + i + ":" + in.getResultKey(), Payload.MAX_REPLY_KEY));
                if (a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_REPLY) return h;
                if (first == null) first = h;
                break;
            }
        }
        return first != null ? first : car(n);
    }

    /** 1.4: some chat apps only offer their reply to Android Auto. */
    @SuppressWarnings("deprecation")
    private static Handle car(Notification n) {
        Notification.CarExtender.UnreadConversation u = new Notification.CarExtender(n).getUnreadConversation();
        if (u == null) return null;
        PendingIntent p = u.getReplyPendingIntent();
        RemoteInput in = u.getRemoteInput();
        if (p == null || in == null || !in.getAllowFreeFormInput()) return null;
        return new Handle(p, new RemoteInput[]{in}, in.getResultKey(), Payload.cap("c:" + in.getResultKey(), Payload.MAX_REPLY_KEY));
    }

    /** True when Android accepted the action. That does not prove the app delivered the message. */
    static boolean fire(Context c, Handle h, String text) {
        try {
            Intent fill = new Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            Bundle b = new Bundle();
            b.putCharSequence(h.resultKey, text);
            RemoteInput.addResultsToIntent(h.inputs, fill, b);
            RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT);
            h.intent.send(c, 0, fill);
            return true;
        } catch (PendingIntent.CanceledException | RuntimeException e) {
            return false;
        }
    }
}
