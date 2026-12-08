package vibro.navigator.nav.session;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Trip motion is settled from fixes or hardware-sleep intervals, with a shorter live evidence window. */
final class NavigationTripMotionStats {
    private final NavigationTripMotionTotals totals = new NavigationTripMotionTotals();
    private final NavigationTripSparseTravel sparseTravel = new NavigationTripSparseTravel(totals);
    private final FixTime fixTime = new FixTime();
    private NavigationLocation lastLocation;
    private float lastPositionSpeedMps = Float.NaN;
    private NavigationMotionState motion = NavigationMotionState.UNKNOWN;

    void reset(long startMs) {
        lastLocation = null;
        fixTime.reset();
        lastPositionSpeedMps = Float.NaN;
        motion = NavigationMotionState.UNKNOWN;
        totals.reset(startMs);
        sparseTravel.reset();
    }

    void breakLocationContinuity() {
        sparseTravel.finish();
        lastLocation = null;
    }

    void creditDetour(NavigationTripMotionStats detour) {
        totals.addDetour(detour.totals);
    }

    void record(NavigationLocation location, long nowMs, boolean stopped, boolean newSegment,
            long sleepEndedMs, boolean known, long expectedUpdateIntervalMs, float positionSpeedMps) {
        boolean slept = creditHardwareSleep(Math.min(sleepEndedMs, nowMs));
        long measurementMs = location.getElapsedRealtimeMs() >= 0 ? location.getElapsedRealtimeMs() : nowMs;
        boolean fresh = NavigationMotionState.isFresh(measurementMs, nowMs);
        boolean freshKnown = known && fresh;
        long nextMeasurementMs = fixTime.nextMeasurementMs(measurementMs, fresh);
        if (freshKnown && !newSegment) {
            settleAcceptedInterval(location, nowMs, nextMeasurementMs, stopped, slept, expectedUpdateIntervalMs);
        } else {
            sparseTravel.finish();
            settlePrefix(nowMs, nextMeasurementMs);
        }
        rememberFix(location, nowMs, measurementMs, stopped, freshKnown, positionSpeedMps);
    }

    private boolean creditHardwareSleep(long sleepEndMs) {
        if (fixTime.receiptMs < 0 || sleepEndMs <= fixTime.receiptMs) {
            return false;
        }
        sparseTravel.finish();
        totals.creditTime(true, fixTime.receiptMs, sleepEndMs);
        return true;
    }

    private void rememberFix(NavigationLocation location, long nowMs, long measurementMs, boolean stopped,
            boolean freshKnown, float positionSpeedMps) {
        lastLocation = freshKnown ? new NavigationLocation(location) : null;
        fixTime.remember(measurementMs, nowMs);
        lastPositionSpeedMps = positionSpeedMps;
        motion = NavigationMotionState.UNKNOWN;
        if (freshKnown) {
            motion = stopped ? NavigationMotionState.STATIONARY : NavigationMotionState.MOVING;
        }
    }

    private void settleAcceptedInterval(NavigationLocation location, long nowMs, long nextMeasurementMs, boolean stopped,
            boolean slept, long expectedUpdateIntervalMs) {
        if (slept) {
            settleTimeAfterSleep(nowMs, nextMeasurementMs, stopped);
            return;
        }
        if (confirmsScheduledGap(location, nowMs, stopped, expectedUpdateIntervalMs)) {
            settleScheduledInterval(location, nowMs, nextMeasurementMs, stopped);
            return;
        }
        if (lastLocation != null && nowMs <= fixTime.expiresAtMs) {
            settleOrdinaryInterval(location, nowMs, nextMeasurementMs, stopped);
        } else {
            sparseTravel.finish();
            settlePrefix(nowMs, nextMeasurementMs);
        }
    }

    private void settleOrdinaryInterval(NavigationLocation location, long nowMs, long nextMeasurementMs, boolean stopped) {
        if (!stopped && sparseTravel.completeWithOrdinaryFix(lastLocation, location)) {
            return;
        }
        sparseTravel.finish();
        settleMeasuredInterval(location, nowMs, nextMeasurementMs, stopped);
    }

    // Sparse intervals need two agreeing fixes. Their cadence does not extend the live timer.
    private boolean confirmsScheduledGap(NavigationLocation location, long nowMs, boolean stopped,
            long expectedUpdateIntervalMs) {
        return lastLocation != null && nowMs > fixTime.expiresAtMs && stopped == (motion == NavigationMotionState.STATIONARY)
                && NavigationScheduledTripInterval.matchesCadence(
                        lastLocation, location, nowMs - fixTime.receiptMs, expectedUpdateIntervalMs);
    }

    private void settleScheduledInterval(NavigationLocation location, long nowMs, long nextMeasurementMs, boolean stopped) {
        if (stopped) {
            sparseTravel.finish();
            settleMeasuredInterval(location, nowMs, nextMeasurementMs, true);
        } else {
            sparseTravel.record(lastLocation, location, lastPositionSpeedMps, fixTime.prefixStartMs(nextMeasurementMs),
                    fixTime.prefixEndMs(nowMs, nextMeasurementMs));
        }
    }

    private void settleTimeAfterSleep(long nowMs, long nextMeasurementMs, boolean stopped) {
        if (motion.isKnown()) {
            totals.creditTime(stopped, fixTime.receiptMs, FixTime.observedEndMs(nowMs, nextMeasurementMs));
        }
    }

    private void settleMeasuredInterval(NavigationLocation location, long nowMs, long nextMeasurementMs, boolean stopped) {
        double distance = stopped ? 0 : connectingDistanceMeters(location);
        if (NavigationScheduledTripInterval.hasChronologicalMeasurements(lastLocation, location)) {
            totals.creditMeasuredInterval(stopped, lastLocation.getElapsedRealtimeMs(), location.getElapsedRealtimeMs(), distance);
        } else {
            totals.creditTime(stopped, fixTime.prefixStartMs(nextMeasurementMs), FixTime.observedEndMs(nowMs, nextMeasurementMs));
            totals.creditDistance(distance);
        }
    }

    private void settlePrefix(long nowMs, long nextMeasurementMs) {
        if (motion.isKnown()) {
            totals.creditTime(motion == NavigationMotionState.STATIONARY, fixTime.prefixStartMs(nextMeasurementMs),
                    fixTime.prefixEndMs(nowMs, nextMeasurementMs));
        }
    }

    private double connectingDistanceMeters(NavigationLocation location) {
        if (!Objects.equals(lastLocation.getProvider(), location.getProvider())) {
            return 0;
        }
        double distance = lastLocation.distanceTo(location);
        return Double.isFinite(distance) ? Math.max(0, distance) : 0;
    }

    NavigationTripMotionTotals totals() { return totals; }
    NavigationMotionState motion() { return motion; }
    long expiresAtMs() { return fixTime.expiresAtMs; }
    @Nullable NavigationLocation lastFix() { return lastLocation; }

    private static final class FixTime {
        private long measurementMs = -1L;
        private long receiptMs = -1L;
        private long expiresAtMs = -1L;

        void reset() {
            measurementMs = -1L;
            receiptMs = -1L;
            expiresAtMs = -1L;
        }

        void remember(long measuredMs, long receivedMs) {
            measurementMs = measuredMs;
            receiptMs = receivedMs;
            expiresAtMs = measuredMs + NavigationMotionState.MAX_EVIDENCE_AGE_MS;
        }

        long nextMeasurementMs(long measuredMs, boolean fresh) {
            return fresh && measuredMs > measurementMs ? measuredMs : -1L;
        }

        long prefixStartMs(long nextMeasurementMs) {
            // A new measurement within the evidence window closes a measured span even if
            // the callbacks were late. Silence alone only supports the live receipt window.
            return nextMeasurementMs >= 0 && nextMeasurementMs <= expiresAtMs ? measurementMs : receiptMs;
        }

        long prefixEndMs(long nowMs, long nextMeasurementMs) {
            return Math.min(expiresAtMs, observedEndMs(nowMs, nextMeasurementMs));
        }

        static long observedEndMs(long nowMs, long nextMeasurementMs) {
            return nextMeasurementMs >= 0 ? nextMeasurementMs : nowMs;
        }
    }
}
