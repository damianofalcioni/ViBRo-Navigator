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
    private static final double MAX_ACCURACY_METERS = 12.0;
    private static final double CLEAR_POSITION_ADVANTAGE_METERS = 3.0;
    private static final double ALIGNED_DEGREES = 30.0;
    private static final double REVERSED_DEGREES = 135.0;
    private static final double MIN_COURSE_ADVANTAGE_DEGREES = 15.0;
    private static final double MIN_PROJECTION_PROGRESS_METERS = 2.0;
    @Nullable private Observation displaced;
    @Nullable private Observation candidate;
    @Nullable private Observation backwardAnchor;
    private boolean restoredDisplacedLeg;
    private boolean verifyingRecovery;

    void reset() {
        displaced = null;
        candidate = null;
        backwardAnchor = null;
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
        if (nearest == local || !hasPreciseProjection(fix, nearest, accuracy)) {
            candidate = null;
            backwardAnchor = null;
            return false;
        }
        restoredDisplacedLeg = recoversDisplacedLeg(fix, nearest, course, accuracy);
        boolean recovered = restoredDisplacedLeg || favorsParallelRoad(nearest, local)
                || corroboratesForwardProjection(fix, nearest, local, course)
                || corroboratesBackwardProjection(fix, nearest, local, course);
        if (restoredDisplacedLeg) {
            displaced = null;
        }
        candidate = recovered ? null : new Observation(new NavigationLocation(fix), nearest, 0.0);
        if (recovered) {
            backwardAnchor = null;
        }
        return recovered;
    }

    void checkForCompetingLeg(PolylineIndex index, NavigationLocation fix, PolylineIndex.Match resolved,
            SegmentBounds bounds, float accuracy) {
        verifyingRecovery = false;
        if (displaced == null || !NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracy)) {
            return;
        }
        double nearby = Math.min(MAX_ACCURACY_METERS, accuracy + CLEAR_POSITION_ADVANTAGE_METERS);
        var reach = displaced.window(fix, nearby, DISPLACED_LEG_WINDOW_MS);
        if (reach != null && !reach.contains(resolved)) {
            var position = new LatLon(fix.getLatitude(), fix.getLongitude());
            verifyingRecovery = reach.retainLocalMatch(index, position, resolved, bounds, nearby) != resolved;
        }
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

    private boolean corroboratesBackwardProjection(NavigationLocation fix, PolylineIndex.Match nearest,
            PolylineIndex.Match local, @Nullable Double course) {
        if (!favorsOpposingRoad(nearest, local, course)) {
            backwardAnchor = null;
            return false;
        }
        // Retain a reachable anchor so slow travel can accumulate across several rapid fixes.
        var reach = backwardAnchor == null ? null : backwardAnchor.window(fix, CLEAR_POSITION_ADVANTAGE_METERS,
                EVIDENCE_WINDOW_MS);
        if (reach == null || !reach.contains(nearest) || nearest.alongTrackMeters > reach.anchor().alongTrackMeters) {
            backwardAnchor = new Observation(new NavigationLocation(fix), nearest, 0.0);
            return false;
        }
        return reach.anchor().alongTrackMeters - nearest.alongTrackMeters >= MIN_PROJECTION_PROGRESS_METERS;
    }

    private static boolean favorsOpposingRoad(PolylineIndex.Match nearest, PolylineIndex.Match local,
            @Nullable Double course) {
        // At a parallel fork or loop the apparent forward leg can be across the road.
        // Backward progress and bearing mismatch are still required after re-anchoring.
        return course != null && local.distanceToTrackMeters - nearest.distanceToTrackMeters > CLEAR_POSITION_ADVANTAGE_METERS
                && GeoMath.angularDiffDegrees(course, nearest.segmentBearingDegrees) >= REVERSED_DEGREES
                && GeoMath.angularDiffDegrees(course, local.segmentBearingDegrees) <= ALIGNED_DEGREES;
    }

    private static boolean courseFavors(PolylineIndex.Match nearest, PolylineIndex.Match local, double course) {
        double alignment = GeoMath.angularDiffDegrees(course, nearest.segmentBearingDegrees);
        return alignment <= ALIGNED_DEGREES
                && GeoMath.angularDiffDegrees(course, local.segmentBearingDegrees) >= alignment + MIN_COURSE_ADVANTAGE_DEGREES;
    }

    private static boolean hasPreciseProjection(NavigationLocation fix, PolylineIndex.Match match, float accuracy) {
        return NavigationArrivalConfirmation.hasUsableAccuracy(fix, accuracy) && accuracy <= MAX_ACCURACY_METERS
                && match.distanceToTrackMeters <= Math.min(CLEAR_POSITION_ADVANTAGE_METERS, accuracy / 2.0);
    }

    private record Observation(NavigationLocation fix, PolylineIndex.Match match, double speedMps) {
        @Nullable ProgressWindow window(NavigationLocation next, double allowance, long gapMs) {
            return ProgressWindow.between(fix, match, next, allowance, gapMs, speedMps);
        }
    }
}
