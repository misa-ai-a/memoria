package com.divya.memoria;

import android.app.job.JobParameters;
import android.app.job.JobService;

/**
 * The scheduled side of auto-delete. Android wakes this about once a day while the app is
 * installed, and it runs exactly the same purge the app runs when it opens, so the setting is
 * carried out even on days he never opens Memoria.
 */
public class PurgeJobService extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(new Runnable() {
            public void run() {
                int removed = 0;
                try { removed = TrashStore.purge(PurgeJobService.this); } catch (Throwable ignored) { }
                if (removed > 0) MediaRepo.NEEDS_RELOAD = true;
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return false; }
}
