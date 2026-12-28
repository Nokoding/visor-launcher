package com.nokoding.visorlink;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 1.3 AUTO CHECK: the periodic job. */
public class UpdateJob extends JobService {
    @Override
    public boolean onStartJob(final JobParameters params) {
        Updater.autoCheck(this, new Runnable() {
            @Override public void run() { jobFinished(params, false); }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false; // the next period tries again
    }
}
