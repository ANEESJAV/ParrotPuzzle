package com.anees.puzzlemeadow;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.util.Calendar;

/**
 * Daily reminder notification, run once a day by WorkManager
 * (scheduled for ~10:00 AM local time from MainActivity).
 * The text rotates by day of year so it is not the same every day.
 */
public class ReminderWorker extends Worker {
    public static final int NOTIFICATION_ID = 1001;
    private static final String[] TEXTS = {
        "Your Daily Puzzle is waiting — come and play!",
        "Your streak is waiting! Solve today's puzzle.",
        "New puzzles are waiting for you!"
    };

    public ReminderWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Notifications.createChannel(getApplicationContext());
        int day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
        String text = TEXTS[day % TEXTS.length];
        Notifications.show(getApplicationContext(), NOTIFICATION_ID, "Puzzle Meadow", text);
        return Result.success();
    }
}
