package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.util.Arrays;
import java.util.List;

/** 2.27 ADB LAB: reading the pairing port and code out of dialog text, with samples of the real wordings. */
final class Tests227B {
    private Tests227B() {}

    static AdbDialogParse.Result p(String... t) { return AdbDialogParse.parse(Arrays.asList(t)); }

    static void run() {
        section("2.27 AdbDialogParse: the pairing dialog in several wordings");
        // the AOSP phone dialog as separate text nodes (the Wi-Fi hyphen is U+2011 on the real screen)
        AdbDialogParse.Result r = p("Pair with device", "Wi‑Fi pairing code", "482913", "IP address & Port", "192.168.1.23:41423", "Cancel");
        check(r.kind == AdbDialogParse.KIND_PAIRING && r.pairPort == 41423 && r.code.equals("482913") && r.host.equals("192.168.1.23") && r.complete(), "AOSP dialog, separate nodes: " + r.line());
        // a code with a space or a hyphen in the middle
        r = p("Pair with device", "Wi-Fi pairing code", "482 913", "IP address & Port", "10.0.0.8:37011");
        check(r.complete() && r.code.equals("482913") && r.pairPort == 37011, "code shown as 482 913");
        r = p("Wi-Fi pairing code", "482-913", "IP address & Port", "10.0.0.8:37011");
        check(r.complete() && r.code.equals("482913"), "code shown as 482-913");
        r = p("Wi-Fi pairing code", "482 913", "IP address & Port", "10.0.0.8:37011");
        check(r.complete() && r.code.equals("482913"), "code with a non breaking space");
        // one flat text with line breaks
        r = p("Pair with device\nWi-Fi pairing code\n061275\nIP address & Port\n192.168.0.101:44001");
        check(r.complete() && r.code.equals("061275") && r.pairPort == 44001, "one flat text, leading zero kept: " + r.line());
        // label and value in the same node
        r = p("Pairing code: 730184", "IP address and port: 172.16.4.9:40123");
        check(r.complete() && r.code.equals("730184") && r.pairPort == 40123 && r.host.equals("172.16.4.9"), "label and value in one text each");
        r = p("Wi-Fi pairing code 730184", "192.168.1.5:40123");
        check(r.complete() && r.code.equals("730184"), "code after the label in the same text");
        // other wordings: TV style
        r = p("Pair device with pairing code", "Pairing code", "905512", "IP address & port", "192.168.1.77:38009");
        check(r.complete() && r.code.equals("905512") && r.pairPort == 38009, "pairing code label next to the page button text");
        // another language: nothing but the shape
        r = p("WLAN-Kopplungscode", "123456", "IP-Adresse und Port", "192.168.178.20:40000");
        check(r.complete() && r.code.equals("123456") && r.pairPort == 40000, "German labels, found by shape");
        r = p("رمز الاقتران", "١٢٣٤٥٦", "192.168.1.9:41000");
        check(r.complete() && r.code.equals("123456"), "Arabic-Indic digits are read as digits");
        r = p("‎482913‎", "‎192.168.1.23:41423‎");
        check(r.complete() && r.code.equals("482913") && r.pairPort == 41423, "bidi marks around the values are ignored");
        r = p("Wi-Fi pairing code", "482913", "IP address & Port", "192.168.1.23:41423", "Pair with device");
        check(r.complete(), "order of nodes does not matter much");
        // the port from a port label only
        r = p("Wi-Fi pairing code", "482913", "Port: 41423");
        check(r.kind == AdbDialogParse.KIND_PAIRING && r.pairPort == 41423 && r.host.isEmpty() && !r.notes.isEmpty(), "port only from a label, with a note");
        // a code and no port
        r = p("Wi-Fi pairing code", "482913");
        check(r.kind == AdbDialogParse.KIND_PAIRING && r.pairPort == -1 && !r.complete() && r.code.equals("482913"), "code but no port: not complete");

        section("2.27 AdbDialogParse: what it must not take");
        r = p("Wi-Fi pairing code", "482913", "IP address & Port", "999.168.1.23:41423");
        check(!r.complete() && r.notes.toString().contains("BAD ADDRESS"), "an address with an octet over 255 is refused");
        r = p("Wi-Fi pairing code", "482913", "IP address & Port", "192.168.1.23:99999");
        check(!r.complete() && r.pairPort == -1, "a port over 65535 is refused");
        r = p("Wi-Fi pairing code", "482913", "IP address & Port", "192.168.1.23:80");
        check(!r.complete(), "a port under 1024 is refused");
        r = p("12:30", "Version 2.23", "Build 20261126", "192.168.1.23");
        check(r.kind == AdbDialogParse.KIND_NONE && !r.complete(), "a clock, a version and a build number are nothing");
        r = p("Wi-Fi pairing code", "123456", "654321", "192.168.1.5:40000");
        check(r.code.equals("123456") && r.complete(), "two six digit texts: the one right after the label wins");
        r = p("Wi-Fi pairing code", "123456", "192.168.1.5:40000", "123 456");
        check(r.complete() && r.code.equals("123456"), "the same code twice is fine");
        r = p("Some title", "123456", "other", "654321", "192.168.1.5:40000");
        check(r.code.isEmpty() && r.notes.toString().contains("SEVERAL"), "two different six digit texts and no label: no guess");
        r = p("Item 1234567", "192.168.1.5:40000");
        check(r.code.isEmpty(), "a seven digit text is not a code");
        r = p("Order 12345", "192.168.1.5:40000");
        check(r.code.isEmpty(), "a five digit text is not a code");
        r = p("");
        check(r.kind == AdbDialogParse.KIND_NONE && r.notes.contains("NO TEXT TO READ"), "an empty text");
        r = AdbDialogParse.parse(null);
        check(r.kind == AdbDialogParse.KIND_NONE, "null is safe");
        r = AdbDialogParse.parse(Arrays.asList((String) null, "  ", "x"));
        check(r.kind == AdbDialogParse.KIND_NONE, "null and blank entries are safe");
        r = p("Wi-Fi pairing code", "482913", "IP address & Port", "192.168.1.23:41423", "Other device", "192.168.1.50:35000");
        check(r.complete() && r.pairPort == 41423 && r.notes.toString().contains("TWO DIFFERENT"), "two addresses: the one after the code wins, with a note");
        r = p("192.168.1.50:35000", "Wi-Fi pairing code", "482913", "IP address & Port", "192.168.1.23:41423");
        check(r.complete() && r.pairPort == 41423, "the address after the code beats an earlier one");

        section("2.27 AdbDialogParse: the main page and the merge");
        r = p("Wireless debugging", "On", "Device name", "onn. 4K", "IP address & Port", "192.168.1.23:37123", "Pair device with pairing code", "Pair new devices using a six digit code", "Paired devices");
        check(r.kind == AdbDialogParse.KIND_PAGE && r.connectPort == 37123 && r.pairPort == -1 && r.code.isEmpty(), "the main page gives the connect port and no code: " + r.line());
        r = p("Wireless debugging", "Pair device with pairing code");
        check(r.kind == AdbDialogParse.KIND_NONE && r.notes.toString().contains("NO IP ADDRESS AND PORT"), "the page without the address says so");
        r = p("Pair with device", "Wi-Fi pairing code", "IP address & Port", "192.168.1.23:41423");
        check(r.kind == AdbDialogParse.KIND_PAIRING && r.pairPort == 41423 && r.code.isEmpty() && !r.complete() && r.notes.toString().contains("CODE IS NOT"), "a dialog with the code text missing is a pairing dialog without a code");
        AdbDialogParse.Merge m = new AdbDialogParse.Merge();
        check(!m.canPair() && !m.canConnect(), "an empty merge can do nothing");
        m.add(p("Wi-Fi pairing code", "482913", "IP address & Port", "192.168.1.23:41423"));
        check(m.canPair() && !m.canConnect() && m.pairPort == 41423, "a merge with the dialog can pair");
        m.add(p("Wireless debugging", "IP address & Port", "192.168.1.23:37123", "Pair device with pairing code"));
        check(m.canPair() && m.canConnect() && m.connectPort == 37123 && m.pairPort == 41423 && m.host.equals("192.168.1.23"), "the page adds the connect port and keeps the pairing values");
        m.add(null);
        m.add(p("nothing"));
        check(m.pairPort == 41423, "null and nothing change nothing");
        m.add(p("Wi-Fi pairing code", "111222", "IP address & Port", "192.168.1.23:41999"));
        check(m.code.equals("111222") && m.pairPort == 41999, "a newer dialog read replaces the older one");

        section("2.27 AdbDialogParse: helpers");
        check(AdbDialogParse.normalize("A‑B C‎").equals("A-B C") && AdbDialogParse.normalize(null).equals(""), "normalize");
        check(AdbDialogParse.normalize("١٢").equals("12") && AdbDialogParse.normalize("１２").equals("12"), "normalize: other digit scripts and full width digits");
        check(AdbDialogParse.validHost("192.168.1.2") && !AdbDialogParse.validHost("192.168.1") && !AdbDialogParse.validHost("a.b.c.d") && !AdbDialogParse.validHost("1.2.3.256") && !AdbDialogParse.validHost("") && !AdbDialogParse.validHost(null) && !AdbDialogParse.validHost("1.2.3.4.5") && !AdbDialogParse.validHost("1..3.4"), "validHost");
        check(AdbDialogParse.validPort(1024) && AdbDialogParse.validPort(65535) && !AdbDialogParse.validPort(1023) && !AdbDialogParse.validPort(65536) && !AdbDialogParse.validPort(-1), "validPort");
        r = p("Wi-Fi pairing code", "482913", "IP address & Port", "192.168.1.23:41423");
        check(r.line().equals("PAIRING DIALOG: PORT 41423, CODE 482913, HOST 192.168.1.23"), "the log line: " + r.line());
        check(p("nothing").line().equals("NOTHING USEFUL"), "the log line for nothing");
        List<String> noise = Arrays.asList("Wi-Fi pairing code", "482913", "IP address & Port", "192.168.1.23:41423");
        boolean same = true;
        for (int i = 0; i < 50; i++) same &= AdbDialogParse.parse(noise).complete();
        check(same, "parsing is repeatable (the poll reads the same screen again and again)");
    }
}
