package vibro.navigator.nav.guidance;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.startup.NavigationStartupLocationSelector;

/** A recent pre-pause road sample can corroborate speed for turn timing during brief recovery. */
final class NavigationTurnRecoveryTiming {
    private record Anchor(String provider, RouteProgressSample progress, float accuracy) { }

    @Nullable private Anchor anchor;

    void preserve(String provider, @Nullable RouteProgressSample progress, float accuracy) {
        anchor = progress == null ? null : new Anchor(provider, progress, accuracy);
    }

    void clear() {
        anchor = null;
    }

    boolean movingAway(NavigationLocation location, PolylineIndex.Match match,
            @Nullable Double actualBearingDegrees, long nowMs) {
        if (actualBearingDegrees != null
                && GeoMath.angularDiffDegrees(actualBearingDegrees, match.segmentBearingDegrees) >= 90) {
            return true;
        }
        return hasRecentAnchor(location, nowMs)
                && anchor.progress().alongTrackMeters - match.alongTrackMeters > combinedAccuracy(location);
    }

    boolean confirmsForwardProgress(NavigationLocation location, double alongMeters, long nowMs) {
        return hasRecentAnchor(location, nowMs)
                && alongMeters - anchor.progress().alongTrackMeters > combinedAccuracy(location);
    }

    RouteMotionEstimate resolve(NavigationLocation location, double alongMeters, long nowMs) {
        if (!NavigationMotionState.isFresh(location.getElapsedRealtimeOrTimeMs(), nowMs)) {
            return RouteMotionEstimate.unavailable();
        }
        float speed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(location);
        return RouteMotionEstimate.speedOnly(speed > 0 ? speed : positionalSpeed(location, alongMeters, nowMs));
    }

    private float positionalSpeed(NavigationLocation location, double alongMeters, long nowMs) {
        if (!hasRecentAnchor(location, nowMs)) {
            return 0f;
        }
        long elapsedMs = location.getElapsedRealtimeOrTimeMs() - anchor.progress().timeMs;
        double progressMeters = alongMeters - anchor.progress().alongTrackMeters;
        double minimumProgressMeters = progressMeters - combinedAccuracy(location);
        if (elapsedMs < 2_000L || minimumProgressMeters <= 0) {
            return 0f;
        }
        double seconds = elapsedMs / 1_000.0;
        double maximum = maximumSpeed(location);
        // A re-anchored fix may move ahead of the old filtered center within its uncertainty.
        if (minimumProgressMeters / seconds > maximum) {
            return 0f;
        }
        double speed = Math.min(progressMeters / seconds, maximum);
        return speed >= RouteTimeEstimator.MIN_LIVE_SPEED_METERS_PER_SECOND ? (float) speed : 0f;
    }

    private boolean hasRecentAnchor(NavigationLocation location, long nowMs) {
        return anchor != null && Objects.equals(anchor.provider(), location.getProvider())
                && NavigationMotionState.isFresh(anchor.progress().timeMs, nowMs)
                && anchor.progress().timeMs < location.getElapsedRealtimeOrTimeMs()
                && anchor.accuracy() >= 0
                && anchor.accuracy() <= NavigationStartupLocationSelector.MAX_ROUTE_START_ACCURACY_METERS;
    }

    private double combinedAccuracy(NavigationLocation location) {
        return (double) anchor.accuracy() + location.getAccuracy();
    }

    private static double maximumSpeed(NavigationLocation location) {
        if (!location.hasSpeed()) {
            return 3;
        }
        float speed = location.getSpeed();
        return !location.hasSpeedAccuracy() && Float.isFinite(speed) && speed > 0 ? Math.max(3, speed * 3.0) : 0;
    }
}
