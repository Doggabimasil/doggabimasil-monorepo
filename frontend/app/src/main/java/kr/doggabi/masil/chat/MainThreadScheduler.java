package kr.doggabi.masil.chat;

import android.os.Handler;
import android.os.Looper;

public final class MainThreadScheduler implements Scheduler {

    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public Task schedule(Runnable runnable, long delayMs) {
        handler.postDelayed(runnable, delayMs);
        return () -> handler.removeCallbacks(runnable);
    }
}
