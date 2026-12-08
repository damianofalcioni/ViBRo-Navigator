package vibro.navigator.nav.session;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.location.NavigationLocation;

/** Checks progress across sparse fix pairs before committing their distance. */
final class NavigationTripSparsePositionCheck {
    private static final long WALKING_MAX_INTERVAL_MS = 15_000L;
    private static final double WALKING_UNCERTAINTY_FACTOR = 1.2;
    private static final double MIN_WALKING_LEG_FRACTION = 0.5;
    static final double MIN_WALKING_DIRECTNESS = 0.9;
    private static final double MAX_EXPECTED_PROGRESS_FACTOR = 1.2;
    private static final double COURSE_TOLERANCE_DEGREES = 45;
    private static final double WALKING_COURSE_TOLERANCE_DEGREES = 25;
    private final NavigationGpsBearingTrustPolicy bearingTrust = new NavigationGpsBearingTrustPolicy();

    boolean suspectsForwardOvershoot(NavigationLocation start, NavigationLocation end, double distance,
            double expectedTravel) {
        double excess = distance - expectedTravel;
        return expectedTravel > 0
                && distance > expectedTravel * MAX_EXPECTED_PROGRESS_FACTOR
                && excess <= NavigationScheduledTripInterval.positionUncertainty(start, end)
                && followsCourse(start, end);
    }

    boolean confirmsCorrection(NavigationLocation start, NavigationLocation overshoot, NavigationLocation current,
            double expectedTravelToOvershoot) {
        double followUpTravel = NavigationScheduledTripInterval.expectedTravelMeters(overshoot, current);
        double expectedTravel = expectedTravelToOvershoot + followUpTravel;
        double net = start.distanceTo(current);
        return current.getProviderAccuracy() < overshoot.getProviderAccuracy()
                && net < start.distanceTo(overshoot)
                && followsCourse(start, current)
                && agreesWithCourse(current, current.bearingTo(overshoot))
                && NavigationScheduledTripInterval.supportsContinuousMovement(net, expectedTravel)
                && net <= expectedTravel * MAX_EXPECTED_PROGRESS_FACTOR;
    }

    static boolean shouldPairWalkingInterval(NavigationLocation start, NavigationLocation end, double expectedTravel) {
        return expectedTravel <= WALKING_UNCERTAINTY_FACTOR
                * NavigationScheduledTripInterval.positionUncertainty(start, end);
    }

    boolean confirmsWalking(NavigationLocation start, NavigationLocation middle, NavigationLocation end,
            double net, double expectedTravel, double path) {
        return net > NavigationScheduledTripInterval.positionUncertainty(start, end)
                && net <= MAX_EXPECTED_PROGRESS_FACTOR * expectedTravel
                && NavigationScheduledTripInterval.supportsContinuousMovement(net, expectedTravel)
                && (net >= MIN_WALKING_DIRECTNESS * path || confirmsLateralScatter(start, middle, end));
    }

    private boolean confirmsLateralScatter(NavigationLocation start, NavigationLocation middle, NavigationLocation end) {
        double course = start.bearingTo(end);
        double firstLegAngle = GeoMath.angularDiffDegrees(course, start.bearingTo(middle));
        double sidewaysMeters = start.distanceTo(middle) * Math.sin(Math.toRadians(firstLegAngle));
        return middle.getProviderAccuracy() > Math.max(start.getProviderAccuracy(), end.getProviderAccuracy())
                && sidewaysMeters <= middle.getProviderAccuracy()
                && firstLegAngle < 90
                && GeoMath.angularDiffDegrees(course, middle.bearingTo(end)) < 90
                && agreesWithCourse(start, course, WALKING_COURSE_TOLERANCE_DEGREES)
                && agreesWithCourse(middle, course, WALKING_COURSE_TOLERANCE_DEGREES)
                && agreesWithCourse(end, course, WALKING_COURSE_TOLERANCE_DEGREES);
    }

    static boolean isPlausibleWalking(NavigationLocation previous, NavigationLocation current,
            double expectedTravel, double distance) {
        return expectedTravel > 0
                && Math.max(previous.getSpeed(), current.getSpeed()) <= NavigationScheduledTripInterval.MAX_WALKING_SPEED_MPS
                && current.getElapsedRealtimeMs() - previous.getElapsedRealtimeMs() <= WALKING_MAX_INTERVAL_MS
                && distance >= expectedTravel * MIN_WALKING_LEG_FRACTION
                && NavigationScheduledTripInterval.fitsEndpointSpeeds(previous, current, distance);
    }

    private boolean followsCourse(NavigationLocation start, NavigationLocation end) {
        double bearing = start.bearingTo(end);
        return agreesWithCourse(start, bearing) && agreesWithCourse(end, bearing);
    }

    private boolean agreesWithCourse(NavigationLocation location, double bearing) {
        return agreesWithCourse(location, bearing, COURSE_TOLERANCE_DEGREES);
    }

    private boolean agreesWithCourse(NavigationLocation location, double bearing, double toleranceDegrees) {
        Double course = bearingTrust.trustedBearingDegrees(location,
                NavigationAcquisitionQuality.trustworthyNativeSpeedMps(location));
        return course != null && GeoMath.angularDiffDegrees(course, bearing) <= toleranceDegrees;
    }
}
