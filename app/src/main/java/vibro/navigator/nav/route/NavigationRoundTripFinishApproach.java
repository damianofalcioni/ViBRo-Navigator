package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;

/** Preserves a connected terminal approach while independent arrival confirmation recovers. */
final class NavigationRoundTripFinishApproach {
    private static final long MAX_APPROACH_RECOVERY_GAP_MS = 65_000L;
    private static final double APPROACH_RECOVERY_MARGIN_METERS = 60.0;
    private static final double APPROACH_RECOVERY_TRAVEL_SECONDS = 15.0;
    private static final double MAX_COMPETING_POSITION_ADVANTAGE_METERS = 3.0;
    private static final double TERMINAL_DETOUR_ALLOWANCE_METERS = 15.0;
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
        var window = continuity.connectionWindow(fix);
        boolean connected = window != null && window.contains(roadMatch);
        boolean arrivedFromApproach = continuity.approachedFromBefore(finishStartMeters);
        double approachMargin = Math.max(APPROACH_RECOVERY_MARGIN_METERS,
                NavigationAcquisitionQuality.trustworthyNativeSpeedMps(fix) * APPROACH_RECOVERY_TRAVEL_SECONDS);
        double approachStart = finishStartMeters - approachMargin;
        var finish = recoveredFinish(index, fix, nearest, accuracyMeters, finishStartMeters, connected);
        if (finish != null) {
            return finish;
        }
        if (!overlapsEarlierApproach(index, fix, nearest, roadMatch, accuracyMeters, approachStart)) {
            updateApproach(index, fix, roadMatch, approachStart, window);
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
        var finish = recovering && recent
                ? projectTerminalGeometry(index, fix, nearest, accuracyMeters, finishStartMeters) : null;
        // Recovery can resolve an overlapping leg, not a separate earlier road which still fits better.
        return finish != null && finish.distanceToTrackMeters <= nearest.distanceToTrackMeters + 1.0 ? finish : null;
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

    private void updateApproach(PolylineIndex index, NavigationLocation fix, PolylineIndex.Match match,
            double approachStart, @Nullable ProgressWindow window) {
        if (match.alongTrackMeters < approachStart) {
            recovering = false;
            jumpedIntoApproach = false;
            lastTerminalApproachMs = -1;
        } else if (jumpedIntoApproach(window, match, approachStart)) {
            jumpedIntoApproach = true;
            lastTerminalApproachMs = -1;
        } else if (!jumpedIntoApproach && advancesOnApproach(window, match) && takesTerminalApproach(index, fix, match)) {
            recovering = false;
            lastTerminalApproachMs = fix.getElapsedRealtimeOrTimeMs();
        }
    }

    private static boolean advancesOnApproach(@Nullable ProgressWindow window, PolylineIndex.Match match) {
        return window != null && window.contains(match) && match.alongTrackMeters > window.anchor().alongTrackMeters + 0.5;
    }

    private static boolean jumpedIntoApproach(@Nullable ProgressWindow window, PolylineIndex.Match match, double start) {
        return window != null && window.anchor().alongTrackMeters < start && !window.contains(match);
    }

    private static boolean takesTerminalApproach(PolylineIndex index, NavigationLocation fix, PolylineIndex.Match match) {
        double end = index.totalLengthMeters();
        var destination = index.pointAtDistance(end);
        double direct = GeoMath.distanceMeters(fix.getLatitude(), fix.getLongitude(), destination.lat, destination.lon);
        // Staying on a street that passes the finish before a detour is not a terminal approach,
        // even at an exact crossing where both road projections are a perfect position fit.
        return end - match.alongTrackMeters <= direct + TERMINAL_DETOUR_ALLOWANCE_METERS;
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
