package vibro.navigator.main;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import vibro.navigator.android.dispatch.AndroidTaskScheduler;
import vibro.navigator.logging.AppLogger;

record MainActivityIncomingLocationRead(@StringRes int label, Future<?> worker) {
    private static final String TAG = "MainRouteInput";
    // A skipped read may still occupy a thread if the network or provider ignores interruption.
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(
            0, 4, 30, TimeUnit.SECONDS, new SynchronousQueue<>());

    @Nullable
    static <T> MainActivityIncomingLocationRead start(
            @StringRes int label, Supplier<T> read, Consumer<T> apply, Consumer<Runnable> onComplete) {
        try {
            Future<?> worker = WORKERS.submit(() -> {
                T result = readSafely(read);
                AndroidTaskScheduler.main().post(() -> onComplete.accept(() -> apply.accept(result)));
            });
            return new MainActivityIncomingLocationRead(label, worker);
        } catch (RejectedExecutionException error) {
            AppLogger.w(TAG, "No route input worker available", error);
            apply.accept(null);
            return null;
        }
    }

    void cancel() {
        worker.cancel(true);
    }

    @Nullable
    private static <T> T readSafely(Supplier<T> read) {
        try {
            return read.get();
        } catch (RuntimeException error) {
            AppLogger.w(TAG, "Route input read failed", error);
            return null;
        }
    }
}
