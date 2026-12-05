package vibro.navigator.main;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;

import androidx.core.util.Supplier;

import java.util.ArrayList;

import vibro.navigator.R;
import vibro.navigator.android.startup.AndroidFirstRunPermissions;
import vibro.navigator.settings.AppMainUiSettings;

/** Keeps welcome, optional routing installation, and access requests in order. */
final class MainActivityStartupCoordinator {
    private static final int REQUEST_INSTALL = 1104;
    private static final String STATE_INSTALL_DONE = "first_run_install_done";
    private static final String STATE_INSTALL_WAITING = "first_run_install_waiting";
    private static final String STATE_INSTALL_LEFT = "first_run_install_left";

    private final MainActivity activity;
    private final MainActivityProfileCoordinator profiles;
    private final MainActivityBackgroundRestriction backgroundRestriction;
    private final MainActivityIncomingLocationState incomingLocations = new MainActivityIncomingLocationState();
    private final MainActivityIncomingLocationProgress incomingProgress;
    private MainActivityIncomingLocationState.Applier applyIncomingIntent = (intent, complete) -> null;
    private AndroidFirstRunPermissions permissions;
    private MainActivityWelcomeScreen welcome;
    private AlertDialog installDialog;
    private boolean installDone;
    private boolean waitingForInstall;
    private boolean leftForInstall;
    private boolean ready;
    private boolean resumed;
    private Supplier<Boolean> storagePickerPending = () -> false;

    MainActivityStartupCoordinator(MainActivity activity, MainActivityProfileCoordinator profiles) {
        this.activity = activity;
        this.profiles = profiles;
        backgroundRestriction = new MainActivityBackgroundRestriction(activity);
        incomingProgress = new MainActivityIncomingLocationProgress(activity, incomingLocations::skipActiveRead);
        permissions = new AndroidFirstRunPermissions(activity, null, this::complete);
    }

    void start(Bundle state, MainActivityIncomingLocationState.Applier applyIncomingIntent) {
        this.applyIncomingIntent = applyIncomingIntent;
        incomingLocations.restore(state, activity.getIntent());
        permissions = new AndroidFirstRunPermissions(activity, state, this::complete);
        storagePickerPending = permissions.bindBRouterAction(activity.findViewById(R.id.brouterStorageAccessButton),
                profiles::refreshAfterAccessChange, profiles::isCustomPickerRequested, profiles::onBRouterPromptClosed);
        if (state != null) {
            installDone = state.getBoolean(STATE_INSTALL_DONE);
            waitingForInstall = state.getBoolean(STATE_INSTALL_WAITING);
            leftForInstall = state.getBoolean(STATE_INSTALL_LEFT);
        }
        welcome = MainActivityWelcomeScreen.showIfNeeded(activity, state, this::firstRun);
        if (welcome != null) {
            return;
        }
        if (AppMainUiSettings.isFirstRunSetupPending(activity)) {
            firstRun();
            return;
        }
        backgroundRestriction.start(state, this::readyAfterFirstRun);
    }

    private void readyAfterFirstRun(boolean showStartupPrompt) {
        profiles.showStartupPrompt(showStartupPrompt);
        finishStartup();
    }

    boolean isBRouterPickerPending() {
        return storagePickerPending.get();
    }

    private void firstRun() {
        if (waitingForInstall) {
            return;
        }
        if (installDone || profiles.isBRouterInstalled()) {
            afterInstall();
            return;
        }
        installDialog = MainActivityBRouterInstallPrompt.show(activity, REQUEST_INSTALL,
                () -> waitingForInstall = true, this::afterInstall);
    }

    private void afterInstall() {
        waitingForInstall = false;
        leftForInstall = false;
        installDone = true;
        permissions.start();
    }

    private void complete() {
        AppMainUiSettings.completeFirstRunSetup(activity);
        backgroundRestriction.rememberStatus();
        profiles.refreshAfterAccessChange();
        finishStartup();
    }

    private void finishStartup() {
        ready = true;
        incomingLocations.onStartupReady(applyIncomingIntent, incomingProgress::render);
        permissions.setBRouterForegroundChecksEnabled(resumed);
    }

    void handleIncomingIntent(Intent intent) {
        incomingLocations.accept(intent);
    }

    ArrayList<String> skippedSegmentsFolders() {
        return permissions.skippedSegmentsFolders();
    }

    boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (backgroundRestriction.onActivityResult(requestCode)) {
            return true;
        }
        if (requestCode == REQUEST_INSTALL && waitingForInstall) {
            // Stores can return RESULT_CANCELED immediately when opening another task.
            // Continue only after MainActivity has left and resumed in the foreground.
            return true;
        }
        return permissions.onActivityResult(requestCode, resultCode, data);
    }

    boolean onRequestPermissionsResult(int requestCode) {
        return permissions.onRequestPermissionsResult(requestCode);
    }

    void onPause() {
        resumed = false;
        permissions.setResumed(false);
        permissions.setBRouterForegroundChecksEnabled(false);
        if (waitingForInstall) {
            leftForInstall = true;
        }
    }

    void onResume() {
        resumed = true;
        permissions.setResumed(true);
        if (waitingForInstall && leftForInstall) {
            afterInstall();
        } else if (ready) {
            backgroundRestriction.onResume();
            permissions.setBRouterForegroundChecksEnabled(true);
        }
    }

    void saveState(Bundle state) {
        if (welcome != null) {
            welcome.saveState(state);
        }
        state.putBoolean(STATE_INSTALL_DONE, installDone);
        state.putBoolean(STATE_INSTALL_WAITING, waitingForInstall);
        state.putBoolean(STATE_INSTALL_LEFT, leftForInstall);
        backgroundRestriction.saveState(state);
        incomingLocations.save(state);
        permissions.saveState(state);
    }

    void dispose() {
        incomingLocations.dispose();
        if (welcome != null) {
            welcome.dispose();
        }
        if (installDialog != null) {
            installDialog.dismiss();
        }
        backgroundRestriction.dispose();
        permissions.dispose();
    }
}
