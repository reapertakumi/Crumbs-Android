package io.github.reapertakumi.crumbs

import android.app.job.JobParameters
import android.app.job.JobService

/** Background work: syncing (whenever Android sees a network), the daily update check and installing updates. */
class SyncJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread({
            if (params.jobId == Updater.JOB_ID || params.jobId == Updater.INSTALL_JOB_ID) {
                Updater.background(applicationContext, look = params.jobId == Updater.JOB_ID)
                jobFinished(params, false)
                return@Thread
            }
            Store.init(applicationContext)
            while (!Store.ready.value) Thread.sleep(20)
            val done = Sync.run(applicationContext, manual = false)
            // try again later (with backoff) while Crumbs can't be reached, is locked or signed out
            jobFinished(params, !done)
        }, "crumbs-job").start()
        return true
    }

    override fun onStopJob(params: JobParameters) = params.jobId != Updater.INSTALL_JOB_ID
}
