package vibro.navigator.nav.session;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;

import vibro.navigator.nav.guidance.NavigationRouteDeviationHandler;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.guidance.NavigationTurnState;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.startup.NavigationStartupLocationSelector;
import vibro.navigator.nav.route.NavigationRouteGeometryState;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.route.RouteStartApproach;
import vibro.navigator.nav.routing.NavigationRouteRecalculationReason;
import vibro.navigator.logging.AppLogger;

final class NavigationRouteEvaluator {
    private static final String TAG = "NavSessionRoute";
    private static final long NO_SUGGESTED_INTERVAL = -1L;
    private static final long STARTUP_LOCATION_WAIT_INTERVAL_MS =
            NavigationLocationController.STARTUP_UPDATE_INTERVAL_MS;
    private static final long REACQUISITION_FOLLOW_UP_INTERVAL_MS = 3_000L;

    @NonNull
    private final NavigationRouteGeometryState geometryState;
    @NonNull
    private final NavigationTurnState turnState;
    @NonNull
    private final NavigationRouteProgressTracker progressTracker;
    @NonNull
    private final NavigationRouteDeviationHandler deviationHandler;
    @NonNull
    private final NavigationSessionRouteDisplayState displayState;
    @NonNull
    private final NavigationArrivalDetector arrivalDetector;
    @NonNull
    private final NavigationIntermediateArrivalTracker intermediateArrivalTracker;
    @NonNull
    private final NavigationRouteDirectGuidanceEvaluator directGuidanceEvaluator;
    @NonNull
    private final NavigationRouteHistory routeHistory;

    NavigationRouteEvaluator(
            @NonNull NavigationRouteGeometryState geometryState,
            @NonNull NavigationTurnState turnState,
            @NonNull NavigationRouteProgressTracker progressTracker,
            @NonNull NavigationRouteDeviationHandler deviationHandler,
            @NonNull NavigationSessionRouteDisplayState displayState,
            @NonNull NavigationArrivalDetector arrivalDetector,
            @NonNull NavigationIntermediateArrivalTracker intermediateArrivalTracker,
            @NonNull NavigationRouteDirectGuidanceEvaluator directGuidanceEvaluator,
            @NonNull NavigationRouteHistory routeHistory
    ) {
        this.geometryState = geometryState;
        this.turnState = turnState;
        this.progressTracker = progressTracker;
        this.deviationHandler = deviationHandler;
        this.displayState = displayState;
        this.arrivalDetector = arrivalDetector;
        this.intermediateArrivalTracker = intermediateArrivalTracker;
        this.directGuidanceEvaluator = directGuidanceEvaluator;
        this.routeHistory = routeHistory;
    }

    @NonNull
    NavigationRouteEvaluation evaluateLocation(
            @NonNull NavigationLocation filtered,
            float speedMps,
            boolean likelyStationary,
            boolean confirmedMoving,
            float accuracyMeters,
            @Nullable Double actualBearingDegrees,
            long nowMs,
            long fastChecksUntilMs,
            boolean verifyReacquiredPosition,
            boolean recoveryTurnTiming,
            boolean singleInstructionMode
    ) {

        progressTracker.beginLocation(filtered, confirmedMoving);
        turnState.recordLocationQuality(filtered, accuracyMeters);
        if (directGuidanceEvaluator.isDestinationManuallySkipped()) {
            return NavigationRouteEvaluation.keepRoute(
                    Collections.emptyList(),
                    NO_SUGGESTED_INTERVAL,
                    true
            );
        }
        if (geometryState.isRouteUnavailable()) {
            return evaluateUnavailableRoute(filtered, accuracyMeters, nowMs);
        }

        PolylineIndex.Match match = geometryState.match(filtered, accuracyMeters);
        if (match == null) {
            AppLogger.w(TAG, "Route match failed, requesting recalculation");
            return NavigationRouteEvaluation.requestRecalculation(
                    null,
                    NavigationRouteRecalculationReason.ROUTE_MATCH_FAILED
            );
        }
        if (shouldVerifyPosition(filtered, match, accuracyMeters, nowMs)) {
            deviationHandler.clearDeviationEvidence();
            progressTracker.reset();
            AppLogger.d(TAG, "Verifying off-route position before guidance distance=" + match.distanceToTrackMeters);
            return NavigationRouteEvaluation.keepRoute(Collections.emptyList(), REACQUISITION_FOLLOW_UP_INTERVAL_MS, false);
        }
        match = directGuidanceEvaluator.constrainRouteMatch(filtered, match);
        if (verifyReacquiredPosition && !directGuidanceEvaluator.isRouteBeelineActive()) {
            return keepRouteWhileReacquiring(
                    filtered,
                    match,
                    speedMps,
                    accuracyMeters,
                    likelyStationary,
                    nowMs,
                    fastChecksUntilMs,
                    singleInstructionMode
            );
        }
        return evaluateMatchedRoute(
                filtered,
                match,
                speedMps,
                likelyStationary,
                confirmedMoving,
                accuracyMeters,
                actualBearingDegrees,
                nowMs,
                fastChecksUntilMs,
                recoveryTurnTiming,
                singleInstructionMode
        );
    }

    private boolean shouldVerifyPosition(NavigationLocation location, PolylineIndex.Match match,
            double accuracy, long nowMs) {
        return deviationHandler.shouldVerifyPosition(location, match.distanceToTrackMeters, accuracy, nowMs)
                && !directGuidanceEvaluator.isRouteBeelineActive();
    }

    @NonNull
    private NavigationRouteEvaluation evaluateMatchedRoute(
            @NonNull NavigationLocation filtered,
            @NonNull PolylineIndex.Match match,
            float speedMps,
            boolean likelyStationary,
            boolean confirmedMoving,
            float accuracyMeters,
            @Nullable Double actualBearingDegrees,
            long nowMs,
            long fastChecksUntilMs,
            boolean recoveryTurnTiming,
            boolean singleInstructionMode
    ) {

        double smoothedAccuracyMeters = progressTracker.rememberAndResolveSmoothedAccuracyMeters(accuracyMeters, nowMs);
        float trustedAccuracyMeters = (float) smoothedAccuracyMeters;
        displayState.rememberSmoothedAccuracyMeters(trustedAccuracyMeters);
        NavigationRouteEvaluation directGuidance = directGuidanceEvaluator.evaluateIfNeeded(
                filtered,
                match,
                speedMps,
                likelyStationary,
                accuracyMeters,
                trustedAccuracyMeters,
                nowMs,
                fastChecksUntilMs,
                singleInstructionMode,
                recoveryTurnTiming
        );
        if (directGuidance != null) {
            progressTracker.etaHistory().reset();
            return directGuidance;
        }
        if (arrivalDetector.isDestinationReached(filtered, trustedAccuracyMeters, match, nowMs)) {
            deviationHandler.clearDeviationEvidence();
            progressTracker.etaHistory().reset();
            progressTracker.rememberAlongTrackSample(match.alongTrackMeters, nowMs);
            routeHistory.recordProgress(match);
            return NavigationRouteEvaluation.keepRoute(
                    turnState.onDestinationReached(geometryState.route()),
                    NO_SUGGESTED_INTERVAL,
                    true
            );
        }

        Integer reachedIntermediateTrackIndex = intermediateArrivalTracker.reachedTrackIndex(
                filtered,
                trustedAccuracyMeters,
                nowMs
        );
        if (reachedIntermediateTrackIndex != null) {
            deviationHandler.clearDeviationEvidence();
            progressTracker.etaHistory().reset();
            progressTracker.rememberAlongTrackSample(match.alongTrackMeters, nowMs);
            routeHistory.recordProgress(match);
            return NavigationRouteEvaluation.keepRoute(
                    turnState.onIntermediateDestinationReached(reachedIntermediateTrackIndex),
                    NO_SUGGESTED_INTERVAL,
                    true
            );
        }

        return evaluateRoadProgress(filtered, match, likelyStationary, confirmedMoving, accuracyMeters,
                smoothedAccuracyMeters, actualBearingDegrees, nowMs, fastChecksUntilMs, recoveryTurnTiming,
                singleInstructionMode);
    }

    private NavigationRouteEvaluation evaluateRoadProgress(NavigationLocation filtered, PolylineIndex.Match match,
            boolean likelyStationary, boolean confirmedMoving, float accuracyMeters, double smoothedAccuracyMeters,
            @Nullable Double actualBearingDegrees, long nowMs, long fastChecksUntilMs, boolean recoveryTurnTiming,
            boolean singleInstructionMode) {
        var directionOfProgress = progressTracker.assessDirection(match.alongTrackMeters, nowMs);
        var deviationDecision = deviationHandler.evaluateOrHold(
                match,
                smoothedAccuracyMeters,
                directionOfProgress,
                geometryState.expectedBearingDegrees(match),
                actualBearingDegrees,
                nowMs,
                filtered,
                directGuidanceEvaluator.shouldHoldRouteDeviationWhileStationary(likelyStationary)
        );
        if (deviationDecision.shouldRecalculateRoute()) {
            progressTracker.etaHistory().reset();
            return NavigationRouteEvaluation.requestRecalculation(
                    deviationDecision.getRerouteNotice(),
                    NavigationRouteRecalculationReason.ROUTE_DEVIATION
            );
        }
        if (deviationDecision.isDeviationConfirmationPending()) {
            progressTracker.etaHistory().reset();
            return NavigationRouteEvaluation.waitForDeviationConfirmation(
                    deviationDecision.getPendingDeviationReason()
            );
        }
        return guideMatchedRoad(filtered, match, likelyStationary, confirmedMoving, accuracyMeters, actualBearingDegrees,
                nowMs, fastChecksUntilMs, recoveryTurnTiming, singleInstructionMode, deviationDecision);
    }

    private NavigationRouteEvaluation guideMatchedRoad(NavigationLocation filtered, PolylineIndex.Match match,
            boolean likelyStationary, boolean confirmedMoving, float accuracyMeters, @Nullable Double actualBearingDegrees,
            long nowMs, long fastChecksUntilMs, boolean recoveryTurnTiming, boolean singleInstructionMode,
            NavigationRouteDeviationHandler.Decision deviationDecision) {
        var etaHistory = progressTracker.etaHistory();
        boolean stable = deviationDecision.isStableOnRouteSample();
        boolean recoveryEligible = recoveryTurnTiming && !likelyStationary;
        var turnTiming = etaHistory.resolveForGuidance(filtered, match, accuracyMeters,
                confirmedMoving, actualBearingDegrees, nowMs, recoveryEligible && stable);
        boolean canRetireHeldTurn = canRetireDuringBearingHold(filtered, match, accuracyMeters, nowMs,
                recoveryEligible, deviationDecision);
        if (!deviationDecision.shouldKeepCurrentRoute()) {
            progressTracker.rememberAlongTrackSample(match.alongTrackMeters, nowMs);
        }
        etaHistory.recordTrustedProgress(filtered, match.alongTrackMeters, accuracyMeters, confirmedMoving, nowMs, stable);
        return keepCurrentRoute(filtered, match, turnTiming.estimate().speedMps, turnTiming.estimate().accelerationMps2,
                nowMs, fastChecksUntilMs, singleInstructionMode,
                canRetireHeldTurn || (stable && turnTiming.canAdvance()), stable && turnTiming.canAnnounce());
    }

    private boolean canRetireDuringBearingHold(NavigationLocation location, PolylineIndex.Match match, float accuracy,
            long nowMs, boolean recoveryEligible, NavigationRouteDeviationHandler.Decision deviationDecision) {
        return recoveryEligible && deviationDecision.isBearingDirectionPending()
                && progressTracker.etaHistory().confirmsRecoveryPassage(location, match, accuracy, nowMs);
    }

    @NonNull
    private NavigationRouteEvaluation keepRouteWhileReacquiring(
            @NonNull NavigationLocation filtered,
            @NonNull PolylineIndex.Match match,
            float speedMps,
            float accuracyMeters,
            boolean likelyStationary,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode
    ) {
        deviationHandler.clearDeviationEvidence();
        progressTracker.reset();
        double smoothedAccuracyMeters = progressTracker.rememberAndResolveSmoothedAccuracyMeters(accuracyMeters, nowMs);
        float trustedAccuracyMeters = (float) smoothedAccuracyMeters;
        displayState.rememberSmoothedAccuracyMeters(trustedAccuracyMeters);
        double offTrackThresholdMeters = RouteDeviationPolicy.resolveOffTrackThresholdMeters(trustedAccuracyMeters);
        boolean trustedRouteMatch = rememberTrustedRouteMatchForReacquisition(match, offTrackThresholdMeters);
        NavigationRouteEvaluation reachedTarget =
                reachedTargetWhileReacquiring(filtered, match, trustedAccuracyMeters, trustedRouteMatch, nowMs);
        if (reachedTarget != null) {
            return reachedTarget;
        }
        if (!trustedRouteMatch) {
            return NavigationRouteEvaluation.keepRoute(
                    Collections.emptyList(),
                    REACQUISITION_FOLLOW_UP_INTERVAL_MS,
                    false
            );
        }
        progressTracker.rememberAlongTrackSample(match.alongTrackMeters, nowMs);
        return keepCurrentRoute(filtered, match, likelyStationary ? 0f : speedMps, Float.NaN,
                nowMs, fastChecksUntilMs, singleInstructionMode, false, false);
    }

    private boolean rememberTrustedRouteMatchForReacquisition(
            @NonNull PolylineIndex.Match match,
            double offTrackThresholdMeters
    ) {
        if (match.distanceToTrackMeters <= offTrackThresholdMeters) {
            geometryState.rememberSegment(match);
            return true;
        }
        AppLogger.i(TAG, "Holding route segment memory during NavigationLocation reacquisition distance="
                + match.distanceToTrackMeters
                + " threshold=" + offTrackThresholdMeters);
        return false;
    }

    @Nullable
    private NavigationRouteEvaluation reachedTargetWhileReacquiring(
            @NonNull NavigationLocation filtered,
            @NonNull PolylineIndex.Match match,
            float trustedAccuracyMeters,
            boolean trustedRouteMatch,
            long nowMs
    ) {
        if (!trustedRouteMatch) {
            return null;
        }
        if (arrivalDetector.isDestinationReached(filtered, trustedAccuracyMeters, match, nowMs)) {
            routeHistory.recordProgress(match);
            return NavigationRouteEvaluation.keepRoute(
                    turnState.onDestinationReached(geometryState.route()),
                    NO_SUGGESTED_INTERVAL,
                    false
            );
        }
        Integer reachedIntermediateTrackIndex = intermediateArrivalTracker.reachedTrackIndex(
                filtered,
                trustedAccuracyMeters,
                nowMs
        );
        return reachedIntermediateTrackIndex == null
                ? null
                : keepReachedIntermediateWhileReacquiring(match, reachedIntermediateTrackIndex);
    }

    @NonNull
    private NavigationRouteEvaluation evaluateUnavailableRoute(
            @NonNull NavigationLocation filtered,
            float accuracyMeters,
            long nowMs
    ) {
        NavigationRouteEvaluation startupWait =
                waitForAccurateStartupLocationIfNeeded(filtered, accuracyMeters, nowMs);
        if (startupWait != null) {
            return startupWait;
        }
        AppLogger.i(TAG, "No active route loaded, requesting route calculation");
        return NavigationRouteEvaluation.requestRecalculation(null, NavigationRouteRecalculationReason.NO_ACTIVE_ROUTE);
    }

    @Nullable
    private NavigationRouteEvaluation waitForAccurateStartupLocationIfNeeded(
            @NonNull NavigationLocation filtered,
            float accuracyMeters,
            long nowMs
    ) {
        if (NavigationStartupLocationSelector.isUsableForRouteStart(filtered, nowMs)) {
            return null;
        }
        AppLogger.i(TAG, "Waiting for accurate startup NavigationLocation before first route calculation"
                + " accuracyMeters=" + accuracyMeters);
        return NavigationRouteEvaluation.keepRoute(Collections.emptyList(), STARTUP_LOCATION_WAIT_INTERVAL_MS, false);
    }

    @NonNull
    private NavigationRouteEvaluation keepCurrentRoute(
            @NonNull NavigationLocation filtered,
            @NonNull PolylineIndex.Match match,
            float etaSpeedMps,
            float etaAccelerationMps2,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode,
            boolean canAdvance,
            boolean canAnnounce
    ) {
        boolean fresh = NavigationMotionState.isFresh(filtered.getElapsedRealtimeOrTimeMs(), nowMs);
        boolean allowPassage = fresh && canAdvance;
        boolean allowAlerts = fresh && canAnnounce;
        geometryState.rememberSegment(match);
        routeHistory.recordProgress(match);
        NavigationTurnState.Progress progress = turnState.evaluate(
                geometryState.route(),
                geometryState.polylineIndex(),
                match.alongTrackMeters,
                match.segmentIndex,
                etaSpeedMps,
                etaAccelerationMps2,
                allowPassage,
                allowAlerts,
                nowMs,
                fastChecksUntilMs,
                singleInstructionMode
        );
        var turnEvents = progress.turnEvents;
        float accuracyMeters = filtered.hasAccuracy() ? filtered.getAccuracy() : Float.MAX_VALUE;
        if (allowAlerts && !directGuidanceEvaluator.hasActiveDirectTarget()
                && RouteStartApproach.isInsideOriginalRouteThreshold(match, accuracyMeters)) {
            turnEvents = turnState.resolveDeferredInitialTurn(geometryState.route(), geometryState.polylineIndex(),
                    match, etaSpeedMps, accuracyMeters, turnEvents, singleInstructionMode);
        }
        return NavigationRouteEvaluation.keepForwardRoute(
                turnEvents,
                progress.suggestedUpdateIntervalMs,
                allowAlerts,
                progressTracker.assessDirection(match.alongTrackMeters, nowMs).status
                        == NavigationRouteProgressTracker.DirectionStatus.FORWARD
        );
    }

    @NonNull
    private NavigationRouteEvaluation keepReachedIntermediateWhileReacquiring(
            @NonNull PolylineIndex.Match match,
            int reachedIntermediateTrackIndex
    ) {
        routeHistory.recordProgress(match);
        return NavigationRouteEvaluation.keepRoute(
                turnState.onIntermediateDestinationReached(reachedIntermediateTrackIndex),
                NO_SUGGESTED_INTERVAL,
                false
        );
    }
}
