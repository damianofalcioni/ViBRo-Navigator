package vibro.navigator.nav.session;

import vibro.navigator.nav.guidance.NavigationRouteEtaHistory;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.startup.NavigationStartupLocationSelector;

final class NavigationLocationReacquisitionTracker {
    private static final long LONG_LOCATION_UPDATE_GAP_MS = 15_000L;
    private static final long EXPECTED_UPDATE_INTERVAL_GRACE_MS = 10_000L;

    private long lastAcceptedUpdateMs;
    private long turnRecoveryDeadlineMs = -1L;

    void reset() {
        lastAcceptedUpdateMs = 0L;
        turnRecoveryDeadlineMs = -1L;
    }

    boolean isReacquiring(long nowMs, long expectedUpdateIntervalMs) {
        if (lastAcceptedUpdateMs <= 0L) {
            return false;
        }
        long gapMs = nowMs - lastAcceptedUpdateMs;
        long expectedGapMs = Math.max(0L, expectedUpdateIntervalMs) + EXPECTED_UPDATE_INTERVAL_GRACE_MS;
        return gapMs >= LONG_LOCATION_UPDATE_GAP_MS && gapMs > expectedGapMs;
    }

    long gapMs(long nowMs) {
        return lastAcceptedUpdateMs <= 0L ? 0L : nowMs - lastAcceptedUpdateMs;
    }

    void beginTurnRecovery() {
        turnRecoveryDeadlineMs = lastAcceptedUpdateMs <= 0L ? -1L
                : lastAcceptedUpdateMs + NavigationRouteEtaHistory.TURN_RECOVERY_WINDOW_MS;
    }

    boolean canUseTurnRecovery(NavigationLocation location, long nowMs, boolean longGap) {
        if (longGap || nowMs >= turnRecoveryDeadlineMs) {
            turnRecoveryDeadlineMs = -1L;
            return false;
        }
        return NavigationMotionState.isFresh(location.getElapsedRealtimeOrTimeMs(), nowMs)
                && NavigationStartupLocationSelector.isUsableForRouteStart(location, nowMs);
    }

    void recordAccepted(long nowMs) {
        lastAcceptedUpdateMs = nowMs;
    }
}
