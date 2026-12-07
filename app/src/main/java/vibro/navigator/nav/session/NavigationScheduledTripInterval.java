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
            double distance, double positionUncertainty) {
        return distance > positionUncertainty && fitsEndpointSpeeds(previous, current, distance) ? distance : 0;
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

    static boolean supportsDetourReturnWithoutReliableSpeed(NavigationLocation previous, NavigationLocation current) {
        float approachSpeed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(previous);
        return approachSpeed > 0 && NavigationAcquisitionQuality.trustworthyNativeSpeedMps(current) == 0
                && hasChronologicalMeasurements(previous, current)
                && previous.distanceTo(current) <= approachSpeed * intervalSeconds(previous, current)
                        * MAX_CORROBORATING_RETURN_SPEED_FACTOR;
    }

    static boolean supportsContinuousMovement(NavigationLocation previous, NavigationLocation current,
            double distanceWithUncertaintyMeters) {
        float previousSpeed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(previous);
        float currentSpeed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(current);
        if (previousSpeed <= 0 || currentSpeed <= 0) {
            return false;
        }
        double meanEndpointSpeed = (previousSpeed + currentSpeed) / 2.0;
        double minimumDistanceMeters = meanEndpointSpeed * intervalSeconds(previous, current)
                * MIN_ENDPOINT_SPEED_FRACTION;
        return distanceWithUncertaintyMeters >= minimumDistanceMeters;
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
