package vibro.navigator.nav.session;

import java.util.Objects;

import vibro.navigator.nav.guidance.NavigationAcquisitionQuality;
import vibro.navigator.nav.location.NavigationLocation;

final class NavigationScheduledTripInterval {
    private static final long MAX_INTERVAL_MS = 60_000L;
    private static final long FIX_SLACK_MS = 5_000L;
    private static final double MIN_ENDPOINT_SPEED_FRACTION = 0.5;

    private NavigationScheduledTripInterval() { }

    static boolean matchesCadence(NavigationLocation previous, NavigationLocation current,
            long receiptGapMs, long expectedIntervalMs) {
        long gapLimitMs = Math.min(expectedIntervalMs, MAX_INTERVAL_MS) + FIX_SLACK_MS;
        long previousMeasurementMs = previous.getElapsedRealtimeMs();
        long measurementGapMs = current.getElapsedRealtimeMs() - previousMeasurementMs;
        return Objects.equals(previous.getProvider(), current.getProvider()) && previousMeasurementMs >= 0
                && measurementGapMs > 0 && measurementGapMs <= gapLimitMs && receiptGapMs <= gapLimitMs;
    }

    static boolean supportsContinuousMovement(NavigationLocation previous, NavigationLocation current,
            double distanceWithUncertaintyMeters) {
        float lowerEndpointSpeed = Math.min(NavigationAcquisitionQuality.trustworthyNativeSpeedMps(previous),
                NavigationAcquisitionQuality.trustworthyNativeSpeedMps(current));
        long measurementGapMs = current.getElapsedRealtimeMs() - previous.getElapsedRealtimeMs();
        double minimumDistanceMeters = lowerEndpointSpeed * (measurementGapMs / 1_000.0) * MIN_ENDPOINT_SPEED_FRACTION;
        return distanceWithUncertaintyMeters >= minimumDistanceMeters;
    }
}
