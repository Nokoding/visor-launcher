package com.nokoding.deck;

import java.util.ArrayList;

/**
 * 2.53: the phones the user allowed, one line each: paired device id, Android's key fingerprint, the check code and the
 * name. Pure Java. It holds no key and no secret. At most MAX, the oldest goes first.
 */
final class TvAdbBook {
    static final int MAX = 12;
    static final String PREF = "adbPhones";

    static final class Phone {
        final String deviceId, fingerprint, code, name;

        Phone(String deviceId, String fingerprint, String code, String name) {
            this.deviceId = deviceId;
            this.fingerprint = fingerprint;
            this.code = code;
            this.name = name;
        }
    }

    final ArrayList<Phone> phones = new ArrayList<>();

    static TvAdbBook load(String text) {
        TvAdbBook b = new TvAdbBook();
        if (text == null) return b;
        for (String line : text.split("\n")) {
            String[] p = line.split("\t", -1);
            if (p.length == 4 && !p[0].isEmpty() && !p[1].isEmpty()) b.phones.add(new Phone(p[0], p[1], p[2], p[3]));
        }
        return b;
    }

    String save() {
        StringBuilder s = new StringBuilder();
        for (Phone p : phones) s.append(clean(p.deviceId)).append('\t').append(clean(p.fingerprint)).append('\t').append(clean(p.code)).append('\t').append(clean(p.name)).append('\n');
        return s.toString();
    }

    private static String clean(String s) { return s.replace('\t', ' ').replace('\n', ' '); }

    /** One entry per key and per paired device. */
    void remember(String deviceId, String fingerprint, String code, String name) {
        for (int i = phones.size() - 1; i >= 0; i--) {
            Phone p = phones.get(i);
            if (p.deviceId.equals(deviceId) || p.fingerprint.equals(fingerprint)) phones.remove(i);
        }
        phones.add(new Phone(deviceId, fingerprint, code, name));
        while (phones.size() > MAX) phones.remove(0);
    }

    boolean knows(String deviceId) {
        for (Phone p : phones) if (p.deviceId.equals(deviceId)) return true;
        return false;
    }

    boolean remove(String fingerprint) {
        boolean any = false;
        for (int i = phones.size() - 1; i >= 0; i--) if (phones.get(i).fingerprint.equals(fingerprint)) { phones.remove(i); any = true; }
        return any;
    }
}
