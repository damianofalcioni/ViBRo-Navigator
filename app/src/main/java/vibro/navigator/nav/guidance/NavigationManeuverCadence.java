package vibro.navigator.nav.guidance;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationLocationController;
import vibro.navigator.nav.location.NavigationMotionState;

/** Actual independent fix spacing can lag an active one-second acquisition request. */
final class NavigationManeuverCadence {
    private static final long RAPID_INTERVAL_MS = NavigationLocationController.STARTUP_UPDATE_INTERVAL_MS;
    private static final long NORMAL_INTERVAL_MS = NavigationLocationController.DEFAULT_UPDATE_INTERVAL_MS;
    @Nullable private NavigationLocation latest;
    private double secondsBetweenFixes;
    private float nativeSpeedMps;

    void reset() {
        latest = null;
        secondsBetweenFixes = 0.0;
        nativeSpeedMps = 0f;
    }

    void record(NavigationLocation fix, boolean moving, long nowMs) {
        long measuredMs = fix.getElapsedRealtimeOrTimeMs();
        if (!NavigationMotionState.isFresh(measuredMs, nowMs)) {
            reset();
            return;
        }
        secondsBetweenFixes = deliveredSeconds(fix, measuredMs);
        nativeSpeedMps = moving ? NavigationAcquisitionQuality.trustworthyNativeSpeedMps(fix) : 0f;
        latest = fix;
    }

    private double deliveredSeconds(NavigationLocation fix, long measuredMs) {
        if (latest == null || !Objects.equals(latest.getProvider(), fix.getProvider())) {
            return 0.0;
        }
        long gapMs = measuredMs - latest.getElapsedRealtimeOrTimeMs();
        return gapMs > RAPID_INTERVAL_MS && gapMs <= NavigationMotionState.MAX_EVIDENCE_AGE_MS
                ? Math.min(gapMs, NORMAL_INTERVAL_MS) / 1000.0 : 0.0;
    }

    float nativeSpeedMps() {
        return nativeSpeedMps;
    }

    static double previewHorizonSeconds(double fixSeconds) {
        // One fix can still stick to the inbound leg; passage and the due alert may need later fixes.
        return 3 * fixSeconds + TurnDistanceReliability.MIN_ACTIONABLE_NOTICE_SECONDS;
    }

    boolean separateAlertCouldBeLate(double firstSeconds, double followUpSeconds, boolean firstAlertDue) {
        double horizon = firstAlertDue ? 2 * secondsBetweenFixes + TurnDistanceReliability.MIN_ACTIONABLE_NOTICE_SECONDS
                : previewHorizonSeconds(secondsBetweenFixes);
        return secondsBetweenFixes > 0.0 && firstSeconds <= secondsBetweenFixes && followUpSeconds <= horizon;
    }
}
