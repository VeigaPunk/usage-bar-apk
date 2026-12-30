package io.github.veigapunk.usagebar;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/** Refreshes in the background every 15 minutes, the shortest period Android allows. */
public final class SyncJob extends JobService {
    private static final int ID = 1;
    private volatile Thread worker;
    private volatile boolean stopped;

    static void schedule(Context context) {
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        if (!new Store(context).hasSource()) {
            jobs.cancel(ID);
            return;
        }
        if (jobs.getPendingJob(ID) != null) return;
        jobs.schedule(new JobInfo.Builder(ID, new ComponentName(context, SyncJob.class))
            .setPeriodic(15 * 60_000L)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build());
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Thread thread;
        synchronized (this) {
            stopped = false;
            thread = new Thread(() -> {
                Sync.run(this);
                synchronized (SyncJob.this) {
                    if (!stopped) jobFinished(params, false);
                }
            }, "sync");
            worker = thread;
        }
        thread.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Thread thread;
        synchronized (this) {
            stopped = true;
            thread = worker;
        }
        if (thread != null) thread.interrupt();
        return false;
    }
}
