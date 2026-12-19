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
    private static final double MAX_COMPETING_POSITION_ADVANTAGE_METERS = 3.0;
    private boolean established;
    private boolean jumpedIntoApproach;
    private boolean recovering;
    private long lastTerminalApproachMs = -1;

    void reset() {
        lastTerminalApproachMs = -1;
        jumpedIntoApproach = false;
        interrupt();
    }

    void interrupt() {
        established = false;
        recovering = lastTerminalApproachMs >= 0;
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
        double approachMargin = Math.max(APPROACH_RECOVERY_MARGIN_METERS,
                NavigationAcquisitionQuality.trustworthyNativeSpeedMps(fix) * APPROACH_RECOVERY_TRAVEL_SECONDS);
        double approachStart = finishStartMeters - approachMargin;
        var finish = recoveredFinish(index, fix, nearest, accuracyMeters, finishStartMeters, connected);
        if (finish != null) {
            if (connected && roadMatch.alongTrackMeters >= approachStart) {
                lastTerminalApproachMs = fix.getElapsedRealtimeOrTimeMs();
            }
            return finish;
        }
        if (!overlapsEarlierApproach(index, fix, nearest, roadMatch, accuracyMeters, approachStart)) {
            updateApproach(continuity, fix, roadMatch, approachStart, connected);
        }
        return resolveFinishMatch(nearest, roadMatch, finishStartMeters, connected, arrivedFromApproach);
    }

    @Nullable
    private PolylineIndex.Match recoveredFinish(PolylineIndex index, NavigationLocation fix, PolylineIndex.Match nearest,
            float accuracyMeters, double finishStartMeters, boolean connected) {
        boolean recent = hasRecentApproach(fix.getElapsedRealtimeOrTimeMs());
        // Recent approach distance alone is not recovery evidence. A continuous fix on the
        // earlier road must not inherit the finish just because the two roads pass nearby.
        recovering |= !connected && recent;
        return recovering && recent ? projectTerminalGeometry(index, fix, nearest, accuracyMeters, finishStartMeters)
                : null;
    }

    private boolean overlapsEarlierApproach(PolylineIndex index, NavigationLocation fix, PolylineIndex.Match nearest,
            PolylineIndex.Match roadMatch, float accuracyMeters, double approachStart) {
        // A provider can re-anchor a rider who is still stopped on the shared approach road,
        // before any of the last 25 m can be reached. Keep the original deadline in that case.
        return hasRecentApproach(fix.getElapsedRealtimeOrTimeMs()) && roadMatch.alongTrackMeters < approachStart
                && projectTerminalGeometry(index, fix, nearest, accuracyMeters, approachStart) != null;
    }

    @Nullable
    private static PolylineIndex.Match projectTerminalGeometry(PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match nearest, float accuracyMeters, double startMeters) {
        var position = new LatLon(fix.getLatitude(), fix.getLongitude());
        var finish = index.matchAtOrAfterDistance(position, startMeters);
        return finish != null && competesWithNearest(finish, nearest)
                && finish.distanceToTrackMeters <= NavigationArrivalConfirmation.radiusMeters(accuracyMeters)
                ? finish : null;
    }

    private static boolean competesWithNearest(PolylineIndex.Match finish, PolylineIndex.Match nearest) {
        return finish.distanceToTrackMeters <= nearest.distanceToTrackMeters + MAX_COMPETING_POSITION_ADVANTAGE_METERS;
    }

    private void updateApproach(NavigationRouteMatchContinuity continuity, NavigationLocation fix,
            PolylineIndex.Match match, double approachStart, boolean connected) {
        if (match.alongTrackMeters < approachStart) {
            recovering = false;
            jumpedIntoApproach = false;
            lastTerminalApproachMs = -1;
        } else if (continuity.jumpedIntoApproach(fix, match, approachStart)) {
            jumpedIntoApproach = true;
            lastTerminalApproachMs = -1;
        } else if (connected && !jumpedIntoApproach) {
            recovering = false;
            lastTerminalApproachMs = fix.getElapsedRealtimeOrTimeMs();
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
        established = connected && !jumpedIntoApproach && (established || arrivedFromApproach);
        return established && nearest.alongTrackMeters < finishStartMeters && competesWithNearest(roadMatch, nearest)
                ? roadMatch : nearest;
    }
}
