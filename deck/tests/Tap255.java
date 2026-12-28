package com.nokoding.visorlink;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** 2.55: drives Visor Link's own classes for Deck's Tests255Link (they are package private over there). */
public final class Tap255 {
    private Tap255() {}

    private static void check(boolean ok, String what) {
        try {
            Class<?> t = Class.forName("com.nokoding.deck.LogicTests");
            java.lang.reflect.Method m = t.getDeclaredMethod("check", boolean.class, String.class);
            m.setAccessible(true);
            m.invoke(null, ok, what);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    public static void run(String base, List<String> wire, Function<String, String> tvCode, Consumer<String> ok, Consumer<String> no, Runnable later) {
        String client = "0123456789abcdef0123456789abcdef";
        String refresh = SpotLogin.exchange(base + "/token", client, "the-code", "the-verifier");
        check(refresh.endsWith("SECRET") && wire.get(wire.size() - 1).contains("code_verifier=the-verifier")
                && !wire.get(wire.size() - 1).contains("client_secret"), "the phone trades the code with its verifier and no secret");

        SpotLogin.Offer o = SpotLogin.begin(base, "t");
        check(o.error.isEmpty() && SpotLogin.state(base, "t", o.id).equals("waiting"), "the TV asks");
        check(o.code.equals(tvCode.apply(o.id)), "phone and TV show the same check code");
        check(!SpotLogin.send(base, "t", o, client, refresh), "nothing is taken before OK on the TV");
        ok.accept(o.id);
        check(SpotLogin.state(base, "t", o.id).equals("ready") && SpotLogin.send(base, "t", o, client, refresh), "after OK it is taken");
        boolean hidden = true;
        for (int i = 1; i < wire.size(); i++) hidden &= !wire.get(i).contains("SECRET") && !wire.get(i).contains(client);
        check(hidden, "what crossed to the TV never shows the sign in");
        check(!SpotLogin.send(base, "t", o, client, refresh), "one offer takes one sign in");

        o = SpotLogin.begin(base, "t");
        no.accept(o.id);
        check(SpotLogin.state(base, "t", o.id).equals("refused") && !SpotLogin.send(base, "t", o, client, refresh), "Back on the TV refuses");
        check(!SpotLogin.begin(base, "t").error.isEmpty(), "and the TV stays quiet for a moment");
        later.run();
        o = SpotLogin.begin(base, "t");
        later.run();
        later.run();
        check(o.error.isEmpty() && SpotLogin.state(base, "t", o.id).equals("gone"), "an unanswered question runs out");
    }
}
