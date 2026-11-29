package vibro.navigator.nav.service;

import android.content.Context;
import android.widget.Toast;

import vibro.navigator.R;
import vibro.navigator.android.location.AndroidLocationModeMonitor;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.format.AndroidNavigationTextResources;
import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.model.NavState;
import vibro.navigator.nav.presentation.NavStateResourceComposer;
import vibro.navigator.nav.session.NavigationSession;
import vibro.navigator.nav.session.NavigationSessionContextResources;

final class NavigationServicePause {
    private static final String TAG = "NavigationService";

    private final Context context;
    private final AndroidNavigationTextResources textResources;
    private final NavigationSession session;
    private final NavigationServiceRuntime.Provider runtimeProvider;
    private final NavigationServiceUiVisibility uiVisibility;
    private final Runnable updateNotification;
    private final Runnable emitState;
    private final AndroidLocationModeMonitor locationMode;
    private final NavigationServiceLocationPause locationPause = new NavigationServiceLocationPause(this::onLocationAction);
    private boolean simulated;

    NavigationServicePause(Context context, NavigationSession session,
            NavigationServiceRuntime.Provider runtimeProvider,
            NavigationServiceUiVisibility uiVisibility, Runnable updateNotification, Runnable emitState) {
        this.context = context;
        textResources = new AndroidNavigationTextResources(context);
        this.session = session;
        this.runtimeProvider = runtimeProvider;
        this.uiVisibility = uiVisibility;
        this.updateNotification = updateNotification;
        this.emitState = emitState;
        locationMode = new AndroidLocationModeMonitor(context, this::syncLocationMode);
    }

    NavigationServiceLocationPause locationPause() {
        return locationPause;
    }

    void startMonitoring() {
        locationMode.start();
    }

    void stopMonitoring() {
        locationMode.stop();
    }

    void reset() {
        locationPause.reset();
        simulated = false;
    }

    void onSessionStarted(boolean simulated) {
        this.simulated = simulated;
        syncLocationMode();
    }

    void pauseManually() {
        if (session.pause()) {
            suspendGuidance();
        }
    }

    boolean resumeManually() {
        syncLocationMode();
        if (!locationPause.isEnabled()) {
            return false;
        }
        if (locationPause.isAcquiring() || !session.resume()) {
            return true;
        }
        var runtime = runtimeProvider.runtime();
        runtime.requestLocationUpdates(runtime.lastRequestedLocationMinTimeMsOrDefault(
                NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS));
        runtime.locationRecovery.start();
        runtime.requestCurrentLocationSeeds();
        restoreGuidance();
        emitState.run();
        AppLogger.i(TAG, "Navigation resumed");
        return true;
    }

    NavState applyLocationStatus(NavState state, boolean streamStalled) {
        return NavigationSessionContextResources.isDestinationReached(session) ? state
                : NavStateResourceComposer.withLocationStatus(textResources, state,
                        locationPause.availability(streamStalled));
    }

    private void syncLocationMode() {
        if (session.isStarted() && !simulated && !NavigationSessionContextResources.isDestinationReached(session)) {
            locationPause.onModeChanged(locationMode.isEnabled(), session.isPaused(),
                    runtimeProvider.runtime().elapsedRealtimeMs());
        }
    }

    private void onLocationAction(NavigationServiceLocationPause.Action action) {
        switch (action) {
            case SUSPEND -> pauseForLocation();
            case ACQUIRE -> acquireLocation();
            case RESUME -> {
                session.resume();
                restoreGuidance();
                AppLogger.i(TAG, "Navigation resumed after a new fix");
            }
            case REFRESH -> emitState.run();
        }
    }

    private void pauseForLocation() {
        boolean wasRunning = session.pause();
        suspendGuidance();
        if (wasRunning) {
            Toast.makeText(context, R.string.nav_turn_on_location_to_resume, Toast.LENGTH_SHORT).show();
        }
    }

    private void acquireLocation() {
        NavigationSessionContextResources.prepareProviderRecovery(session);
        var runtime = runtimeProvider.runtime();
        runtime.requestLocationUpdates(NavigationLocationController.STARTUP_UPDATE_INTERVAL_MS);
        runtime.locationRecovery.start();
        emitState.run();
    }

    private void suspendGuidance() {
        var runtime = runtimeProvider.runtime();
        runtime.locationRecovery.suspend();
        runtime.stopTrackingAndOrientation();
        runtime.stopManeuverSpeech();
        updateNotification.run();
        emitState.run();
        AppLogger.i(TAG, "Navigation paused");
    }

    private void restoreGuidance() {
        var runtime = runtimeProvider.runtime();
        runtime.setGnssStatusTrackingAllowed(uiVisibility.canDispatchStateToUi());
        runtime.startOrientation();
        updateNotification.run();
    }
}
