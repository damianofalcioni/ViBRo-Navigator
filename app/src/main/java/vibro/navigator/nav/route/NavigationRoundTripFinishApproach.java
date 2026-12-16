package vibro.navigator.nav.route;

import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Qualifies a retained finish match only after continuous travel into the terminal window. */
final class NavigationRoundTripFinishApproach {
    private static final long MAX_APPROACH_RECOVERY_GAP_MS = 18_000L;
    private static final double APPROACH_RECOVERY_MARGIN_METERS = 25.0;
    private boolean established;
    private long lastTerminalApproachMs = -1;
    private boolean recoveringAtStart;

    void reset() {
        established = false;
        lastTerminalApproachMs = -1;
        recoveringAtStart = false;
    }

    PolylineIndex.Match arrivalMatch(PolylineIndex index, NavigationRouteMatchContinuity continuity, NavigationLocation fix,
            PolylineIndex.Match nearest, PolylineIndex.Match roadMatch, float accuracyMeters, long nowMs,
            double finishStartMeters, double departureWindowMeters) {
        if (!NavigationMotionState.isFresh(fix.getElapsedRealtimeOrTimeMs(), nowMs)
                || !NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracyMeters)) {
            reset();
            return nearest;
        }
        boolean connected = continuity.connectsToPreviousMatch(fix, roadMatch);
        boolean arrivedFromApproach = continuity.approachedFromBefore(finishStartMeters);
        trackFinishRecovery(roadMatch, fix, finishStartMeters, departureWindowMeters, connected);
        if (recoveringAtStart && connected && nearest.alongTrackMeters < finishStartMeters) {
            return projectRecoveredFinish(index, fix, nearest, accuracyMeters, finishStartMeters);
        }
        return resolveFinishMatch(nearest, roadMatch, finishStartMeters, connected, arrivedFromApproach);
    }

    private static PolylineIndex.Match projectRecoveredFinish(PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, double finishStartMeters) {
        // Confirm against the terminal geometry even when both directions share the same pavement.
        var position = new LatLon(fix.getLatitude(), fix.getLongitude());
        var finish = index.matchAtOrAfterDistance(position, finishStartMeters);
        return finish != null && finish.distanceToTrackMeters <= accuracyMeters ? finish : nearest;
    }

    private void trackFinishRecovery(PolylineIndex.Match roadMatch, NavigationLocation fix, double finishStartMeters,
            double departureWindowMeters, boolean connected) {
        long fixTimeMs = fix.getElapsedRealtimeOrTimeMs();
        if (roadMatch.alongTrackMeters <= departureWindowMeters) {
            if (!connected) {
                long gapMs = fixTimeMs - lastTerminalApproachMs;
                recoveringAtStart = lastTerminalApproachMs >= 0
                        && gapMs > NavigationRouteProgressTracker.MAX_DIRECTION_PROGRESS_SAMPLE_AGE_MS
                        && gapMs <= MAX_APPROACH_RECOVERY_GAP_MS;
            }
            return;
        }
        recoveringAtStart = false;
        double travelBeforeRecovery = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(fix)
                * (NavigationRouteProgressTracker.MAX_DIRECTION_PROGRESS_SAMPLE_AGE_MS / 1000.0);
        double approachMargin = Math.max(APPROACH_RECOVERY_MARGIN_METERS, travelBeforeRecovery);
        lastTerminalApproachMs = connected && roadMatch.alongTrackMeters >= finishStartMeters - approachMargin
                ? fixTimeMs : -1;
    }

    private PolylineIndex.Match resolveFinishMatch(PolylineIndex.Match nearest, PolylineIndex.Match roadMatch,
            double finishStartMeters, boolean connected, boolean arrivedFromApproach) {
        if (roadMatch.alongTrackMeters < finishStartMeters) {
            established = false;
            return connected && arrivedFromApproach && !recoveringAtStart ? roadMatch : nearest;
        }
        established = connected && (established || arrivedFromApproach);
        return established && nearest.alongTrackMeters < finishStartMeters ? roadMatch : nearest;
    }
}
