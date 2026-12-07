package vibro.navigator.nav.guidance;

import vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification;
import vibro.navigator.nav.location.NavigationLocation;

/** Verify surprising off-route reacquisition before it can advance guidance or travel history. */
final class OffTrackPositionVerification {
    private static final long SPARSE_GAP_MS = 15_000L;
    private static final long MAX_VERIFICATION_GAP_MS = 10_000L;
    private static final long MIN_STABLE_SPAN_MS = 4_000L;
    private long lastMeasurementMs = -1L;
    private long stableSinceMs;
    private int stableSamples;
    private double verificationDistance;
    private boolean verifying;

    void reset() {
        lastMeasurementMs = -1L;
        verifying = false;
        stableSamples = 0;
    }

    PositionVerification evaluate(NavigationLocation location, double distance, double accuracy, long nowMs) {
        long time = location.getElapsedRealtimeOrTimeMs();
        if (time <= lastMeasurementMs) {
            return verifying ? PositionVerification.PENDING : PositionVerification.NONE;
        }
        long gap = lastMeasurementMs < 0 ? 0 : time - lastMeasurementMs;
        boolean outside = distance > RouteDeviationPolicy.resolveOffTrackThresholdMeters(accuracy);
        boolean restarted = updateVerification(gap, outside, distance, nowMs);
        lastMeasurementMs = time;
        return verificationResult(outside, restarted, nowMs);
    }

    private PositionVerification verificationResult(boolean outside, boolean restarted, long nowMs) {
        if (!verifying) {
            return PositionVerification.NONE;
        }
        stableSamples++;
        if (!outside) {
            verifying = false;
            return PositionVerification.RETURNED_TO_ROUTE;
        }
        if (stableSamples >= 3 && nowMs - stableSinceMs >= MIN_STABLE_SPAN_MS) {
            verifying = false;
            return PositionVerification.CONFIRMED_OFF_ROUTE;
        }
        return restarted ? PositionVerification.STARTED : PositionVerification.PENDING;
    }

    private boolean updateVerification(long gap, boolean outside, double distance, long nowMs) {
        boolean returning = verifying && distance + 3 < verificationDistance;
        boolean start = gap >= SPARSE_GAP_MS && outside;
        if (start || returning || (verifying && gap > MAX_VERIFICATION_GAP_MS)) {
            verifying = true;
            stableSinceMs = nowMs;
            stableSamples = 0;
            verificationDistance = distance;
            return true;
        }
        return false;
    }
}
