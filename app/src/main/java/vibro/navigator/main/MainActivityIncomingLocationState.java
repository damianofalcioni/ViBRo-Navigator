package vibro.navigator.main;

import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.os.BundleCompat;
import androidx.core.util.Consumer;

import java.util.ArrayDeque;
import java.util.ArrayList;

/** Applies route inputs in arrival order once the form is ready. */
final class MainActivityIncomingLocationState {
    interface Applier {
        /** Returns the read in progress, whose result is delivered on the main thread. */
        @Nullable MainActivityIncomingLocationRead apply(
                @NonNull Intent intent, @NonNull Consumer<Runnable> onAsyncComplete);
    }

    static final String APPLIED = "incomingLocationApplied";
    private static final String STATE_PENDING = "pendingIncomingLocations";

    private final ArrayDeque<Intent> pending = new ArrayDeque<>();
    @Nullable
    private Applier applier;
    private Consumer<Integer> showProgress = ignored -> { };
    private boolean receivedInput;
    @Nullable
    private MainActivityIncomingLocationRead activeRead;

    void restore(@Nullable Bundle state, @Nullable Intent launchIntent) {
        ArrayList<Intent> saved = state == null ? null
                : BundleCompat.getParcelableArrayList(state, STATE_PENDING, Intent.class);
        if (saved != null) {
            // An empty saved list means the launch intent has already been considered.
            receivedInput = true;
            pending.addAll(saved);
        } else if (state != null && state.getBoolean(APPLIED)) {
            receivedInput = true;
        } else {
            accept(launchIntent);
        }
    }

    void accept(@Nullable Intent intent) {
        if (intent == null || !isRouteInput(intent)) {
            return;
        }
        receivedInput = true;
        // Give each delivery a separate identity so a skipped read cannot apply to the next input.
        pending.addLast(new Intent(intent));
        drain();
    }

    void onStartupReady(@NonNull Applier applier, @NonNull Consumer<Integer> showProgress) {
        this.applier = applier;
        this.showProgress = showProgress;
        drain();
    }

    private void drain() {
        while (applier != null && activeRead == null && !pending.isEmpty()) {
            Intent input = pending.getFirst();
            activeRead = applier.apply(input, result -> completeAsync(input, result));
            if (activeRead == null) {
                pending.removeFirst();
            }
        }
        showProgress.accept(activeRead == null ? 0 : activeRead.label());
    }

    private void completeAsync(@NonNull Intent input, @NonNull Runnable result) {
        if (activeRead != null && pending.peekFirst() == input) {
            result.run();
            advance();
        }
    }

    void skipActiveRead() {
        if (activeRead != null) {
            activeRead.cancel();
            advance();
        }
    }

    private void advance() {
        pending.removeFirst();
        activeRead = null;
        drain();
    }

    void dispose() {
        if (activeRead != null) {
            activeRead.cancel();
            activeRead = null;
        }
        applier = null;
    }

    void save(@NonNull Bundle state) {
        if (!receivedInput) {
            return;
        }
        ArrayList<Intent> saved = new ArrayList<>(pending.size());
        for (Intent intent : pending) {
            saved.add(new Intent(intent));
        }
        state.putParcelableArrayList(STATE_PENDING, saved);
    }

    private static boolean isRouteInput(@NonNull Intent intent) {
        return Intent.ACTION_SEND.equals(intent.getAction()) || Intent.ACTION_VIEW.equals(intent.getAction())
                || intent.getData() != null || intent.hasExtra(Intent.EXTRA_TEXT);
    }
}
