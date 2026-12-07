package vibro.navigator.nav.session;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Trip motion is settled from fixes or hardware-sleep intervals, with a shorter live evidence window. */
final class NavigationTripMotionStats {
    private final NavigationTripMotionTotals totals = new NavigationTripMotionTotals();
    private NavigationLocation lastLocation;
    private long lastReceiptMs = -1;
    private long expiresAtMs = -1;
    private NavigationMotionState motion = NavigationMotionState.UNKNOWN;

    void reset(long startMs) {
        lastLocation = null;
        lastReceiptMs = -1;
        expiresAtMs = -1;
        motion = NavigationMotionState.UNKNOWN;
        totals.reset(startMs);
    }

    void breakLocationContinuity() {
        lastLocation = null;
    }

    void creditDetour(NavigationTripMotionStats detour) {
        totals.addDetour(detour.totals);
    }

    void record(NavigationLocation location, long nowMs, boolean stopped, boolean newSegment,
            long sleepEndedMs, boolean known, long expectedUpdateIntervalMs) {
        long sleepEndMs = Math.min(sleepEndedMs, nowMs);
        boolean slept = lastReceiptMs >= 0 && sleepEndMs > lastReceiptMs;
        if (slept) {
            totals.creditTime(true, lastReceiptMs, sleepEndMs);
        }
        long measurementMs = location.getElapsedRealtimeMs() >= 0 ? location.getElapsedRealtimeMs() : nowMs;
        boolean freshKnown = known && NavigationMotionState.isFresh(measurementMs, nowMs);
        if (freshKnown && !newSegment) {
            settleAcceptedInterval(location, nowMs, stopped, slept, expectedUpdateIntervalMs);
        } else {
            settleTime(stopped, nowMs, false);
        }
        rememberFix(location, nowMs, measurementMs, stopped, freshKnown);
    }

    private void rememberFix(NavigationLocation location, long nowMs, long measurementMs, boolean stopped,
            boolean freshKnown) {
        lastLocation = freshKnown ? new NavigationLocation(location) : null;
        lastReceiptMs = nowMs;
        expiresAtMs = measurementMs + NavigationMotionState.MAX_EVIDENCE_AGE_MS;
        motion = NavigationMotionState.UNKNOWN;
        if (freshKnown) {
            motion = stopped ? NavigationMotionState.STATIONARY : NavigationMotionState.MOVING;
        }
    }

    private void settleAcceptedInterval(NavigationLocation location, long nowMs, boolean stopped, boolean slept,
            long expectedUpdateIntervalMs) {
        if (slept) {
            settleTime(stopped, nowMs, true);
        } else if (lastLocation == null) {
            settleTime(stopped, nowMs, false);
        } else if (nowMs <= expiresAtMs) {
            settleMeasuredInterval(location, nowMs, stopped, stopped ? 0 : connectingDistanceMeters(location));
        } else if (confirmsScheduledGap(location, nowMs, stopped, expectedUpdateIntervalMs)) {
            settleScheduledInterval(location, nowMs, stopped);
        } else {
            settleTime(stopped, nowMs, false);
        }
    }

    // Sparse intervals need two agreeing fixes. Their cadence does not extend the live timer.
    private boolean confirmsScheduledGap(NavigationLocation location, long nowMs, boolean stopped,
            long expectedUpdateIntervalMs) {
        return stopped == (motion == NavigationMotionState.STATIONARY) && NavigationScheduledTripInterval.matchesCadence(
                lastLocation, location, nowMs - lastReceiptMs, expectedUpdateIntervalMs);
    }

    private void settleScheduledInterval(NavigationLocation location, long nowMs, boolean stopped) {
        if (stopped) {
            settleMeasuredInterval(location, nowMs, true, 0);
            return;
        }
        double distance = connectingDistanceMeters(location);
        double positionUncertainty = (double) lastLocation.getProviderAccuracy() + location.getProviderAccuracy();
        double supportedDistance = NavigationScheduledTripInterval.supportedDistance(
                lastLocation, location, distance, positionUncertainty);
        boolean continuousMotion = supportedDistance > 0 && NavigationScheduledTripInterval.supportsContinuousMovement(
                lastLocation, location, distance + positionUncertainty);
        if (continuousMotion) {
            settleMeasuredInterval(location, nowMs, false, supportedDistance);
        } else {
            // The sparse distance and the short live prefix do not describe the same span.
            totals.creditDistance(supportedDistance);
            totals.excludeFromMovingAverage(supportedDistance, settleTime(false, nowMs, false));
        }
    }

    private void settleMeasuredInterval(NavigationLocation location, long nowMs, boolean stopped, double distance) {
        long previous = lastLocation.getElapsedRealtimeMs();
        long current = location.getElapsedRealtimeMs();
        if (previous >= 0 && current > previous && Objects.equals(lastLocation.getProvider(), location.getProvider())) {
            totals.creditMeasuredInterval(stopped, previous, current, distance);
        } else {
            settleTime(stopped, nowMs, true);
            totals.creditDistance(distance);
        }
    }

    private long settleTime(boolean stopped, long nowMs, boolean closesInterval) {
        if (!motion.isKnown()) {
            return 0;
        }
        long endMs = closesInterval ? nowMs : Math.min(nowMs, expiresAtMs);
        // Unsupported new evidence cannot erase or relabel the earlier supported prefix.
        boolean stoppedForInterval = closesInterval ? stopped : motion == NavigationMotionState.STATIONARY;
        return totals.creditTime(stoppedForInterval, lastReceiptMs, endMs);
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
    long expiresAtMs() { return expiresAtMs; }
    @Nullable NavigationLocation lastFix() { return lastLocation; }
}
