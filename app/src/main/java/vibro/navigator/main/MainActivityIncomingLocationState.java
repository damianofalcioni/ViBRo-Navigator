package vibro.navigator.main;

import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.os.BundleCompat;
import androidx.core.util.Consumer;

import java.util.ArrayList;

/** Holds incoming locations until the route form is ready, including links still resolving. */
final class MainActivityIncomingLocationState {
    static final String APPLIED = "incomingLocationApplied";
    private static final String STATE_PENDING = "pendingIncomingLocations";

    private final ArrayList<Intent> pending = new ArrayList<>();
    @Nullable
    private Consumer<Intent> apply;
    private boolean receivedLocation;

    void restore(@Nullable Bundle state, @Nullable Intent launchIntent) {
        ArrayList<Intent> saved = state == null ? null
                : BundleCompat.getParcelableArrayList(state, STATE_PENDING, Intent.class);
        if (saved != null) {
            // An empty saved list means the launch intent has already been considered.
            receivedLocation = true;
            pending.addAll(saved);
        } else if (state != null && state.getBoolean(APPLIED)) {
            receivedLocation = true;
        } else {
            accept(launchIntent);
        }
    }

    void accept(@Nullable Intent intent) {
        if (intent == null) {
            return;
        }
        if (isLocationAction(intent) && !MainActivityGpxImportController.isGpxImportIntent(intent)) {
            receivedLocation = true;
            discardApplied();
            pending.add(intent);
        }
        if (apply != null) {
            apply.accept(intent);
        }
    }

    void onStartupReady(@Nullable Intent currentIntent, @NonNull Consumer<Intent> apply) {
        if (this.apply != null) {
            return;
        }
        this.apply = apply;
        for (Intent intent : pending) {
            apply.accept(intent);
        }
        // GPX replaces the form and applies only if it is still the current intent.
        if (currentIntent != null && MainActivityGpxImportController.isGpxImportIntent(currentIntent)) {
            apply.accept(currentIntent);
        }
    }

    void save(@NonNull Bundle state) {
        if (!receivedLocation) {
            return;
        }
        discardApplied();
        ArrayList<Intent> saved = new ArrayList<>(pending.size());
        for (Intent intent : pending) {
            saved.add(new Intent(intent));
        }
        state.putParcelableArrayList(STATE_PENDING, saved);
    }

    private void discardApplied() {
        for (int index = pending.size() - 1; index >= 0; index--) {
            if (pending.get(index).getBooleanExtra(APPLIED, false)) {
                pending.remove(index);
            }
        }
    }

    private static boolean isLocationAction(@NonNull Intent intent) {
        return Intent.ACTION_SEND.equals(intent.getAction()) || Intent.ACTION_VIEW.equals(intent.getAction());
    }
}
