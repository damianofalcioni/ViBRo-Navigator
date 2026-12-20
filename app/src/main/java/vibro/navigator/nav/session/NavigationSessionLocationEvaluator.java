package vibro.navigator.nav.session;

import android.content.Context;
import vibro.navigator.nav.location.NavigationLocation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;

import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.format.AndroidNavigationTextResources;
import vibro.navigator.nav.format.NavigationTextResources;
import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.location.NavigationLocationUpdateResult;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.model.NavigationRequest;
import vibro.navigator.nav.routing.NavigationRouteRequestManager;

import static vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification.NONE;

final class NavigationSessionLocationEvaluator {
    private static final String TAG = "NavigationSession";
    private static final long NO_SUGGESTED_INTERVAL = -1L;

    @NonNull
    private final NavigationSessionLocationState locationState;
    @NonNull
    private final NavigationSessionRouteState routeState;
    @NonNull
    private final StraightLineNavigationState straightLineState;
    @NonNull
    private final NavigationWarmupController warmupController;
    @NonNull
    private final NavigationRouteRequestManager routeRequestManager;
    @NonNull
    private final NavigationTripStatsTracker tripStatsTracker;
    @NonNull
    private final NavigationAcceptedFixHistory acceptedFixHistory;
    private int acquiredFixCount;
    private final NavigationDepartureMonitor departureMonitor = new NavigationDepartureMonitor();
    private long stationarySleepEndedAtMs = -1L;

    NavigationSessionLocationEvaluator(
            @NonNull NavigationSessionLocationState locationState,
            @NonNull NavigationSessionRouteState routeState,
            @NonNull StraightLineNavigationState straightLineState,
            @NonNull NavigationWarmupController warmupController,
            @NonNull NavigationRouteRequestManager routeRequestManager,
            @NonNull NavigationTripStatsTracker tripStatsTracker,
            @NonNull NavigationAcceptedFixHistory acceptedFixHistory
    ) {
        this.locationState = locationState;
        this.routeState = routeState;
        this.straightLineState = straightLineState;
        this.warmupController = warmupController;
        this.routeRequestManager = routeRequestManager;
        this.tripStatsTracker = tripStatsTracker;
        this.acceptedFixHistory = acceptedFixHistory;
    }

    void reset() {
        acquiredFixCount = 0;
        departureMonitor.reset();
        stationarySleepEndedAtMs = -1L;
    }

    void resumeAfterStationarySleep(long nowMs) {
        resetDepartureMonitoring();
        stationarySleepEndedAtMs = nowMs;
        tripStatsTracker.recordStationarySleepEnd(nowMs);
    }

    void resetDepartureMonitoring() {
        departureMonitor.reset();
    }

    int acquiredFixCount() {
        return acquiredFixCount;
    }

    @NonNull
    NavigationLocationUpdateResult onRawLocationChanged(
            @NonNull Context context,
            @NonNull NavigationRequest currentRequest,
            @NonNull NavigationLocation rawLocation,
            long nowMs
    ) {
        return onRawLocationChanged(
                new AndroidNavigationTextResources(context),
                currentRequest,
                rawLocation,
                nowMs
        );
    }

    @NonNull
    NavigationLocationUpdateResult onRawLocationChanged(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRequest currentRequest,
            @NonNull NavigationLocation rawLocation,
            long nowMs
    ) {
        return onRawLocationChanged(
                textResources,
                currentRequest,
                rawLocation,
                nowMs,
                NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS
        );
    }

    @NonNull
    NavigationLocationUpdateResult onRawLocationChanged(
            @NonNull NavigationTextResources textResources,
            @NonNull NavigationRequest currentRequest,
            @NonNull NavigationLocation rawLocation,
            long nowMs,
            long expectedUpdateIntervalMs
    ) {
        NavigationSessionLocationState.Update update = locationState.onRawLocationChanged(
                rawLocation,
                nowMs,
                shouldAllowStartupFilterReset(currentRequest),
                expectedUpdateIntervalMs
        );
        return onLocationUpdate(textResources, currentRequest, update, nowMs, expectedUpdateIntervalMs);
    }

    @NonNull
    NavigationLocationUpdateResult onStartupLocationSeed(NavigationTextResources textResources,
            NavigationRequest currentRequest, NavigationLocation seed, long nowMs, long expectedUpdateIntervalMs) {
        return onLocationUpdate(textResources, currentRequest,
                locationState.onStartupLocationSeed(seed, nowMs, expectedUpdateIntervalMs), nowMs, expectedUpdateIntervalMs);
    }

    @NonNull
    NavigationLocationUpdateResult onRecoveryLocation(NavigationTextResources textResources,
            NavigationRequest request, NavigationLocation location, long nowMs, long expectedUpdateIntervalMs,
            Runnable onAccepted) {
        var update = locationState.onRawLocationChanged(location, nowMs, false, expectedUpdateIntervalMs);
        if (update.isDropped()) {
            return NavigationLocationUpdateResult.dropped();
        }
        onAccepted.run();
        return onLocationUpdate(textResources, request, update, nowMs, expectedUpdateIntervalMs);
    }

    @NonNull
    private NavigationLocationUpdateResult onLocationUpdate(NavigationTextResources textResources,
            NavigationRequest currentRequest, NavigationSessionLocationState.Update update,
            long nowMs, long expectedUpdateIntervalMs) {
        if (update.isDropped()) {
            return NavigationLocationUpdateResult.dropped(update.isAcceptedDuplicate());
        }
        acquiredFixCount++;

        NavigationLocation filtered = update.getFilteredLocation();
        acceptedFixHistory.record(filtered);
        routeRequestManager.clearRouteFailure();
        if (!currentRequest.isComplete()) {
            recordTripLocation(update, nowMs, expectedUpdateIntervalMs, null);
            routeRequestManager.markInvalidRequest(textResources);
            AppLogger.e(TAG, "Skipping route evaluation because the request is incomplete "
                    + currentRequest.describe(), null);
            return NavigationLocationUpdateResult.accepted(
                    filtered,
                    true,
                    null,
                    Collections.emptyList(),
                    NO_SUGGESTED_INTERVAL
            );
        }

        if (currentRequest.isStraightLine()) {
            recordTripLocation(update, nowMs, expectedUpdateIntervalMs, null);
            long fastChecksUntilMs = warmupController.fastChecksUntilMsForEvaluation(nowMs, expectedUpdateIntervalMs);
            NavigationRouteEvaluation evaluation = straightLineState.evaluateLocation(
                    currentRequest,
                    filtered,
                    locationState.speedMps(filtered),
                    locationState.isLikelyStationary(nowMs),
                    locationState.accuracyMeters(filtered),
                    locationState.trustedActualBearingDegreesForReroute(filtered),
                    nowMs,
                    fastChecksUntilMs
            );
            warmupController.recordEvaluation(
                    evaluation.isStableOnRouteSample(),
                    locationState.accuracyMeters(filtered),
                    nowMs
            );
            return NavigationLocationUpdateResult.accepted(
                    filtered,
                    evaluation.shouldRecalculateRoute(),
                    false,
                    false,
                    evaluation.rerouteNotice,
                    evaluation.recalculationReason,
                    evaluation.getWrongDirectionNotice(),
                    evaluation.turnEvents,
                    departureInterval(evaluation, nowMs, true)
            );
        }

        long fastChecksUntilMs = warmupController.fastChecksUntilMsForEvaluation(nowMs, expectedUpdateIntervalMs);
        var motion = locationState.motionState(nowMs);
        boolean scheduledTripGap = !update.startsNewSegment() && stationarySleepEndedAtMs < 0
                && tripStatsTracker.hasScheduledGap(filtered, nowMs, expectedUpdateIntervalMs, motion);
        NavigationRouteEvaluation evaluation = routeState.evaluateLocation(
                filtered,
                locationState.speedMps(filtered),
                motion == NavigationMotionState.STATIONARY,
                motion.isMoving(),
                locationState.accuracyMeters(filtered),
                locationState.trustedActualBearingDegreesForReroute(filtered),
                nowMs,
                fastChecksUntilMs,
                update.shouldVerifyRoutePosition(),
                update.shouldUseRecoveryTurnTiming(),
                scheduledTripGap,
                update.freshSelectedLocation(nowMs)
        );
        recordTripLocation(update, nowMs, expectedUpdateIntervalMs, evaluation);
        routeState.recordRecalculationFixPath(
                filtered,
                evaluation,
                routeRequestManager.isRouteCalculationInProgress()
        );
        warmupController.recordEvaluation(evaluation.isStableOnRouteSample(), locationState.accuracyMeters(filtered), nowMs);
        boolean shouldRecalculateRoute = evaluation.shouldRecalculateRoute();
        boolean shouldSpeculativelyRecalculateRoute = evaluation.shouldSpeculativelyRecalculateRoute();
        boolean shouldCancelSpeculativeRouteRecalculation = evaluation.shouldCancelSpeculativeRouteRecalculation();
        if (currentRequest.isRoundTrip() && evaluation.rerouteNotice != null) {
            shouldRecalculateRoute = false;
            shouldSpeculativelyRecalculateRoute = false;
            shouldCancelSpeculativeRouteRecalculation = true;
            evaluation = evaluation.asNotificationOnly();
        } else if (currentRequest.isRoundTrip()) {
            shouldSpeculativelyRecalculateRoute = false;
        }
        return NavigationLocationUpdateResult.accepted(
                filtered,
                shouldRecalculateRoute,
                shouldSpeculativelyRecalculateRoute,
                shouldCancelSpeculativeRouteRecalculation,
                evaluation.rerouteNotice,
                evaluation.recalculationReason,
                null,
                evaluation.turnEvents,
                departureInterval(evaluation, nowMs, false)
        );
    }

    private void recordTripLocation(NavigationSessionLocationState.Update update, long nowMs,
            long expectedUpdateIntervalMs, @Nullable NavigationRouteEvaluation evaluation) {
        NavigationLocation filtered = update.getFilteredLocation();
        tripStatsTracker.recordAcceptedLocation(
                filtered,
                nowMs,
                locationState.displaySpeedMps(filtered),
                locationState.isLikelyStationary(nowMs),
                update.startsNewSegment(),
                stationarySleepEndedAtMs,
                locationState.isMotionKnown(nowMs),
                expectedUpdateIntervalMs,
                evaluation != null ? evaluation.tripPositionVerification() : NONE,
                update.corroboratedPositionSpeedMps()
        );
        stationarySleepEndedAtMs = -1L;
    }

    private boolean shouldAllowStartupFilterReset(@NonNull NavigationRequest currentRequest) {
        return !currentRequest.isStraightLine() && !routeState.hasActiveRoute();
    }

    private long departureInterval(NavigationRouteEvaluation evaluation, long nowMs, boolean straightLine) {
        boolean forward = evaluation.isStableOnRouteSample()
                && (straightLine || evaluation.hasForwardProgress());
        return departureMonitor.interval(evaluation.getSuggestedUpdateIntervalMs(),
                !locationState.isMotionKnown(nowMs) || locationState.needsDepartureChecks(), forward, nowMs);
    }
}
