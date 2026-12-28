package com.nokoding.visorlink;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** JVM tests for TV STEPS (1.14): parsing, the client over real sockets and the run of one step. Run with link/tools/test.sh. */
public final class StepTests {
    private static int passed, failed;

    private static void check(boolean ok, String what) {
        if (ok) passed++;
        else {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    private static final List<String> SEEN = new ArrayList<>();
    private static int runAsked;
    private static String mode = "";

    public static void main(String[] args) throws Exception {
        parsing();
        icons();
        sockets();
        System.out.println("RESULT: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    private static void parsing() throws Exception {
        Steps.Board b = Steps.board("{\"v\":1,\"deck\":\"2.65\",\"allowed\":false,\"adb\":\"ready\",\"run\":\"\",\"new\":1,\"steps\":["
                + "{\"id\":\"test.play\",\"group\":\"tests\",\"title\":\"PLAY TEST\",\"about\":\"a\",\"shell\":false,\"allow\":false,\"ok\":true,\"why\":\"\",\"whyText\":\"\",\"gives\":\"text\",\"tv\":\"NOT RUN YET\"},"
                + "{\"id\":\"../x\",\"group\":\"fix\"},"
                + "{\"id\":\"tv.picture\",\"group\":\"fix\",\"title\":\"TAKE A TV PICTURE\",\"ok\":false,\"why\":\"notallowed\",\"gives\":\"image\"}]}");
        check(b.steps.size() == 2, "a bad id is left out");
        check(b.group(Steps.TESTS).size() == 1 && b.find("tv.picture").why.equals("notallowed"), "groups and find");
        check(!b.allowed && b.adb.equals("ready") && b.find("test.play").tv.equals("NOT RUN YET"), "fields");

        Steps.Run r = Steps.run("{\"run\":\"ab\",\"id\":\"tv.report\",\"state\":\"done\",\"code\":\"\",\"text\":\"t\",\"lines\":[\"one\"],"
                + "\"file\":{\"name\":\"../../evil.zip\",\"type\":\"text/html\",\"size\":3}}");
        check(r.fileName.equals("evil.zip"), "a file name is never a path");
        check(r.fileType.equals("application/zip"), "only png or zip");
        check(!r.running() && !r.failed() && r.lines.size() == 1, "run state");

        Steps.Guide g = Steps.guide("{\"v\":1,\"ready\":false,\"current\":\"wireless\",\"steps\":["
                + "{\"id\":\"allow\",\"state\":\"done\"},{\"id\":\"wireless\",\"do\":\"wireless\",\"button\":\"OPEN IT ON THE TV\",\"state\":\"todo\"}]}");
        check(g.now() != null && g.now().act.equals("wireless") && g.place() == 2, "the guide shows the current step");
        check(Steps.needsGuide("noadb") && Steps.needsGuide("adbunpaired") && !Steps.needsGuide("adb") && !Steps.needsGuide(""), "needsGuide");
        check(!Steps.idOk("a/b") && !Steps.idOk("") && Steps.idOk("setup.mic"), "ids");
    }

    private static void icons() {
        for (String p : MsIcon.PATHS) {
            final int[] n = {0};
            MsIcon.read(p, new MsIcon.Sink() {
                @Override public void move(float x, float y) { n[0]++; }
                @Override public void line(float x, float y) { n[0]++; }
                @Override public void cubic(float a, float b, float c, float d, float e, float f) { n[0]++; }
                @Override public void close() { }
            });
            check(n[0] > 3, "an icon path reads");
        }
        check(MsIcon.PATHS.length == MsIcon.SHIELD + 1, "one path per icon number");
    }

    private static void sockets() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", new HttpHandler() {
            @Override public void handle(HttpExchange x) throws IOException {
                String path = x.getRequestURI().getPath(), method = x.getRequestMethod();
                SEEN.add(method + " " + path + " " + x.getRequestHeaders().getFirst("X-Visor-Token") + " "
                        + x.getRequestHeaders().getFirst("Content-Length"));
                if (mode.equals("old")) answer(x, 404, "{\"error\":\"no such route\"}");
                else if (mode.equals("unpaired")) answer(x, 401, "{\"error\":\"unpaired\"}");
                else if (mode.equals("refuse")) answer(x, 503, "{\"error\":\"Visor never paired\",\"code\":\"adbunpaired\"}");
                else if (path.equals("/steps")) {
                    StringBuilder s = new StringBuilder("{\"v\":1,\"steps\":[");
                    for (int i = 0; i < 40; i++) {
                        s.append(i == 0 ? "" : ",").append("{\"id\":\"s.").append(i).append("\",\"about\":\"").append(new String(new char[150]).replace('\0', 'a')).append("\"}");
                    }
                    answer(x, 200, s.append("]}").toString());
                } else if (path.startsWith("/steps/run/") && path.endsWith("/file")) {
                    byte[] file = new byte[70000];
                    file[69999] = 7;
                    x.getResponseHeaders().add("Content-Type", "application/zip");
                    x.sendResponseHeaders(200, file.length);
                    x.getResponseBody().write(file);
                    x.close();
                } else if (path.startsWith("/steps/run/")) {
                    runAsked++;
                    answer(x, 200, runAsked < 3 ? "{\"state\":\"running\"}"
                            : "{\"state\":\"done\",\"text\":\"MADE\",\"file\":{\"name\":\"deck-report.zip\",\"type\":\"application/zip\",\"size\":70000}}");
                } else if (path.equals("/steps/allow")) answer(x, 202, "{\"id\":\"9f2c\",\"code\":\"4F1A 09C2\",\"state\":\"waiting\"}");
                else if (method.equals("POST") && path.startsWith("/steps/setup/")) answer(x, 202, "{\"ok\":1}");
                else if (method.equals("POST")) answer(x, 202, "{\"run\":\"5b0e\",\"id\":\"tv.report\",\"state\":\"running\"}");
                else answer(x, 404, "{\"error\":\"gone\",\"code\":\"gone\"}");
            }
        });
        server.start();
        try {
            StepClient tv = new StepClient("http://127.0.0.1:" + server.getAddress().getPort(), "tok");
            check(tv.board().steps.size() == 40, "a list over 4 KB arrives whole");
            check(SEEN.get(0).startsWith("GET /steps tok"), "the token goes along");

            File dir = Files.createTempDirectory("steps").toFile();
            final long[] slept = {0};
            StepRunner.Sleeper quick = new StepRunner.Sleeper() {
                @Override public void sleep(long ms) { slept[0] += ms; }
            };
            SEEN.clear();
            StepRunner.End end = StepRunner.run(tv, "tv.report", dir, quick);
            check(SEEN.get(0).equals("POST /steps/tv.report tok 0"), "a start has an empty body: " + SEEN.get(0));
            check(end.ok && end.text.equals("MADE") && runAsked == 3 && slept[0] == 3000, "polls until done");
            check(end.file != null && end.file.length() == 70000 && end.file.getName().equals("deck-report.zip"), "the file arrives whole");

            check(tv.allow().code.equals("4F1A 09C2"), "allow gives the code");
            tv.guideDo("wireless");
            check(SEEN.get(SEEN.size() - 1).startsWith("POST /steps/setup/wireless tok"), "the guide button");

            mode = "refuse";
            end = StepRunner.run(tv, "setup.mic", dir, quick);
            check(!end.ok && end.code.equals("adbunpaired") && Steps.needsGuide(end.code) && end.text.equals("Visor never paired"), "a refusal keeps its code");

            mode = "old";
            check(kind(tv).equals(StepClient.OLD_DECK), "an old Visor");
            mode = "unpaired";
            check(kind(tv).equals(StepClient.UNPAIRED), "unpaired");
        } finally {
            server.stop(0);
        }
        check(kind(new StepClient("http://127.0.0.1:1", "tok")).equals(StepClient.OFFLINE), "no TV");
    }

    private static String kind(StepClient tv) {
        try {
            tv.board();
            return "";
        } catch (StepClient.Fail f) {
            return f.kind;
        }
    }

    private static void answer(HttpExchange x, int status, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(status, b.length);
        OutputStream os = x.getResponseBody();
        os.write(b);
        x.close();
    }
}
