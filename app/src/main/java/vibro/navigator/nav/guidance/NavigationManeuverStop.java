package vibro.navigator.nav.guidance;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;

/** Relaxes maneuver polling during a sustained stop while keeping departure checks active. */
final class NavigationManeuverStop {
    private static final long SUSTAINED_STOP_MS = 8_000L;
    private static final float MIN_DEPARTURE_DISTANCE_METERS = 3f;
    private static final float MAX_STOP_POSITION_ACCURACY_METERS = 20f;

    @Nullable private NavigationLocation origin;
    private long lastMeasurementMs = -1L;
    private boolean sustained;

    void reset() {
        origin = null;
        lastMeasurementMs = -1L;
        sustained = false;
    }

    void record(NavigationLocation location, boolean stationary, boolean moving, long nowMs) {
        long measuredMs = location.getElapsedRealtimeOrTimeMs();
        if (!NavigationMotionState.isFresh(measuredMs, nowMs) || measuredMs <= lastMeasurementMs) {
            return;
        }
        if (endsStop(location, moving, measuredMs)) {
            reset();
        }
        lastMeasurementMs = measuredMs;
        if (!moving && (stationary || hasPreciseStoppedFix(location))) {
            recordStationary(location, measuredMs);
        }
    }

    boolean isSustained() {
        return sustained;
    }

    private boolean endsStop(NavigationLocation location, boolean moving, long measuredMs) {
        return moving || NavigationAcquisitionQuality.trustworthyNativeSpeedMps(location) > 0f
                || (origin != null && lostStopOrigin(origin, location, measuredMs));
    }

    private static boolean hasPreciseStoppedFix(NavigationLocation location) {
        float accuracy = location.getAccuracy();
        return location.hasAccuracy() && accuracy >= 0 && accuracy <= MAX_STOP_POSITION_ACCURACY_METERS
                && NavigationAcquisitionQuality.hasReliableStoppedSpeed(location);
    }

    private void recordStationary(NavigationLocation location, long measuredMs) {
        if (origin == null) {
            origin = new NavigationLocation(location);
        }
        sustained = measuredMs - origin.getElapsedRealtimeOrTimeMs() >= SUSTAINED_STOP_MS;
    }

    private boolean lostStopOrigin(NavigationLocation stopOrigin, NavigationLocation location, long measuredMs) {
        float departureDistance = Math.max(MIN_DEPARTURE_DISTANCE_METERS,
                stopOrigin.getAccuracy() + location.getAccuracy());
        // A brief UNKNOWN observation inside the stop's position uncertainty need not restart fast polling.
        return measuredMs - lastMeasurementMs > NavigationMotionState.MAX_EVIDENCE_AGE_MS
                || !Objects.equals(stopOrigin.getProvider(), location.getProvider())
                || (location.hasAccuracy() && stopOrigin.distanceTo(location) > departureDistance);
    }
}
