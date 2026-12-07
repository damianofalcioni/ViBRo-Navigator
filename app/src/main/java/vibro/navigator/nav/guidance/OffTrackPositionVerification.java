package vibro.navigator.nav.guidance;

import vibro.navigator.nav.guidance.NavigationRouteDeviationHandler.PositionVerification;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Verify surprising off-route reacquisition before it can advance guidance or travel history. */
final class OffTrackPositionVerification {
    private static final long SPARSE_GAP_MS = 15_000L;
    private static final long MAX_VERIFICATION_GAP_MS = 10_000L;
    private static final long MIN_STABLE_SPAN_MS = 4_000L;
    private final boolean tripAccounting;
    private long lastMeasurementMs = -1L;
    private long stableSinceMs;
    private int stableSamples;
    private double verificationDistance;
    private boolean verifying;

    OffTrackPositionVerification() {
        this(false);
    }

    OffTrackPositionVerification(boolean tripAccounting) {
        this.tripAccounting = tripAccounting;
    }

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
        boolean sparse = tripAccounting
                ? lastMeasurementMs >= 0 && nowMs - lastMeasurementMs > NavigationMotionState.MAX_EVIDENCE_AGE_MS
                : gap >= SPARSE_GAP_MS;
        boolean outside = distance > RouteDeviationPolicy.resolveOffTrackThresholdMeters(accuracy);
        boolean startsNewWindow = updateVerification(gap, sparse, outside, distance, nowMs);
        lastMeasurementMs = time;
        return verificationResult(outside, startsNewWindow, nowMs);
    }

    private PositionVerification verificationResult(boolean outside, boolean startsNewWindow, long nowMs) {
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
        return startsNewWindow ? PositionVerification.STARTED : PositionVerification.PENDING;
    }

    private boolean updateVerification(long gap, boolean sparse, boolean outside, double distance, long nowMs) {
        boolean returning = verifying && distance + 3 < verificationDistance;
        boolean startsNewWindow = (sparse && outside) || (verifying && gap > MAX_VERIFICATION_GAP_MS);
        if (startsNewWindow || returning) {
            verifying = true;
            stableSinceMs = nowMs;
            stableSamples = 0;
            verificationDistance = distance;
        }
        // Approaching the route restarts guidance checks while trip observations remain contiguous.
        return startsNewWindow;
    }
}
