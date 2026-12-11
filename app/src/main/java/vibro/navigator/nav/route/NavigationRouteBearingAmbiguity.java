package vibro.navigator.nav.route;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.geo.LatLon;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker.DirectionAssessment;
import vibro.navigator.nav.guidance.NavigationRouteProgressTracker.DirectionStatus;
import vibro.navigator.nav.location.NavigationLocation;

/** Keeps a jump between nearby legs from independently confirming wrong-way travel. */
public final class NavigationRouteBearingAmbiguity {
    private static final double MAX_ALTERNATE_ROUTE_DISTANCE_METERS = 80.0;
    private static final double MIN_ALTERNATE_ROUTE_DISTANCE_METERS = 8.0;
    private static final double MAX_GPS_ALLOWANCE_METERS = 12.0;
    private static final double MATCH_POSITION_SLACK_METERS = 3.0;
    private static final double FORWARD_BEARING_TOLERANCE_DEGREES = 60.0;

    private NavigationRouteBearingAmbiguity() { }

    public static DirectionAssessment resolve(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match match, double accuracy, @Nullable Double actualBearing, DirectionAssessment direction) {
        if (direction.status != DirectionStatus.BACKWARD || actualBearing == null) {
            return direction;
        }
        double allowance = Math.min(MAX_GPS_ALLOWANCE_METERS, Math.max(5.0, accuracy + MATCH_POSITION_SLACK_METERS));
        if (match.distanceToTrackMeters <= allowance && supportsForwardTravel(route, index, fix, match,
                actualBearing, allowance)) {
            return DirectionAssessment.unknown();
        }
        return direction;
    }

    private static boolean supportsForwardTravel(GeoJsonRoute route, PolylineIndex index, NavigationLocation fix,
            PolylineIndex.Match match, double actualBearing, double allowance) {
        if (headingMatches(actualBearing, match.segmentBearingDegrees)) {
            return true;
        }
        double start = match.alongTrackMeters - MAX_ALTERNATE_ROUTE_DISTANCE_METERS;
        double end = match.alongTrackMeters + MAX_ALTERNATE_ROUTE_DISTANCE_METERS;
        int first = match.segmentIndex;
        while (first > 0 && index.distanceAtPointIndex(first) > start) {
            first--;
        }
        var position = new LatLon(fix.getLatitude(), fix.getLongitude());
        for (int i = first; i < route.track.size() - 1 && index.distanceAtPointIndex(i) <= end; i++) {
            var alternative = index.findBestMatchInRange(position, i, i);
            if (isPlausibleForwardLeg(alternative, match, actualBearing, allowance)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPlausibleForwardLeg(@Nullable PolylineIndex.Match alternative, PolylineIndex.Match match,
            double actualBearing, double allowance) {
        return alternative != null && alternative.distanceToTrackMeters <= allowance
                && alternative.distanceToTrackMeters <= match.distanceToTrackMeters + MATCH_POSITION_SLACK_METERS
                && isNearbyAlongRoute(alternative, match)
                && !headingMatches(alternative.segmentBearingDegrees, match.segmentBearingDegrees)
                && headingMatches(actualBearing, alternative.segmentBearingDegrees);
    }

    private static boolean isNearbyAlongRoute(PolylineIndex.Match alternative, PolylineIndex.Match match) {
        double separation = Math.abs(alternative.alongTrackMeters - match.alongTrackMeters);
        return separation >= MIN_ALTERNATE_ROUTE_DISTANCE_METERS && separation <= MAX_ALTERNATE_ROUTE_DISTANCE_METERS;
    }

    private static boolean headingMatches(double first, double second) {
        return GeoMath.angularDiffDegrees(first, second) <= FORWARD_BEARING_TOLERANCE_DEGREES;
    }
}
