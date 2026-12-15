package vibro.navigator.nav.route;

import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Qualifies a retained finish match only after continuous travel into the terminal window. */
final class NavigationRoundTripFinishApproach {
    private boolean established;

    void reset() {
        established = false;
    }

    PolylineIndex.Match arrivalMatch(NavigationRouteMatchContinuity continuity, NavigationLocation fix,
            PolylineIndex.Match nearest, PolylineIndex.Match roadMatch, float accuracyMeters, long nowMs,
            double finishStartMeters) {
        if (!NavigationMotionState.isFresh(fix.getElapsedRealtimeOrTimeMs(), nowMs)
                || !NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracyMeters)) {
            reset();
            return nearest;
        }
        boolean connected = continuity.connectsToPreviousMatch(fix, roadMatch);
        boolean arrivedFromApproach = continuity.approachedFromBefore(finishStartMeters);
        return resolveFinishMatch(nearest, roadMatch, finishStartMeters, connected, arrivedFromApproach);
    }

    private PolylineIndex.Match resolveFinishMatch(PolylineIndex.Match nearest, PolylineIndex.Match roadMatch,
            double finishStartMeters, boolean connected, boolean arrivedFromApproach) {
        if (roadMatch.alongTrackMeters < finishStartMeters) {
            reset();
            return connected && arrivedFromApproach ? roadMatch : nearest;
        }
        established = connected && (established || arrivedFromApproach);
        return established && nearest.alongTrackMeters < finishStartMeters ? roadMatch : nearest;
    }
}
