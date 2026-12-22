package vibro.navigator.nav.service;

import vibro.navigator.android.dispatch.AndroidTaskScheduler;
import vibro.navigator.android.time.AndroidElapsedRealtimeClock;

import vibro.navigator.nav.time.NavigationDisplayTime;
import vibro.navigator.nav.session.NavigationSessionContextResources;

import vibro.navigator.android.intent.AndroidNavigationRequestIntentContract;
import vibro.navigator.dispatch.TaskScheduler;
import vibro.navigator.nav.format.AndroidNavigationTextResources;
import vibro.navigator.nav.foreground.NavigationForegroundCoordinator;
import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.session.NavigationSession;
import vibro.navigator.nav.session.NavigationSessionResourceAdapter;
import vibro.navigator.nav.policy.NavigationLifecyclePolicy;
import vibro.navigator.nav.model.NavState;
import android.content.Intent;
import android.os.IBinder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.logging.AppExitDiagnostics;
import vibro.navigator.android.language.AndroidLocalizedService;

// Android service shell: explicit collaborators keep lifecycle ownership visible and behavior isolated in helpers.
public class NavigationService extends AndroidLocalizedService {

    private static final String TAG = "NavigationService";
    private static final long FOREGROUND_NOTIFICATION_CHECK_INTERVAL_MS = 5_000L;
    private static final long DEFAULT_LOCATION_UPDATE_INTERVAL_MS =
            NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS;
    private static final long STARTUP_LOCATION_UPDATE_INTERVAL_MS =
            NavigationLocationController.STARTUP_UPDATE_INTERVAL_MS;

    public interface Listener {
        void onState(@NonNull NavState state);

        default void onNavigationStopped() {
        }
    }

    public static final String ACTION_START = "vibro.navigator.action.START";
    public static final String ACTION_STOP = "vibro.navigator.action.STOP";
    public static final String ACTION_RECOVER_LOCATION = "vibro.navigator.action.RECOVER_LOCATION";

    public static final int NOTIFICATION_ID_ONGOING = 1;
    public static final int NOTIFICATION_ID_TURN = 2;
    public static final String CHANNEL_ID_NAV = "navigator.navigation";
    public static final String CHANNEL_ID_ALERT = "navigator.alerts.v2";
    public static final String CHANNEL_ID_TURN_LEFT = "navigator.turn.left.v3";
    public static final String CHANNEL_ID_TURN_RIGHT = "navigator.turn.right.v3";

    private final NavigationSession navigationSession = new NavigationSession();
    private final NavigationStateBroadcaster stateBroadcaster = new NavigationStateBroadcaster();
    private final TaskScheduler uiScheduler = AndroidTaskScheduler.main();
    private final NavigationServiceTurnEvents turnEvents = new NavigationServiceTurnEvents(navigationSession);
    private final NavigationServiceUiVisibility uiVisibility =
            new NavigationServiceUiVisibility(
                    navigationSession,
                    stateBroadcaster,
                    this::emitState,
                    this::emitCompassState,
                    this::clearCompassStreetViewport,
                    this::setGnssStatusDisplayActive
            );
    private final NavigationServiceRouteRecalculator routeRecalculator =
            new NavigationServiceRouteRecalculator(
                    navigationSession,
                    this::runtime,
                    this::emitState
            );
    @Nullable
    private NavigationServiceRuntime runtime;
    private final NavigationServicePause pause = new NavigationServicePause(
            this, navigationSession, this::runtime, uiVisibility, this::promoteToForeground, this::emitState);
    private final NavigationServiceLocationHandler locationHandler = new NavigationServiceLocationHandler(
            this,
            navigationSession,
            turnEvents,
            routeRecalculator.locationActions(),
            this::hasRunningNavigationSession,
            (raw, filtered, sleepEligible) -> {
                if (runtime != null) {
                    runtime.onAcceptedLocation(raw, filtered, sleepEligible);
                }
            },
            this::emitState,
            AndroidElapsedRealtimeClock.INSTANCE,
            pause.locationPause()
    );
    private final NavigationForegroundCoordinator foregroundCoordinator =
            new NavigationForegroundCoordinator(
                    uiScheduler,
                    new NavigationLifecyclePolicy(),
                    FOREGROUND_NOTIFICATION_CHECK_INTERVAL_MS,
                    new NavigationServiceForegroundHost(
                            () -> runtime().foregroundController(),
                            this::promoteToForeground,
                            this::stopNavigation,
                            this::stopSelf
                    )
            );
    private final NavigationServiceBinder binder = new NavigationServiceBinder(new NavigationServiceBinderHost(
            this,
            stateBroadcaster,
            foregroundCoordinator,
            navigationSession,
            uiVisibility,
            this::emitState,
            compassState -> {
                if (runtime != null) {
                    runtime.onCompassStreetViewport(compassState);
                }
            },
            this::refreshLocationUpdateSettings,
            notice -> routeRecalculator.request(true, null, notice),
            () -> {
                stopNavigation();
                stopSelf();
            },
            pause::pauseManually,
            pause::resumeManually
    ), locationHandler.simulation(), this::startNavigation);
    private final NavigationServiceCommandHandler commandHandler = new NavigationServiceCommandHandler(
            this::readNavRequest,
            this::startNavigation,
            this::stopNavigation,
            this::stopSelf,
            this::promoteToForeground
    );

    @Override
    public void onCreate() {
        super.onCreate();
        runtime = NavigationServiceRuntimeFactory.create(
                this,
                uiScheduler,
                navigationSession,
                turnEvents,
                locationHandler,
                uiVisibility,
                this::emitState,
                routeRecalculator
        );
        setGnssStatusDisplayActive(uiVisibility.canDispatchStateToUi());
        pause.startMonitoring();
        AppLogger.i(TAG, "Service created");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_RECOVER_LOCATION.equals(intent.getAction())) {
            return recoverStalledLocation();
        }
        return commandHandler.handle(intent, flags, startId);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        AppLogger.i(TAG, "Client bound to service");
        return binder;
    }

    private void promoteToForeground() {
        var runtime = runtime();
        runtime.foregroundController().promoteToForeground(
                navigationSession.currentNavigationRequest(),
                navigationSession.isPaused(),
                ongoingInstruction(runtime)
        );
        foregroundCoordinator.startMonitoring();
    }

    @NonNull
    private String ongoingInstruction(@NonNull NavigationServiceRuntime runtime) {
        return NavigationSessionContextResources.buildOngoingInstruction(
                navigationSession, this, runtime.elapsedRealtimeMs(), runtime.locationRecovery.isWaitingForFix());
    }

    private void readNavRequest(@NonNull Intent intent) {
        runtime().stopManeuverSpeech();
        navigationSession.loadRequest(AndroidNavigationRequestIntentContract.fromIntent(intent));
    }

    private void startNavigation() {
        pause.reset();
        locationHandler.simulation().prepare();
        runtime().resetTrackingState();
        runtime().resetStreetOverlay();

        long nowElapsedMs = runtime().elapsedRealtimeMs();
        if (!NavigationSessionResourceAdapter.start(
                navigationSession,
                new AndroidNavigationTextResources(this),
                nowElapsedMs,
                uiVisibility.isScreenInteractive(),
                runtime().batterySnapshotReader.read()
        )) {
            emitState();
            return;
        }

        locationHandler.simulation().onNavigationStarted();
        AppExitDiagnostics.navigationStarted(this);
        pause.onSessionStarted(locationHandler.simulation().ignorePhysicalProviders());
        if (navigationSession.isPaused()) {
            return;
        }

        setGnssStatusDisplayActive(uiVisibility.canDispatchStateToUi());
        runtime().requestLocationUpdates(STARTUP_LOCATION_UPDATE_INTERVAL_MS);
        runtime().locationRecovery.start();
        runtime().requestCurrentLocationSeeds();
        runtime().startOrientation();
        emitState();
        AppLogger.i(TAG, "Navigation started " + navigationSession.currentNavigationRequest().describe()
                + " blockedReset=true");
        locationHandler.seedStartupLocation(nowElapsedMs);
    }

    private boolean hasRunningNavigationSession() {
        return navigationSession.isStarted() && !navigationSession.isPaused();
    }

    private void stopNavigation() {
        AppExitDiagnostics.navigationStoppedAsync(this, navigationSession.isStarted());
        AppLogger.i(TAG, "Stopping navigation listeners=" + stateBroadcaster.size()
                + " routeLoaded=" + navigationSession.hasActiveRoute());
        pause.reset();
        commandHandler.clearInitialRoute();
        locationHandler.simulation().stop();
        navigationSession.stop();
        runtime().resetStreetOverlay();
        foregroundCoordinator.stopMonitoring();
        runtime().locationRecovery.stop();
        runtime().stopTrackingAndOrientation();
        runtime().stopManeuverSpeech();
        stateBroadcaster.dispatchStopped();
        stateBroadcaster.clear();
        uiVisibility.onStateListenersChanged();
        runtime().stopForegroundService();
    }

    private int recoverStalledLocation() {
        AppLogger.i(TAG, "onStartCommand action=" + ACTION_RECOVER_LOCATION);
        if (!navigationSession.isStarted()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (runtime().locationRecovery.recoverIfStalled()) {
            emitState();
        }
        return START_STICKY;
    }

    private void setGnssStatusDisplayActive(boolean active) {
        if (runtime != null) {
            runtime.setGnssStatusTrackingAllowed(active);
        }
    }

    private void refreshLocationUpdateSettings() {
        if (runtime != null && navigationSession.isStarted() && !navigationSession.isPaused()) {
            runtime.requestLocationUpdates(DEFAULT_LOCATION_UPDATE_INTERVAL_MS);
        }
    }

    private void clearCompassStreetViewport() {
        if (runtime != null) {
            runtime.onCompassStreetViewport(null);
        }
    }

    private void emitState() {
        commandHandler.reportInitialRoute(navigationSession, uiScheduler);
        if (runtime != null) {
            runtime.locationRecovery.onUpdateIntervalChanged();
            NavigationSessionResourceAdapter.recordBatterySnapshot(
                    navigationSession,
                    runtime.batterySnapshotReader.read()
            );
            if (hasRunningNavigationSession()) {
                runtime.foregroundController().updateOngoingInstruction(
                        navigationSession.currentNavigationRequest(), ongoingInstruction(runtime));
            }
        }
        if (!uiVisibility.canDispatchNavigationState()) {
            return;
        }
        var orientationCue = runtime().activeOrientationCue();
        NavState s = NavigationSessionContextResources.buildState(
                navigationSession,
                this,
                runtime().nextEvaluationDeadlineElapsedMs(),
                new NavigationDisplayTime(System.currentTimeMillis(), runtime().elapsedRealtimeMs()),
                runtime().fixedSatelliteCount(),
                runtime().displayHeadingDegrees(),
                runtime().displayHeadingAccuracyDegrees(),
                orientationCue
        );
        s = pause.applyLocationStatus(s, runtime().locationRecovery.isWaitingForFix());
        s = runtime().attachStreetOverlay(s);
        stateBroadcaster.dispatchStructural(s, orientationCue);
    }

    private void emitCompassState() {
        stateBroadcaster.dispatchHeadingOrRefreshStructural(
                navigationSession,
                runtime,
                uiVisibility.canDispatchStateToUi(),
                this::emitState
        );
    }

    @Override
    public void onDestroy() {
        pause.stopMonitoring();
        AppLogger.i(TAG, "Service destroyed");
        stopNavigation();
        if (runtime != null) {
            runtime.stopScreenInteractivityMonitor();
            runtime.shutdown();
            runtime = null;
        }
        super.onDestroy();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (foregroundCoordinator.shouldStopOnTaskRemoved()) {
            AppLogger.i(TAG, "Task removed, stopping navigation service");
            stopNavigation();
            stopSelf();
        }
        super.onTaskRemoved(rootIntent);
    }

    @NonNull
    private NavigationServiceRuntime runtime() {
        if (runtime == null) {
            throw new IllegalStateException("Navigation service runtime is not initialized");
        }
        return runtime;
    }

}
