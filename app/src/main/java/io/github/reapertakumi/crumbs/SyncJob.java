package io.github.reapertakumi.crumbs;

import android.app.job.JobParameters;
import android.app.job.JobService;

/**
 * Background work: syncing what was saved on the phone (until it's all on the
 * server) and the daily update check.
 */
public class SyncJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            if (params.getJobId() == Updater.JOB_ID) {
                Updater.backgroundCheck(getApplicationContext());
                jobFinished(params, false);
                return;
            }
            Sync.Result r = Sync.run(getApplicationContext(), false);
            Sync.notifyResult(getApplicationContext(), r);
            // try again later (with backoff) while Crumbs can't be reached, is locked or signed out
            jobFinished(params, r.left > 0 && (!r.reached || !r.signedIn || r.locked));
        }, "crumbs-job").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
