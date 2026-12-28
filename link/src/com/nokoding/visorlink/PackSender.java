package com.nokoding.visorlink;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Packs: sends one preset from the phone's library to the TV. Blocking, no Android classes. Steps: read the TV set, check
 * every file against the TV's caps, work out whether it fits (SendPlan), remove slots the TV has that the phone lacks, make
 * or rename the preset, send the files one by one with progress, and activate again when the preset is the active one (so
 * the TV reloads the new files). When the TV is full it stops before sending anything and says which presets could go.
 */
final class PackSender {
    private PackSender() {}

    /** Progress for the whole preset. Return false to cancel. */
    interface Listener {
        boolean onProgress(String slot, int slotIndex, int slotCount, long doneBytes, long totalBytes);
    }

    static final class Result {
        boolean ok, cancelled, needRoom;
        String message = "";
        String failedSlot = "";
        SendPlan.Plan plan;
        TvState tv;
        long sent;
    }

    static Result fail(String msg) {
        Result r = new Result();
        r.message = msg;
        return r;
    }

    static Result send(PackClient c, PackLibrary lib, String id, Listener l) {
        PackLibrary.Preset p = lib.get(id);
        if (p == null) return fail("NO SUCH PRESET");
        if (p.slots.isEmpty()) return fail("THE PRESET HAS NO FILES YET");
        PackClient.StateResult st = c.state();
        if (!st.reply.answered()) return fail(st.reply.say());
        if (!st.reply.ok()) return fail(st.reply.say());
        if (st.tv == null) return fail("BAD ANSWER FROM THE TV");
        TvState tv = st.tv;
        long total = 0;
        List<String> slots = p.slotNames();
        for (String s : slots) {
            PackLibrary.Entry e = p.slots.get(s);
            if (e.bytes > tv.cap(s)) { Result r = fail(PackLimits.label(s) + " IS OVER " + PackLimits.size(tv.cap(s)) + ", WHAT THE TV TAKES FOR IT"); r.failedSlot = s; return r; }
            total += e.bytes;
        }
        if (p.icons() > tv.maxIcons) return fail("THE TV TAKES AT MOST " + tv.maxIcons + " ICONS");
        SendPlan.Plan plan = SendPlan.plan(tv, id, total, slots);
        if (!plan.ok()) {
            Result r = new Result();
            r.needRoom = true;
            r.plan = plan;
            r.tv = tv;
            r.message = plan.needsPlace ? "THE TV HOLDS " + tv.maxPresets + " PRESETS ALREADY" : "THE TV NEEDS " + PackLimits.size(plan.need - plan.free) + " MORE ROOM";
            return r;
        }
        for (String s : plan.removeSlots) c.deleteSlot(id, s);
        PackReply pr = c.putPreset(id, p.name);
        if (!pr.ok()) {
            Result r = pr.status == 507 ? roomFromReply(pr, tv) : fail(pr.say());
            return r;
        }
        final long grand = total;
        long done = 0;
        int idx = 0;
        // small files first, icons last, so a full TV is found early
        List<String> order = new ArrayList<String>(slots);
        java.util.Collections.sort(order, new java.util.Comparator<String>() {
            @Override public int compare(String a, String b) {
                int ka = PackLimits.kind(a) == PackLimits.K_ICON ? 1 : 0, kb = PackLimits.kind(b) == PackLimits.K_ICON ? 1 : 0;
                return ka != kb ? ka - kb : a.compareTo(b);
            }
        });
        for (final String s : order) {
            idx++;
            File f = lib.file(id, s);
            PackLibrary.Entry e = p.slots.get(s);
            if (f == null) { Result r = fail(PackLimits.label(s) + ": THE FILE IS MISSING ON THIS PHONE"); r.failedSlot = s; return r; }
            final long base = done;
            final int i = idx;
            final int n = order.size();
            final Listener lis = l;
            final boolean[] stop = {false};
            PackReply fr = c.putFile(id, s, e.ext, f, new PackClient.Progress() {
                @Override public boolean onBytes(long sent, long tot) {
                    if (lis == null) return true;
                    boolean keep = lis.onProgress(s, i, n, base + sent, grand);
                    if (!keep) stop[0] = true;
                    return keep;
                }
            });
            if (stop[0]) { Result r = new Result(); r.cancelled = true; r.message = "CANCELLED"; r.sent = done; return r; }
            if (!fr.ok()) {
                Result r = fr.status == 507 ? roomFromReply(fr, tv) : fail(PackLimits.label(s) + ": " + fr.say());
                r.failedSlot = s;
                r.sent = done;
                return r;
            }
            done += e.bytes;
        }
        c.favorite(id, p.favorite);   // the TV's favorite flag follows the phone's
        if (id.equals(tv.active)) c.activate(id);
        Result r = new Result();
        r.ok = true;
        r.sent = done;
        r.tv = tv;
        r.message = "SENT " + p.name.toUpperCase(java.util.Locale.ROOT) + ", " + PackLimits.size(done);
        return r;
    }

    private static Result roomFromReply(PackReply pr, TvState tv) {
        Result r = new Result();
        r.needRoom = true;
        r.tv = tv;
        SendPlan.Plan plan = new SendPlan.Plan();
        plan.fits = false;
        plan.needsPlace = pr.code.equals("count");
        plan.need = pr.need;
        plan.free = pr.free;
        plan.evict.addAll(pr.evict);
        plan.swap.addAll(pr.swap);
        r.plan = plan;
        r.message = pr.say();
        return r;
    }

    /** Removes presets from the TV to make room. A favorite is removed with the force header. Stops at the first failure. */
    static String freeUp(PackClient c, TvState tv, List<String> ids) {
        for (String id : ids) {
            TvState.Preset t = tv.find(id);
            PackReply r = c.deletePreset(id, t != null && t.favorite);
            if (!r.ok() && r.status != 404) return r.say();
        }
        return null;
    }
}
