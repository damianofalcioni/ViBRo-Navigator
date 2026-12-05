package vibro.navigator.main;

import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.os.BundleCompat;

import java.util.ArrayDeque;
import java.util.ArrayList;

/** Applies route inputs in arrival order once the form is ready. */
final class MainActivityIncomingLocationState {
    interface Applier {
        /** Returns true if onAsyncComplete will be called later on the main thread. */
        boolean apply(@NonNull Intent intent, @NonNull Runnable onAsyncComplete);
    }

    static final String APPLIED = "incomingLocationApplied";
    private static final String STATE_PENDING = "pendingIncomingLocations";

    private final ArrayDeque<Intent> pending = new ArrayDeque<>();
    @Nullable
    private Applier applier;
    private boolean receivedInput;
    private boolean waitingForResult;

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
        pending.addLast(intent);
        drain();
    }

    void onStartupReady(@NonNull Applier applier) {
        this.applier = applier;
        drain();
    }

    private void drain() {
        while (applier != null && !waitingForResult && !pending.isEmpty()) {
            waitingForResult = applier.apply(pending.getFirst(), this::completeAsync);
            if (!waitingForResult) {
                pending.removeFirst();
            }
        }
    }

    private void completeAsync() {
        pending.removeFirst();
        waitingForResult = false;
        drain();
    }

    void dispose() {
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
