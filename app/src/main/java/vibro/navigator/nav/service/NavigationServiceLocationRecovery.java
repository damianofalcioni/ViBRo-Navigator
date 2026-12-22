package vibro.navigator.nav.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.dispatch.TaskScheduler;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.location.NavigationLocationRecoveryAlarm;
import vibro.navigator.nav.location.NavigationLocationStallMonitor;
import vibro.navigator.nav.location.NavigationMotionTrigger;
import vibro.navigator.nav.location.NavigationStationarySleep;
import vibro.navigator.nav.time.ElapsedRealtimeClock;

final class NavigationServiceLocationRecovery {
    interface StationarySleepListener {
        void onSleepEnded(long nowMs);
    }

    static final long ALLOW_RETAINED_INSTRUCTION_FIX = -1L;

    private static final String TAG = "NavLocationRecovery";
    private static final long DEFAULT_UPDATE_INTERVAL_MS = NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS;

    @NonNull
    private final NavigationLocationController locationController;
    @NonNull
    private final NavigationLocationStallMonitor stallMonitor;
    @NonNull
    private final NavigationLocationRecoveryScheduler recoveryScheduler;
    @NonNull
    private final ElapsedRealtimeClock clock;
    private boolean running;
    private boolean waitingForFix;
    private boolean checking;
    @Nullable private NavigationStationarySleep stationarySleep;
    private final NavigationInstructionFreshness instructionFreshness;
    private TaskScheduler scheduler = runnable -> { };
    private StationarySleepListener stationarySleepEnded = nowMs -> { };
    private final Runnable sleepCheck = () -> recoverIfStalled("awake_timer");

    NavigationServiceLocationRecovery(
            @NonNull NavigationLocationController locationController,
            @NonNull NavigationLocationStallMonitor stallMonitor,
            @NonNull NavigationLocationRecoveryAlarm alarm,
            @NonNull ElapsedRealtimeClock clock
    ) {
        this(locationController, stallMonitor, alarm, clock,
                message -> AppLogger.d(TAG, message));
    }

    NavigationServiceLocationRecovery(NavigationLocationController locationController,
            NavigationLocationStallMonitor stallMonitor, NavigationLocationRecoveryAlarm alarm,
            ElapsedRealtimeClock clock, NavigationLocationRecoveryScheduler.Diagnostics diagnostics) {
        this.locationController = locationController;
        this.stallMonitor = stallMonitor;
        recoveryScheduler = new NavigationLocationRecoveryScheduler(alarm, diagnostics);
        this.clock = clock;
        instructionFreshness = new NavigationInstructionFreshness(clock);
        locationController.acquisition().setStateListener(this::scheduleNextCheck);
    }

    void enableStationarySleep(NavigationMotionTrigger trigger, TaskScheduler scheduler,
            StationarySleepListener stationarySleepEnded, @Nullable Runnable onInstructionExpired) {
        stationarySleep = new NavigationStationarySleep(trigger, this::onMotion);
        this.scheduler = scheduler;
        this.stationarySleepEnded = stationarySleepEnded;
        instructionFreshness.enable(scheduler, onInstructionExpired);
    }

    void start(long instructionObservationBoundaryMs) {
        instructionFreshness.requireFreshObservationSince(instructionObservationBoundaryMs);
        running = true;
        expectFixes();
        scheduleNextCheck();
    }

    boolean isWaitingForFix() {
        return running && waitingForFix;
    }

    boolean isInstructionFixUnavailable() {
        return instructionFreshness.isWaitingForFix(expectedIntervalMs());
    }

    void onAcceptedFix(NavigationLocation raw, NavigationLocation filtered, boolean eligible) {
        waitingForFix = false;
        long nowMs = clock.elapsedRealtimeMs();
        stallMonitor.recordAcceptedFix(nowMs);
        instructionFreshness.recordFix(filtered.getElapsedRealtimeOrTimeMs(), nowMs);
        NavigationStationarySleep sleep = stationarySleep;
        if (running && sleep != null && sleep.observe(raw, filtered, eligible, nowMs)) {
            enterStationarySleep(sleep);
        } else {
            scheduleNextCheck();
        }
    }

    private void expectFixes() {
        long nowMs = clock.elapsedRealtimeMs();
        stallMonitor.start(nowMs);
        instructionFreshness.expectFixesFrom(nowMs);
    }

    private void enterStationarySleep(NavigationStationarySleep sleep) {
        checking = true;
        try {
            sleep.beginSleep(clock.elapsedRealtimeMs());
            if (recoveryScheduler.schedule(sleep.deadlineMs())) {
                locationController.suspendForStationarySleep(sleep.deadlineMs());
                scheduler.removeCallbacks(sleepCheck);
                scheduler.postDelayed(sleepCheck, NavigationStationarySleep.CHECK_INTERVAL_MS);
                AppLogger.i(TAG, "Stationary sleep armed; location suspended until motion or fallback check");
            } else {
                AppLogger.w(TAG, "Stationary sleep blocked reason=fallback_alarm_unavailable");
                sleep.reset();
            }
        } finally {
            checking = false;
            scheduleNextCheck();
        }
    }

    private void onMotion() {
        if (!running) {
            return;
        }
        recoveryScheduler.onCheckDispatched("motion_trigger", clock.elapsedRealtimeMs(), clock.uptimeMs());
        wakeForNavigationChange();
        locationController.requestFastLocationUpdates();
        AppLogger.i(TAG, "Motion detected; resuming rapid departure acquisition source=motion_trigger");
    }

    void wakeForNavigationChange() {
        scheduler.removeCallbacks(sleepCheck);
        if (stationarySleep != null) {
            stationarySleep.reset();
        }
        if (running && locationController.isStationarySuspended()) {
            stationarySleepEnded.onSleepEnded(clock.elapsedRealtimeMs());
            expectFixes();
            locationController.resumeAfterStationarySleep();
        }
        scheduleNextCheck();
    }

    boolean recoverIfStalled() {
        boolean wasWaiting = waitingForFix;
        // Evaluate freshness before a provider restart changes the subscription cadence.
        boolean newlyExpired = instructionFreshness.expireIfDue(expectedIntervalMs());
        recoverIfStalled("alarm");
        return waitingForFix != wasWaiting || newlyExpired;
    }

    private void recoverIfStalled(String source) {
        if (!running) {
            return;
        }
        recoveryScheduler.onCheckDispatched(source, clock.elapsedRealtimeMs(), clock.uptimeMs());
        checking = true;
        try {
            if (stationarySleep != null && stationarySleep.isSleeping()) {
                checkStationarySleep(stationarySleep, source);
            } else {
                locationController.acquisition().checkHealth();
                recoverStreamIfStalled(source);
            }
        } finally {
            checking = false;
            scheduleNextCheck();
        }
    }

    private void checkStationarySleep(NavigationStationarySleep sleep, String source) {
        if (clock.elapsedRealtimeMs() < sleep.deadlineMs()) {
            return;
        }
        scheduler.removeCallbacks(sleepCheck);
        sleep.beginCheck();
        stationarySleepEnded.onSleepEnded(clock.elapsedRealtimeMs());
        expectFixes();
        locationController.resumeAfterStationarySleep();
        AppLogger.i(TAG, "Stationary fallback check; verifying fresh fixes before sleeping again source=" + source);
    }

    private void recoverStreamIfStalled(String source) {
        long nowMs = clock.elapsedRealtimeMs();
        long expectedIntervalMs = expectedIntervalMs();
        if (stallMonitor.shouldRecover(nowMs, expectedIntervalMs)) {
            waitingForFix = true;
            AppLogger.w(TAG, "No location callback within requested interval; recovering location provider"
                    + " expectedIntervalMs=" + expectedIntervalMs + " source=" + source);
            locationController.restartActiveLocationUpdates(DEFAULT_UPDATE_INTERVAL_MS);
            stallMonitor.recordRecoveryAttempt(nowMs);
        }
    }

    void stop() {
        suspend();
        waitingForFix = false;
    }

    void suspend() {
        if (running && locationController.isStationarySuspended()) {
            stationarySleepEnded.onSleepEnded(clock.elapsedRealtimeMs());
        }
        running = false;
        scheduler.removeCallbacks(sleepCheck);
        if (stationarySleep != null) {
            stationarySleep.reset();
        }
        recoveryScheduler.cancel();
        stallMonitor.reset();
        instructionFreshness.reset();
    }

    private void scheduleNextCheck() {
        if (!running || checking) {
            return;
        }
        if (stationarySleep != null && stationarySleep.isSleeping()) {
            instructionFreshness.reset();
            recoveryScheduler.schedule(stationarySleep.deadlineMs());
            return;
        }
        long expectedIntervalMs = expectedIntervalMs();
        long stallDeadline = stallMonitor.recoveryDeadlineMs(expectedIntervalMs);
        long acquisitionDeadline = locationController.acquisition().recoveryDeadlineMs();
        // A freshness-only wake-up could consume Android's next allow-while-idle alarm slot.
        recoveryScheduler.scheduleEarliest(stallDeadline, acquisitionDeadline);
        instructionFreshness.scheduleAwakeCheck(expectedIntervalMs);
    }

    private long expectedIntervalMs() {
        return locationController.acquisition().expectedUpdateIntervalMs(
                locationController.getLastRequestedLocationMinTimeMsOrDefault(DEFAULT_UPDATE_INTERVAL_MS));
    }
}
