package vibro.navigator.main;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;

import androidx.core.util.Consumer;

import vibro.navigator.android.startup.AndroidBackgroundRestriction;
import vibro.navigator.android.startup.AndroidBackgroundRestriction.Status;
import vibro.navigator.android.startup.AndroidNavigationSettingsLauncher;
import vibro.navigator.logging.AppLogger;

/** Checks new launches and notices restrictions that changed while the main screen was away. */
final class MainActivityBackgroundRestriction {
    private static final int REQUEST_SETTINGS = 1105;
    private static final String STATE_PROMPT_PENDING = "startup_background_restriction_prompt";
    private static final String STATE_WAITING_FOR_SETTINGS = "startup_background_restriction_settings";

    private final MainActivity activity;
    private Status lastStatus;
    private AlertDialog dialog;
    private Runnable continueStartup;
    private boolean waitingForSettings;

    MainActivityBackgroundRestriction(MainActivity activity) {
        this.activity = activity;
    }

    void start(Bundle state, Consumer<Boolean> onReady) {
        rememberStatus();
        boolean startupPending = state == null || state.getBoolean(STATE_PROMPT_PENDING);
        waitingForSettings = state != null && state.getBoolean(STATE_WAITING_FOR_SETTINGS);
        if (!startupPending || (!waitingForSettings && lastStatus != Status.RESTRICTED)) {
            onReady.accept(startupPending);
            return;
        }
        continueStartup = () -> onReady.accept(true);
        if (!waitingForSettings) {
            dialog = AndroidBackgroundRestriction.showStartupGuidance(
                    activity, this::openSettingsForResult, this::finishStartup);
        }
    }

    void rememberStatus() {
        lastStatus = AndroidBackgroundRestriction.inspect(activity);
    }

    void onResume() {
        Status previous = lastStatus;
        rememberStatus();
        if (lastStatus == Status.RESTRICTED && previous != Status.RESTRICTED && (dialog == null || !dialog.isShowing())) {
            dialog = AndroidBackgroundRestriction.showStartupGuidance(
                    activity, intent -> AndroidNavigationSettingsLauncher.launch(activity, intent), () -> { });
        }
    }

    private void openSettingsForResult(Intent intent) {
        try {
            waitingForSettings = true;
            activity.startActivityForResult(intent, REQUEST_SETTINGS);
        } catch (ActivityNotFoundException | SecurityException error) {
            AppLogger.w("MainStartup", "Unable to open background restriction settings", error);
            finishStartup();
        }
    }

    boolean onActivityResult(int requestCode) {
        if (requestCode != REQUEST_SETTINGS || !waitingForSettings) {
            return false;
        }
        finishStartup();
        return true;
    }

    private void finishStartup() {
        waitingForSettings = false;
        Runnable continuation = continueStartup;
        continueStartup = null;
        if (continuation != null) {
            continuation.run();
        }
    }

    void saveState(Bundle state) {
        state.putBoolean(STATE_PROMPT_PENDING, continueStartup != null);
        state.putBoolean(STATE_WAITING_FOR_SETTINGS, waitingForSettings);
    }

    void dispose() {
        if (dialog != null) {
            dialog.dismiss();
        }
    }
}
