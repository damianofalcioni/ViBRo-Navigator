package vibro.navigator.nav.guidance;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.logging.AppLogger;
import vibro.navigator.nav.location.NavigationLocation;

public final class NavigationRouteDeviationHandler {

    private static final String TAG = "NavRouteDeviation";
    // Use a normal bucket strictly inside the evidence window, with room for callback latency.
    private static final long DIRECTION_VERIFICATION_INTERVAL_MS = NavigationUpdateIntervals.floorBucket(
            NavigationRouteProgressTracker.MAX_DIRECTION_PROGRESS_SAMPLE_AGE_MS - 2_000L);

    private final RouteDeviationPolicy routeDeviationPolicy = new RouteDeviationPolicy();
    private final NavigationDeviationConfirmation deviationConfirmation = new NavigationDeviationConfirmation();
    private final NavigationRouteProgressTracker progressTracker;
    private final OffTrackEvidence offTrackEvidence = new OffTrackEvidence();
    private final OffTrackPositionVerification positionVerification = new OffTrackPositionVerification();
    private final OffTrackPositionVerification tripPositionVerification = new OffTrackPositionVerification(true);

    private boolean wrongDirectionConfirmed;

    public boolean isWrongDirectionConfirmed() {
        return wrongDirectionConfirmed;
    }

    /** Request follow-up fixes even if the confirmed warning itself suggested no interval. */
    public long limitDirectionRecoveryInterval(long suggestedMs) {
        if (!wrongDirectionConfirmed) {
            return suggestedMs;
        }
        return suggestedMs > 0L ? Math.min(suggestedMs, DIRECTION_VERIFICATION_INTERVAL_MS)
                : DIRECTION_VERIFICATION_INTERVAL_MS;
    }

    public void reset() {
        wrongDirectionConfirmed = false;
        resetMotionEvidence();
    }

    public void resetMotionEvidence() {
        clearDeviationEvidence();
        positionVerification.reset();
        tripPositionVerification.reset();
    }

    public PositionVerification verifyPosition(NavigationLocation location, double distance, double accuracy, long nowMs) {
        return positionVerification.evaluate(location, distance, accuracy, nowMs);
    }

    public PositionVerification verifyTripPosition(NavigationLocation location, double distance, double accuracy,
            long nowMs, boolean routeBeelineActive, boolean scheduledTripGap) {
        PositionVerification result = tripPositionVerification.evaluate(location, distance, accuracy, nowMs, scheduledTripGap);
        return routeBeelineActive ? PositionVerification.NONE : result;
    }

    public enum PositionVerification {
        NONE, STARTED, PENDING, CONFIRMED_OFF_ROUTE, RETURNED_TO_ROUTE;

        public boolean holdsGuidance(boolean routeBeelineActive) {
            return this != NONE && !routeBeelineActive;
        }
    }

    public NavigationRouteDeviationHandler(@NonNull NavigationRouteProgressTracker progressTracker) {
        this.progressTracker = progressTracker;
    }

    public void clearDeviationEvidence() {
        deviationConfirmation.clear();
        offTrackEvidence.clear();
    }

    @NonNull
    public Decision evaluate(
            @NonNull PolylineIndex.Match match,
            double smoothedAccuracyMeters,
            @NonNull NavigationRouteProgressTracker.DirectionAssessment directionOfProgress,
            double expectedBearingDegrees,
            @Nullable Double actualBearingDegrees,
            long nowMs
    ) {
        return evaluate(match, smoothedAccuracyMeters, directionOfProgress, expectedBearingDegrees,
                actualBearingDegrees, nowMs, null);
    }

    @NonNull
    public Decision evaluate(PolylineIndex.Match match, double smoothedAccuracyMeters,
            NavigationRouteProgressTracker.DirectionAssessment directionOfProgress,
            double expectedBearingDegrees, @Nullable Double actualBearingDegrees, long nowMs,
            @Nullable NavigationLocation location) {
        return evaluate(match, smoothedAccuracyMeters, directionOfProgress, expectedBearingDegrees, actualBearingDegrees,
                nowMs, location, smoothedAccuracyMeters);
    }

    @NonNull
    private Decision evaluate(PolylineIndex.Match match, double smoothedAccuracyMeters,
            NavigationRouteProgressTracker.DirectionAssessment directionOfProgress, double expectedBearingDegrees,
            @Nullable Double actualBearingDegrees, long nowMs, @Nullable NavigationLocation location,
            double bearingAccuracyMeters) {
        RouteDeviationPolicy.Decision deviationDecision = routeDeviationPolicy.evaluate(
                match.distanceToTrackMeters,
                smoothedAccuracyMeters,
                actualBearingDegrees,
                expectedBearingDegrees,
                bearingAccuracyMeters
        );

        observeProgress(deviationDecision.reason, directionOfProgress.status);

        Decision bearingMismatchProgress = evaluateBearingMismatchProgress(
                deviationDecision,
                directionOfProgress,
                match,
                nowMs
        );
        if (bearingMismatchProgress != null) {
            return bearingMismatchProgress;
        }

        if (deviationDecision.reason == RouteDeviationPolicy.Reason.NONE) {
            clearDeviationEvidence();
            return Decision.continueOnRoute();
        }

        boolean supported = supportsDeparture(deviationDecision, location, nowMs);
        if (!deviationConfirmation.isConfirmed(deviationDecision, nowMs) || !supported) {
            logTentativeDeviation(deviationDecision, directionOfProgress, match);
            progressTracker.rememberAlongTrackSample(match.alongTrackMeters, nowMs);
            return Decision.waitForDeviationConfirmation(deviationDecision.reason);
        }

        if (deviationDecision.reason == RouteDeviationPolicy.Reason.BEARING_MISMATCH) {
            wrongDirectionConfirmed = true;
        }
        logConfirmedDeviation(deviationDecision, directionOfProgress, match, expectedBearingDegrees, actualBearingDegrees);
        clearDeviationEvidence();
        progressTracker.rememberAlongTrackSample(match.alongTrackMeters, nowMs);
        return Decision.requestRouteRecalculation(NavigationRerouteNotice.fromDecision(deviationDecision));
    }

    @NonNull
    public Decision evaluateOrHold(
            @NonNull PolylineIndex.Match match,
            double smoothedAccuracyMeters,
            @NonNull NavigationRouteProgressTracker.DirectionAssessment directionOfProgress,
            double expectedBearingDegrees,
            @Nullable Double actualBearingDegrees,
            long nowMs,
            @Nullable NavigationLocation location,
            boolean holdCurrentRoute
    ) {
        return evaluateOrHold(match, smoothedAccuracyMeters, directionOfProgress, expectedBearingDegrees,
                actualBearingDegrees, nowMs, location, holdCurrentRoute, smoothedAccuracyMeters);
    }

    @NonNull
    public Decision evaluateOrHold(PolylineIndex.Match match, double smoothedAccuracyMeters,
            NavigationRouteProgressTracker.DirectionAssessment directionOfProgress, double expectedBearingDegrees,
            @Nullable Double actualBearingDegrees, long nowMs, @Nullable NavigationLocation location,
            boolean holdCurrentRoute, double bearingAccuracyMeters) {
        if (holdCurrentRoute) {
            clearDeviationEvidence();
            return Decision.keepCurrentRoute(false);
        }
        return evaluate(
                match,
                smoothedAccuracyMeters,
                directionOfProgress,
                expectedBearingDegrees,
                actualBearingDegrees,
                nowMs,
                location,
                bearingAccuracyMeters
        );
    }

    private void observeProgress(RouteDeviationPolicy.Reason reason, NavigationRouteProgressTracker.DirectionStatus progress) {
        if (reason != RouteDeviationPolicy.Reason.OFF_TRACK
                && progress == NavigationRouteProgressTracker.DirectionStatus.FORWARD) {
            wrongDirectionConfirmed = false;
        }
    }

    private boolean supportsDeparture(RouteDeviationPolicy.Decision decision,
            @Nullable NavigationLocation location, long nowMs) {
        if (decision.reason != RouteDeviationPolicy.Reason.OFF_TRACK || location == null) {
            offTrackEvidence.clear();
            return true;
        }
        return offTrackEvidence.supportsDeparture(location,
                decision.distanceToTrackMeters - decision.offTrackThresholdMeters, nowMs);
    }

    @Nullable
    private Decision evaluateBearingMismatchProgress(
            @NonNull RouteDeviationPolicy.Decision deviationDecision,
            @NonNull NavigationRouteProgressTracker.DirectionAssessment directionOfProgress,
            @NonNull PolylineIndex.Match match,
            long nowMs
    ) {
        if (deviationDecision.reason != RouteDeviationPolicy.Reason.BEARING_MISMATCH) {
            return null;
        }
        if (directionOfProgress.status == NavigationRouteProgressTracker.DirectionStatus.FORWARD) {
            AppLogger.i(TAG, "Ignoring bearing mismatch because along-track progress is forward delta="
                    + directionOfProgress.alongTrackDeltaMeters);
            clearDeviationEvidence();
            progressTracker.rememberAlongTrackSample(match.alongTrackMeters, nowMs);
            return Decision.keepCurrentRoute(true);
        }
        if (directionOfProgress.status != NavigationRouteProgressTracker.DirectionStatus.BACKWARD) {
            AppLogger.i(TAG, "Holding bearing mismatch until backward progress is confirmed direction="
                    + directionOfProgress.status + " delta=" + directionOfProgress.alongTrackDeltaMeters);
            clearDeviationEvidence();
            progressTracker.rememberAlongTrackSample(match.alongTrackMeters, nowMs);
            return Decision.holdForBearingDirection();
        }
        return null;
    }

    private void logTentativeDeviation(
            @NonNull RouteDeviationPolicy.Decision deviationDecision,
            @NonNull NavigationRouteProgressTracker.DirectionAssessment directionOfProgress,
            @NonNull PolylineIndex.Match match
    ) {
        AppLogger.i(TAG, "Tentative deviation detected reason=" + deviationDecision.reason
                + " distance=" + match.distanceToTrackMeters
                + " threshold=" + deviationDecision.offTrackThresholdMeters
                + " bearingDiff=" + deviationDecision.bearingDiffDegrees
                + " direction=" + directionOfProgress.status
                + " alongTrackDelta=" + directionOfProgress.alongTrackDeltaMeters
                + " samples=" + deviationConfirmation.pendingSampleCount());
    }

    private void logConfirmedDeviation(
            @NonNull RouteDeviationPolicy.Decision deviationDecision,
            @NonNull NavigationRouteProgressTracker.DirectionAssessment directionOfProgress,
            @NonNull PolylineIndex.Match match,
            double expectedBearingDegrees,
            @Nullable Double actualBearingDegrees
    ) {
        if (deviationDecision.reason == RouteDeviationPolicy.Reason.OFF_TRACK) {
            AppLogger.w(TAG, "Off-track detected distance=" + match.distanceToTrackMeters
                    + " threshold=" + deviationDecision.offTrackThresholdMeters);
        } else if (deviationDecision.reason == RouteDeviationPolicy.Reason.BEARING_MISMATCH) {
            AppLogger.w(TAG, "Bearing mismatch detected diff=" + deviationDecision.bearingDiffDegrees
                    + " expected=" + expectedBearingDegrees
                    + " actual=" + actualBearingDegrees
                    + " direction=" + directionOfProgress.status
                    + " alongTrackDelta=" + directionOfProgress.alongTrackDeltaMeters);
        }
    }

    public static final class Decision {
        private final boolean keepCurrentRoute;
        private final boolean stableOnRouteSample;
        private final boolean deviationConfirmationPending;
        private final boolean bearingDirectionPending;
        @Nullable
        private final RouteDeviationPolicy.Reason pendingDeviationReason;
        @Nullable
        private final NavigationRerouteNotice rerouteNotice;

        private Decision(
                boolean keepCurrentRoute,
                boolean stableOnRouteSample,
                boolean deviationConfirmationPending,
                boolean bearingDirectionPending,
                @Nullable RouteDeviationPolicy.Reason pendingDeviationReason,
                @Nullable NavigationRerouteNotice rerouteNotice
        ) {
            this.keepCurrentRoute = keepCurrentRoute;
            this.stableOnRouteSample = stableOnRouteSample;
            this.deviationConfirmationPending = deviationConfirmationPending;
            this.bearingDirectionPending = bearingDirectionPending;
            this.pendingDeviationReason = pendingDeviationReason;
            this.rerouteNotice = rerouteNotice;
        }

        @NonNull
        public static Decision continueOnRoute() {
            return new Decision(false, true, false, false, null, null);
        }

        @NonNull
        public static Decision keepCurrentRoute(boolean stableOnRouteSample) {
            return new Decision(true, stableOnRouteSample, false, false, null, null);
        }

        @NonNull
        private static Decision holdForBearingDirection() {
            return new Decision(true, false, false, true, null, null);
        }

        @NonNull
        public static Decision waitForDeviationConfirmation(
                @NonNull RouteDeviationPolicy.Reason pendingDeviationReason
        ) {
            return new Decision(true, false, true, false, pendingDeviationReason, null);
        }

        @NonNull
        public static Decision requestRouteRecalculation(@NonNull NavigationRerouteNotice rerouteNotice) {
            return new Decision(false, false, false, false, null, rerouteNotice);
        }

        public boolean shouldKeepCurrentRoute() {
            return keepCurrentRoute;
        }

        public boolean isStableOnRouteSample() {
            return stableOnRouteSample;
        }

        public boolean isDeviationConfirmationPending() {
            return deviationConfirmationPending;
        }

        public boolean isBearingDirectionPending() {
            return bearingDirectionPending;
        }

        @Nullable
        public RouteDeviationPolicy.Reason getPendingDeviationReason() {
            return pendingDeviationReason;
        }

        public boolean shouldRecalculateRoute() {
            return rerouteNotice != null;
        }

        @Nullable
        public NavigationRerouteNotice getRerouteNotice() {
            return rerouteNotice;
        }
    }
}
