package vibro.navigator.nav.session;

import java.util.Objects;

import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.location.NavigationLocation;

final class NavigationScheduledTripInterval {
    private static final long MAX_INTERVAL_MS = 60_000L;
    private static final long FIX_SLACK_MS = 5_000L;
    private static final double MIN_ENDPOINT_SPEED_FRACTION = 0.5;
    private static final double MAX_ENDPOINT_SPEED_FACTOR = 1.5;

    private NavigationScheduledTripInterval() { }

    static boolean matchesCadence(NavigationLocation previous, NavigationLocation current,
            long receiptGapMs, long expectedIntervalMs) {
        long gapLimitMs = Math.min(expectedIntervalMs, MAX_INTERVAL_MS) + FIX_SLACK_MS;
        long previousMeasurementMs = previous.getElapsedRealtimeMs();
        long measurementGapMs = current.getElapsedRealtimeMs() - previousMeasurementMs;
        return expectedIntervalMs > 0 && Objects.equals(previous.getProvider(), current.getProvider())
                && previousMeasurementMs >= 0
                && measurementGapMs > 0 && measurementGapMs <= gapLimitMs && receiptGapMs <= gapLimitMs;
    }

    static double supportedDistance(NavigationLocation previous, NavigationLocation current,
            double distance, double positionUncertainty) {
        if (distance <= positionUncertainty) {
            return 0;
        }
        float previousSpeed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(previous);
        float currentSpeed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(current);
        double maximumDistance = Math.max(previousSpeed, currentSpeed)
                * intervalSeconds(previous, current) * MAX_ENDPOINT_SPEED_FACTOR;
        return previousSpeed > 0 && currentSpeed > 0 && distance > maximumDistance ? 0 : distance;
    }

    static boolean supportsContinuousMovement(NavigationLocation previous, NavigationLocation current,
            double distanceWithUncertaintyMeters) {
        float lowerEndpointSpeed = Math.min(NavigationAcquisitionQuality.trustworthyNativeSpeedMps(previous),
                NavigationAcquisitionQuality.trustworthyNativeSpeedMps(current));
        double minimumDistanceMeters = lowerEndpointSpeed * intervalSeconds(previous, current) * MIN_ENDPOINT_SPEED_FRACTION;
        return distanceWithUncertaintyMeters >= minimumDistanceMeters;
    }

    private static double intervalSeconds(NavigationLocation previous, NavigationLocation current) {
        return (current.getElapsedRealtimeMs() - previous.getElapsedRealtimeMs()) / 1_000.0;
    }
}
