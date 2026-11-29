package com.anees.puzzlemeadow;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/**
 * One-time 4-hour notice: posted when the hints/peeks pool refills.
 * Scheduled from the game via the JS Bridge (scheduleRefillNotice);
 * re-scheduling restarts the 4-hour timer (ExistingWorkPolicy.REPLACE).
 */
public class RefillWorker extends Worker {
    public static final int NOTIFICATION_ID = 1002;

    public RefillWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Notifications.createChannel(getApplicationContext());
        Notifications.show(getApplicationContext(), NOTIFICATION_ID,
                "Hints are back!",
                "Your 3 hints and 2 peeks are full again — come and play!");
        return Result.success();
    }
}
