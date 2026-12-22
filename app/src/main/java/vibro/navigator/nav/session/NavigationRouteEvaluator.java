package vibro.navigator.nav.session;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;

import vibro.navigator.nav.guidance.NavigationRouteDeviationHandler;
import vibro.navigator.nav.guidance.NavigationRouteEtaHistory.GuidanceTiming;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.guidance.NavigationTurnState;
import vibro.navigator.nav.guidance.RouteDeviationPolicy;
import vibro.navigator.nav.guidance.RouteMotionEstimate;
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
            boolean singleInstructionMode,
            boolean scheduledTripGap,
            @Nullable NavigationLocation selectedLocation
    ) {

        progressTracker.beginLocation(filtered, confirmedMoving);
        turnState.recordLocation(filtered, accuracyMeters, likelyStationary, confirmedMoving, nowMs);
        if (turnState.isDestinationReached()) {
            // Position fixes continue to feed trip statistics and the raw GPX waypoint stream.
            return NavigationRouteEvaluation.destinationReached(Collections.emptyList(), true);
        }
        if (geometryState.isRouteUnavailable()) {
            return evaluateUnavailableRoute(filtered, accuracyMeters, nowMs);
        }

        return evaluateRouteLocation(filtered, speedMps, likelyStationary, confirmedMoving, accuracyMeters,
                actualBearingDegrees, nowMs, fastChecksUntilMs, verifyReacquiredPosition, recoveryTurnTiming,
                singleInstructionMode, scheduledTripGap, selectedLocation);
    }

    private NavigationRouteEvaluation evaluateRouteLocation(NavigationLocation filtered, float speedMps,
            boolean likelyStationary, boolean confirmedMoving, float accuracyMeters, @Nullable Double actualBearingDegrees,
            long nowMs, long fastChecksUntilMs, boolean verifyReacquiredPosition, boolean recoveryTurnTiming,
            boolean singleInstructionMode, boolean scheduledTripGap, @Nullable NavigationLocation selectedLocation) {
        PolylineIndex.Match match = geometryState.match(filtered, accuracyMeters);
        if (match == null) {
            AppLogger.w(TAG, "Route match failed, requesting recalculation");
            return NavigationRouteEvaluation.requestRecalculation(
                    null,
                    NavigationRouteRecalculationReason.ROUTE_MATCH_FAILED
            );
        }
        var enteringRoad = directGuidanceEvaluator.continueRoadEntry(filtered,
                selectedLocation != null ? selectedLocation : filtered, speedMps,
                accuracyMeters, actualBearingDegrees, nowMs, fastChecksUntilMs, singleInstructionMode);
        if (enteringRoad != null) {
            interruptArrival();
            return enteringRoad;
        }
        boolean beelineActive = directGuidanceEvaluator.isRouteBeelineActive();
        var verification = deviationHandler.verifyPosition(
                filtered, match.distanceToTrackMeters, accuracyMeters, nowMs);
        var tripVerification = deviationHandler.verifyTripPosition(
                filtered, match.distanceToTrackMeters, accuracyMeters, nowMs, beelineActive, scheduledTripGap);
        if (verification.holdsGuidance(beelineActive)) {
            deviationHandler.clearDeviationEvidence();
            progressTracker.reset();
            geometryState.matchContinuity().reset();
            interruptArrival();
            AppLogger.d(TAG, "Verifying off-route position before guidance distance=" + match.distanceToTrackMeters);
            return NavigationRouteEvaluation.holdForOffTrackPositionVerification(
                    REACQUISITION_FOLLOW_UP_INTERVAL_MS, tripVerification);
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
                    singleInstructionMode,
                    actualBearingDegrees
            ).withTripPositionVerification(tripVerification);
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
                singleInstructionMode,
                selectedLocation
        ).withTripPositionVerification(tripVerification);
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
            boolean singleInstructionMode,
            @Nullable NavigationLocation selectedLocation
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
            geometryState.matchContinuity().reset();
            return directGuidance;
        }
        var roadMatch = geometryState.matchContinuity().resolveRoadMatch(
                geometryState.route(), geometryState.polylineIndex(), filtered, match, accuracyMeters,
                directGuidanceEvaluator.minimumRouteSegmentIndex(), lastEligibleRoadSegment(), actualBearingDegrees,
                selectedLocation);
        var reached = arrivalDetector.reachedRoadTarget(filtered, match, roadMatch, trustedAccuracyMeters, nowMs,
                directGuidanceEvaluator.minimumRouteSegmentIndex(), actualBearingDegrees);
        if (reached != null) {
            deviationHandler.clearDeviationEvidence();
            progressTracker.etaHistory().reset();
            progressTracker.rememberAlongTrackSample(reached.match().alongTrackMeters, nowMs);
            return recordArrival(reached.match(), reached.intermediateTrackIndex(), true);
        }

        return evaluateRoadProgress(filtered, roadMatch, likelyStationary, confirmedMoving, accuracyMeters,
                smoothedAccuracyMeters, actualBearingDegrees, nowMs, fastChecksUntilMs, recoveryTurnTiming,
                singleInstructionMode);
    }

    private NavigationRouteEvaluation evaluateRoadProgress(NavigationLocation filtered, PolylineIndex.Match match,
            boolean likelyStationary, boolean confirmedMoving, float accuracyMeters, double smoothedAccuracyMeters,
            @Nullable Double actualBearingDegrees, long nowMs, long fastChecksUntilMs, boolean recoveryTurnTiming,
            boolean singleInstructionMode) {
        geometryState.matchContinuity().rememberReanchor(filtered, match);
        var directionOfProgress = progressTracker.assessRoadDirection(geometryState.polylineIndex(), filtered, match,
                smoothedAccuracyMeters, actualBearingDegrees, nowMs, geometryState.matchContinuity(),
                lastEligibleRoadSegment());
        var deviationDecision = deviationHandler.evaluateOrHold(
                match,
                smoothedAccuracyMeters,
                directionOfProgress,
                geometryState.expectedBearingDegrees(match),
                actualBearingDegrees,
                nowMs,
                filtered,
                directGuidanceEvaluator.shouldHoldRouteDeviationWhileStationary(likelyStationary),
                geometryState.matchContinuity().bearingAccuracy(smoothedAccuracyMeters)
        );
        if (deviationDecision.shouldRecalculateRoute()) {
            progressTracker.etaHistory().reset();
            return NavigationRouteEvaluation.requestRecalculation(
                    deviationDecision.getRerouteNotice(),
                    NavigationRouteRecalculationReason.ROUTE_DEVIATION,
                    deviationHandler.limitDirectionRecoveryInterval(NO_SUGGESTED_INTERVAL)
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
        var turnTiming = etaHistory.resolveForGuidance(filtered, match, accuracyMeters, confirmedMoving,
                actualBearingDegrees, nowMs, recoveryEligible, deviationDecision,
                geometryState.matchContinuity().roadMatchReanchored());
        if (!deviationDecision.shouldKeepCurrentRoute()) {
            progressTracker.rememberAlongTrackSample(match.alongTrackMeters, nowMs);
        }
        etaHistory.recordTrustedProgress(filtered, match, accuracyMeters, confirmedMoving, nowMs, stable);
        long fastUntil = geometryState.matchContinuity().roadVerificationDeadline(
                fastChecksUntilMs, nowMs, deviationDecision.isBearingDirectionPending());
        var roadTiming = turnTiming.withConnectedTurn(deviationDecision,
                geometryState.matchContinuity().supportsForwardThroughTurn(filtered));
        return keepCurrentRoute(filtered, match, roadTiming, nowMs, fastUntil, singleInstructionMode, stable);
    }

    private int lastEligibleRoadSegment() {
        return intermediateArrivalTracker.lastEligibleRoadSegment(geometryState.route().track.size() - 2);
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
            boolean singleInstructionMode,
            @Nullable Double course
    ) {
        deviationHandler.clearDeviationEvidence();
        progressTracker.reset();
        var roadMatch = geometryState.matchContinuity().resolveReacquiredRoadMatch(geometryState.route(),
                geometryState.polylineIndex(), filtered, match, accuracyMeters,
                directGuidanceEvaluator.minimumRouteSegmentIndex(), lastEligibleRoadSegment());
        double smoothedAccuracyMeters = progressTracker.rememberAndResolveSmoothedAccuracyMeters(accuracyMeters, nowMs);
        float trustedAccuracyMeters = (float) smoothedAccuracyMeters;
        displayState.rememberSmoothedAccuracyMeters(trustedAccuracyMeters);
        double offTrackThresholdMeters = RouteDeviationPolicy.resolveOffTrackThresholdMeters(trustedAccuracyMeters);
        boolean trustedRouteMatch = rememberTrustedRouteMatchForReacquisition(roadMatch, offTrackThresholdMeters);
        var reached = trustedRouteMatch ? arrivalDetector.reachedRoadTarget(filtered, match, roadMatch,
                trustedAccuracyMeters, nowMs, directGuidanceEvaluator.minimumRouteSegmentIndex(), course) : null;
        if (reached != null) {
            return recordArrival(reached.match(), reached.intermediateTrackIndex(), false);
        }
        if (!trustedRouteMatch) {
            return NavigationRouteEvaluation.keepRoute(
                    Collections.emptyList(),
                    REACQUISITION_FOLLOW_UP_INTERVAL_MS,
                    false
            );
        }
        progressTracker.rememberAlongTrackSample(roadMatch.alongTrackMeters, nowMs);
        var timing = new GuidanceTiming(RouteMotionEstimate.speedOnly(likelyStationary ? 0f : speedMps), false, false);
        return keepCurrentRoute(filtered, roadMatch, timing, nowMs, fastChecksUntilMs, singleInstructionMode, false);
    }

    private boolean rememberTrustedRouteMatchForReacquisition(
            @NonNull PolylineIndex.Match match,
            double offTrackThresholdMeters
    ) {
        if (match.distanceToTrackMeters <= offTrackThresholdMeters) {
            geometryState.rememberSegment(match);
            return true;
        }
        interruptArrival();
        AppLogger.i(TAG, "Holding route segment memory during NavigationLocation reacquisition distance="
                + match.distanceToTrackMeters
                + " threshold=" + offTrackThresholdMeters);
        return false;
    }

    private void interruptArrival() {
        geometryState.interruptArrivalApproach();
        intermediateArrivalTracker.clearArrivalEvidence();
    }

    private NavigationRouteEvaluation recordArrival(PolylineIndex.Match match, int stop, boolean stable) {
        routeHistory.recordProgress(match);
        return stop >= 0 ? NavigationRouteEvaluation.keepRoute(turnState.onIntermediateDestinationReached(stop),
                NO_SUGGESTED_INTERVAL, stable) : NavigationRouteEvaluation.destinationReached(
                        turnState.onDestinationReached(geometryState.route()), stable);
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
            @NonNull GuidanceTiming timing,
            long nowMs,
            long fastChecksUntilMs,
            boolean singleInstructionMode,
            boolean stableOnRouteSample
    ) {
        boolean fresh = NavigationMotionState.isFresh(filtered.getElapsedRealtimeOrTimeMs(), nowMs);
        boolean allowPassage = fresh && timing.canAdvance();
        boolean allowAlerts = fresh && timing.canAnnounce();
        var estimate = timing.estimate();
        geometryState.rememberSegment(match);
        geometryState.matchContinuity().rememberIfTrusted(filtered, match, fresh, stableOnRouteSample);
        routeHistory.recordProgress(match);
        NavigationTurnState.Progress progress = turnState.evaluate(
                geometryState.route(),
                geometryState.polylineIndex(),
                match.alongTrackMeters,
                match.segmentIndex,
                estimate.speedMps,
                estimate.accelerationMps2,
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
                    match, estimate.speedMps, accuracyMeters, turnEvents, singleInstructionMode);
        }
        return NavigationRouteEvaluation.keepForwardRoute(
                turnEvents,
                deviationHandler.limitDirectionRecoveryInterval(progress.suggestedUpdateIntervalMs),
                allowAlerts && stableOnRouteSample,
                progressTracker.assessDirection(match.alongTrackMeters, nowMs).status
                        == NavigationRouteProgressTracker.DirectionStatus.FORWARD
        );
    }

}
