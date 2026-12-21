package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationArrivalConfirmation;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.ProgressWindow;
import vibro.navigator.nav.route.NavigationRouteMatchContinuity.SegmentBounds;

/** Separates real position corrections from isolated projection jumps at a crossing or fold. */
final class NavigationRoadMatchRecovery {
    private static final long EVIDENCE_WINDOW_MS = NavigationRouteProgressTracker.MAX_DIRECTION_PROGRESS_SAMPLE_AGE_MS;
    // A walking rider can spend several fixes inside the overlap before the position is corrected.
    private static final long DISPLACED_LEG_WINDOW_MS = 3 * EVIDENCE_WINDOW_MS;
    private static final float MAX_ACCURACY_METERS = 12.0f;
    private static final double CLEAR_POSITION_ADVANTAGE_METERS = 3.0;
    private static final double ALIGNED_DEGREES = 30.0;
    private static final double MIN_COURSE_ADVANTAGE_DEGREES = 15.0;
    private static final double MIN_PROJECTION_PROGRESS_METERS = 2.0;
    @Nullable private Observation displaced;
    @Nullable private Observation candidate;
    private final NavigationOpposingRoadEvidence opposing = new NavigationOpposingRoadEvidence();
    private boolean restoredDisplacedLeg;
    private boolean verifyingRecovery;

    void reset() {
        displaced = null;
        candidate = null;
        opposing.reset();
        restoredDisplacedLeg = false;
        verifyingRecovery = false;
    }

    void rememberIfDisplaced(@Nullable NavigationLocation fix, @Nullable PolylineIndex.Match match, double speedMps,
            boolean lostConnection) {
        if (lostConnection && !restoredDisplacedLeg) {
            displaced = new Observation(fix, match, speedMps);
        }
    }

    boolean shouldReanchor(NavigationLocation fix, PolylineIndex.Match nearest, PolylineIndex.Match local,
            float accuracy, @Nullable Double course) {
        restoredDisplacedLeg = false;
        if (nearest == local || !hasUsableProjection(fix, nearest, accuracy)) {
            candidate = null;
            opposing.clearCandidate();
            return false;
        }
        boolean precise = accuracy <= MAX_ACCURACY_METERS;
        boolean backward = opposing.corroborates(fix, nearest, local, course, accuracy, MAX_ACCURACY_METERS);
        boolean forward = precise && recoverForward(fix, nearest, local, course, accuracy);
        boolean recovered = backward || forward;
        candidate = nextForwardCandidate(fix, nearest, recovered, precise);
        return recovered;
    }

    private boolean recoverForward(NavigationLocation fix, PolylineIndex.Match nearest, PolylineIndex.Match local,
            @Nullable Double course, float accuracy) {
        restoredDisplacedLeg = recoversDisplacedLeg(fix, nearest, course, accuracy);
        if (restoredDisplacedLeg) {
            displaced = null;
            return true;
        }
        return favorsParallelRoad(nearest, local) || corroboratesForwardProjection(fix, nearest, local, course);
    }

    @Nullable
    private static Observation nextForwardCandidate(NavigationLocation fix, PolylineIndex.Match nearest,
            boolean recovered, boolean precise) {
        return recovered || !precise ? null : new Observation(new NavigationLocation(fix), nearest, 0.0);
    }

    void checkForCompetingLeg(PolylineIndex index, NavigationLocation fix, PolylineIndex.Match resolved,
            SegmentBounds bounds, float accuracy, @Nullable NavigationLocation raw, @Nullable Double course) {
        opposing.updateBearingSupport(index, fix, raw, resolved, course);
        verifyingRecovery = opposing.isVerifying() || NavigationOpposingRoadEvidence.hasNearbyOpposingRoad(index, raw, resolved,
                bounds, accuracy);
        if (verifyingRecovery || displaced == null || !NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracy)) {
            return;
        }
        double nearby = Math.min(MAX_ACCURACY_METERS, accuracy + CLEAR_POSITION_ADVANTAGE_METERS);
        var reach = displaced.window(fix, nearby, DISPLACED_LEG_WINDOW_MS);
        if (reach != null && !reach.contains(resolved)) {
            var position = new LatLon(fix.getLatitude(), fix.getLongitude());
            verifyingRecovery = reach.retainLocalMatch(index, position, resolved, bounds, nearby) != resolved;
        }
    }

    double bearingAccuracy(double filteredAccuracy) {
        return opposing.bearingAccuracy(filteredAccuracy);
    }

    long verificationDeadline(long deadlineMs, long nowMs, boolean bearingPending) {
        return verifyingRecovery || bearingPending ? Math.max(deadlineMs, nowMs) : deadlineMs;
    }

    private static boolean favorsParallelRoad(PolylineIndex.Match nearest, PolylineIndex.Match local) {
        // A lateral correction can briefly skew the inferred course on parallel roads.
        return GeoMath.angularDiffDegrees(nearest.segmentBearingDegrees, local.segmentBearingDegrees) <= ALIGNED_DEGREES
                && local.distanceToTrackMeters - nearest.distanceToTrackMeters > CLEAR_POSITION_ADVANTAGE_METERS;
    }

    private boolean recoversDisplacedLeg(NavigationLocation fix, PolylineIndex.Match nearest,
            @Nullable Double course, float accuracy) {
        if (displaced == null || nearest.alongTrackMeters <= displaced.match.alongTrackMeters
                || (course != null && !NavigationRouteBearingAmbiguity.headingMatches(course, nearest.segmentBearingDegrees))) {
            return false;
        }
        // This is a return to a previously observed path, not evidence for a new leg.
        var reach = displaced.window(fix, accuracy * 2.0, DISPLACED_LEG_WINDOW_MS);
        return reach != null && reach.contains(nearest);
    }

    private boolean corroboratesForwardProjection(NavigationLocation fix, PolylineIndex.Match nearest,
            PolylineIndex.Match local, @Nullable Double course) {
        double advantage = local.distanceToTrackMeters - nearest.distanceToTrackMeters;
        if (candidate == null || course == null || advantage <= 1.0) {
            return false;
        }
        var reach = candidate.window(fix, CLEAR_POSITION_ADVANTAGE_METERS, EVIDENCE_WINDOW_MS);
        if (reach == null || !reach.contains(nearest)) {
            return false;
        }
        double progress = nearest.alongTrackMeters - candidate.match.alongTrackMeters;
        return progress >= MIN_PROJECTION_PROGRESS_METERS && courseFavors(nearest, local, course);
    }

    private static boolean courseFavors(PolylineIndex.Match nearest, PolylineIndex.Match local, double course) {
        double alignment = GeoMath.angularDiffDegrees(course, nearest.segmentBearingDegrees);
        return alignment <= ALIGNED_DEGREES
                && GeoMath.angularDiffDegrees(course, local.segmentBearingDegrees) >= alignment + MIN_COURSE_ADVANTAGE_DEGREES;
    }

    private static boolean hasUsableProjection(NavigationLocation fix, PolylineIndex.Match match, float accuracy) {
        return NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracy)
                && match.distanceToTrackMeters <= Math.min(CLEAR_POSITION_ADVANTAGE_METERS, accuracy / 2.0);
    }

    private record Observation(NavigationLocation fix, PolylineIndex.Match match, double speedMps) {
        @Nullable ProgressWindow window(NavigationLocation next, double allowance, long gapMs) {
            return ProgressWindow.between(fix, match, next, allowance, gapMs, speedMps);
        }
    }
}
