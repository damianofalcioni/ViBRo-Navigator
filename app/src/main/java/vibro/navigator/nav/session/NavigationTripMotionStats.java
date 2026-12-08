package vibro.navigator.nav.session;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Trip motion is settled from fixes or hardware-sleep intervals, with a shorter live evidence window. */
final class NavigationTripMotionStats {
    private final NavigationTripMotionTotals totals = new NavigationTripMotionTotals();
    private final NavigationTripSparseTravel sparseTravel = new NavigationTripSparseTravel(totals);
    private FixTime fixTime = FixTime.NONE;
    private NavigationLocation lastLocation;
    private float lastPositionSpeedMps = Float.NaN;
    private NavigationMotionState motion = NavigationMotionState.UNKNOWN;
    private long continuityStartsAtMs = -1L;

    void reset(long startMs) {
        clearFix();
        continuityStartsAtMs = -1L;
        totals.reset(startMs);
        sparseTravel.reset();
    }

    private void clearFix() {
        lastLocation = null;
        fixTime = FixTime.NONE;
        lastPositionSpeedMps = Float.NaN;
        motion = NavigationMotionState.UNKNOWN;
    }

    void pause(long nowMs) {
        settleUnconnected(nowMs);
        clearFix();
    }

    void resume(long pausedAtMs, long nowMs) {
        continuityStartsAtMs = nowMs;
        totals.creditPause(pausedAtMs, nowMs);
    }

    void creditDetour(NavigationTripMotionStats detour) {
        totals.addDetour(detour.totals);
    }

    void record(NavigationLocation location, long nowMs, boolean stopped, boolean newSegment,
            long sleepEndedMs, boolean known, long expectedUpdateIntervalMs, float positionSpeedMps) {
        long wakeMs = creditHardwareSleep(Math.min(sleepEndedMs, nowMs));
        FixTime next = FixTime.from(location, nowMs);
        NavigationMotionState nextMotion = next.motion(known && next.measurementMs >= continuityStartsAtMs, stopped);
        settleInterval(location, next, nextMotion, newSegment, wakeMs, expectedUpdateIntervalMs);
        lastLocation = nextMotion.isKnown() ? new NavigationLocation(location) : null;
        lastPositionSpeedMps = positionSpeedMps;
        motion = nextMotion;
        fixTime = next;
    }

    long creditHardwareSleep(long sleepEndMs) {
        if (fixTime.measurementMs < 0 || sleepEndMs <= fixTime.measurementMs) {
            return -1L;
        }
        sparseTravel.finish();
        totals.creditTime(true, fixTime.measurementMs, sleepEndMs);
        return sleepEndMs;
    }

    private void settleInterval(NavigationLocation location, FixTime next, NavigationMotionState nextMotion,
            boolean newSegment, long wakeMs, long expectedUpdateIntervalMs) {
        long endMs = next.intervalEndAfter(fixTime);
        if (newSegment || !nextMotion.isKnown()) {
            settleUnconnected(endMs);
        } else if (wakeMs >= 0) {
            settleAfterSleep(nextMotion, wakeMs, endMs);
        } else if (lastLocation != null && next.closesOrdinaryInterval(fixTime)) {
            settleOrdinaryInterval(location, endMs, nextMotion == NavigationMotionState.STATIONARY);
        } else if (hasScheduledGap(location, next.receiptMs, expectedUpdateIntervalMs, nextMotion)) {
            settleScheduledInterval(location, endMs, nextMotion == NavigationMotionState.STATIONARY);
        } else {
            settleUnconnected(endMs);
        }
    }

    private void settleAfterSleep(NavigationMotionState nextMotion, long wakeMs, long endMs) {
        if (motion.isKnown()) {
            totals.creditTime(nextMotion == NavigationMotionState.STATIONARY, wakeMs, endMs);
        }
    }

    private void settleOrdinaryInterval(NavigationLocation location, long endMs, boolean stopped) {
        if (!stopped && sparseTravel.completeWithOrdinaryFix(lastLocation, location)) {
            return;
        }
        sparseTravel.finish();
        double distance = stopped ? 0 : connectingDistanceMeters(location);
        // A short transition has movement evidence when either endpoint is moving.
        boolean stationary = stopped && motion == NavigationMotionState.STATIONARY;
        if (NavigationScheduledTripInterval.hasChronologicalMeasurements(lastLocation, location)) {
            totals.creditMeasuredInterval(stationary, fixTime.measurementMs, endMs, distance);
        } else {
            totals.creditTime(stationary, fixTime.measurementMs, endMs);
            totals.creditDistance(distance);
        }
    }

    // Sparse intervals need two agreeing fixes. Their cadence does not extend the live timer.
    boolean hasScheduledGap(NavigationLocation location, long nowMs, long expectedUpdateIntervalMs,
            NavigationMotionState nextMotion) {
        return lastLocation != null && motion == nextMotion && location.getElapsedRealtimeMs() > fixTime.expiresAtMs
                && NavigationScheduledTripInterval.matchesCadence(
                        lastLocation, location, nowMs - fixTime.receiptMs, expectedUpdateIntervalMs);
    }

    private void settleScheduledInterval(NavigationLocation location, long endMs, boolean stopped) {
        if (stopped) {
            sparseTravel.finish();
            totals.creditTime(true, fixTime.measurementMs, endMs);
        } else {
            sparseTravel.record(lastLocation, location, lastPositionSpeedMps, Math.min(endMs, fixTime.expiresAtMs));
        }
    }

    private void settleUnconnected(long endMs) {
        sparseTravel.finish();
        if (motion.isKnown()) {
            totals.creditTime(motion == NavigationMotionState.STATIONARY, fixTime.measurementMs,
                    Math.min(endMs, fixTime.expiresAtMs));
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
    long liveStartMs() { return Math.max(fixTime.measurementMs, totals.settledThroughMs()); }
    long pendingMovingMs() { return sparseTravel.pendingMovingMs(); }
    @Nullable NavigationLocation lastFix() { return lastLocation; }

    private record FixTime(long measurementMs, long receiptMs, long expiresAtMs) {
        private static final FixTime NONE = new FixTime(-1L, -1L, -1L);

        static FixTime from(NavigationLocation location, long nowMs) {
            long measuredMs = location.getElapsedRealtimeMs();
            if (measuredMs < 0) {
                measuredMs = nowMs;
            }
            return new FixTime(measuredMs, nowMs, measuredMs + NavigationMotionState.MAX_EVIDENCE_AGE_MS);
        }

        NavigationMotionState motion(boolean known, boolean stopped) {
            if (!known || !NavigationMotionState.isFresh(measurementMs, receiptMs)) {
                return NavigationMotionState.UNKNOWN;
            }
            return stopped ? NavigationMotionState.STATIONARY : NavigationMotionState.MOVING;
        }

        long intervalEndAfter(FixTime previous) {
            return measurementMs > previous.measurementMs && NavigationMotionState.isFresh(measurementMs, receiptMs)
                    ? measurementMs : receiptMs;
        }

        boolean closesOrdinaryInterval(FixTime previous) {
            return measurementMs > previous.measurementMs && measurementMs <= previous.expiresAtMs;
        }
    }
}
