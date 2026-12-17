package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Preserves a connected terminal approach while independent arrival confirmation recovers. */
final class NavigationRoundTripFinishApproach {
    private static final long MAX_APPROACH_RECOVERY_GAP_MS = 65_000L;
    private static final double APPROACH_RECOVERY_MARGIN_METERS = 60.0;
    private static final double APPROACH_RECOVERY_TRAVEL_SECONDS = 15.0;
    private boolean established;
    private long lastTerminalApproachMs = -1;

    void reset() {
        lastTerminalApproachMs = -1;
        interrupt();
    }

    void interrupt() {
        established = false;
    }

    PolylineIndex.Match arrivalMatch(PolylineIndex index, NavigationRouteMatchContinuity continuity, NavigationLocation fix,
            PolylineIndex.Match nearest, PolylineIndex.Match roadMatch, float accuracyMeters, long nowMs,
            double finishStartMeters) {
        if (!NavigationMotionState.isFresh(fix.getElapsedRealtimeOrTimeMs(), nowMs)
                || !NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracyMeters)) {
            // Confirmation must restart, but an unusable observation cannot disprove the approach.
            interrupt();
            return nearest;
        }
        boolean connected = continuity.connectsToPreviousMatch(fix, roadMatch);
        boolean arrivedFromApproach = continuity.approachedFromBefore(finishStartMeters);
        var finish = recoveredFinish(index, fix, roadMatch, accuracyMeters, finishStartMeters, connected);
        if (finish != null) {
            return finish;
        }
        if (!overlapsEarlierApproach(index, fix, roadMatch, accuracyMeters, finishStartMeters)) {
            trackFinishRecovery(roadMatch, fix, finishStartMeters, connected, arrivedFromApproach);
        }
        return resolveFinishMatch(nearest, roadMatch, finishStartMeters, connected, arrivedFromApproach);
    }

    @Nullable
    private PolylineIndex.Match recoveredFinish(PolylineIndex index, NavigationLocation fix, PolylineIndex.Match roadMatch,
            float accuracyMeters, double finishStartMeters, boolean connected) {
        if (!hasRecentApproach(fix.getElapsedRealtimeOrTimeMs())) {
            return null;
        }
        // A returning fix can re-anchor to any earlier overlapping leg. Verify the terminal
        // geometry independently. Arrival still needs fresh, chronological, same-provider observations.
        var finish = projectTerminalGeometry(index, fix, accuracyMeters, finishStartMeters);
        if (finish != null && connected && roadMatch.alongTrackMeters >= finishStartMeters - APPROACH_RECOVERY_MARGIN_METERS) {
            lastTerminalApproachMs = fix.getElapsedRealtimeOrTimeMs();
        }
        return finish;
    }

    private boolean overlapsEarlierApproach(PolylineIndex index, NavigationLocation fix, PolylineIndex.Match roadMatch,
            float accuracyMeters, double finishStartMeters) {
        double approachStart = finishStartMeters - APPROACH_RECOVERY_MARGIN_METERS;
        // A provider can re-anchor a rider who is still stopped on the shared approach road,
        // before any of the last 25 m can be reached. Keep the original deadline in that case.
        return hasRecentApproach(fix.getElapsedRealtimeOrTimeMs()) && roadMatch.alongTrackMeters < approachStart
                && projectTerminalGeometry(index, fix, accuracyMeters, approachStart) != null;
    }

    @Nullable
    private static PolylineIndex.Match projectTerminalGeometry(PolylineIndex index, NavigationLocation fix,
            float accuracyMeters, double finishStartMeters) {
        // Confirm against the terminal geometry even when both directions share the same pavement.
        var position = new LatLon(fix.getLatitude(), fix.getLongitude());
        var finish = index.matchAtOrAfterDistance(position, finishStartMeters);
        return finish != null && finish.distanceToTrackMeters <= NavigationArrivalConfirmation.radiusMeters(accuracyMeters)
                ? finish : null;
    }

    private void trackFinishRecovery(PolylineIndex.Match roadMatch, NavigationLocation fix, double finishStartMeters,
            boolean connected, boolean arrivedFromApproach) {
        long fixTimeMs = fix.getElapsedRealtimeOrTimeMs();
        double travelBeforeRecovery = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(fix)
                * APPROACH_RECOVERY_TRAVEL_SECONDS;
        double approachMargin = Math.max(APPROACH_RECOVERY_MARGIN_METERS, travelBeforeRecovery);
        if (connected && (roadMatch.alongTrackMeters < finishStartMeters || arrivedFromApproach
                || hasRecentApproach(fixTimeMs))) {
            lastTerminalApproachMs = roadMatch.alongTrackMeters >= finishStartMeters - approachMargin
                    ? fixTimeMs : -1;
        }
    }

    private boolean hasRecentApproach(long fixTimeMs) {
        long gapMs = fixTimeMs - lastTerminalApproachMs;
        return lastTerminalApproachMs >= 0 && gapMs > 0 && gapMs <= MAX_APPROACH_RECOVERY_GAP_MS;
    }

    private PolylineIndex.Match resolveFinishMatch(PolylineIndex.Match nearest, PolylineIndex.Match roadMatch,
            double finishStartMeters, boolean connected, boolean arrivedFromApproach) {
        if (roadMatch.alongTrackMeters < finishStartMeters) {
            established = false;
            return connected && arrivedFromApproach ? roadMatch : nearest;
        }
        established = connected && (established || arrivedFromApproach);
        return established && nearest.alongTrackMeters < finishStartMeters ? roadMatch : nearest;
    }
}
