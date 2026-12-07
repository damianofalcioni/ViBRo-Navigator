package vibro.navigator.nav.session;

import java.util.Objects;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Trip motion is settled from fixes or hardware-sleep intervals, with a shorter live evidence window. */
final class NavigationTripMotionStats {
    private NavigationLocation lastLocation;
    private long lastReceiptMs = -1;
    private long expiresAtMs = -1;
    private boolean moving;
    private boolean stationary;
    private double distanceMeters;
    private double distanceExcludedFromMovingAverageMeters;
    private long movingMs;
    private long timeExcludedFromMovingAverageMs;
    private long stationaryMs;

    void reset() {
        lastLocation = null;
        lastReceiptMs = -1;
        expiresAtMs = -1;
        moving = false;
        stationary = false;
        distanceMeters = 0;
        distanceExcludedFromMovingAverageMeters = 0;
        movingMs = 0;
        timeExcludedFromMovingAverageMs = 0;
        stationaryMs = 0;
    }

    void breakLocationContinuity() {
        lastLocation = null;
    }

    void creditDetour(NavigationTripMotionStats detour) {
        distanceMeters += detour.distanceMeters;
        movingMs += detour.movingMs;
        stationaryMs += detour.stationaryMs;
    }

    void record(NavigationLocation location, long nowMs, boolean stopped, boolean newSegment,
            long sleepEndedMs, boolean known, long expectedUpdateIntervalMs) {
        long sleepMs = sleepDurationMs(sleepEndedMs, nowMs);
        stationaryMs += sleepMs;
        long measurementMs = location.getElapsedRealtimeMs() >= 0 ? location.getElapsedRealtimeMs() : nowMs;
        boolean freshKnown = known && NavigationMotionState.isFresh(measurementMs, nowMs);
        if (freshKnown && !newSegment) {
            settleAcceptedInterval(location, nowMs, stopped, sleepMs, expectedUpdateIntervalMs);
        } else {
            settleTime(stopped, nowMs, sleepMs, false);
        }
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

    private void settleAcceptedInterval(NavigationLocation location, long nowMs, boolean stopped, long sleepMs,
            long expectedUpdateIntervalMs) {
        if (sleepMs > 0) {
            settleTime(stopped, nowMs, sleepMs, true);
        } else if (lastLocation == null) {
            settleTime(stopped, nowMs, 0, false);
        } else if (nowMs <= expiresAtMs) {
            settleTime(stopped, nowMs, 0, true);
            if (!stopped) {
                distanceMeters += connectingDistanceMeters(location);
            }
        } else if (confirmsScheduledGap(location, nowMs, stopped, expectedUpdateIntervalMs)) {
            settleScheduledInterval(location, nowMs, stopped);
        } else {
            settleTime(stopped, nowMs, 0, false);
        }
    }

    // Sparse intervals need two agreeing fixes. Their cadence does not extend the live timer.
    private boolean confirmsScheduledGap(NavigationLocation location, long nowMs, boolean stopped,
            long expectedUpdateIntervalMs) {
        return stopped == stationary && NavigationScheduledTripInterval.matchesCadence(
                lastLocation, location, nowMs - lastReceiptMs, expectedUpdateIntervalMs);
    }

    private void settleScheduledInterval(NavigationLocation location, long nowMs, boolean stopped) {
        if (stopped) {
            settleTime(true, nowMs, 0, true);
            return;
        }
        double distance = connectingDistanceMeters(location);
        double positionUncertainty = (double) lastLocation.getProviderAccuracy() + location.getProviderAccuracy();
        double supportedDistance = NavigationScheduledTripInterval.supportedDistance(
                lastLocation, location, distance, positionUncertainty);
        boolean continuousMotion = supportedDistance > 0 && NavigationScheduledTripInterval.supportsContinuousMovement(
                lastLocation, location, distance + positionUncertainty);
        long creditedTime = settleTime(false, nowMs, 0, continuousMotion);
        distanceMeters += supportedDistance;
        if (!continuousMotion) {
            // The sparse distance and the short live prefix do not describe the same span.
            distanceExcludedFromMovingAverageMeters += supportedDistance;
            timeExcludedFromMovingAverageMs += creditedTime;
        }
    }

    private long settleTime(boolean stopped, long nowMs, long sleepMs, boolean closesInterval) {
        long intervalMs = intervalMs(nowMs, sleepMs, closesInterval);
        // Unsupported new evidence cannot erase or relabel the earlier supported prefix.
        boolean stoppedForInterval = closesInterval ? stopped : stationary;
        if (stoppedForInterval) {
            stationaryMs += intervalMs;
        } else {
            movingMs += intervalMs;
        }
        return intervalMs;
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
    double movingAverageDistanceMeters() { return distanceMeters - distanceExcludedFromMovingAverageMeters; }
    long movingMs() { return movingMs; }
    long timeExcludedFromMovingAverageMs() { return timeExcludedFromMovingAverageMs; }
    long stationaryMs() { return stationaryMs; }
    boolean moving() { return moving; }
    boolean stationary() { return stationary; }
    long expiresAtMs() { return expiresAtMs; }
}
