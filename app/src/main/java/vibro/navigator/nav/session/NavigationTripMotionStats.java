package vibro.navigator.nav.session;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Trip motion is settled from fixes or hardware-sleep intervals, with a shorter live evidence window. */
final class NavigationTripMotionStats {
    private NavigationLocation lastLocation;
    private long lastReceiptMs = -1;
    private long expiresAtMs = -1;
    private NavigationMotionState motion = NavigationMotionState.UNKNOWN;
    private double distanceMeters;
    private double distanceExcludedFromMovingAverageMeters;
    private long movingMs;
    private long timeExcludedFromMovingAverageMs;
    private long stationaryMs;

    void reset() {
        lastLocation = null;
        lastReceiptMs = -1;
        expiresAtMs = -1;
        motion = NavigationMotionState.UNKNOWN;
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
        long sleepMs = lastReceiptMs < 0 ? 0 : Math.max(0L, Math.min(sleepEndedMs, nowMs) - lastReceiptMs);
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
        motion = NavigationMotionState.UNKNOWN;
        if (freshKnown) {
            motion = stopped ? NavigationMotionState.STATIONARY : NavigationMotionState.MOVING;
        }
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
        return stopped == (motion == NavigationMotionState.STATIONARY) && NavigationScheduledTripInterval.matchesCadence(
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
        if (!motion.isKnown()) {
            return 0;
        }
        long endMs = closesInterval ? nowMs : Math.min(nowMs, expiresAtMs);
        long intervalMs = Math.max(0L, endMs - lastReceiptMs - sleepMs);
        // Unsupported new evidence cannot erase or relabel the earlier supported prefix.
        boolean stoppedForInterval = closesInterval ? stopped : motion == NavigationMotionState.STATIONARY;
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

    double distanceMeters() { return distanceMeters; }
    double movingAverageDistanceMeters() { return distanceMeters - distanceExcludedFromMovingAverageMeters; }
    long movingMs() { return movingMs; }
    long timeExcludedFromMovingAverageMs() { return timeExcludedFromMovingAverageMs; }
    long stationaryMs() { return stationaryMs; }
    NavigationMotionState motion() { return motion; }
    long expiresAtMs() { return expiresAtMs; }
    @Nullable NavigationLocation lastFix() { return lastLocation; }
}
