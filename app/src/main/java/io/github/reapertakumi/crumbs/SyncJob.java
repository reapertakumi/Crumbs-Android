package io.github.reapertakumi.crumbs;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Runs when Android sees a network, until everything saved on the phone is on the server. */
public class SyncJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            Sync.Result r = Sync.run(getApplicationContext(), false);
            Sync.notifyResult(getApplicationContext(), r);
            // try again later (with backoff) while Crumbs can't be reached
            jobFinished(params, r.left > 0 && (!r.reached || !r.signedIn));
        }, "crumbs-sync-job").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
