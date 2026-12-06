package vibro.navigator.nav.session;

import java.util.Objects;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Trip motion is settled from fixes or hardware-sleep intervals, with a shorter live evidence window. */
final class NavigationTripMotionStats {
    private static final long MAX_SCHEDULED_INTERVAL_MS = 60_000L;
    private static final long SCHEDULED_FIX_SLACK_MS = 5_000L;

    private NavigationLocation lastLocation;
    private long lastReceiptMs = -1;
    private long expiresAtMs = -1;
    private boolean moving;
    private boolean stationary;
    private double distanceMeters;
    private long movingMs;
    private long stationaryMs;

    void reset() {
        lastLocation = null;
        lastReceiptMs = -1;
        expiresAtMs = -1;
        moving = false;
        stationary = false;
        distanceMeters = 0;
        movingMs = 0;
        stationaryMs = 0;
    }

    void breakLocationContinuity() {
        lastLocation = null;
    }

    void record(NavigationLocation location, long nowMs, boolean stopped, boolean newSegment,
            long sleepEndedMs, boolean known, long expectedUpdateIntervalMs) {
        long sleepMs = sleepDurationMs(sleepEndedMs, nowMs);
        stationaryMs += sleepMs;
        long measurementMs = location.getElapsedRealtimeMs() >= 0 ? location.getElapsedRealtimeMs() : nowMs;
        boolean freshKnown = known && NavigationMotionState.isFresh(measurementMs, nowMs);
        boolean closesInterval = freshKnown && !newSegment
                && canCloseInterval(location, nowMs, stopped, sleepMs, expectedUpdateIntervalMs);
        settleTime(stopped, nowMs, sleepMs, closesInterval);
        creditDistance(location, stopped, sleepMs, closesInterval);
        rememberFix(location, nowMs, measurementMs, stopped, freshKnown);
    }

    private void rememberFix(NavigationLocation location, long nowMs, long measurementMs, boolean stopped,
            boolean freshKnown) {
        lastLocation = freshKnown ? new NavigationLocation(location) : null;
        lastReceiptMs = nowMs;
        expiresAtMs = measurementMs + NavigationMotionState.MAX_EVIDENCE_AGE_MS;
        moving = freshKnown && !stopped;
        stationary = freshKnown && stopped;
    }

    private boolean canCloseInterval(NavigationLocation location, long nowMs, boolean stopped, long sleepMs,
            long expectedUpdateIntervalMs) {
        if (sleepMs > 0) {
            return true;
        }
        return lastLocation != null && (nowMs <= expiresAtMs
                || confirmsScheduledGap(location, nowMs, stopped, expectedUpdateIntervalMs));
    }

    // Sparse intervals need two agreeing fixes. Their cadence does not extend the live timer.
    private boolean confirmsScheduledGap(NavigationLocation location, long nowMs, boolean stopped,
            long expectedUpdateIntervalMs) {
        if (stopped != stationary || !Objects.equals(lastLocation.getProvider(), location.getProvider())) {
            return false;
        }
        long gapLimitMs = Math.min(expectedUpdateIntervalMs, MAX_SCHEDULED_INTERVAL_MS) + SCHEDULED_FIX_SLACK_MS;
        long previousMeasurementMs = lastLocation.getElapsedRealtimeMs();
        long measurementGapMs = location.getElapsedRealtimeMs() - previousMeasurementMs;
        return previousMeasurementMs >= 0 && measurementGapMs > 0 && measurementGapMs <= gapLimitMs
                && nowMs - lastReceiptMs <= gapLimitMs;
    }

    private void creditDistance(NavigationLocation location, boolean stopped, long sleepMs, boolean closesInterval) {
        if (closesInterval && !stopped && sleepMs == 0 && lastLocation != null) {
            distanceMeters += connectingDistanceMeters(location);
        }
    }

    private void settleTime(boolean stopped, long nowMs, long sleepMs, boolean closesInterval) {
        long intervalMs = intervalMs(nowMs, sleepMs, closesInterval);
        // Unsupported new evidence cannot erase or relabel the earlier supported prefix.
        boolean stoppedForInterval = closesInterval ? stopped : stationary;
        if (stoppedForInterval) {
            stationaryMs += intervalMs;
        } else {
            movingMs += intervalMs;
        }
    }

    private double connectingDistanceMeters(NavigationLocation location) {
        if (!Objects.equals(lastLocation.getProvider(), location.getProvider())) {
            return 0;
        }
        double distance = lastLocation.distanceTo(location);
        return Double.isFinite(distance) ? Math.max(0, distance) : 0;
    }

    private long intervalMs(long nowMs, long sleepMs, boolean closesInterval) {
        if (!(moving || stationary)) {
            return 0;
        }
        long endMs = closesInterval ? nowMs : Math.min(nowMs, expiresAtMs);
        return Math.max(0L, endMs - lastReceiptMs - sleepMs);
    }

    private long sleepDurationMs(long endedMs, long nowMs) {
        return lastReceiptMs < 0 ? 0 : Math.max(0L, Math.min(endedMs, nowMs) - lastReceiptMs);
    }

    double distanceMeters() { return distanceMeters; }
    long movingMs() { return movingMs; }
    long stationaryMs() { return stationaryMs; }
    boolean moving() { return moving; }
    boolean stationary() { return stationary; }
    long expiresAtMs() { return expiresAtMs; }
}
