package vibro.navigator.nav.guidance;

import java.util.Objects;

import androidx.annotation.Nullable;

import vibro.navigator.geo.GeoMath;
import vibro.navigator.nav.location.NavigationLocation;
import vibro.navigator.nav.location.NavigationMotionState;
import vibro.navigator.nav.route.PolylineIndex;
import vibro.navigator.nav.startup.NavigationStartupLocationSelector;

/** A recent pre-pause sample can corroborate progress for turn timing during brief recovery. */
final class NavigationTurnRecoveryTiming {
    record Anchor(String provider, double progressMeters, long timeMs, float accuracy) { }

    @Nullable private Anchor anchor;

    void preserve(@Nullable Anchor sample) {
        anchor = sample;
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
        return hasRecentAnchor(anchor, location, nowMs)
                && anchor.progressMeters() - match.alongTrackMeters > combinedAccuracy(anchor, location);
    }

    boolean confirmsForwardProgress(NavigationLocation location, double alongMeters, long nowMs) {
        return hasRecentAnchor(anchor, location, nowMs)
                && alongMeters - anchor.progressMeters() > combinedAccuracy(anchor, location);
    }

    RouteMotionEstimate resolve(NavigationLocation location, double alongMeters, long nowMs) {
        if (!NavigationMotionState.isFresh(location.getElapsedRealtimeOrTimeMs(), nowMs)) {
            return RouteMotionEstimate.unavailable();
        }
        float speed = NavigationAcquisitionQuality.trustworthyNativeSpeedMps(location);
        return RouteMotionEstimate.speedOnly(speed > 0 ? speed : positionalSpeed(anchor, location, alongMeters, nowMs));
    }

    static float positionalSpeed(@Nullable Anchor anchor, NavigationLocation location, double alongMeters, long nowMs) {
        if (!hasRecentAnchor(anchor, location, nowMs)) {
            return 0f;
        }
        long elapsedMs = location.getElapsedRealtimeOrTimeMs() - anchor.timeMs();
        double progressMeters = alongMeters - anchor.progressMeters();
        double minimumProgressMeters = progressMeters - combinedAccuracy(anchor, location);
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

    private static boolean hasRecentAnchor(@Nullable Anchor anchor, NavigationLocation location, long nowMs) {
        return anchor != null && Objects.equals(anchor.provider(), location.getProvider())
                && NavigationMotionState.isFresh(anchor.timeMs(), nowMs)
                && anchor.timeMs() < location.getElapsedRealtimeOrTimeMs()
                && anchor.accuracy() >= 0
                && anchor.accuracy() <= NavigationStartupLocationSelector.MAX_ROUTE_START_ACCURACY_METERS;
    }

    private static double combinedAccuracy(Anchor anchor, NavigationLocation location) {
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
