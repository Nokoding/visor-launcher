package com.nokoding.visorlink;

import java.io.File;

/** 1.14 TV STEPS: one step from tap to result. Blocking, for a worker thread. No Android classes. */
final class StepRunner {
    static final int POLL_MS = 1000, POLLS = 180, MISSES = 5;

    interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    /** How a step ended. */
    static final class End {
        boolean ok;
        /** The run or refusal code. See Steps.needsGuide. */
        String code = "", text = "", kind = "";
        Steps.Run run;
        File file;
    }

    private StepRunner() {}

    static End run(StepClient tv, String id, File dir, Sleeper sleeper) {
        End end = new End();
        try {
            String run = tv.start(id);
            int misses = 0;
            for (int i = 0; i < POLLS; i++) {
                sleeper.sleep(POLL_MS);
                Steps.Run r;
                try {
                    r = tv.run(run);
                    misses = 0;
                } catch (StepClient.Fail f) {
                    // RESTART DECK and a slow TV can miss a few answers
                    if (StepClient.OFFLINE.equals(f.kind) && ++misses <= MISSES) continue;
                    throw f;
                }
                if (r.running()) continue;
                end.run = r;
                end.ok = !r.failed();
                end.code = r.code;
                end.text = r.text;
                if (end.ok && r.hasFile()) {
                    File out = new File(dir, r.fileName);
                    tv.file(run, out);
                    end.file = out;
                }
                return end;
            }
            end.code = "timeout";
            end.text = "THE TV DID NOT FINISH IN 3 MINUTES";
        } catch (StepClient.Fail f) {
            end.ok = false;
            end.code = f.code;
            end.kind = f.kind;
            end.text = f.getMessage();
        } catch (InterruptedException e) {
            end.code = "stopped";
            end.text = "STOPPED";
            Thread.currentThread().interrupt();
        }
        return end;
    }
}
