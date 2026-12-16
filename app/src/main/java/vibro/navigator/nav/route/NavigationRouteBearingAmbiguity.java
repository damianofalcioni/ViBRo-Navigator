package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker.DirectionAssessment;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker.DirectionStatus;
import vibro.navigator.nav.location.NavigationLocation;

/** Keeps a jump between nearby legs from independently confirming wrong-way travel. */
public final class NavigationRouteBearingAmbiguity {
    private static final double MAX_ALTERNATE_ROUTE_DISTANCE_METERS = 80.0;
    private static final double MIN_ALTERNATE_ROUTE_DISTANCE_METERS = 8.0;
    private static final double MAX_GPS_ALLOWANCE_METERS = 12.0;
    private static final double MATCH_POSITION_SLACK_METERS = 3.0;
    private static final double OPPOSING_COURSE_POSITION_SLACK_METERS = 2.0;
    private static final double SAME_LEG_REVERSAL_POSITION_SLACK_METERS = 1.0;
    private static final double STRONG_COURSE_POSITION_ADVANTAGE_METERS = 1.0;
    private static final double STRONG_COURSE_ALIGNMENT_DEGREES = 30.0;
    private static final double REVERSE_COURSE_DEGREES = 135.0;
    private static final double FORWARD_BEARING_TOLERANCE_DEGREES = 60.0;

    private NavigationRouteBearingAmbiguity() { }

    public static DirectionAssessment resolve(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match match, double accuracy, @Nullable Double actualBearing, DirectionAssessment direction,
            NavigationRouteMatchContinuity continuity) {
        return resolve(index, fix, match, accuracy, actualBearing, direction, continuity, route.track.size() - 2);
    }

    public static DirectionAssessment resolve(PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match match, double accuracy, @Nullable Double actualBearing, DirectionAssessment direction,
            NavigationRouteMatchContinuity continuity, int lastEligibleSegment) {
        if (direction.status != DirectionStatus.BACKWARD || actualBearing == null) {
            return direction;
        }
        double allowance = Math.min(MAX_GPS_ALLOWANCE_METERS, Math.max(5.0, accuracy + MATCH_POSITION_SLACK_METERS));
        var window = continuity.recentProgressWindow(fix, allowance,
                NavigationRouteProgressTracker.MAX_DIRECTION_PROGRESS_SAMPLE_AGE_MS);
        if (match.distanceToTrackMeters <= allowance && supportsForwardTravel(index, fix, match,
                actualBearing, allowance, window, lastEligibleSegment)) {
            return DirectionAssessment.unknown();
        }
        return direction;
    }

    private static boolean supportsForwardTravel(PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match match, double actualBearing, double allowance,
            @Nullable NavigationRouteMatchContinuity.ProgressWindow window, int lastEligibleSegment) {
        if (headingMatches(actualBearing, match.segmentBearingDegrees)) {
            return true;
        }
        if (window == null) {
            return false;
        }
        return hasPlausibleForwardLeg(index, fix, match, actualBearing, allowance, window, lastEligibleSegment);
    }

    private static boolean hasPlausibleForwardLeg(PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match match, double actualBearing, double allowance,
            NavigationRouteMatchContinuity.ProgressWindow window, int lastEligibleSegment) {
        double start = match.alongTrackMeters - MAX_ALTERNATE_ROUTE_DISTANCE_METERS;
        double end = match.alongTrackMeters + MAX_ALTERNATE_ROUTE_DISTANCE_METERS;
        int first = match.segmentIndex;
        while (first > 0 && index.distanceAtPointIndex(first) > start) {
            first--;
        }
        var position = new LatLon(fix.getLatitude(), fix.getLongitude());
        // A genuine reversal can bring a farther opposite leg into the expanding travel window.
        // Require stronger position evidence for that alternate than for a bend in the trusted course.
        boolean reversesTrustedCourse = GeoMath.angularDiffDegrees(actualBearing,
                window.anchor().segmentBearingDegrees) >= REVERSE_COURSE_DEGREES;
        boolean retracesTrustedLeg = reversesTrustedCourse
                && headingMatches(match.segmentBearingDegrees, window.anchor().segmentBearingDegrees);
        double positionSlack = alternativePositionSlack(reversesTrustedCourse, retracesTrustedLeg);
        double maximumDistance = Math.min(allowance, match.distanceToTrackMeters + positionSlack);
        for (int i = first; i <= lastEligibleSegment && index.distanceAtPointIndex(i) <= end; i++) {
            var alternative = index.findBestMatchInRange(position, i, i);
            if (isPlausibleForwardLeg(alternative, match, actualBearing, maximumDistance, window,
                    retracesTrustedLeg)) {
                return true;
            }
        }
        return false;
    }

    private static double alternativePositionSlack(boolean reversesTrustedCourse, boolean retracesTrustedLeg) {
        if (retracesTrustedLeg) {
            return SAME_LEG_REVERSAL_POSITION_SLACK_METERS;
        }
        return reversesTrustedCourse ? OPPOSING_COURSE_POSITION_SLACK_METERS : MATCH_POSITION_SLACK_METERS;
    }

    private static boolean isPlausibleForwardLeg(@Nullable PolylineIndex.Match alternative, PolylineIndex.Match match,
            double actualBearing, double maximumDistance, NavigationRouteMatchContinuity.ProgressWindow window,
            boolean retracesTrustedLeg) {
        return alternative != null && alternative.distanceToTrackMeters <= maximumDistance
                && window.contains(alternative)
                // An earlier leg cannot explain forward travel after a reversal on the same road.
                && (!retracesTrustedLeg || alternative.alongTrackMeters >= window.anchor().alongTrackMeters)
                && isNearbyAlongRoute(alternative, match)
                && !headingMatches(alternative.segmentBearingDegrees, match.segmentBearingDegrees)
                && courseSupportsAlternative(actualBearing, match, alternative);
    }

    private static boolean courseSupportsAlternative(double course, PolylineIndex.Match match,
            PolylineIndex.Match alternative) {
        // A course directly back down the matched road is stronger evidence than a loose
        // heading agreement with another leg at a sharp bend.
        double opposition = GeoMath.angularDiffDegrees(course, match.segmentBearingDegrees);
        double tolerance = opposition >= 180.0 - STRONG_COURSE_ALIGNMENT_DEGREES
                ? STRONG_COURSE_ALIGNMENT_DEGREES : FORWARD_BEARING_TOLERANCE_DEGREES;
        return GeoMath.angularDiffDegrees(course, alternative.segmentBearingDegrees) <= tolerance;
    }
    private static boolean isNearbyAlongRoute(PolylineIndex.Match alternative, PolylineIndex.Match match) {
        double separation = Math.abs(alternative.alongTrackMeters - match.alongTrackMeters);
        return separation >= MIN_ALTERNATE_ROUTE_DISTANCE_METERS && separation <= MAX_ALTERNATE_ROUTE_DISTANCE_METERS;
    }

    static boolean headingMatches(double first, double second) {
        return GeoMath.angularDiffDegrees(first, second) <= FORWARD_BEARING_TOLERANCE_DEGREES;
    }

    static boolean courseFavorsNearest(PolylineIndex.Match nearest, PolylineIndex.Match local,
            @Nullable Double actualBearing) {
        if (nearest == local || actualBearing == null) {
            return false;
        }
        double opposition = GeoMath.angularDiffDegrees(actualBearing, local.segmentBearingDegrees);
        double alignment = GeoMath.angularDiffDegrees(actualBearing, nearest.segmentBearingDegrees);
        boolean strongCourse = opposition >= REVERSE_COURSE_DEGREES && alignment <= STRONG_COURSE_ALIGNMENT_DEGREES;
        double advantage = strongCourse ? STRONG_COURSE_POSITION_ADVANTAGE_METERS : MATCH_POSITION_SLACK_METERS;
        if (nearest.distanceToTrackMeters + advantage >= local.distanceToTrackMeters) {
            return false;
        }
        return alignment <= FORWARD_BEARING_TOLERANCE_DEGREES && opposition >= 90.0;
    }

    static boolean hasClearCoDirectedProjection(PolylineIndex.Match nearest, PolylineIndex.Match local,
            float accuracyMeters) {
        // A position correction between parallel legs can temporarily skew the inferred course.
        return accuracyMeters <= MAX_GPS_ALLOWANCE_METERS
                && nearest.distanceToTrackMeters <= Math.min(MATCH_POSITION_SLACK_METERS, accuracyMeters / 2.0)
                && nearest.distanceToTrackMeters + MATCH_POSITION_SLACK_METERS < local.distanceToTrackMeters
                && GeoMath.angularDiffDegrees(nearest.segmentBearingDegrees, local.segmentBearingDegrees)
                        <= STRONG_COURSE_ALIGNMENT_DEGREES;
    }
}
