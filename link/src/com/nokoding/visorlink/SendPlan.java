package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Packs: before it sends a preset, the phone works out whether the TV has room (docs/packs-protocol.md, "When the TV is
 * full") and, when not, which presets the TV could give up. The order is the same as Deck's: not favorite first, oldest
 * use first, the active one late, favorites last. Pure Java.
 */
final class SendPlan {
    private SendPlan() {}

    static final class Plan {
        boolean fits = true;
        boolean needsPlace;
        long need, free;
        /** Non favorite presets that would make room, in order. Empty when they are not enough. */
        final List<String> evict = new ArrayList<String>();
        /** Every favorite, in giving up order, for a swap. */
        final List<String> swap = new ArrayList<String>();
        /** Slots the TV holds for this preset that the phone's copy lacks. They are removed first. */
        final List<String> removeSlots = new ArrayList<String>();
        boolean ok() { return fits && !needsPlace; }
    }

    static List<TvState.Preset> order(List<TvState.Preset> all, String active) {
        final List<TvState.Preset> a = new ArrayList<TvState.Preset>(), b = new ArrayList<TvState.Preset>(), c = new ArrayList<TvState.Preset>(), d = new ArrayList<TvState.Preset>();
        for (TvState.Preset p : all) {
            boolean act = p.id.equals(active);
            if (!p.favorite && !act) a.add(p);
            else if (!p.favorite) b.add(p);
            else if (!act) c.add(p);
            else d.add(p);
        }
        Comparator<TvState.Preset> byUse = new Comparator<TvState.Preset>() {
            @Override public int compare(TvState.Preset x, TvState.Preset y) {
                if (x.used != y.used) return x.used < y.used ? -1 : 1;
                return x.id.compareTo(y.id);
            }
        };
        Collections.sort(a, byUse);
        Collections.sort(c, byUse);
        List<TvState.Preset> out = new ArrayList<TvState.Preset>(a);
        out.addAll(b);
        out.addAll(c);
        out.addAll(d);
        return out;
    }

    /**
     * @param total the bytes of the whole preset as it will be sent
     * @param slots the slot names of the phone's copy
     */
    static Plan plan(TvState tv, String id, long total, List<String> slots) {
        Plan p = new Plan();
        TvState.Preset there = tv.find(id);
        long existing = there == null ? 0 : there.bytes;
        p.free = tv.free;
        p.need = total - existing;
        p.fits = p.need <= tv.free;
        p.needsPlace = there == null && tv.presets.size() >= tv.maxPresets;
        if (there != null) for (String s : there.slots) if (!slots.contains(s)) p.removeSlots.add(s);
        if (p.ok()) return p;
        List<TvState.Preset> others = new ArrayList<TvState.Preset>();
        for (TvState.Preset o : tv.presets) if (!o.id.equals(id)) others.add(o);
        List<TvState.Preset> ord = order(others, tv.active);
        long shortfall = p.need - tv.free;
        long freed = 0;
        int n = 0;
        List<String> picks = new ArrayList<String>();
        boolean enough = false;
        for (TvState.Preset o : ord) {
            if (o.favorite) continue;
            picks.add(o.id);
            freed += o.bytes;
            n++;
            if (freed >= shortfall && (!p.needsPlace || n >= 1)) { enough = true; break; }
        }
        if (enough) p.evict.addAll(picks);
        for (TvState.Preset o : ord) if (o.favorite) p.swap.add(o.id);
        return p;
    }
}
