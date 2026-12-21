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
    private int stopSamples;
    private boolean sustained;

    void reset() {
        origin = null;
        lastMeasurementMs = -1L;
        stopSamples = 0;
        sustained = false;
    }

    void record(NavigationLocation location, boolean stationary, boolean moving, long nowMs) {
        long measuredMs = location.getElapsedRealtimeOrTimeMs();
        if (!NavigationMotionState.isFresh(measuredMs, nowMs) || measuredMs <= lastMeasurementMs) {
            return;
        }
        if (!hasUsablePosition(location) || hasDepartureMotion(location, moving)) {
            reset();
            lastMeasurementMs = measuredMs;
            return;
        }
        if (origin != null && lostStopOrigin(origin, location, measuredMs)) {
            reset();
        }
        lastMeasurementMs = measuredMs;
        recordStationary(location, measuredMs, stationary);
    }

    private static boolean hasDepartureMotion(NavigationLocation location, boolean moving) {
        return moving || NavigationAcquisitionQuality.trustworthyNativeSpeedMps(location) > 0f;
    }

    boolean isSustained() {
        return sustained;
    }

    private static boolean hasUsablePosition(NavigationLocation location) {
        float accuracy = location.getAccuracy();
        return location.hasAccuracy() && accuracy >= 0 && accuracy <= MAX_STOP_POSITION_ACCURACY_METERS;
    }

    private void recordStationary(NavigationLocation location, long measuredMs, boolean stationary) {
        if (origin == null) {
            origin = new NavigationLocation(location);
        }
        stopSamples++;
        // Position-only evidence relaxes acquisition; it does not confirm motion state or arm sleep.
        boolean enoughSamples = stopSamples >= 3 || stationary
                || NavigationAcquisitionQuality.hasReliableStoppedSpeed(location);
        sustained |= enoughSamples && measuredMs - origin.getElapsedRealtimeOrTimeMs() >= SUSTAINED_STOP_MS;
    }

    private boolean lostStopOrigin(NavigationLocation stopOrigin, NavigationLocation location, long measuredMs) {
        float departureDistance = Math.max(MIN_DEPARTURE_DISTANCE_METERS,
                stopOrigin.getAccuracy() + location.getAccuracy());
        // A brief UNKNOWN observation inside the stop's position uncertainty need not restart fast polling.
        return measuredMs - lastMeasurementMs > NavigationMotionState.MAX_EVIDENCE_AGE_MS
                || !Objects.equals(stopOrigin.getProvider(), location.getProvider())
                || stopOrigin.distanceTo(location) > departureDistance;
    }
}
