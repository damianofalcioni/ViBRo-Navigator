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
    private static final String STATE_WAS_RESTRICTED = "background_restriction_previous_status";
    private static final String STATE_RESUME_PROMPT_PENDING = "background_restriction_resume_prompt";

    private final MainActivity activity;
    private AlertDialog dialog;
    private Runnable continueStartup;
    private boolean waitingForSettings;
    private boolean wasRestricted;
    private boolean resumePromptPending;

    MainActivityBackgroundRestriction(MainActivity activity) {
        this.activity = activity;
    }

    void start(Bundle state, Consumer<Boolean> onReady) {
        boolean restricted = isRestricted();
        boolean startupPending = state == null || state.getBoolean(STATE_PROMPT_PENDING);
        waitingForSettings = state != null && state.getBoolean(STATE_WAITING_FOR_SETTINGS);
        if (!startupPending) {
            wasRestricted = state.getBoolean(STATE_WAS_RESTRICTED, restricted);
            resumePromptPending = state.getBoolean(STATE_RESUME_PROMPT_PENDING);
            onReady.accept(false);
            return;
        }
        wasRestricted = restricted;
        if (!waitingForSettings && !restricted) {
            onReady.accept(true);
            return;
        }
        continueStartup = () -> onReady.accept(true);
        if (!waitingForSettings) {
            dialog = AndroidBackgroundRestriction.showStartupGuidance(
                    activity, this::openSettingsForResult, this::finishStartup);
        }
    }

    void rememberStatus() {
        wasRestricted = isRestricted();
    }

    void onResume() {
        boolean restricted = isRestricted();
        boolean newlyRestricted = restricted && !wasRestricted;
        wasRestricted = restricted;
        if (!restricted) {
            if (resumePromptPending) {
                resumePromptPending = false;
                dispose();
            }
            return;
        }
        if ((newlyRestricted || resumePromptPending) && (dialog == null || !dialog.isShowing())) {
            showResumeGuidance();
        }
    }

    private boolean isRestricted() {
        return AndroidBackgroundRestriction.inspect(activity) == Status.RESTRICTED;
    }

    private void showResumeGuidance() {
        resumePromptPending = true;
        dialog = AndroidBackgroundRestriction.showStartupGuidance(activity, intent -> {
            resumePromptPending = false;
            AndroidNavigationSettingsLauncher.launch(activity, intent);
        }, () -> resumePromptPending = false);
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
        state.putBoolean(STATE_WAS_RESTRICTED, wasRestricted);
        state.putBoolean(STATE_RESUME_PROMPT_PENDING, resumePromptPending);
    }

    void dispose() {
        if (dialog != null) {
            dialog.dismiss();
        }
    }
}
