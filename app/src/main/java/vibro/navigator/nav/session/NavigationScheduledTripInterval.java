package vibro.navigator.nav.session;

import java.util.Objects;

import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.location.NavigationLocation;

final class NavigationScheduledTripInterval {
    private static final long MAX_INTERVAL_MS = 60_000L;
    private static final long FIX_SLACK_MS = 5_000L;
    private static final double MIN_ENDPOINT_SPEED_FRACTION = 0.8;
    private static final double MAX_ENDPOINT_SPEED_FACTOR = 1.5;
    private static final double MAX_CORROBORATING_RETURN_SPEED_FACTOR = 1.2;
    private static final long MAX_UNEXPLAINED_MOVEMENT_MS = 3_000L;
    static final double MAX_WALKING_SPEED_MPS = 3.0;

    private NavigationScheduledTripInterval() { }

    static boolean matchesCadence(NavigationLocation previous, NavigationLocation current,
            long receiptGapMs, long expectedIntervalMs) {
        long gapLimitMs = Math.min(expectedIntervalMs, MAX_INTERVAL_MS) + FIX_SLACK_MS;
        long measurementGapMs = current.getElapsedRealtimeMs() - previous.getElapsedRealtimeMs();
        return expectedIntervalMs > 0 && hasChronologicalMeasurements(previous, current)
                && measurementGapMs <= gapLimitMs && receiptGapMs <= gapLimitMs;
    }

    static boolean hasChronologicalMeasurements(NavigationLocation previous, NavigationLocation current) {
        long previousMeasurementMs = previous.getElapsedRealtimeMs();
        return previousMeasurementMs >= 0 && current.getElapsedRealtimeMs() > previousMeasurementMs
                && Objects.equals(previous.getProvider(), current.getProvider());
    }

    static double supportedDistance(NavigationLocation previous, NavigationLocation current,
            double distance, float priorPositionSpeedMps) {
        return distance > positionUncertainty(previous, current)
                && fitsSparseSpeed(previous, current, distance, priorPositionSpeedMps) ? distance : 0;
    }

    static double positionUncertainty(NavigationLocation previous, NavigationLocation current) {
        return (double) previous.getProviderAccuracy() + current.getProviderAccuracy();
    }

    static boolean supportsSpeedlessWalkingLeg(NavigationLocation previous, NavigationLocation current, double distance) {
        return !previous.hasSpeed() && !current.hasSpeed()
                && distance > positionUncertainty(previous, current)
                && distance <= MAX_WALKING_SPEED_MPS * intervalSeconds(previous, current);
    }

    private static boolean fitsSparseSpeed(NavigationLocation previous, NavigationLocation current,
            double distance, float priorPositionSpeedMps) {
        double endpointDistance = maximumEndpointTravelMeters(previous, current);
        if (endpointDistance > 0) {
            return distance <= endpointDistance * MAX_ENDPOINT_SPEED_FACTOR;
        }
        double limitMps = Float.isFinite(priorPositionSpeedMps) && priorPositionSpeedMps > 0
                ? Math.min(MAX_WALKING_SPEED_MPS, priorPositionSpeedMps * MAX_ENDPOINT_SPEED_FACTOR)
                : MAX_WALKING_SPEED_MPS;
        return distance <= limitMps * intervalSeconds(previous, current);
    }

    static boolean fitsEndpointSpeeds(NavigationLocation previous, NavigationLocation current, double distance) {
        // A reported speed can reject an excessive connector even without a speed accuracy reading.
        double endpointDistance = maximumEndpointTravelMeters(previous, current);
        return endpointDistance <= 0 || distance <= endpointDistance * MAX_ENDPOINT_SPEED_FACTOR;
    }

    static boolean supportsDetourConnector(NavigationLocation previous, NavigationLocation current) {
        double distance = previous.distanceTo(current);
        return hasChronologicalMeasurements(previous, current)
                && supportsContinuousMovement(previous, current, distance)
                && distance <= maximumEndpointTravelMeters(previous, current) * MAX_CORROBORATING_RETURN_SPEED_FACTOR;
    }

    static boolean supportsDetourReturnByPosition(NavigationLocation previous, NavigationLocation current) {
        float approachSpeed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(previous);
        float returnSpeed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(current);
        return approachSpeed > 0
                && hasChronologicalMeasurements(previous, current)
                && previous.distanceTo(current) <= Math.max(approachSpeed, returnSpeed) * intervalSeconds(previous, current)
                        * MAX_CORROBORATING_RETURN_SPEED_FACTOR;
    }

    static boolean supportsContinuousMovement(NavigationLocation previous, NavigationLocation current,
            double distanceMeters) {
        return supportsContinuousMovement(distanceMeters, expectedTravelMeters(previous, current));
    }

    static boolean supportsContinuousMovement(double distanceMeters, double expectedTravelMeters) {
        return expectedTravelMeters > 0 && distanceMeters >= expectedTravelMeters * MIN_ENDPOINT_SPEED_FRACTION;
    }

    static boolean supportsScheduledMovement(double distanceMeters, double expectedTravelMeters, long elapsedMs) {
        // A percentage alone accepts increasingly long progress shortfalls at sparse cadences.
        return supportsContinuousMovement(distanceMeters, expectedTravelMeters)
                && (expectedTravelMeters - distanceMeters) * elapsedMs
                        <= expectedTravelMeters * MAX_UNEXPLAINED_MOVEMENT_MS;
    }

    static double expectedTravelMeters(NavigationLocation previous, NavigationLocation current) {
        float previousSpeed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(previous);
        float currentSpeed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(current);
        if (previousSpeed <= 0 || currentSpeed <= 0) {
            return 0;
        }
        double meanEndpointSpeed = (previousSpeed + currentSpeed) / 2.0;
        return meanEndpointSpeed * intervalSeconds(previous, current);
    }

    private static double intervalSeconds(NavigationLocation previous, NavigationLocation current) {
        return (current.getElapsedRealtimeMs() - previous.getElapsedRealtimeMs()) / 1_000.0;
    }

    private static double maximumEndpointTravelMeters(NavigationLocation previous, NavigationLocation current) {
        return Math.max(reportedSpeedMps(previous), reportedSpeedMps(current)) * intervalSeconds(previous, current);
    }

    private static float reportedSpeedMps(NavigationLocation location) {
        float speed = location.getSpeed();
        return location.hasSpeed() && Float.isFinite(speed) ? Math.max(0, speed) : 0;
    }
}
