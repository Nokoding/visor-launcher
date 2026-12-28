package com.nokoding.visorlink;

/** Checks what the user types in the ADB TERMINAL before anything leaves the phone. Pure Java. Null means fine. */
final class AdbInput {
    static final int MAX_COMMAND = 1000;

    private AdbInput() {}

    /** The TV must be a home network address, like the rest of Visor Link. */
    static String checkHost(String raw) {
        String h = Address.cleanHost(raw);
        if (h.isEmpty()) return "TYPE THE TV ADDRESS";
        if (!Address.isPrivateHost(h)) return "THAT IS NOT A HOME NETWORK ADDRESS";
        return null;
    }

    static String checkPort(String raw) {
        return Address.parsePort(raw, -1) < 0 ? "THE PORT IS A NUMBER FROM 1 TO 65535" : null;
    }

    static String checkCode(String raw) {
        return Code.valid(raw) ? null : "TYPE THE 6 DIGIT CODE";
    }

    /** One line, not empty, no NUL, at most 1000 characters. */
    static String checkCommand(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "TYPE A COMMAND";
        if (raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0 || raw.indexOf('\u0000') >= 0) return "ONE LINE ONLY";
        if (raw.length() > MAX_COMMAND) return "THAT COMMAND IS TOO LONG";
        return null;
    }

    /** The name the TV shows for this phone in its list of allowed computers: visorlink@ plus the model, safe characters only. */
    static String keyName(String model) {
        StringBuilder b = new StringBuilder("visorlink@");
        String m = model == null ? "" : model;
        for (int i = 0; i < m.length() && b.length() < 40; i++) {
            char c = m.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '.' || c == '-' || c == '_';
            b.append(ok ? c : '_');
        }
        if (m.isEmpty()) b.append("phone");
        return b.toString();
    }
}
